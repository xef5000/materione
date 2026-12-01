# Server-side dialogs — design (#6, M6)

> **Status.** Design, for review on #505 (`Refs #6`). Only row G is built (the `OpenGate` extraction, #479); nothing else here
> exists yet. This document replaces the first dialog design (#451, 2026-11-19), which was written before the view runtime
> existed. That runtime is now built: [views.md](views.md) §§16–19 record rows V0 to V5, and views.md §20 holds the part of this
> design that belongs to every view kind, not to dialogs alone. The owner's answers to #451 all stand (§16.1). The owner reviewed
> this design on 2026-11-30 and decided three points (§16.2): a dialog opened over a GUI keeps the GUI; T28 needs no server
> configuration; and player text inside console commands is a warning with an opt-in, owned by #508.
>
> **Scope.** The `dialog` content type: the native Java Edition dialog screen (a client feature since 1.21.6), its file format,
> layouts, bodies, inputs and buttons; how a press of a button reaches the logic engine as `dialog.submit`; how the server treats
> every reply as untrusted input; how dialogs open, refresh and sit over GUIs; capability gating on the 1.21.4 floor; threads
> and Folia; the studio and presets; the code-mode SDK and benchmark T28; diagnostics; tests, QA and implementation rows.
>
> **Traceability.** Files are canonical (D1, D2): a dialog is a YAML document. Art compiles into the resource pack and interaction
> into the live shadow (D3, D6). A dialog uses the existing behavior engine, trigger filters, variable stores, list sources and
> open gate (D4, D12). The registry describes the dialog type down to its nested widgets, so the editor and the SDK need no
> hand-written code (D5, D13). Every firing and every send crosses the thread gateway (D8). Dialogs are a capability on the 1.21.4
> floor, not a version bump (D10). No new editor endpoint, Worker or public view SPI (D11).

---

## 1. What an author gets

A player reads a notice, types text, picks an option, moves a slider and presses a button, on a native screen, with no client
mod. The author writes one file per dialog: what it shows, the values it can return, and the rules that react to a press. A
rule can open the same dialog for another player (`target:`), bind it to a key so two players' dialogs read the same state
(`key:`), or use the answer to open a GUI. A plain notice needs no resource pack and no rule. A rich header image comes through
the resource pack, and a trade through the custody primitive; neither changes the dialog engine.

**The core decision.** A dialog is an *opened view that can return typed values*. A press selects a rule on that dialog's own
file. It does not choose an arbitrary action, it does not name a player, and it does not prove that the player is still looking
at the screen.

**Not in scope.**

| Left out | Why |
|---|---|
| Buttons that run a command on the client | Owner answer Q3: every action that reads an input is a server flow (§4.1). |
| One screen shared by two players | Vanilla has no such screen. Each player gets their own dialog; two dialogs bound to one key read the same state (views.md §19). |
| Bedrock forms | Owner answer Q2: not yet. §8 says how they would fit later. |
| Dialogs before the player has joined | The engine needs a player; the configuration phase has none. |
| Pause-menu and Quick Actions dialogs | Owner question Q5 is open; this design recommends deferring it (§16.1). |
| Map canvases on walls or full screen | A separate view kind, #453. |
| A public view-kind SPI for addons | Owner answer Q5 of views.md: internal until a fourth kind forces the shape. |

## 2. What the platform evidence establishes

Checked on 2026-11-30. "Java dialogs since 1.21.6" describes the **client**. It says nothing about whether a given Paper build
can show one, and the evidence below shows the difference matters. Each row names the artifact it was checked against; it is not
a claim about every fork or every build in between.

| What was checked | What it showed, and what this design does about it |
|---|---|
| `jar tf` on the two `paper-api` jars pinned in `gradle/libs.versions.toml` | The 1.21.4 jar has **no** entry under `/dialog/`; the 26.1.2 jar (build 74) has **51**. Adventure 4.20.0's `Audience` has neither `showDialog` nor `closeDialog`; 4.26.1 has both. **So the modern adapter is never linked on the floor.** |
| The Paper Maven snapshots `1.21.6-R0.1-20250630.094942-50` and `1.21.7-R0.1-20250716.201120-28` | The 1.21.6 snapshot has **no** dialog classes and no `PlayerCustomClickEvent`; the 1.21.7 snapshot has both. A host that trusted the version number would offer buttons it cannot receive. **So the capability is detected by linking the real API (§10)**, and no packet interceptor is added to cover the older API. The first Paper build with the API was not pinned down. |
| The 26.1.2 Paper source jar: `Dialog.create`, `DialogBase`, `DialogType`, `DialogBody`, `DialogInput`, `DialogAction`, `PlayerCustomClickEvent` | A dialog can be built inline, with no registry entry at startup. There are five type factories, text and item bodies, and four input factories. The base holds the title, external title, Escape, pause and after-action settings. Actions include a static click, a command template, a dynamic custom click with a key and extra data, and a managed callback. The event carries an identifier, an optional payload and the **connection**, not an authenticated player. Some of these APIs are marked experimental. **So only connections that are in the game are accepted (§6.1).** |
| The vanilla launcher's `26.1.2.jar` (SHA-1 `4e618f09a0c649dde3fdf829df443ce0b8831e65`), `javap -c -p` on `ClientCommonPacketListenerImpl`, `DialogScreens`, `DialogScreen`, `InputControlHandlers` and its four handlers | Showing a dialog always builds a **new** screen with new controls. Text boxes start from their `initial` value, checkboxes and options from their initial selection, sliders from their initial value. When the screen being replaced is itself a dialog, the new one inherits that dialog's *previous* screen, not its controls. **So re-sending a dialog resets everything the player typed, even when nothing in the definition changed.** This is a bytecode trace, not a test of every client. |
| Same jar: `DialogScreen.onClose`, `ConfirmationDialog.onCancel`, `NoticeDialog.onCancel`, `CustomAll.createAction`, `ServerboundCustomClickActionPacket` | Escape, when allowed, runs the dialog's cancel action: No on a confirmation, the button on a notice. **Nothing in the reply says Escape was pressed**, so Escape is not a close reason of its own. A dynamic custom click packs the inputs into one compound; the packet carries an identifier and that optional compound. The decoder's `NbtAccounter(32768, 16)` is a quota and a depth limit applied while decoding; it is not a byte limit on the wire, and a plugin cannot act before Paper decodes. |
| Paper's `threadedregions/scheduler/EntityScheduler.java`, and this repo's `api.scheduling.SchedulingGateway` | Work can be scheduled for an entity from any thread and runs on the region that owns it. Scheduling can be refused once the entity is retired, and a retired entity must not run player logic. **So every reply moves to the player's thread through the gateway (§6.2)**, no region waits for another, and no assumption is made about which thread fires the click event. |

**Real-client check (Paper 26.1.2-74 and the launcher's 26.1.2 client, through the local probe).**

1. The probe sent `minecraft:dialog show Probe {type:'minecraft:notice',title:'M6 resend probe',inputs:[{type:'minecraft:text',key:'answer',label:'Answer',initial:'seed'}]}`.
   The live text box read `seed`; after setting it to `unsent` it read `unsent`. Sending the identical command again reset it to
   `seed`. Re-sending is a new form.
2. With the GUI `guilogic:live` open, it showed a vanilla notice and then ran `minecraft:dialog clear Probe`. The client's screens
   went `ContainerScreen → SimpleDialogScreen → ContainerScreen`, and the client kept **the same `ChestMenu` object** while the
   notice was up and after it closed. The client keeps the container under a dialog and returns to it. That is the client's
   behavior, not a server guarantee: §7.3 says what the server does, and row R1 checks the server side.

**Three client details authors would trip over.**

- A notice with no action (`NoticeDialog.DEFAULT_ACTION`) can put the client into its "waiting for response" screen without
  sending anything (`DialogScreen.runAction`). The loader therefore refuses combinations that could strand a player (§4.1).
- `DialogScreen.onClose` uses the `CLOSE` after-action even when the button itself says `NONE` (stay open).
- `Screen.insertText` does nothing unless the screen behind overrides it, so "suggest a command" has nowhere to go from an
  ordinary server-opened dialog (§4.1).

Slider arithmetic is also less obvious than it looks. Running vanilla's `NumberRangeInput.RangeInfo.computeScaledValue(1f)` in
JShell gave **4** for the unstepped range `[-16777216, 3]` and **9** for `[0, 10]` with step 4 and no initial value. Bounds alone do
not prove that the rightmost position of a slider produces a legal value (§4.3).

**Not verified with a running client and server**, and assigned to row R1 or R2: a button entering and leaving the waiting
screen; focus during a prompt; which text styles and fonts render; glyph alignment; codec boundary values across supported builds;
delivery on Folia; and what the server sees while a dialog covers a container. The widget fields in §4 are *Materione's contract*,
which each platform adapter maps; they are not undocumented vanilla defaults, and they promise nothing about clients translated by
ViaVersion. This design assumes no close acknowledgement from the client and no update packet in a future client.

## 3. Vocabulary: definition, instance, frame, offer

| Term | What it is |
|---|---|
| **Definition** | One resource in `dialogs/**/*.yml`, compiled once per shadow. Its view facet (views.md §9) says: viewers are `opened`, the rerender default is `off`, and it accepts `target:` and `key:`. |
| **Instance** | One showing of a definition to one player: the existing `ViewerRecord` and its instance id. Its binding (the definition, typed arguments, the item stack when an item run on the same player opened it, and an optional key) never changes. Session variables (`vars.session.<pack>.<key>`) live in the declared session store, per instance. A bound key names every keyed variable the dialog reads or writes (views.md §19, V5-1). An instance is never shared between players. |
| **Frame** | What one player is shown at one moment: a fixed render of the instance. |
| **Offer** | The part of a frame a reply is allowed to use: each input's type and bounds, and each visible server button together with what it does, including the list entry or option id behind it. Two frames are compared for equality *before* any reply credentials are attached. The offer lives with the viewer only; it is never written to YAML, to the view history or to `vars.*`. |

**One live dialog per player.** The viewer rule is `opened`, capped at one dialog: opening a dialog while another is shown
replaces it. A dialog opened while a GUI is shown does not replace the GUI; it holds it (§7.3).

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

`reports:last_reason` is an ordinary declared player variable; there is no hidden form database. Text is resolved through the
normal expression and text pipeline, and item and list entries through their existing sources. `open`, `behavior` and `flows`
use the grammars every host already uses. A button carries an `id` and no `do:`: what a press does is a rule filtered by that
id, so it appears in the Logic tab like any other rule.

| Top-level field | Default | Meaning |
|---|---|---|
| `title` | required | The dialog's title. Required after presets and templates resolve. |
| `external_title` | `title` | The label vanilla uses when this dialog is listed elsewhere (a `dialog_list` button). |
| `layout` | required | One of the five layouts of §4.1, with its buttons. |
| `body` | none | Ordered display entries (§4.2). |
| `inputs` | none | Ordered controls whose values a press returns (§4.3). |
| `close_on_escape` | `true` | Whether Escape closes the dialog. Escape runs the layout's cancel action (§2). |
| `pause` | `false` | Whether the dialog pauses a single-player game. Vanilla's default is `true`; Materione's is `false` because a server is never paused. |
| `after_action` | `close` | What the client does after a server button: `close`, `stay` (vanilla `none`) or `wait` (vanilla `wait_for_response`). `stay` with `pause: true` is refused, as vanilla refuses it. |
| `rerender` | `off` | Whether a change to state the dialog reads re-sends it (§7.2). |
| `fallback` | none | Ordinary steps to run when this server cannot show dialogs (§10). |
| `open` | none | Commands and permission that open the dialog, as for a GUI. |
| `behavior`, `flows` | none | The dialog's own rules and named flows. |
| `preset` | none | A preset reference, `{id, params}` (§12.1). |

There is no "submit runs these N commands" sub-language: a press runs rules.

### 4.1 Layouts and buttons

| `layout.type` | What it holds |
|---|---|
| `notice` | An optional `button`. Without one, the client shows a plain dismiss button; dismissing is not consent. Escape, when allowed, presses the notice's button. |
| `confirmation` | A `positive` and a `negative` button, mapped to vanilla's Yes and No. They are not keys named `yes` and `no`, which YAML 1.1 would read as booleans. |
| `multi_action` | `buttons`: a non-empty list, or a list source. `columns` (default 2) and an optional `exit` button. Each button may set its width. |
| `server_links` | The server's own link list, shown as buttons; optional `columns`, `button_width` and `exit`. The file holds no copy of the links. |
| `dialog_list` | `dialogs`: an ordered list of dialog references; optional `columns`, `button_width` and `exit`. It renders each target's external title as a button of a `multi_action`, and each button opens its target through the **gated** `view.open`, so a target's permission and requirement still apply. Two dialogs may lead to each other; that is navigation between server opens, not one dialog nested in another. |

**Server buttons.** A server button has an `id`, a `label`, and optionally a `tooltip`, a `width` (1–1024) and `visible_if`. The
`id` is what rules filter on; it is never the translated label or the button's position. `buttons: {source: …, id: …, label: …,
filter: …, sort: …, limit: …}` builds buttons from a GUI list source with entry templates, exactly as a GUI list does.

The loader and the renderer enforce these rules:

- Button ids are unique **after** a list source expands. A dialog offers at most 64 buttons, the exit button included.
- A duplicate id, an empty required grid or a missing required button makes the render fail. It is never "fixed" by sending a
  button that does something else.
- A required confirmation button is never hidden, and never silently replaced by the opposite action.
- `columns`, when present, is a positive integer.
- A notice with no button, or an explicit `dismiss`, requires `after_action: close`.
- `after_action: wait` requires that **every** actionable button, including the exit button and native server links, reaches the
  server. Otherwise a press could leave the player on the waiting screen with no answer coming. The waiting screen's own Back
  button, which vanilla offers after a while, is not an answer from the server. These combinations are refused at load, before
  any dialog is shown.

**Client buttons.** A button may instead do something on the client alone. It takes one of these variants:

| `client.type` | What it does | Limits |
|---|---|---|
| `dismiss` | Closes the dialog. | Needs `after_action: close` on a notice. |
| `open_url` | Opens a link, after the player confirms. | The URL is checked after templates render: absolute HTTP or HTTPS, a valid host, no control characters. |
| `copy_to_clipboard` | Copies text. | — |
| `suggest_command` | Puts a command into the chat box without running it. | Only where a text field can receive it. An ordinary server-opened dialog has none (§2), so the studio reports the variant unavailable and offers `copy_to_clipboard` instead of a button that silently does nothing. |
| `show_dialog` | Shows another dialog inline, without asking the server. | **Display only:** the inlined dialog, and everything it inlines in turn, may hold no server button, rule, gate, argument, editable input, dynamic source, fallback or `rerender`. Cycles are refused, depth is at most 4, and the total inlined size is bounded (§6.3). Anything that needs more becomes a server button that opens the dialog through the gated `view.open`; the studio offers that fix. The gate is never stripped to make an inline dialog fit. |

No client button runs a command or passes arbitrary data back (owner answer Q3). Vanilla's `change_page` belongs to books and is
not offered. A client button cannot promise a `dialog.submit` or an immediate close event: the server never hears of it.

### 4.2 Bodies

| `type` | Fields | Notes |
|---|---|---|
| `text` | `text`, `width` (1–1024) | Text uses the safe display subset shared with GUIs, not raw selector or NBT components. |
| `item` | `item`, `description`, `description_width`, `width`, `height` (1–256), `decoration`, `tooltip` | `item` uses the GUI's item-source grammar. A missing item shows the existing missing-item placeholder. |
| `image` | `image`, `scale`, `width`, `alt` | Compiles to bitmap glyphs through the GUI raster path (D3, D7); never a URL fetched while rendering. When the art or the pack is unavailable, `alt` text is shown. Materione does not detect pack loading glyph by glyph. Row I verifies real font rendering before this body is enabled. |

### 4.3 Inputs and extension

| `type` | Returns | Fields besides `key` and `label` |
|---|---|---|
| `text` | string | `initial`, `width`, `label_visible`, `max_length` (1–2048, default 32), `multiline: {height, max_lines}` (positive counts), `trim` (default `false`). An optional whole-value `pattern`, compiled at load, limited to a linear-time subset: no backtracking regular expression runs on a player's thread. |
| `boolean` | boolean | `initial`, `on_true`, `on_false` (vanilla's string forms; not custom truth values). |
| `option` | string | `width`, `label_visible`, and non-empty `options`: either `{id, display, initial}` entries or a list source with id and display templates. At most 256 options, unique ids, at most one initial. The **id** is returned, never the display text. |
| `number` | number | `start`, `end`, `step`, `initial`, `width`, `label_format`. All finite and representable as the host's floats; `start` below `end`; a positive `step`. |

**Keys and limits.**

- A key matches `[a-z_][a-z0-9_]{0,31}`, so every accepted key can be read as `input.<key>`. A dialog has at most 32 inputs.
- Defaults are checked against the same rules as answers.
- Widths of text, option and slider controls are 1–1024; a multiline box's height is 1–512.
- The server counts logical lines; the client's line limit also counts lines **wrapped by the font**. A long default can therefore
  be shown and come back empty. Empty is not missing, and a default is never taken as proof that the player answered.
- After list sources and templates expand, the total size is checked again. A form whose largest permitted answer would not fit
  the host's reply budget (§6.3) is not sent.

**Sliders.** A slider is checked **before** it is shown. The adapter must establish that the client's quantization is finite
and monotone over the whole reachable range, including its intermediate arithmetic, and that both extreme positions produce
values inside the authored bounds. If it cannot, the slider is refused with a diagnostic; the bounds are never widened, and a
player who moves the slider normally is never punished. A stepped slider need not reach either endpoint.

**When Mojang adds a widget.** Layouts, bodies, inputs and client actions are four **variant families** in a registry. A new
widget is one variant in the right family. Its entry owns its field schema, its compilation and read extraction, its bounds and its
availability; an input variant also declares its result type and its decoder. Then one mapping in each host that can render it,
one round-trip golden and one mapping test. Nothing in the rules engine, the editor or the SDK switches on the variant, and hosts
that cannot render it need no new protocol. A new *kind of schema*, as opposed to a new value of an existing discriminator, may
still need a change to the generic generator or inspector. Nothing pretends a vanilla client can draw an arbitrary addon widget:
a convenience widget must lower to supported variants, or declare itself unavailable on that host.

**One schema for the loader, the studio and the SDK.** The common parameter description gains a **discriminated object**: a
`type` field, a named variant family, and the fields and constraints of each variant, usable on its own or in a list. `layout` is
one such object; `body` and `inputs` are lists of them; a button schema is shared by every layout that has buttons.
`authoring.describe` publishes these entries, and `DialogType` reads them instead of checking a second enum. The editor and the
generic SDK generator walk the same descriptions; for example, the generated union refuses a `buttons` grid on a `confirmation`.
Today `generate.ts:typeOfParam` handles nested lists, GUI layer entries and raw JSON, **not** this union. Row M1 builds the
generic facility, never an `if (type === "dialog")` branch in TypeScript.

**Typed answers in the SDK.** Load checks and completion of `input.<key>` come from the compiled declaration. The generated
trigger context promises, at first, only a read-only map of declared scalar types; it does not infer each key's type from the
dialog. The context description states the **union** of value types once, so the generator emits
`ContextValue<string | number | boolean>` for each key. Today a raw wildcard yields `unknown`, and three wildcard entries with the
same path overwrite each other instead of forming a union; row M1 fixes both, with generator goldens for each case.

## 5. The rule boundary

Dialog triggers fire only on the dialog's own host (owner answer Q4).

| Trigger | Facts beyond the player, state and `view.*` | When it fires |
|---|---|---|
| `dialog.opening` | the admitted binding | Before the dialog is shown. Cancellable; a cancelled open leaves the current screen alone. |
| `dialog.open` | the same | After a successful send. It does not prove the client drew the screen. |
| `dialog.submit` | `button.id`; typed `input.<key>`; `entry.*` for a button built from a list source, as the server rendered it. The `button` filter takes one id or a list. | Only after the reply passed validation on the player's thread (§6). It replaces the reserved entry in `BuiltinTriggers`; it is not registered twice and not forwarded to `rule` documents. |
| `dialog.close` | `close.reason`, with a `reason` filter | Once for each end the server observes: `player` (an accepted reply from a button that closes), `action` (a rule closed it), `replaced`, `quit`, `expired`. `removed` (the definition was removed) is internal and silent. It cannot tell that Escape was pressed (§2). |

- Pickers, context schemas and compiler roots come from these descriptions. All view facts, including `view.item` when an item
  run opened the dialog, come from the one viewer record. Run-local values stay per run.
- A rule added in code (`dialog.rules.add(…)`) is an ordinary `LogicEdit`, not an inline `do:` on a button.
- A wizard passes `args` forward and goes back with `view.back`. A draft shared between steps or players is a declared keyed
  variable, with a TTL if it should expire.
- A timer or a command opens a dialog the same way an item does.
- A shop's rule checks the current balance and stock when the press arrives; it never trusts a price the dialog displayed. An
  exchange that must be atomic uses custody (#334).

## 6. Receiving a reply

> **The safety rule.** A reply can only press **one control offered in the current frame of this connection's current
> instance**, checked against that frame and against a compiled meaning that is still current. A valid reply proves the player
> chose a value that was offered. It does not prove they are allowed to do what it causes, that a person clicked, or that they
> read the text.

### 6.1 Arriving (on Paper's event thread)

1. **One key per button.** Every server button compiles to Paper's `DialogAction.customClick(Key, null)`: a dynamic custom
   click with no extra data. Its key is `materione:dialog/<128-bit random nonce>`, new for every offered button in every frame,
   and never derived from the author's id. A table kept per connection, and never changed after it is built, maps each nonce to
   its button. The input compound therefore carries no routing fields (#451 needed reserved fields for that). No per-button
   callback is installed in Paper, and nothing looks up an arbitrary client string in a global table.
2. **Ignore what is not ours.** Identifiers outside the `materione:dialog/` prefix, and connections that are not in the game
   (the configuration phase), are ignored.
3. **Charge before reading.** Each connection has a token bucket (4 replies a second, bursts of 8), charged *before* the payload
   is touched. At most one reply per connection is in flight.
4. **Check the key.** Its syntax (bounded length), the connection's epoch, and that it belongs to the connection's current
   offer.
5. **Copy a bounded projection.** While still inside the event, copy only what the offer allows, within bounds; keep no
   reference to the event's mutable state. `getTag()` is already decoded. Cap the holder's encoded length before parsing any
   second representation, and bound depth, key count and bytes **while** decoding; nested values are refused. An adapter that
   could only produce the payload expensively must establish its upstream decoder limit when it is qualified, or offer no submit
   at all. Materione does not claim to protect the network decoder itself.

### 6.2 Deciding (on the player's thread)

1. **Hop, then re-check.** Move to the player's thread through `SchedulingGateway`. Then check again, because anything may have
   changed during the hop: the same *connection* (a UUID survives a reconnect, so the UUID alone is not enough), the same front
   instance, the same frame nonce, the instance's deadline, and the same compiled definition and dependencies. The live shadow at
   this moment decides: an accepted reply runs against the compiled host it was checked against, and an old button table never
   meets new behavior. Log counters are kept per known player and reason, never per submitted value or nonce.
2. **Validate every field.** A missing, extra or mistyped field refuses the reply. A dialog with no inputs accepts only an absent
   or empty compound.
   - *Text:* bound the raw bytes and the UTF-16 length before any normalization (`max_length` counts UTF-16 units). Refuse
     malformed surrogates, C0 and C1 control characters (except a line feed in a multiline box), section-sign formatting, too
     many logical lines, and a failed `pattern`. The declared `trim` applies before the pattern.
   - *Boolean:* exactly the byte 0 or 1.
   - *Option:* exactly one of the ids **offered to this player in this frame**.
   - *Number:* a finite float within the authored bounds. For a stepped slider, only values the adapter's real slider can produce
     are accepted: no epsilon, and no assumption that the client clamps to the endpoints. Each client is qualified against its
     codec's test vectors.
   - Never accept a player name, arguments, a price, a rule, an index into a freshly queried list, or a command from hidden data.
3. **Keep only clean values.** Only canonical typed scalars survive, plus the server's own snapshot of a list entry behind a
   source button.
   - **Buttons that end the dialog** (`after_action: close` or `wait`): every key of the frame is consumed *before* any rule
     runs, so a second reply is stale. The instance stays pinned while the first rules run, so `view.back`, `view.open` and
     session reads behave as expected; afterwards that instance, and only that one, ends, unless the run replaced it or a prompt
     holds it (§7.3).
   - **Buttons that keep it open** (`stay`): pressing again is intended, and a duplicate cannot be told from a second press.
     Presses are accepted at least 250 ms apart, and the rule must re-check eligibility and permissions every time. A `stay`
     button never promises an exactly-once purchase.
   - A run that parks (logic.md §5.2) belongs to the player, and cannot write to a dialog that has since closed.
4. **Invalid replies change nothing.** A foreign or stale reply is dropped. A reply to the current offer that fails validation
   gets a short message naming the field, never echoing the value. Because the press may already have closed the screen on the
   client, a fresh editable frame is sent again for buttons that end the dialog, and for a `stay` button that Escape also
   triggers; these re-sends are rate-limited. A valid `stay` press on such a button re-presents the dialog only if it is still
   in front; the server does not guess whether Escape or the button was pressed. For `wait`, the retry frame *is* the server's
   response. A valid `wait` press that opens nothing and asks nothing gets a dismissible notice (done, or the run's error) if its
   dialog still owns the screen, even when the run failed or parked: vanilla's `closeDialog` is not relied on to leave the
   waiting screen.

**Delivery.** A frame and its key table are built on the side and sent on the player's thread. Only after the send succeeds are
they published, and only then are replies accepted. If the send fails, the frame is invalidated and the instance this open owns
is closed. Replacing, closing, quitting or disabling the plugin retires the frame's keys and timeouts.

**Lifetime.** Each instance has one deadline, 10 minutes by default and configurable, that neither a re-send nor a `stay` press
extends. At the deadline `dialog.close` fires with `expired`, if the instance is still current. No success or failure flow runs for
a player who has disconnected. A dialog that only the client closed (a clipboard button that closes, for example) stays recorded
until it is replaced or expires, because the server never hears of it. No security decision treats `in_view` as proof that a
dialog is on screen.

**Reload.** Each frame pins a digest of its *effective* compiled host: layout, codecs, buttons, behavior and flows, preset and
statically linked dependencies.

- A reload that leaves that digest unchanged keeps the frame.
- If equivalence cannot be proven, the frame is invalidated.
- If the definition was removed or quarantined, the instance ends silently (`removed`).
- If it changed while shown, the frame is retired and the player is told to reopen it (`MTR-0137`); no stale reply is dispatched.
- A reply is checked against the live generation when it arrives, even if cleanup has not run yet. New behavior never runs just
  because the old and new input lists happen to match.
- List sources are snapshots taken when the frame was built. An effect that needs fresh state checks it in its own run.

### 6.3 Bounds and inserted text

| Bound | Default | Note |
|---|---|---|
| Rendered frame | 64 KiB | Capped while building, not after allocating. Covers expanded text, list rows and inlined dialogs. |
| Offer data | 32 KiB | Same. |
| Reply | the smaller of the adapter's conservative decoding bound and 16 KiB of projected scalar data | Depth 1 inside the root, at most 32 keys. |
| Buttons, inputs, options | 64, 32, 256 | §4.1, §4.3. |
| Inline `show_dialog` depth | 4 | §4.1. |
| Replies per connection | 4 a second, bursts of 8, one in flight | §6.1. |
| `stay` presses | at least 250 ms apart | §6.2. |
| Instance deadline | 10 minutes | §6.2. |

Every offered input's largest answer is counted, including the worst case of UTF-8 and codec overhead. A definition that could
not fit is refused at load; a dynamic frame that could not fit is refused before it is sent. An id, a permitted answer or a rule
is never truncated. Only scalars are snapshotted: never a `Player`, a live item stack or a list from another region. Each front
record keeps one frame, plus at most one being built.

**Inserted text stays text.** A value a player may control (an `input.*`, an argument, a view's key, a `string` variable) is
inserted into displayed text as literal text. It is never parsed as MiniMessage, legacy colors, emoji or a PlaceholderAPI
placeholder, while the author's own formatting around it is parsed as usual. A `string` variable counts whatever wrote it, so
data cannot gain formatting by passing through a variable. #511 built this for every host (logic.md §47): a value the server
itself wrote, such as a rank prefix in a variable, keeps its formatting through `formatted(...)`.

**Inserted text in console commands** is a separate, engine-wide question. A console or `op` command runs with every permission,
so a player who controls part of it controls part of the command: a form answer `@a` inserted into `kick ${input.name}` kicks
everyone. The same holds today for a `string` command argument or a prompt answer. The owner decided on 2026-11-30 (§16.2) that
such a step **loads with a warning (`MTR-0139`) and still runs**, and that the author can mark it as reviewed with an explicit
switch. That rule covers every host, so it was built by **#508** (logic.md §46): `trusted_text: true` on the step is the
switch, `word(...)` inserts one safe word, and a dialog's `input.*` already counts as player text. `as: player` keeps the
player's own permissions, and an effect that needs privilege is better written as a typed action or a named flow than as a
console template.

## 7. Opening, changing and leaving a dialog

### 7.1 One way in

Every open goes through the same sequence, whatever started it:

1. **Resolve** the `view.open` reference; an optional `kind:` settles an id that a GUI and a dialog share (views.md V0-1).
2. **Admit** through the existing `OpenRequest` and `OpenGate.Subject`: `open.permission`, typed arguments, the requirement, the
   deny steps and the usual bypass. The gate uses the **target** player's context: a targeted open does not carry the opening
   player's item stack (views.md V5-5), and a bound key is visible to the requirement (V5-7).
3. **Check the host.** If this server cannot show dialogs, run `fallback:` (§10).
4. **Prepare.** Admit a new record or restore one (Back), fire the cancellable `dialog.opening`, and build the `RenderedDialog`.
5. **Take the screen.** Apply the front-view rule of views.md §20: replace another dialog, or hold a GUI (§7.3).
6. **Deliver,** then fire `dialog.open`.

The event listener never mints a gate, a record or a nonce. Back, `open:` command aliases (`OpenDeclaration`,
`DocumentCommands`), the runtime API and an authorized preview of the **applied** definition all call this one opener. An
operator tests a dialog through a `command` resource; there is no `/rules` command, no wizard manager and no second command tree
per kind. A dry run, or a preview of unsaved content, never opens a live screen.

### 7.2 Refresh

A dialog does not re-render on its own by default (`rerender: off`; YAML's unquoted `off`, read as `false`, means the same).
Its reads are still collected, so their diagnostics still appear.

| What happens | `rerender: off` | `rerender: on_change` |
|---|---|---|
| State the dialog reads changes | Nothing is sent. | The viewer is marked dirty (coalesced, never shown inline). At most every 20 ticks, the new frame **and offer** are compared with the current ones, keys aside. If both are the same, nothing is sent and the current keys stay valid (`UNCHANGED`). If either differs, even only a list entry behind an unchanged label, the dialog is re-sent with all keys rotated, keeping its binding and session; no gate runs and no open or close event fires. |
| `view.refresh` selects it by itself, by definition or by binding key | Re-sent at once, even when nothing changed. | Same. An explicit refresh ignores the 20-tick floor. |
| `view.refresh` selects it by `var:` | Not selected: `var:` goes through the index of reactive views. | Re-sent, as for a change. |

For `on_change`, the shadow's `ReadsIndex` gets the reads of labels and bodies, of bounds and templates, of `visible_if`, and of
item and list sources; keyed reads are recorded per render through `RenderedKeys`. The V2 scheduler already tells explicit
renders from automatic ones. `MTR-0138` warns when `on_change` is set on a dialog with **any** editable input: the 20-tick floor
limits how often a half-filled form is reset, not whether. The studio shows the warning next to the switch and still allows it.
Nothing polls while the dialog is idle; a value that only changes on the clock is refreshed by a flow or a timer.

### 7.3 A dialog over a GUI, and prompts

**A dialog opened while a GUI is shown keeps the GUI** (owner, 2026-11-30, §16.2). The GUI is *held*, not closed:

- Its record stays open and attached, and the items in its input slots stay where they are, under the GUI's existing custody
  ([gui-input-durability.md](gui-input-durability.md)). Nothing goes back to the player's inventory, so a confirmation dialog over
  a forge does not empty the forge.
- While it is held, the server refuses every click and drag on the GUI's window. A normal client cannot click it, because the
  dialog is on top; a modified client could try, and is refused.
- Its automatic renders wait. A change marks it dirty, and it renders once when it is shown again.
- No `gui.close` or `gui.open` fires for the hold.

**When the dialog ends, the GUI comes back:** the same instance, the same items, the same session values. That covers a button
with `after_action: close`, Escape, `view.close`, the deadline, and `view.back` from the first dialog over the GUI. The probe (§2)
shows the client already behaves this way: it keeps the same `ChestMenu` under the dialog and returns to it when the dialog closes.
Row R1 checks the server side: that Paper closes nothing and that the client sends no container close while the dialog is up.

**Other moves while a GUI is held:**

| What happens | Result |
|---|---|
| The dialog opens another dialog | The new dialog replaces the old one (one dialog per player), and the old one goes on the view history. The GUI stays held. `view.back` reopens the earlier dialog; `view.back` from the first dialog returns to the GUI. |
| A dialog opens a GUI | The held GUI is replaced in the usual way (`replaced`, its items settled as for any replaced GUI) and the new GUI is shown. |
| A rule closes the held GUI, the player quits, or the client closes the container | The GUI closes normally and its items settle as usual; nothing is restored later. Whether closing the container also dismisses the dialog on the client is checked by row R1, and the dialog's record follows what the client does. |
| The author wants the GUI gone before the dialog | The flow closes it first (`view.close`, then `view.open`). No new parameter is needed. |

Why hold rather than close: the first draft of this design closed the GUI, settled its items, and reopened a fresh GUI on Back.
That is simpler to reason about, but it does not buy safety: the window and its items never leave the server's custody while held,
and the server refuses input to a held window. It does cost the player their items every time a confirmation appears, which is the
kind of annoyance the owner's principles rank as most expensive. The mechanism is shared by every kind that can sit over another
(views.md §20).

**Prompts.** `prompt: {method: dialog, text: …, var: …}` asks one question and resumes the parked run **on the same instance**.
It uses the same hold. The `materione:dialog` input method does not take the window away (`closesWindow: false`, as its
description already says), so a GUI's items stay put and the run resumes on the same window.

- The question is an ephemeral dialog: one text input, a submit and a cancel button, validated by the same code as any reply
  (§6). It has no content file, no shadow entry and no history entry, and no second callback that skips validation.
- Answer, cancel, timeout, quit or replacement settles the prompt's existing `Reply` exactly once. Opening anything else cancels
  the prompt, and restoring never overwrites a view opened later.
- Methods that do take the window away (chat, sign, anvil) keep today's hide, release and restore protocol.
- If the method is unavailable on this server, `MTR-0084` is reported before anything changes.
- **A prompt asked from a dialog's own rule.** The dialog is in front, so the prompt replaces it on the client (one dialog at a
  time). The dialog is held with no live keys; when the prompt ends it is shown again as a fresh frame. What the player had typed
  into it is lost, because vanilla cannot keep it.
- **A prompt asked from a button that ends its dialog** (`close` or `wait`). That dialog's keys are already spent. The hold keeps
  the spent instance only long enough to store the answer and run the resumed continuation; then the instance ends without being
  shown again, unless that continuation opened something or asked another question. For `wait`, the prompt is itself the server's
  response to the wait.
- **Retirement.** If the player's entity is retired during a prompt, the hold is discarded: nothing calls the reply, dismissal,
  restore or rule code from the retirement path. Row P therefore cannot simply call today's `PromptService.settle` there.

## 8. Why these are primitives

| Surface | U1: names a capability | U2: applies to | U3: composes with | U4: described by | U5: offline and failure boundary |
|---|---|---|---|---|---|
| `dialog` and its layout, body, input and client-action variants | display a screen, collect values | any pack, viewer and binding | text, sources, gates, `view.*` | the content type and its variant families | compiled with the shadow; unknown fields kept; an invalid definition is quarantined alone |
| `dialog.*` triggers | events of the view itself | any dialog; no use case is chosen | existing rules, conditions, actions and trace | trigger filters, `firedBy`, typed roots | no ambient listener; only a validated reply dispatches |
| `rerender`, opening, binding, `fallback` | show a view under stated conditions | any opened kind and target | the existing view verbs, keyed and session state, flows | the view facet, the common open declaration, the step schema | the shadow and a dry run show nothing; a refusal is explicit |
| The `materione:dialog` input method | ask for text | any prompt | the interpreter's park and resume | the input-method registry, with availability | one answer, a timeout, validation on the player's thread |
| Stored artwork and presets | an image source; parameterized content | GUI or dialog, first- or third-party packs | the glyph compiler; the preset resolver | asset and preset descriptions | a stale raster is never used, cycles are refused, nothing is executed |

Nothing here is named for a use case. Rules on join, report forms, confirmations and wizards are compositions in packs. The hold
and the reload checks are internal contracts, not more verbs.

**Bedrock forms, later.** A Bedrock host would map the same controls to the forms it supports and return the same typed answers
through the same validation, on the same thread. Unsupported parts are detected, and the fallback chosen, *before* opening: a
partial form that grants consent by leaving something out is never sent. A truly different native layout could become a new
variant, or a new view kind. #6 adds no Geyser policy, dependency or schedule.

**A fourth view kind** inherits navigation, gated opening, binding, history, `target:` and `key:`, dirty scheduling and read
contributions from the shared rows (views.md §20). It declares how it presents itself: it takes the whole screen (as a GUI does),
sits over a screen (as a dialog does), or takes no screen (as a HUD does). A map on a wall takes none; #452's HUD stays a
predicate kind, not something opened.

## 9. Placement and threads

| Module | Holds |
|---|---|
| `content` | The definition, independent of server version, and the variant descriptions. |
| `behavior` | The declared vocabulary and the compiler contracts. |
| `platform` | A port that loads on the floor: it takes immutable render data, returns bounded scalar replies, and offers `available`, `show` and `close`. It never depends upward on `plugin`. The bootstrap wiring injects it. |
| `modern` | The only module that links Paper's dialog builders, the click event and the new Adventure methods. It compiles on JDK 25 and emits `--release 21` (`modern/build.gradle.kts`). The isolation is checked in class descriptors and constant pools, not only in imports, and by a real boot on the floor. |
| `plugin` | The compiled runtime host, frame and offer validation, the gate context, rule dispatch and the view wiring. |

**Threads.**

- Compiling, hashing, compiling patterns, image work and file reads happen in the pipeline, never on a click.
- Capturing viewer state, evaluating live player-bound sources, building platform objects, showing, closing, changing the record
  and dispatching rules all happen on the viewer's thread through `SchedulingGateway`. Provider facts use the engine's existing
  read and thread classifications, never an arbitrary PlaceholderAPI call or entity read across regions.
- Another viewer's state is read from a snapshot, or reached by dispatching to that player.
- The click listener touches only the connection's bounded, thread-safe envelope and immutable data before scheduling.
- When scheduling fails, or the entity is retired, pending replies are discarded. Quitting or disabling the plugin invalidates the
  connection's epoch on its own.
- No region ever blocks waiting for a worker or for another viewer.

## 10. Capability, not version string

Today `PlatformDescriptors` advertises `DIALOGS` on every server, including the 1.21.4 floor. That is a bug. At startup, the
capability is granted only when the **operations this host actually uses** link: Paper's builders, the click listener, the game
connection, and Adventure's show and close. Individual variants added later are checked separately. A class name alone does not
prove the methods are compatible. Only installed, qualified adapters are published; a missing symbol is caught at the adapter's
boundary and its reason reported. Parsing, dry runs, round trips and editing need no linkage and no server objects, so all of them
work on 1.21.4.

**When a server cannot show dialogs:**

- The host's availability is reported once per applied pack (`MTR-0132`). It is not an authoring error.
- After the gate admits the player, `fallback:` runs in the same engine with the admitted binding, if the dialog has one;
  otherwise the open returns `FAILED` with a short reason for the player.
- A fallback's own failure is propagated. Literal fallback cycles are refused at load, and a bounded chain of visited opens
  travels with dynamic opens so a fallback cannot recurse forever.
- No fallback runs after a permission denial, a cancelled `dialog.opening` or a partial delivery.
- The author chooses the fallback: a GUI, a chat prompt, a message. Materione does not imitate a dialog with a chest, sniff the
  protocol, or detect Bedrock (owner answers Q1 and Q2). A server cannot claim to show dialogs just because its players' clients
  are new enough.

The same rule applies when the adapter supports dialogs but not a **required** variant: the player is never shown less than the
author asked them to agree to. Optional art falls back to its declared alternative. The preview and `/materione doctor` show
"valid on disk" and "can be shown on this server" separately.

## 11. Diagnostics (reserved, not yet emitted)

The codes are reserved in `scripts/checks/mtr-reserved.json` and are emitted from the rows that build them (§13.3).

| Code | Severity | Meaning, and what to do |
|---|---|---|
| `MTR-0132` | info | This server cannot show dialogs. Reported once per applied pack. Give the dialog a `fallback:`, or run a Paper build that can. |
| `MTR-0133` | warning | An admitted dialog could not be shown: unavailable and no fallback, a render or size bound exceeded, or the send failed. Names the dialog and the reason, never an input value. Fix the source or the host. |
| `MTR-0134` | error | An invalid layout or input, a missing required button, a duplicate key or id, an unsafe navigation or reference cycle, or a static bound exceeded. Points at the field; this resource is quarantined, not the pack. |
| `MTR-0135` | warning | An optional decorative body or asset is unavailable or unknown. Skipped or replaced by its alt text at that path; its bytes are kept. A required input, guard or rule is never skipped to make a dialog look valid. |
| `MTR-0136` | warning | A reply was refused: rate, key, identity, deadline, shape or field constraint. Aggregated at most once per player per minute, naming the reason and the declared key only. Nothing happens. |
| `MTR-0137` | info | The dialog's effective definition changed while it was shown; the old frame was retired and the player asked to reopen. Once per affected instance. |
| `MTR-0138` | warning | `rerender: on_change` on a dialog with an editable input: a re-send resets what the player entered (views.md's `MTR-V03`). Turn it off, or accept the loss. |
| `MTR-0139` | warning | A console or `op` command inserts text a player controls. The step still runs; `trusted_text: true` on it silences the warning, and `word(...)` inserts one safe word. Built by #508 for every host (logic.md §46); a dialog input (`input.*`) is player text. |

Existing codes keep their meanings: `MTR-0060` for an unavailable expression root, `MTR-0063` for an undeclared session
variable, `MTR-0105` for a missing static reference, `MTR-0131` for a key bound to a dialog that reads no keyed variable. Unknown
*fields* stay in the lossless tree; an unknown discriminator where a required variant belongs is an error, not a decorative field
to skip. A host whose required safety checks failed to compile, including a failed gate, is refused. A dry run returns the same
content diagnostics without allocating anything, creating a record, running a fallback or sending a packet.

## 12. Authoring

### 12.1 Studio and presets

**New → Dialog** offers Blank, Rules, Confirmation and Questionnaire.

- **Rules** asks for a title, the rule text, the button labels and what accepting unlocks. Before staging anything, it shows the
  result and a plain-language summary ("Until accepted: spectator. On accept: survival." for T28 below). A change of game mode is
  never a hidden engine default.
- **The Design view** shows the rendered order and native sizes, a Fields inspector generated from the variant descriptions,
  controls to add and reorder, source pickers, the reset warning of §7.2, and badges for capability and fallback.
- **Selecting a button** opens its rules, filtered, in the existing Logic tab. Creating a handler writes an ordinary rule.
  "Declare variable" is offered inline.
- **Script** is the real YAML. A variant the studio does not know is shown as a raw node, read-only in Design, with its
  diagnostic; editing its siblings does not rewrite it.
- **Browser preview** is an approximation with sample values. **Real preview** opens only saved and applied content, through the
  normal permissions, and its buttons have their normal effects; it is labelled that way. There is no "safe preview" that pretends
  a purchase did not happen.

**Presets are references, not templates pasted into the file.** They use the `preset` content type of
[backpack-preset.md](backpack-preset.md) §4.4. A host with no `mechanics:` list, such as a dialog, declares one with a single
field: `preset: {id: materione:confirmation, params: {...}}`.

- The preset resolves in the one shadow, before the effective required fields are validated.
- A preset contributes only ordinary host fields. A local scalar or layout field replaces the preset's; a local list replaces the
  preset's list rather than merging into it; behavior is appended, the author's first and then the preset's; two named flows with
  the same name fail. Presets do not expand recursively.
- The graph runs declaration → definition → referenced resources, and the preview shows inherited values as inherited.
- An item's preset spelling (`mechanics:`) does not change.
- The Rules starter stages the player variable, the dialog and the join rule in **one reviewed change**, using parameterized
  references for the parts the presets contribute (a preset for `dialog` and one for `rule` that share the acceptance variable
  and the dialog id). Nothing is hidden: a pack author could write §12.2 by hand.
- Pinning preset versions is still master §14.7's open question; the dialog primitives do not wait for it.

### 12.2 T28: the proposed corpus program

The current corpus file is a sketch that fails on purpose: `p.dialogs` and `dialogOpen` do not exist, and its buttons carry
`do:`. Row K replaces it with the program below; this docs PR does not.

"No accept, no play" needs a state in which an unaccepted player cannot play. A modal dialog alone is not that state: a modified
client can dismiss it. So the join rule first puts a player who has not accepted into **spectator**, then shows the rules.
**Accept** records the acceptance and returns the player to survival; **Leave**, or Escape (which presses Leave on a
confirmation), kicks. A player who has accepted is never touched again, so staff keep any game mode they set later. **No server
configuration is needed** (owner, 2026-11-30).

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
const wait = m.actions.runCommand({ as: "console", command: "minecraft:gamemode spectator ${player.name}" });
const play = m.actions.runCommand({ as: "console", command: "minecraft:gamemode survival ${player.name}" });
const kick = m.actions.runCommand({ as: "console", command: "minecraft:kick ${player.name} Rules not accepted" });

rules.rules.add(m.triggers.dialogSubmit({ button: "accept" }), () => ({
  do: [m.actions.setVar({ var: accepted, value: m.expr`true` }), play],
}));
rules.rules.add(m.triggers.dialogSubmit({ button: "leave" }), () => ({ do: [kick] }));

const gate = p.rules.create("rules_gate", { description: "Players who have not accepted the rules wait in spectator" });
gate.rules.add(m.triggers.playerJoin(), () => ({
  do: [
    m.steps.if(m.expr`!${accepted}`, { else: [m.steps.stop()] }),
    wait,
    m.steps.require([m.actions.viewOpen({ view: rules })], { else: [kick] }),
  ],
}));
```

- **Only a validated Accept press** (§6) writes the flag. Quitting writes nothing, so the player is asked again on the next
  join; a returning player is recognized by the flag, not by `player.first_join`.
- **If the dialog cannot be shown,** `require` fails and the player is kicked rather than left to play.
- **The commands insert only `${player.name}`,** a server fact, never anything a player typed, so `MTR-0139` (#508) does not apply.
- **What the program cannot check.** `run_command` reports success whether or not the command worked (#507), so the program
  cannot notice a game-mode command that failed; the dialog still blocks an unmodified client. A server that wants to close that
  gap adds a timer rule (#332) that puts unaccepted players back into spectator every few seconds; the benchmark program does not
  need it.
- **No greeting.** `p.rules.create` starts from an empty rule document; until #506 it also carried the editor's starter rule,
  which greeted every player on join.

**Row K's exit.** The program stages three creates (the variable, the dialog, the rule document), their fields and three
`addRule` edits; the sandbox cannot apply them. Row K passes only when this corpus program type-checks, stages, seals and replays
through the real server's dry run with no diagnostic. Both the **logic editor** and the **transaction's behavior validator** must
find the dialog host from the registered type: accepting a create but skipping its rules would be a false pass. Negative control:
the SDK refuses `player.join` on this dialog, and the same rule injected below the SDK gets the compiler's wrong-host diagnostic
rather than a clean dry run. Real admission on a live server (spectator, then survival) is row S's exit, tested by
`dialogs.rules-admission`. **T28 does not pass on `main` today.**

## 13. Build and evidence

### 13.1 Acceptance tests

| Area | What the tests establish |
|---|---|
| Files and SDK | Untouched saves are byte-identical (comments, quotes, YAML 1.1 booleans, unknown fields and variants); editing one field changes only that field; compiled frames and offers are golden, without random bytes; graph and fallback diagnostics; deterministic glyph output for the pack. Registry and demo snapshots, the generated `.d.ts`, negative type cases, staged operations and the dry-run replay. No registry from an older plugin is required to know the new schema. |
| Reply validation | A pure validator with a virtual clock and gateway: a reply from another player, a stale connection, nonce or definition, a replacement during the hop, missing, extra, nested, oversized or mistyped fields, a hidden control, duplicate ids, a legitimate slider endpoint, Unicode in a multiline box, a replay, a timeout, a failure and retirement. A property test: no invalid reply ever dispatches. Inserted text is checked through variables, PlaceholderAPI, legacy colors and a second template, so no path turns data into formatting. No fake exploit client is needed. |
| Lifecycle | Gate parity; the order of denial and fallback; re-entrant opening and closing; a failed delivery; recovery from `wait`; closing only the current instance; a GUI and a dialog with the same id; **a dialog over a GUI with items in its input slots, closed, cancelled, escaped, expired and backed out of: the same GUI returns with the same items, and clicks on the held window are refused**; a dialog that opens a GUI replaces the held GUI; a prompt that interrupts; no keys in snapshots. Two viewers on different regions bound to one key converge independently. V2's unchanged, changed and explicit render cases on the real dialog kind. |
| Budgets (targets, not measurements) | A median of at most 1 ms to build a bounded 32-input, 64-button frame and its offer on the player's thread, with stub providers (the host mapping and send reported separately); a median of at most 50 µs for the bounded projection of an accepted reply before the hop; an unknown nonce dropped in constant time, rate-limited, without touching the payload. Measured with realistic multibyte and maximum-size data, through unload and reload, and the idle memory per instance. |

### 13.2 QA catalog to ship

The entries go in `qa/catalog/dialogs.mjs` **with the behavior they test**; this design PR adds none, because an entry for
missing behavior would be a fake pass. Each entry sets up and resets its own fixture; `dependsOn` is used only where another
failure would invalidate the evidence. Each `covers` lists the fixture and the dialog host, validator, view or studio files it
exercises. The [QA charter](../../qa/README.md) separates `auto` and `visual` tests (separate ids); blessing happens on `main` only.

| Catalog id | Mode | What it shows |
|---|---|---|
| `dialogs.rules-admission` | auto | The T28 fixture: a fresh join is in spectator with the rules shown; Leave kicks, and a rejoin asks again; Accept writes the flag and puts the player in survival; the next join shows no dialog and leaves the game mode alone. Assert the real game mode. No other path writes the flag. |
| `dialogs.over-gui` | auto | From a GUI with an item in an input slot, a button opens a confirmation. While it is up, the item stays in its slot and the inventory is unchanged. No and Escape return to the same GUI with the item; Yes runs its rule. |
| `dialogs.native-controls` | visual | A notice with an item, a confirmation, and a four-control form with a tooltip and a multiline box, at two GUI scales. Screenshots, not "it opened". |
| `dialogs.report-submit` | auto | Open from a host, change all four controls, submit; assert the typed values and exactly one rule marker. |
| `dialogs.source-navigation` | auto | A `dialog_list` cannot enter a gated target; a source button routes the entry that was displayed, even after the list reorders; a wizard forwards its arguments, and Back restores its session. |
| `dialogs.resend` | auto | Edit every control; an automatic wake with nothing changed keeps the edits; change only the data behind an offered entry, then refresh explicitly; assert the reset and the rotated keys through a test observer, never by logging secrets. |
| `dialogs.prompt-return` | auto | A dialog prompt from a GUI with a declared session value and an item in an input slot: the answer resumes once, on the same window, with the item in place; a timeout or a replacement never brings back an old window or duplicates an item. |
| `dialogs.images` | visual | The same stored HTML asset in a dialog and a GUI, an uploaded raster, and the missing case with alt text; screenshots with the real pack font. |
| `dialogs.studio-rules` | visual | From an empty pack to the Rules preset's summary and the filtered Logic tab; capture the preview and where Problems points. |

The fallback on the 1.21.4 floor belongs in a **headless 1.21.4 harness test**, not in the 26.x client catalog. Refusing a
reply from another connection, and two players bound to one key, belong in adapter tests and a two-player harness test: one
client is not evidence about two regions.

### 13.3 Implementation rows

A row's dependencies must be merged before it is. Sizes and agents follow the delegation policy used in views.md §13: senior
or cross-cutting work on Sonnet at high effort, regular implementation on Haiku.

| Row | Depends on | Delivers, and its exit | Size | Agent |
|---|---|---|---|---|
| G | — | **Built** (#479): `OpenSpecGate` and its parity test. Views V0 to V5 are built too. | — | — |
| C | — | The capability fix of §10: link-based detection, an isolated adapter load, a boot on the floor, linkage tests against the oldest and newest supported APIs, refusal of a missing member. | S | Haiku |
| R1 | — | Platform probes that need no Materione dialog, using vanilla `/dialog` on the probe: with a GUI open, showing a dialog fires no `InventoryCloseEvent` on the server and the client sends no container close; the client returns to the container after a button, Escape and `dialog clear`; what closing the container under a dialog does to the dialog; Escape and No; re-send. Results recorded in §2. Gates the hold in row N. | S | Haiku |
| M1 | — | Generic descriptions of discriminated objects and of union-valued context maps, and the generator for both, proven with a synthetic second family. No hand-written SDK. | M | Sonnet, high |
| M2 | M1 | The dialog type registered: confirmation layout and text body, the reserved trigger made a live schema, the gate and fallback compiler, positive and negative rules, a minimal scaffold, round trip and dry run. | M | Haiku |
| K | M2 | **The first T28 pass**: the program of §12.2 in the corpus, its expected operations, real logic edits and host-aware behavior validation on replay, including the wrong-host diagnostic. Passes on a host that renders nothing; needs no art, studio or keyed runtime. | S | Haiku |
| N | G, R1 | The shared front-view rules of views.md §20: replace or hold, Back through a hold, read contributions from every kind, the view services moved above the GUI stack. Proven on the GUI and a test kind that sits over it: Back, re-entrancy, held input refused, items kept. | L | Sonnet, high |
| A | M2 | The immutable frame and offer, and the bounded state machine for validation, rate, deadline and revision. Tested with a fake clock and a replacement during the hop. | M | Sonnet, high |
| H | C, A | The modern host for confirmation and notice: bounded arrival and the hand-off to the player's thread. Method linkage tested on the real supported APIs, an inline build, a submit; no listener on the floor. | M | Sonnet, high |
| S | N, H, K | **The first playable T28**: the gated open, the submit, close, `wait` and fallback lifecycle, reload, target, key and session, a dialog over a GUI, `dialogs.rules-admission`, `dialogs.over-gui`, and the floor fallback. Tests that an unaccepted player is never admitted when a command or the dialog fails, and that a real game-mode change happens on success. | L | Sonnet, high |
| F1 | A, S | The four input codecs and their fields, text and item bodies, every boundary, and #6's exit: an NPC-style form drives a typed rule. | M | Haiku |
| F2 | F1 | The remaining layouts, client actions, dynamic buttons and options, safe inline dialogs and the gated list. Extends the host and the goldens. | M | Haiku |
| R2 | H | Qualification of Materione's host on the client and on Folia (§2): Escape and No, re-send, recovery from `wait`, the hand-off from a container. Builds and screenshots recorded. | S | Haiku |
| V | F2, R2 | Reactive and explicit refresh, including changes to the offer alone, `MTR-0138`, selector and performance tests. | S | Haiku |
| P | S, R2, F1 | The input method: hold, reply and restore, and the prompt QA entry. | M | Sonnet, high |
| W | F2 | The studio generated from the registry, Design and Logic linked, YAML, an honest preview and fallback, the preset-first flow (preset declarations wait for the shared resolver in row T). | L | Sonnet, high |
| T | M2, the shared preset type and resolver (backpack-preset.md row T and resolution) | Preset references on hosts without `mechanics:`, merge, graph and override tests; built-in Rules, Confirmation and Questionnaire content; the first-run browser journey with W. Row K never waits for presets. | M | Sonnet, high |
| I | R2, F1 | The bitmap body through the existing pack compiler, with alt text, deterministic glyph allocation and a real visual test. | M | Haiku |
| X | I, W | Stored, inert HTML and CSS as an image source, rasterized and cached by the browser for both GUIs and dialogs (§14); diagnostics for stale or externally edited sources; sandbox tests. | M | Sonnet, high |
| Q | all | The rest of the catalog and the showcase, the cost and client-matrix runs, the as-built docs and the issue's scope. No ledger blessing on a branch. | S | Haiku |

The privileged-command warning that an earlier draft placed here as row L is now #508; no dialog row depends on it.

## 14. The bar: mcgui

[mcgui's README](https://github.com/resourcepack-ai/mcgui/blob/f1e7573f4480a8e544682dd57dac7d0c490b745e/README.md) describes a
different instrument: a map canvas that shows static HTML and CSS, on a wall or full screen. This compares documented
capabilities; it does not test its editor or make claims about its security, and reuses none of its code or assets.

| The author's job | mcgui | What this design must show |
|---|---|---|
| Collect an answer and act on it | Pointer widgets with commands and events; its README excludes typing into inputs | Native editable multiline text, sliders, checkboxes and choices; options checked against what this viewer was offered; typed, declared state; any flow of the engine. `dialogs.report-submit` shows the difference. |
| Make a branded, navigable screen | Rich CSS layout, images, animation, hover, cursors and navigation | Native controls, navigation gated by the server, item sources, an image body in the pack's font. The browser can design or import a static HTML/CSS header. **Not parity** for live CSS reflow, arbitrary hit areas, animated maps, cursor control or key bindings, and none of those is faked with buttons. |
| Ship it and keep it working | Pages and imports; maps with an optional generated pack; shader and version limits, per its README | Core forms need no custom font, no camera lock and no map shader. The same staged edits, references, validation and live trace as the rest of the pack. No claim of universal shader compatibility. Pixels on a wall or full screen belong to #453. |

**HTML is an asset, not a browser in the server.** The authored HTML and CSS are stored unchanged (owner answer Q8). The editor
rasterizes them in an isolated context with scripts, navigation, external network and URLs, forms and active SVG disabled; bounded
local pack assets are allowed by resolved id, and pixels, fonts, time and memory are limited. The derived PNG is keyed by the
source **and** the referenced assets' bytes, the dimensions and the rasterizer's version, not by the HTML alone. The asset and its
derivative are staged together. When compiling, the server checks the cache key and the raster's size limits; it cannot prove the
pixels match the HTML without rendering it. HTML is never executed and stale art is never used silently: a source edited outside
the studio gets a diagnostic ("open in the studio and regenerate") and its alt text. Pack bytes are deterministic for a given
accepted raster; different browsers are not claimed to produce identical pixels.

## 15. Decisions this design takes, and what changed from #451

Each decision is reversible by the owner.

| # | Decision | Why |
|---|---|---|
| 1 | **A reply presses one offered control, routed by a random key per button per frame.** Changing what a button does invalidates its old key, even if its label looks the same. (#451 used one token per dialog session, a button index, and a reload fingerprint over the inputs only.) | A button's meaning must survive list reorders, replacement and reload. |
| 2 | **Layouts, bodies, inputs and client actions are registered variant families with one generic schema** (#451: fixed enums). | A new vanilla widget is one registry entry, not three coordinated enums; the editor and the SDK follow automatically. |
| 3 | **Buttons carry ids; behavior lives in rules filtered by button.** No inline `do:` on a button. | One place for logic, visible in the Logic tab, with the engine's filters and trace. |
| 4 | **A dialog over a GUI holds the GUI**; Back from the first dialog returns to it, and a prompt uses the same hold (owner, 2026-11-30). | The player keeps their items; the server keeps custody either way (§7.3). |
| 5 | **Escape is not a close reason; `expired` is.** Each instance has a deadline. | The client does not report Escape (§2); a deadline bounds what the server keeps. |
| 6 | **The capability is detected by linking the operations used** (#451: by class presence). | The 1.21.6 Paper API has no dialog classes while the client has dialogs (§2). |
| 7 | **T28's first pass is a dry run (row K), separate from live admission (row S).** | The benchmark measures composition, not rendering or art. |
| 8 | **T28 needs no server configuration** (owner, 2026-11-30). The program itself holds an unaccepted player in spectator. | The program must express the whole behavior; a server setting it cannot write is not a composition. |
| 9 | **Player text in console commands is a warning with an opt-in, in #508** (owner, 2026-11-30). An earlier draft refused the step. | Allow as much as possible, make the risk visible, let the author decide. The rule is engine-wide, so it is not a dialog row. |
| 10 | **`dialog_list` compiles to gated server navigation**, as in #451. | A target's permission and requirement must still apply. |
| 11 | **`pause` defaults to `false`; `after_action` defaults to `close`.** | A server is never paused; closing is what most authors expect. |
| 12 | **Kept from #451:** server links from the server, display-only client navigation, `fallback:`, opt-in reactive dialogs, art in the pack's font, stored HTML with a derived PNG. | They were right. No owner answer is reversed. |

## 16. Owner decisions

### 16.1 Answers to #451 (2026-11-19), carried forward

| # | Answer | In this design |
|---|---|---|
| Q1 | Send dialogs to every client on a capable server; older clients are the server owner's concern. | No ViaVersion lookup, no per-client downgrade. |
| Q2 | No Bedrock yet. | §8 describes a seam only; master §14.3 stays open. |
| Q3 | No client `run_command` or `dynamic/run_command`. | Server flows only; `suggest_command` runs nothing. |
| Q4 | `dialog.submit` reaches only the dialog's host. | `firedBy: dialog`, never forwarded to `rule` documents. |
| **Q5 (open)** | Pause-menu additions and Quick Actions? | **Recommended: defer**, not reject. Later, an option would declare them as registry tags at startup, restart-required like paintings, with their registry sync and admission qualified separately. Per-player keys or gated inline content never go into the public registry sent at join; such a button opens its dialog through an authenticated server route. The tag and restart behavior were not probed in this revision. |
| Q6 | Allocate the codes after the HUD's. | The HUD's block is reserved; this design took `MTR-0132` to `MTR-0139` from `--next-mtr`. |
| Q7 | Design the views first. | Done (views.md). What dialogs need from every kind is in views.md §20, not in a parallel stack. |
| Q8 | Keep the HTML; derive the PNG when needed. | §14, shared with GUI images. |
| Q9 | Track map canvases separately. | #453. |

views.md §14.1 also stands: session state declared per instance (and kept by Back), shared data by key only, one verb set,
an internal SPI with a public facet, separate milestones, GUIs reactive by default with no legacy switch, and dialogs reactive only
when the author opts in, with the safeguards for editable inputs.

### 16.2 The owner's review of this design (2026-11-30)

| Point | Decision | Where |
|---|---|---|
| A dialog opened over a GUI | Keep the GUI underneath, with its items, instead of closing it and reopening a fresh one on Back. | §7.3, views.md §20 |
| T28's admission | Expressible in the program alone; no `server.properties` change. | §12.2 |
| Player text inserted into console commands | A load warning with an explicit opt-in, not a refused step; built for every host in #508. | §6.3, §11 |
| Bugs found while designing | Filed as #506 (code-mode creates carry the editor's starter behavior) and #507 (`run_command` reports success for console and `op` senders even when the command failed). | §12.2 |

No decision here touches money, licensing, Geyser timing or a public API.
