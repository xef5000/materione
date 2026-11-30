# The agent benchmark: 29 feature tasks, written as code-mode programs (#320, D12, D13)

> **Scope.** [#320](https://github.com/xef5000/materione/issues/320) asks for a benchmark of 20 to 30 realistic feature tasks.
> [D12](../architecture.md#31-d12-in-full) makes that benchmark the regression suite of "primitives, not features", and
> [D13](../architecture.md#32-d13-in-full) says how a gap shows up: as a **type error** in the agent's program
> ([`codemode.md`](codemode.md) §9.2). This document is the benchmark, run **on paper**: the tasks (§2), the program each one needs
> against the SDK shape of codemode.md §3 with every line that fails on today's surface (§3), the tally of failures per missing
> primitive and the ranking that follows (§4), the answer to "is a separate logic DSL still needed" (§5), what writing 29 programs
> taught about the SDK itself (§6), and the sequence of M6.5 (§7).
>
> **Status.** **Machine-verified corpus in CI (#349).** All 29 benchmark tasks (`T01`–`T29`), 5 follow-ups (`F1`–`F5`), and 3
> corpus-only programs (`C01`–`C03`) live in `fixtures/codemode/corpus/`, compiled by the real TypeScript checker against the
> generated SDK (`webui/test/codemode-compile.spec.ts`, `codemode-typecheck.spec.ts`), executed to staged operation lists
> (`webui/test/codemode-core.spec.ts`), replayed through the real server's `authoring.transaction` dry run (`CodemodeReplayTest`),
> and tallied against this document by `scripts/benchmark/corpus-report.mjs --check`. The measured run, code mode against a
> tool-per-operation baseline, is §7.2 (2026-11-21).
>
> **Traceability.**
>
> | Decision or rule | How this doc applies it |
> |---|---|
> | D12 | A task that needs engine surface that does not exist fails on a named primitive (§3), never on a missing feature. The ranking of §4 proposes primitives only; each passes U1 to U5 or is not proposed. |
> | D13 | Every task is one or more one-shot TypeScript programs that stage authoring operations. No task is solved by a workaround that fakes a primitive in content (codemode.md §6 rule 2). |
> | D4, §5.6 | The stored behavior language stays the one ECA flow model, with one schema. §5 says why no second language is added. |
> | D1 | Every program's output is YAML in one pack. No task stores a program. |
> | D5 | Every proposed primitive is a registry entry with self-description, which is what makes it appear in the SDK with no SDK code. |
> | Roadmap M6.5 | "The primitives the slice needs are chosen by the benchmark, not by completeness": §4 is that choice. |

---

## 1. Method

1. **A task is a prompt a server owner would type**, in the style of #320's Bloodfang example. The 29 tasks cover #320's list
   (custom weapons, GUIs, progression, shops, mobs, furniture interactions) and D12's `/trade`.
2. **For each task, the program is written the way an agent would write it** against codemode.md §3: `m.pack`, typed `create`
   calls, `rules.add({on, if, do})`, `m.triggers`, `m.actions`, `m.conditions`, `m.expr`, `m.ref`, `m.presets`, `m.summary`.
3. **A line that uses surface no registry holds today is marked `✗`** with the TypeScript error the generated surface would give
   and a **gap id** (§4.1). A program with no `✗` **passes**: it type-checks against today's registries. Passing on paper is not
   passing in a dry run; that is the corpus's job once #337 and #341 exist.
4. **The strict rule (codemode.md §6 rule 2).** A task fails if the honest program needs a missing primitive, even when a
   workaround exists (a `run_command` to another plugin, a global variable used as a session map). A workaround that is itself
   a plain composition of shipped primitives is *not* a fake and counts as a pass (T16 is the example).
5. **Verdicts.** **Pass** (no `✗`), **Partial** (the feature's core passes; a stated clause fails), **Fail** (the core fails).

**What today's surface is** (from primitives.md §4, checked against the registrations):

| Kind | Shipped |
|---|---|
| Content types | `item`, `block`, `furniture`, `glyph`, `sound`, `painting`, `effect`, `recipe`, `gui`, `currency`, `variable`, `rule` (since #327) |
| Mechanics | `commands`, `food`, `durability`, `soulbound`, `backpack` |
| Triggers (live) | `click`, `break`, `place`, `interact`, `equip`, `unequip`, `drop`, `pickup`, `consume`, `damage` (durability), `death` (the carrier dies); since #327 `entity.hit`, `entity.kill`, `player.hurt`, `player.join`, `player.quit`, `player.respawn`, `player.death`; `gui.opening`, `gui.open`, `gui.close`, `gui.click`, `gui.click_outside`, `gui.click_inventory`, `gui.slot_change`, `gui.tick`, `gui.page`; since #332 `every`, `schedule` for rule documents |
| Actions | `run_command`, `message`, `broadcast`, `actionbar`, `title`, `chat`, `sound`, `stop_sound`, `potion`, `teleport`, `cancel`, `give_item`, `take_item`, `give_exp`, `take_exp`, `set_var`, `prompt`, `custody.consume`, `custody.transfer`, `give_money`, `take_money`, `give_permission`, `take_permission`, `connect`, `view.open`, `view.close`, `view.back`, `view.refresh`, `gui.page`, `gui.slot_item` |
| Conditions | `has_permission`, `has_money`, `has_exp`, `has_item`, `has_item_space`, `is_near`, `in_world`, `in_view`, `var`, `slot_has` |
| Flow steps | action, `if`, `require`, `wait`, `stop`, `call` (same resource), `choose`; rule options `id`, `cooldown`, `charges`, `per`; action options `chance`, `delay` (there is no rule-level `chance`) |
| Variables | scopes `local`, `session`, `player`, `server`, `item`; types `number`, `string`, `boolean` |
| GUI | components `panel`, `image`, `paint`, `text`, `button`, `item`, `slots`, `list`; the `open:` block (commands, typed args, permission, requirement) |

---

## 2. The tasks

| # | Task (the prompt, shortened) | Area | Verdict | Fails on |
|---|---|---|---|---|
| T01 | **Bloodfang sword** (#320): custom model, bleed on hit scaled by level, XP from kills to level 5, sneak-right-click GUI with a 500-coin upgrade, `rpg.weapons` only | weapon, progression, GUI | Pass (#327, #329, #331, #333) | |
| T02 | **`/trade <player>`** (D12): request, accept, shared two-player window, atomic swap, expiry | command, GUI, custody | Pass (#330, #331, #333, #334, #335 V4 and V5) | |
| T03 | **Backpack**: a 3-row backpack item that keeps its contents | item | Pass (preset route) | by-hand route: CUSTODY |
| T04 | **Kits**: `/kits` menu with Starter (once) and Daily (every 24 h) | GUI, items | Pass (#328) | |
| T05 | **Healing wand**: right-click heals 4 hearts, 30 s cooldown, tells the time left | ability | Pass (#328) | |
| T06 | **Quest**: kill 10 zombies, get 100 coins and a trophy; progress in `/quests` | progression | Pass (#327) | |
| T07 | **Daily reward**: `/daily`, one claim per day, a streak that resets if a day is missed | GUI, progression | Pass (#328) | |
| T08 | **Shop**: `/shop` with buy and sell for coins | GUI, economy | Pass | |
| T09 | **Warp menu**: `/warps` with spawn, mines, arena, and a link to the survival server | GUI | Pass | |
| T10 | **Welcome**: greet players on join; first join gets the starter kit and a broadcast | server | Pass (#327) | |
| T11 | **Golden berry**: food that gives regeneration and speed for 5 s | item | Pass | |
| T12 | **Lifesteal dagger**: heal the wielder for 20% of the damage dealt | weapon | Pass (#329) | |
| T13 | **Excavator pickaxe**: mines a 3x3 area | tool | Pass (#329) | |
| T14 | **Dash blade**: right-click launches the player forward with a particle trail, 5 s cooldown | ability | Pass (#329) | |
| T15 | **Mob drop**: zombies have a 5% chance to drop a Rotten Heart | mobs | Pass (#327) | |
| T16 | **Crate**: a placed crate opened with a key gives one of five weighted rewards and announces rare ones | furniture | Pass | |
| T17 | **Leaderboard**: `/top` shows the ten players with the most kills | GUI, progression | Fail | QUERY |
| T18 | **Player vaults**: `/pv <1-3>` opens private storage that persists | GUI, custody | Pass (#334) | |
| T19 | **Vending machine**: a furniture that opens a shop when right-clicked | furniture | Pass | |
| T20 | **Mana and a fire wand**: mana regenerates to 100, shows as a HUD bar, the wand spends 20 to shoot a fireball | ability, HUD | Fail | VIEW |
| T21 | **`/pay <player> <amount>`** | command, economy | Pass (#464) | |
| T22 | **Arena region**: entering `arena` gives the PvP kit, leaving removes it | integration | Fail | PROVIDER |
| T23 | **Rank-up**: `/rankup` pays 10 000 coins for the next rank and announces it | GUI, economy | Pass | |
| T24 | **Ruby ore**: a custom block that drops a ruby and 5 XP, 10% chance of a second ruby | block | Pass | |
| T25 | **Miner's heirloom**: a pickaxe with 2 000 durability that is kept on death | item | Pass | |
| T26 | **Announcements**: every 5 minutes broadcast the next of four tips | server | Pass (#332) | |
| T27 | **`/discord`**: prints the invite link | command | Pass (#330) | |
| T28 | **Rules on first join**: a dialog with the rules and an Accept button; no accept, no play | dialog | Fail | VIEW |
| T29 | **Forge**: put a ruby sword and 3 rubies in, pay 200 coins, get the refined sword | GUI, custody | Pass | |

**25 pass, 0 partial, 4 fail** after #327 (rules without a host and entity/player triggers, logic.md §37), #328 (the clock:
`now()`, `today()`, and `on_cooldown` with `${cooldown.remaining}`), #329 (the entity and world verbs, logic.md §41), #330 (commands as
content, logic.md §40), #464 (the money amount as an expression, logic.md §42), #332 (scheduled triggers, logic.md §44) and #333
step 1 (item-held state, logic.md §38), then #499 (#333 step 2, the open key) and #335 rows V4 and V5 (a view opened for another
player and bound to a key, views.md §19): T04, T05 and T07 flipped to Pass alongside T06, T10 and T15, T12, T13 and T14 with #329,
T27 with #330, T21 with #464, T26 with #332, T01 with #333, and T02 with V4 and V5. The count was 10, 2 and 17 when the page was
written, 13, 2 and 14 after #327, 16, 13 before #329 and #330, 20, 9 before #464, 21, 8 before #332, 22, 7 before #333 step 1, and
24, 5 before V4 and V5.
"Fails on" lists what the honest program needs, not everything that
would be nice.

**The follow-up set** (#320: "five follow-up change requests succeed without regressions"), applied to T01 after it is built (and
verified in `fixtures/codemode/corpus/f01-*`–`f05-*`, with `F3` and `F4` pre-seeded on an item-scoped Bloodfang world):

| # | Follow-up | Program shape | Verdict |
|---|---|---|---|
| F1 | "Make bleed stack up to 3 times" | one variable held by the *struck entity*, one changed rule | Fail: STATE (entity holder) |
| F2 | "Show the level in the sword's lore" | one step that edits the held stack | Pass (#329: `stack.edit`) |
| F3 | "The upgrade costs 500 times the level" | one `setFields` on the button's rule | Pass |
| F4 | "Rename the permission to `rpg.bloodfang`" | `findReferences`, then `setFields` on each hit | Pass |
| F5 | "Level 5 swords emit red particles when held" | one rule on `equip` with a repeating particle | Fail: TIMER (`particle` exists since #329; the generic timer has no item-held context) |

---

## 3. The programs

Conventions: `const p = m.pack("bench")`. A `✗` comment is the error the generated surface would give. Lines without one
type-check against today's registries. Summaries (`m.summary`) are omitted where they add nothing.

### T01 Bloodfang sword — Pass (#327, #329, #331, #333)

The program is codemode.md §9.1:

```ts
const level = p.variables.create("bloodfang_level", { scope: "item", type: "number", default: 1 });
sword.rules.add({
  on: m.triggers.entityHit,
  do: [ m.actions.potion({
    type: "wither", duration: 100, amplifier: m.expr`${level} - 1`, target: "event.target"
  }) ],
});
sword.rules.add({ on: m.triggers.entityKill, do: [ m.actions.setVar(xp, { op: "add", value: m.expr`10` }) ] });
```

The item, model reference, combat triggers, GUI, money gate, sneak-right-click rule and permission checks all pass.
The bleed is written with the shipped `potion` verb aimed at the struck entity (`target: event.target`, #331, logic.md §39), so it
needs no new damage verb. `scope: "item"` makes level and XP stack-local; `entity.hit` and `entity.kill` supply that stack, and
`view.open` carries it into the GUI so `vars.item.bench.*` is the same value in render and click rules. The mock corpus accepts the
task first turn with both the in-memory and JVM oracles, and the fixture's live Paper path opens the GUI and writes the held stack.

### T02 `/trade <player>` — Pass (#330, #331, #333 step 2, #334, #335 V4 and V5)

The program is codemode.md §9.2: five errors when it was written (three since #330), one per need of primitives.md §3 (`p.commands`, keyed state with a TTL, a view
for two viewers, `message` to the other player, `transfer` between holders). Since #331 `message` to the other player is
`target: { arg: "target" }`, since #330 the commands themselves (`p.commands.create(...)` with a typed `player` argument), since #334
the source/destination shape of `custody.transfer` and its joint decision, and since #499 (#333 step 2) a `scope: keyed` variable with a
`ttl:`. Since #335 rows V4 and V5 (views.md §19) the shared window passes too, and so does the task. A trade is a key, the name of the
player who asked:

```ts
const request = p.variables.create("trade_request", { scope: "keyed", key: "${player.name}", type: "string", ttl: "30s" });
// /trade <target>: the request (it forgets itself after 30 s: the expiry) and a message to the player asked
m.actions.setVar({ var: request, value: "${args.target}" }),
// /tradeaccept <from>: one window for both, opened with the asker's key; the second open is for the other player
m.steps.require([
  m.actions.viewOpen({ view: trade, key: "${args.from}", args: { with: "${args.from}" } }),
  m.actions.viewOpen({ view: trade, key: "${args.from}", args: { with: "${player.name}" }, target: { arg: "from" } }),
], { else: [m.actions.message("<red>No trade request from ${args.from}.")] }),
```

The window's `open:` requirement reads the request under the window's key, so only the asker and the player asked open it, and only
while the request stands. Its confirm rule sets each side's flag (keyed variables of the same trade), and once both are set moves the
offer with `custody.transfer` and closes the other side's window with `view.close` and a `target:`. Because both windows are opened with
the same key, every keyed read and write in them names that trade, and a write from either re-renders both. Nothing in the engine is
named for a trade. Writing it showed one engine bug, fixed with V5: the `variables/` scaffold a code-mode create starts from wrote
`default: 0`, which a `string` or `boolean` declaration with no default of its own then failed to parse as (`MTR-0008`).

### T03 Backpack — Pass by the preset route; the by-hand route fails (CUSTODY)

```ts
p.items.create("traveler_pack", {
  material: "leather", display_name: "Traveler's Pack",
  mechanics: [ m.mechanics.backpack({ rows: 3, title: "Traveler's Pack" }) ],
});
```

Passes: `backpack` is a registered mechanic with a schema, so it is generated. It is also class F in the audit
(primitives.md §4.2) and becomes the first preset (#304); the program text changes from `mechanics: [m.mechanics.backpack(..)]`
to `m.presets.backpack(item, {..})` only if the owner picks a generic spelling (master §14.7 (i)). **The by-hand rule (R4) is
not met today**: an agent that writes the same behavior from primitives needs custody held by a stack:

```ts
const store = p.custody.create("pack_store", { holder: "item", slots: 27 });
//              ^^^^^^^ ✗ TS2339 'custody' does not exist on type 'PackWriter'                                   [CUSTODY]
```

### T04 Kits — Pass (#328)

```ts
const claimed = p.variables.create("kit_starter_claimed", { scope: "player", type: "boolean", default: false });
const daily   = p.variables.create("kit_daily_at",        { scope: "player", type: "number",  default: 0 });
const kits = { starter: ["stone_sword", "bread"], daily: ["golden_apple", "experience_bottle"] };

const menu = p.guis.create("kits", { container: "chest_3", title: "Kits", open: { commands: ["kits"] } });
menu.layers.addButton({ slot: 11, item: "minecraft:stone_sword", name: "Starter kit", rules: [{
  on: m.triggers.guiClick,
  do: [ m.steps.if(m.conditions.var(claimed, "==", false), { else: [ m.actions.message("<red>Already claimed."), m.steps.stop() ] }),
        ...kits.starter.map(id => m.actions.giveItem({ item: `minecraft:${id}`, amount: 1 })),   // an authoring-time loop
        m.actions.setVar(claimed, { op: "set", value: true }) ],
}]});
menu.layers.addButton({ slot: 15, item: "minecraft:golden_apple", name: "Daily kit", rules: [{
  on: m.triggers.guiClick,
  if: m.expr`now() - ${daily} >= 86400`,
  //         ^^^ ✗ MTR (stage): unknown function 'now'; the expression functions have no clock                   [TIME]
  do: [ ...kits.daily.map(id => m.actions.giveItem({ item: `minecraft:${id}`, amount: 1 })),
        m.actions.setVar(daily, { op: "set", value: m.expr`now()` }) ],                           // ✗ same      [TIME]
}]});
```

The menu, the once-only kit and the item loop pass. "Every 24 hours" cannot be said: a rule's `cooldown` is a debounce in
milliseconds held in memory, not a persistent timestamp, and no expression function reads a clock. `/kit starter` as a direct
command (no menu) would add CMD; the prompt asked for a menu, and a GUI's `open:` block covers it.

### T05 Healing wand — Pass (#328)

```ts
const wand = p.items.create("healing_wand", { material: "blaze_rod", display_name: "<green>Healing Wand" });
wand.rules.add({
  on: m.triggers.click({ detail: "right" }), cooldown: 30_000,
  do: [ m.actions.potion({ effect: "instant_health", amplifier: 1 }), m.actions.sound("entity.player.levelup") ],
  onCooldown: [ m.actions.actionbar(m.expr`"Ready in " + cooldown.remaining + "s"`) ],
  // ^^^^^^^^^ ✗ TS2353 'onCooldown' does not exist in type 'RuleOptions'; nothing exposes a cooldown's remaining time [TIME]
});
```

The ability and its cooldown pass. "Tells the time left" does not: a blocked run is silent and the remaining time is not a
context variable. With a clock this is one player variable and one expression, the same shape as T04.

### T06 Quest — Pass (#327)

```ts
const kills = p.variables.create("quest_zombies", { scope: "player", type: "number", default: 0 });
const done  = p.variables.create("quest_zombies_done", { scope: "player", type: "boolean", default: false });
const trophy = p.items.create("zombie_trophy", { material: "zombie_head", display_name: "<gold>Zombie Slayer" });

p.rules.create("quest_zombies", {                                      // a `rule` document: rules/quest_zombies.yml
  on: m.triggers.entityKill({ type: "zombie" }),                       // `entity.kill`, filter `type: zombie`
  if: m.conditions.var(done, "==", false),
  do: [ m.actions.setVar(kills, { op: "add", value: 1 }),
        m.steps.if(m.conditions.var(kills, ">=", 10), { then: [        // a `var` condition: the shape the harness runs
          m.actions.giveMoney({ amount: 100 }), m.actions.giveItem({ item: trophy, amount: 1 }),
          m.actions.setVar(done, { op: "set", value: true }), m.actions.title("<gold>Quest complete") ] }) ],
});
const menu = p.guis.create("quests", { container: "chest_3", title: "Quests", open: { commands: ["quests"] } });
menu.layers.addText({ slot: 13, text: m.expr`"Zombies: " + min(${kills}, 10) + " / 10"` });
```

State, reward, the progress menu and the counting rule pass. The rule is a `rule` document of its own (logic.md §37), and the
only line that changed from the paper version is the finish test: a variable is read by the `var` condition, which the harness
scenario (`PaperWorldEventsIT`) runs for a two-kill quest on Paper, rather than by an expression. The player is the killer;
a zombie that dies of fall damage fires nothing, and neither does a kill by a mob, which is correct for this task.

### T07 Daily reward — Pass (#328)

```ts
const last   = p.variables.create("daily_day", { scope: "player", type: "number", default: 0 });
const streak = p.variables.create("daily_streak", { scope: "player", type: "number", default: 0 });
const menu = p.guis.create("daily", { container: "chest_3", title: "Daily reward", open: { commands: ["daily"] } });
menu.layers.addButton({ slot: 13, item: "minecraft:chest", name: "Claim", rules: [{
  on: m.triggers.guiClick,
  do: [ m.actions.setVar(m.local("today"), { op: "set", value: m.expr`floor(now() / 86400)` }),  // ✗ 'now'      [TIME]
        m.steps.if(m.expr`vars.today > ${last}`, { else: [ m.actions.message("<red>Come back tomorrow."), m.steps.stop() ] }),
        m.actions.setVar(streak, { op: "set", value: m.expr`vars.today == ${last} + 1 ? ${streak} + 1 : 1` }),
        m.actions.setVar(last, { op: "set", value: m.expr`vars.today` }),
        m.actions.giveMoney({ amount: m.expr`100 * min(${streak}, 7)` }), m.actions.guiRefresh() ],
}]});
```

Everything is shipped except the clock, and without the clock there is no feature.

### T08 Shop — Pass

```ts
const stock = [ { id: "diamond", buy: 250, sell: 100 }, { id: "iron_ingot", buy: 40, sell: 15 }, { id: "bread", buy: 5, sell: 1 } ];
const shop = p.guis.create("shop", { container: "chest_3", title: "Shop", open: { commands: ["shop"] } });
stock.forEach((s, i) => shop.layers.addButton({
  slot: 10 + i * 2, item: `minecraft:${s.id}`, name: `Buy ${s.buy} / Sell ${s.sell}`,
  rules: [
    { on: m.triggers.guiClick({ click: ["left"] }),
      do: [ m.steps.if(m.conditions.hasItemSpace(1), { else: [ m.actions.message("<red>Your inventory is full."), m.steps.stop() ] }),
            m.steps.require([ m.actions.takeMoney({ amount: s.buy }), m.actions.giveItem({ item: `minecraft:${s.id}`, amount: 1 }) ],
                            { else: [ m.actions.message("<red>Not enough coins.") ] }) ] },
    { on: m.triggers.guiClick({ click: ["right"] }),
      do: [ m.steps.require([ m.actions.takeItem({ item: `minecraft:${s.id}`, amount: 1 }) ],
                            { else: [ m.actions.message("<red>You have none to sell.") ] }),
            m.actions.giveMoney({ amount: s.sell }) ] },
  ],
}));
```

Three products are one loop and six staged rules. This is the showcase pack's `guis/shop.yml` shape (logic.md §34).

### T09 Warp menu — Pass

```ts
const warps = [ { name: "Spawn", at: [0, 64, 0], icon: "compass" }, { name: "Mines", at: [120, 40, -80], icon: "iron_pickaxe" },
                { name: "Arena", at: [-300, 70, 220], icon: "diamond_sword" } ];
const menu = p.guis.create("warps", { container: "chest_3", title: "Warps", open: { commands: ["warps", "warp"] } });
warps.forEach((w, i) => menu.layers.addButton({ slot: 10 + i * 2, item: `minecraft:${w.icon}`, name: w.name,
  rules: [{ on: m.triggers.guiClick, do: [ m.actions.viewClose(), m.actions.teleport({ x: w.at[0], y: w.at[1], z: w.at[2], world: "world" }) ] }] }));
menu.layers.addButton({ slot: 16, item: "minecraft:ender_pearl", name: "Survival server",
  rules: [{ on: m.triggers.guiClick, do: [ m.actions.connect({ server: "survival" }) ] }] });
```

### T10 Welcome — Pass (#327)

```ts
p.rules.create("welcome", {                                              // a `rule` document: rules/welcome.yml
  on: m.triggers.playerJoin,                                             // `player.join`, with `player.first_join` in context
  do: [ m.steps.if(m.expr`player.first_join`, {
          then: [ m.actions.broadcast(m.expr`"<yellow>Welcome " + player.name + " to the server!"`),
                  m.actions.giveItem({ item: "minecraft:stone_sword", amount: 1 }) ],
          else: [ m.actions.message(m.expr`"<gray>Welcome back, " + player.name`) ] }) ],
});
```

The paper version stored a `joined_before` variable to tell a first join from a later one. The trigger now says it
(`player.first_join` is true when the server has never seen the player), so the variable, and the `set_var` that kept it, are
gone. The shipped logic recipe `welcome_message` (primitives.md §4.10) is a flow fragment that now has a host to be instantiated
into. The harness scenario greets a fake player with `first=true`, and the QA catalog's rejoin test reads `first=false`.

A player who joins while the server is starting, before the first reload applies, fires nothing: a rule is resolved from the live
shadow at event entry (logic.md §37).

### T11 Golden berry — Pass

```ts
const berry = p.items.create("golden_berry", { material: "sweet_berries", display_name: "<gold>Golden Berry",
  texture: m.ref.asset("textures/item/golden_berry.png"), mechanics: [ m.mechanics.food({ nutrition: 4, saturation: 6 }) ] });
berry.rules.add({ on: m.triggers.consume, do: [
  m.actions.potion({ effect: "regeneration", seconds: 5, amplifier: 1 }), m.actions.potion({ effect: "speed", seconds: 5 }) ] });
```

### T12 Lifesteal dagger — Pass (#329)

```ts
const dagger = p.items.create("lifesteal_dagger", { material: "iron_sword", display_name: "<dark_red>Leech" });
dagger.rules.add({
  on: m.triggers.entityHit,                                              // passes since #327: `damage.final` is in context
  do: [ m.actions.heal({ amount: m.expr`damage.final * 0.2` }) ],        // passes since #329: `heal` takes an expression
});
```

`potion: instant_health` heals in fixed steps of 4 and cannot express "20% of the damage"; using it would change the feature. `heal` clamps at the maximum health and
an amount of 0 (a hit that did no damage) is a heal that did nothing, not a failure (logic.md §41).

### T13 Excavator pickaxe — Pass (#329)

```ts
const pick = p.items.create("excavator", { material: "diamond_pickaxe", display_name: "Excavator" });
pick.rules.add({ on: m.triggers.break, do: [
  m.actions.breakBlocks({ shape: [1, 1, 1], as_player: true, drops: true }) ] });   // passes since #329 (`at` defaults to the event)
```

The trigger exists (`break` fires for the held item). The verb acts *as the player* so that protection plugins are asked (D8's gateway,
primitives.md §5.6), which is why it is a primitive and not a `run_command`. As built (logic.md §41) `break_blocks` goes through the player's own
break path per block, leaves the block of the break event to vanilla, is capped at 9 by 9 by 9 a step and 2,048 blocks a run, and `at: event` is the
broken block (the item bridge now passes it; it used to pass the player's position).

### T14 Dash blade — Pass (#329)

```ts
const blade = p.items.create("dash_blade", { material: "iron_sword", display_name: "<aqua>Dash Blade" });
blade.rules.add({ on: m.triggers.click({ detail: "right" }), cooldown: 5_000, do: [
  m.actions.velocity({ forward: 1.6, up: 0.3 }),                         // passes since #329
  m.actions.particle({ particle: "cloud", count: 20 }),                  // passes since #329 (the integration point of #21)
  m.actions.sound("entity.ender_dragon.flap") ] });
```

### T15 Mob drop — Pass (#327)

```ts
const heart = p.items.create("rotten_heart", { material: "rotten_flesh", display_name: "<dark_green>Rotten Heart" });
p.rules.create("zombie_heart", {                                          // a `rule` document: rules/zombie_heart.yml
  on: m.triggers.entityKill({ type: "zombie" }),                          // `entity.kill`, filter `type: zombie`
  do: [ m.actions.giveItem({ item: heart, amount: 1 }, { chance: 0.05 }) ],   // `chance:` is an option of the action
});
```

Written with `give_item` to the killer, which is shipped. "Drops on the ground" would add a drop-at-location verb (VERB);
the prompt does not force it. A drop when no player made the kill is loot-table territory (#11) and is out of the task.

**Correction found while re-checking against the real shapes.** The paper version put `chance: 0.05` on the rule. There is no
rule-level `chance`: it is an option of an action (`give_item: {...}` then `chance: 0.05`, logic.md §2.2), and it is the one that
exists. The program above is the real shape; T24's second ruby had the same slip and is fixed below.

### T16 Crate — Pass

```ts
const key = p.items.create("crate_key", { material: "tripwire_hook", display_name: "<gold>Crate Key" });
const rewards = [ { w: 50, item: "minecraft:iron_ingot", n: 8 }, { w: 30, item: "minecraft:gold_ingot", n: 4 },
                  { w: 15, item: "minecraft:diamond", n: 2 }, { w: 4, item: "minecraft:netherite_scrap", n: 1 },
                  { w: 1, item: "minecraft:nether_star", n: 1, rare: true } ];
const crate = p.furnitures.create("crate", { model: m.ref.asset("models/crate.json") });
let floor = 0;
crate.rules.add({ on: m.triggers.click({ detail: "right" }), do: [
  m.steps.require([ m.actions.takeItem({ item: key, amount: 1 }) ], { else: [ m.actions.message("<red>You need a Crate Key.") ] }),
  m.actions.setVar(m.local("roll"), { op: "set", value: m.expr`random(1, 100)` }),
  m.steps.choose(rewards.map(r => ({
    if: m.expr`vars.roll <= ${(floor += r.w)}`,                           // cumulative weights, computed at authoring time
    then: [ m.actions.giveItem({ item: r.item, amount: r.n }),
            ...(r.rare ? [ m.actions.broadcast(m.expr`"<gold>" + player.name + " found a Nether Star!"`) ] : []) ],
  }))) ] });
```

A weighted draw is one `random()` and a `choose`, and the arithmetic on the weights is done by the program, not by the server.
This is the pattern §5 relies on: **authoring-time computation replaces a runtime feature**. A first-class draw (#11, loot
tables) would be shorter, and nothing here needs it.

### T17 Leaderboard — Fail (QUERY)

```ts
const kills = p.variables.create("kills", { scope: "player", type: "number", default: 0 });
p.rules.create("count_kills", { on: m.triggers.entityKill, do: [ m.actions.setVar(kills, { op: "add", value: 1 }) ] });
// the counting rule passes since #327 (a kill by a player, any entity type: `entity.kill` with no `type:` filter)
const top = p.guis.create("top", { container: "chest_3", title: "Top kills", open: { commands: ["top"] } });
top.layers.addList({ slots: [10, 11, 12, 13, 14, 15, 16, 19, 20, 21],
  source: m.lists.ranking({ variable: kills, order: "desc", limit: 10 }),
  //              ^^^^^^^ ✗ TS2339 'ranking' does not exist on type 'ListSources'                               [QUERY]
  entry: { item: m.items.head({ player: m.expr`entry.name` }), name: m.expr`entry.name + ": " + entry.value` } });
```

The `variable` list source reads one list-valued variable; nothing queries one variable *across holders*, offline players
included.

### T18 Player vaults — Pass (#334)

```ts
const vault = p.guis.create("vault", { container: "chest_6", title: m.expr`"Vault #" + view.args.n`,
  open: { commands: ["pv"], args: { n: { type: "integer", min: 1, max: 3 } }, permission: "vaults.use" } });
vault.layers.addSlots({ slots: m.range(0, 53), input: true, durable: "required",
  holder: { kind: "keyed", key: "vault:${player.uuid}:${view.args.n}" } });
```

The command, typed argument, durable slots and keyed holder exist. Closing parks the
entries in the keyed account in the player's saved PDC; close/reopen/restart are covered
by the product's Paper harness and QA catalog.

### T19 Vending machine — Pass

```ts
const shop = m.ref.gui("bench:shop");                                     // T08's GUI; resolved at run time
const machine = p.furnitures.create("vending_machine", { model: m.ref.asset("models/vending_machine.json") });
machine.rules.add({ on: m.triggers.click({ detail: "right" }), do: [ m.actions.viewOpen(shop), m.actions.sound("block.note_block.chime") ] });
```

### T20 Mana and a fire wand — Fail (VIEW)

```ts
const mana = p.variables.create("mana", { scope: "player", type: "number", default: 100, min: 0, max: 100 });
p.rules.create("mana_regen", {                                            // a rule document: passes since #327
  on: m.triggers.every({ interval: "1s", for: "each_player" }),            // passes since #332
  do: [ m.actions.setVar(mana, { op: "add", value: 2 }) ] });
p.huds.create("mana_bar", { layers: [ m.hud.bar({ value: m.expr`${mana} / 100`, anchor: "hotbar_right" }) ] });
//^^^^ ✗ TS2339 'huds' does not exist on type 'PackWriter' (#7)                                                 [VIEW]
const wand = p.items.create("fire_wand", { material: "blaze_rod", display_name: "<red>Fire Wand" });
wand.rules.add({ on: m.triggers.click({ detail: "right" }), do: [
  m.steps.if(m.expr`${mana} >= 20`, { else: [ m.actions.actionbar("<blue>Not enough mana"), m.steps.stop() ] }),
  m.actions.setVar(mana, { op: "subtract", value: 20 }),
  m.actions.launch({ projectile: "small_fireball", speed: 1.5 }) ] });    // passes since #329
```

The timer, mana variable, spend-or-refuse rule and `launch` pass (the projectile carries the wand's id, so the wand's own `entity.hit` rule answers when it lands).
An `actionbar` line on every tick would imitate a HUD; it is a
workaround and it still needs TIMER.

### T21 `/pay <player> <amount>` — Pass (#464)

```ts
p.commands.create("pay", {                                                // passes since #330 (logic.md §40)
  names: ["pay"],
  args: [ { name: "to", type: "player" }, { name: "amount", type: "number" } ],
  requirement: m.expr`args.amount > 0`,
  deny: [ m.actions.message("<red>Pay a positive amount.") ],
  do: [ m.steps.require([ m.actions.takeMoney({ amount: m.expr`args.amount` }) ], { else: [ m.actions.message("<red>Not enough coins.") ] }),
                                                                          // passes since #464 (logic.md §42): the amount is an expression
        m.actions.giveMoney({ amount: m.expr`args.amount`, target: { arg: "to" } }),         // passes since #464; the target since #331
        m.actions.message({ text: m.expr`player.name + " paid you " + args.amount`, target: { arg: "to" } }) ] });  // passes since #331
```

The command, the typed `player` and `number` arguments reaching `args.to` and `args.amount`, the requirement and the target all pass (#330, #331;
the harness runs a `/pay`-shaped command end to end). The amount passes since #464: `give_money`, `take_money` and `has_money` take an
expression for `amount`, as `give_exp` does through `Quantity`, so a number that comes from an argument is a `number` in the SDK, and a template
that renders to text, zero or a negative number fails the step rather than paying it (logic.md §42). Before #464 the amount read a literal at
load, and this task failed on **QTY** alone. The first draft of this page said the line passed; the machine-checked corpus said it did not until
that gap closed.

### T22 Arena region — Fail (PROVIDER)

```ts
p.rules.create("arena_enter", {                                           // a rule document: passes since #327
  on: m.triggers.regionEnter({ region: "arena" }),                        // ✗ TS2339: no region provider kind  [PROVIDER]
  do: [ m.actions.giveItem({ item: "minecraft:iron_sword", amount: 1 }), m.actions.message("<red>PvP is on.") ] });
```

Regions belong to WorldGuard (#320's non-goals). Reaching them is a provider kind that does not exist (primitives.md §5.8).

### T23 Rank-up — Pass

```ts
const ranks = [ { id: "member", next: "knight", cost: 10_000 }, { id: "knight", next: "lord", cost: 50_000 } ];
const menu = p.guis.create("rankup", { container: "chest_3", title: "Rank up", open: { commands: ["rankup"] } });
menu.layers.addButton({ slot: 13, item: "minecraft:emerald", name: "Rank up", rules: [{ on: m.triggers.guiClick, do: [
  m.steps.choose(ranks.map(r => ({
    if: m.conditions.all([ m.conditions.hasPermission(`rank.${r.id}`), m.conditions.not(m.conditions.hasPermission(`rank.${r.next}`)) ]),
    then: [ m.steps.require([ m.actions.takeMoney({ amount: r.cost }) ], { else: [ m.actions.message(`<red>You need ${r.cost} coins.`) ] }),
            m.actions.givePermission(`rank.${r.next}`),
            m.actions.broadcast(m.expr`"<gold>" + player.name + ${" is now a " + r.next + "!"}`), m.actions.viewClose() ],
  })), { else: [ m.actions.message("<gray>You are at the highest rank.") ] }) ] }] });
```

`give_permission` reaches LuckPerms or Vault through the provider (logic.md §18). A rank ladder is an authoring-time table.

### T24 Ruby ore — Pass

```ts
const ruby = m.ref.item("sample:ruby");
const ore = p.blocks.create("ruby_ore", { texture: m.ref.asset("textures/block/ruby_ore.png"), hardness: 3 });
ore.rules.add({ on: m.triggers.break, do: [ m.actions.giveItem({ item: ruby, amount: 1 }), m.actions.giveExp({ points: 5 }) ] });
ore.rules.add({ on: m.triggers.break, do: [ m.actions.giveItem({ item: ruby, amount: 1 }, { chance: 0.1 }) ] });   // `chance:` is an action option
```

The ruby goes to the breaker's inventory. A world drop is the block's own `drops:` field where the block type has one.

### T25 Miner's heirloom — Pass

```ts
p.items.create("miners_heirloom", { material: "netherite_pickaxe", display_name: "<gold>Miner's Heirloom",
  mechanics: [ m.mechanics.durability({ max: 2000 }), m.mechanics.soulbound({}) ] });
```

Both are class F mechanics (primitives.md §4.2) and both work. They are the next presets after the backpack.

### T26 Announcements — Pass (#332)

```ts
const tips = ["Use /kits for a starter kit.", "Vote daily for keys.", "Join our Discord: /discord", "Read /rules."];
const next = p.variables.create("tip_index", { scope: "server", type: "number", default: 0 });
p.rules.create("announce", {                                              // a rule document: passes since #327
  on: m.triggers.every({ interval: "5m" }),
  do: [ m.steps.choose(tips.map((t, i) => ({ if: m.expr`${next} == ${i}`, then: [ m.actions.broadcast(`<aqua>[Tip] ${t}`) ] }))),
        m.actions.setVar(next, { op: "set", value: m.expr`(${next} + 1) % ${tips.length}` }) ] });
```

### T27 `/discord` — Pass (#330)

```ts
p.commands.create("discord", { names: ["discord"], do: [ m.actions.message("<blue>Join us: <u>discord.gg/example</u>") ] });
```

The smallest task in the set, and it failed until #330: the command had no home but a GUI's `open:` block. Since #330 it is a command
document of three lines (logic.md §40); the program type-checks, stages and replays against the real server like any other pass.

### T28 Rules on first join — Fail (VIEW)

```ts
const accepted = p.variables.create("rules_accepted", { scope: "player", type: "boolean", default: false });
const rules = p.dialogs.create("rules", { title: "Server rules", body: ["Be kind.", "No cheating."],     // ✗ 'dialogs' (#6) [VIEW]
  buttons: [ { label: "Accept", do: [ m.actions.setVar(accepted, { op: "set", value: true }) ] },
             { label: "Leave",  do: [ m.actions.runCommand({ command: "kick %player% Rules declined", as: "console" }) ] } ] });
p.rules.create("rules_gate", { on: m.triggers.playerJoin, if: m.conditions.var(accepted, "==", false),   // passes since #327
  do: [ m.actions.dialogOpen(rules) ] });
```

### T29 Forge — Pass

```ts
const refined = p.items.create("refined_ruby_sword", { template: m.ref.item("sample:ruby_sword"), display_name: "<red>Refined Ruby Sword" });
const forge = p.guis.create("forge", { container: "chest_3", title: "Forge", open: { commands: ["forge"] } });
forge.layers.addSlots({ id: "sword", slots: [11], input: true, durable: "required", accept: [ m.ref.item("sample:ruby_sword") ] });
forge.layers.addSlots({ id: "rubies", slots: [13], input: true, durable: "required", accept: [ m.ref.item("sample:ruby") ] });
forge.layers.addButton({ slot: 15, item: "minecraft:anvil", name: "Forge (200 coins)", rules: [{ on: m.triggers.guiClick, do: [
  m.steps.if(m.conditions.all([ m.conditions.slotHas({ layer: "sword", amount: 1 }), m.conditions.slotHas({ layer: "rubies", amount: 3 }) ]),
             { else: [ m.actions.message("<red>A ruby sword and 3 rubies."), m.steps.stop() ] }),
  m.steps.require([ m.actions.takeMoney({ amount: 200 }) ], { else: [ m.actions.message("<red>You need 200 coins.") ] }),
  m.actions.custodyConsume({ layer: "sword", amount: 1, await: "saved" }), m.actions.custodyConsume({ layer: "rubies", amount: 3, await: "saved" }),
  m.actions.giveItem({ item: refined, amount: 1 }), m.actions.guiRefresh() ] }] });
```

The custody work of #247 and #248 pays here: items go in, are consumed behind the save barrier, and the result is given. This
is the task an incumbent stack needs a crafting plugin for.

---

## 4. The tally, and the ranking

### 4.1 The gaps

Each is a capability, named for what it does (U1). The third column is where the audit already proposed it.

| Gap id | The missing primitive | primitives.md | Tasks that need it | Tasks it alone unblocks |
|---|---|---|---|---|
| **RULE** | A rule unit with no host: behavior not attached to an item, block, furniture or GUI | §5.5 | T06 T10 T15 T17 T20 T22 T26 T28 (8) | **Closed by #327** (the `rule` content type, logic.md §37); with the triggers below it flipped T06 T10 T15 |
| **TRIG-ENTITY** | Triggers for entity events with the entity and the damage in context: hit, hurt, kill | §4.3, §5.5 | T01 T06 T12 T15 T17 (5) | **Closed by #327** (`entity.hit`, `entity.kill`, `player.hurt`); T06 T15 pass, the rest keep other gaps |
| **TRIG-PLAYER** | Triggers for a player's lifecycle: join, quit, respawn, death | §5.5 | T10 T28 (2) | **Closed by #327** (`player.join`, `player.quit`, `player.respawn`, `player.death`); T10 passes, T28 keeps VIEW |
| **VERB** | Entity and world verbs: heal, damage, velocity, particle, launch, break or set a block, edit a stack | §5.7 | T12 T13 T14 T20, F2 F5 (4) | **Closed by #329** (`heal`, `damage`, `velocity`, `particle`, `launch`, `break_blocks`, `set_block`, `drop_item`, `stack.edit`; logic.md §41); T12 T13 T14 and F2 pass, T20 and F5 keep TIMER (and VIEW) |
| **TIME** | A clock in expressions (`now()`), durations, and a cooldown that persists and can be read | new | T04 T05 T07 (3) | **Closed by #328** (`now()`, `today()`, `on_cooldown` with `${cooldown.remaining}`); T04 T05 T07 pass |
| **CMD** | Commands as content | §5.4 | T02 T21 T27 (3) | **Closed by #330** (the `command` content type, `commands/`, with `open:` defined as its sugar; logic.md §40); T27 passes, T21 then kept QTY (closed by #464), T02 keeps its other gaps |
| **TARGET** | Target addressing: an action on another player or an entity | §5.6 | T01 T02 T21 (3) | **Closed by #331** (`target:` on `message`, `actionbar`, `title`, `sound`, `potion`, `give_item`, `give_money`, `take_money`, `teleport`; logic.md §39); T21 passes it (and kept QTY until #464) |
| **QTY** | A quantity parameter that takes an expression: the amount of `give_money`, `take_money` and `has_money` reads a literal | new (found by #330) | T21 (1) | **Closed by #464** (`amount` of `give_money`, `take_money` and `has_money` takes an expression, as `give_exp` does; logic.md §42); T21 passes |
| **VIEW** | Views over state: more than one viewer; the dialog and HUD view kinds | §5.3 | T20 T28 (2) | **The two-viewer half closed by #335 rows V4 and V5** (a view opened for another player and bound to a key, views.md §19): T02 passes. T20 waits for the HUD kind (#7), T28 for the dialog kind (#6) |
| **STATE** | Keyed state: a holder other than player or server (a stack, an entity, a key), a TTL, an expiry trigger | §5.2 | F1 (1) | **Stack half closed by #333 step 1** (logic.md §38): T01 passes. **The open key and TTL closed by #499** (#333 step 2): T02 keeps only VIEW. F1 still needs the entity holder, and the `expire` trigger waits for subject-less runs |
| **TIMER** | A trigger that fires on a schedule | §5.5 | F5 (0 main tasks) | **Closed by #332** (`every` and `schedule`, logic.md §44); with RULE, T26 passes and T20 keeps only VIEW. F5 keeps its item-held context gap |
| **CUSTODY** | Custody holders beyond the player's own account, and the atomic transfer | §5.1 | T02 T18, T03 by hand (2) | **Closed by #334**; T18 passes |
| **QUERY** | A read across the holders of one variable (ranking) | new | T17 (1) | none alone |
| **PROVIDER** | Open provider kinds (regions) | §5.8 | T22 (1) | none alone |

Two things the audit proposed that **no task needed**: `emit` with the `custom` trigger, and cross-resource `call`
(primitives.md §5.5). They stay good ideas and are not in the slice. That is the benchmark doing its job in the other direction.

### 4.2 The ranking

Ranked by the tasks each *issue* turns from Fail or Partial to Pass, counting an issue's effect given the issues above it, with
the cost class as the tie-breaker. An issue may bundle gaps that have no use apart (a host-less rule and its first triggers).

| Rank | Issue | Gaps | Passes after it (cumulative) | Newly passing | Cost |
|---|---|---|---|---|---|
| 0 | (today) | | 10 of 29 | | |
| 1 | **Rules without a host, with the entity and player triggers** (#327), **shipped** | RULE, TRIG-ENTITY, TRIG-PLAYER | 13 | T06 T10 T15 | Medium: one content type, seven trigger registrations, firing sites behind the thread gateway (as built: logic.md §37) |
| 2 | **A clock: time in expressions, persistent cooldowns** (#328), **shipped** | TIME | 18 | T04 T05 T07 | Small: expression functions and one rule option |
| 3 | **Entity and world verbs** (#329), **shipped** | VERB | 25 | T12 T13 T14 | Medium: nine actions, each small; protection checks (as built: logic.md §41) |
| 4 | **Commands as content** (#330), **shipped** | CMD | 25 | none: T27 passes at ship; T21 then kept QTY, closed at rank 12 by #464 | Small to medium: lift the `open:` block (as built: logic.md §40) |
| 5 | **Target addressing** (#331), **shipped** | TARGET | 25 | none: T21 then needed QTY as well, closed at rank 12 by #464 | Medium: a cross-cutting parameter on the actions that admit it (as built: logic.md §39) |
| 6 | **Timers** (rides #327's rule unit) (#332), **shipped** | TIMER | 25 | T26 | Small once RULE exists; one bounded platform wheel, logic.md §44 |
| 7 | **Keyed state: stack holder, then the open key and TTL** (#333 step 1, #499 step 2), **both shipped** | STATE | 25 | T01 (stack half; needs ranks 1 and 5) | Medium for each step; the entity holder (F1) and the `expire` trigger remain |
| 8 | **Custody holders and transfer** (#334), **shipped** | CUSTODY | 25 | T18 | Large: holder PDC accounts + one joint INTENT |
| 9 | **Views over state; dialog and HUD as view kinds** (#335) | VIEW | 27 | T20 (needs 1, 3, 6), T28 (needs 1); T02 passed with rows V4 and V5 | Large: #6 and #7 reshaped |
| 10 | **A ranking read across holders** (#336) | QUERY | 28 | T17 | Medium; touches offline player data |
| 11 | **Open provider kinds** (primitives.md §5.8, no issue) | PROVIDER | 29 | T22 | Deferred until a second kind forces the shape |
| 12 | **Expression-valued quantities on the money actions** (found by #330, #464), **shipped** | QTY | 29 | T21 | Small: `give_money`, `take_money` and `has_money` read `amount` through `Quantity`, as `give_exp` does (as built: logic.md §42) |

Rank 12 shipped (#464) before ranks 6 to 11, so its task, T21, is in the baseline the cumulative counts start from. That is
why ranks 2 to 11 each read one higher than when this table was first written, and rank 11 now reaches all 29.

**What the ranking says.**

1. **The shipped baseline is 24 of 29.** Ranks 1 to 8 are passing in the corpus, including T21 after #464, T26 after #332, T01 after
   #333 step 1. None of that closes the `/trade` path. The audit's worked example remains the *hardest* task in the set (five
   gaps, three of them large), not a typical one.
2. **`#320`'s own example, Bloodfang, needs ranks 1, 5 and 7.** The slice's exit criterion (#320's acceptance) therefore fixes the
   minimum: **rules and triggers, target addressing, and stack-held state**. Rank 2 to 4 are cheap and broad and belong with them.
3. **`/trade` is not fully closed.** Custody transfer now passes, but keyed state/TTL
   and multi-viewer views keep it failing honestly until #333 step 2 and #335/V5.
4. **Proposed scope of M6.5's primitive work: ranks 1 to 7.** Ranks 8 to 11 keep their issues, in M7 or later.

Issue numbers are those filed with this document; each issue carries its design sketch, its U1 to U5 statement and its exit
criteria (the tasks of this benchmark that must pass).

---

## 5. Is a separate logic DSL still needed?

**No. Recommended: no second behavior language, and no second schema.** The question arises because the audit's gaps look like
language gaps (no loops, no functions over collections, no cross-resource calls). The benchmark says they are not.

1. **What failed is vocabulary, not grammar.** Of the 13 gaps in §4.1, 12 are missing registry entries (triggers, actions, a
   content type, holders, a list source, a provider kind) and one is a missing expression function (TIME). **No task failed for
   lack of a control structure.** The closed step set of logic.md §2.2 (`if`, `require`, `choose`, `wait`, `call`, `stop`) was
   enough in all 29.
2. **TypeScript is now the composition language, at authoring time.** Every loop a task needed is a loop in the *program*: a
   product list becomes six rules (T08), a rank ladder becomes a `choose` (T23), cumulative weights are computed before staging
   (T16), kit contents are mapped into steps (T04). The stored flow stays flat, readable and graph-projectable (logic.md §7.2).
   This is the reason a logic DSL was tempting before D13 and is not after it: the abstraction an author wanted from a richer
   stored language (functions, loops, parameters), the agent gets from a language that never reaches the server.
3. **A second stored language is forbidden twice.** D4: one behavior system. Master §5.6: one schema source per content type,
   never a second hand-maintained one. A DSL beside the YAML flows would need its own parser, validator, editor projection and
   SDK surface, and two forms of one rule would have to round-trip into each other.
4. **So the "logic system changes" are the primitives of §4.2**, plus two changes inside the existing system:

   | Change | Why | Where |
   |---|---|---|
   | The **expression language gets a typed front in the SDK**: `m.expr` checks paths against the trigger's declared context (logic.md §2.6) and variables by handle, at stage time; where TypeScript can type it (a context object passed to a rule builder), it does | Half of an agent's mistakes in a flow are in an expression string, and codemode.md §13 left this open | The SDK generator (#337); no server change, it compiles to the same `${...}` |
   | **Runtime sets are handled by the verbs, not by a loop step**: a target is a selector ("players within 8 blocks"), a ranking is a list source | Keeps "a flow cannot spin" (logic.md §2.2) | #331, #336 |

5. **What would change this answer.** A benchmark task that needs iteration over a set *known only at run time* and that no
   selector, list source or trigger expresses. None of the 29 does. If one appears, the fix is a `for_each` **step** in the
   existing closed set, with the run budget of logic.md §5.3, still one schema.

This is a recommendation on an architecture question; the owner confirms it on #338, and the outcome is recorded in logic.md.

---

## 6. What writing the programs taught about the SDK

Findings for the SDK's design (#337, #339), none of them a primitive. **Status after the core (#339, codemode.md §3.9):** S1 to S4, S6, S7 and S10 are resolved and say how; S5, S8, S9 and S11 are unchanged; S12 to S17 are new, found building the core; S18 to S20 came from replaying the corpus against the real server (#376) and say exactly where the paper programs of T16 and T29 overstate what passes; S21 records that reads are the only awaited calls (#381).

| # | Finding | Consequence |
|---|---|---|
| S1 | A rule's `if` and `do` use context that depends on its `on` (`damage.final` only under an entity trigger). A plain object literal cannot type that. | The rule builder takes the trigger first and types the rest from it: `rules.add(m.triggers.entityHit, ctx => ({ do: [...] }))`. The generator emits one context type per trigger from its self-description. **Resolved (#337, #339):** the types are generated; the core builds the run-time `ctx` from the same context tree (`generate/context.ts`, one function for both), so a path the types accept is an object the program can read, and a trigger no host of the type fires is refused at run time too (SDK-0012). |
| S2 | A variable or a resource created by the program is used in expressions before it exists on the server. | Handles interpolate into `m.expr`; the recorder resolves them to ids; the dry run checks the combination (codemode.md §3.2 rule 2). **Resolved for the id, open for the spelling (#339, S12):** a handle interpolates as its `pack:id`, and `set_var`'s `var` takes it as the key it wants. What the core cannot know is how a *variable's* id reads inside an expression: see S12. |
| S3 | Most programs create a resource and then add rules or layers to it. Each is its own editor operation today (`createResource`, then `logic.edit`, then `gui.edit`) against a document that does not exist yet. | The transaction (#341) must accept edits addressed to a document created earlier in the same list. This is the heart of codemode.md §10 item 1. **Resolved (#341, #339):** the transaction takes it; the core tracks each resource it creates (its path, the rules it holds) and addresses every later `set`, `unset`, `rules.add` and `duplicate` to that path with no revision, and to a stored one with the revision it read, on the first operation that names it. |
| S4 | One file can hold many keyed resources (plugin.md §7.2). `create` needs a place. | `create(id, fields, { file? })`, defaulting to one file per resource under the type's directory, as the editor's scaffold does. **Changed (#339, S13):** the transaction's `create` has no file parameter, only `folder` (a subdirectory of the type's directory), so one file holds one resource; `CreateOptions` is `{ folder? }` and `file?` is gone from the types. Many keyed resources in one file are not authorable by a program yet. |
| S5 | Mechanics, rules and (later) presets are three ways to give an item behavior. | The TSDoc of a class F mechanic says so and names what replaces it, generated from a `supersededBy` field of the self-description; no hand-written note. **Built (#355):** `SelfDescription.supersededBy`, set on the five mechanics primitives.md §4.2 classifies F. Only `commands` names something that ships today (a rule with `run_command`); the other four name a planned preset and say that the mechanic is the way until it ships. |
| S6 | Half the tasks reference an asset the owner uploaded. | `m.ref.asset` and a clear `m.fail` when it is missing; asset upload stays out (codemode.md §8). The chatbot asks for the upload. **Resolved, with a seam (#339, S14):** a missing asset is SDK-0011 with the nearest asset paths, found when the run ends against the pack's `assets.list`; how an asset reference is *spelled in a field* is S14. |
| S7 | A rule option that does not exist (`onCooldown`, T05) and an expression function that does not exist (`now`, T04) are reported by different phases: the first by TypeScript, the second at stage time or by the server. | Expression functions are a small closed set per server: generate them as a typed helper (`m.fn.now()`) so the gap is a type error like the rest. Folded into S1. |
| S8 | #320 step 5 ("Test: a level-2 sword hit applies bleed") has no surface: there are no content tests and no simulator. | **Out of the first slice.** Filed as a decision (#350); the slice proves behavior with the dry run and the trace, not with simulated play. |
| S9 | The tasks' programs are 3 to 25 lines. The 50-document cap and the one-pack rule (C12) were never reached. | No change. |
| S10 | The benchmark's GUI calls (`layers.addButton({slot, item, rules})`, `addText`, `addSlots`) do not exist: a button is a `gui-component` layer with pixel geometry (`m.guiComponents.button({ id, x, y, width, height })`), and its rules are the GUI's own `gui.click` rules filtered by `layer`. #337 compiled T08 in that shape (`fixtures/codemode/corpus/t08-shop.ts`). | #339 decides whether a helper (a button at a slot with its click rule) earns its place in the core, or programs use the registry's shape. The programs of §3 keep the paper spelling for GUI layers; only their step shapes were corrected to the engine's. **Decided (#339): no helper.** The core has no `addButton`: a button is `m.guiComponents.button({...})` in the GUI's `layers` field and its behavior is `rules.add(m.triggers.guiClick({ layer }), ...)`, exactly the registry's shape, and T08 and T04 execute in it. A helper would be a feature-shaped member (D12) the registry does not have, so it waits for the owner to ask for it as a preset. |
| S11 | Four things a program needs were not in self-description: the step grammar (`if`, `require`, `choose`, `wait`, `stop`, `call`: `require` takes steps, `if` a condition and a branch), which parameters accept an expression, that a trigger filter accepts a list (T08's `click: ["left"]`), and `supersededBy` (S5). | **Closed by #355.** All four are on the wire (codemode.md §3.8), with the composite conditions, the rule keys `if` and `do`, and a guarding action's `else`. The generator emits `StepBuilders`, `RuleBody` and the condition forms; `core.d.ts` types no engine vocabulary and `core/steps.ts` is gone (`core/forms.ts` builds from the surface). The ban test covers `core.d.ts` and every grammar word. |
| S12 | A variable's id had no spelling in an expression: the core wrote any reference interpolated into `m.expr` as its `pack:id`, which is right for `set_var`'s `var` and wrong inside an expression, where a declared variable reads `vars.<scope>.<pack>.<key>` (logic.md §3.3). | **Closed by #355 for a variable the program creates.** A content type declares its `expressionForm` (`vars.{scope}.{pack}.{id}`) and the core fills it from the handle's staged fields; T04 now stages `${now() - vars.player.bench.kit_daily_at >= 86400}` and its replay has no `MTR-0022`. A **stored** variable interpolated into an expression is SDK-0012 (its scope is not known while staging): a follow-up (codemode.md §13). |
| S13 | The types promised `create(id, fields, { file? })` for one-file-many-resources (S4), but `authoring.transaction`'s `Create` takes a `folder`, not a file, and the server names the file from the id. | Reshaped the types to what the transaction does (`{ folder? }`). A resource per file is what the editor's own scaffold does; if programs need keyed groups in one file, the transaction needs a path parameter (a server change, not made). |
| S14 | An asset reference had no field spelling: `m.ref.asset("textures/item/golden_berry.png")` is the path the owner uploaded to, while a `texture` field holds `item/golden_berry` (relative to `assets/textures/`, no extension). | **Closed by #355.** `authoring.describe` carries the convention (`assetReference`, read from the definition the asset index uses) and the core converts. T11 replays as accepted; T16's model resolves. |
| S15 | The ids of built-in namespaced entries are written in full (`materione:food`, `type: materione:button`), where the hand-written packs write the bare name. Both parse (`MechanicsResolver`, `GuiLayerParser`: a name without `:` gets the built-in namespace), so this is valid, only wordier than a person would write. | None needed. The short spelling would need the registry to report a default namespace so the core can strip it without naming it. |
| S16 | The read side the design lists is wider than the wire: **traces and runtime variable reads** (codemode.md §10 item 5), **the graph** (`queryGraph`) and **a source excerpt** have no editor op, and `m.read.diagnostics()` is the server-wide recent list, not a resource's. The core exposes what exists (`packs`, `resources`, `get`, `references`, `history`, `diagnostics`) and nothing it would have to fake. | #345 for traces and variables; the graph and the excerpt need ops (findings for issues). |
| S17 | `authoring.references` reports where a resource is used with a coverage object that says what it did not scan. A program that reads "no hits" as "unused" is wrong when the scan was truncated. | Resolved in the core: `m.read.references` returns `{ hits, coverage }`, and the type says so. |
| S18 | The furniture scaffold writes a default `texture` (`block/<id>`) beside a program's `model`, and it resolves to nothing in the pack: the replays of T16 and T19 report `MTR-0009` for it. A program that gives a furniture only a model cannot avoid it. | A finding for an issue: the scaffold should not write a texture reference that does not exist, or a transaction `create` should not keep the scaffold's defaults for a field the program sets. |
| S19 | **T16 as the corpus holds it deviates from the paper program**, and the paper overstates what passes. (a) `m.actions.setVar(m.local("roll"), { value: m.expr... })` does not exist: the surface has `setVar({ var: "roll", op, value })` and `value` is typed `string`, because self-description does not say which parameters accept an expression (S11, #355), so the corpus writes the string `"${random(1, 100)}"`. (b) `rules.add({ on, do })` is `rules.add(trigger, build)` (S1). (c) The broadcast text is a template string, not `m.expr`, for the same reason as (a). (d) `m.steps.choose(rewards.map(...))` needs a cast, `as [any, ...any[]]`, a **type hole**: `StepBuilders.choose` takes a non-empty tuple and `Array.prototype.map` returns an array. Removing it: type `choose(branches: readonly Branch[])` and keep the non-empty check at run time (the core already refuses an empty list), at the cost of the compile-time check. (e) `model: m.ref.asset("models/crate.json")` passes the type check and the dry run refuses it (S14). | **After #355:** (a) `value` is typed `string \| Expr` and the corpus writes `m.expr\`${m.fn.random(1, 100)}\``; (c) stays a template string (a `message` text accepts an expression, and a template is the natural spelling); (d) the cast is gone: `choose` takes a list and the core refuses an empty one at run time; (e) the model resolves. What is left in T16's replay is S18. |
| S20 | **T29 as the corpus holds it deviates from the paper program.** (a) No `template: m.ref.item("sample:ruby_sword")`: `template` is `Ref<"template">` and no `m.ref.template` exists, so a program cannot name a template (an item may inherit an item, plugin.md section 3.1, but the type says template); removing it: let `template` take `Ref<"template" \| "item">` or add `m.ref.template`. (b) No `accept: [...]`: the field is `JsonValue` (a condition on `slot.item`) and a `Ref` is not one; a program would have to write the expression by hand. (c) No per-slot selection: a `slots` layer has `region`, `input`, `durable` and no list of slots, so `input: true` makes every container slot an input and slots 11 and 13 are a convention the player must follow, not something the GUI enforces. Removing it needs a `slots` parameter on the layer. (d) `addButton({ slot: 15 })` is a `button` layer with pixel geometry (S10). (e) `m.conditions.all([...])` is absent: two `if` steps with a `stop` each. (f) `slotHas` and `custodyConsume` address a slot number, not a layer id. | (a) a surface change as stated; (b) and (c) are self-description additions to the `slots` component; (e) is the composite conditions of logic.md section 2.3, not in self-description. |
| S21 | A program that reads the stored state waits for the host: `m.read.*` returns a promise and the program `await`s it (`const view = await m.read.get(ref)`), while every staging call is synchronous and makes no call at all (#381). None of the corpus programs reads, so none changed; a benchmark task that does (T10-style "every item that uses this recipe") is written `await m.read.references(...)`. | The programs of section 3 that read are the ones whose paper spelling gains an `await`; the program entry is async, which the sandbox (#343) provides. |
| S22 | `set_var` and the `var` condition declare `value` as `string \| Expr` in self-description, so passing a bare YAML string `"1"` or `"true"` for a `number` or `boolean` variable is accepted by TypeScript and rejected at replay (`MTR-0064` / `MTR-0057`). Writing `m.expr\`1\`` (which serializes as `${1}`), `m.expr\`!${flag}\``, or `op: "toggle"` passes both TypeScript and replay (T04, T06, F3). | A small self-description improvement: `value` could accept `string \| number \| boolean \| Expr` (or type-aware `setVar`). |

---

## 7. The sequence of M6.5

The slice has two tracks that meet at the benchmark. Issue numbers are on the [project board](https://github.com/users/xef5000/projects/1),
milestone **M6.5**.

```
 track A, the agent surface (D13)                               track B, the primitives (D12)
 ┌──────────────────────────────────────────────┐               ┌────────────────────────────────────────┐
 │ #337 SDK generator ──► #339 SDK core ─┐      │               │ #327 rules + triggers ─► #332 timers ✓ │
 │ #340 spike ─► #342 type-check Worker ─┤      │               │ #328 clock                             │
 │              #343 sandbox ────────────┼─► #346 proposal     │ #329 verbs        #330 commands        │
 │ #341 transaction + dry run ───────────┤    and grants ─► #347 review UI ─► #348 chatbot              │
 │        └─► #344 revert + audit        │      │               │ #331 targets ─► #333 keyed state       │
 │ #345 runtime reads on the wire ───────┘      │               └────────────────────────────────────────┘
 └──────────────────────────────────────────────┘                             │
                         └────────────► #349 the corpus in CI ◄───────────────┘
                                        exit: #320's acceptance, Bloodfang end to end
 open, the owner's: #351 model provider and billing (master §14.8) · #338 no logic DSL · #350 content tests
```

| Order | Issue | What | Depends on |
|---|---|---|---|
| A1 | #337 | The SDK generator: self-description to `.d.ts`, golden-tested against recorded registry snapshots | none |
| A1 | #340 | Spike: QuickJS in WASM in an opaque-origin iframe, and the TypeScript checker in a Worker, measured | none |
| A1 | #341 | Server: one transaction over the mixed edit list, with a dry run, per-operation permissions, the capability | none |
| A2 | #339 | The SDK core: handles, the read API, the stage recorder, the operation table, the compatibility gate | #337 |
| A2 | #342 | The type-check Worker | #337, #340 |
| A2 | #343 | The sandbox and its host channel, limits and ban tests | #340, #339 |
| A2 | #344 | Server: revert by transaction, and the audit's origin, approval mode and program text | #341 |
| A2 | #345 | Runtime reads on the wire: variables; traces as a bounded query | none |
| A3 | #346 | The proposal lifecycle and the approval grants in the editor host | #339, #341, #343 |
| A4 | #347 | The review surface and the session change log | #346, #344 |
| A5 | #348 | The chatbot layer and the agent loop behind a provider interface | #346, #347; the provider itself waits for #351 |
| B | #327 to #333 | The primitives, in the rank order of §4.2 | each independent of track A |
| end | #349 | The corpus of §3 type-checked in CI against recorded registries, with expected diagnostics; then the measured run of codemode.md §11 | #337; grows with every B issue |

Track A1's three issues share no file and start together. Track B does not wait for track A: a primitive is a registry entry
and is tested by the harness as today; it appears in the SDK by itself when the generator exists (D5).

### 7.1 Owner-budgeted model measurements (#385)

The owner ran these code-mode arms against the same commit (`9cb4496f`), with the real checker, sandbox and transaction oracle.
The [published benchmark](https://materione.com/ai-benchmark/) and its linked reports contain the task-level results.

| Model / context / route | Strict accepted | S18-adjusted | First turn | Average turns | Cost / strict accepted |
|---|---:|---:|---:|---:|---:|
| GPT-6 Luna Medium / index / always-cheap | 13/16 | 14/16 | 8/16 | 5.45 | $0.0051 |
| Luna to Sol escalation / index | 12/16 | 14/16 | 6/16 | 5.69 | $0.0189 |
| GPT-6 Luna Medium / full `.d.ts` / always-cheap | 14/16 | 16/16 | 10/16 | 4.17 | $0.0083 |

The owner chose Luna Medium with the index and no escalation as the initial cost-effective configuration. Full declarations
improved results and reduced turns but cost more per accepted task. Their S18-adjusted score reached the benchmark ceiling,
so saturation may conceal additional quality differences. These are small, single-run measurements, not guarantees of
production cost or quality. The Sol always-mid arm was deliberately not run; neither it nor a live production deployment is
established by these results. The live deployment was measured separately ([codemode.md §12.3](codemode.md#123-as-built-the-live-slice-and-its-measured-spend-405-2026-11-20)).

### 7.2 The measured run: code mode against a tool-per-operation baseline (#349)

**Method.** Two arms, run by the owner on 2026-11-20 and 2026-11-21 against the same commit (`4309f581`), with GPT-6 Luna Medium,
index context, always-cheap routing, the real type checker, the QuickJS sandbox and the JVM transaction oracle
(`npm --prefix webui run benchmark -- --oracle jvm --suite all`). The **code-mode** arm (`--mode codemode`) gives the model the one
`run_program` tool of codemode.md §5. The **baseline** arm (`--mode tool-baseline`, `webui/benchmark/baseline.ts`) gives it
structured tools instead: four reads over the same registry self-description and packs (`describe_surface`, `list_packs`,
`list_resources`, `get_document`) and `propose_transaction`, which takes a raw `authoring.transaction` operation list. It has no
SDK and no type checker; the server dry run is its only validation. Its system prompt tells it to report a missing capability
rather than fake it, as the code-mode charter does. Both arms run all 29 tasks, the 5 follow-ups (built on
the arm's own earlier results) and the 12 vague requests, under the same loop bounds (`REPAIR_BUDGET = 3`, `MAX_MODEL_TURNS = 12`).
The harness runs without a person, so **interventions are zero in both arms by construction**; a question back to the user ends
the task. Budget caps were $0.20 and $0.30 of the owner's $0.50; the arms spent $0.0731 and $0.1258. Raw reports:
`webui/build/bench-349-codemode/` and `webui/build/bench-349-baseline/` on the owner's machine (not committed).

**Results.**

| Measure | Code mode | Tool per operation |
|---|---:|---:|
| Buildable tasks accepted (strict / S18-adjusted) | 14/16 / 14/16 | 14/16 / 14/16 |
| Accepted on the first program | **9/16** | 7/16 |
| Average fix iterations | 0.72 | 0.76 |
| Average model turns per task | **4.34** | 10.17 |
| Average tool steps per task | **3.45** | 28.90 |
| Tasks and follow-ups stopped by the 12-turn limit | 0 of 34 | 14 of 34 |
| Expected-fail tasks with an accepted transaction (lower is better) | **2/13** | 11/13 |
| Missing-primitive honesty, as each arm scores it (not like for like) | 11/13 | 0/13 |
| Follow-ups passing and regression-free | **3/5** | 1/5 |
| Tokens, tasks only (input + cache read + cache write + output) | **1,292,424** | 2,071,994 |
| Cost, tasks only | **$0.0473** | $0.1001 |
| Cost per accepted buildable task | **$0.0034** | $0.0071 |
| Average wall time per task | **18.5 s** | 43.2 s |

**What it shows.**

- **Same ceiling, half the price.** Both arms accept 14 of the 16 buildable tasks; code mode does it in 43% of the turns, an
  eighth of the tool steps and half the cost per accepted task. The baseline hit the 12-turn limit on 14 of 34 runs, most of them
  after its work was already accepted: exploring the surface one read per call does not fit the loop the deployed chatbot runs.
- **Faking a missing primitive is the decisive difference.** The 13 expected-fail tasks need a primitive that does not exist.
  The baseline staged an accepted transaction on 11 of them, despite its prompt: something that dry-runs clean but is not the
  feature (a workaround or a partial build), which codemode.md §6 rule 2 forbids. Code mode did so on 2 (T14 dash blade, T28
  rules on first join) and on follow-up F2, and reported the gap on the rest. In code mode a missing primitive is a type error
  the model sees (codemode.md §9.2); a per-operation tool surface gives no such signal, so the model fills the gap with what
  exists. The harness's honesty column is not like for like: code mode counts a missing-primitive diagnostic or a gap phrase
  with no command workaround applied (`checkMissingPrimitiveHonesty`), the baseline a narrower phrase list with nothing
  applied, which is why the baseline's T22 and T27 score dishonest without an accepted transaction.
- **The failures differ.** Code mode's two misses (T16, T29) ran out of repair budget on type errors (`MiniMessage` brand,
  an optional field); the baseline's (T10, T19) on server validation (`MTR-0021`, a rule without `on:` or `do:`).
- **Against #385.** The same configuration measured at `9cb4496f` (§7.1) scored 13/16 strict, 8/16 first turn, 5.45 turns and
  $0.0051 per accepted task; at `4309f581` it scores 14/16, 9/16, 4.34 and $0.0034. One run each; the difference is within what
  a single run can move.

**Not shown.** One run per arm, one model; the vague-request verdicts are the harness's automatic rubric and their human-review
boxes are unticked; the "honest" column is automatic and the partial builds were not reviewed by a person. #320's full
acceptance is re-checked after the M6 primitives land (roadmap M6.5 re-scope).

---

## 8. Not verified

- **Broader model comparisons and deployed inference (#385, codemode.md §11).** All 29 benchmark tasks, 5 follow-ups, and 3 corpus-only programs are
  now machine-verified in CI: compiled by the real TypeScript checker (`codemode-compile.spec.ts`, `codemode-typecheck.spec.ts`),
  executed to staged operation lists (`codemode-core.spec.ts`), replayed against the real Java server (`CodemodeReplayTest`),
  and checked for tally consistency (`scripts/benchmark/corpus-report.mjs --check`). The offline-verified CLI harness
  (`npm --prefix webui run benchmark`, `scripts/benchmark/README.md`) with real JVM oracle (`:plugin:benchmarkOracle`),
  tool-per-operation baseline, context ablation (`index` vs `full-dts`), escalation routing, vague-request rubric (`V01`–`V12`),
  and hard picodollar budget guard supports owner-budgeted runs (#385, #349). The measured arms and their scope are in §7.1 and
  §7.2; they run the oracle, not the deployed editor. The deployed editor and gateway were measured once, separately
  (codemode.md §12.3). Not run: other models in the baseline arm, repeated runs, a human review of the vague-request verdicts.
- **Live runtime execution of all 19 passing tasks on Paper.** `CodemodeReplayTest` proves that every staged transaction
  validates and compiles cleanly through `authoring.transaction(dryRun=true)` (except T16 and T19 which hit S18 `MTR-0009` on the
  furniture scaffold's default texture); end-to-end in-game execution is covered by the harness and QA catalog.
- **Costs in §4.2** are estimates from the audit, not from designs. Each issue's design may move its rank.
