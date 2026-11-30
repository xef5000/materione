// T02 /trade <player> (agent-benchmark.md section 3): request, accept, shared two-player window, atomic swap, expiry.
// A trade is a key: the name of the player who asked. Its state is keyed variables (logic.md section 38), and both players'
// windows are opened with that key (views.md section 6.2), so they read and write the same values and a write from either
// re-renders both. Nothing in the engine is named for a trade.
const p = m.pack("bench");

// The request, under the asker's name: who was asked. It forgets itself after 30 seconds, which is the expiry.
const request = p.variables.create("trade_request", {
  scope: "keyed",
  key: "${player.name}",
  type: "string",
  ttl: "30s",
});
// Each side's confirmation of one trade, under the same key; a trade left open forgets them after five minutes.
const askerReady = p.variables.create("trade_asker_ready", {
  scope: "keyed",
  key: "${player.name}",
  type: "boolean",
  default: false,
  ttl: "5m",
});
const askedReady = p.variables.create("trade_asked_ready", {
  scope: "keyed",
  key: "${player.name}",
  type: "boolean",
  default: false,
  ttl: "5m",
});

// The shared window: each player's own offer is custody-held slots (#334); both confirmations show to both players. It is
// opened with the trade's key, so its requirement and its rules read the request and the flags of that trade: only the
// asker and the player asked open it, and only while the request stands.
const trade = p.guis.create("trade", {
  container: "chest_6",
  title: "Trade",
  open: {
    requirement: "${view.key == player.name || vars.keyed.bench.trade_request == player.name}",
    deny: [{ message: "<red>That trade request has expired." }],
  },
  layers: [
    m.guiComponents.slots({ id: "offer", region: "container", input: true, durable: "required" }),
    m.guiComponents.item({
      id: "asker_ready",
      slot: 45,
      item: "minecraft:lime_dye",
      name: "<green>${view.key} (who asked) confirmed",
      visible_if: "vars.keyed.bench.trade_asker_ready == true",
    }),
    m.guiComponents.item({
      id: "asked_ready",
      slot: 53,
      item: "minecraft:lime_dye",
      name: "<green>The player asked confirmed",
      visible_if: "vars.keyed.bench.trade_asked_ready == true",
    }),
    m.guiComponents.item({ id: "confirm", slot: 49, item: "minecraft:emerald", name: "<green>Confirm" }),
  ],
});

// Confirm: mark this side; once both sides have confirmed, move the offer to the other player in one custody transfer
// (one joint decision, crash-safe, #334) and close both windows.
trade.rules.add(m.triggers.guiClick({ layer: "confirm" }), () => ({
  do: [
    m.steps.if(m.expr`view.key == player.name`, {
      then: [m.actions.setVar({ var: askerReady, value: m.expr`true` })],
      else: [m.actions.setVar({ var: askedReady, value: m.expr`true` })],
    }),
    m.steps.if(m.expr`vars.keyed.bench.trade_asker_ready && vars.keyed.bench.trade_asked_ready`, {
      then: [
        m.actions.custodyTransfer({
          source: { slot: 0 },
          destination: { holder: { kind: "player", player: "${view.args.with}" }, slot: 0 },
          await: "saved",
        }),
        m.actions.viewClose({ target: { player: "${view.args.with}" } }),
        m.actions.viewClose(),
      ],
    }),
  ],
}));

// /trade <player>: the request, then a message to the player asked.
p.commands.create("trade", {
  names: ["trade"],
  args: [{ name: "target", type: "player" }],
  do: [
    m.actions.setVar({ var: request, value: "${args.target}" }),
    m.actions.message({ text: "<gold>${player.name} wants to trade. /tradeaccept ${player.name}", target: { arg: "target" } }),
    m.actions.message("<gold>Trade request sent."),
  ],
});

// /tradeaccept <player>: opens the one window for both, under the asker's key; the window's requirement refuses an
// expired request, and the second open then never runs.
p.commands.create("tradeaccept", {
  names: ["tradeaccept"],
  args: [{ name: "from", type: "player" }],
  do: [
    m.steps.require(
      [
        m.actions.viewOpen({ view: trade, key: "${args.from}", args: { with: "${args.from}" } }),
        m.actions.viewOpen({ view: trade, key: "${args.from}", args: { with: "${player.name}" }, target: { arg: "from" } }),
      ],
      { else: [m.actions.message("<red>No trade request from ${args.from}.")] },
    ),
  ],
});

m.summary("Adds /trade and /tradeaccept: a request that expires after 30 s, one trade window for both players, and a swap.");
