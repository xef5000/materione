# Changelog

All notable changes to Materione are recorded here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/). While the version is 0.x, minor
releases may change file formats, settings and the public API.

## [Unreleased]

### Added

- **Displayed text shows a value a player controls as written, and `formatted()` keeps formatting the server wrote (#511,
  logic.md section 47).** A `string` argument, a view's arguments or key, a `string` variable or a dialog input inserted into
  a `message`, `broadcast`, `actionbar`, `title`, `stack.edit` name or lore, or a GUI slot's name, lore or title text was read
  as formatting, so a player could spoof a colored prefix or insert glyphs and shifts. It is now shown as written in the style
  around it: no tag, `&` code, glyph marker, emoji or PlaceholderAPI token in it is read. The author's own formatting, server
  facts and numbers format as before. A pack that keeps formatting in a string variable (a rank prefix) wraps the read in
  `formatted(...)`.
- **A console command that inserts text a player controls loads with a warning, and `word()` inserts one safe word (#508,
  logic.md section 46).** A `run_command` sent as the console or as `op` runs with every permission, so a `string` command
  argument, a view's arguments or key, a `string` variable or a dialog input inserted into it puts part of the command in a
  player's hands (`@a` in `kick ${args.name}`). Such a step now loads with `MTR-0139`, naming each value, and still runs.
  `trusted_text: true` on the step says the author checked it and silences the warning; `word(text)` returns the text when it
  is one word (letters, digits, `_ . : -`) and otherwise fails the step before the command is sent. Arguments declared `int`,
  `number`, `boolean`, `choice` or `player`, and facts the server computes, are not player text. Fourteen harness and QA
  markers in the fixture packs were marked `trusted_text`. Text a player controls inside displayed text is #511.
- **Views over keyed state, and views opened for another player (#335 rows V4 and V5, #502, #503; docs/architecture/views.md
  section 19).** `view.open` takes `key:` (a template) and `target:`; `view.close` takes `target:`. A view opened with a key reads
  and writes every keyed variable under that key, in its renders, its rules and its open requirement, so two players who open one
  definition with one key share its keyed state, and a write to that key (from either window, a command or the console)
  re-renders exactly the viewers of that key. A view opened with no key renders each variable's own key and is matched by the keys
  its last render resolved (at most 16; past that `MTR-0130`, and it matches every key). `view.key` is in every GUI context,
  `view.back` keeps the key, `view.refresh` selects by `key:` and by a keyed `var:` with `holder:`, and `MTR-0131` warns about a key
  bound to a view that reads no keyed variable. Benchmark T02 (`/trade <player>`) passes. The `variables/` scaffold no longer
  writes `default: 0`, which made a code-mode `string` or `boolean` declaration with no default fail to load (`MTR-0008`).

- **Views V2, `view.refresh` replaces `gui.refresh`, `in_view` replaces `in_gui` (#457, #335, docs/architecture/views.md section 18).**
  `view.refresh` re-renders viewers by selector: none (this flow's own view, in full; it fails `"no open view"` when that window
  is gone), `view: <definition>` (every viewer of it) or `var: <declared variable>` with an optional `holder:` (the viewers whose
  view reads that variable; a `rerender: off` view is not selected). It is not limited by the kind's `minInterval`, renders at
  once on the viewer's own thread and otherwise as an immediate wake, and a wake already queued for the viewer then does nothing.
  `in_view` takes `view:` and `kind:` and holds when the player has such a view open. **Breaking, by design (no public release
  has GUIs; views.md section 7.1, row V2): `gui.refresh` and `in_gui` are gone with no alias** (`in_gui`'s `id:` is `in_view`'s
  `view:`, and a bare name is that name in the condition's own pack); the built-in browser, the recipes, the fixture packs and the
  code-mode corpus (`viewRefresh()`, `inView()`) are updated. The kind contract gains an `UNCHANGED` render outcome and a
  documented explicit-versus-automatic split, so the dialog kind (#6) can re-send on an explicit refresh and keep its token when an
  automatic wake finds nothing new. QA entries `views.server-var.live` and `views.refresh.polled`; `PaperViewIT`. (Earlier entries
  below keep the spellings of their time.)

- **Custody holders and atomic transfer (#334, D12).** Strict input layers can
  keep the existing player account, name a canonical keyed holder in the player's
  PDC, or use the opening view's stable stack PDC. Keyed/stack contents outlive the
  window; stale stack handles and invalid holder combinations fail closed. The
  registry action `custody.transfer` prepares both accounts, checkpoints both owners,
  writes one joint durable decision, and recovers or finalizes idempotently. Stack
  consume/HAND_OFF is deliberately refused because stack PDC has no acknowledged save.
  The generated SDK, editor schema, golden corpus and Paper crash harness include the
  holder and transfer paths; benchmark T18 now passes while T02 still fails its
  keyed-state/view dependencies.

- **Scheduled rule triggers (#332, D12, logic.md section 44).** Host-less rules can fire
  with `every` (whole ticks or a duration of at least one second, once for the server or once
  per online player) or   `schedule` (server-local `HH:MM`, optional days). All timers use
  one Folia-safe platform wheel rebuilt on live swap: it skips missed occurrences, stops when
  there are no timers, and fans per-player runs through entity schedulers at 32 per global
  tick with at most 640 queued or in flight. A due wave that cannot fit is refused whole with
  `MTR-0129`. The first 128 distinct registrations in authored rule order per pack run; excess
  timers are diagnosed once with `MTR-0128`. The registry self-description feeds the editor and code-mode SDK directly, the
  `timers` fixture drives a one-second server-variable increment in
  `PaperScheduledTriggersIT`, and QA `timers.server-variable-increments` observes the
  broadcast. The benchmark's T26 now passes; T20 keeps only VIEW, while while-held item
  timers remain out of scope.

- **Views V1, a window shows what the state says: the reads index, the write observer and the scheduler (#456, #335, docs/architecture/views.md sections 5 and 17).**
  A container GUI that shows a declared variable now updates on a write with no `refresh:` clock and no `gui.refresh`: a write
  to a `player`, `server` or `session` variable the window reads marks its viewers, and one render at the next tick (never inline in
  a click, at most one per viewer per tick, held still while the cursor carries an item) brings the dynamic layers and title up to
  date. **New top-level GUI field `rerender: on_change | off` (default `on_change`); `off` renders only on the clock, `gui.refresh`
  and a reload.** `/materione doctor` lists the definitions with the most automatic re-renders per second. The scheduler also
  carries the entry points the explicit `view.refresh` of #457 will use, and the candidate path a predicate view kind (the HUD) will
  use to attach the first piece a player becomes eligible for.

- **Views V1, session variables are declared and live behind the variable store port (#456, #335, docs/architecture/views.md section 17).**
  `scope: session` joins the `variable` type's scopes (`player`, `server`, `item`): a session variable is typed, defaulted and
  described like any other, private to one open view, kept by `view.back`, gone when the view closes. A `session` store keyed by the
  view instance (`ViewerRecord.instance()`) implements the same `VariableStore` port as the other scopes, so `set_var` reaches it
  through `write` and `mutate` and a decorator on the port sees every write; the `GuiSessionVariables.put` bypass
  (`ViewerRecord.sessionValue`, the `SESSION` facet) is gone. **Breaking, by design (no public release has GUIs; views.md section
  7.1, row V1): a session variable must be declared, an undeclared `session.<key>` in `set_var`, a `var` condition or a `prompt`
  answer is `MTR-0063` at load, and it is read as `vars.session.<pack>.<key>` (a never-written one reads its default).** The
  built-in browser, the `guilogic`, `overlay` and `showcase` fixture packs and the harness floor GUI declare theirs. A `var`
  condition that names an undeclared variable now reports `MTR-0063` (it reported `MTR-0057`). `/materione var`, the placeholders and
  `api.logic().variables()` refuse a session variable (it lives in one open view). The Logic tab flags a session name no
  declaration backs and offers to declare it, in the variable field and in a template.

- **Views V0: one view model, one verb set, one root (#455, #335, docs/architecture/views.md section 16; also dialogs row G, #6).**
  The container GUI is the first **view kind**. A generic `ViewerRecord` (binding, session values, window, a kind payload) replaces
  `GuiSession`; `GuiViewerState` is the GUI's payload (list pages, last render, clocks). `ViewRegistry` replaces `GuiSessions`,
  indexed by player (one record per kind) and by definition, with the key index reserved for V5; `ViewHistory` replaces
  `SessionHistory` and spans kinds. An internal `ViewKind` SPI and a `ViewKinds` directory let `view.open` reach a kind it does not
  name; `GuiViewKind` implements it. **Breaking, by design (no public release has GUIs; views.md section 7.1, row V0): the
  actions `gui.open`, `gui.close` and `gui.back` are now `view.open`, `view.close` and `view.back`, with no alias; the context
  root `gui` is now `view` (`view.id`, `view.kind`, `view.args.*`, `view.page.*`; `view.item` and `view.key` are empty until
  subject stacks and keys exist), and `gui.session.*` is gone: a window-local value is `vars.session.*` only; the placeholders
  `%materione_gui_open%` and `%materione_gui_last%` are `%materione_view_open%` and `%materione_view_last%`, written
  `<kind>:<id>`.** The triggers (`gui.opening`, `gui.open`, `gui.close`, `gui.click`, ...), `gui.refresh`, `in_gui` (row V2),
  `gui.page` and `gui.slot_item` are unchanged. `view.close` takes an optional `view:` (close that view if it is the one the player
  has open, from any rule) and both `view.open` and `view.close` take an optional `kind:` for an id two kinds share. A static
  `view.open` that names a kind no verb opens (a HUD) is the new `MTR-0126` (the step is kept and fails when it runs). The **view facet** (`viewerRule`, `rerenderDefault`,
  `supportsTarget`, `supportsKey`) is now part of a content type's self-description: `gui` declares it, `authoring.describe` reports it
  as a `view` block, the generated SDK gets `viewOpen`, `viewClose` and `viewBack`, types a `view` reference as the union of the
  view kinds and says on a view kind's doc comment what it is, and the editor's reference field offers every view kind's
  resources. A new action node whose shorthand is optional is born as the bare step. The built-in browser, the logic recipes,
  the fixture and showcase packs, the code-mode corpus and the Logic tab specs use the new spellings. Dialogs row G: the open gate
  is one kind-neutral `OpenGate` (`Subject(kind, id, plan)`, `OpenContexts`) that a GUI and a dialog share, with an
  `OpenGateParityTest`. A mutation of a viewer record off its owner thread fails the build (`ViewerOwnerThreadTest`, a recording
  gateway). Tests: plugin `ViewRegistryTest`, `ViewVerbsTest`, `ViewerOwnerThreadTest`, `ViewFacetSelfDescriptionTest`,
  `OpenGateParityTest`; core `ViewReferenceValidationTest`; webui `codemode-generate` and Logic tab specs; QA
  `views.verbs.open-replace-back-close` and `views.placeholders.open-and-last` (not run, not blessed). Goldens (all views.md
  section 7.1 row V0): recipes, the registry and demo snapshots, the SDK declarations, the T09, T19 and T23 operation lists. No new
  diagnostic code. The cloud editor's bundle changes (the facet, the SDK, the reference field): the owner deploys.
- **The editor and code mode work on a currency file written as one currency's top-level fields (#475, logic.md section 18,
  web.md section 4.2, codemode.md).** `currencies/gems.yml` holding `integration: xp` and `display_name: Gems` (the flat form #469
  made load) is now **one resource named by the file** in the editor: the Content tab lists it as `Gems` (not each field as a
  resource), it opens as `pack:gems` with the normal currency form, and a field edit (a save, a bulk change, an authoring
  transaction, a code-mode `m.edit(ref).set({...})`) writes the field **at the top level of the same file**, keeping every comment
  and unknown key byte for byte and never rewriting it to the keyed form. One write path serves both shapes: edits stay addressed
  `[gems, display_name]` and the server maps them (`PackResources.keyedView`), so the SDK and the editor carry no flat-file code.
  An edit that would put a mapping at the top level (the file would then read as keyed), one naming another resource, and one
  naming the whole file are refused (`MTR-0008`) with nothing written. A copy of a flat file is a flat file named by the new id;
  renaming it in the editor renames the currency (the hint says so); a new currency is still created keyed. Which directories
  take the form is now **self-description**: `ContentType.flatFile()`, `flatFile: true` on the type in `authoring.describe`, and a
  sentence in that type's doc comment in the generated SDK types (no directory list in TypeScript; a test pins that no type
  disagrees with `PackLayout.SINGLE_RESOURCE_DIRS`). The read view of a flat file now takes edits (it refused them in #469).
  Tests: core `FlatFileAuthoringTest`, `CurrencyFileShapeTest`; web `EditorContentOpsTest`; plugin `FlatCurrencyPipelineTest`;
  webui `browser`, `codemode-core` and `codemode-generate` specs; QA `editor.browser-flat-currency-file` (not run, not
  blessed). No new diagnostic code. The cloud editor's bundle changes (types, a rename hint): the owner deploys.
- **Protection port: ask region and claim plugins before a world change (#466, M6.5, D12, logic.md section 43,
  docs/architecture/protection.md).** One question, "may this actor change this place?", asked by every verb that changes the world
  on someone's behalf. `ProtectionPort` (an SPI in `api.protection`: `canBreak`, `canPlace`, `canInteract`, `canDamage`, `canUse`; an
  actor that is a player, an offline player or no one; an answer of allow, deny or abstain with the provider's name) and
  `ProtectionApi` (reached as `api.logic().protection()`: register a provider, ask all of them, list who is present). Deny wins and
  abstain falls through. Adapters for **WorldGuard, GriefPrevention, Towny, PlotSquared, HuskClaims, HuskTowns and BentoBox**
  register while their plugin runs, each written from the plugin's own public API and compiled `compileOnly` against the API
  artifact in its official repository (a server with WorldGuard gets correct protection with no configuration); Lands, Residence and
  FactionsUUID are not built (JitPack-only or unpublished APIs) and stay covered by the event path. Settings (optional, not written to
  a fresh file): `protection_mode` (`event`, `port`, `both`, default `both`: the port first and a deny stops the verb, then the event
  path for a player's action) and `protection_no_actor` (`ask` default, `allow`). `break_blocks`, `set_block`, `damage` and `launch`
  ask the port; `as_player: false` now asks it with no actor; furniture placement and removal and the custom-block placements that have
  no event of their own ask it. `protection_mode: port` also lifts the Folia refusal `MTR-0119` for a block as the player across a
  region boundary (the port answers on the block's region); `both` and `event` keep it. A provider that throws is a deny for that call
  (`MTR-0122`, rate-limited). New conditions `can_build`, `can_break` and `can_interact` (true unless a provider denies; they always
  ask) let content ask itself. New diagnostics `MTR-0122` to `MTR-0124`. `/materione doctor` and the startup log show the mode and the
  providers present. Harness `PaperProtectionIT` (a stand-in provider registered through the SPI: a deny stops a break before the
  event path, `event` mode ignores the port, `can_build` reads it); fixture pack `protection`; QA `protection.*` (not run, not
  blessed). Not built: a cache (adapters read in-memory indexes), per-provider overrides, PlotSquared's per-plot flags.
- **Commands follow-ups (#467, M6, logic.md section 40, "Decisions taken in #467").** The six questions #330 left open, decided by the
  owner's principles (allow as much as possible; X and Y behind a switch; spend code to avoid annoyance). **`visible: permitted | always`**
  on a command document and on `open:`: by default the permission is in the Brigadier `requires`, so a player without it never sees the
  command in completion; `always` keeps the earlier behaviour (shown, refused with `no permission (node)`). **`min` and `max`** on `int`
  and `number` arguments: the client refuses an out-of-range value as it is typed, the server refuses it at parse with a usage line that
  shows the range (an `int` rounds its bounds inward; an empty range or an out-of-range default is dropped with `MTR-0066`). **A GUI's
  `gui.args.*` are typed** exactly as a command's `args.*` are (a whole number is an integer, `true` a boolean); the session keeps the
  text. **`cooldown`, `charges`, `per` and `on_cooldown` on a command document**, described once in `api.logic.RuleThrottle` and read by
  the one rule compiler, with the rule's meaning; one typed command is one use (`RuleEngine.fireOnce`), a command held back by its
  cooldown with no `on_cooldown` tells the sender how long is left, and one out of charges says so. **`offline: true`** on a `player`
  argument accepts any player who has joined before (the user cache; never a profile lookup), and an action that needs the player
  online fails soft as before; **`selector: true`** accepts vanilla selectors (`@p`, `@a[distance=..5]`; the sender needs the vanilla
  selector permission) and a selector that matches several players runs the flow once per player, at most 16, with `MTR-0125` past it.
  **The command machinery moved** from `plugin.gui.open` to `plugin.commands` and `CommandSchema` from `content.logic` to
  `content.commands`: a pure move, with the size guard and the listener rule covering the new packages. No file format changes (every
  existing GUI and command fixture is byte-identical); the studio form, `authoring.describe`, the registry goldens and the generated
  `.d.ts` show the new keys from the self-description, and the typed `SetOpen` carries them. New diagnostic `MTR-0125`. Harness
  `PaperCommandsIT` (grown, with a new `dprobe cmdlist`); fixture `commands/options.yml`; QA `commanddocs.*` (not run, not blessed).
- **Commands as content (#330, M6, logic.md section 40).** A new content type, `command` (`commands/`): `names`, typed `args`
  (`string`, `int`, `number`, `player`, `boolean`, `choice`, each with `optional`, `default` and `suggest`), `permission`,
  `requirement`, `deny`, `console` and one flow, `do:`, with `flows:` for named flows. The names, arguments and gate are the block a
  GUI's `open:` reads, from one schema (`CommandSchema`), and `open:` is defined as the sugar of a command whose flow opens the GUI;
  no existing file changes. The flow runs under a new trigger, `command.run`, with `args.*` (typed: numbers and booleans are
  numbers and booleans), `command.name`, `command.label` and the sender's tree in context. A flow a command `call`s with nothing to
  pass now reads the command's `args.*` (a called flow's own arguments shadow the run's only when the call passed some). The gate is
  permission, console (refused unless `console: true`), arguments (the usage line is generated from the declaration), then
  requirement (the `deny:` steps are its answer; `materione.command.bypass.<pack>.<id>` skips it). Names reach the server's
  command tree through the open-command registrar: GUI aliases claim first, then documents in pack order; a name already held (another
  document, a GUI, vanilla or another plugin) is skipped with `MTR-0067` and the earlier claim keeps it; a content swap hides a
  removed name and asks for one rate-limited data reload to add a new one or change an argument shape. `MTR-0066` to `MTR-0069` now
  apply to commands as well; no code was added. `logic.get` and `logic.edit` accept a command document (its flow is the one rule of
  `command.run` at the path `do`, so step edits address `do.0`; the rule edits are refused); the dry run compiles `do`, `requirement` and
  `deny`; the SDK gains `p.commands` with no code of its own. API: `OpenDeclaration`, `DocumentCommands`, `CommandSchema`,
  `FlowCompiler.document`. Benchmark: T27 (`/discord`) passes, T02 loses CMD; T21 (`/pay`) passes everything that is a command and
  fails on a new gap, QTY (the money actions read `amount` as a literal). Harness `PaperCommandsIT` (with a new `dprobe tab`); QA
  `commanddocs.*` (not run, not blessed); fixture pack `commands`. Not built: `claim` and `browse` as built-in content, the graph Logic tab
  on a command document (#367).
- **Entity and world verbs (#329, M6.5, D12, logic.md section 41).** Nine universal actions, each one registry entry with a full self-description and an expression marker on every computed quantity: `heal` (clamps at the maximum, fails on a dead subject), `damage` (attributed to the run's player so protection and combat plugins see a normal blow; optional vanilla `cause`), `velocity` (relative to the facing with `forward`, `up`, `strafe`, or world `x`, `y`, `z`; `set` or `add`), `particle` (colour and size for dust), `launch` (from the eyes, with spread and count; the projectile carries the item id so `entity.hit` finds the launching item), `break_blocks` (a box of radius up to 4, as the player by default so protection is asked per block, leaving the broken block to vanilla), `set_block` (a vanilla or Materione block, the placement asked first), `drop_item` and `stack.edit` (patches name, lore, model or damage of the stack the run is about, never replacing it). `heal`, `damage`, `velocity`, `particle` and `launch` take `target:` (#331). One typed location value `at` (`event`, `player`, `target`, offsets). Every world mutation runs on the thread that owns its location (D8). Caps with three new diagnostics: `MTR-0118` (a per-run budget spent: 2,048 blocks, 2,000 particles, 16 projectiles, 128 dropped stacks; or a verb-event chain 4 deep), `MTR-0119` (a location in another region skipped) and `MTR-0121` (a bad `world_verbs_*` setting); every cap is overridable in `settings.yml`. API: `RunMeter`, `VariableBinding#stack`, `ParamReader#templates`. The one change to existing behavior: an item's `break` now carries the broken block's coordinates as `location` (it carried the player's position). The `entity.hit`, `player.hurt` and item `break` events a verb raises are answered by every rule but the one that caused them (a "blocks mined" counter hears the whole 3 by 3; the excavator does not recurse), with a depth cap of 4; `damage` reports a blow a listener cancelled as a failed step; an item's `break` carries `block.*` (type, x, y, z, face); `break_blocks` takes `relative_to: facing`. Benchmark: T12, T13, T14 and follow-up F2 pass; T20 and F5 keep only TIMER (and VIEW). Harness `PaperWorldVerbsIT`; QA `worldverbs.*` (not run, not blessed); fixture pack `worldverbs`. Not built: #21's shapes and aura triggers (it stays open), `spawn`, `kill`, attribute modifiers, a face-relative shape.
- **Target addressing: an action on another player or entity (#331, M6.5, logic.md section 39).** An action that can act on
  something other than the player the rule runs for takes an optional `target:`: `self` (the default), `event.target` (the entity
  an `entity.hit` or `entity.kill` carries), `{arg: <name>}` (a player a command or GUI argument named), `{player: "<template>"}`
  (a name or uuid, online only) or `{nearby: {radius, type, limit}}` (up to `limit` entities within `radius` blocks of the run's
  player, nearest first; radius to 64, limit to 16). It is one parsed value (`TargetSpec`) for every action, resolved by the engine
  through the thread gateway: the action runs on each subject's own region (Folia), and the run continues on its own. A target that
  does not resolve fails the action (`require` and the trace see it), it never falls back to the run's own player. Built-in actions
  that take it: `message`, `actionbar`, `title`, `sound`, `potion` (any living entity), `give_item`, `give_money`, `take_money`,
  `teleport`. The trace shows who an action touched (`on player Bob`). API: `ActionDescription.targetable` and `withTargets`
  (declaring it adds the shared `target` parameter, so the editor form, `logic.vocabulary` and the SDK pick it up with no code of their
  own), `TargetSpec`, `TargetKind`, `ResolvedTarget`, `TargetResolver`, `Subjects`, `Facets.EVENT_TARGET`; `logic.vocabulary` gains
  `targetable` on an action, additively. Benchmark: T01 (the bleed), T02 (the message) and T21 (`/pay`) no longer fail on TARGET;
  T21 now fails on commands alone. Harness `PaperTargetAddressingIT`; QA `targets.*` (auto assertions; not run, not blessed); fixture pack
  `targets`. Not built: an offline-player target, a holder target (#333), #329's `heal`/`damage`/`velocity` (not landed), a typed
  target in the SDK, `view.open target:` (views V4).
- **Item-scoped variables: state held by the item stack (#333 step 1, D12, logic.md §38).** A `variable` declaration gains
  `scope: item`: its value lives in the data of the item stack the run is about, read as `vars.item.<pack>.<key>`, written by
  `set_var` (`item.level`, `item.rpg.level` or `rpg:level`, every op) and compared by the `var` condition. Two swords keep two
  levels, and the value survives a drop, a pick-up, a chest and a restart; stacks whose values differ do not stack, and a value
  equal to the default clears the key so equal states are equal bytes. The trigger declares the run's item (the item bridge's
  triggers, `entity.hit`, `entity.kill` and `player.hurt` on an item or, in a rule document, the main hand). A run with no
  stack reads the default and reports `MTR-0065` (rate-limited); a trigger that cannot name a stack, and every GUI until a GUI
  can be opened about one, is `MTR-0060` at load, offline (a step announces such a need with the new
  `ParamReader.requireRoot`). `/materione var`, `api.logic().variables()` and `%materione_var_<pack>_<key>%` read and write the
  stack the player holds in the main hand. **`item` is now a reserved scope word:** a run-local named `item` is `MTR-0063`
  (nothing shipped used one). API: `VariableScope.ITEM`, `StackRef`, `StackVariableStore`, `ParamReader.requireRoot`. The
  keyed store (`scope: keyed`, `ttl`, `expire`, the entity holder) is designed in logic.md §38 and not built (step 2). New
  fixture pack `itemvars`. QA: `itemvars.*` (not yet blessed).

- **Animated glyphs play their frames (#9, M6, runtime-systems §6).** A new frame-cycling provider
  (`GlyphFrames`, `GlyphFrameText.advance`) rewrites an animated glyph's first-frame codepoint to the frame a
  surface's clock selects, keeping every style, with no client mod and no pack change. GUI item names and lore play
  on the window's `refresh:` clock (`RenderDiff` rewrites a slot only when a frame moved). New glyph field
  `frame_ticks` (ticks per frame, 1 to 1200, default 4, clamped). Text with no clock (chat, signs, books, held-item
  lore) still shows frame 1. Golden `fixtures/golden/glyphs/animated-cycle-font.json` locks the emitted cycle.
  Still to do for #9: HUD elements (the HUD system is not built yet; the seam is `GlyphFrameText.advance`) and
  held-item lore. QA: `glyphs.frame-cycling` (visual, not yet blessed).

- **Self-description carries the engine's grammar and the markers the SDK generator needed (#355, D5, D13).**
  `authoring.describe` gains, additively: on a parameter `valueKind` (`steps`, `condition`, `conditions`, `flow`,
  `arguments`), `expression` (the entry binds the value as an expression), `multiple` (one value or a list: every trigger
  filter) and `scope` (the variables an option's steps can read: `cooldown.remaining` in `on_cooldown`); on a step kind
  `payload`, `siblings`, `oneOf` and `registry`; in the vocabulary `conditionForms` (`all`, `any`, `not`, `at_least`),
  `ruleBody` (`if`, `do`) and `guardOptions` (`else`); on an entry `supersededBy` (set on the five class F mechanics); on a
  content type `expressionForm` (a variable reads `vars.{scope}.{pack}.{id}`); and `assetReference`, the asset path
  convention. API: `ParameterSchema.Semantics` with `ofKind`, `acceptingExpression`, `acceptingList` and `opening`;
  `SelfDescription.supersededBy`; `ContentType.expressionForm()`; `AssetConvention`; `BehaviorVocabulary.Grammar`;
  `ParamReader.expressionKeys()`. The code-mode SDK is generated from all of it: `core.d.ts` types no engine vocabulary,
  `m.steps.choose` takes a plain list, `m.conditions` has `all`, `any`, `not` and `atLeast`, a trigger filter takes a
  list, and a parameter that accepts an expression takes `m.expr`. **SDK signature changes:** `m.steps.choose(branches,
  { else })` and `m.steps.call(flow, { with })` (the fallback and the arguments were positional). `has_item_space.item`
  and `slot_has.item` are now checked at level 3 (`MTR-0105`, a warning) like `give_item.item`.

- **The code-mode review panel and change log (#347, D13).** When the server advertises `codemode`, the editor rail has a Review entry: a side panel that shows each agent proposal as the dry run reports it (new content and changes to existing objects apart, a line diff per file, findings by operation, the program with the line that staged each step), with Approve, plan approval and Reject for changes to existing content, and a change log of applied transactions (this session and the server audit) with a previewed, confirmed Revert. Only a real click approves, applies or reverts. Fixed in the same change: a server warning (`"severity": "warn"`) was read as an error and blocked its proposal. See codemode.md section 5.6.
- **Rules without a host, and the world triggers (#327, D12).** A new content type, `rule` (`rules/*.yml`), holds a `behavior:` list and `flows:`
  with the exact shape of an item's, owned by no item, block, furniture or GUI; the same compiler, interpreter, trace and `LogicEdit` edit it. Six
  new triggers, registered with self-description (filters, context, hosts, cancellability) so the editor and the code-mode SDK need no hand-written
  schema: `entity.hit` (filters `type`, `cause`; cancellable), `entity.kill` (`type`), `player.hurt` (`cause`; cancellable), `player.join`
  (`player.first_join`), `player.quit` and `player.respawn`; the existing `death` trigger is also hosted by rule documents, with `damage.cause`. The first three are also fired for an item's rules, for the item in the
  main hand (and each armor piece worn, for `player.hurt`). A trigger no rule answers costs one set lookup per event (`WorldEventGateTest`, plugin.md
  section 9). `logic.get` and `logic.edit` now address `rules/` and `furnitures/` documents (the folder list had said `furniture/`). No existing
  file changes meaning. See logic.md section 37.

- **`AuthoringApi.transaction`: one transaction over a mixed edit list, with a dry run and per-operation permissions (#341, D13).** An ordered list of
  `create`, `duplicate`, `setFields`, `move`, `delete`, `detachTemplate`, `saveAsTemplate`, `logicEdit` and `guiEdit` operations on one pack (at most 50
  documents) is applied in memory under the store lock, where a later operation may address a document an earlier one creates, validated, and either
  reported (a dry run returns the diagnostics, each tagged with the operation that caused it, and the resulting documents; nothing is written) or written
  all-or-none with one audit entry and one reload. New wire op `authoring.transaction`, gated on the new `codemode` capability; older editors are unaffected.
  `logic().edit` and `gui().edit` behave as before and now share a `stage` method with the transaction. See api.md section 3.3.1.
- **Revert a transaction by its id, and the audit's origin, approval and program text (#344, D13).** `AuthoringApi.revertTransaction(actor, id, dryRun)` puts
  every document an applied transaction touched back to its before-image as a new revision (created documents are deleted, deleted ones restored), as one
  transaction through the same permission check, validation stages, all-or-none commit, audit and reload, with a dry run; it refuses, writing nothing, when a
  document changed since (`MTR-0034` per document), and answers `MTR-0104` for an unknown or pruned id. Before-images are kept under `storage/transactions/`,
  bounded to the newest 100 transactions, 32 MiB in all and 4 MiB for one (a larger transaction applies and says it cannot be reverted). Journal entries a
  transaction writes now carry its id, and `authoring.transaction` audit entries carry `origin` (`editor` or `code-mode`), `approval`, `transaction` and the
  size-bounded `program` with its `digest`; `admin.audit.recent` returns them and older entries read as before. New wire op `authoring.revertTransaction`, gated
  on `codemode`; `authoring.transaction` accepts `origin`, `approval` and `program` and answers `revertible`. See codemode.md section 10.
- **A transaction's dry run (and the check before an apply) now validates references (#357, D6).** `ReferenceValidator` runs over the pack as the list leaves it and
  the other packs as stored, so a delete that orphans a user, a mistyped id or template, and a reference into another pack are refused with `MTR-0009`
  (unresolved reference) diagnostics tagged with the operation, while a document a later operation creates satisfies an earlier reference. Untouched resources are
  charged only with the findings the list adds. The platform gate and the pack-wide allocation stay reload-only (api.md section 3.3.1).

- **`custody.consume`: the atomic exit of items held in custody, and the trash slot as a composition (#248, D12).** A new logic action
  `custody.consume: {slot, await}` consumes the stack a `durable: required` input slot holds, atomically, through the crash-safe exit of
  gui-input-durability.md (the decision is recorded in the ledger before the stack is deleted, so a crash leaves it consumed exactly once or
  still the player's). The flow continues once the consume is decided and applied; with `await: saved` it continues only after a saved
  snapshot containing the consume has been read back from disk, so an effect written after it (a payout, a command) can never outlive a
  rolled-back consume. A failure runs the step's `else:` and ends the run, like `prompt`. `gui.slot_item` `clear` and `set_amount 0` on a
  `required` layer, refused until now, are the same consume (begun, not waited for); `best_effort` layers behave as before, and
  `custody.consume` refuses a `best_effort` slot. The **trash slot is not an engine feature**: it is the new built-in recipe `trash_slot`
  (a rule on `gui.slot_change` that waits a tick and consumes the slot that changed), listed in the Recipes panel. No new diagnostic codes.
  The kill-boundary integration test now kills the real exit (K10 to K14, K17) and gains K23, the barrier's own rows (a kill between
  `saveData()` and the read-back, a read-back that finds an older snapshot, the effect after the proof, a disk that recovers); the
  fixtures `guilogic:consume` and `guilogic:trash` and QA entries `guiescrow.trash-*` and `guiescrow.consume-*` (not blessed) cover the
  player-visible behavior. `ActionType#takesElse` now means "guards what follows" (a question, or a consume). Nothing is called crash-safe
  until the rows are green on main.

- **The escrow save barrier and the exit path behind it (gui-input-durability.md §12 row B, #311).** The tier-3 acknowledgment of crash-safe input
  slots: the plugin can now carry an *exit* (a consumed stack, #248's trash and any later effect) through its four steps: freeze the stack,
  record the decision in the ledger, apply the deletion, and then **prove a saved snapshot with the exit is on disk** by asking the server to
  save that player (`Player.saveData()`, at most once per player per `escrow_barrier_cooldown_seconds`, default 5 s, backing off while the
  disk does not confirm) and reading the player file back off-thread, tolerating the server replacing it. Only that proof releases an
  effect that waited for it (at most once), and writes the ledger's `DONE`; a kill between the save and the read-back, a stale read-back, a
  save that fails, a quit and a shutdown all leave the effect un-run and the decision to recovery. An exit with no effect asks for no save at
  all: it is acknowledged by the server's own next save. This is the one synchronous disk IO the architecture admits on an owner thread (the
  D8 exception, now in effect): the call has exactly one site in the codebase and the build fails on a second, on any other caller of the
  barrier's save, and on `Server#savePlayers`. **Nothing in the product starts an exit yet** (#248's consume action does), so no player-visible
  behavior changed and a `durable: required` layer is still not called crash-safe until the kill-boundary tests (row H) are green. New setting
  `escrow_barrier_cooldown_seconds` (optional, 1 to 300); no new diagnostic codes. Probe P6 (reading the player file back while the server replaces it)
  is settled against the server's replace sequence; its live-server half is row H's.
- **Crash-safe input slots, the plugin runtime: `durable: required` now does something (gui-input-durability.md §12 row P, #310).**
  An input layer with `durable: required` takes the escrow path: every click on its slots (place, pickup, swap, number key, offhand swap,
  shift, drag, double-click collect) is applied by the plugin itself, in one step with an account kept in the player's own saved data, so
  a save can never see an item in neither place or in both. A pickup lifts the stack to the cursor as in vanilla (a stack on the cursor
  at a crash is lost, as in vanilla). **Nothing is ever dropped in the world for these slots**: what does not fit when a window closes,
  or on join, is *owed* and collected with the new `/materione claim` (permission `materione.claim`, everyone by default). A death
  releases the items into the death event, honouring `keepInventory`. On join a recovery returns what a crash left, before any
  interaction; a crash-era `gui_inputs` journal is adopted as owed items instead of being dropped. On a server that cannot support it
  (player-data saving off in `spigot.yml`, `storage/escrow/` not writable, no ledger) the layer renders and its slots accept nothing,
  with a one-line message; `/materione doctor` lists the capability. `gui.slot_item` `clear` and `set_amount 0` are refused on a required
  layer until the exit ledger of #248 exists. `best_effort` layers are unchanged. **It is not yet verified by kill-boundary tests (rows
  B and H of #247), so it is not called crash-safe.** New diagnostics: `MTR-0100` (the platform lacks checkpoint support) and `MTR-0103`
  (recovery left items owed); `gui.validate` no longer warns `MTR-0076` for `durable: required` on an input layer.
- **The escrow ledger's file IO (gui-input-durability.md §12 row L, #309).** The per-player exit ledger
  `storage/escrow/<uuid>.ledger` now has its async writer: FIFO per player on the plugin's IO executor, parallel across players, never on a
  region or main thread (a build rule bans file IO and blocking waits from the owner-side escrow code, and Bukkit from the IO half). Appends
  complete after the write and, with `escrow_fsync` (default on), the force; a failed one is cut back off so a refusal means nothing was
  recorded. A torn tail is cut by the next append, a corrupt ledger is renamed `<uuid>.ledger.corrupt-<millis>` (never deleted) and keeps the
  player refused across restarts until an admin moves it away, and compaction rewrites the file atomically, dropping acknowledged exits older
  than `escrow_retention_days` (default 30). Every allowed login's ledger is read into memory in `AsyncPlayerPreLoginEvent`, so the join path
  needs no IO. **Nothing consumes it yet**: the click paths, the recovery gate and the barrier are the later rows of #247, so input slots are
  still best-effort. New diagnostics: `MTR-0101` (a player's escrow state is unreadable) and `MTR-0102` (a strict transfer could not be
  recorded); `MTR-0100` and `MTR-0103` stay reserved.
- **`durable: required | best_effort` on input slot layers, schema and studio only (gui-input-durability.md §10, #308).** A `slots`
  layer with `input: true` may declare `durable:` (default `best_effort`, never written unless chosen); the studio's inspector has a
  Durability control for it and the editor schema describes it. **It does nothing at runtime yet**: `required` behaves as
  `best_effort`, its items are not crash-safe, and `gui.validate` says so with an `MTR-0076` warning; a `durable: required` on a layer
  that is not an input is ignored with the same code, and an unreadable value skips the layer (`MTR-0052`). The crash-safe slots
  themselves are the later rows of #247.
- **Containers beyond the chest, closed out (gui.md §12, #295).** A GUI's `container:` now selects a hopper or a dispenser as well as
  the six chests, and the showcase pack ships a `hopper` and a `dispenser` GUI (`showcase:hopper`, `showcase:dispenser`, opened with
  `materione gui open`) that show the window type and size, the clicks by slot id, the outside click, a dynamic title on a hopper and the
  art. The in-game QA catalog gains `guicontainers.*` (nine entries, not yet blessed; blessing runs on main). The as-built GUI and logic
  docs describe `container:`. **Breaking for unreleased content:** `rows:` is gone (the #290 entry below); a GUI without `container:` is
  a schema error and an unknown id quarantines that GUI with `MTR-0097`.
- **The GUI studio draws and edits every container (gui.md §12.7, #294).** A GUI's Screen panel has a **Container** select listing every
  container the server describes (the six chests, the hopper and the dispenser), grouped. The canvas, the slot grid (each container
  slot now shows its own number), the snapping, the inventory veil, the window guides and the "Inventory" label are all drawn from the
  container's profile, so a hopper (176 x 133, slots 0-4) and a dispenser (176 x 166, a 3 x 3 grid) are edited exactly like a chest.
  Where no owner-drawn vanilla art exists for a container (today the hopper and the dispenser) the screen under your layers is a
  generated diagram, labelled as such; dropping `webui/static/vanilla/<sheet>.png` in is all a container needs to get art. Choosing
  another container first states in one line what the switch would flag (from the server's verdict) and then applies as a single undo
  step that rewrites only the `container:` line and moves, resizes or deletes no layer. The older Rows buttons are gone: they also
  resized a frame panel that spanned the screen, which a container switch no longer does. The help text of the Panel and Slots
  components no longer says "chest".
- **A hopper or a dispenser GUI compiles through the same code as a chest (gui.md §12.5, #291).** The compiler reads everything about the
  screen from the container's profile (`shared/gui/containers.json`): the slot table, the click areas, the item, list and slot layers, the
  title's origin, the art cap and the preview height. A dispenser's client screen centres its title, so its compiled title now ends with one
  trailing shift that makes the title exactly 160 px wide and puts the client's origin back at 8 (verified on a real client, gui.md §12.2.6),
  and nothing about any other layer changes. The chests and the hopper compile byte for byte as before: no existing GUI output, golden or
  vector moved. New goldens pin a hopper and a dispenser, and new shared raster vectors (`hopper-screen`, `dispenser-screen`,
  `slots-container-hopper`, `slots-container-dispenser`) pin their slot geometry in the Java compiler and the studio's renderer. A test now
  fails the build if GUI code mentions a row count, a chest's nine columns, 176 or 114, or a chest id. A hopper or dispenser GUI still cannot
  be opened by the plugin (row P) or drawn by the studio (row S).
- **An item can be the template of another item, and GUI Customize now links instead of copying (plugin.md §3.1, gui.md §10, #203).**
  `template: some_item` in an item now works: the new item inherits what it does not set from that item (and through it from the
  template behind it), with the same merge as ever, so it follows the base when the base changes. Only items can be based on an item;
  a block, GUI or template naming an item stays unresolved. When an id names both a template and an item, the template is used and the
  item is warned about with `MTR-0094`; a loop of `template:` links (an item based on itself, two items on each other) quarantines
  the resources that meet it with `MTR-0093` and nothing else. In the GUI studio, **Customize** on one of your own items now creates
  a linked item (`template: <base>`, nothing copied) instead of a copy: it starts identical and keeps following the original for
  everything you do not change, the inline appearance says "Follows `<base>`", and the item studio's template chip offers **Open base
  item** and **Detach template** (which turns the link into a copy). Customize on a vanilla item is unchanged. If a template has the same
  id as the item, Customize says so and creates nothing. The editor's inheritance view marks a link to an item with `kind: "item"`
  (additive; absent means a template). The item-to-item links ride along as `itemLinks` on `authoring.templates`, which is how the template chip offers items without offering a loop.
- **The in-game content browser: `/materione browse [words]`, a GUI of the plugin's own built-in pack (runtime-systems.md §8.3, architecture.md §7.3, #8).**
  The browser is an ordinary `gui` resource, `materione:browser`, shipped inside the plugin jar and loaded through the same pipeline as your
  packs. It shows the packs that hold content, then the folders inside a pack, then the items; folders under `items/`, `blocks/` and
  `furnitures/` merge, so a folder you make is a category, with no field to fill in. A block or furniture is listed as the item that places it.
  Search matches the id and plain name, every word must match (`/materione browse ruby sword`); the Search button asks for the words in chat.
  Left-click takes one item, shift-click a full stack. Page indicator, Back (it returns to the page you left), and "no results" are shown in the
  window. Permissions: **`materione.browse`** opens it and **`materione.browse.get`** takes items, checked on every take; both default to
  operators, like creative mode. The GUI runtime gains what it needed: the **`content` list source** (packs, folders and items from the live
  registries, public like the other sources), list **search** that matches every word of the text (it matched one phrase before), and
  `gui.page.<list>.size`. **Built-in packs** are new: read-only, read from the jar and never extracted, loaded first and on every reload; a
  folder in `content/packs` that takes a built-in pack's id (`materione` is reserved) is ignored and reported (**MTR-0095**), and a built-in pack
  the jar cannot supply is reported and left out (**MTR-0096**). The editor's pack list reports them separately (`builtin`) and cannot create a pack
  with their id. QA entries `browse.*` are not run against a client yet.
- **The GUI studio's open canvas: the vanilla chest underneath, the inventory under a veil, art anywhere around the screen (gui.md §6, §11, #277).**
  The canvas is no longer the screen: it is the whole art area (1024 x 1024 px around the chest, drawn with its limit), with the owner's
  vanilla chest drawn under every GUI as the client composes it for 1 to 6 rows. It is not a layer and is never saved. The player's
  inventory part is dimmed, and the dimming lifts under every pixel you paint there. You can pan, zoom, paint and place layers outside
  the screen, drag across empty space to select what is there, and turn on **Window guides** to see what a 1920 x 1080 player sees around
  the screen at GUI scales 2, 3 and 4. A **Paint** layer now has its own position and size: it grows as you paint outside it (in the same
  undo step as the stroke), the Save trims it to the pixels you painted (no more screen-sized PNGs, so no transparent margin in the file),
  and a layer with nothing painted saves no PNG and is written with `width: 0`, `height: 0`. Older screen-sized paint layers still open
  and are trimmed by the next save of the layout (a save of only the title, the rows or the logic leaves them alone). A button, or any layer with a click rule, whose click rectangle covers no container slot is badged as decoration only,
  with the reason (outside the chest, clicks arrive as click_outside; the compiler's MTR-0092 rule). The eyedropper reads the art first and then the vanilla chest under it. The compiler side is
  #276 (a paint layer's `x`, `y` and an empty layer are read there); no new wire shape or diagnostic code.
- **The GUI compiler draws on an open canvas (gui.md §11, #276).** A GUI's art may sit anywhere within a 1024 × 1024 box around the
  screen (`x −424..599`, `y −243..780`): the compiler flattens over that box, crops the result to its painted pixels, cuts it into
  256-px tiles, and ships one cropped PNG and one font provider per tile that has a pixel, each placed by its own shift and ascent
  (padded with transparent rows when it ends above row 13, so the client never drops the GUI font). A GUI that paints nothing emits no
  PNG, no provider, no codepoint and no glyph, so it looks exactly like a vanilla chest. `panel`, `button` and `image` accept positions
  in −1024..1024 and sizes up to 1024. Art past the box is clipped with the new warning `MTR-0090` (the GUI is not quarantined); a tile
  that would break a client limit quarantines only its GUI with `MTR-0091`; a clickable layer drawn where no container slot is
  warns with `MTR-0092`. An existing GUI keeps its codepoint and texture path when its art is one tile. A GUI with `visible_if` or
  `frames` no longer ships a blank background PNG. The QA catalog gains four `guiopencanvas.*` entries (two automatic, two visual),
  awaiting a blessing run on main.
- **The open canvas starts empty, and panels can have the chest's corners (gui.md §11, #278).** A new GUI has no layers: the
  New GUI starter is its title and rows, and the vanilla chest is the client's own, so a new GUI costs nothing in the pack. A
  `panel` takes `corners: vanilla | square`: `vanilla` is the chest's rounded corners, pixel for pixel on the top, and the studio
  starts every new panel with it. A file without the field keeps the square corners it always had, so no existing GUI changes. The
  five showcase GUIs lose their full-screen frames. The shared raster vectors gain `panel-vanilla-corners` and
  `vanilla-chest-corners`; a Java test checks the chest corners against `webui/static/vanilla/generic_54.png`. Visual verification
  in a client is pending (QA entry `gui.vanilla-corners-visual`).
- **A GUI logic showcase: five GUIs that demonstrate the menu parity rows (logic.md §1.1, §34, #227).** The `showcase` fixture pack
  holds a shop (`/shop` with a typed category, a 5-point paywall, conditional stock), a server selector (`connect` and the online
  count), a paged player list with search, settings toggles (player booleans with on and off overlays), and a confirm dialog that
  opens from the settings with a question. The QA catalog has eleven `showcase.*` entries (nine automatic, two visual); they await a
  blessing run on main. No new diagnostic codes.
- **The Design tab and the Logic tab know each other; a Script tab; a Recipes panel (logic.md §7.1, §7.4, §7.5, §33, #225).** In the
  GUI studio, selecting a button, an item or a list offers **Add click logic**: it adds a `gui.click` rule filtered to the layer and opens it
  in the Logic tab. A trigger node shows the layer's thumbnail and name, and hovering it outlines the layer on a mini preview of the GUI; a
  layer that has rules wears a bolt in the layers panel (click it to open the rule), and the compiler's verdict on a rule is drawn on its layer
  with the step path. Deleting a layer that has rules asks whether to delete the rules or keep them without the layer filter, as one
  undo step. The new **Script** tab is the GUI's `open:`, `behavior:` and `flows:` as YAML with live validation: edits apply once you pause,
  share Undo and Save with the other tabs, and a draft that does not parse stays in the editor and is never saved; a section you did not change is
  not rewritten, and keys the editor does not know are kept. The **Recipes** panel lists the server's recipes (Pay to receive, Close button,
  Welcome message, ...), fills a recipe's parameters with the same typed fields as a node, has the server expand it and inserts the rules as one
  undo step; a recipe the server cannot run here is greyed with the reason and still insertable. The studio now saves a changed `open:` block with
  the layers. No new op, wire shape or diagnostic code.
- **Live trace for GUI logic (logic.md §7.6, §32, #226).** Turn on "Live trace" in the Logic tab, click in game, and the GUI's rules
  run on the canvas: the wires and nodes the click went through light up one after the other, the steps it did not reach are dimmed,
  a failed action shows its reason on its node, and a notice says when the server dropped entries. It is off by default, per GUI and
  per session, scoped to your own clicks, and fades by itself. The API is `api.logic().traces().subscribe(filter, listener)`
  (`LogicTraces`: opt-in by player and resource, rate-limited at 200 entries a second, capped at 256 steps a run and 8 subscriptions,
  and free while nobody subscribes); the web ops are `logic.trace.subscribe` and `logic.trace.unsubscribe`, which stream
  `push.logic.trace` frames sized for the cloud relay. A `stop` step and a budget-aborted step now appear in the trace.
  `MTR-0089` (a subscription refused at its cap).
- **The node inspector in the Logic tab (logic.md §7.3, §31, #224).** Select a node and its every parameter is a field drawn
  from the node's self-description: the item browser for items, the packs' sound events for sounds, a colour field, number
  fields clamped to their range, toggles, choices, rows for lists, and JSON for what no field can hold. Keys the server does
  not describe are listed read-only and kept. Template fields complete `${` from the trigger's context, the declared variables,
  the variables the flow writes, the list entry fields and the expression functions (with signatures), and `%` from the
  expansions Materione defines; they flag unknown names at once, and ask the compiler about the text while you type. The
  condition stack edits a rule's `if:`, an `if` step and each `choose` case: predicates with typed fields, expressions,
  `all`, `any`, `not` and `at_least`, nested, reordered. The variable picker lists declared variables and "Declare a new
  variable" writes the declaration into the pack's `variables/` file. A `prompt` step shows its input methods (the sign editor
  greyed with its reason) and draws its `else:` as a branch. Every edit is the same `logic.edit` plan the canvas makes, in the
  shared undo history. `logic.vocabulary` gains `listSources`, `itemSources`, `inputMethods` and `takesElse`, and the built-in
  item, sound, variable and prompt-method parameters carry widget hints (`ParameterSchema.withWidget`). `variables` joins the
  New-document starters. No new diagnostic codes.
- **Prompts and list search in GUIs (logic.md §6.6, §29, §28.21, #220).** A `prompt` step parks its run, asks the
  player for a line of text and writes the answer to a run-local or session variable (`var: answer` or
  `var: session.search`), then resumes. Three input methods, registered through the new `LogicApi.inputMethods()`
  (`InputMethod` SPI): `chat` (the answer is the next chat line, not broadcast) and `anvil` (the answer is the name typed
  in an anvil). `sign` is registered but unavailable on this build: its client-only editor needs Paper's
  `Player#openVirtualSign`, which is in the 26.x API only (logic.md §29). A question takes `method`, `text`, `var`, `timeout`
  (seconds, 1 to 600, default 60) and `cancel_word` (default `cancel`). An unanswered question, a cancel word, a
  timeout, or a quit runs the step's `else:` and ends the run. The window a chat, sign or anvil question needs is hidden
  for the question and shown again for the same session. One question per player at a time. A list takes
  `search: {fields: [...], var: ...}` (default `var: search`): the text in the session variable keeps the entries whose
  fields contain it, ignoring case, so a prompt into `session.search` and a `gui.refresh` make a search. The `guilogic`
  fixture has the recipe (`guilogic:search`). Diagnostics MTR-0081 to MTR-0084. The anvil method is not yet
  verified in a client, and the QA entries were not run against one.
- **Recipes: parameterized rule fragments that expand into ordinary rules (logic.md §4.6, §30, #222).** A recipe
  has a name, help text and typed parameters (text, numbers, whole numbers, flags, and declared variables), and expands
  server-side into rules that the flow compiler validates before anything is written. `LogicApi.recipes()` registers
  more, through the public API. Eight v1 recipes ship as YAML in the jar: pay to receive, close button, welcome message,
  confirm dialog, paged player list, toggle setting, server selector and back button. The trash slot is not shipped:
  it is blocked on #248. `logic.instantiate` answers the rules and their warnings and writes nothing; the vocabulary
  lists the recipes with their parameters. Diagnostics MTR-0085 to MTR-0088.
- **Lists and pagination in GUIs (logic.md §6.7, §4.5, §28, #219).** A `list` component fills a run of
  slots with one page of entries: `slots` (a range with skipped columns, or an explicit list), `source`,
  `filter` (a condition over `entry.*`), `sort` (a field, optionally `{by, order: desc}`) and an `entry:` item
  template with `entry.*` in scope, so the entries take the same name, lore, amount and glint overrides as item
  layers. Entries come from a list source: `online_players`, `pack_items`, `variable` (a declared string variable,
  split by a separator) or `static` (entries written in the layer). `LogicApi.listSources()` registers more, through
  the public API, each with a typed entry schema and a `cached` flag. `gui.page: {list, to}` moves a list to `next`,
  `previous`, `first`, `last` or a page number and fires the new `gui.page` trigger once per page change. A click on
  an entry runs the list's rules with that entry as `entry.*`, and an empty slot runs none. The page and its count
  are readable in text and items as `gui.page.<list>.number` and `.count`. Diagnostics MTR-0077 to MTR-0080. Not yet
  shipped: list sources in the editor's vocabulary (with the node inspector, #224).
- **Conditional and animated GUI overlays, templated title text and held-cursor title refreshes (logic.md §6.4, §27, #217).**
  A GUI's raster layers accept `visible_if` and `materione:overlay_frames`, and its text layers accept `visible_if`
  and templates. Each visible raster layer of such a GUI compiles to its own overlay glyph per frame, from the GUI's
  durable `gui-background` allocation, and the title is assembled per render in layer order, so tabs, toggles,
  selected states and progress art work. A changed title goes to the open menu without reopening the window; an
  unchanged one is not sent. While the cursor holds an item, a title change waits with its click rules and hitboxes,
  and the latest state applies once the cursor is released, with the window clock still advancing. A pending initial
  open whose GUI was replaced before it opens fails closed, and the viewer is asked to retry. On a server without the
  Paper rich-title transport, a dynamic-visual GUI does not open (`MTR-0073`). No new diagnostic codes.
- **Input slots and the player's inventory (logic.md §6.5, §25, #218).** A `slots` layer with
  `input: true` lets players put items into its container slots, optionally limited by an `accept:`
  condition on `slot.item`. Items placed there go back to the player when the window closes, quits or is
  replaced (inventory first, then at their feet), and nothing is deleted unless a flow says so. Four
  pieces of vocabulary: `gui.slot_change` (cancellable, fires before the change), `gui.click_inventory`
  (cancellable), `slot_has` (an input slot holds an item) and `gui.slot_item` (`clear`, `take`,
  `set_amount`, `repair`, `enchant`). A GUI's `player_inventory: locked` cancels every click in the
  viewer's inventory. Items in an open window are journaled in the player's persistent data, so a hard
  crash gives them back on the next join. Diagnostics MTR-0074 to MTR-0076. Not yet shipped: the
  `gui.slot_change` layer check, and the in-game QA run for `guilogic.input-slots`.
- **Dynamic GUI slots: conditions, templates, item sources, animation and a refresh clock (logic.md §6.3,
  §24, #216).** An item layer can be shown only when a `visible_if` condition holds, and the topmost visible
  layer of a slot wins. Its name, lore, amount and glint are templates, and its `item:` can be a plain id, a
  template or a named source: `head: {player: "${player.name}"}` shows the viewer's own head, and
  `player_slot: main_hand` shows the viewer's item. `frames: {every, items}` animates a slot. A GUI can set
  `refresh: <ticks>` to re-render its dynamic layers on a clock. An unknown head or a missing item shows a
  barrier item with the reason in its lore, never air. Only the changed slots are written to the window.
  Diagnostics `MTR-0070` to `MTR-0073`.
- **Item sources are a registry (logic.md §4.4, api.md §3.11).** `LogicApi.itemSources()` takes an
  `ItemSource`, and the built-ins register through it: `materione:item`, `materione:head` and
  `materione:player_slot`. The optional `hdb`, `itemsadder`, `nexo` and `mmoitems` sources register while
  their plugin runs; on a server without the plugin they show a barrier. Those four adapters reach their
  plugins through reflection, not compile-time dependencies, and their calls are not verified in this build.
- **GUI open commands (logic.md §6.1, §23, #215).** A GUI's `open:` block now opens it. `commands: [shop, store]`
  registers Brigadier commands at boot, and a content reload adds and hides them without a restart. Arguments are
  typed (`string`, `int`, `number`, `player`, `boolean`, `choice`) with defaults, optional arguments and completions,
  so `/shop tools` works from the chat box, and a bad value gets a usage line such as `usage: /shop <item:string>`
  instead of a client error. `permission:` gates the open, and `requirement:` with `deny:` runs the steps that tell
  the player why it was refused. Players with `materione.gui.bypass.<pack>.<id>` skip the requirement. Four new
  diagnostic codes cover a bad default (`MTR-0066`), a command name another plugin already uses (`MTR-0067`), a
  requirement that does not load (`MTR-0068`, which refuses the open) and a command the server could not add to the
  live tree even after a reload (`MTR-0069`). Booting with unchanged content asks the server for no data reload; a
  content change that adds an open command or changes its arguments asks for one, logged as `MATERIONE-OPEN-TREE reload`.
- **The Logic tab in the GUI studio (logic.md §7, §26, #223).** A GUI's rules and named flows are drawn as a
  colour-coded node graph beside the Design tab: triggers, actions, `if`, `require`, `choose`, `wait`, `stop`
  and `call` as nodes joined by stepped "redstone" wires, coloured by the registry's categories. Build a flow by
  dragging a wire out of a port to the empty canvas and picking from the search palette (`/`), which lists what
  the server's vocabulary describes and greys an unavailable provider with its reason. A join, a loop or a
  second wire out of a port is refused with a one-line reason, because the file could not say it. Pan, zoom,
  frame (`F`), keyboard navigation, delete and undo (shared with Design) all work. Positions are saved as
  `node: {x, y}` on the node that moved; an untouched logic block saves byte-identical. Saving replays the
  changes through `logic.edit`. The tab needs a plugin that advertises the `logic` capability.
- **Built-in conditions (logic.md §22, #210).** Eight conditions for rule and step `if:`, `choose` and `at_least`:
  `has_permission` (one node, or a list with `min`), `has_money` (with `currency:`, resolved as `give_money` resolves
  it), `has_exp` (points or levels), `has_item` (id or material, amount, name and lore text, `ignore_case`, `strict`,
  `armor` and `offhand`), `has_item_space` (free slots, or room for an item), `is_near` (world, point and distance,
  with templated numbers), `in_world` and `in_gui` (the player's current GUI session), and `var`, a typed compare on a variable
  (`var: {var: player.shop.coins, op: ">=", value: 100}`) that names the variable as `set_var` does and checks a
  declared one at load. `has_item` shares its matcher with `take_item`, whose behaviour is unchanged. `slot_has`
  follows the slot work (#218).
- **Named currencies (logic.md §18, #213).** A currency is a file in `currencies/`, for example
  `gems: {integration: custom, symbol: "G$", decimals: 0, deposit-command: ..., withdraw-command: ...,
  balance-placeholder: ...}`. Three integrations ship: `vault` (the server's Vault economy, always
  available as the built-in `materione:money`), `xp` (experience points or levels) and `custom` (a
  command pair with a PlaceholderAPI balance). Addons register more. The integration code is adapted
  from ItemsAPI's currency system, with the owner's permission; ItemsAPI is not a dependency.
- **`give_money`, `take_money` with `currency:`, and two functions.** `give_money: 100` and
  `take_money: 250` use the default currency (the `default_currency` setting, `materione:money` unless
  changed); `take_money` fails with `insufficient funds` and takes nothing. `balance(currency)` reads a
  player's balance and `format_currency(amount, currency)` writes it with the currency's symbol and
  decimals.
- **Permission and transfer actions.** `give_permission: example.fly`, `take_permission: example.fly`,
  and `connect: lobby`. Each reports itself unavailable, with the reason, when nothing can run it.
  Permissions always work: they default to a session-only Bukkit grant.
- **Vault, LuckPerms and the BungeeCord channel are used when installed.** Vault provides the built-in
  currency and, when LuckPerms is absent, the permission service; LuckPerms provides permissions with
  native expiry. Both are optional server dependencies. Installing one then running `/materione reload`
  (or restarting) is enough. The provider state is logged as `MATERIONE-LOGIC-OK` on every reload.
- **Server transfer** sends a player by the 1.20.5+ transfer packet, to the `transfer_host` and
  `transfer_port` in `settings.yml`, or by the BungeeCord plugin channel (BungeeCord and Velocity)
  when `transfer_mode: bungeecord` is set. The three keys (`transfer_host`, `transfer_port`,
  `transfer_mode`) are in the default settings file with defaults that keep the feature off.
- `MTR-0061`: an optional integration could not install its provider and was skipped (a warning).
  `MTR-0062`: a currency file was quarantined (a warning).
- Plugin API: `LogicApi.providers()`, `LogicApi.currencyIntegrations()` and the
  `dev.materione.api.logic.provider` types, for addons that supply a currency integration, a
  permission provider or a transfer.

### Changed

- **The remaining quantities are expressions, and so are the step keys `chance`, `delay` and `wait` (#470, logic.md section 42).** A
  potion `duration` and `amplifier`, the title `fade_in`, `stay` and `fade_out`, the sound `volume` and `pitch`, a prompt `timeout`, the
  `slot_has` and `gui.slot_item` `slot`, and the `has_permission` `min` take a number or a template that renders to one, as the money amount
  does. A literal is checked at load as before. A template that renders out of range fails its step (or is false for a condition) and does
  nothing, reported under `MTR-0120`, which now means any template value refused at run time (the Java constant is `QUANTITY_REFUSED`; no new
  code). `Quantity` moves to the `api` module. The rule keys `cooldown`, `charges`, `per` and `on_cooldown` stay literal. Benchmark-neutral; no
  file changes; QA `quantities.*` (auto, not run on the probe).
- **The money amount is an expression (#464, logic.md section 42).** `give_money`, `take_money` and `has_money` take `amount` as a number or
  a template that renders to one, `take_money: {amount: "${args.amount}"}`, as `give_exp` does. A literal is checked at load as before; a
  template that renders to text, zero, a negative number or more than 1.0E12 fails the step (or is false for `has_money`) and moves nothing,
  and the refusal is reported under the new `MTR-0120` (rate-limited, shown in the trace; plugin.md section 5). The SDK types the amount
  `number | Expr`. Benchmark: T21 (`/pay`) passes, QTY closes. No file changes. API: `ActionOutcome.Failed` gains an optional diagnostic code
  (`ActionOutcome.refused`), and `CodedRefusal` lets a condition refuse a value. Harness: a test economy (`harness:stub`) in the durability
  probe and `PaperEconomyIT`; QA `economy.*` (auto, not run).
- **`message` no longer takes a channel under `target:` (#331, breaking before release; logic.md section 39).** `target: player|actionbar|broadcast`
  is gone: `target` is now the address every targetable action shares, and the action bar and the whole server are the actions
  `actionbar` and `broadcast`. A `message` step that still writes one of the three words is skipped at load (`MTR-0057`) with the
  replacement named; its file is untouched. An action that cannot act on a target and is given a `target:` is skipped the same way, so a
  target is never silently ignored.

- **Probe loop: `crash-restart` and `ctx.crashRestart()` (gui-input-durability.md §12 row Q, #312).** The probe kills the server
  without a save (SIGKILL) and boots it again on the same world with a fresh log; the QA runner's `ctx.crashRestart()` adds the client
  relaunch and rejoin. New QA entry `guiescrow.recovery-message` (not blessed): a stack in a `durable: required` slot at the crash comes
  back on the next join with the recovery line, once. Test tooling only; no plugin behavior change.

- **Crash-safe input slots, docs close-out (gui-input-durability.md §12 row Q, #312).** plugin.md §7 gains the escrow row (the account in
  the player's PDC, the ledger in `storage/escrow/`, backed up with `storage/` and restored with the player data); the glossary defines custody,
  durable, escrow account, escrow ledger and owed; logic.md §25 records that row H's kill-boundary IT exists while the word *crash-safe* stays
  gated on green-on-main. No behavior change. Still open in row Q: a hard-kill restart for the probe loop and the three QA entries that need it.

- **Breaking (GUI files): `rows: N` is replaced by `container: chest_N`, and the other containers are `hopper` and `dispenser` (gui.md §12.4, #290).**
  A GUI names the container profile it is designed in, as a required top-level field: `chest_1` to `chest_6` (the chests, as before), `hopper`
  and `dispenser`. `rows:` is removed outright, with no alias and no second spelling, so a GUI file that still says `rows:` has no container and is
  left out with the ordinary schema error (`MTR-0008`); an unknown container value quarantines that one GUI with `MTR-0097`. This is a breaking
  change to a file format, and it is acceptable because the GUI system has not been released (the owner's decision, gui.md §12.13 item 9): no
  published pack holds a GUI. Every GUI in the repository and in the built-in pack was converted in the same change, and a test fails the build
  on any GUI file that still says `rows:`. The chest compiles to the same output as before. `authoring.describe` gains `guiContainers`, and the
  GUI API's typed view and `setScreen` edit carry the container id instead of rows.
- **`/materione browser` is now `/materione browse` (the old name stays as an alias).** It opens the new content browser, and it is gated by
  `materione.browse` (operators by default), not `materione.give`. Grant `materione.browse` to a player who used the old command, and
  `materione.browse.get` to whoever may take items. The old pack picker and its paginated classes (`ContentBrowser`, `PaginatedGui`) are removed.
- **A list's `search:` matches every word of the text.** `ruby sword` finds an entry that holds both words anywhere in the listed fields; it
  used to look for the whole phrase. A phrase that matched before still matches.
- **The GUI studio asks the server, not its own copy of the rules (gui.md §6, §10 #8–#9).** The
  compiler's verdict on a GUI (which layers the pack will skip, and why) now comes from
  `gui.validate`, debounced as you edit; the studio draws what the server says and carries no
  rule of its own. **Customize** is one server transaction (`gui.customizeItem`) with the same
  naming and refusals as before. Pending layout changes are saved first, as their own transaction.
  A connection without the `gui` capability (an older plugin, or the demo) shows that the verdict
  and Customize are unavailable, and says why, instead of drawing a guess.
- **The cloud editor no longer falls back to the local link on its own.** If the relay cannot be
  reached, `/materione editor` now reports `MTR-0050`, opens nothing, and points at
  `/materione editor local` with a note that the editor port must be reachable from your computer.
  The server cannot know that, and a link to an unreachable port is worse than a clear refusal.
- **Direct-mode preference is proof-gated.** A cloud editor session carries a local-listener hint
  only when you run the command from the server's own machine (or pin `editor_public_url`). The
  page uses the local listener only after your browser verifies it cryptographically (a signed,
  session-bound challenge); any other outcome stays on the cloud silently.
- `/materione editor local` now says the link only works from a computer that can reach the port.

### Fixed

- **`run_command` fails when the command does not exist, for every sender (#507, logic.md section 17 decision 7).** The `console`
  and `op` senders reported success whatever happened, so a `require` around a console command never took its `else`. The step
  now fails when the server has no command by that name or the command throws, as `as: player` already did. Success still means
  only that a command was found and ran: a vanilla command naming a player who is not online succeeds, because Bukkit does not
  report what a command did.
- **The editor no longer shows stale content after an approved code-mode transaction or its revert (#461, web.md section 6
  "Caches and refresh").** After the owner approved a transaction that changed an existing item, the Content tab thumbnail
  updated but the detail view still showed the old name, lore and material, and the Files tab the old file; a revert had the
  same problem. The editor keeps one cache of document bytes (the draft store) and only the catalog was refreshed. Now the
  transaction's (or revert's) own list of changed documents drives one function, `syncDraftsWithServer`, which re-reads a view
  that shows an untouched copy, drops a copy no view shows (so reopening reads the server), and never overwrites a draft with
  unsaved edits: edits on other fields stay pending on the new revision, and an overlap marks a **conflict** with a banner
  offering **Use server version**, **Keep my draft** (the next Save & apply is then the owner's explicit overwrite) and
  **Compare**. The same function now serves the file watcher's `push.document.changed` (which only flagged open Files tabs
  before, and never the detail view) and a `push.reload` no write of this tab explains (another editor session wrote): open
  documents are probed by revision, one read each. No server or protocol change. Tests: webui `stale-after-write` (vitest),
  `codemode-stale.pw.ts` (browser, reproduces the bug without the fix); QA
  `editor.browser-codemode-open-views-follow-transaction` (not run, not blessed). The cloud editor's static bundle changes: the
  owner deploys.
- **A rule document that a code-mode program creates holds only the rules the program adds (#506, logic.md section 37).**
  Program creates started from the editor's starter file, so `p.rules.create(...)` also staged a working `player.join` rule
  that greeted every joining player next to the program's own rules (benchmark programs T06, T10, T15, T17, T20 and F5 all had
  it). A create that brings its own fields, through an authoring transaction or a bulk create, now starts from a rule document
  with no rule. The editor's **New → Rule** keeps its running example. Commands were not affected: their `do:` is required, so a
  create always replaces the example step, and a replay test now checks that it does.
- **A currency file with its fields at the top level now defines its currency, and a file that defines nothing says so (#469,
  logic.md section 18, plugin.md section 5).** `currencies/gems.yml` holding `integration: xp` and `display_name: Gems` is the
  currency `shop:gems`, named by the file, which is the form a single-currency file takes; the keyed form (`gems:` then the
  fields) is unchanged. The shipped showcase's `currencies/points.yml` was written that way and `showcase:points` was undefined
  at run time, with nothing reported. A file that declares no resource, or mixes keyed currencies with top-level fields, is now
  reported as `MTR-0008` with the shape it should have; a flat currency with no `integration` is refused as `MTR-0062` and the
  message names both shapes. The same report covers every keyed directory (`items/`, `recipes/` and the rest): a file of
  top-level fields there defines nothing and says so. A top-level key with no value (`sword:` with nothing under it) no longer
  aborts the whole reload. The lossless round trip is unchanged: a flat file is saved as it was written.
- **A new block or furniture no longer starts with a texture that resolves to nothing.** The scaffold wrote
  `texture: block/<id>`, which the references stage reported as `MTR-0009` before the author had uploaded anything.
  It now writes a vanilla `minecraft:block/stone` placeholder that dry-runs clean; the form replaces it. Glyph,
  painting and sound scaffolds still need an uploaded file and are excluded from the clean-scaffold test (issue 380).
- **A targeted reload no longer quarantines an item for a texture or model of another pack (#362).** Editing an item
  that referenced `other:gem` from a different pack and reloading just that file reported "unresolved texture" and
  quarantined it, though a full reload accepted it; the targeted run now validates against the same asset set.
- **A reference that is not a valid id quarantines its resource instead of aborting the pipeline run (`MTR-0009`).**
  A `template:`, `model:`, `texture:`, `item:`, `drops:`, `evolution:`, `reference:`, `jukebox_song:`, sound or glyph
  source, or recipe `result:`/ingredient written as `Alpha Sword` (a space, an upper-case letter) threw out of
  the reference validator and stopped the whole reload. The referencing resource is now quarantined with a diagnostic
  naming the field and the value; the rest of the pack loads, and the dry run of an authoring transaction reports the
  same diagnostic against the operation that wrote it.
- **A GUI layer skipped for its id or its text now says why (`MTR-0052`).** A layer id YAML reads as
  a boolean (`yes`, `no`, `on`, `off`) or a number used to report only "id must match [a-z0-9_]+"
  with no layer named; it now names the value it read and says to quote it (`id: "yes"`). A text
  layer in a GUI with dynamic layers was skipped with "text contains unsupported characters or has
  an invalid row"; it now gives the same reason a static GUI does, such as "text may not contain
  <, \, & or §" for a formatting tag (a text layer is coloured with its `color` field).

### Added

- **The logic has a typed authoring API and web ops (logic.md §8, §19; api.md §3.12).** `authoring().logic()`
  reads, edits, validates and instantiates the `behavior:` and `flows:` of any item, block, furniture or GUI:
  twelve structural edits (add, remove and reorder rules; insert, patch, move and remove steps; set a node position;
  add, remove and rename flows), each addressed by its step path, all or none, with refusals that name the step. An
  edit that changes nothing writes nothing. The editor reaches the same operations through five `logic.*` ops, gated on
  the new `logic` capability. A GUI's `open:` block (commands, typed arguments, permission, requirement, deny) is a
  typed `GuiEdit.SetOpen`, and `gui.validate` now reports the logic compiler's problems for a GUI's rules and flows.
  Item, block and furniture self-descriptions list `flows:`, and the GUI's list `behavior:`, `flows:` and `open:`.
  `logic.instantiate` is refused until the recipe registry lands.
- **Declared persistent variables (logic.md §3, §20).** A `variables/` file declares a `player` or
  `server` variable, typed as `number`, `string` or `boolean`, with a default and a description:
  `coins: {scope: player, type: number, default: 0}`. Player values live in the player's data container;
  server values in `storage/variables.json`, written atomically on a debounce and on disable.
  - `set_var` takes `{var, op, value}` with `set`, `add`, `subtract`, `multiply`, `toggle`, `remove` and
    `reset`. The M2 `{name, value}` shape still writes a run-local. An undeclared name (`MTR-0063`) or a
    value of the wrong type (`MTR-0064`) is refused at load and the step is skipped.
  - Expressions read `vars.player.<pack>.<key>`, `vars.server.<pack>.<key>`, `vars.session.<name>` and
    `vars.local.<name>`. A declared variable never written reads its default.
  - PlaceholderAPI: `%materione_var_<pack>_<key>%`, `%materione_var_<pack>_<key>_<player>%`,
    `%materione_gui_open%` and `%materione_gui_last%` (the GUI open now and the one before it); `vars.session.*`
    is the open GUI's `gui.session.*`.
  - `/materione var get|set|list` (permission `materione.var`) and `api.logic().variables()`.
  - Diagnostics `MTR-0063` to `MTR-0065`.

- **GUIs have logic: sessions, click rules, GUI triggers and the `gui.*` actions (logic.md §6, §21).**
  A GUI file can now carry `behavior:` and `flows:` like an item does. A rule on `gui.click` names the
  `layer:` that was clicked (and optionally `click:` and `slot:`), and runs a flow: the topmost showing layer
  with a matching rule takes the click, a rule with no layer answers the clicks no layer claimed, and every
  click is still cancelled. Components say where they are clicked, so a button, a text or image layer, an item
  or the slot wells take clicks without any geometry at play time. The click kinds are `left`, `right`,
  `shift_left`, `shift_right`, `middle`, `double`, `drop`, `ctrl_drop`, `number_key` (with `click.key`) and
  `swap_offhand`. The other triggers are `gui.opening` (a rule can cancel the open), `gui.open`, `gui.close`
  (with a `reason`: `player`, `action`, `replaced` or `quit`), `gui.click_outside` and `gui.tick` (`every:`
  ticks, running only while the GUI is open). Four actions drive GUIs from any flow: `gui.open` (with
  `args`), `gui.close`, `gui.back` and `gui.refresh`. Each open GUI is a per-player **session** that keeps
  its arguments (`gui.args.*`) and session variables (`gui.session.*`); opening another GUI puts the first on
  a back stack, and `gui.back` brings it back as it was. A live reload keeps the session. Every way of opening
  a GUI (the command, the API, the editor's preview, `gui.open`) now goes through one open path;
  `/materione gui open <id> [player] [name=value...]` and `runtime.openGui` take plain-text arguments. Bad
  rules are reported with their step path by the pack's diagnostics and by `gui.validate`, including a
  `layer:` that names no layer and a filter the trigger does not accept. New build checks: listeners are
  adapters (R10), and the 400-line guard now covers the GUI packages.
- **Behavior rules are flows: `if`, `require`, `choose`, `wait`, `stop` and `call` (logic.md §2, §5, §16).**
  A rule's `do:` list can now branch (`if`/`then`/`else`, `choose`), guard (`require` runs steps until
  one fails, then runs its `else` and ends the run, the shape of a paywall), pause (`wait: <ticks>`),
  stop (`stop`, `stop: {cancel: true}`) and reuse named flows (`flows:` beside `behavior:` on an item,
  block or furniture, called with `call: name` or `call: {flow, with: {...}}` and read as `args.*`).
  Conditions can be an expression, a registered predicate, or `all`/`any`/`not`/`at_least`, evaluated
  lazily. A run is a resumable state machine, not a thread: a wait never blocks, a step that needs
  another thread (a console command, a player action) hops there and back in the order written, and a
  run is bounded (1,000 steps, 64 parked runs per player, 16 nested calls). Every problem the compiler
  finds carries the path of the step it is about (`behavior.2.do.0.then.1`), so the studio can point at
  a node; `${root}` names are checked against the trigger's variables (`MTR-0060`, a warning), and an
  unknown flow, a call cycle or a chain of calls deeper than 16 skips the rule with `MTR-0058`. A step
  that guards others never gets weaker by losing a step: a `require` with an unloadable step fails
  every time, and a `choose` with a bad condition is dropped whole. A run that exceeds its budget is
  aborted with `MTR-0059`. `node: {x, y}` on a rule or a step is accepted and kept in the file. Every
  rule that loaded before means the same; two edge cases changed on purpose, listed under Fixed.

- **Expressions can call functions, and there are twenty built-in ones (logic.md §4.2, §15).**
  `contains(text, part)`, `matches(text, pattern)`, `length`, `lower`, `upper`, `trim`,
  `starts_with`, `ends_with`, `equals_ignore_case`, `is_number`, `is_player`, `number`, `round`,
  `floor`, `ceil`, `abs`, `min`, `max`, `random(min, max)` and `format_number` work in every `if:`
  condition and in the templates and values of actions. A call is bound when the rule loads
  against the registry, so an unknown function or a wrong argument count skips that rule with
  `MTR-0022` and a position. Functions never fail on a bad argument: a predicate is `false`, a value
  is `null`. `matches` is a full match, bounded to 256 characters of pattern, 1,024 of text and a
  read budget, so a pattern cannot stall the server. Addons register their own functions through
  `MaterioneAPI.logic().functions()`, called as `example.name(…)`.
- **Ten more built-in actions for player, world and server effects (#212, logic.md §17 "Decisions
  taken in #212").** `broadcast` (to the server, one world, or a permission), `actionbar`, `title`
  (title, subtitle and fade timings), `stop_sound`, `chat` (a line the player says, or a command
  they run with a leading slash), `teleport` (coordinates, optionally another world and facing),
  `give_item` (a Materione item or `minecraft:` material; overflow drops at the feet), `take_item`
  (matches by id or material and optionally by name; all or nothing), and `give_exp` and `take_exp`
  (points or levels; a take fails when there is too little). `sound` gains `scope: player|world|server`.
  Every text parameter takes `${...}` and `%placeholder%`, and each action reports `FAILED` rather
  than going negative. `connect` is not here; it arrives with the transfer provider (#213).
- **Addons can register behavior actions, conditions, triggers and expression functions
  (`MaterioneAPI.logic()`, logic.md §4, api.md §3.11).** The six built-in actions (`run_command`,
  `message`, `sound`, `potion`, `cancel`, `set_var`) are now typed `ActionType`s registered through
  the same calls an addon uses, and the behavior vocabulary the editor reads is version 2: it adds
  triggers (with their filters, variables and whether they can be cancelled), conditions, the flow
  step kinds, palette categories and functions, plus each action's category, thread and
  availability. Existing rules mean the same; a step is now checked when the rule loads, and one
  bad step is skipped with `MTR-0057` instead of failing when a player first triggers it. `cancel:
  false` no longer cancels, and an unknown `run_command` sender or an out-of-range sound, potion
  duration or amplifier is rejected at load.
- **The GUI builder is part of MaterioneAPI (api.md §3.9, §3.10, gui.md §7).** `AuthoringApi.gui()`
  edits a GUI's layers (add, patch, remove, reorder, screen) in one revision-checked, all-or-none
  transaction; `customizeItem` gives a layer its own item; `render` returns the flattened
  background PNG and the compiled layer order for a saved GUI or an unsaved draft; `validate`
  returns exactly the diagnostics the compile would emit, without writing. `guiComponents()`
  registers addon GUI layer kinds the way `mechanics()` registers mechanics. The editor reaches
  the same surface through `gui.get`, `gui.edit`, `gui.customizeItem`, `gui.render` and
  `gui.validate`, gated on the `gui` capability.
- **GUI studio: paint, image, text and item components (gui.md §6).** The studio's text and item
  layers are real renders now, and every component has its tools. Paint layers get a brush and
  eraser (1-8 px, square or round), contiguous fill, an eyedropper that samples what the player
  sees, and a palette with recent colours; strokes are smooth at any zoom and each is one undo
  step. Image layers come from an upload (stored beside the GUI as chosen) or from the Assets
  workspace, scale with nearest neighbour, and reset to natural size. Text layers edit in place on
  the canvas, with a pixel-exact `smallcaps` preview drawn from the same font source the compiler
  ships, an "approximate preview" note for the client's own font, and the compiler's restrictions
  (reserved characters, `default` only as the last run, rows above 5) shown as warnings instead of
  being discovered in game. Item layers snap to container slots only, pick from Materione items and
  vanilla materials with their icons, and **Customize** creates an ordinary item under
  `items/gui/<gui-path>/` and opens its appearance inline, in one authoring transaction.
- **GUI runtime: open, live refresh and preview in game (gui.md §5, §7).** A compiled GUI now opens
  as a real container window with its title and its items, through the same item factory `give`
  uses. `/materione gui open <id> [player]` (permission `materione.gui.open`) opens one for a player.
  When you save a GUI in the editor, every player who has it open sees the change at once: the items
  update in place, and a new title or size re-opens the window with the cursor item kept in hand. A
  GUI that stops compiling closes for its viewers with a note. Every click inside a GUI is cancelled;
  your own inventory keeps working. The studio gets a "Preview in game" button, enabled while the
  player who opened the editor in game is online. A slot that names an item that is not live is
  reported as `MTR-0054` and left empty; a permission refusal is `MTR-0055`.
- **GUI compiler: raster, background glyph and title (gui.md §4).** A GUI now compiles into pack
  output: its visible raster layers flatten bottom to top onto one canvas (the shared vectors
  pin the integer pixel rules), the canvas becomes a background glyph in the GUI font, and the
  title is assembled around it with shift tags and offset fonts. Text runs, slot items and the
  runtime model (`CompiledGui`) come from the same pure function the pack uses. `smallcaps` is the
  first-party title font (#188): original pixel art in `fonts/smallcaps/smallcaps.txt`, read by the
  compiler and the studio alike, with an RGBA sheet and 5 px small capitals under 6 px capitals.
  `default` references the vanilla ASCII texture. A layer that cannot be drawn (a missing texture,
  text the fonts cannot draw) is skipped with `MTR-0052`; a GUI whose background codepoint block is
  used up is quarantined with `MTR-0053`.
- **GUI content type (`guis/`), first slice.** A GUI is an ordered list of layers in a chest of
  one to six rows. The seven built-in layer kinds (`panel`, `slots`, `image`, `paint`, `button`,
  `text`, `item`) are entries in a new `gui-components` registry, the same public path addons use.
  Parsing, the self-description the studio reads, and the New GUI starter (a three-row panel with
  both slot regions) ship now. Rendering to a container screen follows in a later slice. A layer
  that does not parse is skipped alone with `MTR-0052`; the rest of the GUI still parses.
- **`authoring.setFields` can carry binaries.** An optional `assets` list (path and base64 bytes,
  like `assets.put`) is committed in the same transaction as the field edits, under the model
  save-back's rollback: a stale revision or a refused path writes neither.
- `authoring.describe` lists the registered GUI components (`guiComponents`).
- Settings `editor_direct_hint` (`off` by default; `auto` or `always` opt in to the local check), `editor_public_url` (an `https://`
  reverse-proxy front for the listener) and `editor_local_listener` (`false` never opens the port).
- The Server view shows whether the session is on the cloud relay or direct, with a per-browser
  "always use the cloud relay" switch.

### Fixed

- **A rule action's `delay:` now delays.** It was parsed and ignored, so the action ran at once; it now
  parks the rule's flow for that many ticks and the steps after it wait with it. Steps also now run
  in the order written when one of them needs another thread: a `run_command` as the console, which
  used to run a scheduler hop after the steps that followed it, runs first, and `as: player|op`
  commands run in the player's own region.
- `?mode=relay|direct` on the editor link was silently ignored (the address bar was cleared first).
- The editor file watcher no longer depends on the local listener being bound.
- **Content in subfolders goes live.** The pipeline listed each content directory non-recursively,
  so a resource in `items/weapons/sword.yml`, including one the editor created in a folder, was
  never parsed. Discovery is now recursive for every content type, sorted by path, and skips
  dot-directories such as `.materione/`. Resource identity is unchanged (the top-level keys). The
  browser, the file watcher and the boot-time reader follow the same rule, and hot reload picks up
  nested edits. (#191)
- The editor browser lists `.yml` documents only, as the pipeline always required. Its `.yaml`
  files were never loaded, so they no longer appear as resources. (#191)
- **GUI text no longer replaces vanilla text.** A pack with a GUI text layer referenced the GUI's
  ASCII offset fonts from `minecraft:default`, so unstyled text across the game (chat, item names,
  vanilla labels, toasts) rendered through GUI glyphs. Only glyph fonts join the default font now;
  GUI fonts are used through their styled keys. A server pack's `default.json` merges with
  vanilla's on the client, so nothing vanilla needed restoring. (#198)

## [0.1.0] - 2026-10-27

The first public release. Materione is one free, open-source Paper plugin, with a web
editor, that covers the custom-content stack servers usually assemble from several
plugins (ItemsAdder, Oraxen or Nexo-class content, plus glyphs, sounds and paintings).
This entry describes everything the release contains, not a diff.

### Highlights

- **Files are the source of truth.** Content lives as YAML and assets under
  `plugins/Materione/content/packs/`. Boot, `/materione reload` and editor saves all go
  through one pipeline, and an untouched file round-trips byte for byte.
- **Fail-soft.** A broken file or resource is quarantined with a stable `MTR-####`
  diagnostic. The server keeps running.
- **Custom items, blocks, furniture and recipes,** with a behavior engine
  (event, condition, action) and built-in mechanics.
- **Glyphs and emoji, custom sounds and music discs, paintings, and animated text
  effects,** all compiled into one deterministic resource pack that the plugin hosts
  itself.
- **A web editor** for every content type, with live previews, a Minecraft rich-text
  editor, templates, and embedded Blockbench. Open it with `/materione editor`, through
  the hosted relay (the default) or a local listener, end-to-end encrypted and approved
  in game.
- **Paper 1.21.4 and newer,** including the 26.x line.

### Requirements and first steps

- **Server.** Paper 1.21.4 or newer on Java 21. Spigot and CraftBukkit cannot load the
  plugin.
- **Install.** Drop `Materione-0.1.0.jar` into `plugins/` and start the server. A fresh
  install has no content.
- **Resource pack.** The plugin serves the pack itself on port `8090`. Open that port and
  set `delivery_public_host` in `plugins/Materione/settings/settings.yml` to your
  server's public address, then restart. If it stays blank, remote players are sent a
  `localhost` URL and cannot download the pack.
- **Block performance.** Set `disable-noteblock-updates`, `disable-tripwire-updates` and
  `disable-chorus-plant-updates` to `true` in `config/paper-global.yml`.
- **Permissions.** Every node defaults to operators. Grant `materione.editor` (and
  `materione.admin` to approve editor browsers) deliberately.
- **Usage statistics.** The plugin sends anonymous usage data to
  [bStats](https://bstats.org) (plugin id 34981). To opt out, set `enabled: false` in
  `plugins/bStats/config.yml`.
- **Create content.** Run `/materione editor`, approve the browser in game, and create a
  project and your first item. You can also write the pack files by hand and run
  `/materione reload`.

### Core platform and content pipeline

Materione turns the files under `plugins/Materione/content/packs/` into live server state. The files are the source of truth: boot, `/materione reload` and editor saves all run the same pipeline, and a broken file is quarantined instead of stopping the server. The limitations at the end of this section apply to 0.1.0.

#### Pack layout on disk

- **Pack folders.** Each pack is `plugins/Materione/content/packs/<pack-id>/` with a `pack.yml` that carries `id`, `version`, `schema_version` and optional `depends`. The folder name is the pack's namespace.
- **Content folders.** `items/`, `blocks/`, `furnitures/`, `recipes/`, `glyphs/`, `sounds/`, `paintings/`, `effects/` and `templates/` hold `*.yml` files. Each file holds one content type, with one top-level key per resource id.
- **Assets.** `assets/textures/`, `assets/models/`, `assets/fonts/` and `assets/sounds/` sit beside the YAML, so a pack zips and shares as one unit.
- **Id rules.** Namespaces match `[a-z0-9_-]+`, resource ids match `[a-z0-9_./-]+`, and `minecraft` is reserved.
- **Starting point.** A fresh install ships no content. Create the first pack and item in the web editor (`/materione editor`), or write the files by hand.

#### Pipeline and reload

- **One path for every trigger.** Boot, `/materione reload` and editor saves run scope, parse, validate, graph, compile (allocation included), apply and deliver, in that order.
- **Full reload.** `/materione reload` reloads every pack, reports the live item and quarantine counts, and publishes the pack to online players when its bytes change.
- **Targeted saves.** An editor save reloads the touched file; asset and model operations reload their whole pack. The saving player receives the result as a candidate, and publishing is a separate step.
- **Shadow-swap apply.** The new runtime is built in full, diffed against the live one, and swapped in. A failed swap rolls back to the previous state.
- **No-op reloads.** When the pack bytes and the runtime diff are both unchanged, nothing is published and the reload reports no content changes.
- **Pre-apply counts.** Each apply records items, blocks and furniture added, changed and removed; `/materione doctor` shows the last apply.
- **Serialized runs.** Reloads run one at a time.

#### Fail-soft and diagnostics

- **Quarantine per resource.** A YAML syntax error quarantines its file (`MTR-0007`). A broken reference or invalid item component quarantines that resource (`MTR-0010`, naming the first fatal reason). A definition the type cannot read is reported as `MTR-0008` and left out of the runtime.
- **Stable codes.** Diagnostics use `MTR-0001` through `MTR-0051`, defined in `DiagnosticCodes`. Codes are never renumbered.
- **Logged as published.** Every diagnostic reaches the server log: errors at severe, warnings at warning, the rest at info.
- **Doctor.** `/materione doctor` (permission `materione.editor`) reports platform, settings version, storage format, allocation count, live items, pack hash, last apply, staged restarts, delivery URL, registries, quarantine count and diagnostic totals.
- **Degradation.** Only an unsupported server version disables the plugin (`MTR-0001`). Every other startup phase degrades and keeps the server running.

#### Lossless files and determinism

- **Byte-identical round trips.** Loading and saving an untouched YAML file returns the same bytes, including comments, ordering, blank lines and unknown keys. A one-field edit changes one line. The test suite checks every fixture file.
- **Deterministic packs.** The same inputs produce the same `pack.zip` bytes. Golden-file tests pin the sample pack and the sample datapack.

#### Settings, storage and on-disk state

- **`settings/settings.yml`.** Written with defaults on first boot and read at boot. Keys: `delivery_host` (`0.0.0.0`), `delivery_port` (`8090`), `delivery_public_host` (blank), `editor_enabled` (`true`), `editor_host` (`127.0.0.1`), `editor_port` (`8089`), `editor_file_watcher` (`true`), `editor_mode` (`cloud`) and `relay_base_url` (`https://editor.materione.com`).
- **Broken settings.** An unparseable file is kept as `settings.yml.broken-N`, defaults are used, and `MTR-0004` is raised.
- **`storage/` (durable, back it up).** `allocation.bin`, `audit.log`, `revisions/`, `delivery/`, `staged-restart/`, `format.properties`, `editor-identity.json` (the server's editor signing key) and `editor-workstations.json`.
- **`generated/` (disposable).** `pack/pack.zip`, `fingerprints.bin` and `index/placements.jsonl`. These are regenerated or rebuilt by the next reload.
- **Allocation table.** Model ids, glyph codepoints and block states are assigned once, never shift, and stay reserved after removal as tombstones.

#### Commands and permissions

- **Commands.** `/materione version`, `doctor`, `reload`, `give <id> [player] [amount]` (amount is clamped to 1 to 2304), `browser` (player-only content browser), `dev` (world and preview tools) and `editor` (`open`, `local`, `status`, `approve`, `deny`, `revoke`, `stop`).
- **Nodes.** `materione.editor` is required for `doctor` and every `editor` action; approve, deny, revoke and stop also need `materione.admin`. `materione.pipeline` covers reload, `materione.give` covers give and browser, and `materione.dev` covers the dev tools. All default to op.
- **Console.** `give` from the console needs an explicit target player, and `browser` is player-only.

#### Server support and build

- **Floor.** Paper 1.21.4 or newer (D10). Older servers are refused at boot with `MTR-0001`. Paper 26.x passes the version probe and uses the registry seam for paintings and jukebox songs.
- **Registry seam.** On 1.21.6 and newer, paintings and jukebox songs register through Paper's registry events. On 1.21.4 and 1.21.5 they ship in a world datapack.
- **Verification.** CI boots the built jar on a pinned, checksummed Paper 1.21.4 build 232. The 26.x path is exercised only through the local QA probe.
- **Java.** Runtime Java 21. Building needs a Java 21 toolchain and, for the `modern` module, a Java 25 toolchain; Gradle's foojay resolver provisions whichever is missing.

#### Performance budgets

- **Asserted in the build.** `ContentPerfBudgetTest` fails when a full reload takes 10 s or more, a pack build 30 s or more, a no-op decision 100 ms or more, an apply swap 50 ms or more, a single-file reload 1 s or more, or a steady-state item lookup 1 microsecond or more. It runs on the 62-item fixture corpus, not on large installations.

#### Usage statistics

- **bStats.** Anonymous metrics (plugin id 34981) start after boot. Along with bStats' standard server fields, the plugin reports one custom chart, `editor_transport` (`cloud`, `local`, `disabled` or `unknown`). Details are in `docs/architecture/plugin.md` §7.2.
- **Opt-out.** Set `enabled: false` in `plugins/bStats/config.yml`. That switch is global for every plugin that uses bStats. A bStats failure is logged as a warning and never blocks startup.

#### Not yet included

- **Menus, dialogs and HUDs (M6).** The `menus/`, `dialogs/` and `huds/` folders are reserved; nothing reads them yet.
- **Addon JARs.** There is no loader for `plugins/Materione/addons/`. Plugins extend the system through the `MaterioneAPI` Bukkit service.
- **Pack management commands.** There is no `pack enable|disable|import|export`, no `reload <pack>` and no `reload settings`.
- **Delivery backends beyond self-host HTTP.** No S3/R2 backend, proxy-side dedup or obfuscation step.

#### Known limitations

- **One bad identifier stops the whole reload.** A content key or pack folder outside the id rules (for example `Bad Item:` or a folder named `MyPack`) aborts the pipeline run with `MTR-0011` instead of quarantining that resource. At boot the server then starts without pipeline content.
- **`.yaml` files are ignored.** The pipeline loads only `*.yml`. A `.yaml` file appears in the editor, never loads, and nothing is reported.
- **Reserved folders are silent.** `menus/`, `dialogs/` and `huds/` files are parsed but never compiled, with no diagnostic, until M6.
- **Packs without `pack.yml` drop silently.** Their resources are left out of the runtime with one `MTR-0013` error and are not listed as quarantined.
- **Pack identity and dependencies are not enforced.** The folder name is the namespace, the `id` in `pack.yml` is ignored, `depends` is checked nowhere, and `schema_version` has no migration steps.
- **Hand edits need a reload.** A file changed on disk is picked up only by `/materione reload`. The file watcher refreshes open editors, not the runtime.
- **`/materione reload` takes no arguments.** Extra arguments are ignored and trigger a full reload.
- **Settings need a restart.** `settings.yml` is read once at boot. The `debug` key is written to new files and read by nothing.
- **Allocation corruption is not blocked.** If `allocation.bin` cannot be replayed, compilation continues and new records are appended to the damaged file. A scratch check gave a new resource an id already in use. `/materione doctor` reports a rebuild as available, but no rebuild command exists.
- **Editor sessions are not checked per node.** `materione.edit.<pack>` is not implemented. Once a browser session is approved in game, its writes are not checked against per-pack or per-action nodes.
- **Pack delivery needs a public host.** The pack server binds `0.0.0.0:8090` over plain HTTP. With `delivery_public_host` blank, players are sent `http://localhost:8090/...`, which fails for remote players.
- **On 1.21.4 and 1.21.5 only the first world gets the content datapack.** Paintings and jukebox songs depend on that datapack, which is deployed to the first loaded world only.
- **Folia is declared, not tested.** `folia-supported: true` is set, but no CI or harness run uses Folia.
- **`logs/` is unused.** The folder is created at boot and nothing writes to it.

### Custom items, recipes and behavior

Items are YAML definitions that compile to vanilla 1.21.4+ item models and build stacks tagged with a Materione identity, so their behavior survives hoppers, anvils and crafting. Recipes (shaped, shapeless and furnace) register through Bukkit. Behavior runs on an event-condition-action (ECA) engine with six actions and five built-in mechanics. Several surfaces are deliberately partial; see Known limitations.

#### Item definitions

- **Identity.** Each item is a keyed entry in `items/*.yml` with `material` (required, a vanilla item material). Stacks carry a `materione:id` PDC tag.
- **Models.** `texture:` generates a model with parent `model_parent` (default `item/generated`); `model:` references a hand-authored model; with neither, the item renders as its vanilla material.
- **Text.** `display_name` and `lore` accept MiniMessage tags, `&` color codes and glyph tags, and render non-italic by default.
- **Templates.** `template: <id>` inherits fields from a `templates/` resource. Inheritance is single-parent and shallow: a child's `mechanics:` or `behavior:` list replaces the parent's whole list. An unknown template is reported and the item is quarantined.
- **Jukebox.** `jukebox_song:` names a sound that has a `jukebox:` section.
- **Live refresh.** Stacks in a player's own inventory are rebuilt to the current definition on join and on inventory open, close and click events (throttled to once per second per player). Durability and other volatile state survive.
- **Unknown keys** stay in the file and are ignored at runtime.

#### Built-in mechanics (`mechanics:` list)

Each entry is a single-key map, for example `- durability: {max: 500}`.

- **`commands`** (repeatable): `on_right_click` and `on_left_click` take command lists (`%player%` becomes the clicking player's name); `as_player` (default `false`) runs them as console when false.
- **`durability`**: `max` (1 or more). Counts vanilla damage events in stack PDC, cancels vanilla wear, and breaks the item at `max` uses.
- **`soulbound`**: no parameters. Keeps the item out of death drops and returns it on respawn or next join; skipped when `keepInventory` is on.
- **`food`**: `nutrition` (0 to 20), `saturation` (0 to 40), `can_always_eat` (default `false`), and `effects` as a list of `{type, amplifier, duration_ticks}` applied on consume.
- **`backpack`**: `rows` (1 to 6) and `title` (default `Backpack`). Main-hand right-click opens it; contents save when it closes.
- An unknown mechanic or invalid parameters are skipped with `MTR-0027`; the item still loads.

#### Behavior rules (`behavior:`)

- **Rule shape.** `on:` selects the event, `if:` lists conditions (all must hold), `do:` lists actions. Options: `id`, `cooldown` (milliseconds), `charges` (total uses) and `per` (`player` or `global`).
- **Item triggers.** `click:left` and `click:right` (main hand), `break` (the held tool breaks a block), `equip` and `unequip` (hotbar slot change), `drop`, `pickup`, `consume`, `damage`, and `death` (once per dropped stack). The reserved names `inv_click`, `tick`, `menu.click`, `hud.threshold`, `dialog.submit` and `custom` load but never fire.
- **Condition variables.** `player.{name, uuid, health, level, gamemode, sneaking, op, x, y, z, yaw, pitch}`, `location.{x, y, z, world}`, `world.{name, time}`, `item.{id, material, amount, durability_used, durability_max}`, `server.{online, max}`, and `vars.*` (set by `set_var` within one event).
- **Expressions.** Arithmetic `+ - * / %`, comparisons, `&& || !`, `?:`, parentheses, numbers, quoted strings, `true`, `false` and `null`. There are no function calls; division by zero yields null.
- **Actions.** `run_command` (`command`, or `{command, as: console|player}`; runs on the next tick), `message` (`text`; `target: player|actionbar|broadcast`), `sound` (`sound`, `volume`, `pitch`), `potion` (`type`; `duration` in ticks, default 200; `amplifier`, default 0), `cancel` (cancels the triggering event; see limitations), and `set_var` (`name`, `value`; scoped to one event).
- **Universal action keys.** `chance` (0 to 1) is honored. `delay` is accepted but not honored; see limitations.
- **Text.** `${expression}` interpolates values; `%placeholder%` resolves through PlaceholderAPI when it is installed.
- **Order.** Authored rules run first, then mechanic-contributed rules, in declaration order. Every matching rule runs.

#### Recipes (`recipes/*.yml`)

- **`type: shaped`** takes `shape` (rows of up to three characters, where a space is empty), `ingredients` (a map from single characters to item ids) and `result`.
- **`type: shapeless`** takes `ingredients` (a list of item ids) and `result`.
- **`type: furnace`** takes `input`, `result`, `experience` (default 0) and `cookingtime` (ticks, default 200; the key has no underscore).
- **References.** A Materione item ingredient matches only its exact stack; a `minecraft:` id means a vanilla material; a short id resolves in the pack's namespace. A result is always one item.
- **Apply.** Recipes produce no pack output. They register through Bukkit on each apply, and a bad reference quarantines only that recipe.

#### Commands

- **`/materione give <itemId> [player] [amount]`** (permission `materione.give`). Amount is clamped to 1 to 2304; overflow drops at the target's feet.
- **`/materione browser`** (permission `materione.give`, players only). A per-pack paginated grid: left-click puts one item on the cursor, shift-click gives a full stack.
- **`/materione dev stack <itemId>`** (permission `materione.dev`). Prints the stack's `item_model`.

#### Known limitations

- **`delay:` is not honored.** The value is parsed, but the platform's deferred runner ignores it, so actions run on the next tick.
- **`cancel` ignores its value.** `cancel: false` still cancels the triggering event.
- **`set_var` cannot count numerically.** `${...}` stores text, so `"${vars.count + 1}"` yields `1`, then `11`, then `111`. Bare arithmetic is stored as text, and a string ending in an operator character (for example `Hello!`) fails as an expression.
- **Failed conditions spend cooldowns and charges.** Both are consumed before `if:` is checked.
- **Silent drops.** An item without `material`, a recipe without a valid `type` or required keys, a template cycle, or a non-list `behavior:` produces no diagnostic and no content.
- **An unknown `material:` becomes `PAPER`** without a diagnostic.
- **`texture:` silently overrides `model:`** when both are set.
- **`components:` is parsed but not applied** (warning `MTR-0048`), so there are no enchantments, item flags, attributes, unbreakable or custom model data. Declarative model trees (`range_dispatch`, `select`, `condition`) are not built.
- **An unrecognized `as:` value runs as console.** Only `console` and `player` are documented.
- **Reserved events and unknown action types load silently.** Unknown rule keys are ignored, and `on:` details are case-sensitive (`click:Right` never matches).
- **No item actions beyond the six.** There is no give, take, damage, teleport, particle or menu action; use `run_command` for those.
- **Expressions** have no functions, indexing or list operations.
- **Recipes** cover only three kinds: no disable-vanilla setting, no `#tag` ingredients and no result counts.
- **Recipe skips** at apply are logged to the server console only. Recipe-book discovery covers only players online at apply.
- **Auto-refresh** covers only the player's own inventory; items in containers, on the ground or in ender chests update once moved into it. Each scan rewrites every Materione stack.
- **Anvil renames** on an item that sets `display_name` are overwritten on the next scan.
- **Durability** counts vanilla damage only, so the base material must have durability. No durability bar is shown.
- **Equip and unequip** fire only on hotbar slot changes. Click details are left and right only; there is no shift-click.
- **Cooldowns and charges** live in memory and reset on restart; `per` supports only `player` and `global`.
- **Backpack contents** live in the item and are lost with it, and the holder's `getInventory()` throws.

### Custom blocks and furniture

Custom blocks reuse a vanilla block state (note block, tripwire, chorus plant, waxed copper stairs and slabs) or a host block you choose. Furniture is a cluster of display entities. Each placed piece records its definition in the chunk it sits in, so pieces survive restarts, backups and copied worlds without a database.

#### Block techniques

- **`technique: note_block` (default)**: a full solid cube on a note block. Up to 1,099 definitions across all packs on a server.
- **`technique: string`**: a thin plant or decoration on a tripwire host. Up to 126 definitions. Tripwire cannot be waterlogged at the current API floor.
- **`technique: chorus`**: a connecting or transparent block on a chorus plant host (six connection bits). Up to 63 definitions.
- **`technique: technical`** with `host: <block id>`: uses no state slot. The placed block looks like its host. `texture` or `model` shows only on the placement item and in the editor preview.
- **`technique: stairs` and `technique: slab`**: waxed cut copper hosts. Facing, half and type stay vanilla state. Corner stair shapes render as straight stairs.

#### Placing and breaking

- **Placement items**: each block and furniture gets an item with its own id, unless `item:` names an existing Materione item (it must be an item). Other blocks use their host's item form, or paper when the host has none. Tripwire uses string.
- **Placing**: right-click a block face with the item, sneaking or not. Held vanilla blocks placed against a custom block go through the same runtime. Clicking the empty half of a custom slab turns it into a double.
- **Breaking**: survival and adventure players receive the `drops:` items. Creative and spectator players do not. Vanilla's own drop is suppressed. Break speed and tool rules come from the host block.
- **`drops:`**: item ids, meaning Materione items, other placeable blocks or furniture, or `minecraft:` items. Each entry drops once per break, so listing an entry twice drops it twice.
- **`blast_resistant: true`**: explosions leave the block in place. Otherwise an explosion removes it and nothing drops.
- **`move_policy`**: `keep` (default) moves the block with a piston and keeps its identity. `break` removes it through the normal break path, with drops.
- **`behavior:` rules**: fire on `place`, `break` and `interact`. The runtime handles right-clicks on custom blocks, so the host's own use (note tuning and playing) never runs.
- **Pick block**: picking a custom block returns its placement item.
- **Paper flags**: set `disable-noteblock-updates`, `disable-tripwire-updates` and `disable-chorus-plant-updates` to `true` in `config/paper-global.yml`. Until you do, the server logs MTR-0025 at boot and uses slower event-based fallbacks. The plugin reports the gap but does not edit that file.

#### Persistence and recovery

- **Chunk record**: each placed block stores its definition id in its chunk's data. Restarts, world copies and backups keep placed blocks.
- **Placement index**: `generated/index/placements.jsonl` speeds up sweeps. It is disposable and is rebuilt from chunk data on each chunk load and at boot.
- **Mismatch guard**: a block whose state disagrees with its record is ignored and reported as MTR-0024. `/materione dev sweep --fix` rewrites the state from the record.
- **Edits**: changing a model updates placed pieces without editing the world. Blocks follow the pack. Furniture refreshes its model when its chunk loads. Placements of a removed definition stay in the world, flagged as orphans (MTR-0026), and `dev sweep` reports them.
- **Slots**: block state slots are recorded in `storage/allocation.bin`, which is append-only. Back it up with `storage/`.

#### Furniture

- **Parts**: an item display, interaction hitboxes, barrier cells for collision, invisible seat stands, light cells and an optional floating label. Missing entity parts are rebuilt when the chunk loads.
- **Keys**: `texture` or `model`, `display_name`, `rotation` (`0` free, `45`, `90` default, `180`), `hitboxes` (`interaction` or `barrier`), `seats` (offsets), `lights` (level 1 to 15), `storage` (0 to 54 in steps of 9), `label`, `evolution` (`target` and `after` seconds from placement), `item`, `behavior`.
- **Placing**: floor only. Right-click the top face of a block. Barrier cells must be free, otherwise the player sees "Not enough space". The piece snaps to its rotation grid.
- **Clicks**: right-click runs `click` rules first. Then it opens storage if the piece has any, otherwise it seats the player on the first free seat. Attacks do not damage pieces. Sneak-attacking removes the piece and drops its storage and item.
- **Storage**: a chest-style grid, saved when the menu closes. Contents spill out when the piece is removed.
- **Evolution**: after `after` seconds the piece swaps its model, id and stage count. This happens when the piece loads (chunk load or restart), not on a timer.
- **Operators**: commands under `/materione dev` need the `materione.dev` permission.

#### Performance

- **Per event**: each event that touches a custom host (note block, tripwire, chorus plant, stairs, slab or technical host) reads one chunk-data entry. Other blocks do no lookup.
- **Chunk load**: each loaded chunk's Materione keys are scanned once, at load and at boot.
- **Furniture lookups**: clicks, removals and storage saves search nearby entities within 16 blocks, so crowded areas make them slower.

#### Known limitations

- **No hardness, best-tool, chance or silk-touch drops**: `drops:` always drops every listed item. Custom break, place and step sounds and particles are not shipped.
- **Note blocks from the 350th definition on**: their pack variants name the wrong instrument, so the placed state has no matching variant and the model does not render. The instrument table omits guitar.
- **Shaped blocks**: in a pack with a stairs or slab definition, every vanilla waxed copper stair and slab takes that custom look. A second stairs or slab definition with a different model keeps the first model and reports MTR-0020.
- **Technical blocks** look like their host block in the world.
- **Water**: furniture barrier cells replace water, and removing a piece leaves air where the water was.
- **Not yet shipped**: furniture states, connected pieces, wall and roof placement, beds, doors, jukebox furniture, shulker and ghast hitboxes, scale and brightness.
- **Evolution** changes only the model, id and stage. The target's hitboxes, seats, lights and label are not applied.
- **Explosions** destroy non-blast-resistant custom blocks with no drops.
- **Unknown keys** in block and furniture files are ignored silently. A value the parser rejects drops the definition with a generic schema error that does not name the field.
- **Creative barrier breaks**: a creative player can break a barrier cell. Nothing rebuilds it, so the piece loses that collision until it is removed.

### Resource pack, glyphs, sounds, paintings, and text effects

Materione compiles every media asset into one deterministic resource pack, hashes it, and serves it from the plugin's own HTTP listener. Glyphs and emoji, custom sounds and music discs, paintings, and GLSL text effects all compile into that pack and resolve through one text pipeline. Changes to paintings and jukebox songs take effect at the next restart; everything else applies on reload.

#### Pack generation

- **Deterministic output.** The pack is written to `plugins/Materione/generated/pack/pack.zip`. Identical content gives identical bytes, and a reload with no pack change skips apply and delivery.
- **Assets ship as-is.** Files under each pack's `assets/` folder are copied into the pack under that pack's namespace. `.bbmodel` sources are excluded.
- **Custom textures reach the atlas.** Textures outside vanilla's `item/` and `block/` folders (and outside the font, particle, entity, environment, colormap, and painting folders) are registered as single-sprite atlas sources, so models can reference them.
- **Pack format range.** The pack advertises format 46 (the 1.21.4 floor) up to the larger of 88 and the running server's own resource format, in both the legacy and the current `pack.mcmeta` schemas.
- **Text-effect overlays.** Shader overlays exist for client formats 46-62, 63-83, 84-87, and 88. Clients outside 46-88 receive a pack with no shader overlay.
- **Failed compiles keep the last good pack.** A staging failure reports MTR-0011 and leaves the previous archive in place.

#### Delivery

- **Self-hosted HTTP only.** The plugin binds `delivery_host` (default `0.0.0.0`) on `delivery_port` (default `8090`). If that port is busy, it tries up to eight higher ports and publishes the URL with the port it actually bound.
- **Public address.** `delivery_public_host` sets the host in the pack URL. When it is blank and the bind host is `0.0.0.0`, the host falls back to `localhost`, so remote players need it set to a reachable address.
- **Versioned URLs.** Each pack is served at `/pack-<hash12>/pack.zip`. The four most recent versions stay downloadable. The published version is persisted under `plugins/Materione/storage/delivery/`.
- **Join and reload.** Players receive the published pack on join. A reload that changes pack bytes publishes the new version and resends it to every online player. Players may decline; declines are logged as MTR-0015 and the server keeps running.
- **Editor previews.** A save from the web editor stages a candidate pack that only the editing player receives. Publishing promotes that exact hash to everyone.
- **Settings.** `delivery_host`, `delivery_port`, and `delivery_public_host` are the only pack-related settings. There are no `required`, `prompt`, or hosting-backend options.
- **Status.** `/materione doctor` prints the delivery URL and each player's pack acceptance.

#### Glyphs and fonts

- **Four glyph shapes.** `texture` is one bitmap. `rows` and `columns` make a sheet, read row by row. `frames` makes an animation with one codepoint per frame. `reference` plus `index` makes an alias that borrows another glyph's bitmaps and allocates nothing.
- **Durable codepoints.** Codepoints come from an allocation table that starts at U+A410 and never writes back into YAML. Retired codepoints are not reused. The usable range holds about 15,600 codepoints; exhaustion quarantines the glyph (MTR-0045).
- **Font wiring.** Glyphs without `font:` go into `<namespace>:glyphs`, which the default font references. Shift characters live in one shared font, so `<shift:N>` works in every generated font.
- **Keys.** `texture`, `font`, `ascent`, `height`, `rows`, `columns`, `frames`, `reference`, `index`, `placeholders`, `permission`, `emoji`, `tab_complete`, `shadow_color`. Glyphs render white unless the tag says `colorable`.
- **Shift tags.** `<shift:N>` moves text by exactly N pixels, up to 65,536 in either direction.

#### Chat, signs, books, and item text

- **Authored text** (item names, lore, painting titles and authors) accepts a closed MiniMessage subset: colors, decorations, gradients, rainbow, transition, reset, and font, plus Materione tags. Click, hover, insertion, selector, NBT, and translation tags are not registered.
- **Player-typed text** (chat, signs, books, anvil renames) accepts only Materione markers: `<glyph:id>` or `<g:id>`, `<shift:N>`, `<effect:pack:id>`, and emoji placeholders.
- **Emoji mode.** Set `emoji: true` and list `placeholders:` such as `":heart:"` or `"<3"`. `permission` gates each glyph in chat. `tab_complete: true` adds its placeholders to chat completion at join.
- **Pack acceptance.** Markers in chat, signs, books, and anvil renames stay literal until the player's client reports the pack loaded.

#### Text effects

- **Four kinds.** `rainbow`, `wave`, `shake`, and `pulse`, with `speed` (default 3.0), `amplitude` (default 1.0), and `colors` (up to 16 `#RRGGBB` stops, used by rainbow).
- **Use.** Wrap text as `<effect:pack:id>...</effect>` (alias `<e:...>`). Spans do not nest in player-typed text.
- **Capacity.** Each effect takes one of 254 signal colors permanently. Deleting an effect does not release its color automatically; exhaustion reports MTR-0047.
- **Check in game.** `/materione dev effect <pack>:<id> <text>` needs the `materione.dev` permission.

#### Sounds and music discs

- **Definitions.** Each `sounds/*.yml` file defines one event. Sources are `.ogg` files under `assets/sounds/`. Keys: `sounds`, `subtitle`, `volume`, `pitch`, `category`, `stream`, `weight`, `preload`, `attenuation_distance`, `replace`, `replace_vanilla`, `jukebox`.
- **Vanilla overrides.** `replace_vanilla: <event>` replaces that vanilla sound outright. The event is forced to replace, so the client does not merge it into vanilla's pool.
- **Music discs.** A sound with a `jukebox:` section (`description`, `duration`, `comparator_output`, `range`) becomes a jukebox song. An item with `jukebox_song:` plays it. The disc stays silent until the song is registered at boot.
- **Check in game.** `/materione dev sound <pack>:<id>` plays the event at the sender.

#### Paintings

- **Definitions.** `paintings/*.yml` with `texture` (required), `width` and `height` (1 to 16 blocks, default 1), `author` (default `Unknown`), `title` (default: the id; rich text allowed), and `placeable` (joins vanilla's random placement pool).
- **Exact texture size.** The PNG must be exactly 16 pixels per block on each side (MTR-0041).
- **Registration.** On Paper 1.21.6 and newer, variants register through Paper's registry events and nothing is written to the world. On 1.21.4 and 1.21.5 they ship in `materione-content.zip` in the world's `datapacks/` folder. Both paths are restart-required.
- **Check in game.** `/materione dev painting <pack>:<id>` places one variant on the wall you face.

#### Not yet included

- Obfuscation, PackSquash, and pack signing.
- External pack merge (`external_packs/`), optional extra packs, and pack layering.
- Hosting backends other than self-hosted HTTP, such as S3 or R2.
- Proxy pack deduplication and a pre-join send.
- Bedrock pack conversion.
- Animated glyph frame cycling in HUDs (M6) and custom particles (M7).

#### Known limitations

- **Sheet glyphs show only their first cell in text.** Use a `reference` glyph with `index:` to show the other cells.
- **Animated glyphs show frame 1 in text** until frame cycling arrives with M6.
- **Pack-qualified tags resolve only in authored text.** `<glyph:pack:id>` works in item names and lore but stays literal in chat, signs, and books, which accept bare ids only.
- **Anvil renames skip glyph permissions.** Any glyph resolves in an anvil rename regardless of its `permission`.
- **Authored text skips pack acceptance.** Item-name glyphs show the missing-glyph box to players who do not have the pack.
- **Emoji tab completion updates at join.** Emoji added by a reload appear for a player only after that player rejoins.
- **Placeable paintings do not join the vanilla pool on 1.21.6 and newer.** Confirmed by code reading, not yet reproduced in game.
- **Every asset is public.** Each file under `assets/` except `.bbmodel` can be downloaded by anyone with the pack URL. Nothing is obfuscated.
- **The pack listener is plain HTTP.** It has no authentication and no rate limit, and it listens on all interfaces by default.
- **A restart publishes unpublished editor saves.** The first compile after each boot always counts as a change and publishes, so a web-editor save that was never published reaches joining players after a restart.
- **Text effects animate only on clients with pack formats 46-88.** Other clients get a pack without the shader overlay, and the compile warns (MTR-0044).
- **Sound sources are not format-checked.** A non-OGG file passes validation and fails only in the client.
- **The pack description is always "Materione".** `pack.yml` cannot set it.

### Web editor: authoring content

The browser editor (Svelte 5, `webui/`) edits content through the same document operations the server uses. Each studio is generated from the content type's own schema, so the form follows the plugin's definitions. A save sends one revision-checked transaction containing only the changed fields, and fields a studio cannot draw are listed in its footer instead of being rewritten.

#### Content studios

- **Items** - a display card (rich-text name and lore, texture and model slots, a 32 px inventory preview, an enlarged view and a tooltip approximation) plus modules: base material, model style, jukebox song, abilities, and a "When… do…" rules module. Modules come from a searchable picker that offers only mechanics this server registers.
- **Blocks** - the same display + modules layout, with modules for shape (full block, slab, stairs, thin plant, directional plant, custom host), drops, explosion resistance, piston behaviour, placed-by-item, and rules.
- **Furniture** - the same layout, with modules for floating label, rotation snapping (free, 45°, 90°, 180°), hitboxes, seats, light sources, storage (9 to 54 slots), evolution ("Grows into…"), placed-by-item, and rules.
- **Recipes** - kind (shaped, shapeless, furnace), result item, a 3×3 crafting grid for shape and ingredients, and furnace input, experience and cooking time.
- **Glyphs** - basic, sprite sheet (rows and columns), animated (frames) and reference glyphs. The preview draws the texture at its declared height on a checkerboard and shows the codepoint, which the server allocates on save.
- **Sounds** - one event per file: a list of .ogg sources that can each be uploaded or replaced (8 MiB limit), an inline player for the first source, volume, pitch, subtitle and a category dropdown.
- **Paintings** - texture, width and height in blocks (the preview shows the true aspect ratio and pixel size), author, title as rich text, and a placeable flag.
- **Text effects** - rainbow, wave, shake or pulse, with speed, amplitude and rainbow colours, edited through the generic form. Animation can only be checked in game.

#### Creation and templates

- **New dialog** - a name, then Start from: Blank (curated scaffold), A template (searchable cards showing what each template sets and how many resources use it), or An existing one (a lossless copy under the new name).
- **Templates tab** - items and blocks can be based on templates. The tab creates a template for either type ("Used for"), opens it in that type's own studio, and shows which resources use it.
- **Based on** - items and blocks show a bar to change the parent, open it, or detach and keep the values. Inherited fields show "Inherited from"; overrides show "Overrides" with Reset to inherited. Inherited modules appear as dashed cards with Override here.
- **Save as template…** - from an item or block studio or the catalog menu, pick the fields to share; the new template opens in its own studio.

#### Rich text

- **In-place editing** - item and block names, lore, furniture labels, and painting titles and authors edit as Minecraft text, not as code. Obfuscated text flickers while editing and scrambles in previews; both respect reduced motion.
- **Formatting** - bold, italic, underline, strikethrough, obfuscated, the 16 named colours or a custom hex, gradients of 2 to 8 stops, glyph insertion from the pack's glyphs, and clear formatting. Shortcuts: Ctrl+B/I/U, Ctrl+Shift+X, Ctrl+Shift+K, and Ctrl+\ to clear.
- **Legacy codes and pasting** - typed or pasted `&` codes become formatting. Pasted HTML is ignored. Tags the editor does not model (`<shift>`, `<rainbow>`, click tags) are kept as chips and written back unchanged.
- **Font** - previews and the editor use Minecraftia (CC BY-SA 3.0), bundled unmodified.

#### Models and Blockbench

- **Edit in Blockbench** - an item or block model opens the pinned, unmodified Blockbench 5.1.6 build as a workbench over that entry. The entry's .bbmodel is reopened, or a starter Java model is created with its texture attached. It requires a live connection.
- **Save & apply** - writes the Java model JSON, its textures, the optional .bbmodel source, the model field and a cached preview thumbnail in one transaction. The save is refused if the entry changed while the workbench was open.
- **Import .bbmodel** - the standalone Blockbench tab under Files imports an external project and saves it as assets only, as a new item, or wired onto an existing item or block.
- **Bridge** - a script injected into the Blockbench frame exchanges messages with the editor over postMessage and exports the Java block/item model.

#### Textures, assets and previews

- **Pixel editor** - pencil, eraser, fill, pick colour, line, rectangle (optionally filled), crop with aspect locks, vertical mirror, zoom and pan, pixel grid, PNG import and export, canvas resize to 1 to 1024 px, and 40 steps of undo. Opens from a texture slot as Draw or Edit.
- **Assets workspace** - textures, models and sounds, with search and a kind filter. Selecting one lists every user and field. Replace everywhere retargets all users in one previewed bulk change; Give some users a copy uploads the copy first, then retargets the chosen users.
- **Uploads** - texture and model files up to 2 MiB; audio up to 8 MiB. A missing texture gets a repair panel with Draw it now and Choose another texture.
- **Live previews** - items, blocks and furniture with a model show an inventory-style render drawn in the browser. Other entries show their texture or a cached model thumbnail. Items without a custom visual show the vanilla icon for their material.
- **Bulk changes** - mark rows by dragging, with Space or Ctrl/Cmd+A, then Edit N marked…: pick a field, preview, and apply to every marked document together or not at all. Make variants… creates one resource per line ("Name" or "Name = value"), optionally with a recipe each. Create recipe builds a recipe whose result is the item.
- **Inline diagnostics** - field issues appear under the field with their code. Problems entries that name a resource open the studio at that field. A footer lists fields that only Advanced Files can edit.
- **Spatial editor** - seats, hitboxes and lights are dragged or nudged with arrow keys (5 cm, or 25 cm with Shift) on front and top views.

#### Not yet included

- Menus, dialogs and HUDs (planned for a later release). A disabled "GUIs" tab marks where they will appear.
- Component modules such as attack damage, glint and tint. The components block stays under Advanced and warns instead of applying.
- A model overlay in the spatial editor, and a light theme.

#### Known limitations

- **Recipe studio is shaped-first.** The 3×3 grid appears for every kind. Editing the grid on a shapeless recipe overwrites its ingredient list with a shaped map, so the recipe stops compiling. Furnace recipes show an empty grid, and recipes have no result preview.
- **Painting textures need a manual path.** A new "Draw" proposes paintings/<id>, and picker uploads land at assets/textures/<file>, but painting references resolve under textures/painting/. Until fixed, upload the PNG to assets/textures/painting/ from Files and reference it as painting/<name>.
- **JPEG textures do not work.** The picker accepts .jpg and .jpeg, but the reference drops the extension, so the studio reports the texture as missing. Use PNG.
- **Clearing a number field saves 0**, clamped to the declared range. Clearing a sound's volume silences it.
- **Sound jukebox section is Advanced-only.** Edit its description, duration and comparator output in Files; the item's jukebox song field points at the sound.
- **Templates for items and blocks only.** The editor has no template control for furniture, glyphs, sounds, paintings or text effects.
- **Previews are approximations.** The model view is a fixed orthographic GUI render with no camera. Vanilla textures show as grey checkers. Only cube, cross, slab, stair and flat item shapes draw live; other models fall back to the cached thumbnail.
- **Text is approximate.** The tooltip uses a Minecraft-style look-alike font. Shader effects (dotted underline), obfuscation and text widths need an in-game check. The glyph preview shows frame 1 only.
- **Text effects have no in-browser preview.**
- **Model save-back exports only the Java block/item format.** The item workbench cannot import another .bbmodel; use the Files tab. Model editing needs a live connection.
- **Pixel editor is single-layer** and has no copy or paste of selections.
- **Paintings and jukebox songs apply at restart.** The editor shows this as the MTR-0028 diagnostic in Problems, not as a banner beside the studio.
- **Vanilla icons need internet access** (jsDelivr). Offline editors show placeholders.

### Web editor: shell and workflow

The web editor is a workbench in the browser: a navigation rail, one full-area view at a time, and an optional Activity panel. A save writes the server's files and requests a reload. The browser keeps only unsaved drafts, and only in the tab's memory.

#### Navigation and layout

- **Rail**: an Authoring group (Start, Content, Assets, Files) and a Support group (Problems, Activity, Server). Labels collapse to icons, Problems and Activity show error counts, and Content opens first. Visited views stay mounted, so switching away does not reset an open studio.
- **Command palette (Ctrl/Cmd+K)**: go to a view, start a new resource of any enabled type, open a resource or asset of the active project, or jump to a field of the open resource. Shows up to 12 matches and has no visible button.
- **View Demo** (cloud landing page): the same editor against a recorded snapshot in the tab. Nothing is saved, and a reload starts over.

#### Content catalog

- **Type tabs**: one per content type the server registers (items, blocks, furniture, recipes, glyphs, sounds, paintings, text effects). Templates appears when a type can use one. GUIs shows as a disabled "soon" tab.
- **Rows**: one row per resource, with its name, material or summary, health, and a thumbnail when one exists. Resources that share a file each get a row. Compact grid is the default, with a dense list available; the choice is per type and remembered in this browser.
- **Search and folders**: search is case-insensitive and covers the whole type tab. It matches IDs, file paths, names and materials, and shows each match's folder. Folders can be created, renamed, moved and deleted, with breadcrumbs, Back and Up.
- **Keyboard**: arrows, Home and End move; Enter or double-click opens; F2 renames; Delete removes; Space marks; Ctrl/Cmd+A marks everything shown; typing jumps to a name; Backspace goes up a folder.
- **Context menu and bulk changes**: right-click offers open, rename, duplicate, make variants, create recipe (items), mark, move, reveal in Files, and delete. Marked rows can take one field change (or a removal), previewed before it applies to all of them.
- **New**: enter a name, then start from a blank scaffold, a template, or a copy of an existing resource. The ID is derived from the name.

#### Files and assets

- **Files**: the pack tree, with a filter. Documents open as forms, with raw YAML under Advanced. Switching between form and YAML requires Save & apply or a discard first.
- **Tabs and right-click**: open documents, asset previews, settings and the Blockbench workbench share one tab strip; unsaved tabs show a dot and ask before closing. Right-click offers New Item, Block, Furniture or Recipe scaffolds in a folder, Upload here for asset folders, and Open, Rename / Move and Delete for files.
- **Assets**: textures, models and sounds of the active project, with search and a kind filter. Selecting one lists every user (Used by). Replace everywhere and Give some users a copy are both previewed; the retarget applies all or nothing.

#### Projects and publishing

- **Projects**: the header lists the server's projects. New project asks for an ID of 2 to 32 characters (a-z, 0-9, _ and -).
- **Publish pack**: the header shows Not published, Candidate available or Published, with short SHA-256 hashes. Publish releases exactly the candidate shown; if a newer candidate has replaced it, the publish is refused.
- **Save & apply** (also Ctrl/Cmd+S): form saves send only changed fields, in one revision-checked write per document; unchanged documents are not written. Success means the files were saved and a reload was requested. The runtime result arrives in Activity as the latest server-wide reload.
- **Server view**: server version, protocol and listener state; full reload or reload of one project; settings.yml as raw YAML with a validated save and a restart note; disconnect.

#### Saving, drafts and conflicts

- **Drafts**: unsaved edits for up to 32 documents stay in tab memory across views and survive a dropped connection. They are not stored in browser storage, so a reload or closed tab discards them, and the browser warns before either.
- **Changed on disk**: a hand edit or git pull refreshes clean open tabs by itself. Tabs with unsaved edits keep them and show a changed-on-disk banner with discard and reload.
- **Conflicts**: a save based on an out-of-date file is refused and the draft is kept, never written over the newer file. Resolving it means discarding the draft and reloading, after a confirmation.
- **Reconnect**: drafts stay and a banner shows. Reconnecting to the same server re-reads the files, keeps non-overlapping pending fields as pending, and blocks overlapping ones. A different server is refused. A save whose outcome is unknown is never replayed; Reconcile server files checks it against the files.

#### Problems, Activity and audit

- **Problems**: a live feed of diagnostics (up to 200), filterable to errors or warnings. A file location opens that file in Files at the reported line and column. Fix opens the studio on the named field.
- **Start**: lists up to six errors or warnings that name a resource, your unsaved drafts, the types you can create, and the abilities and rule events this server offers.
- **Activity**: a log of saves, reloads and errors (up to 200 entries). It is hidden until opened; Clear or a disconnect empties it.
- **Audit trail**: the Server view lists the last 100 server audit entries (time, operation, target), filterable by operation, target or actor.

#### Look, motion and accessibility

- **Identity**: dark only. Navy surfaces, an orange accent, Inter for the interface, Minecraftia only in game-style text previews, and one icon set (Lucide).
- **Focus and names**: a visible 2 px focus ring; icon-only buttons carry names; status messages use live regions.
- **Reduced motion**: the operating system's reduced-motion setting turns off every transition and loop. Otherwise motion is short (120 to 320 ms) fades, dialog scaling and row moves; lists over 200 rows do not animate.
- **Shortcuts and browsers**: Ctrl/Cmd+K (palette), Ctrl/Cmd+S (save), Escape (cancel a dialog, or close a clean studio), Ctrl/Cmd+Z (undo in the pixel and rich-text editors). Supported: Chrome 133+, Safari 17+, Firefox 129+, over HTTPS or on localhost.

#### Not yet included

- A light theme (not designed yet).
- Server-side paging or filtering of resource lists for large projects (planned with relay mode).
- A "newer editor available" hint when a cached editor is older than the plugin.
- GUI content types (menus, dialogs, HUDs), the GUIs tab, planned for M6.

#### Known limitations

- **Dark theme only**, with no switch to the system theme.
- **Lists do not announce keyboard moves**: Content and Assets rows are not focusable and do not use aria-activedescendant, so screen readers may not follow arrow-key selection.
- **Dialogs and menus**: dialogs do not trap Tab or return focus; the right-click menu closes on click or blur only, not Escape, and cannot be opened from the keyboard.
- **Disconnected actions fail raw**: while disconnected, Content's create, rename, move, duplicate and delete, and the header's New project, stay enabled and show raw browser error text. Save, Reload and studio controls check the connection; these do not.
- **No request timeout**: a stalled but open connection leaves a save at "Saving..." until the connection is closed.
- **No browser feature check**: an unsupported browser fails the handshake with the raw WebCrypto error. The browser test suite runs in Chromium only.
- **Project switch**: switching projects does not prompt about unsaved Files drafts in the project you leave. Start lists unsaved changes for the active project only.
- **Undo** exists only in the rich-text and pixel editors and for reset-to-inherited. Other form edits can only be discarded before saving.
- **Delete** uses the browser's confirm dialog. There is no trash, no restore and no revision history browser.
- **Files** opens only PNG and JPEG assets on click (sounds and models do nothing), and its New menu covers items, blocks, furniture and recipes only.
- **Projects** cannot be renamed or deleted in the UI. Duplicate and Make variants apply only to single-resource documents, and bulk changes are capped at 50 documents.
- **Large projects** load in full into the browser; search and sorting run on the client.
- **Vanilla item icons** load from jsDelivr at runtime and show a placeholder when offline.
- **Memory only**: Activity, Problems and drafts are lost on reload. The audit trail loads when the Server view first opens; use refresh for newer entries.

### Editor connectivity, security and the cloud

The web editor reaches your server in one of two ways. The default is the **cloud relay**: `/materione editor` prints a link to the hosted editor at `https://editor.materione.com`, and the server exchanges encrypted messages with it over outbound HTTPS, so no inbound port is opened for the editor. The **local listener** is the alternative: an embedded web server on your machine, bound to loopback by default, that serves the same editor from the plugin jar. Both transports carry the same end-to-end encrypted protocol, and every browser must be approved in game before it can edit.

#### Opening the editor

- **`/materione editor`** opens a session in the configured mode (cloud, unless `editor_mode: local`) and prints a clickable link. Needs `materione.editor`, which operators have by default.
- **`/materione editor local`** opens the local listener regardless of mode. Needs `materione.editor`.
- **Approval prompt** goes to the console and to every online player with `materione.admin`: `[Approve]`, `[Approve & trust this browser]`, `[Deny]`. It expires after 120 seconds. The commands are `/materione editor approve <nonce> [trust]` and `/materione editor deny <nonce>`.
- **Other subcommands**: `status` shows transport state and needs `materione.editor`. `revoke` closes every session; `revoke <prefix>` or `revoke workstations` forgets trusted browsers; `stop` shuts the transport down. Revoke and stop need `materione.admin`.
- **Link lifetime**: a cloud link must be opened within one hour. Each link serves one browser connection; run `/materione editor` again to reconnect. A cloud session ends 12 hours after it was created, even while in use.
- **Fallback**: if the relay cannot be reached, `/materione editor` uses the local listener when it is running and reports `MTR-0050`.

#### Configuration

Settings live in `plugins/Materione/settings/settings.yml`. Editor keys are read at startup, so restart after changing them.

| Key | Default | Meaning |
|---|---|---|
| `editor_enabled` | `true` | Master switch for both transports. |
| `editor_mode` | `cloud` | `local` makes bare `/materione editor` use the listener; any other value means cloud. |
| `relay_base_url` | `https://editor.materione.com` | Relay origin for the API and the editor page. Point it at a self-hosted relay to change it. |
| `editor_host` | `127.0.0.1` | Listener bind address. Any non-loopback address logs `MTR-0036`. |
| `editor_port` | `8089` | Listener port. If busy, the next eight ports are tried. |
| `editor_file_watcher` | `true` | Streams hand edits on disk into open editors. |
| `editor_public_host` | empty | Address the listener advertises to the cloud editor for the same-machine shortcut. |

#### Transports

- **Cloud relay**: the server long-polls a stateless Cloudflare Worker backed by a D1 database. The same host serves the editor page. Session blobs and messages are encrypted before they leave the server.
- **Local listener**: serves the editor from the jar on `editor_host:editor_port`. While it runs, the cloud editor tries it first using the address carried in the session. By default that address is `127.0.0.1`, so the shortcut only helps a browser on the server machine.
- **Browsers**: Chrome or Edge 133 or newer, Firefox 129 or newer, Safari 17 or newer.

#### Security

- **Capability links**: the part after `#` is a random 256-bit wrapping key. Browsers do not send fragments to servers, so the relay never receives it. The code before it identifies the encrypted blob and is useless without the key.
- **Encryption and signatures**: after the handshake, every message is encrypted with AES-256-GCM, signed with Ed25519, and carries a sequence number that rejects replays, gaps and reordering. Keys are agreed with ECDH P-256 and derived with HKDF-SHA256.
- **Approval is authorization**: an approved browser can edit content, write settings, reload and publish packs. Approve only browsers you would trust with those rights.
- **Server identity**: the server keeps an Ed25519 identity in `plugins/Materione/storage/editor-identity.json`. Keep that file private. A browser that reconnects to a different server is refused, and its drafts are kept.
- **Remote access**: browsers run the editor's crypto only on `localhost` or HTTPS, so access from other machines needs a TLS reverse proxy. No setup guide exists yet.

#### Privacy

- **Local mode** sends no editing traffic beyond your own machine.
- **Stored by the relay**: encrypted session blobs (one hour), channel records with hashed tokens (up to 12 hours), and encrypted messages (up to about six hours, or until the next hourly cleanup after the channel closes).
- **Visible to the relay operator**: the handshake is not encrypted. It carries the session ID, public keys, a nonce, and a browser label (the user-agent text after its last parenthesis, up to 40 characters). The relay also sees client IP addresses, timing and message sizes. Request logs can include URL paths and query strings, which contain store codes and channel IDs. These are capabilities, not keys.
- **Never sent to the cloud**: the wrapping key and the server's private keys.
- **Log warning**: the `MATERIONE-EDITOR <url>` line in the server log contains the full link, key included. Treat `logs/latest.log` as sensitive while a session is open.
- **Browser**: vanilla item icons load from `cdn.jsdelivr.net`. The session link is removed from the address bar once it loads, and drafts stay in browser memory.

#### Not yet included

- Chunked asset uploads through the payload store, which would let large assets travel through the relay.
- Per-permission checks inside editor sessions, including a `materione.edit.<pack>` node.

#### Known limitations

- **Shared relay capacity**: the shared free relay has global caps of 20 live channels, 2 GB of stored blobs, and daily upload and write limits. Rate limits apply per IP. Channel creation and blob upload need no account, so anyone can reach these caps. Cloud sessions then fail over to the local listener or report an error.
- **Asset size in cloud mode**: each message must fit within 1 MiB after encryption, so one asset upload is limited to roughly 575 KiB. Larger uploads fail, and an oversized message can end the cloud session. Local mode accepts assets up to 2 MiB (8 MiB for `.ogg` sounds).
- **No automatic reconnect**: a transport error ends a cloud session. Run `/materione editor` again.
- **Trust this browser does not persist**: the editor creates a new key for each connection, so the approval prompt returns every time.
- **Stop does not close cloud sessions**: after `/materione editor stop`, cloud sessions can still be opened until the server restarts.
- **Self-hosting needs edits**: `cloud/editor-worker/wrangler.jsonc` contains the project's D1 database ID and route, which must be replaced for another account.
- **File watcher depends on the listener**: `editor_file_watcher` only starts when the local listener bound successfully, so a cloud-only server loses the external-edit feed if the listener fails to bind.

### Migration, integrations and compatibility

v0.1.0 ships no migration importers and one third-party integration: a reflective PlaceholderAPI hook for action text. The platform floor is Paper 1.21.4. Folia support is declared but unverified, and the 26.x line is verified locally rather than in CI. Check both on your own server before relying on them.

#### Importers

- **No importers ship in 0.1.0.** The `importers` module is an empty skeleton and is not on the plugin's classpath. No `/materione` subcommand imports anything.
- **Planned for M7.** ItemsAdder first, then Oraxen, then Nexo. Converters are designed to write the native pack layout (architecture section 7.2), so converted content would be handled like native content.
- **Manual move today.** Re-author content under `plugins/Materione/content/packs/<id>/` with a `pack.yml` and the typed content directories. Only those directories are read, so an incumbent's `configs/` folder is ignored.
- **Not an importer.** The editor's `.bbmodel` import loads a Blockbench project into the embedded editor. It does not convert incumbent content.

#### Integrations

- **PlaceholderAPI (soft hook).** Resolved by reflection, so Materione has no hard dependency on it. It expands placeholders in action text such as commands, messages and sounds. Without PlaceholderAPI, the `%` tokens pass through unchanged. No automated test covers the hook.
- **Geyser and ViaVersion.** Presence is detected and shown in `/materione doctor`. Neither changes behavior.
- **Folia.** Detected from server classes. See Compatibility.
- **Bundled libraries.** team.unnamed creative (the resource-pack emitter, MIT), its gson, and the editor's Undertow listener are shaded and relocated under `materione.libs.*`.
- **Not in 0.1.0.** ModelEngine, MythicMobs and MythicCrucible, MMOItems, Vault and economy, BlockLocker and other protection plugins, and anti-cheat bridges. No code exists for any of them; all are planned for M7.

#### Compatibility

| Platform or component | 0.1.0 status |
|---|---|
| Paper 1.21.0 to 1.21.3 | Refused. The plugin disables itself at boot (MTR-0001). |
| Paper 1.21.4 (build 232) | Supported. The only server version CI boots. |
| Paper 1.21.5 | Accepted by the probe. Paintings and songs use the world-datapack path. Not in CI. |
| Paper 1.21.6 to 1.21.11 | Accepted by the probe. Paintings and songs should use the registry-event path, detected at runtime. Not in CI. |
| Paper 26.1.x | Built against paper-api 26.1.2. Exercised in-game on 26.1.2 by the local QA suite only, not CI. |
| Paper 26.2 | Listed in the pack-format table (format 88). No server test found. |
| Folia | Declared (`folia-supported: true`). Scheduling uses Paper's region, entity and async schedulers. No Folia boot test exists. |
| Spigot, CraftBukkit | Cannot load the jar. It contains only `paper-plugin.yml`, not `plugin.yml`. |
| Other Paper forks | Not tested. |
| Java | 21 for plugin bytecode and toolchain. The 26.x seam module builds with a JVM 25 toolchain, since Paper 26.x needs Java 25. |
| Resource-pack clients | Pack declares formats 46 to 88 (1.21.4 through 26.2). Text-effect shaders are version-matched for formats 46-62, 63-83, 84-87 and 88. Other formats get a shader-free pack. |
| Geyser and Bedrock | No Bedrock behavior. Bedrock conversion is planned for M8. |
| ViaVersion | Detected and reported only. |

#### Known limitations

- **No migration.** No ItemsAdder, Oraxen or Nexo converter ships. Incumbent YAML is not read as Materione content.
- **Folia unverified.** The flag is declared, but no Folia boot test exists. Test on a Folia server before relying on it.
- **CI covers one server.** Paper 1.21.4 build 232 is the only server version CI boots. 26.x behavior is checked only by the local probe and QA suite.
- **PlaceholderAPI is narrow and untested.** It expands placeholders in action text only. The plugin declares no dependency on it, and no test covers it.
- **Older clients are not covered.** The pack's range starts at format 46 (1.21.4). Clients on older formats fall outside it, whatever ViaVersion does.
- **No Bedrock support.** Geyser is detected, not supported.
- **No protection, mob, economy or anti-cheat hooks.** All are planned for M7.
- **HUD and menu folders are reserved.** `menus/`, `dialogs/` and `huds/` are discovered by the pack layout, but nothing in the runtime reads them until M6.

### For developers: public API, build, and tooling

Materione is a Gradle multi-module Java 21 project: a Paper plugin, an `api` module that is the only public surface for other plugins (it depends on no internal module), a headless-Paper test harness, and an embedded web editor built with Node. Nothing is published to a Maven repository in 0.1.0; the release artifact is the shaded plugin jar, which contains the `api` classes.

#### Public API

- **Entry point.** `MaterioneAPI` is registered with Bukkit's ServicesManager during startup. Addons get it with `getServer().getServicesManager().load(MaterioneAPI.class)`.
- **Sub-APIs.** `authoring()` (28 operations on canonical pack files), `assets()`, `pipeline()` (reload, apply report, quarantine), `delivery()`, `runtime()` (catalog queries and world operations), `admin()` (doctor report, settings, audit, editor sessions), plus `registries()`, `diagnostics()`, `platform()`, `scheduling()` and `mechanics()`.
- **Actors and results.** Most mutating calls take an `ActorContext` (player, console, editor session, addon or MCP) and return `ApiResult<T>`. Domain errors come back as `MTR-####` diagnostics instead of exceptions.
- **Addon mechanics.** `api.mechanics().register(owner, id, factory)` opens a bounded window for a namespaced `Mechanic` factory that can contribute ECA rules, native listeners and item modifiers. The walkthrough is in `docs/architecture/mechanics.md`; an API-only example is compiled by `MechanicExtensionContractTest`.
- **Events and diagnostics.** Subscriptions exist for reloads (`pipeline().subscribeReloads`), document changes (`authoring().subscribeChanges`) and diagnostics (`diagnostics().subscribe`). Addons can publish diagnostics through the same bus.
- **Platform and scheduling.** `platform()` describes the Minecraft version, Folia, Geyser and ViaVersion presence, and `PlatformCapability` flags. `scheduling()` is the thread-hop gateway (region, entity, async and global executors).
- **Content SPI.** `ContentType`, `PackEmitter` and `Allocations` live in `dev.materione.api.content`, but no public call registers a new content type (see Known limitations).

#### Building from source

- **Requirements.** JDK 21 (Gradle's foojay resolver provisions Temurin if none is found). The Gradle 9.7.1 wrapper is committed. Node 22.17.0 and the editor's npm packages are provisioned by Gradle for `:webui`.
- **Build and unit tests.** `./gradlew build` runs unit tests, the ArchUnit rules, and the editor's Vitest and svelte-check steps.
- **Plugin jar.** `./gradlew :plugin:shadowJar` writes `plugin/build/libs/Materione-<version>-SNAPSHOT.jar`. Add `-Prelease` for the unsuffixed release jar.
- **Paper integration.** `./gradlew :harness:integrationTest` downloads the pinned Paper 1.21.4 build 232 once (sha256-verified, about 50 MB) and boots the shaded jar.
- **Browser tier.** Run `./gradlew :webui:installPlaywrightChromium` once, then `./gradlew :webui:browserTest`.

#### Quality & testing

- **Boundary rules.** Nine ArchUnit ban rules (R1–R9, in `testing/src/testFixtures`) run in 11 test classes, with a whole-jar pass in `plugin`. A violation fails the build.
- **Unit and golden tests.** 598 JUnit 5 `@Test` methods. `fixtures/` is a grow-only corpus of 167 tracked files; golden output is regenerated only with `-Dmaterione.golden.regen=true`, and the diff is reviewed.
- **Fault and budget tests.** `StagePairFaultInjectionTest` and `ContentPerfBudgetTest` in `plugin/` cover stage-boundary faults and the performance budgets in `docs/architecture/plugin.md` §9.
- **Headless Paper.** Five `@Tag("integration")` classes boot Paper 1.21.4 with the shaded jar and assert the stable `MATERIONE-*` log markers documented in `harness/README.md`.
- **Browser and worker tests.** 15 Playwright specs run the editor in Chromium against a deterministic RPC fixture; 35 Vitest files cover editor logic and protocol fixtures; the relay worker's tests run on the Workers runtime with local D1.
- **In-game QA catalog.** `qa/catalog` holds 96 tests in 13 suites. The committed ledger records passing results for 46 of them. CI checks catalog integrity and ledger drift; in-game runs are local (`qa/README.md`).
- **Agent probe loop.** `scripts/probe/probe.mjs` boots a Paper 26.1.2 server and a windowed Minecraft client so a developer or agent can capture screenshots. It is local-only and needs JDK 25, Node 22 and a local Minecraft install (`docs/probe.md`).
- **CI.** `ci.yml` runs on pushes to main, on pull requests, nightly and on demand. It covers build, the QA check, the Paper boot, the relay worker, the browser suite, and a non-blocking Windows canary (nightly or manual). `release.yml` drafts a GitHub release from a `v*` tag; `deploy.yml` is manual only.

#### Contributing & license

- **License.** Apache License 2.0 (`LICENSE`). `NOTICE` names the copyright holder.
- **Third-party code.** The jar bundles third-party Java libraries (creative, Gson, Undertow with its XNIO and JBoss/WildFly dependencies, and Adventure), all MIT or Apache-2.0 upstream. The web editor serves an unmodified Blockbench v5.1.6 build, which is GPL-3.0. A consolidated third-party notices file is not included yet.
- **Contributions.** `CONTRIBUTING.md` asks for focused pull requests with tests and docs. The PR template requires agreeing to `CLA.md` and to Apache-2.0 compatibility. CLA acceptance happens by opening a pull request; there is no CLA bot.
- **Workflow.** Work is tracked as GitHub issues under milestones, one branch per issue, and PRs reference the issue (`Closes #N`). `CLAUDE.md` holds the repository rules, including decisions D1–D11 in `docs/architecture.md`.

#### Known limitations

- **API stability.** The API is 0.x and carries no compatibility guarantee. The package docs describe it as semver'd with deprecate-then-remove, but nothing enforces that yet: there is no binary-compatibility check and no `@Deprecated` marker.
- **Addon registration.** Only mechanics have a public addon registration path. `ContentType` is in the API but nothing public registers one, and the ECA action, condition and delivery-backend registry keys are declared without any registrations.
- **Diagnostic codes.** `DiagnosticCodes` defines 51 codes, and 24 of them appear in no document. Addons publish into the same `MTR-####` space with no reserved range.
- **Distribution.** The API is not on a Maven repository, and no Javadoc or sources jar is published. Addons compile against the plugin jar.
- **Not yet included.** The MCP server, the addon SDK guide, the expression-language reference, and the schema and migration reference (listed as still to be written in `docs/architecture/README.md`).

[0.1.0]: https://github.com/xef5000/materione/releases/tag/v0.1.0
