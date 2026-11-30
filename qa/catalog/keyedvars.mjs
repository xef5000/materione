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
];
