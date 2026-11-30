# Materione — High-Level Architecture

> **Status:** Foundation document. This defines *what the product is, how it is shaped, and why* —
> before any implementation planning. Companion documents: [`idea.txt`](idea.txt) (the problem),
> [`feature-parity.md`](feature-parity.md) (what must be built to compete).
>
> **Subsystem documents** (one level more technical, each tracing back to the decisions below):
> [`architecture/plugin.md`](architecture/plugin.md) — the plugin: lifecycle, threading,
> registries, pipeline internals, persistence, testing ·
> [`architecture/web.md`](architecture/web.md) — the Cloudflare Workers ecosystem: relay
> services, wire protocol, crypto, editor SPA, self-hosting ·
> [`architecture/runtime-systems.md`](architecture/runtime-systems.md) — per content-type
> runtime: items, blocks, furniture, ECA engine, HUDs, menus, worldgen, armor, interop.
>
> **Not in scope here:** class design, interface-vs-abstract decisions, library API choices,
> implementation order, timelines. Those follow *after* this document is agreed.

---

## 1. The thesis, restated as an architecture constraint

Every incumbent (ItemsAdder, Oraxen, Nexo, DeluxeMenus, BetterHUD…) solves **one** problem and
exposes it through **its own** YAML dialect and command set. A server owner assembling a server
must learn N syntaxes and then wire the plugins together with glue (PlaceholderAPI, events,
command chains). The cost of building a server is dominated by **translation and wiring, not by
the content itself**.

Materione's claim is that the *unified authoring surface* is the product. Therefore:

> **Architecture constraint #1 — Unification is load-bearing.**
> Items, blocks, furniture, glyphs, HUDs, menus, dialogs, recipes, sounds, armor, and paintings
> are not features sitting next to each other. They are *typed resources in one content model*
> that reference each other freely and share one behavior system. If any content type ends up
> with its own private config format, its own action syntax, or its own reload path, the
> architecture has failed — we would have rebuilt the N-plugin problem inside one JAR.

> **Architecture constraint #2 — The web editor is the primary authoring surface, not a wrapper.**
> The incumbents are YAML-first because they predate any alternative. We are editor-first: an
> admin should be able to build a complete server without ever opening a YAML file — while the
> YAML (and the whole filesystem layout) remains a fully supported, versionable, shareable
> power-user surface.

> **Architecture constraint #3 — Free and open by default.**
> The project is open-source, and free is a *feature*: accessibility (any server owner, not
> just paying ones) and contributability (community packs, addons, core contributions) are the
> adoption strategy against paid incumbents. This has architectural consequences, not just
> licensing ones: every component — including the central editor and relay services (§9) — must
> be buildable and hostable by anyone; content formats and schemas are public documentation,
> not internal detail; and module boundaries must stay clean enough that an outside contributor
> can land a change without understanding the whole system.

These three constraints drive every decision below.

---

## 2. Who uses this, and what must they know?

The product serves distinct knowledge tiers. The architecture must let each tier be productive
without forcing the next tier's knowledge on them (**progressive disclosure**).

| Tier | Persona | Knows | Doesn't need to know | Primary surface |
|---|---|---|---|---|
| **T1 — Installer** | Server owner setting up a server | How to drop a JAR, restart | Anything else | One command; import a community pack; done |
| **T2 — Assembler** | Owner customizing an existing pack | Concepts (what an item/block/HUD *is*) | YAML, file paths, model JSON, resource-pack internals | Web UI editors + in-game browser |
| **T3 — Creator** | Building original content | T2 + basic asset concepts (texture, model, namespace as the UI presents them) | Raw `items/*.json` model syntax, font codepoints, allocation | Web UI with embedded Blockbench + live preview |
| **T4 — Power user / dev** | Packaged content authors, server devs | T3 + the file format, git, the Java API | — | Filesystem + API + addon development |

Concrete corollaries:

- **YAML knowledge is never required** for T1–T3, yet **the file format is always available**
  (T4). There is no "UI-only" content and no "file-only" content — both surfaces are complete.
- **No tier ever needs to understand resource-pack internals** (model JSON, `custom_model_data`
  ranges, font codepoint allocation, note-block state ids). Those are *compiler output*.
- The web UI must explain **Minecraft-domain concepts** (durability, hitboxes, display contexts)
  in its own words, with inline previews — it is also the documentation.
- **T1–T2 meet presets, not primitives (D12).** "This item is a backpack" is one quick setting; the
  custody, view and state primitives it expands onto are for T4 and for agents, and the same file
  is honest at both (§3.1).
- T2/T3 work must be **safe by default**: validation happens before anything reaches the live
  server, and destructive operations are explained in domain terms ("3 placed chairs will be
  removed"), not file terms.

**Multi-admin reality:** servers have teams. Edits are attributable (audit log), sessions are
bound to in-game identities and their permission nodes, and concurrent editing is detected
(see §9.4).

---

## 3. The thirteen architectural decisions

These are the load-bearing decisions. Everything else in this document follows from them.

| # | Decision | Rationale | Consequence we accept |
|---|---|---|---|
| **D1** | **Files on disk are the canonical source of truth.** The web UI is a structured editor *over the filesystem*, not a database frontend. | Survives crashes/corruption; git-friendly; the entire existing ecosystem shares file-based packs; imports from incumbents land naturally; no sync problem between "what the DB says" and "what the server runs". | The web UI needs file-level concerns (watching, atomic writes, conflict detection) rather than a database. *(Amended M6, 2026-11, owner decision on #284: the plugin's own content is the one source that is not on the server's disk. **Built-in packs** ship inside the plugin jar and are read-only; they load through the same pipeline as any pack. The files in the jar are still files, versioned with the plugin, so the source of truth is still files and nothing is a database. See §7.3.)* |
| **D2** | **Everything readable is a typed resource in one content graph** (§5). Cross-references between content types are first-class, validated edges. | This *is* the product thesis: intertwining every feature. Validation of references is what makes intertwining safe. | One schema discipline for all content types; adding a type is a real commitment. |
| **D3** | **Appearance and behavior are separated within every resource.** Appearance (models, textures, fonts, sounds) compiles into the resource pack; behavior (mechanics) runs on the server. The same split exists in Oraxen/Nexo (`Pack` vs `Mechanics`) — it is correct and we adopt it as universal. | The pack compiler and the runtime never entangle. A resource can change behavior without repacking, and vice versa. | Editors and schemas always carry both facets; never mix them in one flat field list. |
| **D4** | **One behavior system everywhere:** a single Event → Condition → Action model used by items, blocks, furniture, menus, dialogs, and HUDs. Built-in mechanics are merely pre-packaged ECA bundles. | "Same action language everywhere" is the deepest form of unification; it is also the incumbents' common backbone. Third parties extend one thing, not N. | The ECA engine is critical-path and must be excellent from day one. |
| **D5** | **Registries all the way down.** Content types, mechanics, conditions, actions, hosting backends, importers, expression engines, and validation rules are all registry entries. Built-in content types register through the *same public registry* add-ons use. | The extension API is proven by our own code ("eat your own dog food"); parity gaps become addons, not forks. | Core must load before any content type registers; strict registration lifecycle. |
| **D6** | **Loading is a pipeline with staged validation and fail-soft semantics** (§6). Content errors quarantine a resource or a pack — they never crash or wedge the server. | "Extremely robust" is a requirement. Incumbent servers die to a misplaced quote; ours must not. | More machinery: diffing, shadow-swap, rollback (§6.4). |
| **D7** | **Generated artifacts are deterministic; derived *runtime* state is durable, not disposable.** The resource pack and indices live under `generated/` and are rebuildable at any time. The **allocation table is the exception**: its tombstones (freed ids/codepoints/blockstates) are *not* recoverable from the content graph — losing it risks id reuse against worlds that still hold old placements. It lives in `storage/` (durable, backed up), is treated append-only, and a rebuild-from-graph is an **audited, admin-confirmed event** (§6.3). Allocation is *stable* (§6.3). | Stable allocation is a real-world incumbent pain (reordering a pack shifts every model id). Determinism makes builds testable and reviewable. Tombstones are information the graph doesn't contain — this is the one derived artifact that must survive. | Allocation state must be persisted durably and treated append-only; rebuild requires operator confirmation. |
| **D8** | **Async-first, Folia-native.** All IO, parsing, compilation, and delivery run off the main/regional threads; only world/entity mutation crosses onto the correct schedulers (FoliaLib). | Folia support is table stakes (Oraxen/Nexo have it); async-first is also what keeps pack rebuilds from lagging live servers. | Region/thread discipline is a review-level invariant in `platform/`. *(Amended M6, 2026-11, owner decision on PR #303 for #247: one narrow exception. The optional barrier of [`gui-input-durability.md`](architecture/gui-input-durability.md) §5.4 may call `Player.saveData()` on the owner thread, rate-limited per player and only while an exit that carries an effect waits, because the platform offers no asynchronous player save. It is the only synchronous IO the rule admits, and every other IO stays off main and region threads. **In effect since row B (#311):** the call has exactly one site in the codebase (`PlayerOwner#save`), reachable only from `SaveBarrier`, whose model refuses a save inside the cooldown or with no effect waiting; `EscrowBarrierBansTest` fails the build on a second site, on any other caller of the barrier's save, and on `Server#savePlayers`.)* |
| **D9** | **Blockbench is integrated as an unmodified, separately-distributed artifact**, driven through its plugin API across a messaging boundary. | Blockbench is GPL-3; its plugin exception explicitly allows proprietary plugins. Keeping it unmodified and out-of-process (in the browser) keeps our license surface clean regardless of the license we choose. | We never fork or vendor Blockbench source; we pin a version and adapt via a Blockbench plugin. |
| **D10** | **Modern-Paper-only floor (1.21.4+), multi-client via pack output.** We anchor on ItemModels (1.21.4+), data components (1.20.5+), display entities (1.19.4+), and `equippable` (1.21.2+) as the *baseline*, per the parity doc's "be more modern than Nexo" guidance. | Supporting legacy server versions would tax every subsystem with compatibility branches; the component surface churns per release and must be isolated anyway (§8.2). | We deliberately abandon pre-1.21.4 servers. Lower *clients* are served via versioned pack output + ViaVersion, not by lowering the floor. |
| **D11** | **Outbound-only editor connectivity (the LuckPerms pattern).** The server never accepts inbound connections for authoring. The editor is a stateless SPA (centrally hosted, self-hostable); server and browser meet through one open relay — a payload store for bulk data plus a signed **long-poll frame mailbox** for interactive traffic, plain HTTPS in both roles, dialed *out* to. *(Amended M5, 2026-10: the mailbox replaces the originally sketched WebSocket channel — no WebSocket, no Durable Objects, no long-lived cloud state; see web.md §3.2. The principle — outbound-only, zero port-forwarding — is unchanged.)* A direct mode (embedded HTTP server) speaks the same API for LAN/air-gapped setups (§9.1). | The T1/T2 personas (§2) often cannot open ports. "Zero port-forwarding" is the difference between *every* server owner being able to use the editor and only VPS admins. LuckPerms proved the pattern at massive scale; the HTTP-mailbox variant additionally keeps the cloud stateless, so the free tier's hard stops — not billing — are the only ceiling. | The project must operate (and open-source) relay infrastructure, and treat it as untrusted — content payloads are end-to-end encrypted (§9.2). |
| **D12** | **Primitives, not features; presets for the first experience.** The engine ships *universal primitives* — typed, composable capabilities that name what they do, work for any key, holder, viewer or host, and describe themselves through the registries (D5) — and no feature-shaped surface. A feature (a backpack, a trade command, a shop) is **content**: a pack, built-in or the owner's. The first experience of a T1–T2 author is a layer of **presets** ("this item is a backpack") that expand onto primitives and built-in content; a preset is **declared by reference** in ordinary content on disk (D1, parameters only), its logic is loaded from its definition when the one pipeline builds the runtime (D6), and it does nothing a person could not write by hand. Full statement: §3.1. *(Added M6, 2026-11, owner direction on #320.)* | An agent (the MCP consumer, api.md §1) can only *compose* what is universal; a feature-shaped piece of engine surface ("input slots", "GUI sessions", a "trade system") solves one case and the next case needs another, which is how the incumbents grew. Universal primitives make each new feature a pack, not a release. But a first-time author must not have to learn primitives, so the first experience is a separate layer that hides them without removing them. | Every piece of engine surface must pass the universality tests (§3.1) or stay out; shipped feature-shaped surface is folded down over time, never deleted from under existing files (primitives.md). Primitives cost more design up front than a feature would. Presets are a second layer to keep and version. |
| **D13** | **Code mode: an agent authors by writing TypeScript against a typed SDK, and content stays files.** All agent changes are a **program** in TypeScript, written against an SDK **generated from the registries** (D5) and run in a **sandbox in the cloud editor's page**. The program's only effect is **authoring operations**: the same validated edits the editor sends, through the one pipeline (D6), with type-check, server dry-run, human review of the diff and transactional apply. The program is **one-shot** and never stored as content (D1) or run as logic on the server. The SDK is also the preferred way for an agent to *read* content and state. Java stays for addons, which add primitives (D12). Full statement: §3.2 and [`architecture/codemode.md`](architecture/codemode.md). *(Added M6, 2026-11, owner direction on #320.)* | An agent that composes many dependent edits, needs precise feedback and must leave something reviewable is served by typed code better than by raw YAML under a skill (a second, drifting schema, late untyped feedback, no structural editing) or by one tool per operation (a large per-server catalog in context, one model round trip per step, no atomic unit). Code that only *stages edits* keeps D1, D4 and D6 intact, where code that runs on the server would not. The research on code as an action format supports efficiency and feedback-driven self-correction, not safety (codemode.md §2.4). | The SDK and sandbox are new components in the editor build; the server needs a transaction operation with a dry-run (codemode.md §10); the sandbox must have no ambient authority; a missing primitive surfaces as a *type error*, which is D12's benchmark running by itself; the sandbox (QuickJS in WASM), the in-page type-check, the approval model and SDK non-publication are the owner's answers (§14.10); the model's host and billing are decided in §14.8 (#351); which model stays open. |

### 3.1 D12 in full

> **Status.** Decided as a direction by the owner on #320 (2026-11). The owner answered the three open questions of the first draft
> on PR #322 (2026-11): presets are declared by reference and resolved at runtime (§14.7), the agent surface is a chatbot in the
> cloud editor over the existing protocol (§14.8), and its milestone sits between M6 and M7 (§14.9). On PR #450 (2026-11-19) the owner
> decided that preset definitions are a user-extensible `preset` content type, and the item spelling stays `mechanics: [backpack: {…}]`
> (§14.7). **Still open:** the preset reference's versioning and its spelling for hosts with no `mechanics:` list (§14.7), and which
> model sits behind the chatbot (§14.8; host and billing decided, #351).
> Companion: [`architecture/primitives.md`](architecture/primitives.md), the audit of today's surface against this decision.

**Context.** Minecraft's content tooling is fragmented: each plugin generalizes one area (resource packs, GUIs, mobs) and the
owner wires them together (§1). Skript is general but makes every author, and every agent, rebuild each primitive from scratch,
with less safety than a typed, validated call. The competing free plugins that ship a web panel stop at resource-pack
authoring with trivial triggers. Materione's difference is **deep logic in one engine**, and the strategic bet of
[#320](https://github.com/xef5000/materione/issues/320) is an **AI-native authoring platform**: one engine that can do anything,
exposed through an MCP-style **tool layer** whose tools and schemas come from registry self-description (D5), so that an agent can build any
feature by composing Materione's building blocks. (The form of that tool layer is **code mode**, D13, §3.2: the agent writes a typed
program that stages the editor's own operations.) The tool layer is the third consumer of the one typed surface (api.md §1), a
peer of the web editor (constraint #2), never a different path (D6). Per the owner's answer (§14.8) it is deployed **at the level of the cloud editor only**: a chatbot
in the editor page calls the editor's own authoring operations over the existing editor protocol; there is no new endpoint. That bet holds only if the building blocks are universal,
and it must not cost the first-time server owner the content-creation experience the editor exists to give.

D12 therefore has **two layers**, and the layers are kept apart on purpose.

#### Layer 1: primitives (the engine, MCP, what is technically possible)

> The engine ships **universal primitives, not a growing list of concrete implementations.** A **feature** is content. The
> engine has no feature-shaped surface.

A surface is a primitive only if it passes five tests (the **universality tests**; primitives.md §2.2 applies them to every piece
of shipped surface):

| # | Test | Fails when |
|---|---|---|
| **U1** | **Name.** It is named for a capability (hold, transfer, key, view, emit, command), not a use case (trade, backpack, shop, input slot). | The name would be wrong in a second feature. |
| **U2** | **Generality.** It works for any key, holder, viewer or host that content names. | It is hard-wired to one: the run's own player, one GUI window, one item. |
| **U3** | **Composition.** Content combines it with the other primitives without engine code. | Wiring it into a new feature needs Java. |
| **U4** | **Self-description.** It is a registry entry with a typed schema and stable diagnostics (D5), so the editor and the agent's tool layer render it. | It is reachable only from code, a hard-coded command or a hand-written tool. |
| **U5** | **Safety.** It validates offline, dry-runs without side effects, fails soft and keeps its crash semantics (D6, §11). | It cannot be tested or rolled back without a live player. |

**The benchmark.** A feature such as `/trade <player>` with a custom two-player UI must be buildable **from content alone,
through MCP, with no new engine code.** If it is not, the gap is a missing primitive, and the fix is to add or generalize the
primitive, never to add the feature. #320's 20 to 30 benchmark tasks are D12's regression suite.

`/trade` decomposes, with no concept called "trade" in the engine, into: **commands as content** with typed arguments and a gate;
**keyed state with a TTL** (variables scoped by an arbitrary key, not only player or server); **a view over state**, rendered for
any number of viewers (a GUI with no "session" concept); **item custody** (Materione holds items on someone's behalf: the escrow
work of #247, [`gui-input-durability.md`](architecture/gui-input-durability.md), is this primitive under a GUI-specific name, and
input slots are one place custody can sit); and an **atomic transfer between holders** with crash recovery (the ledger, whose
reserved `HAND_OFF` kind fits). primitives.md §3 does the decomposition against what is shipped and finds that five of its nine
needs are gaps or half-primitives.

#### Layer 2: presets (the first experience)

> The end-user experience is **not** primitives. A first-time user making a backpack must not learn primitives.

The content editor offers **presets**: quick settings such as "this item is a backpack". A preset wires, behind the scenes, the
built-in resources (the built-in pack, §7.3: for example a built-in backpack GUI) and the logic. The result must feel like a
content-creation experience, not a blank file in an IDE. Presets are the answer to progressive disclosure (§2) for features, the
way the studios' modules are for fields: T1 to T2 meet presets, T4 and agents meet primitives, and the same file is honest
at both.

A preset is bound by seven rules. Together they keep Layer 2 from becoming a second engine.

| # | Rule | Traces to |
|---|---|---|
| **R1** | **A definition made of primitives.** A preset's definition is data: logic and resources built from primitives and built-in resources, never Java behavior. The preset is not a behavior of the engine. | D4, D5 |
| **R2** | **On disk, by declaration.** The author's file *declares* the preset and its parameters; that declaration is ordinary content in a pack. It loads, round-trips losslessly and diffs like any file, and the editor remembers nothing a file does not say. | D1, §5.6 |
| **R3** | **One pipeline.** The preset's logic is resolved and loaded by the pipeline when it builds the runtime, with graph edges so impact analysis sees through the declaration. There is no "apply preset" shortcut in the UI, and nothing is written into the author's files by declaring one. | D6, D2 |
| **R4** | **The by-hand rule.** Nothing a preset does is impossible to do by hand. A preset that needs engine code the primitives lack is a missing primitive. | D12 Layer 1 |
| **R5** | **Define it yourself instead.** An author who needs different behavior does not fight the preset: they write the exact behavior with primitives. A preset can be taken apart into editable content ("Customize") as the route from declaring it to defining it, never as a requirement. | D1 |
| **R6** | **Self-described.** A preset's parameters, and the quick-setting UI built from them, derive from its schema. There is no hand-written editor per preset. | D5, §5.6 |
| **R7** | **One mechanism.** First-party presets ship in built-in packs (§7.3); other packs and add-ons define theirs the same way. | §7.3 |

**How a preset is represented: decided (owner, PR #322; §14.7).** A preset loads its logic behind the scenes. To get a backpack,
an author has exactly two routes: **define the exact behavior themselves** with primitives, or **declare the preset** by
reference with its parameters (for example `rows` and `title`). At runtime the preset's definition, held in a built-in pack or
in a pack, supplies all the logic; the author's files do not carry a copy. **A backpack is therefore not a defined engine
behavior**: today's native `backpack` mechanic is to be folded into a preset over primitives (primitives.md §4.2). The
spelling of the reference and the versioning of a preset's behavior across plugin updates are still open (§14.7).

#### Consequences accepted

1. **A review gate on engine surface.** A change that adds a registry entry, a content type, a native mechanic or a hard-coded
   command states which primitive it is, or which composition of existing primitives already covers it. If neither, it is
   content (a pack), not engine.
2. **Shipped feature-shaped surface is folded down, not deleted.** primitives.md classifies it and proposes directions. Existing
   files keep their meaning (§5.5, §5.6); a fold-down is a migration with a compatibility promise, and each one needs its own
   design and issue.
3. **Generalizing costs design up front.** A keyed-state store is more work than a session map. The cost is paid once; each
   feature afterwards costs the engine nothing. Generality may not regress the performance budgets of plugin.md §9 or a shipped
   durability guarantee: the custody primitive is generalized only after its kill-boundary proof lands (primitives.md §5.1).
4. **Presets are a second layer to maintain and version.** Defining them as data (R1), through the same mechanism for first-party
   and third-party (R7), and exposing them to the agent's tools (R6) keeps the cost bounded.
5. **Features live in packs.** The backpack GUI, a trade UI and a shop are content in the built-in pack or a user's. "The plugin
   works as shipped" (§7.3) becomes a property of a catalog, not of Java.

#### Traceability

| Decision | How D12 relates |
|---|---|
| **D1** | A preset is ordinary content on disk (R2); option (a)'s reference resolves into the built-in pack, the one source D1's M6 amendment lets live in the jar (§7.3). Nothing is editor-only. |
| **D2** | A preset declaration is a graph edge to the preset definition and the resources it uses, so "where is this used" and impact analysis see through it (R3). |
| **D4** | One behavior system stays one. D12 adds that built-in mechanics are canned ECA bundles *only* (§8.1): a built-in mechanic that needs native listeners is evidence of a missing trigger or verb. |
| **D5** | Primitives are registry entries with self-description (U4); that description is what the editor and the agent's tool layer render. Presets self-describe the same way (R6). |
| **D6** | Preset resolution is part of the pipeline; the agent's tools write files and run the one pipeline exactly as the editor does (api.md §2). |
| **D11** | No new endpoint and no new trust model: the agent surface is a chatbot in the cloud editor, an editor client like any other, under the same in-game-approved handshake and permissions, with the relay still untrusted (§14.8). |
| **§7.3** | Built-in packs are where first-party features, and the presets that point at them, live. |

#### What D12 does not do

- It does not forbid concrete built-in *verbs*: `give_item` is a primitive verb; "give an item" is not a feature. The test is the
  name and the generality, not the count.
- It does not remove, rename or break shipped surface (primitives.md §4 proposes directions; §6 proposes issue re-scopes).
- It does not change §12: mob AI, vehicles and pets stay delegated.
- It does not decide the preset reference's spelling or versioning (§14.7), or who runs and pays for the model behind the
  chatbot (§14.8). It does not name the milestone (§14.9: between M6 and M7, name TBD).

---

### 3.2 D13 in full

> **Status.** The six points of the decision are the owner's (#320, 2026-11), recorded as decided. The owner also confirmed on PR
> #326 (2026-11-12) that it is a **new decision**, not an amendment to D12, and answered the design's questions (§14.10,
> codemode.md §1 C7 to C14). **Still open:** from §14.8, which model (host and billing are decided: Cloudflare AI Gateway, #351). Design:
> [`architecture/codemode.md`](architecture/codemode.md).

**The decision, in six points.**

1. **All agent changes go through code mode.** The agent writes TypeScript against a typed SDK generated from registry
   self-description (D5). The program runs in a sandbox, and its only effect is authoring operations: the same validated edits the
   editor sends, through the one pipeline (D6), with validate, dry-run and transactional apply.
2. **Changes are always stored as YAML/JSON (D1).** Code is never the stored source of a feature and never runs as runtime logic
   on the server. Programs are one-shot: the stored files stay canonical, and each change is a new short program.
3. **The SDK is also the preferred way to read** Materione content and state (objects, references, validation results, traces),
   rather than raw YAML or JSON.
4. **TypeScript, not Java.** Java would need heavy sandboxing.
5. **The deployment is the one decided in §14.8.** The agent surface is a chatbot in the cloud editor, an ordinary editor client of
   the existing protocol. No new endpoint; the relay stays untrusted.
6. **Java remains for addons**, which add primitives (D12), not features.

**Why a decision of its own, not an amendment to D12.** D12 says *what the engine ships* (primitives, with presets above them).
D13 says *how an agent authors against it*, and carries two bans that deserve to be cited by number in review: **code is never
stored content and never runs on the server**. They bind work that has nothing to do with the primitive audit (an SDK change, a
sandbox change, a new editor feature), so a reviewer should be able to say "D13" and not "D12 layer 3". D13 also refines what §14.8
recorded as the agent's tools (§14.10). The cost is one more number to keep in the traceability tables; the owner chose it over a third
layer in D12 (PR #326, codemode.md C14).

#### What is and is not allowed

| Allowed | Not allowed |
|---|---|
| A program that reads through the SDK and stages editor operations | A program that writes a file, calls the pipeline, or applies its own change |
| A sandbox in the cloud editor's page with no ambient authority | Execution on Cloudflare, on the game server, or in the editor's own origin |
| The SDK generated from registries, including addon registrations | A hand-written list of content types, actions or mechanics in the SDK |
| A program kept as a review witness and an audit digest | A program kept as the source of a feature, or re-run to regenerate files |
| A missing primitive reported as a type error | A workaround that fakes the primitive in content |
| New content applied without approval; the owner's approval, once per existing object per session, before changing or deleting it (codemode.md §5.6) | An agent that grants its own approval, or changes existing content the owner has not approved |

#### Consequences accepted

1. **One more component to build and keep honest:** the SDK generator and core, the sandbox, and a checked mapping from SDK writes
   to editor operations (codemode.md §7). Its tests (golden `.d.ts`, a program corpus, sandbox ban tests) are part of the work.
2. **The server needs a transaction operation with a dry-run** over the heterogeneous edit list (codemode.md §10). Today's atomic
   unit, `bulk`, is one pack and 50 documents. *(Built in #341: `AuthoringApi.transaction`, api.md §3.3.1; the one-pack and 50-document limits are kept, codemode.md C12.)*
3. **The type error is the signal for a missing primitive.** A benchmark task that fails on a gap fails visibly; the count of those
   failures measures D12's debt.
4. **Agent context carries a slice of the SDK, not the catalog**; the checker holds the whole surface and teaches the rest.
5. **The model call is outside this decision** and is decided in §14.8 (#351): it goes through a model proxy to Cloudflare AI
   Gateway, it is the one place content leaves the end-to-end boundary of §9.2, and it is bound by the Cloudflare cost guardrails.

#### Traceability

| Decision | How D13 relates |
|---|---|
| **D1** | The program is never the source of a feature; its output is edits to files. The raw `putDocument` stays a human T4 tool; the SDK has no raw write. |
| **D2** | References are typed handles checked before the server checks them; impact analysis is part of the read API and of review. |
| **D4** | No second behavior language: a program is authoring-time code that produces ECA data, never behavior. |
| **D5** | The SDK is generated from self-description; an addon's primitive is usable with no SDK code. |
| **D6** | Type-check, run, dry-run, review and apply funnel into the one pipeline; the SDK cannot apply. |
| **D8** | No code runs on game threads; nothing new crosses the thread gateway. |
| **D11** | The sandbox is in the cloud editor's page; no new endpoint, no new trust model, relay untrusted. |
| **D12** | The SDK shows primitives and presets as what they are (a preset is a declaration, R2); a missing primitive is a type error. D13 is how D12's agent consumer works. |
| **§5.6** | One schema source: the SDK types come from the registries; the write API cannot reach a field the schema does not describe. |

#### What D13 does not do

- It does not decide the model provider or billing (§14.8). The sandbox, the type-check location, SDK publication and the approval
  model are the owner's answers recorded in §14.10, not part of the decision itself.
- It does not add a way to run code on the server, or an endpoint.
- It does not change the editor as a human surface: the editor's forms and operations are unchanged, and are what the SDK maps onto.

---

## 4. System shape (the five planes)

Materione decomposes into five planes with strict data-flow direction:

```
                         ┌──────────────────────────────────────────────┐
                         │                WEB EDITOR PLANE               │
                         │  Browser SPA · Blockbench (unmodified) · API  │
                         └───────────────┬──────────────────────────────┘
                                         │ outbound HTTPS via the relay
                                         │ (payload store + signed frame mailbox),
                                         │ or direct to embedded server on LAN
 ┌──────────────┐        ┌───────────────▼──────────────────────────────┐
 │ CONTENT      │ files  │              AUTHORING / CONTROL PLANE        │
 │ (T4 users,   ├───────►│  Document store · validation · audit · file   │
 │ git, packs)  │◀───────┤  watcher · diagnostics                        │
 └──────────────┘ writes └───────────────┬──────────────────────────────┘
                                         │ same pipeline as /reload
                                         ▼
                         ┌──────────────────────────────────────────────┐
                         │                COMPILE PLANE                  │
                         │  Content graph → allocation → resource pack   │
                         │  (+ datapack: trims; floor paintings/jukebox) │
                         └───────────────┬───────────────┬──────────────┘
                                         │ pack          │ typed definitions
                                         ▼               ▼
                         ┌──────────────────────┐  ┌──────────────────────┐
                         │    DELIVERY PLANE    │  │     RUNTIME PLANE    │
                         │ self-host · S3 · CDN │  │ registries · ECA     │
                         │ proxy dedup · prejoin│  │ blocks · furniture · │
                         └──────────┬───────────┘  │ HUDs · menus · …     │
                                    │  pack URL   └──────────┬───────────┘
                                    ▼                        ▼
                              PLAYER CLIENTS  ◄──────────── LIVE SERVER
                                                  (Paper / Folia)
```

The **same compile pipeline** runs identically whether the trigger is a web-UI save, a file edit
picked up by the watcher, `/materione reload`, or server startup. There is exactly one path from
source files to running content (D6) — no "UI applies changes directly" shortcut exists.

---

## 5. The content model — how Materione understands content

This is the heart of the system.

### 5.1 Resource

A **resource** is the atomic unit of content. Every resource has:

- **Identity**: `namespace:id` (e.g. `mystuff:ruby_sword`). **One namespace per pack**,
  enforced unique among enabled packs (two enabled packs claiming the same namespace is a
  load-time validation error, reported precisely). Within a pack, ids are unique per content
  type. `minecraft:` is reserved.
- **Type**: one of the registered content types (item, block, furniture, glyph, hud, menu,
  dialog, sound, recipe, armor-set, painting, …). The type set is extensible via registries (D5).
- **Facets**, per D3:
  - *Appearance* — everything that compiles into the pack: model reference, textures, sounds,
    display transforms, font data, animations.
  - *Behavior* — everything the server does: ECA rules, mechanics, interaction handlers.
  - *Metadata* — display name, tags, permission, documentation blurb. There is no per-resource category field: a
    browser organises by pack and folder (§7.2), so a category is a folder an author makes.
- **Provenance**: which file, which pack, which schema version, when last changed.

### 5.2 Pack

A **pack** is the unit of modularity, distribution, enablement, and import/export — the
ItemsAdder insight (drop-in `contents/<pack>/` folders), kept. Packs:

- own a namespace, a manifest (id, version, schema version, dependencies, credits);
- contain both config **and** assets together (self-contained, zip-and-share);
- can be enabled/disabled, updated, and replaced as units;
- are the granularity of the marketplace/ecosystem and of migration converters.

`feature-parity.md` §2 showed the incumbents organize content differently (ItemsAdder packs vs
Oraxen/Nexo flat folders). We take the pack model and make it universal — it is strictly more
structure, and structure is what the UI, validation, and sharing need.

### 5.3 The content graph

Resources reference each other through **typed, validated edges**:

```
 recipe ──requires/gives──► item ──uses-model──► model ──has-texture──► texture
 menu   ──displays────────► item            hud ──uses-glyph──► glyph
 furniture ──runs-action──► action ──gives──► item
 item ──inherits──► template        block ──drops──► loot-table ──► item
```

The graph is not an implementation nicety; it is the product:

- **Safety** — deleting a texture immediately reports the 4 items that break; adding a recipe
  for an item that doesn't exist is a load error with a fix suggestion, not a runtime surprise.
- **Feature depth** — autocomplete in the web UI ("which items can this menu display?") is a
  graph query. Dead-content detection, impact analysis, and "where is this used?" are graph
  queries.
- **Intertwining** — the thesis of `idea.txt` is literally "intertwine every feature with each
  other". The graph is the intertwining, made inspectable.

### 5.4 Validation levels

Validation is staged, and **every stage produces structured diagnostics** (resource id, file,
line, severity, human message, suggested fix) that surface both in the web UI inline and in
`/materione doctor`:

1. **Syntax** — file parses.
2. **Schema** — fields are the right types/ranges for the declared schema version.
3. **Semantic** — references resolve; combinations are coherent (a block needs a block-model
   kind, not an item-model kind).
4. **Platform** — the resource's requirements are satisfiable on the running server version
   (D10 gate: e.g. a 1.21.6 feature used on a 1.21.4 server).
5. **Build** — the compiler can actually allocate it (font space left? note-block states left?).

A resource that fails any stage is **quarantined** (excluded from compilation and runtime) with
its diagnostic; the rest of the pack loads (D6). Quarantined content is visible in the UI as
"broken, here's why", never silently dropped.

### 5.5 Schema evolution

Content schemas carry a version in the pack manifest. The pipeline migrates old schemas forward
through a declared chain, so packs authored a year ago still load. This is a durable promise the
incumbents' de-facto formats don't make, and it is only cheap if designed in from the start.

### 5.6 Lossless round-trip (the dual-surface invariant)

Because both the editor and hand-editing are complete surfaces (constraint #2), one invariant
makes that honest rather than aspirational: **a document loaded, untouched, and saved is
byte-identical** (comments, ordering, blank lines, unknown fields included). Consequences:

- Parsers preserve **unknown fields** (forward compatibility: a newer pack's fields survive an
  older plugin round-trip) and documents carry their own formatting context.
- There is **exactly one schema definition** per content type (the registry's self-description,
  see plugin doc §3) that drives validation, editor forms, docs, and migration — never a second
  hand-maintained copy.
- Editor saves produce **minimal diffs** (only fields the author touched change), so pack repos
  stay git-reviewable. Hand-written per-editor forms are forbidden for the same reason they're
  forbidden in the plugin: they drift.

### 5.7 Player-visible text: the stored form (decided M5, 2026-10, issue #151)

Item names and lore, block and furniture names, painting titles and authors, and every later
surface that shows authored text to a player store that text in **one string form: a MiniMessage
subset**, with Materione's
own tags in the same syntax.

| Construct | Stored as |
|---|---|
| Color | `<red>` (the 16 named colors), `<#f9731e>` |
| Gradient (2 to N stops) | `<gradient:#f9731e:#ffd27a>Ruby Sword</gradient>` |
| Decorations | `<b>`, `<i>`, `<u>`, `<st>`, `<obf>` |
| Glyphs, spacing, shader effects | `<glyph:id>`, `<g:id>`, `<shift:N>`, `<effect:pack:id>…</effect>`, `:emoji:` |
| A literal `<` or `\` in text | `\<`, `\\` (MiniMessage escaping) |

Rules:

- **Legacy codes stay valid input forever.** `&`- and `§`-codes (`&c`, `&l`, `&#rrggbb`,
  `&x&r&r&g&g&b&b`) parse into the same components, including mixed into a MiniMessage string.
  Nothing on disk needs migrating.
- **The editor never writes legacy codes.** It shows `&`-codes as the formatting they mean when
  it loads a value, and turns a code the author types into formatting as it is typed (the way
  Ctrl+B works in a word processor). What it saves is MiniMessage.
- **An untouched value is never rewritten** (§5.6). The editor emits a new string only when the
  author changes what the text looks like. An edit that ends where it started gives back the
  original bytes, and an edit to one lore line leaves the other lines' bytes alone.
- **Authors never see MiniMessage in the content editor.** The stored string is visible where
  the file is: the raw YAML view of Files. There is no "raw" toggle on the text control.
- The field type stays a YAML string (a list of strings for lore). The registry marks a field
  as rich text with the `formatted-text` / `formatted-lines` editor widget. That widget is the
  one schema source for both the plugin pipeline and the editor.

**Why MiniMessage and not a structured span list.** A YAML list of `{text, color, bold}` spans
was the alternative. It is unambiguous, but it turns a one-line name into a nested block, so
hand-editing (D1, constraint #2) gets worse. It changes every existing value's YAML shape, so
it needs a schema migration, and it cannot hold the glyph and effect tags that already live
inline in these strings. MiniMessage keeps one readable scalar per line, is the format Paper
ships and the other content plugins accept (packs move between them), and is already the
syntax family of Materione's `<glyph:…>` tags. Its cost is a parser on both sides. Both
parsers are tested against one shared fixture file (`fixtures/text/rich-text.json`, plugin
doc §6.1), so they cannot drift apart silently.

---

## 6. The content pipeline

```
 files ──► parse ──► validate(1–4) ──► CONTENT GRAPH ──► allocate ──► compile pack
                          │                                   │            │
                     quarantine                            persist        datapack
                          ▼                                   ▼            ▼
                     diagnostics ──────────────► shadow-swap  ◄────── build(5)
                                                          │
                                            diff & apply atomically ──► runtime
                                                          │                 │
                                                    rollback on failure    └► delivery:
                                                                            pack URL → players
```

### 6.1 Load (async, off-thread — D8)

Parse and validation never touch the main thread. The result of a load is a **complete,
validated content graph** or a precise set of diagnostics — never a half-applied state.

### 6.2 Compile

The compile plane turns appearance facets + assets into:

- a **resource pack** (models, textures, fonts, sounds) — generated via the `creative` library;
- **datapack artifacts** where Minecraft requires them (the trim-based armor option; custom
  paintings and jukebox songs take the registry seam on 1.21.6+ and the datapack on the
  floor);
- **server-side definitions** (registries of items/blocks/furniture/HUD behaviors).

Compilation is pure: same input graph → byte-identical output (D7). That makes golden-file
testing trivial and regressions obvious.

### 6.3 Stable allocation (the detail that makes or breaks trust)

Model ids, glyph codepoints, and hijacked block states (note-block ~800, tripwire ~127, chorus
~63 — see parity doc §3.5) are *finite namespaces* that the compiler allocates. Rules:

- Allocation is driven by a **persisted allocation table** (in `storage/`, durable — see below),
  treated as **append-only**: adding content never shifts existing assignments; removing content
  leaves a tombstone (reclaimable only via an explicit, announced compaction command).
- **The table is durable state, not a disposable artifact** (D7 amendment). Tombstones record
  ids that *were* in use — information the content graph no longer contains. A naive
  rebuild-from-graph would happily reassign a retired note-block state while worlds still hold
  placements of the old block. Therefore: the table is backed up with `storage/`, and a
  rebuild-from-graph (only possible if the table is lost) is an **audited, admin-confirmed
  event** that warns exactly this.
- Exhaustion of any namespace is a *build-level diagnostic* with per-type guidance, not a
  runtime oddity.

### 6.4 Apply & hot reload (transactional)

Applying a new graph is a **shadow-swap**: build the new runtime state fully, diff against the
old, then swap atomically. On any apply failure, the previous state keeps running and the
failure is reported. The diff drives:

- registry swaps, recipe updates, datapack application;
- **placed-content migration** — placed custom blocks/furniture whose definitions changed are
  migrated (model swap) or flagged; definitions *removed* invoke a declared per-resource policy
  (keep-flagged / replace-with-air / replace-with-vanilla), surfaced to the admin before apply,
  never guessed;
- **restart-required honesty** — some changes cannot hot-apply because Minecraft bakes them at
  boot: painting/jukebox registration composes once per boot (registry events on 1.21.6+,
  datapack load on the floor), and trim sets and worldgen modifiers load with the datapack.
  These are
  their own diff class: the pre-apply report lists them as **restart-required**, they are
  staged for the next boot, and `/materione doctor` reports pending restart-required changes.
  Nothing pretends to be live that isn't.
- pack re-delivery: versioned URL + resend/prompt to online players.

### 6.5 Triggers

Startup · `/materione reload` · web-UI save (single resource → targeted recompile) · file
watcher (hand edits by T4 users) · pack import. All funnel into the same pipeline.

---

## 7. Content organization on disk

### 7.1 Server-side layout (plugin data folder)

```
plugins/Materione/
  settings/                  ← plugin configuration (delivery, web server, permissions)
  content/packs/             ← THE SOURCE OF TRUTH (D1) — user content lives here
                             │  (the plugin's own built-in packs are not here: they are
                             │  read-only and read from the plugin jar, §7.3)
  generated/                 ← pack output, indices, caches (disposable, rebuildable,
                             │  gitignorable — D7)
  storage/                   ← DURABLE plugin state: allocation table, web tokens, audit
                             │  log, local player state — backed up with the server (D7)
  blockbench/                ← pinned Blockbench build + our Blockbench plugin (D9)
  logs/                      ← diagnostics history, reload reports
```

Two invariants:

- **Settings and content never mix.** Incumbents blend plugin config with user content; we
  don't. Settings are about *the server*; content is *the product being built*.
- **`content/` and `generated/` are the only folders a user or the UI ever writes.** Everything
  else is ours. `storage/` is plugin-written but **operator-backed-up** — it is part of the
  server's state, not a cache (§6.3).

### 7.2 Pack layout

```
content/packs/<pack-id>/
  pack.yml                   ← manifest: id, version, schema version, depends, credits
  items/*.yml                ← one content type per file set…
  blocks/*.yml
  furniture/*.yml
  glyphs/*.yml
  sounds/*.yml
  paintings/*.yml
  effects/*.yml
  huds/*.yml
  menus/*.yml
  dialogs/*.yml
  recipes/*.yml
  templates/*.yml            ← shared inheritance bases
  assets/
    textures/  models/  fonts/  sounds/  optifine-legacy/ (if any)
```

Rules that matter for robustness and tooling:

- **A file contains resources of exactly one content type**, keyed by id. (Ecosystem-compatible
  with incumbent converters, keeps parsing and error reporting precise, keeps web-UI writes
  small and atomic.) One exception, for a directory that names it (`currencies/`, logic.md §18, #469): a file with
  no keyed resource and with top-level fields is one resource, named by the file's name and holding those fields.
  A file that mixes the two shapes, or declares nothing, is reported (`MTR-0008`, plugin.md §5) with the shape it
  should have; no directory takes the flat form unless it is named there. The editor and code mode see a flat file as the
  one resource it holds (listing, form, edits written at the file's top level with the file otherwise untouched; #475).
- **Content directories may have subfolders.** Every `*.yml` beneath a content directory, at any
  depth, is a content document (`items/weapons/sword.yml`); dot-directories such as
  `.materione/` are never content. A resource's identity is its key, never its path, so folders
  organise files without renaming anything. The discovery rule is specified in plugin
  architecture §4.2.
- **Folders are the author's categories.** Folders under a content directory carry no meaning for identity
  (above) and all the meaning a browser needs: the in-game browser (runtime-systems §8.3) walks packs, then
  these folders, then the entries. Folders under `items/`, `blocks/` and `furnitures/` merge into one tree, so
  `items/gems/ruby.yml` and `blocks/gems/ruby_ore.yml` sit in one folder `gems`. Nothing has to be labelled, and
  nothing is labelled twice.
- **Config and assets colocated in the pack** — a pack zips into a shareable unit as-is.
- **Hand-authored vs generated are separated by directory**: users author `assets/` and `*.yml`;
  the compiler writes only `generated/`. Nothing the compiler writes ever overwrites something a
  human wrote.
- The file format is **interchange-first**: importers (ItemsAdder/Oraxen/Nexo — the parity doc's
  #1 adoption lever) land content in this exact layout, so imported content is indistinguishable
  from native content thereafter.

### 7.3 Built-in packs (decided M6, 2026-11, owner decision on #284)

The plugin runs on its own backend: content the plugin itself needs is a pack, loaded through Materione's
normal pipeline, like a pack a server owner wrote. The first is the pack `materione`, which holds the
in-game content browser as a `gui` resource (runtime-systems §8.3). It is a proof that the system works for
what ships with it, and the code may rely on a built-in pack existing as a guarantee of the pipeline (a pack
that is read from the jar cannot be missing or half-edited) without naming it.

| Rule | Statement |
|---|---|
| **Location** | Inside the plugin jar, on the classpath at `builtin-packs/<id>/` with the layout of §7.2. `builtin-packs/index.txt` lists the ids a jar ships, one per line. It is **not** extracted to `plugins/Materione/`, so no file on the server's disk can change it. |
| **Read-only** | Nothing writes to a built-in pack. The editor does not list it among the packs it edits, `browse.packs` reports it separately (`builtin`), the authoring API cannot create a pack with its id, and the document store neither lists nor creates a folder of that name. |
| **Pipeline** | The parse stage reads it from the jar's file system with the same discovery rule as a pack on disk (`PackLayout`), **first**, before the packs in `content/packs`. It is validated, graphed, allocated, compiled, applied and refreshed by the same stages, and it is included in every reload: a targeted reload (one pack, a file set) never touches it and never drops it. It has no fingerprints, because it cannot drift. |
| **Namespace** | A built-in pack's id is its namespace. The namespace `materione` is reserved for built-in packs, as `minecraft` is reserved for vanilla (§5.1). |
| **Override** | A folder in `content/packs` whose name is a built-in pack's id **cannot** override, extend or replace it. The folder is ignored whole (none of its resources reach the pipeline) and the pipeline reports **`MTR-0095`** (error) naming the folder. Renaming or removing the folder is the fix. |
| **Fail-soft** | A built-in pack that cannot be read from the jar (a damaged jar) is reported with **`MTR-0096`** (error) and left out; the server runs without it, and whatever depends on it, such as `/materione browse`, says the GUI is not live. A built-in document that does not parse or validate is quarantined like any other. |
| **Permissions** | A built-in pack's resources name permission nodes like any resource (`materione.browse`, `materione.browse.get`). The plugin declares those nodes at enable with the operator default, as it does for `materione.give`. |
| **No special case** | No code names a built-in pack or one of its resources, except a command alias that opens a GUI by id through the generic opener (`/materione browse`). The browser is a GUI like any other: its list is the `content` list source, its search is the `prompt` action, its navigation is `view.open` and `view.back`. A preset (D12, §3.1) that points at a built-in resource is not an exception: it is content naming content, as a user pack may, resolved by the one generic pipeline stage and not by code that knows the resource's id. |

Why a classpath pack and not a seeded one: seeding copies files into `content/packs` where the owner can edit
them (so the code could no longer assume the GUI is as shipped) and where an update has to merge with those edits.
Reading from the jar makes "the plugin works as shipped" a property of the install, and an update of the plugin is
an update of its pack. This is also where D12's first-party **features** live: the backpack GUI, and the presets that point at
it, are content in a built-in pack (§3.1). Why not code-built windows: a second, private way to build a GUI is what D5 and D6
forbid, and it leaves the GUI runtime untested by the plugin's own use.

---

## 8. Runtime & behavior architecture

### 8.1 One ECA engine (D4)

- **Events**: clicks, breaks, places, equips, drops, deaths, inventory interactions, menu
  clicks, HUD thresholds, timers — normalized across content types ("a menu click and an item
  right-click are the same event shape").
- **Conditions**: a single expression engine (pluggable; one default), with PlaceholderAPI
  available in all text. Conditions compose and negate.
- **Actions**: one action vocabulary — give item, run command, send message/dialog, play sound,
  set HUD value, open menu, spawn/despawn furniture, modify variable, fire custom action.
  The same action list an item runs on right-click is what a menu button runs, what a dialog
  submit runs, what a furniture interaction runs.

**Built-in mechanics** (soulbound, backpack, auto-smelt, lifeleech, aura, …) are *canned ECA
bundles with parameters*, registered exactly like third-party mechanics (D5). This keeps the
parity catalog extensible without core churn. Under D12 (§3.1) the catalog is a set of presets
over primitives: a mechanic that needs native listeners where ECA would do is evidence of a missing
trigger or verb, and the fix is the primitive, not another native (primitives.md §4.2).

### 8.2 Platform isolation layer

Everything that touches version-sensitive surfaces — data components, ItemModel JSON, display
entities, equipment slots, dialogs API — lives behind one internal `platform` boundary with a
per-server-version capability descriptor. The capability descriptor also powers **platform
validation (§5.4 level 4)** and the web UI's "this feature needs server 1.21.6" hints. Mojang
churns the component surface every release; the blast radius of an update must be one module.

### 8.3 Persistence

| Data | Home | Why |
|---|---|---|
| Content | files (`content/`) | D1 |
| Placed blocks/furniture | **chunk PDC** (CustomBlockData / MorePersistentDataTypes) | Placement data lives and dies with the world — no external DB to desync, no orphans after a world copy/restore. An index cache (in `generated/`) accelerates lookup and is **rebuildable by chunk scan** (self-healing). |
| Allocation table | `storage/` | **Durable, not disposable** (§6.3): tombstones hold id-history the graph no longer contains. |
| Player state (HUD values, cooldowns, menu prefs) | player PDC; cross-server state behind a storage interface (local default, Redis/SQL adapters later) | Single-server works with zero setup; networks have an upgrade path without content changes. |
| Web sessions / audit | `storage/` | Survives restarts, inspectable. |

### 8.4 Delivery

Pluggable hosting backends behind one SPI (self-host HTTP, S3/R2, external URL, …), per D5.
Versioned pack URLs (cache-busting), proxy-side dedup for Velocity/Bungee networks, pre-join
send on 1.21.7+, and optional post-processing (obfuscation, PackSquash) as pipeline steps.
Pack delivery is observable: who has which pack version, resend failures, etc.

Authoring separates **candidate hosting** from **published delivery** without creating a second
content or runtime environment. Every successful editor change still updates canonical files and
runs the one pipeline through the normal shadow-swap (D1/D6). When pack bytes change, the resulting
immutable hash is the candidate: it is sent immediately only to the player who opened that editor
session. The durable published hash remains the join/default version for everyone else. The editor
reports the candidate hash as available; that status alone does not prove delivery or player
acceptance. An explicit publish operation promotes only the exact candidate hash submitted by the
publisher; promotion is rejected if a newer candidate exists. Promotion moves a version
pointer and sends that version to online players -- it never recompiles or substitutes newer bytes.
Runtime-only changes with identical pack bytes apply normally and need no promotion.

The delivery backend retains every published version and any active candidate within its bounded
version window. The published pointer lives in `storage/`, survives restart, and is the only
version sent on join. Candidate sends are bound server-side to the authenticated player that
opened the session; a browser cannot select an arbitrary recipient. Console-origin sessions may
author and publish but have no implicit in-game preview recipient.

### 8.5 Network mode (multi-server)

The plugin is single-instance by design, but real deployments are networks (Velocity/Bungee
with survival + creative + minigame backends). The architecture recognizes **one network
authority** per network, chosen in settings:

- **Solo (default)**: each server is its own authority — loads its own packs, serves its own
  pack URL. Zero configuration; identical to a standalone server.
- **Network authority**: exactly **one** backend is the authority — it owns the content files
  (or pulls them from a shared volume/git), runs the compile pipeline, and publishes the pack +
  **compiled runtime definitions** to the other backends. Non-authority servers load the
  compiled definitions (no local pipeline run), enforce the same pack hash, and refuse to
  drift (a backend with a different hash reports to the authority and `/materione doctor`).
- Player-facing traffic always flows through the **proxy pack-dedup** (one send per player per
  network, not one per backend hop), and cross-server player state (HUD values, cooldowns)
  flows through the storage interface (§8.3) when an adapter is configured.

Editor sessions in network mode attach to the **authority** only — editing is inherently a
whole-network operation, and there is exactly one source of truth (D1) to edit.

---

## 9. The web editor plane

### 9.1 Shape — outbound-only by default, direct when possible

Editor connectivity comes in two modes, speaking the **same versioned API**:

- **Relay mode (default, zero configuration).** The editor SPA is hosted centrally (by the
  project — open-source, self-hostable) and is *stateless*. The Minecraft server and the
  browser never connect to each other; both dial **out** over plain HTTPS to one open relay:
  a **payload store** (bulk data — pack dumps, edited documents, compiled previews) plus a
  **signed frame mailbox** (a channel the server creates; sealed messages flow both ways by
  long-polling — no WebSocket, no long-lived cloud state, per the D11 amendment). This is
  the proven LuckPerms editor model, adapted: an admin runs `/materione editor`, gets a
  URL, and edits — no port-forwarding, no reverse proxy, no static DNS, works identically
  behind shared hosting, NAT, or a proxy network.
- **Direct mode (opt-in).** The plugin embeds the same HTTP + WS API in a local server (bound
  to localhost by default; reverse-proxy pattern documented for teams). For LAN, air-gapped, or
  "I self-host everything" setups — and as the explicit alternative if relay infrastructure is
  ever unreachable (never an automatic fallback: whether the port is reachable from the admin's
  browser is unknowable server-side). The cloud editor switches to a local listener on its own
  only after the browser proves, with a session-bound signature, that it can reach it
  (web.md §4.4).

The frontend is a **separate build artifact** (SPA) — no Node on the server, no build step for
the admin. It talks only to the documented API, which is therefore also the automation surface
for CI (pack repos can drive it).

Screens (product-architecture level): **Dashboard** (server health, published/candidate state,
pending diagnostics) · **Content browser** (a resource catalog per content type, within pack
folders: named rows, list/grid layouts, search, create/rename/duplicate/move/delete) · **Type
studios** (item, block, furniture, glyph, HUD, menu, dialog, recipe, sound, painting) · **Asset manager**
(textures/models/sounds, including the built-in pixel editor) · **Advanced files**
(filesystem/YAML surface for T4) · **Diagnostics center** · **Live preview**. Each screen owns the
whole main area; the pack switcher and release state live in the app header, because they belong
to the session rather than to any one screen. Pack creation is a one-time project onboarding step;
normal T2/T3 authoring does not expose content directories or require file operations.

**As built (M5 editor-trust follow-up):** the authoring shell is items-first: Content opens on Items,
with Files as the full-fidelity authoring surface. Problems, Activity, and Server are support
destinations; rail labels are expanded by default, and the Activity dock starts collapsed. The
separate Assets screen in the product inventory is not present in this slice; assets are reached
through studio slots and Files. This keeps the flagship resource flow first without creating a
parallel content model.

**As built (M5 guided authoring):** a **Start** workspace heads the rail (Content stays the landing
view). It derives creation starters from the registered content types, lists diagnostics that name a
resource with a direct **Fix** into the studio field they target, shows unsaved drafts, and
summarises the behaviour this server registers (built-in and add-on mechanics, the events rules can
react to). It owns no content state: every starter hands off to Content and the studio, which write
through the one pipeline (D6).

### 9.2 Auth & trust — the relay is untrusted

Because relay infrastructure is operated by the project (or a third party), it is treated as
**hostile** by design, exactly as LuckPerms treats bytebin/bytesocks:

- **Session initiation is in-game.** `/materione editor` creates the session; the resulting
  URL (containing an unguessable payload id) is given to the admin in-game. The URL is a
  capability — its secrecy is the transport-level auth, and it is short-lived.
- **Signed handshake.** On connect, the editor sends a `hello` with a nonce, its public key,
  and the session id; the server replies after the admin confirms trust **in-game** (the nonce
  disambiguates when multiple editors connect). Thereafter, both directions sign every message
  (LuckPerms uses SHA256withRSA); the server rejects unsigned or wrongly-signed traffic, and
  rejects any browser key not explicitly trusted for the session.
- **End-to-end encryption of payloads.** Session content uploaded to the payload store is
  encrypted client/plugin-side with a session key negotiated in the handshake — the relay
  stores ciphertext, always. (This goes one step beyond LuckPerms, whose payloads are
  compressed but readable by bytebin; our editor edits whole content packs, which are more
  sensitive than permission lists.)
- **Permissions stay in Minecraft.** A browser session is bound to an in-game identity by an approval a server
  admin gives in game (`materione.admin` sees the prompt), and there is no parallel auth system to drift.
  Rate limiting and session expiry apply. Full audit log of who changed what, when.
  **An approved editor session has full editor rights** (owner decision, #358, 2026-11-14): the editor is a tool
  for server admins, so a session is not narrowed by per-node checks today. The permission taxonomy stays declared
  once (web doc §4.2 groups map onto it): `materione.editor` (open editor sessions), `materione.edit.<pack>`
  (write a pack's content), `materione.pipeline` (trigger reloads/apply), `materione.admin` (settings, delivery,
  delete). In-game commands check these nodes. On the editor's write paths the checks are **present but always
  pass for a session**; they refuse only what no session may do (writing a built-in pack). They become real
  when team roles are built (teams, T2 to T3), and that is the point at which a session carries its player's own
  nodes. Nothing may claim before then that a per-pack node protects content from an approved session.
- **An agent acts as its user** (owner decision, #358): the chatbot's rights are a subset of the session's, and
  in M6.5 they are equal. The agent's actor is derived from the session's and can never be wider. Any session
  with edit rights may revert a transaction another session applied; the audit records who. The per-object
  approval of D13 is enforced in the editor page, which shows the diff and sends the transaction only after the
  user approves; the server records the approval it was told about and does not verify it (codemode.md §5.6).
- **Mode separation.** The pack self-host server (public, read-only file serving) and the
  editor API (authenticated everything) are separate listeners with separate trust levels.

### 9.3 Blockbench integration (D9 boundary)

Blockbench (GPL-3) runs **unmodified** in the browser from a pinned artifact under
`blockbench/`, served as **static assets by the editor SPA host** (the editor's own CDN/origin
— never an inbound connection to the game server, keeping D11 intact). A **Materione
Blockbench plugin** (explicitly permitted to be any license by
Blockbench's plugin exception) adds "save to Materione" and model presets, communicating with
our editor/API across a message boundary. We never vendor or patch Blockbench source; upgrading
Blockbench is a pin bump. If a fork were ever needed, it stays a separate project — never inside
this codebase.

Blockbench is a contextual asset editor, not a top-level application the author organizes
manually. **Create model** / **Edit model** opens the pinned build from the owning resource's
appearance field with pack, model, source-project, revision, and return context — as a workspace
over the resource's studio, never as a peer application. The author never sees a start screen or a
format picker: the resource's `.bbmodel` source is loaded when it exists, and otherwise a minimal
project of the correct format is synthesised with the resource's texture pre-attached. Save-back
stages the model JSON, textures, optional `.bbmodel` source, relationship metadata, and owner-field
patch as one revision-checked authoring transaction, with every target derived from the owning
resource (an advanced disclosure covers the rare case where they must differ). Existing model
references remain valid without relationship metadata. On save the bridge is asked for a render,
cached as authoring metadata under `.materione/thumbnails/` — excluded from the compiled client
pack exactly like `model-links.json` — so studios and the content browser can show a model without
launching Blockbench. Only `Blockbench`, `Codecs`, `Project` and `Texture` are relied on; anything
else (render capture, project construction) is feature-detected and degrades to a documented
fallback, so a pin bump cannot break the flow silently. The bridge is capability-limited to
import/export/render messages, verifies the exact iframe window and origin, and never receives
editor session keys or filesystem access.

Textures do not require Blockbench at all. The editor ships its own **pixel editor** — pencil,
eraser, flood fill, eyedropper, line, rectangle, vertical mirror, zoom/pan, bounded undo/redo, PNG
import/export — opened in place from a studio's texture slot or from the asset manager. It is a
plain client of `assets.put`; creating a texture for a resource that has none also writes the
owning field, so a new resource is never left pointing at nothing. Its pixel arithmetic is a pure
module pinned by tests.

### 9.4 Editing model & concurrency

The API exposes the filesystem as a **document store**: structured reads/writes per resource,
atomic per-save writes, revision numbers per resource (stale writes are rejected with a visible
conflict; the author must inspect and reapply rather than silently clobbering). The file watcher
feeds external edits (hand-edited YAML, git pulls) back into all connected editors in real time.
Live preview closes
the loop: save → pipeline → targeted reload → visible in a connected game client within seconds.
The editor's reload push is server-wide, not correlated to one save; when the UI has no matching
outcome signal, it must leave that save's runtime result unknown rather than infer success.

The primary editor is resource-first. A short creation flow derives safe ids and paths, then opens
one visual studio organized by the domain facets in D3 (identity, appearance, gameplay, behavior,
advanced). Forms render from richer registry self-description -- labels, grouping, constraints,
reference targets, structured children, and conditional visibility -- rather than from field ids
or hand-written per-type schemas. A studio renders only what it can also write back safely; every
remaining key is reported to the author ("N fields are only editable in Advanced Files") with a
direct link, and is never rewritten by a studio save. Explorer, revisions, paths, and raw YAML
remain complete T4 surfaces under progressive disclosure.

Multi-file authoring actions (resource creation, coherent field batches, and Blockbench save-back)
are server-side transactions: validate every path and revision, stage all bytes, atomically promote
the set, record one audit summary, and enqueue one reload. Failure leaves no partial assets,
attachments, revisions, or success-shaped response. The stateless SPA may hold a bounded unsaved
draft, but durable draft, candidate, and publication state remain server/filesystem-owned.

The M5 editor-trust follow-up implements that allowance as a cap of 32 per-document drafts held
only in the current browser tab's memory and shared by Content and Files. Explicit **Save & apply**
uses one revision-checked field batch or a full-document write; unchanged files are not written.
Drafts survive workspace navigation and an unexpected disconnect in the same tab. Reconnect checks
the plugin signing identity and reconciles drafts against server files without replaying writes;
refreshing or closing the tab has no durable draft recovery. The header's candidate state means a
candidate hash is available, not that a player received or accepted it. **Publish pack** promotes
the exact current candidate hash; the global reload signal does not prove a per-save result.

The item-workbench follow-up keeps that same model: registry-described material/name/lore controls
edit only a local draft until explicit **Save & apply**, and the preview is an honest browser
approximation rather than a Minecraft verification. Content uses one pack-scoped
`authoring.summaries` projection, paged for large packs, instead of reading each document for
resource rows; optional layout preferences are presentation-only, while files remain canonical
(D1). Summary health stays unknown unless a direct canonical read proves an error; it is not proof
of pipeline freshness or application. See
[`architecture/web.md` §6](architecture/web.md) for the summary contract, fallback behavior,
thumbnail bounds, and item controls.

The guided-authoring follow-up adds no second schema or behaviour language. Abilities (an item's
`mechanics:` list) and behaviour rules (`behavior:` `on`/`if`/`do`) are edited in their existing
formats from the registries' self-description (D4, D5), served by `authoring.describe`. Template
inheritance is explained from the same resolver the pipeline compiles with, and **Reset to
inherited value** is a revision-checked, lossless removal of the key (§5.6) staged like any other
field edit until **Save & apply**.

### 9.5 In-game surface (for tiers without a browser open)

An in-game **content browser** (parity with `/ia` — categories, search, get-item) and
server-side **dialogs** for lightweight admin flows. Principle: **commands operate, the editor
authors** — `/materione` offers `editor`, `browse`, `reload`, `doctor`, `pack import|export`,
and nothing that tries to be an authoring surface.

---

## 10. Codebase division

Gradle multi-module; one plugin artifact shades the JVM modules. Modules are *compile-time
boundaries that enforce the dependency rules*, not separate plugins.

```
materione/
├─ api/            ← Public Java API: registries, content-type SPI, ECA SPI, events.
│                    Stable, semver'd, the ONLY module third parties may touch.
├─ core/           ← Bootstrap, settings, scheduling (Folia-safe), pipeline,
│                    document store, diagnostics, persistence interfaces.
├─ content/        ← Built-in content types, package-per-type (items, blocks,
│                    furniture, glyphs, huds, menus, dialogs, recipes, sounds,
│                    paintings, armor). Registered via api/ — same path as addons (D5).
├─ behavior/       ← ECA engine, expression engine, built-in mechanics (canned ECA).
├─ pack/           ← Allocation, pack compiler, datapack artifacts, post-processing.
├─ delivery/       ← Hosting backends SPI + built-ins, pack send, proxy dedup.
├─ platform/       ← Version-sensitive surfaces + capability descriptor (§8.2).
├─ web/            ← Editor API implementation: document store endpoints, sessions, signed
│                    handshake, auth, audit. Transport-agnostic — same handlers serve direct
│                    mode (embedded HTTP/WS server) and relay mode (payload store + frame-
│                    mailbox clients). The relay service itself is a separate open-source
│                    deployment, not a plugin module.
├─ webui/          ← Frontend SPA (TypeScript) + the Blockbench plugin source.
│                    Not a Gradle module — its build lands in M3/M5.
├─ importers/      ← ItemsAdder / Oraxen / Nexo converters → native pack layout.
├─ integrations/   ← PlaceholderAPI, ModelEngine, MythicMobs, Geyser, anti-cheat bridges.
├─ plugin/         ← Assembly module (the leaf): paper-plugin.yml, JavaPlugin bootstrap,
│                    commands, shaded distributable. Nothing may depend on it.
├─ testing/        ← Shared test infrastructure (ArchUnit rule set, golden-file
│                    support) — build infrastructure, not a product module.
├─ harness/        ← Headless-Paper integration harness (real server boot) —
│                    build infrastructure, not a product module.
├─ fixtures/       ← Golden-file + protocol fixture corpus. NOT a Gradle module;
│                    grow-only (roadmap rule 2).
└─ build-logic/    ← Gradle convention plugins + custom tasks, version catalog.
                    (Named build-logic/, not build/: "build" is Gradle's output dir.)
```

**Dependency rules (enforced, not aspirational):**

- `api` depends on nothing internal; `core` depends only on `api`.
- `content`, `behavior`, `pack`, `delivery`, `importers`, `integrations` depend on `api` +
  `core` — never on each other's internals.
- `platform` is the only module that knows a server version exists; `pack` and `content`
  consume capabilities, not versions.
- `web` depends on `api` **only** and **nothing depends on `web`** (API-first amendment,
  M5: every editor action is a typed `MaterioneAPI` operation — see
  [`architecture/api.md`](architecture/api.md); enforced by ban rule R9 + Gradle
  isolation). `webui` depends only on the API contract (and is transport-agnostic:
  relay or direct).
- The plugin JAR wires the modules together at bootstrap; runtime wiring order is:
  `core → registries → built-in registrations → load content → compile → serve`.
- `plugin`, `testing`, `harness` are infrastructure: nothing product-side depends on
  `plugin` (the leaf), and `testing`/`harness` are never shipped. All module boundaries
  above are **enforced by the build** (ban tests + Gradle isolation), per plugin.md §11.

Notable choice: **one `content` module with package-per-type** rather than module-per-type —
content types share most of their machinery, and built-ins existing as "first-party addons"
is the point (D5). If a type grows huge (furniture likely), it can graduate to its own module
without moving packages.

---

## 11. Cross-cutting robustness principles

These are invariants, checked in review and CI, not aspirations:

1. **Fail-soft content** — the server never crashes, wedges, or kicks players because of a
   content error; errors are quarantined with actionable diagnostics (§5.4, §6.1).
2. **Transactional application** — shadow-swap or rollback; no half-applied reload (§6.4).
3. **Disposable derived data** — everything in `generated/` can be deleted and rebuilt
   deterministically (D7). The allocation table is the declared exception: durable state in
   `storage/`, rebuilt only via an audited, admin-confirmed event (§6.3).
4. **Self-healing state** — placement index rebuilds from chunks; caches are never
   load-bearing truth. The allocation table is *not* self-healing by design — its tombstones
   are historical truth the graph cannot re-derive (§8.3, §6.3).
5. **One path** — one pipeline from files to runtime, no matter the trigger (§4, §6.5).
6. **Observability as a feature** — `/materione doctor` reports pack health, allocation
   pressure, orphaned placements, delivery status; the web dashboard mirrors it. Diagnostics
   are data, not log noise.
7. **Determinism in tests** — golden files for compiled packs; importer corpora from real
   incumbent packs; API contract tests; a headless server harness for integration tests.
8. **Semver discipline on `api/`** — deprecate-then-remove, never silent breaks; addons are the
   ecosystem's investment in us.

---

## 12. Scope boundaries (architectural, not tactical)

**In:** everything in the parity doc's MVP list plus its differentiators (HUD system, real menu
builder, dialogs, worldgen/ores, fluids, mob equipment, converters, Geyser later) — and the
central editor hosting + relay services, operated by the project as free infrastructure and
fully self-hostable by anyone (constraint #3).

**Explicitly out (delegate, don't reimplement):** mob AI, vehicles/physics, pets →
ModelEngine / MythicMobs integration. We render, place, protect, and wire them; we do not
become them.

**Deliberately abandoned (D10):** pre-1.21.4 servers; item-frame/armor-stand furniture as a
primary method (display entities only; legacy paths only if a converter needs them).

---

## 13. Risks the architecture must hold against

| Risk | Mitigation built into this design |
|---|---|
| Mega-plugin scope creep | D5 registries: parity gaps become addons; `content` types are isolated; scope list above is contractual |
| Feature-shaped engine surface erodes universality (the agent can no longer compose; the next use case costs a release) | D12: the universality tests U1 to U5 gate every addition, features are content in packs, presets sit above primitives (§3.1); the audit tracks the shipped debt ([`architecture/primitives.md`](architecture/primitives.md)) |
| Model-written code is executed somewhere it can do harm, or becomes a second source of truth | D13: code runs only in a no-ambient-authority sandbox in the editor page, its only effect is staged authoring operations, nothing applies without human review of the diff, and a program is never stored as content or run on the server (§3.2, [`architecture/codemode.md`](architecture/codemode.md)) |
| Mojang per-release churn | `platform` isolation + capability descriptor (§8.2); modern-only floor (D10) |
| Web UI drift from file reality | D1 files-canonical + document store + watcher (§9.4); UI is never a second truth |
| Concurrent edits / team conflicts | Revision numbers, audit log, in-game identity binding (§9.2, §9.4) |
| Relay infrastructure becomes a liability (cost, trust, outage) | Relay is untrusted-by-design and optional: E2E-encrypted payloads, in-game trust confirmation, direct mode as full fallback (D11, §9.2) |
| Allocation instability eroding trust | Append-only allocation table, tombstones, durable storage + audited rebuild (§6.3) |
| No phased path — contributors can't start | Roadmap document with de-scoped first release ([`roadmap.md`](roadmap.md)); architecture is the destination, roadmap is the route |
| GPL contamination via Blockbench | Unmodified artifact + plugin-exception boundary (D9, §9.3) |
| Incumbent switching cost | Importers land in the native layout (§7.2) — migration is one-way and complete |
| A bad pack on a live network | Fail-soft + transactional reload + pre-apply migration preview (§5.4, §6.4) |

---

## 14. Open questions (decide before implementation planning)

1. **Project license** — open-source is settled (constraint #3); the specific license (GPL-3
   vs. more permissive) still needs choosing. It affects how we treat the Blockbench plugin
   (any license, per its exception) and any borrowed Oraxen reference code (Oraxen is GPL —
   *read* it as reference, never copy into a non-GPL codebase).
2. **Cross-server state adapter set** — which of Redis/SQL/none ships in v1 behind the storage
   interface (§8.3).
3. **Geyser/Bedrock timing** — architecture reserves a conversion step in `pack/`, but scope
   timing is open.
4. **Web UI distribution** — bundled in the JAR (simplest, chosen default) vs. downloaded on
   first run (smaller JAR); decide before packaging design.
5. **Relay services scope** — *resolved (M5, 2026-10)*: **write minimal equivalents**
   (bytebin/bytesocks remain reference designs only). The no-WebSocket amendment to D11
   rules out a bytesocks fork outright, and our crypto/session model differs enough that a
   bytebin fork buys nothing; the relay is one stateless Worker + D1 + a cron sweep
   (web doc §2–§3) with the cost model and quotas in §3.3.
6. **Community pack hub** — whether the project also hosts a public pack registry/marketplace
   (natural extension of constraint #3, but real infrastructure and moderation scope); decide
   after the editor proves out.
7. **Preset representation (D12) — decided (owner, PR #322); where definitions live decided (PR #450, 2026-11-19); versioning open.** The owner's answer: *a preset loads
   logic behind the scenes. To get a backpack behavior, the user can either define the exact behavior themselves or declare the preset
   used. At runtime the preset loads all the logic. A backpack should not be a defined "behavior".* Recorded as the **declared reference,
   resolved at runtime** form of option (a):

   | | Decided |
   |---|---|
   | What the author's file holds | A declaration of the preset and its parameters, like today's `backpack:` block with `rows` and `title`. Nothing else is written. |
   | Where the logic is | In the preset's definition (a built-in pack, §7.3, or another pack), loaded by the pipeline when it builds the runtime (R3). It is **not** copied into the author's files. |
   | The alternative route | The author defines the exact behavior themselves with primitives (R4, R5). |
   | Going from one to the other | **Customize** (copy the definition into the author's pack as editable content, mirroring Customize and Detach for templates: gui.md *Decisions taken in #203*, PR #285) is available as the way from "declare" to "define yourself". It is not required by the decision; whether the editor ships it for presets is a product choice. |
   | The engine | Has no "backpack" behavior. The native `backpack` mechanic folds into a preset over primitives (custody on a stack plus a view; #304, primitives.md §4.2). |
   | D1 | Holds: the declaration is a file; the definition is files (the built-in pack is the one jar-borne source D1 admits, §7.3). |

   Option (b), writing the full expanded content files into the author's pack, is **not** the representation: it has no upgrade
   path and a copy per instance, and the editor could only show "this is a backpack" by inferring it from the copy (a second truth
   in waiting, D1). It survives as the model for flow-scale logic recipes (logic.md §4.6).

   **Decided (owner, [PR #450](https://github.com/xef5000/materione/pull/450), 2026-11-19).** The owner's words: *"the materione builtin
   pack would have the backpack preset, but content makers would be allowed to create their own presets (to streamline the creation of
   content)."* Recorded as:

   | | Decided |
   |---|---|
   | **(ii) Where definitions live** | **A `preset` content type, user-extensible.** Presets are data in packs: the built-in pack ships `materione:backpack`, and content makers author their own presets in their own packs. Not Java registry entries. Presets are therefore files (D1), self-describe and round-trip losslessly (D5, §5.6), are resolved by the one pipeline (D6), take namespaced ids under the ordinary reference rules (§5.1; `materione` stays reserved, §7.3), and a content maker's preset obeys R4 exactly as a built-in one. Design: [`architecture/backpack-preset.md`](architecture/backpack-preset.md) §4.4. |
   | **(i) The spelling, for items** | **Keep the mechanic-entry shape**: `mechanics: [backpack: {rows, title}]` is the declaration, unchanged, so no existing file migrates. For hosts without that list, the [first dialog preset design](architecture/dialogs.md) §12.1 specifies `preset: {id, params}`. Both resolve references, not copied logic. |

   **Still open:** **(iii)** pinning and versioning, so that a plugin update that improves a built-in preset cannot silently change
   existing content; **(iv)** a read-only expanded view of what a declaration resolves to, for debugging and for the agent. Tracked in
   #320 and #304.
8. **MCP transport and auth (#320) — decided (owner, PR #322); the model's host and billing decided (#351), the model itself open.** The owner's answer: *the MCP
   would get deployed at the level of the cloud editor only. The cloud editor (editor.materione.com) has an extra fixed layer on the
   page that opens a chatbot. The chatbot has full access to content authoring, through tool calls. We do not create a new endpoint;
   relays remain untrusted.* Recorded as:

   | | Decided |
   |---|---|
   | The agent surface | A chatbot layer fixed on the cloud editor's page. |
   | Its tools | The editor's existing authoring operations (`MaterioneAPI`, api.md §1) over the **existing editor protocol** (§9), generated from registry self-description (D5). "The MCP server" means this tool layer; it is not a separate service. **Refined by D13 (§3.2, §14.10):** the operations are reached by a TypeScript program against a generated SDK (code mode), not as a tool each. |
   | Auth and trust | None new. The chatbot is another editor client in the browser: the same in-game-approved handshake, the same permission nodes (§9.2), no new token scope. |
   | Endpoints | None new. The relay stays untrusted and sees ciphertext only; no D11 change. |
   | Scope | The cloud editor. A standalone MCP server for external agents is not part of this decision. |

   **Who runs the model and who pays: decided (owner, #351, 2026-11-14).** Inference is bought by the project through
   **Cloudflare AI Gateway with unified billing**, so the project has one bill. Users pay the project: they buy **Materione AI
   credits** and spend them in the chatbot, with a possible small free daily allowance. It is **not** bring-your-own-key.
   Frontier-priced models are excluded. This **amends two lines above**, and only these:

   | | Amended to |
   |---|---|
   | Endpoints | **One new endpoint: the model proxy.** A Worker separate from the relay holds the gateway credential, checks the caller's credit balance and forwards model calls. The relay itself is unchanged: it stays untrusted and sees ciphertext only (D11 holds). |
   | What leaves the end-to-end boundary (§9.2) | The model call, and only it: the conversation, the slice of the SDK surface in context, and what a program returns to the model (bounded, codemode.md §4.2). Cloudflare and the model provider see that text. The editor says so before the first message of a session. Pack content is still read in the browser and is not sent wholesale (codemode.md §3.3 point 3). |

   The cost guardrails in `CLAUDE.md` are amended in the same change to allow exactly this, under a hard cap (prepaid credits,
   no auto top-up, a gateway spend limit, rate limits, a per-account quota). Design and the conditions: codemode.md §12.1 and
   [`architecture/ai-credits.md`](architecture/ai-credits.md).
   A **credit ledger** is new state, but it is not content: D1 is about content, and the ledger holds balances and usage only.
   **Decided (2026-11-15, #386):** accounts, payments, the two-bucket D1 picodollar ledger, and the dual-gated `$0.05/day` free
   allowance under a `$1.00/day` global pool are designed in [`architecture/ai-credits.md`](architecture/ai-credits.md).
   **Still open:** which model or models and routing rule (measured on the benchmark, #385).
9. **Milestone placement of D12's work — decided (owner, PR #322); name TBD.** The agent vertical slice (the chatbot and its tools,
   plus the fold-down of primitives.md §5 it needs) is a **milestone between M6 and M7**, name to be decided (written "M6.5 / TBD" in
   [`roadmap.md`](roadmap.md); existing milestones are not renumbered). The goal is a nice vertical slice before expanding
   horizontally: M7 and M8 are mainly horizontal expansion, M8 very late.
10. **Code mode (D13, #320) — decided (owner); its design questions answered (PR #326, 2026-11-12).** The owner's decisions, recorded
   in §3.2: all agent changes are a TypeScript program against an SDK generated from the registries; its only effect is authoring
   operations through the one pipeline; content stays YAML/JSON and code is never stored or run on the server; the SDK is also the
   preferred way to read; TypeScript, not Java; Java stays for addons. This **refines §14.8's "Its tools" row**: the chatbot's tool is
   one program-running tool whose SDK is the editor's existing operations generated from self-description. It changes nothing else in
   §14.8 (deployment, auth, endpoints, scope). **The owner's answers to the design's questions** (codemode.md §1 C7 to C14, §12):

   | Question | Answer |
   |---|---|
   | **Sandbox technology** | QuickJS compiled to WebAssembly in a sandboxed opaque-origin iframe; a Worker in a sandboxed iframe as the fallback |
   | **Where the type-check runs** | In the editor page, in a Worker, with the TypeScript checker as a static asset |
   | **Whether the SDK is published** for local or external agents | Not a priority; not published for now |
   | **Autonomy** | The agent is trusted for the most part: new content applies without approval; changing or deleting existing content needs the owner's approval once per object per session, after which later changes to that object do not ask again (codemode.md §5.6) |
   | **Stacked proposals** | Permission is asked once: one approval covers every existing object a plan names |
   | **The one-pack rule and the 50-document cap** | Kept for now; open to lifting later |
   | **Program retention** | The program text is kept (size-bounded) in the audit |
   | **D13 or an amendment to D12** | D13 |
   | **Who runs and pays for the model, and which model** | Host, billing, accounts, payments & ledger **designed** (§14.8, [`architecture/ai-credits.md`](architecture/ai-credits.md), #351 & #386); model selection measured in #385 remains open |

> **Resolved since first draft:** project naming (Materione, everywhere), the ECA expression
> engine (one universal engine — D4), relay pattern (LuckPerms-style, D11), cloud platform
> (Cloudflare Workers), and relay services scope (write minimal equivalents, §14.5 — the
> D11 amendment to a long-poll frame mailbox settles it). **Reconciled with the parity research:** every target spec in
> [`feature-parity.md`](feature-parity.md) now maps to an owning section or an explicit
> "dropped because" in [`architecture/parity-reconciliation.md`](architecture/parity-reconciliation.md).
> The build order lives in [`roadmap.md`](roadmap.md).

---

*This document is the contract between the idea and the implementation. When subsystem design
begins, each subsystem doc must trace back to a decision (D1–D13) or explicitly amend this one.*
