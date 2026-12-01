# Plugin Architecture — Technical

> **Traceability.** Implements the master decisions [D1–D13](../architecture.md#3-the-thirteen-architectural-decisions).
> Parent: [`architecture.md`](../architecture.md) · Companions: [`web.md`](web.md) (Cloudflare
> ecosystem) · [`runtime-systems.md`](runtime-systems.md) (per content-type runtime).
>
> **Level of detail:** module internals, threading, lifecycle, data flow through the pipeline,
> directory contracts, invariants, failure semantics, testing strategy. Still no class design —
> interfaces vs. abstracts are decided in subsystem implementation plans, not here.

---

## 1. Process & lifecycle

Materione is a single Paper/Folia plugin JAR (Gradle multi-module, shaded). One JVM process =
one server instance. Nothing assumes a shared JVM with other Materione servers.

### 1.1 Bootstrap sequence (strictly ordered)

```
onEnable
 ├─ 1. Platform probe        → server version, Paper/Folia, mod env; resolve a
 │                              PlatformCapability descriptor (§6)
 ├─ 2. Core services         → scheduler wrappers, settings, paths, logging,
 │                              diagnostics bus, persistence interfaces
 ├─ 3. Registries            → empty registry objects created, no entries (D5)
 ├─ 4. Built-in registrations→ content types, mechanics, actions, conditions,
 │                              hosting backends, importers, expression engine
 ├─ 5. Storage init          → open PDC-backed stores, rebuild indices if stale (§7)
 ├─ 6. Content load          → full pipeline run (§4) on content/packs/*;
 │                              errors are diagnostics, never fatal (D6)
 ├─ 7. Compile               → pack build if hashes changed; allocation table
 │                              load-or-rebuild (D7, §4.4)
 ├─ 8. Runtime swap          → items/blocks/furniture/... become addressable
 ├─ 9. Delivery              → start hosting backend, expose pack URL, pre-join hook
 ├─10. Editor transport      → direct-mode listener (if enabled) + relay client
 └─11. Commands & in-game UI → registered last; nothing is executable before the
                                system it touches is ready
```

Invariants:

- **No phase may crash `onEnable`.** Every phase's failures degrade: platform probe failure →
  clean disable with a precise message; content load failures → diagnostics (D6).
- **Nothing user-visible registers before its backing state is ready.** A command that would
  touch not-yet-loaded content doesn't exist yet, rather than erroring at use time.
  The root command registers as a Paper `BasicCommand` during the COMMANDS lifecycle (#96).
  Paper supplies a Brigadier greedy-string tail, so namespaced ids and multi-token input
  reach the existing executor/completer without the old client-side quoting workaround.
- Phases are **idempotent on re-run** (a reload re-executes 6→9; a full re-bootstrap 1→11).
- **Shutdown is reverse-order** (transports → delivery → runtime → storage flush), with a hard
  timeout; unresponsive phases are abandoned with a warning, never blocking server stop.

### 1.2 Reloading taxonomy

| Kind | Trigger | Scope | Does NOT |
|---|---|---|---|
| **Full reload** | `/materione reload`, startup | whole pipeline (6→9) | touch settings or storage |
| **Targeted reload** | web save, watcher, `reload <pack>` | one pack/resource → diff → minimal apply | full recompile |
| **Settings reload** | `/materione reload settings` | `settings/` only | some keys declare "restart required" (ports, etc.) |
| **Pack toggle** | `pack enable/disable <id>` | manifest + dependency re-evaluation | delete pack files |

All four funnel into the same pipeline entry (one-path, D6). A running reload **serializes** —
a second trigger queues (no concurrent pipelines); triggers arriving mid-run coalesce per-scope.

The composed pipeline API holds that serialization through compilation, the scheduled
global-thread apply, and delivery; its future and reload event complete only afterwards.
Queued scopes coalesce into a follow-up run even if no later trigger arrives. Coalescing
never crosses an actor or delivery-mode boundary: one author's preview cannot become
another author's preview or an implicit publication. Each pass refreshes quarantine from
the current resources rather than accumulating past failures, retaining cached syntax
failures in untouched scopes until those files are repaired or deleted.

### 1.3 Platform probe & floor enforcement

Runs before anything version-sensitive. Answers: exact server version, Paper vs **Folia server
flavor** (detected from server classes — e.g. `ThreadedRegionizer` on the classpath — *not* from
whether a Folia-compat library is present, since we ship our own scheduler routing), Geyser/
ViaVersion present, mod environment. Floor (1.21.4+) not met → clean disable
with instructions. Optional integrations present → recorded as **available hooks**, wired at
phase 4, used opportunistically, never required by core.

M0 note: the scheduling gateway calls Paper's native `RegionScheduler` / `EntityScheduler` /
`AsyncScheduler` directly — no FoliaLib dependency is shaded (deviation from the original plan,
recorded in `docs/architecture/build.md`).

---

## 2. Threading model (async-first, Folia-safe — D8)

Three thread classes exist in the whole plugin. Nothing else may spawn threads.

| Class | What runs there | Owned by |
|---|---|---|
| **Main / region threads** | any world/entity/player mutation; anything Paper requires synchronous | scheduler wrappers in `core` |
| **Pipeline pool** (fixed, core-sized) | parse, validate, compile, hash, image/audio IO work | `core` scheduling |
| **IO threads** (virtual where available) | HTTP(S) client calls (relay, hosting uploads); watcher events debounced onto pipeline pool | `core` scheduling |

Rules (enforced in review + by an ArchUnit-style ban test):

- **All world/entity mutation goes through one gateway** (in `core`): `sync(location, task)` /
  `entity(entity, task)` — on Folia this routes to the region/entity scheduler, on Paper to the
  main-thread scheduler. *As built (M6, #208):* the gateway also schedules ahead
  (`executeEntityLater`, `executeGlobalLater`, each returning a cancellable `ScheduledHandle`), which is
  how a parked behavior run comes back; `GatewayRunScheduler` is its only user in the logic engine. Code outside `platform/` never touches Bukkit scheduler APIs directly.
- **Every event listener/handler declares its thread class** at registration; the registration
  API rejects mismatches (an async handler that would mutate the world is caught at
  registration, not in production).
- **File watcher events are debounced** (default ~500 ms quiet period) before entering the
  pipeline — a `git pull` that touches 300 files is one pipeline run, not 300.
- **Pipelines are cancellable.** A running compile holds a cancel token; a newer trigger
  supersedes it after the current atomic stage completes. This bounds wasted work under rapid
  save storms from the web editor.
- **Rule timers share one global wheel.** The platform layer re-arms one task through
  `executeGlobalLater`; there is no per-timer Bukkit scheduler. A Folia server therefore advances
  all timers on the global-region thread, while each-player work is dispatched through entity
  schedulers (logic.md §44).
- Pipeline pool is fixed-size because compilation is CPU-bound; an unbounded pool under save
  storms becomes an OOM. Per-stage CPU/memory budgets are owned by the pipeline supervisor,
  not by stages.

---

## 3. Registries (D5) — exact semantics

- **Namespaced keys.** Every entry is `namespace:id`. Built-ins use `materione:` (e.g.
  `materione:backpack`). Addons register under their own namespace. `minecraft:` is reserved,
  rejected at registration.
- **Registration windows.** Built-ins register in phase 4, before content load (content
  references mechanics). Third parties register **early** (before first content load) or
  **late** (after — valid, but content referencing the entry stays quarantined until next
  reload). Registration outside a window is rejected with a clear error. Registries **freeze**
  when content loads; a reload re-opens the window, re-checks, re-freezes.
- **Addon loading.** Addons are JARs under `plugins/Materione/addons/`, each in a
  **child-first classloader**, given a sandboxed context (`MaterioneAddon` API: register
  content types/mechanics/actions/conditions/backends, read-only content graph view,
  diagnostics sink, scheduler gateway). Addons may not touch Bukkit APIs except through their
  own `plugin.yml` listeners — enforced by the classloader filter (allowlist documented in
  `api/`).
- **Inter-addon dependencies** are manifest-declared (`depends: [x, y]`), resolved
  topologically; a cycle quarantines all members with one diagnostic each.
- **Built-ins use the identical registration path** as addons — no internal route (D5).
- **Mechanic registration windows are bounded public operations.** The executable
  `MaterioneAPI.mechanics().register(owner, id, factory)` opens a window for one
  mechanic entry, including late registrations, without reopening unrelated
  registries or applying content. Its owner-scoped runtime closes on unregister
  or plugin disable; content sees new bindings on the next normal reload.
  This is the implemented Bukkit-plugin extension path, distinct from the
  child-first addon loader design above. See [`mechanics.md`](mechanics.md).
- **Self-description.** Every registry entry carries metadata the web editor renders forms
  from: display name, description, parameter schema (id/type/range/default/required),
  since-version, and an optional one-sentence `activation` (when the entry acts in game; built-in
  mechanics declare it). One source of truth for editor forms, docs, and tab completion.
  Hand-written per-mechanic editor forms are forbidden — they drift. *As built (M6, #207):*
  actions, conditions, triggers and expression functions are registries (`actions`, `conditions`,
  `triggers`, `expression-functions`; [`logic.md`](logic.md) §4, [`api.md`](api.md) §3.11). Each
  type carries its own description, and the built-in trigger registrations record which content
  types fire each event. The editor reads them, with the mechanics registry, through
  `authoring.describe` (web.md §4.2), whose `behavior` section is `LogicApi.vocabulary()`.
- **Module metadata** (*M5, editor item-studio rework*). `ParameterSchema.EditorMetadata` carries
  additive presentation fields a content type uses to declare that a parameter is a **module** —
  one thing a user wants, an add/remove card in the editor's module studios (issue #152):
  `module` (boolean), `category` (picker category id, defaults to `section`), `icon` (a name in
  the editor's one icon set), `summary` (one picker line, defaults to the parameter description).
  The editor derives its whole module catalog from these fields plus the mechanics
  self-descriptions (`authoring.describe`) — never from a hand-written editor list, so the
  one-schema-source rule holds. A `mechanics`-widget parameter marked as a module is a *source*:
  the editor expands it into one module per registered mechanic. Required field modules (the
  item's `material`) render as cards that cannot be removed. Validation is unaffected: module
  metadata only controls progressive disclosure.
- **Smart-input metadata** (*M5, per-type modules, issue #153*). Every other content type applies
  the same philosophy, so `EditorMetadata` also carries: `options` (`ParameterSchema.EditorOption`:
  stored value, human label, description — an enum's or a fixed set of numbers' labels; the
  stored value never changes, so a block's `technique: slab` stays `slab` while the editor says
  "Slab"), and `min` / `max` / `unit` (a number's inclusive range and unit suffix, e.g. furniture
  `storage` 9–54 *slots*). Widgets the editor renders beyond the item vocabulary: `item` (one item
  reference; `referenceKind: pack-item` limits it to this pack's items, the ones that can own a
  placement link), `item-list` (a list of item references as chips with a count — the drops format
  has no count, so a count is the same reference repeated, each repeat its own drop) and
  `spatial-list` (a list of maps with an `offset: [x, y, z]`, drawn on block-scale views; a row
  with `width`+`height` is a box, with `level` a light, else a seat). A switch (boolean) module
  is added as *on*. Declared per type: **blocks** — Shape (`technique`), Drops, Explosion
  resistant, When pushed by pistons, Placed by item, When… do… (`host` stays advanced);
  **furniture** — Floating label, Rotation snapping, Hitbox, Seats, Light source, Storage,
  Grows into… (evolution), Placed by item, When… do…. `EditorMetadataTest` pins the invariants
  (options only name accepted values, ranges are ordered and numeric, modules are never
  advanced and always carry a category and icon, no field names a widget the editor lacks).

### 3.1 Templates are a pack-layout concept, not a registered type (issue #154)

**Decision (M5): `templates/` stays a pack-layout directory. No `template` content type is
registered.** (M6 added one thing to what a `template:` reference may name: an item, for an
item; see *Items as templates* at the end of this section.) `PackLayout.CONTENT_DIRS` lists the directory, `ParseStage` turns each keyed
document into a content-graph node of kind `template` (master §5 — `item ──inherits──► template`),
and `core.pipeline.TemplateResolver` is the one resolver (single parent, shallow top-level merge,
child wins; runtime-systems §3.2). A definition opts in by declaring a parameter whose editor
metadata has `referenceKind: template` (items and blocks today); the editor derives "this type can
be based on a template" from that declaration, never from a field name.

| Trace | Why a registered type would be wrong |
|---|---|
| **D5** (registries; a type is a schema plus a compile hook) | A template has neither. It is a *partial definition of whichever registered type consumes it*; it compiles to nothing by itself. A `template` type would need a schema, and the only honest schema is the union of every consuming type's — a second hand-maintained copy of each type's fields, which master §5.6 ("one schema source per content type") forbids. An empty schema would carry no self-description for the editor to render. |
| **D2** (one content graph, first-class edges) | Satisfied without a type: templates are graph nodes and `template:` is an `inherits` edge, validated like any reference (`MTR-0010` quarantines an unresolved chain). |
| **D1** (files are the truth) | What a template *serves* is **derived, never stored**: no `serves:` key (it would leak into every merged definition and need a reserved word in the resolver) and no sidecar. `AuthoringApi.listTemplates` derives it in this order: (1) the template-capable types of the resources that name the template; else (2) the type(s) whose declared fields best match the template's keys; else (3) every template-capable type. The studio opens a template as the first type it serves, pinned for the editing session. |
| **D6** (one pipeline) | Every template operation is an ordinary lossless write that journals a revision, audits and triggers the same targeted reload — there is no "apply template" side channel. |

Operations (api.md §3.3; web.md §4.2 and §6): `createResource` with a `template` writes the
`template:` link plus the display name **and nothing else** — the template supplies the rest, so
nothing is copied that could drift from it. `detachTemplate` resolves the chain with the
pipeline's own resolver *at write time* (so a stale editor view cannot detach the wrong values),
lays the inherited keys the resource does not set parent-first, keeps every own value, removes
`template:`, and is one revision-guarded `setScalars` write. `saveAsTemplate` copies the chosen
authored top-level fields into a new `templates/<id>.yml` as one batch create and leaves the
source untouched. A short parent reference *inside a template chain* resolves in the namespace of
the template that names it (it previously failed with "unknown template"; the editor makes chains
common).

*Revisit if:* the derivation proves too fuzzy for packs with many unused templates. The
alternatives considered and rejected for now are a reserved `serves:` key stripped by the resolver
and `templates/<type>/` subfolders (the pipeline's template parse is deliberately non-recursive);
either would be a format change and needs its own decision here first.

#### Items as templates (issue #203)

**Decision (M6, owner-approved on #187): an item may be the template of another item.** Until then
`template:` resolved only against `templates/`, so a link to a base item was impossible and the GUI
studio's Customize had to copy one (gui.md §10). The statement above stays true for *what a template
is* (a partial definition, never a registered type, never stored with a `serves:` key); what changes
is the **pool a `template:` reference resolves against**: the templates, plus, for an item, the items.
Inheritance by reference is the same mechanism as before, so a linked item is not a copy that can
drift: whatever it does not set follows its base.

| Rule | Statement |
|---|---|
| **Who may name an item** | Only an **item** (a resource under `items/`). A block, furniture, GUI, glyph or any other type that names an item in `template:` is unresolved (`MTR-0009`, hint "base this resource on a template instead"); a `templates/` document cannot be based on an item either, so a chain that has reached a template continues through templates only. An item chain is therefore `item → item → … → [template → template …]`. |
| **Precedence when an id names both** | The reference resolves to the **template** first; only when no template has that id is it an item. This keeps every pack that already has a template and an item of the same id working exactly as before, and it is one fixed rule rather than a guess. A reference that could have meant either (an item's `template:` naming an id that is both) is not silent: it publishes the warning `MTR-0094` on the referencing resource, and the template is used. To link to the shadowed item, rename one of the two. |
| **Merge** | Unchanged: single parent, shallow top-level merge, parent first, the nearer definition wins, provenance per key (`TemplateResolver`, runtime-systems §3.2). The parent item's *whole authored definition* is its template body, including its own `template:`, which continues the chain, so a linked item inherits through the item to the template behind it. |
| **Cycles** | A chain that reaches a node twice (item → item → the first item, an item based on itself, template → template → …) is `MTR-0093` (error) on **every** resource whose chain meets the loop, members and descendants alike, and on no other: those resources are quarantined, the pipeline and every other resource are untouched. A template and an item of the same id are different nodes, so `item foo → template foo` is not a cycle. |
| **Dependency tracking** | Nothing new is needed. The pack compile resolves every resource against the full pool on every run (a targeted reload splices files onto the previous run, and validation, graph and compile always see every resource), so a child is re-resolved whenever its parent's file changes, is deleted, or reappears; the graph draws the same `inherits` (`TEMPLATE`) edge to the item. |
| **Tooling** | One resolver. `TemplatePools` builds the pool (items under the key prefix `item|`, so they can never shadow a template) for the pack compile, the runtime shadow build and validation; `AuthoringApi` resolves the same way for the inheritance view, `detachTemplate` and `createResource` with a `template`. The inheritance view's `templates[id]` carries `kind: "item"` for a link to an item (absent means a template). `listTemplates` still lists `templates/` documents only: an item is not added to the template library. |

Trace: **D1** (the link is a plain `template:` key in the child's own file; nothing derived is
stored), **D2** (the same `inherits` edge, validated like any reference), **D6** (one resolver for
compile, validation and editor; creating, detaching and Customize are ordinary lossless writes that
journal, audit and reload like any other), master §5.6 (a linked item round-trips byte for byte,
unknown fields included).

**Owner answers on the first cut (PR #285), now decisions:**
1. **The studio's template picker offers items too.** For an item, the chip's menu lists the templates and,
   under an "Items" heading, the pack's other items, each marked as an item. Choosing one stages
   `template: <id>` (bare inside the pack) and Save & apply writes it as any other template choice. The picker
   never offers the item itself, an item whose own chain runs back through this one (choosing it would close a
   loop), or an id a template also has (the reference would name the template). A block, furniture, GUI or
   template is offered templates only (the rule above). The loop guard reads `authoring.templates` →
   `itemLinks` (`AuthoringApi.listItemLinks`: every item's authored `template:` as a full id); a plugin
   without it offers no items. The server remains the authority: a link written by hand that loops is still
   `MTR-0093`.
2. **Renaming is the answer to a shared template/item id.** `MTR-0094` stays as specified; there is no
   spelling that reaches the shadowed item.
3. **Customize on a shadowed base refuses** rather than copying (gui.md §10, *Decisions taken in #203*).

---

## 4. The content pipeline — inside the stages

```
trigger ─► SCOPE ─► PARSE ─► VALIDATE(1–4) ─► GRAPH BUILD ─► ALLOCATE ─► COMPILE ─► APPLY ─► DELIVER
          (files)   (AST)    (schema/semantic/  (typed edges,   (ids,        (pack +     (shadow-  (pack URL,
                             platform)          lineage)        codepoints,  datapack,    swap)      resend)
                                                                blockstates)  post-steps)
```

### 4.1 Scope resolution

A trigger carries scope: *everything* | a pack | a file set. The stage maps scope → files to
(re)process (manifests, per-type YAML, assets), consulting the **pack dependency graph** and
the **resource dependency graph** (a texture change invalidates items referencing it). Scope
expansion is logged ("file X changed → resources A, B, C affected").

**Known gap (open follow-up):** the drift check covers every source the pipeline reads (the
manifest plus content documents, §4.2), but the manifest is never fingerprinted, so every
targeted run expands to a full run today. Splicing a targeted run is also unsafe as written:
it rebuilds the touched pack from the in-scope files alone, which drops that pack's other
resources. Fingerprinting the manifest and fixing the splice must land together.

**As built (#362): a targeted run validates against a full run's asset set.** Parse indexes `assets/` only for the
packs it rebuilds, so the assets of a pack the run rides over would be missing and a cross-pack `texture: pack:name`
(or `model`, sound source, painting) would quarantine falsely. `PipelineRunner` carries the previous run's asset
index (and painting sizes) for every pack kept by instance and merges it into the run's context right after parse,
before validation and the graph. No file is re-walked, so a targeted run costs what it did (a set merge); the
index of a rebuilt pack is always fresh and a removed pack's assets leave with it. The same merged set backs
`PipelineRunner.lastParsed()`, which a transaction's dry run reads, so the dry run and the real run resolve assets
identically (D6).

### 4.2 Parse

- **Discovery is recursive.** Every `*.yml` under a content directory (`templates/`, `items/`,
  … — `PackLayout.CONTENT_DIRS`) is a content document at any depth: `items/weapons/sword.yml`
  is discovered exactly like `items/sword.yml`. Dot-directories (`.materione/`, editor metadata)
  are excluded at every depth, and symbolic-link directories are never entered. `pack.yml` is
  read directly at the pack root; nothing outside the content directories is content.
- **Discovery order is deterministic.** Documents are visited sorted by pack-relative path
  (forward slashes, natural string order), never in filesystem order.
- **Identity is the top-level key.** A file holds one content type and any number of keyed
  resources; its path never names one, so moving a file between folders renames nothing.
  The one exception is a directory in `PackLayout.SINGLE_RESOURCE_DIRS` (`currencies/`, #469): a file
  with no keyed resource and with top-level fields is one resource, named by the file's name, and its
  fields are that resource's (`PackResources.declared` reads the document as `{<file name>: fields}`;
  that read view is `LosslessYamlDocument.asSingleResource`). Everything that reads or writes resources
  by id goes through the same view (`PackResources.keyedView`): the editor's listing and `parsed` trees,
  the summaries, and the one write path (`DocumentStore.setScalar`, `setScalars` and `patched`, which
  `bulk` and the authoring transaction share), where an edit addressed `[<file name>, field...]` is made
  on the file's own top level, so a flat file keeps its shape and every other byte (#475). An edit that
  would put a mapping at the top level (the file would then read as keyed), one naming another resource,
  and one naming the whole file are refused as `MTR-0008`. `ContentType.flatFile()` reports the rule in
  the type's self-description for the editor and the SDK; it reads `SINGLE_RESOURCE_DIRS` and a test pins
  that no type disagrees with it. A copy of a flat file is a flat file named by the new id; moving it to
  another name renames the resource (moving it between folders renames nothing, as ever). A keyed file is
  read as before.
  Two declarations of one id and content type in the same pack, in siblings or across folders,
  resolve identically and are never order-dependent: the **first** document in discovery order
  keeps the id; every later declaration is excluded before validation, the graph and compile (it is
  not a resource at all), and reported once with `MTR-0056` naming both files. The loser is not put
  in the quarantine tracker, which is keyed by id and would also hide the winner. The same id in two
  content types is not a duplicate (the graph keys nodes by type and id), and the same id in two packs
  is two namespaced resources. A targeted reload parses the whole pack for this check, so it reaches
  the same winner as a full run. Authoring refuses to create or duplicate a declaration that
  already exists in the pack (`MTR-0056`, error), so the editor cannot make the duplicate in the
  first place.
- **Built-in packs are parsed first, from the jar (master §7.3).** The packs the plugin ships
  (`BuiltinPacks`, listed in the classpath resource `builtin-packs/index.txt`) are opened once at
  boot as paths in the jar's own file system and handed to the runner. Every run parses them before the packs
  in `content/packs`, whatever the scope, through the same `PackLayout` rule and the same `buildPack`: they
  yield `ContentPack`s with `builtin = true` and are validated, graphed, allocated and compiled like the rest.
  Because nothing on disk can change them, they have no fingerprints and never expand a targeted scope; a
  targeted run keeps them from the previous run, and a scope that names a built-in pack's id is ignored for that id.
  A folder in `content/packs` that takes a built-in pack's id is not parsed at all and is reported (`MTR-0095`),
  once per run. A built-in pack that cannot be read is reported (`MTR-0096`) and absent from the run. The
  jar's file system is closed in `onDisable`.
- **One rule, everywhere.** The scope/fingerprint set (§4.1), the editor's browser and folder
  list, the file watcher and the boot-time reader all list content through the same
  `PackLayout` rule. A test pins browser and pipeline to the same document set.
- YAML/JSON → raw document tree with **per-file error context** (file, line, column) captured
  as diagnostics. No semantic interpretation yet.
- Assets are **fingerprinted** (hash) here; the fingerprint index in `generated/` drives
  incremental compile — unchanged asset → unchanged pack entry.
- A parse failure in one file never reads or blocks other files (D6). An unlistable subfolder
  is reported and skipped; its siblings still parse.

### 4.3 Validate (levels 1–4, master §5.4)

Runs on the pipeline pool. Produces per resource: pass | quarantine(level, reason, hint).
Validation is **pure** — reads graph-so-far + registries, touches nothing.

Level 3 (semantic) is where **reference resolution** happens: every edge typed and checked
against existing resources; unresolved → quarantine with an edit-distance "did you mean"
suggestion.

### 4.4 Allocate & compile

- **Allocation table** (`storage/allocation.bin` — durable, not disposable; master §6.3) is
  append-only, persisted *before* the outputs depending on it are written. Its tombstones are
  historical truth the graph cannot re-derive, so: the file is backed up with `storage/`, and
  if it is ever lost or corrupt, the rebuild-from-graph is an **audited, admin-confirmed
  event** (`/materione doctor` offers it with an explicit warning that retired ids may be
  reassigned against worlds holding old placements) — never an automatic silent action.
- **Compile is pure & deterministic**: identical graph + allocation → byte-identical pack.
  Output is staged in `generated/pack/` and hashed; hash equals live pack's hash → skip apply
  and delivery entirely (no-op reloads are free and invisible).
- The resource-pack ZIP is written and post-processed in a temporary sibling before
  replacing `generated/pack/pack.zip` (atomic move where supported). Readers see the
  previous complete archive until replacement; failed staging retains it and reports
  `MTR-0011`, without applying or delivering the failed compile.
- **Pack-format policy (as built)**: the staged `pack.mcmeta` advertises the 1.21.4 floor
  (46) through the newest known bound in *both* schema generations — `pack_format` +
  `supported_formats` for pre-25w31a clients, `min_format`/`max_format` for 1.21.9+/26.x
  clients (which ignore `supported_formats`; a pack carrying only the old fields shows as
  incompatible on every current client). The bound comes from the server itself when it can:
  `ServerPackFormat` reads `pack_version.resource` out of the server jar's `version.json`
  (`MATERIONE-PACKFORMAT` at boot), so a server newer than this build still accepts its own
  pack; the known-version table is the fallback, and MTR-0018 is a warning only when *neither*
  source covers the running version (an informational MTR-0018 when the server reports a
  format the table doesn't know yet).
- **Registry-mode content** (paintings, jukebox songs on Paper 1.21.6+) composes at bootstrap
  through the registry events — the world folder holds no artifact; the hash ledger tracks the
  compiled artifact as the content's proxy.
- **Datapack artifacts** (floor paintings/jukebox, optional trims) compile alongside, into the
  world's datapacks folder via atomic replace; each carries the content hash so staleness is
  detectable. **Registry content (paintings, jukebox songs) and datapack content (trim sets,
  worldgen modifiers) is restart-required**: registration composes and datapacks load only at
  boot, so these changes
  stage for the next boot and appear in the pre-apply report and `/materione doctor` as
  *pending restart-required* — they never masquerade as live (master §6.4).
- **Post-processing** (obfuscation, PackSquash, signing) is an ordered chain over the staged
  output; each step is cache-keyed by (input hash, step config) — unchanged inputs never
  re-run an expensive step.

### 4.5 Apply (shadow-swap, transactional)

The only stage allowed to schedule onto main/region threads (through the §2 gateway).

Sequence: build new runtime registries fully → diff vs live → **pre-apply report**
(placed-content migration counts, removals by policy, recipe enable/disable counts, and
**restart-required changes listed separately — staged, not applied**) → swap
atomically → post-swap reconciliation (orphan check, recipe book resync, display entity
resync) → any exception rolls back to the previous registries (never unlinked, only shadowed)
and reports.

The **pre-apply report reaches the operator before commit** when interactive (web dashboard +
in-game), and is logged when automatic. Removals follow the declared per-resource policy,
defaulting to **keep-flagged** (content stays, marked orphaned, admin decides later — least
destructive default).

### 4.6 Deliver

Publishes the staged pack per the configured backend (master §8.4), computes the versioned URL,
and prompts/resends to online players per policy. Failures here never roll back apply — the
server runs the new content; players just keep the old pack until delivery succeeds (visible in
`/materione doctor`).

Delivery has three separate operations: **host immutable bytes**, **send a candidate to one
author**, and **promote an exact hash to published**. An editor-triggered compile hosts a changed
pack and sends it only to the authenticated player who opened that session; it does not change the
durable published pointer or prompt other players. Publish takes the candidate hash the editor
actually previewed and fails stale if a newer candidate exists. A successful promotion atomically
persists an immutable `storage/delivery/versions/<sha256>.zip` and atomically moves
`published.sha256` before sending that version to all online players. Startup rehosts the
pointed-to snapshot before compiling canonical files, so
unpublished edits can become a candidate but never silently replace the release. Joins always
receive the published hash. Retention may evict neither the published version nor an active
candidate.

This is delivery staging, not content staging: canonical files and the complete runtime definition
still apply globally through §4.5 after every valid editor change. A runtime-only change whose
compiled pack hash is unchanged needs no promotion. Delivery failure remains fail-soft and cannot
roll back runtime apply.

---

## 5. Diagnostics system (fail-soft backbone)

Every failure anywhere becomes a **structured diagnostic**: `{id, severity (error|warn|info),
code, message, resource?, file?:line?, hint?, since?}`. Diagnostics flow onto a bus at load,
compile, apply, and runtime; consumers render them in-game (clickable, with hints), in the web
editor (inline squiggles + diagnostics center), and in `/materione doctor`.

- **Diagnostic codes are stable and documented** (`MTR-1042: unresolved reference`) so users
  can search them and addons can emit them.
- **Quarantine is first-class runtime state**: a quarantined resource is invisible to players
  but visible in the editor and in-game browser as "broken, here's why" — never silently
  dropped.
- Runtime errors (an ECA action throwing mid-execution) degrade to a per-invocation diagnostic
  with rate-limited logging — one broken action never spam-logs or takes down the event chain.
- *As built (M5):* a diagnostic may carry a **target** — the field inside its resource the problem
  is about (`DiagnosticTarget`, e.g. `["texture"]` on an unresolved reference), so the editor opens
  that field instead of a file. Quarantine publishes one `MTR-0010` per resource whose message names
  the first fatal reason (`resource ns:id quarantined: unresolved texture '…'`) and carries that
  reason's target; the full reason list stays in the quarantine tracker.

The file's shape is checked at parse (#469, §4.2). A content file declares its resources by top-level key, and a
file that declares none, or whose top-level fields sit beside keyed resources where the directory takes the flat
form, is reported with the shape it should have. Its keyed resources still load, and nothing is dropped without a
diagnostic:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0008` | error | A content file declares no resource of its type: it is empty, or its top-level keys are fields with no id (`material: STICK` in `items/`, which needs `sword:` above the fields). A key with no fields beneath it (`sword:` alone) is reported and the file's other resources still load. Or, in `currencies/`, it mixes keyed currencies with top-level fields (the fields are ignored), or its flat currency is named by a file name that is not a valid id. The message names the file and the shape: key each resource by its id with its fields indented beneath it, or, in `currencies/`, write one currency's fields at the top level under a valid file name. Fix the file, then reload. |

The M5 catalog has a separate read-only guard ([`api.md`](api.md) section 3.3):

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0051` | warning | Resource-summary construction exceeded its 16 MiB accounted scan/projection budget, including templates. No partial page is returned. Content remains canonical and runtime is unchanged; the catalog falls back to IDs/unknown health and Files remains available. The cached refusal is cleared by content invalidation, so reduce the input/projection volume before retrying. |

Canonical document reads for this projection also stop at the existing 8 MiB
transaction limit per file. Oversized files remain visible with unavailable read
metadata; the guard does not quarantine otherwise valid runtime content.

The M6 GUI type adds a per-part quarantine: one bad layer is skipped and the rest of its
GUI still compiles ([`gui.md`](gui.md) §2). `ContentType.diagnose` carries the skip to the
bus, once per layer, targeting `layers.<index>` so the editor opens that layer:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0052` | warning | A GUI layer was skipped: unknown or malformed `type:`, a missing or invalid field the component rejects, a duplicate or malformed `id:`, or a component that failed while parsing. At compile time (gui.md §4) the same code also covers a layer whose texture is missing or unreadable, a text run the fonts cannot draw (non-ASCII, `< \ & §`, or a `default` run above row 5: its 8 px glyphs cannot start higher), and an item overwritten by a later layer in the same slot. The layer is absent from the compiled GUI; the GUI and its other layers are unaffected. Fix the named layer's fields or its texture. |
| `MTR-0053` | error | The GUI background codepoint block (`U+E200`–`U+F8FF`, one durable allocation per GUI) is used up. That GUI is quarantined and the rest of the pack compiles. Retire unused GUIs; the allocation table never reuses codepoints. |
| `MTR-0054` | warning | A GUI slot names an item that is not live (an unknown Materione id, or a `minecraft:` id that is no material). The slot stays empty and the rest of the GUI is shown; nothing is guessed. Fix the item id or the pack that defines it (gui.md §5). An id no pack declares is reported by reference resolution (level 3, so a transaction's dry run reports it too, #363); the shadow build reports the rest (a declared item that is not live, a vanilla id that is no material) and does not repeat the first. |
| `MTR-0105` | warning | A rule step or condition names content by a static id that no pack declares: an item for `give_item`, `take_item` or `has_item`, a view for `view.open` ([`codemode.md`](codemode.md) §10, #363). Found at reference resolution from the self-description of the action (a parameter drawn with the `item` widget, or a `REFERENCE` with a declared kind), so the dry run reports it against the operation that removed the content. The step is kept and fails when it runs; templated values are expressions and are not checked. |
| `MTR-0118` | warning | A world verb spent its per-run budget, or a chain of events that verbs raised went 4 levels deep ([`logic.md`](logic.md) §41, #329): `break_blocks` and `set_block` share a tally of blocks (2,048 a run), `particle` counts particles (2,000), `launch` projectiles (16) and `drop_item` dropped stacks (128). The step that crossed the cap fails, so a `require` sees it, and nothing past the cap is done; what the run already did stays. Reported at most once per verb per ten seconds. Lower the count or the shape, split the work across runs, or raise the cap (the `world_verbs_*` settings below). The chain form means two rules answer each other's verbs; the bridges stop answering at depth 4, and the rule that caused an event is never answered by it. |
| `MTR-0119` | warning | A world verb skipped a location in a region the running thread does not own and cannot hop to (logic.md §41): a block changed as the player must lie in the player's own region on Folia, so a `break_blocks` block across the boundary is skipped and counted, and a `set_block` there fails. Reported at most once per verb per ten seconds. Keep the area small, write `as_player: false` (which hops to the block's region), or set `protection_mode: port`, where the port answers on the block's own region and this refusal is lifted (protection.md §5). Never appears on Paper. |
| `MTR-0120` | warning | A template value refused at run time: a template that renders outside the range its parameter takes (text, a fraction where a whole number is meant, a number out of range). The step does nothing (a condition is false), the trace names the code on the failed step, and the diagnostic names the rule and the step, rate-limited per rule and code like the other run-time codes. The parameters: the money amounts of `give_money`, `take_money` and `has_money` (#464); the potion `duration` and `amplifier`, the title timings, the sound `volume` and `pitch`, the prompt `timeout`, the `slot_has` and `gui.slot_item` `slot`, the `has_permission` `min`, and the step keys `chance`, `delay` and `wait` (#470). A literal is checked at load instead (`MTR-0057`; for a step key, `MTR-0021`). Built in #464; the meaning generalised in #470 ([`logic.md`](logic.md) §42, decisions taken in #470). |
| `MTR-0121` | warning | A `world_verbs_*` setting in `settings.yml` is not a whole number inside its range (logic.md §41, decision 6). That key uses its default and the rest of the settings are untouched. Fix the value or remove the key. |
| `MTR-0122` | warning | A protection provider failed (protection.md §6, logic.md §43): it threw, its plugin's API did not link, it was asked from a thread that does not own the location, or the hop to the owning region failed. That one call is **denied** (fail closed, so a broken adapter never lets a change through) and the provider is asked again on the next call. Reported at most once per provider per ten seconds, naming the provider and the failure. Update or remove the adapter's plugin, or set `protection_mode: event` to stop asking providers. |
| `MTR-0123` | warning | A `protection_*` setting in `settings.yml` is not one of its values (`protection_mode`: `event`, `port`, `both`; `protection_no_actor`: `ask`, `allow`). That key uses its default (`both`, `ask`) and the rest of the settings are untouched. Fix the value or remove the key. |
| `MTR-0124` | warning | A protection provider cannot be used on this server (protection.md §5, §9): it can only be asked on the main thread and the server is Folia, or its plugin's API did not link when the adapter would register (an incompatible WorldGuard, GriefPrevention, Towny, PlotSquared, HuskClaims, HuskTowns or BentoBox). The adapter is not installed; the event path still covers that plugin. |
| `MTR-0125` | warning | A command's selector matched more players than one typed command makes runs for (logic.md §40, #467): a `player` argument with `selector: true` runs the command once per matched player, at most 16 in all, and the rest are dropped. Reported at most once per command per ten seconds, with the command and how many players it matched. |
| `MTR-0126` | warning | A `view.open` names, by a static id, a definition of a view kind no verb opens: a `predicate` kind (a HUD), whose viewers are formed by its own visibility condition (views.md §3.6, §16, V0-3). Reported by the level-3 reference check on the resource that holds the step. The step is kept (unlike `MTR-0057`) and fails the same way when it runs. Only `view.open` is judged: `view.close`'s `view:` is not. Remove the step; the view shows itself where its condition holds. |
| `MTR-0127` | info | A view reads a variable its reads index cannot place: a `vars.<scope>` path with too few segments to name a declared variable (`vars.player.coins`, `vars.player`), so no write can be matched to it (views.md §5.2, #456). That read is polled: it updates on the view's clock or `view.refresh`, not on a write. Reported once per definition and read per reload. Write the full path, `vars.player.<pack>.<key>`. A session path that names no declared variable is `MTR-0063`, not this code. |
| `MTR-0128` | warning | A pack has more than 128 scheduled-trigger registrations. The first 128 remain live and the excess is not scheduled; the diagnostic names the total and omitted count (logic.md §44). Split or reduce the pack's `every`/`schedule` rules, then reload. |
| `MTR-0129` | warning | A due `each_player` timer could not fit in the bounded fan-out queue. The whole firing wave is refused, never partially admitted, and the diagnostic reports the number of waves and player runs refused (logic.md §44). Reduce simultaneous fast timers or the online-player count; the registered timer remains live and a later wave is admitted when capacity returns. |
| `MTR-0130` | info | A view opened with no key resolved more than 16 keys of keyed variables in one render (views.md §5.3, §19, the placeholder `MTR-V02`). That viewer now re-renders on every write to the keyed variables it reads, not only on a write to a key it shows: never stale, more renders. Reported by the render, rate-limited per definition. Open the view with a key, or key fewer variables per viewer. |
| `MTR-0131` | warning | A `view.open` bound a key to a view that reads no keyed variable (views.md §6.2, §19, the placeholder `MTR-V04`): the key names no value there. The view is opened bound all the same, so `view.key` and `view.refresh {key}` still see it. Reported when the step runs, once per view per reload. Remove the `key:`, or read the keyed state the key was meant for. |
| `MTR-0139` | warning | A console or `op` command inserts text a player controls (logic.md §46, #508): a `string` argument, a view's arguments or key, a `string` variable, a dialog input. The command runs with permissions the player does not have, so the player controls part of it. Reported at load, at the step, naming each such value; the step still loads and runs. Insert a single word with `word(...)`, or set `trusted_text: true` on the step once you have checked what the command does with any text. |
| `MTR-0055` | error | An actor asked an operation without the permission node it needs (`materione.gui.open`; for an authoring transaction, `materione.edit.<pack>`, reported once per refused operation). Nothing happens. |

The dialog design reserves `MTR-0132`–`MTR-0138`; [dialogs.md](dialogs.md) §11 gives each one's severity, the field it
points at, and how to recover. None is emitted until its implementation row lands. `MTR-0139`, which the same design named
for player text in console commands, applies to every host and is defined above (#508).

The pipeline's duplicate-id rule (plugin.md §4.2, #194) adds one code:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0056` | warning | Two documents in one pack declare the same resource id for the same content type. Discovery order decides the winner (the first path, plain string order, keeps the id); the other declaration is ignored, is not a resource, and is reported with its file. Rename one declaration or move it to another pack. The same code is an **error** from the authoring API: creating or duplicating a resource whose id a file in the pack already declares is refused and nothing is written. |

The M6 logic SPI ([`logic.md`](logic.md) §4, §14) parses every action when its rule loads, so a bad
step is found at load rather than when a player first triggers it:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0057` | warning | A step in a rule's `do:` list was skipped at load: it names an action (or condition) that is not registered, or the registered type rejected the step's parameters while parsing (a bad `target:` is one: an unknown form, a `nearby` radius above 64 or limit above 16, `event.target` on a trigger that carries no entity, or a `target` on an action that cannot take one; logic.md §39). The message names the resource, the rule, the action and the reason. Only that step is skipped, its siblings and the rest of the rule still load; a rule whose steps all fail is skipped with `MTR-0021`. Fix the spelling or the parameter, or install the addon that provides the action, then reload. (An unknown `on:` trigger keeps `MTR-0021`.) A `view.open` that names a view kind no verb opens is `MTR-0126`, not this code: that step is not skipped. |
| `MTR-0061` | warning | An optional integration (Vault economy or permissions, LuckPerms, the BungeeCord plugin channel) could not install its provider: the adapter failed to link against the installed version, or its setup call threw. The server keeps the default provider or none, and the economy, permission and `connect` actions report themselves unavailable (logic.md §4.5). Install a supported version of the plugin, then reload. |
| `MTR-0074` | warning | An input slot's `accept:` condition does not compile (an unknown predicate, a malformed expression), so the layer's slots accept nothing until it is fixed (logic.md §25). The rest of the GUI stays live; the diagnostic targets `layers.<i>.accept`. |
| `MTR-0075` | warning | A container slot of an input layer also has a static item from an item layer. The player's items take the slot, so the static item is not shown and cannot be taken out (logic.md §25). The GUI loads without it. |
| `MTR-0076` | warning | An input-slot setting cannot apply: `accept:` on a layer that is not an input (ignored), or a `player_inventory:` that is neither `locked` nor `free` (read as `free`), or `durable: required` on a `slots` layer (ignored on a non-input layer; on an input layer a reminder that crash-safe slots are not in this build yet, so it behaves as `best_effort`; [`gui-input-durability.md`](gui-input-durability.md) §10, #308). The GUI and its other layers still load (logic.md §25). |
| `MTR-0077` | warning | A GUI `list` names a list source the server does not know, or the source rejects its parameters (a bad `var`, a non-list `entries`). The list is left out and the rest of the GUI shows; the diagnostic targets `layers.<i>.source` (logic.md §6.7). |
| `MTR-0078` | warning | A list's `filter:` threw while the window rendered. The entry it threw on is left out and the others still show; rate-limited per list (logic.md §6.7). |
| `MTR-0079` | warning | A list's source could not read its entries while the window rendered (the source threw, or a `variable` source names an undeclared or non-string variable). The list shows no entries until the next read; rate-limited per list (logic.md §4.5). |
| `MTR-0080` | warning | A slot of a list is also an input slot. The player's items own it, so the list's entry is not shown there and the list's other slots still show (logic.md §25, §6.7). Reported when the live view is built. |
| `MTR-0081` | error | A `prompt` step names an input method nothing registered (`method: telepathy`). The step is skipped at load; the built-in methods are `chat`, `sign` and `anvil` (logic.md §6.6). |
| `MTR-0082` | error | A `prompt` step writes its answer to a persistent variable (`player.coins`, `server.shop.season`), or to a name that is not a run-local or a declared session variable (`session.<key>`; an undeclared one is `MTR-0063`). The step is skipped at load; a prompt answers into the run or the open view only (logic.md §6.6, views.md §3.4). |
| `MTR-0083` | warning | The GUI a prompt hid could not be shown again when the prompt ended: the server refused the window, or the GUI went away while the player answered. The player is told; a GUI that is gone ends its session (logic.md §6.6, §29). |
| `MTR-0084` | warning | A prompt's input method could not start for the player: the method is unavailable on this build (the `sign` editor, which needs Paper's client-only `openVirtualSign`, logic.md §29), the server refused an anvil, the method threw, or a `session.<name>` answer had no open GUI. The step takes its `else:`; rate-limited per code (logic.md §6.6, §29). |
| `MTR-0062` | warning | A currency file (`currencies/*.yml`, logic.md §18) was quarantined: it does not parse (no `integration`, a bad `decimals`, whether keyed by id or flat with the file name as the id), it is in the reserved `materione` namespace, or its integration rejected its keys when bound at apply. The message names both shapes a currency file may take. The rest of the pack loads. Fix the file, then reload. |

The M6 flow compiler and interpreter ([`logic.md`](logic.md) §5, §16) add three codes. Every one carries
the step path of what it is about (`behavior.2.do.0.then.1`) as its target:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0058` | error | A `call` step cannot be linked at load: it names a flow the resource does not declare, the flows call each other in a cycle (the message names the chain, `a -> b -> a`), the chain of nested calls is deeper than 16, or the flow it calls did not load. The rule that holds the call is skipped; flows are shared within one resource only. Declare the flow under `flows:`, break the cycle, or fix the flow's own problems reported beside it. |
| `MTR-0059` | warning | A running flow was ended by its budget (logic.md §5.3): more than 1,000 steps in one run, calls nested deeper than 16, the player already had 64 runs parked on a `wait` or `delay:`, or the platform could not schedule the run. The run ends; the server and other runs are unaffected. Reported at most once per second per rule. Simplify the flow, or find what floods the trigger. |
| `MTR-0060` | warning | A `${root}` in a template, expression or call argument is not a variable the rule's trigger provides (`${plyer.name}`). The step still loads and the value reads as empty at run time. The hint lists the known roots (a GUI's are `player`, `server`, `view`, `item`, `vars`, `click`, `layer`, `entry`, `close`, `page`, `slot`: the old `gui` root was replaced by `view`, views.md §3.7). A trigger that declares no variables is not checked. A read of an item-scoped variable (`vars.item.rpg.level`), or a `set_var` or `var` condition that names one, counts as a read of the `item` root: a trigger that provides no item (`player.join`, `place`) warns, because its run cannot name a stack (logic.md §38). A GUI declares the optional `item` root; `view.open` from an item run supplies it, while a command-opened GUI reads defaults and gets `MTR-0065` at run time. |
| `MTR-0063` | error | A `set_var`, a `var` condition or a `prompt` answer names a variable no pack declares (`shop:gems`, `player.gems`, `session.tab`), a scope that does not match the declaration (`server.shop.coins`), or a reserved scope word as a local name (`name: player`, `name: item`, `name: session`). The step is skipped at load; a typo never creates a key (a session variable is declared like the others, `scope: session`: views.md §3.4). Declare the variable in a `variables/` file of its pack, or fix the name. (Also the write refusal of `api.logic().variables()` for an undeclared id.) |
| `MTR-0064` | error | A value or operation does not fit the variable's declared type: a literal string into a number, `toggle` on a number, `add` on a boolean. Reported at load for literals, and the step is skipped. A template or expression is checked when it runs, and a value that does not fit fails the step (outcome `FAILED`). |
| `MTR-0065` | warning | A persistent variable could not be read or written at run time: the player holding a player variable is offline, an online player's value is unavailable on the calling thread without an acknowledged snapshot, the server store could not be written (the flush is retried on the next tick), or an item-scoped variable was read or written in a run or view with no item stack (once per variable per ten seconds, logic.md §38). Rate-limited; the action fails and nothing else changes. |

A step that fails while a flow runs is still `MTR-0023`: an action that returns `FAILED` outside a `require`,
an action that throws (always), and a condition that cannot be evaluated (the condition then counts as
false). A `FAILED` inside a `require` is control flow and appears only in the run trace.

The recipe registry ([`logic.md`](logic.md) §30, #222) adds four codes. The first is a load warning for a built-in
or addon recipe resource; the other three answer `instantiate`, and every one is a refusal or a warning on that
request, never a change to a file:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0085` | warning | A recipe resource does not load: its YAML does not parse, its template is malformed (an unknown key, a placeholder that names no parameter, a bad type or range), or the registry refuses it. The recipe is left out and the rest of the logic loads. Fix the named resource, then reload. |
| `MTR-0086` | error | `instantiate` refused a parameter: a name the recipe does not declare, a required one missing, a value that does not fit its type or range, or a variable that is not declared with the recipe's scope and value type. Every problem is listed at once, and nothing is expanded. |
| `MTR-0087` | error | `instantiate` refused an expansion: it does not validate under the flow compiler (the compiler's own problems follow it), or the recipe failed while expanding. Nothing is returned. A recipe author fixes the recipe; an author of a request fixes nothing here. |
| `MTR-0088` | warning | An expansion uses an action this server cannot run right now, such as a payment with no economy. The expansion is still returned, with the warning; the reason is the action's own availability reason. |

The live trace ([`logic.md`](logic.md) §32, #226) adds one code, which answers a subscription and never touches a file or a run:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0089` | warning | A live-trace subscription was refused: the server already holds its maximum of 8 concurrent subscriptions (`api.logic().traces().subscribe`), or one editor session already traces 4 GUIs (`logic.trace.subscribe`). Nothing is subscribed. Turn a trace off, in this editor or another, then try again; a closed editor or a lapsed 5-minute lease frees its slot. |

The GUI open canvas ([`gui.md`](gui.md) §11, #276) adds three codes:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0090` | warning | A raster layer of a GUI paints past the art cap, the box `x -424..599, y -243..780` around the screen (gui.md §11.2). The part outside is clipped; the layer is not skipped and the GUI still compiles. Move or shrink the layer. Reported once per layer, also for a layer that is entirely past the cap. |
| `MTR-0091` | error | An art tile of a GUI broke a font-provider limit at emit time (gui.md §11.3 rule 4): an ascent above its height, a width or height outside 1 to 256, or a top row above −243. The client would drop the pack's whole GUI font for one such provider, so this GUI is quarantined and nothing of it is emitted; the rest of the pack compiles. An internal error the art cap prevents for authored content: report it with the GUI that caused it. |
| `MTR-0092` | warning | A layer meant to be clicked (a `button`, or a layer a `gui.click` rule names with `layer:`) covers no container slot, for instance because it was drawn outside the container. The client reports a click outside the container without a position, so the layer is decoration only (gui.md §11.4); the layer is kept and drawn. Move it over a slot, or handle the click with `gui.click_outside`. |

Items as templates (§3.1, #203) add two codes:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0093` | error | A `template:` chain loops back on itself: an item based on itself, two items based on each other, or a longer ring through items and templates. The resource and every resource whose chain meets the loop are quarantined (the message names the path, `demo:b -> demo:a -> demo:b`); nothing else is affected. Change or remove one `template:` link in the loop, then reload. |
| `MTR-0094` | warning | A `template:` reference of an item names an id that is both a template and an item. The template wins (§3.1 precedence) and the resource still loads, but the link cannot reach the item of that id. Rename the template or the item so the reference names only one. |

The built-in packs (master architecture §7.3, #8) add two codes, both from the parse stage:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0095` | error | A folder in `content/packs` has the id of a built-in pack (today `materione`, which is reserved). A built-in pack ships inside the plugin jar and cannot be overridden, extended or replaced, so the whole folder is ignored: none of its resources load, and the built-in pack is unchanged. Reported on every run while the folder exists. Rename or remove the folder (and move its content to a pack of its own), then `/materione reload`. The same code is returned by the authoring API when a pack is created with such an id, and by an authoring transaction for every operation addressed to a built-in pack (built-in packs are read-only); nothing is written. |
| `MTR-0096` | error | A built-in pack could not be read from the plugin jar: its entry in `builtin-packs/index.txt` has no `pack.yml`, the index cannot be read, or the pack's id is not a valid pack id. The pack is left out and the server runs without it; what depends on it (`/materione browse`) says its GUI is not live. A damaged or half-replaced jar is the usual cause: reinstall the plugin. A built-in *document* that does not parse or validate is quarantined with the ordinary codes (`MTR-0007` for a YAML error, `MTR-0008` for a schema error), not this one. |

| `MTR-0097` | error | A GUI's `container:` is not a supported container id (the value names no profile, or it is not a string). The GUI is quarantined and the rest of the pack compiles; the file is not changed. The message names the value and lists the supported ids (`chest_1` .. `chest_6`, `hopper`, `dispenser`). A GUI without any `container:` is a schema error (`MTR-0008`) instead. Built in #290 ([`gui.md`](gui.md) §12.4). |
| `MTR-0098` | error | A GUI's container profile names a window this server cannot create: its `open` is an `InventoryType` the Paper API does not have or cannot create, or a size the inventory API does not accept (a multiple of 9 from 9 to 54). The open is refused before the viewer's current window changes; the GUI stays live and the rest of the server is unaffected. Built in #292 ([`gui.md`](gui.md) §12.6); the profiles shipped today never trigger it. |

**Reserved for GUI containers beyond the chest** ([`gui.md`](gui.md) §12.4, #286, scope approved by the owner): `MTR-0099` an input slot on a slot the client refuses items for (warning; phase 2), and `MTR-0100`, which the owner has since given to the crash-safe input design below. `MTR-0099` is not emitted yet; `MTR-0100` is emitted since #310 (below). No other change may take either. `MTR-0097` was defined by #290 and `MTR-0098` by #292.

Crash-safe input ownership ([`gui-input-durability.md`](gui-input-durability.md) §5.9, #247; the owner chose to start the block at `MTR-0100` on PR #303) takes `MTR-0100` to `MTR-0103`. Row L (#309) assigned and emits `MTR-0101` and `MTR-0102`; row P (#310) **assigned and emits `MTR-0100` and `MTR-0103`**, so the block is complete and no other change may take any of the four.

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0100` | error / warning | This platform lacks checkpoint support for crash-safe input slots ([`gui-input-durability.md`](gui-input-durability.md) §5.8), so a `durable: required` input layer is **refused**: the layer renders, its slots accept nothing, the click is cancelled and the player gets a one-line message; `best_effort` layers are untouched. The message names the failed check: player-data saving is disabled (`spigot.yml` `players.disable-saving`), the escrow directory `storage/escrow/` is not writable, the escrow ledger did not start (the `escrow-ledger` boot phase degraded), or the platform is not one whose save ordering was read. An **error** while a loaded GUI has a `durable: required` layer, a **warning** otherwise. Computed after content load and re-checked on every reload; published to `/materione doctor`, and reported again only when the failed check or the severity changes. Fix the named check, or set the layer to `best_effort`. Built in #310. |
| `MTR-0101` | warning | A player's crash-safe-input escrow state is unreadable, so that player's strict input transfers are refused and **nothing is returned or deleted** for them. Causes, named in the message: the ledger file `storage/escrow/<uuid>.ledger` is corrupt (a bad record before its end; it is renamed to `<uuid>.ledger.corrupt-<millis>`, never deleted), it is a newer version than this build reads (left untouched), a `.corrupt-*` file of an earlier quarantine is still beside it, it could not be read (permissions, a failing disk; retried the next time the player loads), or the pre-login preload did not finish within 5 s. The state is re-derived from the files on every load, so it survives a restart: the player stays refused until an admin resolves it by hand (inspect the preserved file, then move any `.corrupt-*` file out of `storage/escrow/`); admin tooling is a follow-up. Reported at most once per player per minute. Built in #309 ([`gui-input-durability.md`](gui-input-durability.md) §12, row L). |
| `MTR-0102` | warning | A strict input transfer was refused because it could not be recorded: a ledger append failed (disk full, permissions, a failing disk), so an exit decision could not be made durable. The click did nothing and the player was told. Fix the disk or the permissions of `storage/escrow/`; the next transfer retries. Reported at most once per player per minute. Row L emits it for the ledger append; row P emits it for an account that cannot be encoded or is over its cap (the same refusal). Built in #309. |
| `MTR-0104` | error | A transaction cannot be reverted ([`codemode.md`](codemode.md) §10, #344): the id is unknown or malformed, or its record is past the retention rule (the newest 100 transactions, 32 MiB in all, 4 MiB for one; the apply's result said `revertible: false` when the record was never kept), or the record cannot be read, or the server keeps no transaction journal. Nothing was written. A revert refused because a document changed since is `MTR-0034` for that document, not this code. Built in #344. |
| `MTR-0103` | warning | Recovery on join could not return every stack in a player's escrow account because their inventory was full: the stacks stay **owed** in the account (never dropped into the world), and the player is told how many, with `/materione claim` to collect them. Reported once per join with the count; it covers stacks adopted from a crash-era `gui_inputs` journal as well. The account is not lost: the next close of a window, the next join and `/materione claim` each retry. Built in #310. |

The GUI runtime ([`logic.md`](logic.md) §21, #214) takes no new code. A GUI's `behavior:` is compiled in the
GUI type's diagnose stage, so `MTR-0021`, `MTR-0057`, `MTR-0058` and `MTR-0060` appear for GUIs with the same
meaning and step paths as for items (`gui.validate` returns them for a `saved` or `yaml` source). `MTR-0021`
(a rule that cannot be read, warning) also covers a trigger filter the trigger's schema rejects (an unknown
`click:` kind, a `slot:` that is not a whole number, a `gui.tick` with no `every:`), a `behavior:` or `flows:`
section of the wrong shape, and three warnings on a rule that loads and never runs: a `layer:` that names no
layer of the GUI or a hidden one, a `slot:` outside the container, and a trigger no GUI fires.

The `rule` content type ([`logic.md`](logic.md) §37, #327) takes no new code either. A rule document's `behavior:` goes through the
same flow compiler, so `MTR-0021`, `MTR-0057`, `MTR-0058` and `MTR-0060` mean what they mean for an item, with step paths. The
cases a rule document adds are `MTR-0021` warnings that leave its siblings and the document live. Two skip the one rule: a
`type:` that names an entity type this server does not have, and a `cause:` that names a damage cause it does not have. The third
loads the rule and says it never runs: its trigger is one no rule document fires (a `click`). A document whose `behavior:` is not a
list, or whose `flows:` is not a mapping, is not a rule document: it is reported with `MTR-0008` ("failed to parse as rule"),
is left out of the live shadow, and the rest of its pack loads.

The GUI open commands ([`logic.md`](logic.md) §23, #215) add four codes. A malformed `open:` block (a non-mapping,
an unknown key, a bad command name, an argument of an unknown type) is `MTR-0021` at `open`, like a malformed
`behavior:`. The other problems of the block are these. Since #330 they apply to the `command` content type as well
(logic.md §40): its names, arguments and gate are the same block compiled by the same code, so a command document keeps these
four numbers and says `command`, or the document's id, where an `open:` block says `open`:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0066` | warning | An `open.args` (or a command's `args`) entry cannot be read as its declared type: a `default:` that is not a whole number for an `int`, not a number for a `number`, not `true` or `false` for a `boolean`, not one of the `suggest:` values for a `choice`. The default is dropped and the argument keeps its other settings. A `choice` with no `suggest:` list reads as a `string`, with the same code. Fix the default or the list. |
| `MTR-0067` | warning | An open command, or a name a command document declares, cannot be registered because it is already a command: vanilla, another plugin, another GUI's open command, or another command document's name. Paper would let a main label override it, so the alias is skipped before anything is registered; the GUI's other aliases and `/materione gui open` still work, and a document's other names still run it. The earlier claim keeps the name: GUIs' aliases claim first, then command documents in the order the pipeline met them, so a document is never the one that shadows. A document all of whose names are refused claims nothing (its quarantine). Rename one of the two. Reported at boot and at each reload that sees the conflict. |
| `MTR-0068` | error | A GUI's `open.requirement` (or a command document's `requirement`) does not load (an unknown condition, a malformed expression, a broken predicate). The open or the command fails closed: every sender without the bypass node `materione.gui.bypass.<pack>.<id>` (`materione.command.bypass.<pack>.<id>` for a command) is refused, so a broken check never grants what it guards. Fix the condition named beside it. |
| `MTR-0069` | warning | A content swap asked for a server data reload to add an open command, or a command document's name, to the live tree, or to rebuild one whose argument names or types changed (logic.md §23, decision 15), and the reload did not put it there. The alias is not in the tree until the next restart, and no further reload is asked for it until the next COMMANDS event. Restart the server to apply it. |

The `command` content type ([`logic.md`](logic.md) §40, #330) takes no new code either. The flow compiler checks its `do:` and
`flows:` with the codes a host's rules get (`MTR-0021`, `MTR-0057`, `MTR-0058`, `MTR-0060`), at the paths the author wrote (`do.1`,
`flows.thank.0`, `requirement`, `deny.0`). The cases a command document adds are `MTR-0021` warnings on the document that leave
its siblings and the document's valid names live: a name that is not `[a-z0-9_-]+`, a malformed argument or permission, a `console:`
that is not a boolean. Two keep the document out of the command tree: one with no usable name, and one with no `do:` step that
loads (a command that did nothing must not claim a name). A document whose `do:` is not a list, or whose `flows:` is not a mapping, is
not a command document: it is reported with `MTR-0008` ("failed to parse as command"), is left out of the live shadow, and the rest
of its pack loads.

---

The M6 dynamic GUI layers ([`logic.md`](logic.md) §6.3, §24, #216) add four codes. Each names the layer or field it is
about, so the editor opens it:

| Code | Severity | Meaning and recovery |
|---|---|---|
| `MTR-0070` | warning | A GUI item layer names an item source the server does not know, or the source rejects its parameters (a head with two skins, a player slot that is not one of six). The layer is left out and the rest of the GUI shows. Optional integrations are not this case: while their plugin is absent the layer shows a barrier (`MTR-0072`). Fix the source's spelling or parameters. |
| `MTR-0071` | warning | The GUI's `refresh:` clock is not a whole number of ticks of at least 1. The GUI does not refresh on a clock; `view.refresh` and reloads still update it. Write `refresh: 20`, for example. |
| `MTR-0072` | warning | At render, a GUI item's source could not produce an item for the viewer: an unknown player's head, a missing live item, an optional plugin that is not installed. The slot shows a barrier whose lore is the reason. Rate-limited per layer. |
| `MTR-0073` | warning | At render, a dynamic GUI layer's condition or template failed. The condition counts as false, so the layer is hidden; a template renders its fallback, and an amount that is not a number shows 1. A missing or failed rich-title transport also uses this code: a dynamic-visual window is refused or closed rather than using a stale title and click policy (logic.md §6.4). Rate-limited per layer. |

**SDK diagnostic codes** ([`codemode.md`](codemode.md) §6 phase 2, §3.9; #339). The code-mode SDK core runs in the
editor, not in the plugin, and raises its own diagnostics for what a *program* does wrong while it runs. They are
`SDK-####`: the same stable-API rule as `MTR-####` (never reused, never renumbered, a change of meaning is a new
code), the same shape (`{code, severity, message, hint, source}`, where `source` is the program line), and they
share the namespace only in this table. The editor's test compares the table in `webui/src/lib/codemode/core/diagnostics.ts`
with this one. An error ends the run with no operations (a program that fails at line 40 has changed nothing); a
warning does not.

| Code | Severity | Meaning and recovery |
|---|---|---|
| `SDK-0001` | error | The program threw (a `TypeError`, a thrown string, anything that is not one of the SDK's own diagnostics). The message is what it threw and `source` the line it threw from. Fix the program. |
| `SDK-0002` | error | The program called `m.fail(message)`: its own, deliberate report that it cannot do the task (a missing asset, a missing primitive). The message is the program's. |
| `SDK-0003` | error | A call on `m` or on a handle after the run ended (a continuation kept a handle past the program's return). Nothing is staged after `finish`; the result is unchanged and the diagnostic is reported separately. |
| `SDK-0004` | error | The program writes to a second pack. A program is one transaction in one pack (codemode.md §5.4, decision C12); split the change into two programs. Reads of any pack are fine. |
| `SDK-0005` | error | A limit of the run: more staged operations than the transaction takes (200), more edits in one operation (256), more distinct documents touched (50), more reads than the budget or more bytes read than the budget, a summary or a log past its size. The message names the limit; the hint says what to do (usually: split the program, or read less). |
| `SDK-0006` | error | The member needs a session capability the connected server does not advertise (`codemode` for any write, `logic` for rules). Such a member is also absent from the generated types, so this is reached only by a call that bypasses them. |
| `SDK-0007` | error | No such resource: `m.ref.<type>("pack:id")` or `m.edit(...)` named a resource the stored state does not have. The hint names the nearest existing ids. A resource this program creates is found by its handle, not by a read. |
| `SDK-0008` | error | The pack does not exist, or it is a built-in pack (read-only, master §7.3). Raised when the program first stages into it. The hint names the nearest packs. |
| `SDK-0009` | error | A value cannot be written to a document: a function, a non-finite number, `undefined` in a list, a non-plain object, or a value (a trigger, a recipe) that is not data. The message names the field path. |
| `SDK-0010` | error | A read was refused: the server answered an op the SDK made with an error (`serverCode` carries the plugin's `MTR-####` when it gave one), or answered without what the SDK needs. The message names the op. |
| `SDK-0011` | error | An asset the program references with `m.ref.asset` is not in the pack, found when the run ends. The hint names the nearest assets. Uploading is the owner's: a program cannot. |
| `SDK-0012` | error | An argument is not valid: an id outside the server's grammar (2 to 64 of `a-z`, `0-9`, `_`, `-`), a parameter the registry entry does not have, a trigger no host of that type fires, a step list that holds a non-step, a wrong arity for an expression function, an operation on a document the program deleted. The message names the call and the hint the valid choices. |
| `SDK-0013` | error | The resource or its path is already staged by this program. |
| `SDK-0014` | error | The program's return value cannot be returned: it is not data, or it is larger than the bound (16 KiB). Summarize in the program. |
| `SDK-0015` | warning | A formatted-text value passed to `m.mm` has a `<` that never closes with `>`. The text is staged as given. |
| `SDK-0016` | warning | The program used a registry entry the server reports as unavailable here (an economy action with no provider, a transfer with no proxy). The step is staged; it will not run until the server is configured. |
| `SDK-0017` | warning | The server warned while expanding a recipe for `rules.instantiate`. The expansion is staged; the message is the server's. |

**Checker diagnostic codes** ([`codemode.md`](codemode.md) §6 phase 1, §5.1, §3.10; #342). The type-check Worker answers a
program's TypeScript diagnostics under their own codes (`TS####`, with the compiler's meaning, not documented here) and
raises four of its own, `CHK-####`, under the same stable-API rule and shape (`{code, severity, message, hint, line,
column}`, where `line` and `column` are positions in the program as written, 0 when there is none). They are errors:
the program does not run. The editor's test compares the table in `webui/src/lib/codemode/typecheck/types.ts` with this one.

| Code | Severity | Meaning and recovery |
|---|---|---|
| `CHK-0001` | error | The program uses a construct the checker refuses whatever the types say: a `@ts-nocheck`, `@ts-ignore` or `@ts-expect-error` comment (it would switch the check off), an ambient `declare`, a `namespace` or `declare global` (it could conjure a global the surface does not have), an `import` or an `export` (a program is a script body, not a module). Fix the type error instead of silencing it; the program has one global, `m`. |
| `CHK-0002` | error | The program (65,536 characters) or the generated declarations (1 MiB) is larger than the checker takes. Split the work into more than one program. |
| `CHK-0003` | error | The check passed its wall-clock deadline (5 s once the checker is up) and its Worker was terminated. Simplify the program: deeply nested or recursive types and very large literals are what costs. The next check boots a fresh checker. |
| `CHK-0004` | error | The checker could not run: its asset did not load within 20 s, or its Worker failed. Reload the editor; if it persists, the host is not serving the checker's static file. |
| `SBX-0001` | error | The program used more than 1000 ms of engine CPU time (waiting on the editor does not count). The run ended, nothing was staged, and the sandbox was discarded. Avoid unbounded loops; stage the work directly. |
| `SBX-0002` | error | The program used more memory than a run may (64 MiB cap on the engine memory). Work on a page of the data at a time. |
| `SBX-0003` | error | The engine lost its stack to recursion (QuickJS stack 256 KiB). Ordinary deep recursion is the program's own SDK-0001; this is the engine-level case. Use a loop. |
| `SBX-0004` | error | The program made more reads than a run may (100) or the answers were larger than 2 MiB, as the host counted. Read a list once and filter it in the program. |
| `SBX-0005` | error | A read was not answered within 5 s, or the seal within 20 s. Try again and read less. |
| `SBX-0006` | error | The sandbox held the run past its wall-clock backstop (10 s with no editor answer outstanding, 60 s in all) and was destroyed. Simplify the program. |
| `SBX-0007` | error | The staged operations are more than 200, touch more than 50 documents, or are larger than 256 KiB, as the host counted them. Split the work into more than one program. |
| `SBX-0008` | error | The logs (16 KiB) or the return value (64 KiB) are larger than a run may produce. Log and return summaries, not documents. |
| `SBX-0009` | error | The program never finished: it awaits something that cannot settle. Await only the SDK reads. |
| `SBX-0010` | error | The sandbox sent a message, an op or a result the host refuses (a malformed message, an op outside the SDK reads, a second seal, an oversize payload). The sandbox was discarded; run the program again. |
| `SBX-0011` | error | The sandbox could not start: its static files did not load or its engine did not become ready within 10 s. Reload the editor; if it persists, the host is not serving the sandbox's files under sandbox/. |
| `SBX-0012` | error | The program could not be run (it was not a checked program, or the engine failed). Run it again. |

---

## 6. Platform isolation layer

`platform/` is the only module that knows a server version exists. It exposes:

- a **PlatformCapability descriptor** — which data components exist, which ItemModel features
  exist, display entity behaviors, equipment slots, dialogs API, packet access — resolved once
  at bootstrap (§1.1) and injected everywhere;
- versioned implementations behind it (one implementation per supported server line, selected
  by the probe);
- capability **gates** used by validation level 4 ("this resource needs 1.21.6 dialogs") and by
  the web editor for feature hints.

Mojang churns components every release; blast radius of an update = one implementation + one
descriptor delta. `content/`, `behavior/`, `pack/` consume capabilities, never versions.

**Dialogs (#6, proposed correction):** `PlatformDescriptors` advertises `DIALOGS` on the floor today.
Install it only after the modern adapter can link the complete show/response API, independent of the
capability for registry paintings. Even the inspected 1.21.6 Paper API lacks those classes. Compile
and edit inline dialogs on every supported server; gate presentation, not content ([dialogs.md](dialogs.md) §§2, 9–10).

### 6.1 The text pipeline (master §5.7)

Authored player-visible text reaches Adventure components through one entry point,
`platform/text/MaterioneText`. Item names and lore, block and furniture item names, furniture
labels and storage titles, painting titles and authors, backpack titles and the `message`
action all call it. Adventure lives
only in `platform/` and above, so the pipeline does too.

```
 stored string ─► legacy bridge ─► MiniMessage (style subset + Materione tags) ─► emoji pass ─► Component
   "&6Ruby"        "<gold>Ruby"      gradient · color · b/i/u/st/obf · reset         ":heart:"
   "<b>Ruby"       (unchanged)       glyph · g · shift · effect/e
```

1. **Legacy bridge.** `&`- and `§`-codes become MiniMessage tags with legacy meaning: a color or
   `&r` closes every tag the bridge opened, and decorations open inside the current color. Tags
   the author wrote are never closed by a legacy code, so `<effect:…>&cHot</effect>` keeps its
   span. A string with no legacy code passes through unchanged.
2. **MiniMessage**, with a closed tag set: colors, decorations, `gradient`, `rainbow`,
   `transition`, `reset`, `font`, plus Materione's resolvers. Click, hover, insertion, selector,
   NBT and translation tags are not registered, so authored text cannot carry commands or
   lookups. An unknown or unresolvable tag stays literal text, which keeps the fail-soft rule:
   an unknown glyph id, a denied glyph or an unknown effect renders as written and never throws.
3. **Materione tags.** `<glyph:id[:colorable]>` / `<g:…>` insert the glyph's codepoint (forced
   white unless `colorable`, so a surrounding color or gradient does not tint the bitmap),
   `<shift:N>` inserts space-provider characters, and `<effect:pack:id>…</effect>` (alias
   `<e:…>`) colors its content with the effect's shader signal. These are the same semantics as
   runtime-systems §6.
4. **Emoji pass.** `:name:` placeholders, and colon-less placeholders, that name an emoji glyph
   are replaced inside the resulting text nodes. The replacement inherits the node's style.

Callers that need item styling wrap the result with `ItemText.nonItalic` (vanilla renders names
and lore italic by default). Lore keeps vanilla's dark purple as the default color. A surface
that only takes a legacy string gets `MaterioneText.legacySection(component)`: `§x` hex runs,
with a gradient degrading to one color per character.

**A part shown as written.** A template rendered for display marks each value a player may control with `LiteralText`
(logic.md §47). `parse` replaces each marked part with a token before the legacy bridge, parses the rest, runs the emoji pass,
and puts each part back as plain text in the style around it, so no tag, `&` code, glyph marker or emoji in it is read.
`parseData` does the same. Text that players type themselves (chat,
signs, books, anvil renames) is not authored content: `GlyphText.resolveComponent` still
resolves only glyph markers in it and never parses MiniMessage.

**Painting titles and authors** reach the client as text components by two paths, and both
parse with `MaterioneText.parseData` (no glyph or effect registries):

- *Datapack path (floor).* `content/` has no Adventure, so `PaintingType` asks the emitter:
  `PackEmitter#textComponent(String)` returns the JSON form of an authored value. `PackCompiler`
  takes the converter in its constructor, and the plugin passes `MaterioneText::componentJson`.
  Text without formatting stays a plain JSON string, so existing packs compile byte-identically.
  Formatted text becomes the component tree (Adventure's JSON). The default, for compiles without
  the plugin (tests, tools), keeps the stored string. The converter hands over JSON *text*, and
  `pack/` parses it with its own Gson. The plugin jar relocates Gson, while Adventure's serializers
  use Paper's own, so no Gson type may cross between the two. A converter failure ships the stored
  string instead of failing the run (D6).
- *Registry path (26.x).* `:modern`'s `PaintingRegistrar` calls `MaterioneText.parseData`
  directly, which is why `:modern` depends on `:platform` (§11).

Compiled output must not depend on live runtime state (D7), and the glyph registry of the
previous apply is exactly that. So glyph, effect and emoji markers stay literal in painting text.
A shader effect could not animate a painting tooltip anyway.

---

## 7. Persistence layout

| Data | Home | Notes |
|---|---|---|
| Content (source) | `content/packs/` files | canonical (D1) |
| Generated artifacts | `generated/` | disposable, deterministic (D7) |
| Placed blocks/furniture | **chunk PDC** (CustomBlockData + MorePersistentDataTypes) | lives and dies with the world; no external DB to desync |
| Placement index (accelerator) | `generated/index/` | rebuildable by chunk scan (self-healing); never load-bearing truth |
| Player state (HUD values, cooldowns, menu prefs) | player PDC; cross-server behind a storage interface (local default; Redis/SQL adapters later) | single-server works with zero setup |
| Declared player variables (logic.md §3) | player PDC, `materione:var.<pack>.<key>` | travels with the player's data; the `VariableStore` port takes cross-server adapters (#25) |
| Declared server variables (logic.md §3) | `storage/variables.json` | runtime state, not content; written atomically (temporary file, then rename) on a 5-second debounce and on disable |
| Web sessions, audit log | `storage/` | survives restarts, inspectable |
| Allocation table | `storage/allocation.bin` | **durable, operator-backed-up** — append-only; tombstones are unrecoverable truth (D7, §4.4) |
| Crash-safe input escrow ([`gui-input-durability.md`](gui-input-durability.md) §5.3) | the **account** in the player's PDC (the same file replace as the inventory); the **exit ledger** in `storage/escrow/<uuid>.ledger`, one per player | **durable, back up with `storage/`** — runtime state of `durable: required` input slots, not content (D1). The ledger is append-only, written on the IO executor (never a region thread, D8), compacted after `escrow_retention_days`; an unreadable one is renamed `<uuid>.ledger.corrupt-<millis>` and kept, never deleted (`MTR-0101`). Restore `storage/` and the player data from the same backup: a player-data backup older than `escrow_retention_days` can bring consumed items back |
| Custody keyed/stack holders and joint transfer (§15) | keyed account byte arrays under `materione:custody-<sha256>` in the owning player's PDC; stack `custody-id` and `custody-account` in that stack's PDC; one reserved shared transfer ledger in `storage/escrow/` | no content mirror. Keyed/stack accounts are the existing versioned/CRC account codec; the shared ledger uses one v3 `TransferIntent` (including the opaque stack) and `TransferDone` with the consume ledger's fsync/torn-tail/quarantine path. Restore player/stack data and `storage/` together |

World-attachment rule: if data must survive a world copy/restore and die with the world, it
belongs in chunk PDC — not in a database, not in `generated/`.

### 7.1 Settings & storage migration (format evolution)

Two more formats evolve with the plugin and need declared migration chains, same as content
schemas (master §5.5):

- **`settings/` files** carry a `version:` key; the loader migrates forward through a declared
  chain, preserving unknown keys (lossless round-trip, master §5.6) so a downgrade doesn't
  destroy newer settings. Unmigratable (too-old) settings → diagnostic + load defaults beside
  the old file (`.old`), never a crash.
- **`storage/` records** (allocation table, sessions, audit log) are versioned containers;
  readers accept N-1 versions. The allocation table container format is especially frozen:
  its schema changes only additively, because its integrity is world-safety-critical.

World-attachment rule: if data must survive a world copy/restore and die with the world, it
belongs in chunk PDC — not in a database, not in `generated/`.

**Settings keys.** `settings/settings.yml` is written with these defaults on first boot. The file is
produced by the YAML dumper, so it carries no comments; this table is the reference.

| Key | Default | Meaning |
|---|---|---|
| `debug` | `false` | Verbose diagnostics. |
| `default_currency` | `materione:money` | The currency the money actions use when a step names none (logic.md §18). An id that names nothing defined falls back to `materione:money`. |
| `delivery_host` / `delivery_port` | `0.0.0.0` / `8090` | Bind address of the self-hosted pack server. |
| `delivery_public_host` | blank | Host written into pack URLs (set it for remote players). |
| `editor_enabled` / `editor_mode` | `true` / `cloud` | Editor on or off; cloud relay or `local`. |
| `editor_host` / `editor_port` / `editor_file_watcher` | `127.0.0.1` / `8089` / `true` | Local editor listener. |
| `relay_base_url` | `https://editor.materione.com` | Cloud editor relay. |
| `transfer_host` | blank | Target host of the 1.20.5+ transfer packet used by `connect`. Blank means the packet is off and `connect` is unavailable (logic.md §18). |
| `transfer_port` | `25565` | Target port of the transfer packet. Must be 1 to 65535. |
| `transfer_mode` | `packet` | `bungeecord` selects the BungeeCord/Velocity plugin channel for `connect` instead of the packet. |
| `escrow_fsync` | `true` (optional; not written to a fresh file) | Crash-safe input slots (gui-input-durability.md §5.3): force each escrow-ledger append to disk (`force(false)`). Protects against power loss only; a process crash needs no `fsync`. It runs on the IO executor, never on a region thread. |
| `escrow_barrier_cooldown_seconds` | `5` (optional; not written to a fresh file; clamped to 1 to 300) | The tier-3 barrier of crash-safe input slots (gui-input-durability.md §5.4, row B): the minimum time between two `Player.saveData()` calls for one player, which are made only while an exit that carries an effect waits for its acknowledgment. Every fruitless cycle doubles it, up to 5 minutes. This is the one synchronous IO on an owner thread (the D8 exception); the read-back of the saved file runs on the IO executor. |
| `world_verbs_max_radius`, `world_verbs_max_blocks_per_run`, `world_verbs_max_particles_per_step`, `world_verbs_max_particles_per_run`, `world_verbs_max_launches_per_step`, `world_verbs_max_launches_per_run`, `world_verbs_max_drop_stacks_per_run` | `4`, `2048`, `500`, `2000`, `16`, `16`, `128` (all optional; not written to a fresh file) | The caps of the entity and world verbs (logic.md §41): the largest `break_blocks` radius (1 to 8; a step names at most (2r+1)^3 blocks) and the per-run and per-step ceilings of blocks, particles, projectiles and dropped stacks. A value that is not a whole number in its range falls back to its default with `MTR-0121`. |
| `protection_mode` | `both` (optional; not written to a fresh file) | How the protection port and the event path combine for the verbs that change the world (protection.md §4, logic.md §43): `event` (only the event path, the behavior before the port), `port` (only the port, which also lifts the Folia refusal `MTR-0119`), `both` (the port answers first and denies early, then the event path runs for a player's action). Case-insensitive; any other value falls back to `both` with `MTR-0123`. Read at start. |
| `protection_no_actor` | `ask` (optional; not written to a fresh file) | Whether a change with no actor (`as_player: false`) is put to the protection providers (`ask`) or let through unasked (`allow`). Any other value falls back to `ask` with `MTR-0123`. Read at start. |
| `escrow_retention_days` | `30` (optional; not written to a fresh file; minimum 1) | How long an acknowledged exit's decision is kept in `storage/escrow/<uuid>.ledger` before compaction may drop it: how old a restored player-data backup may be before consumed entries could come back. |

### 7.2 Usage metrics (bStats) and the opt-out

The plugin reports anonymous usage statistics to [bStats](https://bstats.org) under plugin id
`34981`. The payload is bStats' standard set: server software name and version, Java version,
OS name, architecture and version, CPU core count, online player count and online mode, plugin
version, a random server UUID, and the custom chart below. Materione adds no other data; bStats
owns the full field list and its data policy.

- **Custom chart:** `editor_transport` (a Simple Pie on bstats.org with the same id) reports the
  transport this boot was configured with: `cloud` (the relay, the default), `local` (the direct
  listener), `disabled` (`editor_enabled: false`), or `unknown` (settings did not load). It is
  read once at boot, not live.
- **Opt-out:** set `enabled: false` in `plugins/bStats/config.yml`. That file is bStats' global
  switch, shared by every bStats-using plugin on the server, and bStats creates it on first start.
  With it disabled, bStats starts no scheduler and sends nothing.
- **Fail-soft:** `MaterionePlugin` starts metrics after the bootstrap phases, through a wrapper
  that turns any failure into a `bStats metrics unavailable` warning; enable always continues.
- **Automated servers never report:** the harness and the agent probe write `enabled: false`
  into their server workspaces before boot (build.md §7; `docs/probe.md`).

---

## 8. Failure semantics summary (per subsystem)

| Subsystem | Failure | Behavior |
|---|---|---|
| Parse | malformed YAML | file quarantined, diagnostic with line/column |
| Validate | broken reference | resource quarantined + hint |
| Allocate | namespace exhausted (e.g. note-block states) | build diagnostic with per-type guidance; pack loads without the resource |
| Allocate | table lost/corrupt | rebuild offered as audited admin action with warning; never automatic (§4.4) |
| Compile | compiler bug / OOM | pipeline aborts cleanly, live state untouched (staging never half-written) |
| Apply | exception mid-swap | rollback to shadowed previous registries; diagnostic |
| Apply | restart-required changes present | staged for next boot, listed in pre-apply report + doctor; never silently "live" |
| Deliver | upload failure | content live, delivery retried; `/materione doctor` shows state |
| Runtime | ECA action throws | per-invocation diagnostic, rate-limited log |
| Editor transport | relay unreachable | direct-mode fallback offered; editing queues locally via watcher |
| Addon | throws during registration | addon quarantined, rest load |

The one-line rule: **the server stays up, the diagnostics say why, and nothing is half-applied.**

---

## 9. Performance budgets (architecture-level, verified in CI benchmarks)

**Proposed for #6, not measured:** median ≤ 1 ms for the bounded 32-input/64-button frame + offer,
≤ 50 µs for accepted bounded ingress before the entity hop. Report mapping/send separately; include a no-payload-access
drop test and retained memory limits ([dialogs.md](dialogs.md) §§6.3, 13.1). Shared view scheduling retains its existing budgets.

| Operation | Budget | Notes |
|---|---|---|
| Full reload (100 packs, warm cache) | < 10 s wall, 0 main-thread stalls > 50 ms | pipeline fully off-thread |
| Targeted reload (1 resource) | < 1 s to apply | incremental compile via fingerprints |
| Item resolve (registry map hit) | < 1 µs | in-memory map lookup by namespaced key |
| Item detect (held stack, cold) | ~10–50 µs | PDC tag read; cached against the stack's identity hash to avoid repeat reads |
| Inventory scan pass (updater) | amortized, < 1 ms per player per pass, batched & throttled | full open-inventory scans are the expensive path; never per-tick |
| Custom block place/break handling | < 200 µs on region thread | event handler + PDC write |
| Pack build (5k assets, warm) | < 30 s, cache-hit no-op < 100 ms | deterministic hashing |
| Editor save round-trip | < 2 s end-to-end | save → validate → targeted apply → confirm |
| Transaction dry run, `references` stage (#357) | ≤ 1 s on a 4,000-resource pack, linear in the pack's documents | `AuthoringTransactionReferencesTest.theStageCostsMillisecondsOnAPackOfThousandsOfResources`; measured ~0.5 s warm on Windows (the directory walk and one stat per document dominate; a document is parsed again only when its size or mtime changes, the first time from the last run's parse). A pack of a few hundred documents costs tens of ms |
| Flow dispatch (rule gate + interpreter, a 10-step flow, actions excluded) | ≤ 0.5 ms p99 | `FlowDispatchPerfTest`; logic.md §5.3 |
| Crash-safe input slots: encoding a 27-stack escrow account on the owner thread; one strict click (the whole tier-1 step) on a 27-entry account; a nine-slot shift | ≤ 200 µs; ≤ 1 ms; ≤ 2 ms (medians) | `EscrowPerfTest`; the owner thread does memory only (no file, no wait: `EscrowIoBansTest`); gui-input-durability.md §8, §12 row P |
| Custody holder resolution and joint transfer planning | one PDC account read per holder; one source and one destination owner step; all ledger append/fsync/read-back IO remains on the existing queue | `JointTransferPropertyTest`, `PaperEscrowCrashIT` transfer rows; `EscrowBarrierBansTest` holds the single save call, and `EscrowIoBansTest` holds owner/runtime separation |
| Crash-safe input slots, tier 3: `Player.saveData()` calls by the barrier | at most 1 per player per `escrow_barrier_cooldown_seconds` (default 5 s), backing off to 1 per 5 min while the disk does not confirm; only while an exit that carries an effect waits; none for a plain `custody.consume` (the trash slot) | `BarrierBookTest` and `BarrierBookPropertyTest` hold the limit and the narrowness, `EscrowBarrierBansTest` the single call site; the read-back and DONE append are IO-executor work (`EscrowReadBackTest`, `EscrowReadBackStressTest`); gui-input-durability.md §5.4, §12 row B. The save's own cost is the platform's per-player autosave cost, not measured in CI (row H's IT observes it) |
| GUI refresh pass (50 open windows × 54 dynamic slots, every 20 ticks: each window's render and diff) | ≤ 2 ms per pass, best of three | `DynamicSlotsPerfTest`; measured 0.43 ms; logic.md §6.3, §24. The Bukkit stack build of a changed slot is outside the budget |
| A variable write that no view reads | ≤ 250 ns added to the write (one index lookup), best of five rounds | `ViewReadsIndexTest`; measured about 5 ns; views.md §5.7. The observer's own call is timed, not the store behind it |
| A variable write that one view reads, one viewer | ≤ 2 µs to match, mark dirty and call the wake hook (render excluded), best of five rounds | `ViewReadsIndexTest`; measured about 35 ns; views.md §5.7 |
| Fan-out: a `server` write read by one definition with 200 viewers | ≤ 100 µs on the writer's thread, best of five rounds | `ViewFanOutPerfTest`; measured about 3 µs; views.md §5.7 |
| Automatic renders per viewer per tick | ≤ 1, whatever the writes (an explicit refresh is not counted); a kind's `minInterval` holds a later wake back | `ViewSchedulerTest` on a virtual clock (a hundred writes in a tick, the interval, a write during a render, a frozen frame); views.md §5.4, §17.8 |
| Idle viewer; a `predicate` kind's candidate while nothing it reads changes | 0 wakes, no queued task | `ViewSchedulerTest`; views.md §5.7 |
| Memory per viewer added by the model; a candidate record | ≤ 512 B each (the session instance, the dirty bit, the tick of the last automatic render and the instance id; a candidate with its registry entry) | `ViewFootprintTest` (heap deltas over 20,000 objects); views.md §5.7 |
| A world-event handler (`entity.hit`, `entity.kill`, `player.hurt`, `player.join`, ...) when no rule of any host answers the trigger | ≤ 250 ns per event | `WorldEventGateTest`; measured about 3 ns. The listeners are registered once and each handler's first act is one lookup in the live shadow's `WorldRules` view; it returns before it reads the event, a stack or the world. A trigger some rule answers pays the context build and the flow dispatch (the row above), only for the events that rule filters in; logic.md §37 |
| Scheduled rule triggers, one global wheel | at most 128 distinct registrations per pack; one global wake-up; at most 32 `each_player` dispatches admitted per global tick and 640 queued or in flight | `TimerWheelTest` and `ScheduledTriggerPlanTest`. A pack with no timers arms no task; excess registrations are `MTR-0128`. A due wave that would cross the hard fan-out bound is wholly refused with `MTR-0129`; admitted player work continues on its entity scheduler (D8), logic.md §44 |

Honesty notes: the < 1 µs resolve is the *cached* path; first touch of a stack pays a PDC read
(~10–50 µs, NBT decode). The updater's inventory scans are the real cost center — they are
throttled, batched across players, and skipped entirely when a content hash hasn't changed
(the common case). Budgets are CI-tracked with a fixture corpus; regressions block merge, not
"warn".

**Enforcement status (M2):** full-reload wall time, pack build, no-op decision, apply-swap
stall proxy, registry-map resolve, **targeted single-file reload < 1 s** (fingerprint cache
+ scoped parse, M2 slice 7), and **throttled inventory scans** are measured against the
57-item fixture corpus (sample + corpus + world packs) by `plugin`'s `ContentPerfBudgetTest`
on every `build`; the "0 main-thread stalls > 50 ms" row is proxied by the timed apply swap
plus the live harness runs. Not yet owned: cold item detect ~10–50 µs (needs live PDC
reads; harness player scenarios arrive with M4).

---

## 10. Testing strategy

- **Unit**: pipeline stages, allocation, ECA engine, expression engine — pure, fast.
- **Golden files**: compiled packs + datapacks from a fixture corpus; byte-compared (D7 makes
  this sound).
- **Lossless round-trip tests**: load → save → byte-compare for every fixture document
  (comments, ordering, unknown fields preserved — master §5.6); plus unknown-field forward
  compatibility (newer pack through older plugin).
- **Importer corpora**: real-world ItemsAdder/Oraxen/Nexo packs, converted and re-converted,
  diffed.
- **API contract tests**: the `api/` module's surface, semver-checked.
- **Integration**: headless Paper (and Folia) server harness — bootstrap, load fixture packs,
  exercise place/break/interact/HUD/menu flows, assert diagnostics.
- **Concurrency torture**: rapid save storms, watcher + web + command triggers racing — assert
  serialization, no half-applies.
- **Fault injection**: kill the process between every pipeline stage pair; assert next boot
  recovers to a consistent state (allocation table, staging, indices).

---

## 11. Module boundary recap (enforced)

```
api      → (nothing internal)         core → api
content  → api, core                  behavior → api, core
pack     → api, core, platform-caps   delivery → api, core
platform → api (only version-aware module)
modern   → api, core, content, platform (the 26.x registry seam; platform for MaterioneText only)
web      → api only (R9)              (nothing depends on web)
webui    → API contract only          importers/integrations → api, core
```

Boundaries are enforced by Gradle module isolation + a ban-list test (no Bukkit scheduler
outside the gateway, no version checks outside `platform/`, no I/O in validators, **no wire
protocol outside `web/`** — `web/` owns both the server-side handlers and the plugin-side
relay/store clients, so both directions of the editor transport evolve in one module,
**web consumes only `api/`** (R9, [`api.md`](api.md) §4.2 — every editor action is a typed
`MaterioneAPI` operation; the plugin is an implementation of the API).
Violations fail the build, not the review.

Inside `plugin/`, the view runtime ([`views.md`](views.md) §16) has one more ban test: **no viewer-record mutation off the owner
thread** (D8). `plugin.view` holds the kind-neutral model (`ViewerRecord`, `ViewRegistry`, `ViewHistory`, the `ViewKind` SPI, the
shared `OpenGate`); `plugin.gui` holds the GUI kind over it (`GuiViewerState`, `GuiViewKind`); only those two packages may call a
mutator of a record, and `ViewerOwnerThreadTest` drives the runtime through a recording "owner" thread to prove every mutation ran
there. The view verbs (`view.open`, `view.close`, `view.back`) live in `plugin.logic.action.view` and reach the runtime through the
`ViewBridge`, like the other logic actions reach theirs.
