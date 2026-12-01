# Server-side dialogs — M6 design, #6

**Decision:** model the native Java dialog as an *opened view that can return typed values*. A file describes what to display and the values it can return. A click selects a rule on that file. It does not select an arbitrary action, identify a player, or prove that the player is still looking at the screen.

This replaces the 2026-11-19 design (#451). Only its row **G** shipped (#479). The shared runtime is no longer hypothetical: [views.md](views.md) §§16–19 record V0–V5. §20 there specifies the small shared changes the second kind needs. This is a build specification, not an as-built announcement. The owner's answers are preserved in §16.

## 1. What an author gets

A player can read a notice, type, select, adjust a slider and make a choice on a native screen, without installing a mod. A rule can open the same screen for a different player, bind it to a key, or use its answer to open a container. A notice needs neither a resource pack nor an action. A rich header uses the pack; a trade uses the custody primitive; neither changes the dialog engine.

Files and their graph are canonical (D1/D2); art compiles into the pack, interaction into the live shadow (D3/D6). Use the existing behavior engine, trigger filters, state stores, sources and open gates (D4/D12). The registry describes even the nested widgets (D5/D13). No new editor endpoint, Worker, public view SPI or version requirement (D8/D10/D11).

## 2. What the platform evidence actually establishes

Evidence checked 2026-11-30. “Java dialogs since 1.21.6” is a **client feature**, not a test for a Paper host. These observations refer to specific artifacts, not every fork or intervening build.

| Artifact and way to check | Observation and design consequence |
|---|---|
| `jar tf` on the two `paper-api` binaries pinned in `gradle/libs.versions.toml` | 1.21.4: **0** entries containing `/dialog/`; 26.1.2.build.74-stable: **51**. Adventure `Audience.java` in 4.20.0 source has neither `showDialog` nor `closeDialog`; 4.26.1 has both. Never link the modern adapter on the floor. |
| Paper Maven `io.papermc.paper:paper-api`, timestamped binaries `1.21.6-R0.1-20250630.094942-50` and `1.21.7-R0.1-20250716.201120-28` | The former contains **no** dialog classes or `PlayerCustomClickEvent`; the latter contains both. The earlier “1.21.6 API” assumption would advertise a broken button. Use the actual host capability (§10); do not introduce a packet interceptor to cover one older API. First-ever Paper build not established. |
| 26.1.2 Paper source jar: `Dialog.create`, `DialogBase`, `DialogType`, `DialogBody`, `DialogInput`, `DialogAction`, `PlayerCustomClickEvent` | Inline construction without bootstrap registration; five type factories, text/item body factories, four input factories. Base carries title/external title, Escape, pause and after-action. Actions include static click, command template, dynamic custom click with key/additions and a managed callback. Event exposes an identifier, nullable payload/response and **common connection**, not an authenticated player field in the payload. Use game connections only. APIs include experimental types. |
| Vanilla launcher `26.1.2.jar`, SHA-1 `4e618f09a0c649dde3fdf829df443ce0b8831e65`; `javap -c -p` on `ClientCommonPacketListenerImpl`, `DialogScreens`, `DialogScreen`, `InputControlHandlers` and its four handlers | `handleShowDialog` → `showDialog` → `DialogScreens.createFromData`. When the old screen is a dialog the new screen receives its **previous screen**, not its control set. Initialization allocates a `DialogControlSet`, adds each input anew; the text boxes call `setValue(initial)`, boolean and option start from their initial selection, range from `initialSliderValue()`. Re-send is a new form, **not an edit-preserving patch**, even for identical definitions. This is a bytecode trace, not a screenshot or a test of every client. |
| Same jar: `DialogScreen.onClose`, `ConfirmationDialog.onCancel`, `NoticeDialog.onCancel`, `CustomAll.createAction`, `ServerboundCustomClickActionPacket` | Escape if enabled invokes the bound cancel action (No on confirmation, the button on notice); it carries no distinct “pressed Escape” bit. `CustomAll` puts input tags into a compound; the packet carries identifier and optional tag. The decoder uses `NbtAccounter(32768,16)` on this line: an accounting quota and depth, **not** a portable wire-byte limit or a hook before Paper decodes. |
| Paper source `threadedregions/scheduler/EntityScheduler.java`; repo `api.scheduling.SchedulingGateway` | Scheduling is allowed from any thread; entity tasks run on the owning region. If already retired, scheduling can refuse; retirement after acceptance is not permission to run player logic. Use the gateway, no region waiting for another. Event/callback firing thread not assumed. |

**Real-client cross-check (Paper 26.1.2-74 + launcher client 26.1.2, local probe):** sent
`minecraft:dialog show Probe {type:'minecraft:notice',title:'M6 resend probe',inputs:[{type:'minecraft:text',key:'answer',label:'Answer',initial:'seed'}]}`.
The live `EditBox` read `seed`; setting its value read back `unsent`. Sending the identical command returned its value to `seed`.
Then opened `guilogic:live`, showed a vanilla notice, and ran `minecraft:dialog clear Probe`: `ContainerScreen → SimpleDialogScreen → ContainerScreen`;
the client held the **same `ChestMenu` instance** during and after the notice. This tests vanilla presentation, not a Materione dialog,
server custody, or safe cross-kind replacement. A client preserving a screen isn't a server ownership protocol.

Three codec details matter for authors. In that client, `NoticeDialog.DEFAULT_ACTION` has no click action; `DialogScreen.runAction` can enter `WaitingForResponseScreen` without sending anything. `DialogScreen.onClose` uses `CLOSE` even when the ordinary button uses `NONE`. `Screen.insertText` is a no-op unless a destination screen overrides it. The adapter must not advertise a reply, dismissal or chat draft on those paths. JShell on vanilla `NumberRangeInput.RangeInfo.computeScaledValue(1f)` returned **4** for the unstepped range `[-16777216, 3]`, and **9** for `[0, 10]` with step 4 and no explicit initial. Finite endpoints alone are not proof that the rightmost click is legal.

**Not verified in a running client/server pair:** a button entering and leaving the waiting screen (invoking `onClose()` did not exercise that branch), prompt focus, supported component styling/fonts, glyph alignment, codec boundary values across supported builds and delivery on native Folia. Row R tests these against [the local probe](../probe.md). Treat the widget fields below as *our contract* mapped by each adapter, not undocumented vanilla defaults or a promise about translated clients. No assumption about a close acknowledgement, an update packet on future clients, or a ViaBackwards translation. No pre-join dialogs: the engine needs a player.

## 3. File, frame, offer

* **Definition**: one resource key in `dialogs/**/*.yml`; compiled once per shadow. Its `ViewFacet` is `opened, off, supportsTarget=true, supportsKey=true`.
* **Instance**: the existing `ViewerRecord` and its instance UUID. Immutable binding = definition id, typed args, subject stack if local, optional key. `vars.session.<pack>.<key>` uses the declared session store; a binding key selects **all** keyed reads/writes. Never share a viewer record between players.
* **Frame**: an immutable render for one viewer, with an **offer**: the input codecs/bounds, the visible server controls and their meaning, including source rows/option ids, at the instant of delivery. Credentials are decorations added *after* equality comparison. The offer is viewer-local, not state in YAML, in history or in `vars.*`.

## 4. File format

```yaml
# dialogs/report.yml
report:
  title: "Report to staff"
  layout:
    type: multi_action
    columns: 2
    buttons:
      - {id: send, label: Send}
      - {label: Guidelines, client: {type: open_url, url: "https://example.org/rules"}}
  body:
    - {type: text, text: "Describe what happened. Staff can read this answer."}
  inputs:
    - {type: option, key: reason, label: Reason, options: [{id: chat, display: Chat}, {id: other, display: Other}]}
    - {type: text, key: details, label: Details, max_length: 200, multiline: {max_lines: 4}}
  open: {commands: [report], permission: staff.report}
  behavior:
    - on: dialog.submit
      button: send
      do:
        - set_var: {var: "reports:last_reason", value: "${input.reason}"}
        - message: "Thanks, ${player.name}."
```

`reports:last_reason` is a declared player string, not an implicit field in a form database. A render resolves stored text via the normal expression/text pipeline, item and list sources via their existing SPIs. `open`, `behavior` and `flows` are their existing grammars. An effective `title` is required; `external_title` defaults to it. `close_on_escape` defaults true. `pause` defaults false in Materione; `after_action: close | stay | wait` defaults `close` (`stay` maps to `none`, `wait` to `wait_for_response`; disallow `stay` with `pause`). `fallback` is an optional ordinary step list (§10); `rerender` defaults `off`. No “submit N commands” sublanguage.

### 4.1 Layout and buttons

| `layout.type` | Required and optional parts |
|---|---|
| `notice` | Optional `button`; absent means a client dismiss button, not positive consent. A submitted notice button also fires on Escape if enabled. |
| `confirmation` | `positive` and `negative` buttons; mapped to Yes/No, not keys named `yes`/`no` that YAML 1.1 may coerce. |
| `multi_action` | `buttons` (nonempty list, or a source); `columns` (default 2), optional `exit`. Width on each button. |
| `server_links` | Server-provided links, optional `columns`, `button_width`, `exit`. No copy of the server links in the file. |
| `dialog_list` | `dialogs`: ordered dialog references; optional `columns`, `button_width`, `exit`. Render target external titles as buttons in a `multi_action` and route each through **gated `view.open`**. A navigational cycle across server opens is allowed; it is not recursive inlining. |

A server button has `id`, `label`, optional `tooltip`, `width` (1–1024), `visible_if`. An `id` is a stable filter, never the translated label or list position. `buttons: {source: …, id: …, label: …, filter: …, sort: …, limit: …}` uses the GUI list-source binding and entry templates. Unique ids **after expansion**, at most 64 offered buttons including the exit; duplicate, empty required grid or missing required control fails the render rather than misrouting. Never hide a required confirmation button and silently turn it into the opposite action.

`columns`, when present, is a positive integer. An omitted notice button or explicit `dismiss` requires `after_action: close`. `wait` requires a server reply route on **every** actionable button (including an exit or native server link); diagnose incompatible combinations before show. Vanilla Back eventually becoming available is not a response from the server.

A `client` button instead takes one described variant: `dismiss`, `open_url {url}`, `copy_to_clipboard {text}`, `suggest_command {text}`, or `show_dialog {dialog}`. Validate the final URL after interpolation (absolute HTTP(S), valid host, no control chars). No command execution or arbitrary custom payload passthrough. A suggested command is not submitted by Materione. `show_dialog` inlines **display-only** content: transitively no server button, rules, gate, args, editable inputs, dynamic source, fallback or reactive policy. Detect cycles, max depth 4 and a bounded total expanded frame (§6). Otherwise offer a fix to make it a server navigation button; do not strip the gate. This preserves static navigation without sharing a capability with a screen the server never opened. `change_page` is book navigation, not a dialog control. Client actions cannot promise `dialog.submit` or an immediate close event.

Expose `suggest_command` only for a qualified text-insertion destination. An ordinary server open cannot establish one: report the variant unavailable and suggest `copy_to_clipboard` instead, not “click to open chat”.

### 4.2 Bodies

Ordered tagged entries: `text {text, width?}` (1–1024); `item {item, description?, description_width?, width?, height?, decoration?, tooltip?}` (1–256 item dimensions; the GUI's item source grammar); `image {image, scale?, width?, alt?}`. Text uses the common safe display subset, not raw selector/NBT components. An unavailable item renders the existing missing-item placeholder. Images compile as allocated bitmap glyphs (GUI raster path, D3/D7), never as URLs fetched in a player render. Preserve alt text when art/pack unavailable; don't promise resource-pack detection on a per-glyph basis. Row I must verify actual font rendering before enabling it.

### 4.3 Inputs and extension

| `type` → result | Authored fields in addition to `key`, `label` |
|---|---|
| `text` → string | `initial`, `width`, `label_visible`, `max_length` (1–2048, default 32), `multiline {height?, max_lines?}` (positive line count), `trim` (default false). Optional whole-value `pattern` using a **linear-time** subset, compiled at load; no arbitrary backtracking regex on a player thread. |
| `boolean` → boolean | `initial`, `on_true`, `on_false` (vanilla string representations; not custom truth values) |
| `option` → string | `width`, `label_visible`, nonempty `options`: `{id, display?, initial?}` entries or list source plus id/display templates; ≤ 256, unique ids, at most one initial. The id, not display text, is returned. |
| `number` → number | `start`, `end`, `step?`, `initial?`, `width`, `label_format?`. All finite and representable on the host's float grid, start < end, positive step. |

Keys are unique ASCII `[a-z_][a-z0-9_]{0,31}`, so every accepted key works in `input.<key>`; at most 32 inputs. Validate defaults with the same constraints as returns. The server counts logical lines; the client's multiline limit also counts **font-wrapped** lines. A long default may be displayed and returned as empty, not missing. Never use a default as proof an answer was given. Widths of text/option/range controls are 1–1024; multiline height 1–512. Re-evaluate the **aggregate** size after expanding sources/templates; do not send a form whose permitted answer cannot fit the host budget.

Check range compatibility **before showing** the control. Require finite monotone native quantization over its reachable slider interval (including intermediate arithmetic), with both extreme outputs inside the authored bounds. If the adapter cannot establish that, refuse the range; do not widen bounds or punish a normal click. A stepped range need not reach either authored endpoint.

**When Mojang adds a widget:** register one variant in the appropriate family (layout, body, input, client action). Its entry owns its field schemas, compiler/read extraction, bounds and availability; an input also declares its result type and decoder. Add one mapping to a host that can render it, one round-trip/golden and one mapping test. No switch in the rules engine, editor or SDK; no new renderer protocol required for unrelated hosts. A new *kind of schema* (not a new value of a discriminator) can require a generic generator/inspector change. Nothing pretends a vanilla client can implement an arbitrary addon widget: sugar must lower to supported nodes, or declare an unavailable capability.

**One schema:** extend the common parameter description with a discriminated object (`type`, named variant family, variant fields and constraints), usable nested or in a list. `layout` is one such object; `body`, `inputs` are lists. A button schema is shared across variants. `authoring.describe` publishes these entries; `DialogType` delegates to them rather than checking a second enum. Editor and generic generator traverse the same descriptors, emitting e.g. a union that rejects a `buttons` grid on `confirmation`. Today `generate.ts:typeOfParam` handles nested lists, GUI layer entries and raw JSON, **not** this union. Implement the generic facility, not `if (type === "dialog")` in TypeScript. Document-bound `input.*` completions/load checks come from the compiled declaration; the generated trigger context initially promises only a readonly map of declared scalar result types, not dependent TypeScript inference.

Describe the wildcard's **union of value types** once and generate `ContextValue<string | number | boolean>` at each key. A raw wildcard yields `unknown`; three entries with the same path are not a union. Exercise both cases in generic generator goldens.

## 5. The rule boundary

| Trigger (host `dialog` only) | Facts beyond the usual player, state and `view.*` | When |
|---|---|---|
| `dialog.opening` | admitted binding | Cancellable; before showing. A cancelled open leaves the current screen alone. |
| `dialog.open` | same | After successful send; not proof the client painted it. |
| `dialog.submit` | `button.id`, typed `input.<key>`, snapshotted `entry.*` on a source button; `button` filter accepts id or list | Only after owner-thread validation. Replace the reserved `BuiltinTriggers` entry; do not register a duplicate or forward to global `rule` documents. |
| `dialog.close` | `close.reason`, `reason` filter | Once for an observed end: `player` (accepted terminal client reply), `action`, `replaced`, `quit`, `expired`. `removed` is internal and silent. Not an Escape detector. |

Picker context and compiler roots follow these descriptions. A local `rules.add` is a `LogicEdit`, not inline button `do:`. All view facts (including `view.item` if bound) come from the one record. Per-run locals remain per-run. A wizard passes `args` forward, returns by `view.back`; shared drafts are declared keyed variables, optionally with TTL. A timer or command opens the same view as an item interaction. A shop checks current balance/stock in its rule, not a displayed price the client echoes; atomic custody stays #334's responsibility.

## 6. Receiving a reply

**Safety invariant:** a dispatch can only use *one offered control from the current frame of this connection's current instance*, validated against that frame and a still-current compiled meaning. A valid reply is evidence of choosing an offered value, **not** of authorization, physical clicking or reading the text.

### 6.1 Ingress

Compile every server button to Paper `DialogAction.customClick(Key, null)` (dynamic custom, no additions). The key is `materione:dialog/<128-bit random nonce>` **per offered button**, unique for this frame; it is never an authored id. A connection-local immutable table maps nonce to slot. This removes the reserved `mt`/`mb` field collision from #451: the input compound has no routing fields. No callback per button installed in Paper; no global token lookup or queue keyed by arbitrary client strings.

Ignore foreign identifiers and non-game connections. For our prefix, charge a connection token bucket (4/s, burst 8) *before* touching the payload; allow at most one in-flight reply per connection. Check bounded key syntax, connection epoch and current immutable offer. Then obtain a bounded payload projection **during** the callback; don't retain mutable event state. `getTag()` is already post-decode. Cap the holder's encoded length before parsing a second representation; bound depth, key count and bytes **during** decode, reject nested values. For adapters that can only materialize expensive payloads, establish their upstream decoder cap at adapter qualification or leave submit unavailable. No claim to protect the underlying network decoder.

### 6.2 Decide on the player owner

1. Hop by the gateway. Recheck connection identity (UUID alone survives a reconnect), current foreground instance, frame nonce, monotonic deadline and definition/dependency revision **after** the hop. The live shadow used at this decision is the linearization point: an accepted run pins that compiled host; no mixing an old button table with new behavior. Limit log counters by known player/reason, never by submitted value/nonce.
2. Reject a missing, extra or mistyped field. Empty inputs accept only an absent/empty compound. Text: bound raw bytes and UTF-16 length before normalization (`max_length` in UTF-16 units); reject malformed surrogates, C0/C1 except LF in multiline, section-sign formatting, too many logical lines or failed pattern. Apply the declared trim before the pattern. Boolean: exact byte 0/1. Option: exact string id among **this viewer's offered options**. Number: exact finite float, in authored bounds; when stepped, accept only canonical float results of the adapter's actual slider quantizer, not an arbitrary epsilon or presumed endpoint clamp. Qualify against that client's codec vectors. Never accept a player name, arguments, price, rule, index into a newly queried list or command from hidden metadata.
3. Keep only canonical typed scalars and the bounded **server** row snapshot. Consume all tokens of a terminal (`close` or `wait`) frame *before* calling user logic. For `stay`, repeated clicks on the same visible button are intentional; duplicates cannot be distinguished from another click. Minimum 250 ms apart, current eligibility/permissions for effects checked by the rule every time. Never promise exactly-once purchases from `stay`. Pin the terminal instance through initial dispatch for `view.back`, `view.open` and session access. Then end **only that instance**, unless replaced or explicitly held by a prompt (§7.3). A hold assumes terminal-cleanup responsibility without rearming the offer. An ordinary parked run belongs to the player (logic.md §5.2); it cannot write to a closed view.
4. An invalid reply has **no business effect**. Drop foreign/stale replies. On a current offer return a short field error, never its value. Send a fresh editable frame for terminal modes **and** for an Escape-bound `stay` control: the same reply may have closed the screen. Rate-limit recovery. On valid `stay` for that ambiguous control, re-present only if still the foreground; don't infer whether Escape or the button was pressed. An invalid `wait`'s retry frame **is** the response. For a valid `wait` without a successor or hold, send a dismissible completion/error notice if its response still owns the foreground, even if the run failed or parked. Do not rely on `closeDialog` dismissing `WaitingForResponseScreen`.

Delivery is all-or-nothing for authority: build frame and table off to the side, send on owner, publish only on success before accepting replies; on failure invalidate and close the owned instance. On replace/close/quit/disable retire authority and timeouts. One non-renewable instance deadline (default 10 minutes, configurable); re-send and `stay` never extend it. On expiry fire `expired` only if still current. No success/failure flow on a disconnected entity. A close solely in the client (e.g. clipboard button + close) may stay *recorded* until observed replacement/expiry. No security decision uses `in_view` as proof of display.

**Reload:** pin a digest of the *effective* compiled host (layout, codecs, controls, behavior/flows, preset and statically linked dependencies); being byte-identical on unrelated reloads keeps the frame. If equivalence cannot be proven, invalidate. Removed/quarantined → silent `removed`; changed while shown → retire, tell the player to reopen, no stale dispatch. Recheck against the live generation on receipt even if cleanup hasn't run. Do not silently run new effects because the old and new input lists happen to match. Dynamic sources are frame snapshots; an effect requiring fresh state checks it in the run.

### 6.3 Bounds and sinks

Default per-frame envelope: ≤ 64 KiB of rendered data plus ≤ 32 KiB of immutable offer data; cap expanded text, source rows and inlined nodes **while building**, not after allocation. Reply budget: smaller of the adapter's conservative accounting bound and 16 KiB projected scalar data, depth 1 inside the root, ≤ 32 keys. Count all offered input maxima, including worst-case UTF-8/codec overhead; reject an impossible definition at load or an impossible dynamic frame before send. Never truncate an offered id, permitted answer or rule. Snapshot scalars, never `Player`, live stacks or lists from other regions. Keep only one such frame per foreground record (plus a bounded candidate during render).

Tainted strings must remain data **after** submission. For display, parse authored formatting and insert evaluated external text as literal component leaves, outside PAPI, legacy-color, emoji and MiniMessage parsing; this applies to `input`, `entry`, args and state reads too. For privileged commands **do not substitute arbitrary free text**. Lint and reject the unsafe step: allow static commands, trusted server facts such as `${player.name}`, canonical finite numbers/booleans and statically enumerated single-token literals vetted for the command position by the author. A regex is not proof of command safety. Unknown provenance (including indirect variable, arg, call, or computed strings) is *not* trusted by default; no reparse via `%…%` or later expansion. Apply the sink rule in the shared command binder/renderer, not only to rules visibly spelling `input.`. Row L audits existing GUIs/commands/fixtures before enabling it; the same data must not acquire authority by moving to another host. `as: player` leaves command permissions with the player. Effects with privilege are ordinary named server flows with typed parameters, not a console template supplied by a form.

## 7. Opening, changing and leaving a view

### 7.1 One way in

Resolve `view.open` (optional `kind` disambiguates), use the existing `OpenRequest` and `OpenGate.Subject` contract: `open.permission`, typed args, requirement, deny, normal bypass. Use the **target** player's context; V4 drops the opening player's stack on a targeted open. V5 supplies the binding key even to the requirement. Next check host availability, admit/restore the candidate record, cancellable opening, prepare a `RenderedDialog`, foreground transition, deliver, then open event. No gate/record/nonce minted by the listener. Back, aliases (`OpenDeclaration`/`DocumentCommands`), runtime API and authorized preview of the **applied** definition call the same opener. An operator can test via a `command` resource; do not add `/rules`, a wizard manager or a second per-kind command tree. A dry-run/unsaved preview never opens a live screen.

### 7.2 Refresh

Default `rerender: off` (including YAML `false` for unquoted `off`); still collect read diagnostics. For `on_change`, include reads of labels/bodies, bounds/templates, visibility and item/list sources in the shadow's `ReadsIndex`; store concrete keyed reads through `RenderedKeys`. A write is dirty/coalesced, never an inline show. At the 20-tick automatic floor compare **frame plus offer**, excluding nonces. Same → `UNCHANGED`, keep current controls and token(s); visual *or* submission meaning changed → re-send, rotate **all** tokens, retain binding and session, no gate/open/close event. Even a source row changing behind an identical label matters. The V2 scheduler already distinguishes explicit and automatic renders.

`view.refresh` of self, definition or **binding key** explicitly re-sends even when `off` or equal; `var:` selects through the reactive index and so respects `off`. A selected explicit render bypasses the floor. `MTR-0138` warns for *any* editable input with `on_change`: twenty ticks limit how often a draft is lost, not whether. Show the warning beside the switch; allow it. No read loop while idle; a polled source can be refreshed by a flow or timer.

### 7.3 GUI hand-off and prompts

Normal navigation uses the foreground transition in views.md §20, not the native client's previous-screen stack. GUI → dialog → `view.back` **reopens** the GUI binding and session values in a new instance; it does not restore custody items from history. Closing is closing, not Back. A return button runs `view.back`; no `return_to_gui:` format knob. HUD/predicate viewers remain independent.

`prompt: {method: dialog, text: …, var: …}` is different: the calling run must resume on the **same instance**. The described `InputMethod` temporarily holds the foreground (`closesWindow: true`, deliberate even on a client that appears to overlay the container); reuse the prompt hide/release/restore protocol. Render an ephemeral one-text control and submit/cancel controls through the same bounded port and validator. No content file, shadow entry, history entry or second unchecked callback. Answer/cancel/timeout/quit/replacement settle the existing `Reply` once. Release items before hiding; restore only the original still-held record, never overwrite a later open. A held dialog has no live tokens; restoration sends a fresh frame, not unsent draft text. If unavailable, `MTR-0084` before hiding anything.

A hold created by a **terminal** submit instead retains its consumed instance only for answer storage and the initial resumed continuation; then end it, with no redisplay, unless that continuation replaced it or acquired another hold. A `wait` prompt itself answers the wait. Retirement is discard-only: invalidate the hold, release bookkeeping once, and do **not** call the normal reply, dismissal, restore or user-flow callbacks from the retirement thread. Row P cannot simply call today's `PromptService.settle` there.

## 8. Why these are primitives

| Surface | U1: capability | U2: applies to | U3: composes with | U4: described by | U5: offline/failure boundary |
|---|---|---|---|---|---|
| `dialog` + layout/body/input/client variants | Display / collect a value | Any pack, viewer, binding | text, sources, gates, `view.*` | content type + tagged field families | shadow compile; unknown bytes kept; invalid definition quarantined |
| `dialog.*` | Observable host events | Any dialog; no selected use case | the existing rules, conditions, actions, trace | trigger filters, firedBy, typed roots | no ambient event listener; only validated offer dispatches |
| Rerender, open, binding, fallback | Present a view under stated conditions | Any opened kind/target | existing verbs, keyed/session state and flows | facet, common open declaration, step schema | shadow and dry-run show nothing; refusal explicit |
| `materione:dialog` input method | Ask for text | Any player prompt | park/resume interpreter | input-method registry + availability | one answer, timeout and owner-thread validation |
| Stored artwork and presets | Image source / parameterized content | GUI or dialog; first- or third-party pack | glyph compiler / preset resolver | asset and preset descriptions | stale cache never used, cycles refused, no script execution |

The shared transition and revision checks are internal contracts, not more verbs. When **Bedrock forms** are considered, add a host mapping from the same semantic controls to offered capabilities, returning the same typed offer on the same owner. Select unsupported constructs/fallback *before* opening; don't send a partial form that grants consent by omission. A genuinely different native layout can be a new variant or view kind; no Geyser policy, dependency or schedule in #6. When a **fourth kind** arrives it inherits navigation, gated opening, binding, history, target resolution, dirty scheduling and shadow read contributions. It only opts into foreground interaction if it needs it: a wall map isn't a modal form. #452's HUD remains a predicate candidate, not an openable overlay.

## 9. Placement and ownership

`content`: version-neutral definition plus variant descriptions; `behavior`: declared vocabulary/compiler contracts; `plugin`: compiled runtime host, frame/offer validation, gate context, ECA dispatch and view wiring. A floor-loadable port in `platform` (or its existing lower-level dependencies) accepts immutable render data, returns bounded scalar replies and has `available/show/close`; never depend upward on `plugin` from `modern`. The bootstrap wiring injects the port. `modern` alone links Paper dialog builders, event classes or new Adventure methods. Check descriptors/constant pools as well as imports; test a real floor boot. The module compiles on JDK 25 but emits `--release 21` (`modern/build.gradle.kts`).

Pure compile, hashing, regex compilation, image work and file IO are pipeline work, not click work. Capture viewer state, evaluate live owner-bound sources, build platform objects, show/close, mutate the record and dispatch on the viewer's owner via `SchedulingGateway`; use the engine's read/thread classifications for provider facts, not an arbitrary cross-region PAPI or entity read. Other viewers' mutable data is accessed by snapshot/target dispatch. Ingress only touches a bounded thread-safe connection envelope and immutable data before scheduling. Retirement/failed schedule discards pending ingress; quit/disable invalidates the epoch independently. Never block a region waiting for a worker or another viewer.

## 10. Capability, not version string

`PlatformDescriptors` currently adds `DIALOGS` unconditionally. Resolve at bootstrap by successful linkage of the **actual operations** needed (Paper creation/builders, click listener, game connection, Adventure send/close); check later individual variants separately. Class names alone do not prove ABI compatibility. Publish only installed/qualified adapters, catch missing symbols at their isolation boundary and report the reason. No linkage or server objects are needed to parse, dry-run, round-trip, or edit the content on 1.21.4.

On missing capability, report host availability once per applied pack (not an authoring error). After admission, run `fallback:` in the same engine with the admitted binding if supplied; otherwise return `FAILED`, with a short player-facing reason. Propagate actual fallback failure; validate literal fallback cycles and carry a bounded visited-open chain across dynamic opens so a fallback cannot recurse indefinitely. Do not fallback after permission denial, cancellation or partial delivery. Authors can name a different GUI, chat prompt or message. No chest emulation, protocol sniffing or Bedrock detection (Q1/Q2). A server cannot claim modal support merely because its players have a newer client.

The same selection rule applies if the adapter supports dialogs but not a **required** variant: do not show less than the author asked a player to agree to. Missing optional art uses its declared alternative. Preview and `/materione doctor` distinguish “valid on disk” from “showable on this host”.

## 11. Diagnostics (reserved, not yet emitted)

| Code | Severity | Meaning; recovery |
|---|---|---|
| `MTR-0132` | info | Host cannot show dialogs; once per applied pack. Choose fallback or a capable Paper build. |
| `MTR-0133` | warning | Admitted view couldn't be shown (unavailable without fallback, render/expanded bound or send failed); names view and reason, never input. Fix the source/host. |
| `MTR-0134` | error | Invalid layout, input, required control, duplicate key/id, unsafe navigation/reference cycle or static bound. Target the field; quarantine this resource, not the pack. |
| `MTR-0135` | warning | Optional decorative body/asset unavailable or unknown. Skip/alt text at this path, keep bytes. Never skip a required input, guard or rule to make a dialog appear valid. |
| `MTR-0136` | warning | Refused ingress (rate, token, identity, expiry, shape or field constraint). Aggregated ≤ once/player/minute; reason/declared key only. No effects. |
| `MTR-0137` | info | Effective definition changed while shown; old offer retired, reopen. Once per affected instance. |
| `MTR-0138` | warning | Reactive view can reset editable controls (views design's V03); turn off or accept loss. |
| `MTR-0139` | error | Unsafe dynamic substitution in a privileged command. Refuse the step, diagnose at its path; use a fixed flow/typed operand. |

Reuse `MTR-0060` for an unavailable expression root, `MTR-0063` for undeclared session variables, `MTR-0105` for missing static resource references, `MTR-0131` for binding an unused key. Unknown *fields* remain in the lossless tree; wrong discriminator at a required position is not just an unknown decorative field. Reject a host whose required safety checks could not compile, including a failed gate. Dry-run returns the same content diagnostics without changing an allocation, creating a record, running fallback or sending packets.

## 12. Authoring

### 12.1 Studio and presets

From **New → Dialog**, choose Blank, Rules, Confirmation or Questionnaire. Rules first asks for title, rule text, button labels and what acceptance unlocks. Show the result and a plain-language summary (“Until accepted: spectator; on accept: survival” in the example below) *before* staging anything. Changing game mode is never a hidden engine default. Design shows the rendered order and native dimensions, a Fields inspector generated from the variants, add/reorder controls, source pickers, a reset warning and capability/fallback badges. Selecting a button opens its filtered rules in the existing Logic tab; creating a handler writes an ordinary rule. Offer “Declare variable” inline. Script is the actual YAML. Keep unknown variants visible as raw, read-only-in-Design nodes with diagnostics; edits of siblings don't normalize them. Browser preview is an approximation with sample values. Real preview opens only saved/applied content, through normal permissions; any buttons have their normal effects, so label it accordingly. No pretend “safe preview” that executes a purchase.

Presets are **references**, not templates the studio pastes. Use the `preset` content type of [backpack-preset.md](backpack-preset.md) §4.4. For non-mechanic hosts choose a single `preset: {id: materione:confirmation, params: {...}}` field. Resolve in the one shadow before validating effective required layout fields. A preset contributes only normal host fields; explicit local scalar/layout overrides replace that field, lists replace rather than partially merge, behavior appends in documented order (author first, then preset), duplicate named flows fail. No recursive preset expansion. Graph declaration → definition → referenced resources; preview inherited values as inherited. Keep item mechanics spelling unchanged. The Rules starter stages ordinary player variable, dialog and join-rule resources in **one reviewed change**, using parameterized references for the host contributions (e.g. presets applying to `dialog` and `rule` with the same referenced acceptance variable/dialog id). No invisible companion state. A pack author can write §12.2 instead. Preset version pinning remains the master §14.7 question; don't block the primitive slice on it.

### 12.2 T28: proposed corpus program

The existing fixture is an intentionally failing sketch (`dialogOpen`, button `do:`). Replace it **in the implementation row**, not in this docs PR. This survival fixture requires the server to put **every** join, including a returning survival player, in spectator before the rule runs (`gamemode=spectator`, `force-gamemode=true`; prove the effective mode in S). Show that prerequisite in the preset review; never edit server properties for the author. Admission grants play rather than trying to revoke play with a best-effort command. Spectating does not disable unrelated plugin commands; a network with a private lobby would gate entry to the play server instead.

```ts
const p = m.pack("bench");
const accepted = p.variables.create("rules_accepted", {
  scope: "player", type: "boolean", default: false,
});
const rules = p.dialogs.create("rules", {
  title: "Server rules",
  layout: {
    type: "confirmation",
    positive: { id: "accept", label: "Accept" },
    negative: { id: "leave", label: "Leave" },
  },
  body: [{ type: "text", text: "Be kind. No cheating." }],
});
const play = m.actions.runCommand({ as: "console", command: "minecraft:gamemode survival ${player.name}" });
const leave = m.actions.runCommand({ as: "console", command: "minecraft:kick ${player.name} Rules not accepted" });
rules.rules.add(m.triggers.dialogSubmit({ button: "accept" }), () => ({
  do: [m.steps.require([m.actions.setVar({ var: accepted, value: m.expr`true` }), play],
                       { else: [leave] })],
}));
rules.rules.add(m.triggers.dialogSubmit({ button: "leave" }), () => ({ do: [leave] }));
const joins = p.rules.create("rules_gate", { description: "Admission to the survival world" });
joins.rules.add(m.triggers.playerJoin(), () => ({
  do: [m.steps.if(m.expr`vars.player.bench.rules_accepted`, {
    then: [play],
    else: [m.steps.require([m.actions.viewOpen({ view: rules })], { else: [leave] })],
  })],
}));
```

An unaccepted player is **already** spectating; only a validated positive control records acceptance. A missing form, failed kick, refused survival command or silent dismissal cannot grant play. Negative/Escape requests a kick, quit writes nothing, and a returning player reads the flag, not `player.first_join`. `RunCommandAction` reports dispatch, not the resulting game mode: assert the *actual* mode in QA. Commands interpolate the server's player name, never form text. `p.rules.create` currently also seeds the standard welcome message; it remains a greeting on joins, not admission logic. Do not count it as a fourth staged `addRule`.

The generated view reference widens with the facet. Stage three creates, their fields and three `addRule` edits; sandbox cannot apply. Row K passes only when the actual corpus type-checks, stages, seals and replays on the real server's dry-run. Both the **logic editor** and the **transaction behavior validator** must discover the dialog host from the registered type: accepting a create but skipping its logic is a false pass. Negative control: the SDK rejects `player.join` on this dialog; injecting it below the SDK must produce the compiler's wrong-host diagnostic rather than a clean dry-run. Runtime admission is a separate exit. T28 **does not pass on main today**.

## 13. Build and evidence

### 13.1 Acceptance tests

* Goldens: byte-identical untouched saves (comments, quotes, YAML 1.1 booleans, unknown fields/variants), surgical sibling edit, compiled frames/offers without random bytes, graph/fallback diagnostics, deterministic pack glyph output. Registry/demo snapshots, generated `.d.ts`, negative type cases, staged ops and dry-run replay. No released-plugin schema required of an old registry.
* Pure validator with virtual clock/gateway: cross-player, stale connection/nonce/definition, replaced during hop, missing/extra/nested/oversize/wrong tag, hidden control, duplicate ids, legitimate slider endpoint, Unicode multiline, replay, timeout, failure/retirement; property: dispatch count zero on every invalid reply. Probe sinks through variables, PAPI, legacy colors and a second template; no laundering. No fake exploit client needed.
* Lifecycle: gate parity, denial/fallback ordering, opening/close reentrancy, failure to deliver, `wait` recovery, current-only close, two view kinds with colliding ids, cross-kind back with custody, prompt interrupt, no tokens in snapshots. Two region-owned viewers with one key converge independently. V2 unchanged/different/explicit render cases over the real dialog kind.
* Budget targets (not measurements): ≤ 1 ms median for bounded 32-input/64-button frame + offer on owner (stub providers; report host mapping/send separately), ≤ 50 µs median for accepted bounded ingress projection before hop, constant-time/rate-limited drop with no payload access for unknown nonce. Include realistic multibyte and maximum data, unload/reload and idle TTL footprint.

### 13.2 QA catalog to ship

Entries belong in `qa/catalog/dialogs.mjs` **with the behavior**, not fake passing entries in this design PR. Use independent fixture setup/reset; `dependsOn` only where another failure invalidates the evidence. Each `covers` includes the fixture plus the relevant implemented dialog host/validator, view or studio files. The [QA charter](../../qa/README.md) distinguishes `auto` and `visual` (separate ids); bless only on main.

| Catalog id | Mode | Subject and evidence |
|---|---|---|
| `dialogs.rules-admission` | auto | Rules fixture: fresh join = spectator; Leave/rejoin still prompted; Accept writes player flag; next join = survival without a form. No other branch writes true. |
| `dialogs.native-controls` | visual | Actual notice/item, confirmation and four-control form with tooltip/multiline, at two GUI scales; screenshots, not “open OK”. |
| `dialogs.report-submit` | auto | Interact from a host, change all four controls, submit; assert typed values and exactly one rule marker. |
| `dialogs.source-navigation` | auto | `dialog_list` cannot enter a gated target; source button routes the displayed entry, not a reorder; wizard forwards args and Back restores session. |
| `dialogs.resend` | auto | Edit all controls; unchanged automatic wake preserves edits; change only offered entry data, then explicit refresh; assert resets and rotated credentials via test observer, never log secrets. |
| `dialogs.prompt-return` | auto | From container with declared session value: answer resumes once; timeout and replacement never resurrect old window or duplicate a stack. |
| `dialogs.images` | visual | Same stored HTML asset in dialog and GUI, uploaded raster and missing/alt case; screenshots at actual pack font. |
| `dialogs.studio-rules` | visual | From blank pack to preset summary and filtered Logic tab; capture preview and Problems location. |

Floor fallback belongs to a **1.21.4 harness IT**, not the 26.x visual runner. Cross-connection rejection and two players bound to a key belong to adapter/model tests and a two-player harness; one client isn't evidence of two regions.

### 13.3 Implementation rows (dependencies are merge gates)

| Row | Depends | Bounded deliverable / exit |
|---|---|---|
| G | — | **Built** (#479): `OpenSpecGate` + parity test, not a second opener project. V0–V5 built. |
| C | — | Correct descriptor; isolate adapter load; floor boot, supported/minimum API linkage tests, missing-member refusal. |
| M1 | — | Generic tagged-object and scalar-map union descriptions/generator with a synthetic second family; no hand-authored SDK. |
| M2 | M1 | Register dialog host/type, confirmation + text body, reserved trigger becomes live schema, gate/fallback compiler, positive/negative rules, minimal scaffold/round-trip and dry-run. |
| K | M2 | **First T28 pass**: substitute §12.2, expected ops, real logic edits and host-aware behavior validation on replay (including the wrong-host diagnostic); pass on a non-rendering host. No art, general studio or keyed runtime prerequisite. |
| N | G | Shared foreground transition, read contributions and view stack wiring (views.md §20); port GUI, prove back/reentrancy/input release with two test kinds. |
| A | M2 | Pure immutable frame/offer, bounded validation/rate/TTL/revision state machine; test with fake clock and replacement during hop. |
| H | C, A | Modern host for confirmation/notice, bounded ingress and owner hand-off. Test method linkage on actual supported APIs, inline build and submit; no listener on floor. |
| L | M1 | Shared literal display and privileged-command operand checks; audit existing commands/GUI effects, SDK/validation and regression goldens. Args and stored strings reach effects even without a text widget. |
| S | N, H, K, L | First **playable T28**: gated open, submit/close/wait/fallback lifecycle, reload, target/key/session adapters, `dialogs.rules-admission`, floor fallback. Test non-admission under refused commands as well as a real successful mode change. |
| F1 | A, L, S | Four input codecs/fields, text + item bodies, all boundaries and #6 NPC form → typed rule. |
| F2 | F1 | Remaining layouts, static actions, dynamic buttons/options, safe inline graph and gated list; extend host/goldens. |
| R | H | Client + Folia qualification (§2), including Escape/No, re-send, wait recovery and actual container hand-off. Record builds/screenshots. |
| V | F2, R | Reactive and explicit refresh including offer-only changes, `MTR-0138`, selector/perf tests. |
| P | S, R, F1 | Input method hold/reply/restore and prompt QA. |
| W | F2 | Registry-driven studio, design ↔ logic link, YAML, honest preview/fallback, staged preset-first workflow (preset declarations depend on shared resolver below). |
| T | M2, shared preset type/resolver (backpack-preset.md rows T and resolution) | Non-mechanic-host reference and merge/graph/override tests; built-in rules/confirmation/questionnaire pack content, first-run browser journey with W. Never block K on presets. |
| I | R, F1 | Bitmap body through existing pack compiler plus alt, deterministic glyph allocation and real visual test. |
| X | I, W | Stored, inert HTML/CSS source → browser raster cache for both GUI and dialog (§14); stale/external-edit diagnostics and sandbox tests. |
| Q | all | Finish catalog and showcase, run costs + client matrix, update as-built docs and issue scope. No ledger blessing on branch. |

## 14. The bar: mcgui

[mcgui's README](https://github.com/resourcepack-ai/mcgui/blob/f1e7573f4480a8e544682dd57dac7d0c490b745e/README.md) describes a different instrument: a map canvas for static HTML/CSS, on a wall or fullscreen. This is a comparison of documented capabilities, not a test of its editor or claims about its security. No code or asset reuse.

| Author's job | mcgui | What this design must demonstrate |
|---|---|---|
| Collect and act on an answer | Pointer widgets and commands/events; README excludes typing into inputs | Native editable multiline text plus slider/boolean/choice, current-viewer option validation, declared typed state, any engine flow. `dialogs.report-submit` proves the difference. |
| Make a branded, navigable screen | Rich CSS layout, images, animation, hover, cursors and navigation | Native controls, server-gated navigation, item sources, a pack-font image body. A browser can design/import a static HTML/CSS header. **Not parity** for live CSS reflow, arbitrary hit regions, animated maps, cursor control or key bindings. Don't fake those with buttons. |
| Ship and maintain it | Pages/imports; maps with optional generated pack; shader and version limitations per README | Core forms need no custom font, camera lock or map shader. Same staged edits, references, validation and live trace as the rest of the pack. No universal shader-compatibility claim. Wall/fullscreen pixel delivery belongs to #453. |

**HTML is an asset, not a browser in the server.** Store the authored HTML/CSS unchanged (Q8); rasterize in an isolated editor context with scripts, navigation, external network/URLs, forms and active SVG disabled. Allow bounded local pack assets by resolved id; limit pixels, fonts, time and memory. Key the derived PNG by source **and referenced asset bytes, dimensions and rasterizer/profile version**, not just HTML bytes. Stage asset and derivative together. Server checks the cache key and raster byte/dimension limits at compile; it cannot attest that pixels match HTML without rendering it. Never execute HTML or silently use stale art; external edits get a targeted “open in studio and regenerate” diagnostic/alt. Deterministic pack bytes for a fixed accepted derivative, not a claim that different browsers produce identical pixels.

## 15. What changed from #451, and why

The offer replaces payload token/index plus inputs-only reload fingerprints: the displayed control's **meaning** must survive list reorders, replacement and reload. Native previous-screen behavior is not a navigation model; shared view transitions and prompt holds are different lifetimes. `expired` is real, “Escape” is not a distinguishable cause. A privileged sink warning alone cannot protect a player-controlled value stored then read elsewhere. Tagged layouts/widgets make adding a sixth layout a registry change, not three coordinated enums. T28 measures composition, not art or even rendering; split its first dry-run pass from first live acceptance. Keep #451's managed server lists, client display-only navigation, host fallback, opt-in reactive forms, font art and stored HTML. No owner answer reversed.

## 16. Owner decisions carried forward

| # | 2026-11-19 answer | This design |
|---|---|---|
| Q1 | Send to all clients on a capable server. Old clients are the server owner's concern. | No Via lookup or per-client downgrade. |
| Q2 | Not Bedrock yet. | §8 is an extension seam only; master §14.3 stays open. |
| Q3 | No client `run_command`/`dynamic/run_command`. | Server flows only; `suggest_command` is not execution. |
| Q4 | Submit reaches only the dialog host. | `firedBy: dialog`, never global fan-out. |
| **Q5 (only open product call)** | Pause-menu additions / Quick Actions? | Recommend **defer**, not rejection. Option B: later expose bootstrap registry/tag declarations and restart-required diagnostics like paintings, with separate qualification of registry sync and admission. Never put per-player tokens or gated inline content in join-time public registry data; use an authenticated server opening route. Exact tag/restart behavior not probed in this revision. |
| Q6 | Allocate after HUD. | HUD block already reserved; use `--next-mtr` now, not design placeholders. |
| Q7 | Design views first. | Done. Changes needed by dialogs go in views.md §20, not a parallel stack. |
| Q8 | Keep HTML, derive PNG as needed. | §14, shared with GUI images. |
| Q9 | Track map canvases separately. | #453. |

Views.md §14.1 also stands: per-instance declared session state (including Back), shared data by key only, one verb set, internal SPI/public facet, separate milestones, GUI reactive by default without a legacy switch, dialog reactive only by choice with the editable-input safeguards. No decision about money, licensing, Geyser timing or public API publication.
