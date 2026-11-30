# Materione Roadmap — M0 → M8

> **What this is.** The route from an empty repo to the architecture in
> [`architecture.md`](architecture.md). The architecture is the *destination*; this is the
> *order of travel*. Each milestone is a shippable state — a server owner can run it, a
> contributor can see where their work lands, and nothing lands half-built waiting for a
> later milestone.
>
> **Rule:** every milestone respects the load-bearing decisions D1–D13 from day one (files
> canonical, one pipeline, registries, fail-soft). Milestones add *capability*, never
> re-architecture. If a milestone seems to require breaking a decision, the milestone is
> wrong — stop and amend the architecture doc first.
>
> **Tracking lives on GitHub** (since 2026-10-09): open work is
> [issues](https://github.com/xef5000/materione/issues) under milestones M6–M8, viewable
> on the [Materione Roadmap board](https://github.com/users/xef5000/projects/1); open
> questions from architecture §14 are `kind:decision` issues. This document keeps the
> milestone definitions, the shipped record (as-built notes below), and the
> cross-milestone rules — it does not track progress.

---

## Why the first release is deliberately small

The parity doc's "non-negotiable MVP" is the *union of three mature plugins* — a cathedral.
As a first release it would be unfundable and untestable. The actual adoption sequence for a
server owner is: **(1)** it works and doesn't break my server → **(2)** my items look right
in game → **(3)** I can edit without YAML → **(4)** I can leave the incumbents. The roadmap
deliberately reorders steps (2) and (3): prove the spine (M0–M2), win on authoring early
(M3 — the web editor, extended to anywhere in M5), fill out the content surface in between
(M4), differentiate on GUIs (M6), then close parity gaps (M7–M8).

---

## M0 — Skeleton & spine (weeks, not months) — ✅ shipped 2026-08-20

**Goal:** the architectural invariants exist and are enforced before features do.

- Gradle multi-module skeleton with the module boundaries of master §10 and the ban-list
  tests (no Bukkit scheduler outside the gateway, no versions outside `platform/`).
- Platform probe + capability descriptor (master §8.2) with one implementation (current
  Paper line).
- Registry machinery (master §5/D5) with self-description metadata — before any content type
  exists.
- Diagnostics bus with stable codes; quarantine as runtime state.
- Settings + storage dirs per master §7.1; migration chains stubbed from day one.
- `/materione` command root: `doctor`, `reload`, `version`.
- CI: unit + headless-Paper harness + the golden-file fixture corpus (empty at first, grows
  every milestone).

**Exit:** plugin loads on Paper, enforces nothing yet, but every invariant above is tested.

**Shipped (as-built notes; details in [`architecture/build.md`](architecture/build.md)):**
modules `api, core, platform, plugin` + 7 skeleton modules + `testing`, `harness`,
`fixtures/`, `webui/`; ban tests R1–R5 proven by planted violation (R1 hardened with a
`getScheduler` entry-point predicate — a discarded call leaves no package dependency);
diagnostics `MTR-0001..0006`; the headless-Paper harness boots real Paper 1.21.4-232 and
asserts the `MATERIONE-*` log markers, including a fail-soft variant with a broken
`settings.yml`. **Deviations:** FoliaLib dropped (native Paper schedulers; no shaded deps at
all at M0); `build/` renamed `build-logic/`; assembly lives in a new `plugin/` module.
Project license still open (master §14) — deliberate, not forgotten.

## M1 — Content pipeline & items (the spine carries real weight) — ✅ shipped 2026-08-22

**Goal:** define an item in YAML, see it in game with a custom model.

- Pipeline stages (scope → parse → validate → graph → allocate → compile → apply) with
  fail-soft semantics throughout (D6).
- Pack layout on disk (master §7.2); lossless round-trip parsing (master §5.6) — **this is
  the moment the parser contract is set; changing it later is the most expensive refactor in
  the project**.
- Allocation table in `storage/`, append-only, tombstones, audited rebuild (§6.3).
- Item content type: identity via PDC, data components via platform layer, ItemModel
  generation (auto-model + hand-authored), templates/inheritance, item auto-updater.
- Delivery: self-host HTTP backend only; versioned URL; send on join.
- Recipes: shaped + shapeless + furnace (the rest wait for M7).

**Exit:** a 50-item fixture pack loads, hot-reloads, and survives fault-injection tests.

**Shipped (as-built notes; details in [`architecture/build.md`](architecture/build.md)):**
the lossless YAML layer is hand-rolled over SnakeYAML (byte-identical round-trips proven per
fixture, CRLF-aware, one-field-touch → one-line diff); the pipeline runs parse → validate →
graph in `core` with fail-soft quarantine throughout, compile in `pack`, and the shadow-swap
apply through the scheduling gateway with rollback. The pack emitter is **creative 1.7.3**
(MIT, shaded + relocated — the documented amendment to M0's zero-shaded-deps state; the D7
determinism guarantee is ours: sorted hand-rolled JSON, creative's epoch-0 ZIP timestamps,
sha-compare no-op detection). Delivery is the self-host backend on creative's
`ResourcePackServer` (versioned cache-busting URLs, 4-version retention). Diagnostics
`MTR-0007..0016`; ban rule R6 (validators pure) has real subjects. Exit gate proven live:
the harness boots real Paper with sample + a generated 50-item corpus pack (53 live items),
runs the hot-reload sequence (add → 54, broken file → still 54 + `MTR-0007`, remove → 53),
and the stage-pair fault-injection matrix plus §9 perf budgets run in CI (`plugin` module).
Fault injection found and fixed a real fail-soft gap (a throwing content-type emitter could
crash a whole reload). Deferred with owners: targeted reload < 1 s and fingerprint skipping
(M2), cold item detect (M4), inventory-scan throttling (M2 mechanics).

## M2 — Blocks & furniture (the world-facing systems) — ✅ shipped 2026-08-23

**Goal:** place and break custom things.

- NoteBlock + StringBlock + ChorusBlock + technical blocks; shaped blocks; host-physics
  suppression; chunk-PDC persistence; placement index + chunk-scan rebuild.
- Furniture: display-entity clusters, hitboxes, seats, lights, storage, rotation, limited
  placing, evolution; entity-cluster reconstruction from PDC.
- ECA engine v1: event taxonomy, context object, the universal expression engine, core
  actions, cooldowns. Mechanics: commands, soulbound, food, durability, backpack.
- Pre-apply reports, restart-required class, orphan policy — the full apply-stage honesty
  of plugin.md §4.5.

**Exit:** a fixture world with blocks and furniture survives reload, restart, and world copy.

**Shipped (as-built notes; details in [`architecture/runtime-systems.md`](architecture/runtime-systems.md)):**
the ECA engine v1 lives in a new Bukkit-free `behavior` module (new ban rule R7 keeps it
embeddable): parse-once expression engine over a typed AST, action SPI with universal
`chance`/`delay`, cooldown/charge rule options, fail-soft chain continuation
(diagnostics `MTR-0021..0023`), and plugin-side listener bindings for item/block/furniture
events with a PlaceholderAPI soft-hook. Blocks run the state-as-identity fast path (decoded
slot → precomputed per-host arrays; vanilla positions cost zero PDC reads) refined by
**chunk-PDC truth**: a decoded candidate must match the chunk record or it is quarantined
(`MTR-0024`) — this is what makes the disposable allocation table safe, proven live by the
corruption-pair fault injection (table deleted + sort order changed → mismatch flagged,
record wins, state resynced). The placement index really is rebuildable: chunk-load events
and a boot pass reconcile it from chunk PDC (world-copy survival). Physics suppression
probes Paper's block-update flags with event-based fallbacks (`MTR-0025`); orphans are
keep-flagged with `dev sweep`/`inspect` surfacing (`MTR-0026`). Shaped blocks ship as
waxed-cut-copper stairs/slabs (PDC-identified). Furniture is real persistent entity clusters
(ItemDisplay + Interaction/barrier hitboxes incl. waterlogged barriers + seats via the
passenger API + LIGHT cells + TextDisplay labels + persistent storage) reconstructible from
PDC, with rotation snap, floor-only placing and lazy timestamp-based evolution. Mechanics
register through the public `mechanics` registry seam exactly like future addons: commands,
soulbound, food (build-time vanilla FoodComponent — no Consumable API at our floor),
durability, backpack; unknown mechanics skip with `MTR-0027`. Inventory scans are throttled
to one per player per second. Apply honesty: the pre-apply report is computed before the
swap and logged; a reload counts as no-op only when the *runtime* diff is empty (identical
pack bytes alone proved insufficient live); restart staging runs at boot (`MTR-0028/0029`,
producers wait for M4); fingerprint caching makes OnePack/FileSet scopes real with a
drift-based expansion guard. Diagnostics `MTR-0019..0029`. Exit gate proven live by the
five-boot `PaperWorldPersistenceIT`. Fault injection found and fixed two real gaps: YAML 1.1
parses bare `on:` keys as booleans (normalized in every behavior map) and WARN diagnostics
never reached the server log. **Deviations:** stringblocks ship dry — tripwire is not
waterloggable at the API floor (parity §3.5 aspiration, owner M7); content directories are
plural (`items/`, `blocks/`, `furnitures/`). Deferred with owners: progressive mining/
hardness, directional variants, log stripping, furniture states/connectables/wall-roof/
beds/sliding doors, model_tree builders, full mechanics catalog → M7; glyphs/sounds/discs/
paintings plus restart-required producers → M4; menus/HUD/dialogs → M6.

## M3 — The web editor v1 (authoring without YAML)

**Goal:** a T2/T3 user builds content with zero YAML knowledge (master §2's promise, tested).

- Direct mode first (embedded HTTP/WS, loopback) — the editor is usable before any cloud
  exists.
- Editor SPA v1: dashboard, content browser, item/block/furniture editors (forms from
  registry self-description), diagnostics center, document store with revisions.
- Live preview loop (save → targeted reload → in-game).
- Blockbench integration v1 (pinned build + our plugin + asset save).

**Exit:** a new user creates an item with a custom texture, in the browser, without docs.

**Shipped (as-built notes; details in [`architecture/build.md`](architecture/build.md)
and the [editor quickstart](editor-quickstart.md)):** the transport lives in `web/` on an embedded **Undertow**
listener (Jetty's 12.x websocket API churn ruled it out empirically; shaded + relocated,
the M3 shading amendment) serving the SPA from classpath resources, the capability route
(`GET /s/<code>`) and one WebSocket channel. The wire protocol is exactly web.md §4/§5:
canonical JSON, Ed25519 sign-after-encrypt frames with strict per-direction sequence
numbers, AES-256-GCM bodies, P-256 ECDH session keys via HKDF-SHA256, key-confirmation
digest over a transcript that excludes `confirm`, and the wrapping key riding only in the
URL fragment — all JDK JCA server-side, all WebCrypto browser-side, pinned together by
golden fixtures (`fixtures/protocol/editor-protocol-v1.json`) that BOTH sides test against.
Trust is in-game: `/materione editor open` prints the capability URL, the hello surfaces a
clickable approve/deny prompt keyed by nonce prefix (`MTR-0030..0037`). The document store
(core.document) exposes browse/edit ops with per-document revision journals in
`storage/revisions/`, external-edit detection via content-hash drift journaled as its own
revision, stale-write conflicts rejected visibly (`MTR-0034`) instead of clobbering, an
audit log at `storage/audit.log`, and — the authoring trick — `edit.setScalar`: forms patch
single fields through the lossless YAML layer so comments survive byte-for-byte while raw
YAML editing stays available beside them. Assets upload/list/delete under a 2 MiB v1 cap
riding inside sealed frames (the §4.3 manifest+chunk flow is relay-transport machinery and
lands with M5). The SPA is Svelte 5 + Vite + TypeScript, embedded into the shaded jar by
the Gradle node toolchain (pinned Node 22, hermetically provisioned); dev loop via Vite
proxy. The live preview loop closes in CI: the harness handshake scenario creates an item
through the editor API, watches the targeted reload take it in-game
(`dev stack sample:editor_gem`), receives the `push.reload` event, uploads a texture, and
asserts the whole save→applied round trip stays **under 2 s** (plugin.md §9). Ban rule R8
("no wire protocol outside web/") proven by planted violation — including the discovery
that constant reads fold away and only method calls leave teeth. Exit criterion exercised
end-to-end live on Paper.

**Deferred:** Blockbench v1 (pinned web build + bridge plugin + model save-back) moves to
early M4 — it is UI-integration surface, independent of everything above, and the exit
criterion does not depend on it. External-file watcher → `document.changed` pushes also
wait for M4 (edits through the editor already push).

**M3 closeout (Blockbench + external-edit feed):** both deferred bullets landed anyway, and
the milestone is now complete. **Blockbench v1** ships the pinned, unmodified Blockbench
v5.1.6 web build inside the jar (`webui/public/blockbench/`, source recipe + pin in its
PIN.md — D9 honored: no patches, upgrades are pin bumps), opened as a workbench tab and
bridged strictly over postMessage: "save to Materione" exports the Java block/item model
JSON + referenced textures + the `.bbmodel` project source into the pack through
`assets.put`, with quick-attach scaffolding a new item or wiring `model:` onto an existing
one via `edit.setScalar`; external `.bbmodel` projects import into the embedded build for
further editing. `.bbmodel` sources are authoring state and never ship in pack.zip. The
**external-edit feed** is a WatchService pump over `content/packs/` (parked on an async
gateway thread, ~500 ms debounce): hand edits journal an *external* revision through
`DocumentStore.syncExternal` and reach connected editors as `push.document.changed` — the
explorer refreshes, clean tabs auto-reload, dirty tabs show a "changed on disk" banner
instead of clobbering. `editor_file_watcher: false` disables it (lazy hash-drift detection
keeps working). The harness gate drives both flows end to end on Paper: the hand edit's
push + journaled revision, and the exact save-back asset/setScalar sequence watched going
live in game.

**Workbench update (M3 closeout):** the SPA's first cut was, bluntly, a glorified YAML
editor — so it was rebuilt on a proper foundation. The shell is now a VS Code-style
workbench: activity rail, sidebar views, tabbed editors (documents, asset previews,
settings), a structured pipeline dock, and a status bar; design tokens live in one
`app.css` instead of copy-pasted hex. The Explorer is a real file tree over documents
and assets with right-click menus — scaffolded New Item/Block/Furniture/Recipe
(`edit.create`, curated starters pinned against the registry schemas by a plugin-module
test), rename/move across directories (`edit.move` — the moved file's journal opens
with a `move-from` entry and the old path's closes, so stale writes against either
fail honestly), delete, upload-here. Document editing is **form-first**: schema-driven
fields (enums, booleans, numbers, scalar lists as one-entry-per-line), texture/model
pickers fed by pack assets with inline upload (the picker hint is derived on
`ParameterSchema.uiHint()` so the knowledge stays in the schema), and an Advanced
section holding the raw YAML for what forms can't safely render — the full-file YAML
view remains one click away as a dev tool. `edit.setScalar` now patches whole lists
losslessly (`withScalar` renders block sequences replacing only the field's own item
lines). The **control center** (Server view) exposes identity + listener status,
manual full/per-pack reloads (`pipeline.reload` — fire-and-forget, outcome via
`push.reload`, always announced for manual triggers), the settings.yml editor
(hash-guarded, validated through `SettingsService.validateDraft` *before* any bytes
land on disk, honest restart note), and the audit trail. Diagnostics stream live
(`push.diagnostic` off the bus's subscribe seam) into a filterable center with
click-through to files. Two real protocol flaws surfaced under the new concurrent
pushes and were fixed: frames arriving during the handshake→channel handover were
dropped (now buffered in both the SPA transport and the harness client — a drop
desyncs the strict receive sequence), and server frame sealing wasn't thread-safe
(`EditorSession.sendFrame` now synchronizes seal+write so seq assignment matches
wire order). Component-level DOM tests (happy-dom et al.) were consciously skipped —
the pure-logic seams (tree building, signal fan-out, protocol fixtures) are
vitest-pinned; the UI itself is exercised live by the harness gate, which now also
drives create/move/assets.move/manual-reload/settings/audit end-to-end on Paper.

**M3 product-polish follow-up (shipped):** the default surface is now one-time project onboarding,
a resource-first Content catalog, and a schema-driven Item Studio; Explorer/YAML remain under
Advanced. Creating the first project and item is one `authoring.createResource` transaction with
one audit event and reload. Explicit registry metadata supplies human labels and the Identity,
Appearance, Gameplay, and Behavior sections instead of deriving UI from YAML identifiers.
Blockbench opens contextually from the item's model control; `authoring.saveModel` atomically saves
all model assets, the optional `.bbmodel`, `.materione/model-links.json`, and the owner field, with
rollback under revision conflict or failure. Editor changes still write canonical files and
hot-reload the complete runtime globally. Pack delivery now has a candidate/published release
channel: only the session-opening player receives candidate downloads, and explicit Publish
promotes exactly the hash that player previewed. Published content-addressed snapshots and an atomic hash pointer persist under
`storage/delivery/`; bounded retention pins both the published version and active
candidate. This extends master §8.4/§9.3/§9.4 and D1/D6, not the source of truth or pipeline.
Blocks and furniture can reuse the same metadata and transaction primitives.

**M3 content-workspace rebuild (shipped):** the first cut of that catalog was a flat card wall in
a sidebar-width column — strictly worse than Advanced Files for anyone with fifty items — so the
workspace was rebuilt around the way packs are actually browsed. Each rail view now owns the whole
main area; the pack switcher and release state moved to an app header; the tab host moved inside
Advanced Files, which keeps the tree, the generic schema form and raw YAML unchanged as the T4
surface. **Content** is a file explorer per registered type: type tabs from `browse.types`,
folders, breadcrumbs, details/icon layouts, search, keyboard navigation and the full
create/rename/duplicate/move/delete set for files and folders (`browse.folders`,
`edit.createFolder/deleteFolder/moveFolder`, `authoring.createResource` into a chosen type and
folder, `authoring.duplicateResource`). Opening an entry opens a **studio** — item, block,
furniture and recipe — built from the same registry metadata, including structured lists whose
shape the registry now declares (furniture hitboxes, seats, lights, evolution) and a real 3×3
crafting grid; a studio save is one `authoring.setFields` transaction carrying only changed fields,
and every key no control covers is reported with a link to Advanced Files rather than rewritten.
A built-in **pixel editor** (pure `pixels.ts` engine, vitest-pinned) makes a three-pixel texture
fix a click instead of a 3D session, and creating a texture for a resource that lacks one also
writes the owning field. Blockbench became contextual: no start screen, no format picker — the
resource's `.bbmodel` is loaded or a minimal project is synthesised for the pinned build's single
Java format with the texture attached, inside a workbench over the studio, and the bridge returns
a render cached under `.materione/thumbnails/` (excluded from the compiled pack exactly like
`model-links.json`). The layout invariants that failed the first time — shrinkable grid tracks, no
horizontal scrolling, no filler prose — are now asserted by a test over the surfaces' own CSS, and
a source-encoding test guards against the mojibake that the same pass introduced. A follow-up
found the same failure one layer down: full-height surfaces stacked their children on positional
grid rows, so an optional bar that was not rendered slid the filling child into an `auto` track —
which is how the embedded Blockbench came to render 150 pixels tall. They stack with flex now, and
the test covers that too.

## M4 — Glyphs, fonts, sounds, paintings ✅ shipped 2026-09-04

**Goal:** the full pack surface beyond items.

- Glyph system (basic/multi-bitmap/animated/grid/reference), shift tags, emoji mode.
- GLSL text effects. Custom sounds (+ replace-vanilla), music discs, custom paintings
  (restart-required class proven here).
- The text pipeline (glyph resolution in chat/lore/signs/books).

**Exit:** pack output covers every asset kind; golden files lock them.

**As built:** four new content types — `glyphs/`, `sounds/`, `paintings/`, `effects/` —
registered through the same registry path (D5) with schema-driven editor studios (glyph
preview shows the server-allocated codepoint; audio and painting previews render inline).
Codepoints come from a new consecutive-run allocation (`AllocationTable.range`, kind
`glyph-codepoint`, origin 42000) — a deliberate divergence from Nexo/Oraxen, which write
the char back into the user's YAML; materione's table is the durable record and hand-authored
files stay allocation-free. Every generated font carries the shift space provider
(power-of-two advances, U+E10x/E11x), so `<glyph:id>`, `<g:id>`, `<shift:N>` and `:placeholder:`
resolve anywhere the text pipeline renders — chat decorate, signs, books, anvil renames, item
names/lore — with per-glyph permission gating and pack-acceptance awareness in chat. Sounds
group per namespace into `sounds.json`; `replace_vanilla:` entries ride the vanilla-override
merge seam; `jukebox:` sections and painting variants register at boot — through Paper's
registry events on 1.21.6+ (the Nexo model: nothing written into the world) and through a
deterministic `datapack.zip` deployed atomically to the world's datapacks folder on the
1.21.4/1.21.5 floor — the first producers of the M2 restart-staging ledger (MTR-0028/0029
prove the class).
Music discs are items with `jukebox_song:` (the component applies fail-soft until the datapack
loads). Goldens lock the full media pack and datapack bytes; the harness drives glyphs through
the live editor loop and asserts every staged artifact on real Paper.

**As built (shader-injection slice):** `effects/` compiles into the injected
`rendertype_text` vertex-shader ladder — per-version overlays keyed on each effect's durable
signal color (runtime-systems §6). Use `<effect:pack:id>…</effect>` in any resolved text;
`/materione dev effect <pack>:<id> <text>` is the in-game test. Remaining deferred here:
animated glyphs emit all frames and render frame 1; per-surface frame cycling arrives with
M6 HUDs. *(M6, #9, since: the frame-cycling provider and the GUI item name/lore surface shipped, runtime-systems §6
"Frame cycling"; HUD elements and held-item lore remain.)*

## M5 — Relay mode & the cloud (zero-config editing anywhere) — ✅ shipped 2026-10-28

**Goal:** `/materione editor` works from behind NAT.

- Relay Worker at `editor.materione.com` — long-poll **frame mailbox** + payload store
  (manifest+chunk flow, content addressing, quotas) on one stateless Worker + D1; no
  WebSocket, no Durable Objects (D11 amended — web.md §3.2/§3.3 carry the cost model: the
  free tier's hard stops make the shared instance $0 by construction).
- The full handshake (§4.1 of web.md) over the relay: fragment-key blob, ECDH, key
  confirmation, encrypted signed sequenced frames, in-game trust, workstation whitelisting.
- Editor served centrally (the same SPA build as the jar embeds); direct-mode auto-preference
  on LAN; the cloud editor becomes the default (`/materione editor`), direct mode the
  always-available power-user option (`/materione editor local`).
- Website: `materione.com` is reserved; the marketing site is **deferred** to its own
  milestone (docs live in-repo; `materione.dev` abandoned).

**Exit:** an admin on shared hosting edits their server through the public editor URL.

**M5 closeout (shipped 2026-10-28):** the relay Worker (frame mailbox + payload store, #1), the
relay handshake with workstation whitelisting (#2), and central hosting with a proof-gated direct
mode (#3) all landed. The cloud editor is the default; direct mode is chosen only after a
session-bound browser probe succeeds, `editor_direct_hint` defaults to `off`, and a relay failure
reports `MTR-0050` instead of handing out a local link (web.md §4.4). Remaining polish and CI
chores (#162, #134, #114) moved to M6.

**Editor-trust follow-up (M5 as built; independent of the relay/cloud exit):** the editor is
items-first, with shared Content/Files navigation and a bounded, session-memory-only draft store.
**Save & apply** remains explicit; reconnect checks the same server identity and reconciles
without replaying writes. **Publish pack** promotes an exact candidate hash, while candidate
availability is not presented as proof of player delivery or acceptance. This does not mark M5
complete or change the D1–D11 architecture.

**Scalable-authoring follow-up (M5 as built, issue #133):** an Assets workspace with typed, bounded
"used by" queries (partial coverage reported honestly), explicit replace-everywhere versus
copy-and-retarget, related-recipe and variant creation, and revision-checked all-or-none bulk
authoring with an impact preview (`authoring.bulk`), plus a keyboard command palette. Menu
authoring remains M6; no infrastructure state changed.

**Item-studio modules follow-up (M5 as built, issue #152):** the item studio became a display card
plus modules — every module derived from the content type's self-description (new
`EditorMetadata` module/category/icon/summary fields) and the mechanics registry, never a
hand-written editor list; a searchable, categorised picker adds them and lossless
`authoring.setFields` edits stage their add/remove. Types without module-marked fields keep the
section layout; the same philosophy is intended for other content types (#153). Vanilla
data-component modules wait for the component pass-through (#103's M7 item) — modules never
offer what the plugin does not apply.

**Templates-as-a-choice follow-up (M5 as built, issue #154):** a template is picked when a resource
is created (the New dialog's *Start from*: blank, a template, or a copy) and managed from a
template chip in the studio header (a **Based on** bar until issue #172), not typed into a `template` field; templates are first-class
content in a Content tab (create, **Save as template**, edit with the served type's own
display + modules studio, "used by N"). Server-side: `createResource` with a template writes the
link plus the name only, `detachTemplate` materialises the inherited values in one revision, and a
derived `authoring.templates` catalog replaces any stored "serves" data. Decision recorded in
plugin.md §3.1: templates stay a pack-layout concept, not a registered content type. No
infrastructure state changed.

**Central hosting & direct-mode preference (M5 as built, issue #3):** the SPA is served from
`editor.materione.com` (same build as the jar) and the cloud relay is the default. The
"auto-preference" is deliberately *proof-gated*, not LAN-guessing (web.md §4.4): a cloud session
carries a direct hint only when the browser looks co-located (a loopback player, or an owner-pinned
`https` front), and the SPA switches to the local listener **only** after an authenticated,
session-bound `probe` challenge/response (Ed25519 under the blob's plugin key) succeeds before the
first hello; every other outcome — no hint, mixed-content block, timeout, wrong server, prompt
declined — stays on the relay with no visible error. Plain-HTTP LAN addresses are unreachable from
the HTTPS cloud page by browser rules and are not attempted. A relay failure no longer falls back to
a local link on its own (`MTR-0050` now refuses and points at `/materione editor local`, with the
reachability caveat). New settings: `editor_direct_hint` (`off` default / `auto` / `always`),
`editor_public_url`, `editor_local_listener`; per-browser "always use the cloud relay" in the
Server view; `?mode=relay|direct` now actually works (it was lost to the address-bar scrub). The
Worker is unchanged — no new endpoint, no cost-model change.

## M6 — Menus, dialogs, HUDs (the GUI differentiators)

**Goal:** the three gaps none of the incumbents fill well (master §5 differentiators).

- Menu builder (chest + free-form canvas layouts, pagination/search, ECA click bindings).
  v1 is design-first: a layered canvas studio over the `gui` content type
  ([`architecture/gui.md`](architecture/gui.md)); logic follows through the same component seam.
  **GUI logic** (epic #189, [`architecture/logic.md`](architecture/logic.md)): click rules, sessions, open commands, dynamic
  slots, input slots, lists and prompts, and the recipes and studio linkage, shipped as built (logic.md §14–§33). The showcase pack
  (`fixtures/packs/showcase`, #227) demonstrates the parity rows (logic.md §1.1); its QA entries await a blessing run on main.
- Server-side dialogs (native Java 1.21.6+ screen on capable Paper; `dialog.submit` → host ECA; [design and acceptance](architecture/dialogs.md)).
- Native HUD system (image/text/bar layers, bindings, per-world conditions).
- In-game content browser GUI (categories, search, get-item).
- **The benchmark-ranked primitives** (moved from M6.5 by the owner, 2026-11-19): #329 entity and world verbs, #330 commands as
  content, #331 target addressing, #332 timers, #333 keyed state (step 1, state held by the item stack), and the GUI subject stack
  (P-A of the backpack design, #304). They are engine primitives (D12), not the assistant, and the views (#335 V0 to V2, #455 to
  #457), dialogs and HUDs build on them. **As built (#333 step 1):** an item-scope variable lives
  in the stack PDC, item-triggered runs and `view.open` share one subject `StackRef`, GUI rules/renders
  read and write it, and differing stack state does not merge. Two-sword persistence and the Bloodfang
  benchmark task (T01) are covered by the fixture, Paper IT and QA catalog. The keyed/TTL/entity half
  remains later.

**Scheduled triggers as built (#332):** a rule document may use `every` with a tick or duration
interval and `for: server | each_player`, or `schedule` with a server-local time and optional
days. One bounded platform wheel rebuilds on every live swap; T26 (announcements) passes.

**Exit:** a datapack-free "server GUI" — menus + dialogs + HUDs built entirely in Materione.

**D12 pointer (architecture §3.1, [`architecture/primitives.md`](architecture/primitives.md)).** The milestone definition above is
unchanged. What changes is how its remaining work is shaped: dialogs and HUDs are *view kinds* over state rather than separate
systems, the input-slot durability work is the **custody** primitive's proof, and the backpack (#304) is the first **preset**
(primitives.md §6 lists each re-scope). The agent work has its own milestone, next.

## M6.5 — The AI assistant (the agent vertical slice; owner decision on PR #322, architecture §14.9) — ✅ exit met 2026-11-21

**Goal:** a nice vertical slice before expanding horizontally: a server owner describes a feature to a chatbot in the cloud editor
and the agent builds it, validates it and applies it, entirely from Materione's primitives and presets (the story of #320).
Placed between M6 and M7; its scope was fixed by the re-scope below. Existing milestones keep their numbers. M7 and M8 are mainly horizontal
expansion (parity long tail, then scale), and M8 is very late, so this slice comes before them.

- The chatbot layer fixed on the cloud editor page (`editor.materione.com`), whose tools are the editor's existing authoring
  operations over the existing editor protocol, generated from registry self-description (D5). No new endpoint, no new token scope,
  the relay stays untrusted (architecture §14.8). The model is called through Cloudflare AI Gateway with unified billing, by a model
  proxy Worker separate from the relay, paid with Materione AI credits under the Cloudflare cost guardrails' one exception (#351,
  #385, codemode.md §12.1).
- **Code mode (D13, architecture §3.2, [`architecture/codemode.md`](architecture/codemode.md)):** the agent's one tool runs a
  TypeScript program against an **SDK generated from the registries** (read API, staged write operations, typed handles, presets
  and addon primitives), in a **browser sandbox** in the editor page; the program's only effect is the editor's own authoring
  operations, never stored and never run on the server. Scope: the SDK generator and core in the editor build; the sandbox
  (QuickJS in WebAssembly in an opaque-origin iframe, architecture §14.10); the per-object approval grants (codemode.md §5.6); the type-check before run; the server's **transaction operation with a
  dry-run** over the heterogeneous edit list, per-operation permission checks, transaction-level revert and the audit `origin`
  (codemode.md §10); the review surface (summary, diff, impact, approve); the compatibility-gate extension for the SDK's
  operation table (codemode.md §7); golden SDK output, a program corpus and sandbox ban tests (codemode.md §11).
- The primitives the audit proposes that the slice needs, and the presets over them (architecture §3.1, primitives.md §5, §7),
  chosen by the benchmark of #320 (20 to 30 realistic feature tasks), not by completeness.
- Validate and dry-run without side effects, a readable diff before apply, transactional apply with rollback (#320's flow): in code
  mode, the type-check, the sandboxed run, the server dry-run and the human-approved apply of codemode.md §5.
- The benchmark runs twice, with typed code mode and with a tool-per-operation baseline, and counts tasks that fail on a missing
  primitive (codemode.md §11).

**Scope pass (2026-11, [`architecture/agent-benchmark.md`](architecture/agent-benchmark.md)).** The benchmark was run on paper: 29
tasks, 10 pass on today's registries, and the failures name 13 missing primitives. Its ranking proposed the slice's primitive
work as ranks 1 to 7 (#327 rules without a host and the entity and player triggers, #328 a clock, #329 entity and world verbs,
#330 commands as content, #331 target addressing, #332 timers, #333 stack-held state), which is what #320's own example needs
plus the cheap, broad ones (#327 and #328 shipped in the slice; #329 to #333 moved to M6 by the re-scope below); custody transfer, views over state and `/trade` stay after the slice (#334 to #336). The agent
surface is sequenced as #337 to #349 (agent-benchmark.md §7). The model provider was decided in #351 and the model in #385. Open with the
owner: the "no separate logic DSL" recommendation (#338), content tests (#350). Progress is tracked on the board under milestone **M6.5**, not here.

**Re-scope (owner, 2026-11-19).** M6.5 is limited to the AI assistant: the chatbot, code mode, the model path and its spend
bounds. The primitives it was to pull in (#329 to #333, and the GUI subject stack) moved to M6, because they are engine work that
every surface uses, not the assistant. The assistant authors with whatever primitives exist; each one that lands raises its
benchmark score without assistant work (D5, codemode.md §3.5).

**Exit:** on `editor.materione.com`, the chatbot builds benchmark tasks that today's primitives can express: a real model writes
the program, it is type-checked, run in the sandbox, dry-run on the server and applied, an existing-object change is approved and a
transaction reverted, and the spend is bounded by the allowance, the pool and the gateway limit, **shown by measurement** (#405).
#320's full acceptance criteria (its example end to end, content tests per #350) are re-checked by re-running the benchmark once
the M6 primitives land, tracked on #320.

**M6.5 closeout (exit met 2026-11-21, #405):** the assistant runs on the deployed editor. The owner's measured run
([`architecture/codemode.md`](architecture/codemode.md) §12.3) created and applied new content from a request, had a change to an
existing item approved, applied and reverted, all through the type-check, the sandbox and the server dry run, with GPT-6 Luna
Medium behind the model proxy (`34f03596`). The spend matched to the picodollar between the D1 ledger and the AI Gateway logs
($0.003032 over 9 turns); the per-account allowance, the global pool and the request bounds refused cleanly; the gateway limit is
set to $20 a day and $100 a month, and auto top-up is off. The benchmark's tool-per-operation baseline (#349,
[`architecture/agent-benchmark.md`](architecture/agent-benchmark.md) §7.2) accepts as many buildable tasks as code mode but at about
twice the cost per accepted task, and stages a workaround on 11 of the 13 tasks that need a missing primitive, against 2 for code mode.
As built across the milestone: the SDK generator and core (#337, #339), the type-check Worker (#342), the sandbox (#343), the
server transaction with dry run, journal and revert (#341, #344), proposals and grants (#346), the review surface and change log
(#347), the chatbot and agent loop (#348), the model proxy, accounts and two-bucket ledger (#402, #409, #410), the model choice
(#385), and the benchmark corpus in CI with its harness (#349). Open follow-ups (the stale editor view #461, self-description
gaps, the sandbox on other browsers, robustness) and the two owner decisions (#338, #350) stay on the board.

## M7 — Parity close-out (the long tail)

**Goal:** everything in the parity MVP list that M1–M6 didn't cover.

- All recipe types + in-game recipe builder; loot tables.
- Armor: component path, mob armor/saddles/harness (capability-gated).
- Mechanics catalog: combat + farming spells (the Oraxen list) as canned ECA (under D12, each entry a preset over primitives;
  the verbs and triggers the spells need are universal primitives, not per-spell natives: primitives.md §4.4, §5.7).
- Importers: ItemsAdder → Oraxen → Nexo order (biggest audience first).
- Delivery extras: S3/R2, proxy dedup, pre-join send, obfuscation/PackSquash steps.
- Integrations: PlaceholderAPI, ModelEngine, MythicMobs, anti-cheat bridges.

**Exit:** an incumbent user imports their pack and cannot tell what's missing.

## M8 — Differentiators & scale (post-parity)

Worldgen/ores + custom fluids · network mode (authority model, master §8.5) · Geyser/Bedrock
· cross-server state adapters · community pack hub (decision pending, master open question
#6) · addon SDK public docs · the client creative-inventory mod (à la NCI).

---

## What is explicitly NOT in any milestone

Mob AI, vehicle physics, pets — delegated permanently to ModelEngine/MythicMobs (master
§12). Legacy-server support — permanently abandoned (D10). Item-frame/armor-stand furniture
— display entities only.

---

## Cross-milestone rules

1. **Docs move with code**: a milestone isn't done until the user-facing docs and the
   architecture docs reflect what shipped.
2. **The fixture corpus only grows**: every bug found in the wild becomes a fixture.
3. **Performance budgets (plugin.md §9) are enforced from M1**, not retrofitted.
4. **Every milestone ships to real servers** (even alphas) — the fail-soft architecture is
   only proven by hostile input.
