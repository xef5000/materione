package dev.materione.harness;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Keyed variables on a real Paper server (logic.md §38, step 2, #499): two players who name one trade read and write one
 * value, another trade has its own, {@code /materione var} reaches a value by key, and a {@code durable: true} value
 * survives a restart while a memory one does not.
 *
 * <p>The players are the fake-connection players of {@link CrashRig}, and a player's command is the probe's
 * {@code dprobe cmd} ({@code Player#performCommand}). The commands are the {@code keyedvars} fixture pack: each announces
 * itself with a {@code say MATERIONE-KEYEDVARS-...} line. Expiry is proven by the unit tests against a fake clock
 * ({@code KeyedValueStoreTest}, {@code KeyedScopeFlowTest}): a real minute of waiting buys nothing here. What a player sees
 * is the QA catalog's {@code keyedvars} suite.
 *
 * <p>This proves the logic on Paper, where every thread check is true; nothing here ran on Folia.
 */
public final class KeyedVarsRunner {

    private static final String M = "MATERIONE-KEYEDVARS-";

    public HarnessResult run(HarnessOptions options) {
        List<String> problems = new ArrayList<>();
        CrashRig rig = null;
        try {
            rig = CrashRig.createForEscrow(options, "keyed-vars", null, Set.of("keyedvars"));
            rig.boot();
            scenario(rig, problems);
            rig.stop();
            String log = rig.log().readAll();
            if (log == null) {
                problems.add("no server log");
            } else {
                for (String code : List.of("MTR-0021", "MTR-0022", "MTR-0060", "MTR-0063", "MTR-0064", "MTR-0065",
                        "behavior bridge failed")) {
                    if (log.contains(code)) {
                        problems.add("a diagnostic was logged (" + code + "): " + firstLineWith(log, code));
                    }
                }
            }
        } catch (Exception e) {
            problems.add("scenario error: " + e);
        } finally {
            if (rig != null) {
                rig.close();
            }
        }
        return new HarnessResult(problems.isEmpty(), problems, -1, rig == null ? null : rig.workspace().root,
                rig == null ? List.of() : rig.tailLines());
    }

    private static void scenario(CrashRig rig, List<String> problems) throws Exception {
        rig.probe("join", "Alice");
        rig.probe("join", "Bob");

        // two players, one trade: Alice and Bob both name t1, so they add to the same offer
        expect(rig, problems, "Alice offers 30 on trade t1", "dprobe cmd Alice kvoffer t1 30",
                M + "OFFER Alice trade t1 offer 30");
        expect(rig, problems, "Bob adds 12 to the same trade's offer", "dprobe cmd Bob kvoffer t1 12",
                M + "OFFER Bob trade t1 offer 42");
        // another key is another value
        expect(rig, problems, "trade t2 has its own offer", "dprobe cmd Bob kvoffer t2 5",
                M + "OFFER Bob trade t2 offer 5");
        expect(rig, problems, "Alice reads t1 as Bob left it", "dprobe cmd Alice kvshow t1",
                M + "SHOW Alice trade t1 offer 42 waiting");

        // the var condition reads under the run's key: marking t1 ready is seen by the other player, not on t2
        expect(rig, problems, "Bob marks t1 ready", "dprobe cmd Bob kvready t1", M + "READY Bob trade t1");
        expect(rig, problems, "Alice sees t1 ready", "dprobe cmd Alice kvshow t1", M + "SHOW Alice trade t1 offer 42 ready");
        expect(rig, problems, "t2 is still waiting", "dprobe cmd Alice kvshow t2", M + "SHOW Alice trade t2 offer 5 waiting");

        // the admin command reaches a keyed value by key, both ways
        expect(rig, problems, "/materione var get reads a keyed value by key", "materione var get t1 keyedvars:offer",
                "keyedvars:offer = 42 (key: t1)");
        expect(rig, problems, "/materione var set writes one", "materione var set t3 keyedvars:offer 7",
                "keyedvars:offer = 7 (key: t3)");
        expect(rig, problems, "and a run that names that key reads it", "dprobe cmd Alice kvshow t3",
                M + "SHOW Alice trade t3 offer 7 waiting");

        // durable: true survives a restart, the memory offer does not
        expect(rig, problems, "the ledger takes a durable value", "dprobe cmd Alice kvledger t1 40",
                M + "LEDGER trade t1 ledger 40");
        rig.stop();
        rig.boot();
        rig.probe("join", "Alice");
        expect(rig, problems, "the durable ledger survives a restart", "dprobe cmd Alice kvledger t1 2",
                M + "LEDGER trade t1 ledger 42");
        expect(rig, problems, "the memory offer does not", "dprobe cmd Alice kvshow t1",
                M + "SHOW Alice trade t1 offer 0 waiting");
    }

    /** Sends {@code command} and checks the marker arrives. */
    private static void expect(CrashRig rig, List<String> problems, String what, String command, String marker)
            throws Exception {
        try {
            rig.command(command, marker);
        } catch (IllegalStateException missing) {
            problems.add(what + ": " + missing.getMessage().lines().findFirst().orElse(""));
        }
    }

    private static String firstLineWith(String log, String fragment) {
        return log.lines().filter(line -> line.contains(fragment)).findFirst().orElse("");
    }
}
