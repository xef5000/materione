// Keyedvars suite (#499, #333 step 2, logic.md section 38): variables held under a key the declaration renders in the run
// that reads or writes them. The commands are the fixtures/packs/keyedvars pack: /kvoffer <trade> <amount> adds to the
// offer of one trade (`set_var: {var: keyed.offer, op: add}`, keyed by `${args.trade}`), /kvshow <trade> reads it back and
// /kvready <trade> marks it; each answers in the player's chat (`CHECK trade ... offer ...`) and the server console
// (`say MATERIONE-KEYEDVARS-...`). The QA client is the only player on its server, so "two players, one trade" is the
// headless harness's (PaperKeyedVarsIT, with the restart of a durable value); this suite proves on the 26.x server with a
// real client that one key is one value, another key is another, and /materione var reaches a value by key. Each run
// names fresh trade ids, because keyed values outlive a test.

import { test, typedChat } from './_lib.mjs';

const COVERS = [
  'api/src/main/java/dev/materione/api/logic/variable/KeyedVariableStore.java',
  'behavior/src/main/java/dev/materione/behavior/logic/VariableKeys.java',
  'behavior/src/main/java/dev/materione/behavior/logic/MapLogicContext.java',
  'content/src/main/java/dev/materione/content/variable/VariablesType.java',
  'plugin/src/main/java/dev/materione/plugin/logic/variable/KeyedValueStore.java',
  'plugin/src/main/java/dev/materione/plugin/logic/variable/KeyedScope.java',
  'plugin/src/main/java/dev/materione/plugin/logic/variable/DeclaredAccess.java',
  'plugin/src/main/java/dev/materione/plugin/logic/variable/RunVariables.java',
  'plugin/src/main/java/dev/materione/plugin/logic/action/SetVarAction.java',
  'plugin/src/main/java/dev/materione/plugin/logic/condition/VarCondition.java',
  'plugin/src/main/java/dev/materione/plugin/command/VarCommand.java',
  'fixtures/packs/keyedvars/**',
];

// The views over keyed state (views.md section 19, rows V4 and V5): the GUI kind's binding and the write observer.
const VIEW_COVERS = [
  ...COVERS,
  'plugin/src/main/java/dev/materione/plugin/view/**',
  'plugin/src/main/java/dev/materione/plugin/logic/action/view/**',
  'plugin/src/main/java/dev/materione/plugin/gui/event/GuiContexts.java',
  'plugin/src/main/java/dev/materione/plugin/gui/render/GuiRenderer.java',
];

/** The hover name of a slot of the client's open container, or 'empty'. */
async function slotName(ctx, slot) {
  return String(await ctx.exec(`def s = player.containerMenu.slots.get(${slot}).getItem()
return s.isEmpty() ? 'empty' : s.getHoverName().getString()`));
}

/** Reads a slot until it shows `want` or the wait runs out; returns what it last read. */
async function settledName(ctx, slot, want) {
  let name = await slotName(ctx, slot);
  for (let attempt = 0; attempt < 20 && name !== want; attempt++) {
    await ctx.sleep(150);
    name = await slotName(ctx, slot);
  }
  return name;
}

/** A real left click from the client on a slot of its open container. */
function click(ctx, slot) {
  return ctx.exec(`mc.gameMode.handleContainerInput(player.containerMenu.containerId, ${slot}, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player)
return 'clicked'`);
}

async function closeWindow(ctx) {
  try {
    await ctx.exec('player.closeContainer(); return "closed"');
  } catch { /* nothing open */ }
}

/** A trade id no earlier run used. */
function freshTrade(label) {
  return `${label}${Date.now().toString(36)}`;
}

export default [
  test({
    id: 'keyedvars.one-key-one-value',
    title: 'a keyed offer is one value per trade id: /kvoffer <a> 30 then /kvoffer <a> 12 reads "offer 42", /kvoffer <b> 5 reads "offer 5" (another key, another value), /kvready <a> then /kvshow <a> reads "offer 42 ready true" and /kvshow <b> "offer 5 ready false"',
    mode: 'auto',
    covers: COVERS,
    dependsOn: ['commands.give-basic'],
    timeoutMs: 120_000,
    steps: async (ctx) => {
      await ctx.reset();
      const a = freshTrade('ka');
      const b = freshTrade('kb');
      await typedChat(ctx, `kvoffer ${a} 30`, undefined, { waitForTree: true });
      await ctx.waitForChat(new RegExp(`CHECK trade ${a} offer 30`));
      await typedChat(ctx, `kvoffer ${a} 12`);
      await ctx.waitForChat(new RegExp(`CHECK trade ${a} offer 42`));
      await typedChat(ctx, `kvoffer ${b} 5`);
      await ctx.waitForChat(new RegExp(`CHECK trade ${b} offer 5`));
      await typedChat(ctx, `kvready ${a}`);
      await ctx.waitForServerLog(new RegExp(`MATERIONE-KEYEDVARS-READY Probe trade ${a}`));
      await typedChat(ctx, `kvshow ${a}`);
      await ctx.waitForChat(new RegExp(`CHECK trade ${a} offer 42 ready true`));
      await typedChat(ctx, `kvshow ${b}`);
      await ctx.waitForChat(new RegExp(`CHECK trade ${b} offer 5 ready false`));
    },
  }),

  test({
    id: 'keyedvars.var-command-by-key',
    title: '/materione var reaches a keyed value by key: "materione var set <k> keyedvars:offer 7" answers "keyedvars:offer = 7 (key: <k>)", /kvshow <k> then reads "offer 7", and "materione var get <k> keyedvars:offer" reads it back',
    mode: 'auto',
    covers: COVERS,
    dependsOn: ['commands.give-basic'],
    timeoutMs: 120_000,
    steps: async (ctx) => {
      await ctx.reset();
      const k = freshTrade('kv');
      const set = await ctx.rcon(`materione var set ${k} keyedvars:offer 7`);
      ctx.expect(set).toContain(`keyedvars:offer = 7 (key: ${k})`);
      await typedChat(ctx, `kvshow ${k}`, undefined, { waitForTree: true });
      await ctx.waitForChat(new RegExp(`CHECK trade ${k} offer 7 ready false`));
      const got = await ctx.rcon(`materione var get ${k} keyedvars:offer`);
      ctx.expect(got).toContain(`keyedvars:offer = 7 (key: ${k})`);
    },
  }),

  test({
    id: 'keyedvars.bound-window',
    title: 'a window opened with a key reads the keyed values of that key (views.md section 19): /kvwatch <k> opens keyedvars:trade bound to k, and "materione var set <k> keyedvars:offer 7" shows "Offer 7" in slot 11 with no refresh; a write to another key leaves it at "Offer 7"; a click on "Add 5" (slot 15) writes under the key of the window, so slot 11 reads "Offer 12" and "materione var get <k> keyedvars:offer" answers 12; /kvwallet, opened with no key, shows the own wallet of its viewer ("Wallet <n>" in slot 13) after the console writes it under the key Probe',
    mode: 'auto',
    covers: [...VIEW_COVERS, 'harness/src/main/java/dev/materione/harness/KeyedViewsRunner.java'],
    dependsOn: ['commands.give-basic'],
    timeoutMs: 180_000,
    steps: async (ctx) => {
      try {
        await ctx.reset();
        const k = freshTrade('qv');
        await typedChat(ctx, `kvwatch ${k}`, undefined, { waitForTree: true });
        await ctx.waitForServerLog(new RegExp(`MATERIONE-KEYEDVIEWS-OPEN Probe key ${k}`));
        await ctx.sleep(600);
        ctx.expect(await slotName(ctx, 11)).toBe('empty');

        ctx.expect(await ctx.rcon(`materione var set ${k} keyedvars:offer 7`)).toContain(`(key: ${k})`);
        ctx.expect(await settledName(ctx, 11, 'Offer 7')).toBe('Offer 7');
        await ctx.rcon(`materione var set ${k}x keyedvars:offer 9`);
        await ctx.sleep(600);
        ctx.expect(await slotName(ctx, 11)).toBe('Offer 7');

        await click(ctx, 15);
        ctx.expect(await settledName(ctx, 11, 'Offer 12')).toBe('Offer 12');
        ctx.expect(await ctx.rcon(`materione var get ${k} keyedvars:offer`)).toContain('keyedvars:offer = 12');

        const coins = 1 + (Date.now() % 50);
        await typedChat(ctx, 'kvwallet');
        await ctx.waitForServerLog(/MATERIONE-KEYEDVIEWS-WALLET Probe/);
        await ctx.rcon(`materione var set Probe keyedvars:wallet ${coins}`);
        ctx.expect(await settledName(ctx, 13, `Wallet ${coins}`)).toBe(`Wallet ${coins}`);
      } finally {
        await closeWindow(ctx);
      }
    },
  }),
];
