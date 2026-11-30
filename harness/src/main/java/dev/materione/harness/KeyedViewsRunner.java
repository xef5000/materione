package dev.materione.harness;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Views over keyed state on a real Paper server (views.md section 6.2, rows V4 and V5): one player's command opens the
 * {@code keyedvars:trade} window bound to a trade for themself and, with {@code target:}, for another player; a third player
 * watches another trade. A write to the trade, from a click in either window, from a command or from the console, re-renders
 * the two windows of that trade and not the third; a click on "leave" closes the other side's window with {@code target:};
 * the {@code wallet} window, opened with no key, follows its viewer's own key.
 *
 * <p>The players are the fake-connection players of {@link CrashRig} (real {@code ServerPlayer}s, no socket): a command is
 * the probe's {@code dprobe cmd}, a click a real container-click packet ({@code dprobe click}), and a window is read back with
 * {@code dprobe inv}, which lists the open top inventory as {@code slot:MATERIAL*amount}. The trade window shows its offer as
 * a stack of gold nuggets in slot 11 and its ready flag as lime dye in slot 13. Nothing here ran on Folia.
 */
public final class KeyedViewsRunner {

    private static final String M = "MATERIONE-KEYEDVIEWS-";
    private static final int OFFER_SLOT = 11;
    private static final int READY_SLOT = 13;
    private static final int ADD = 15;
    private static final int MARK = 16;
    private static final int LEAVE = 17;

    public HarnessResult run(HarnessOptions options) {
        List<String> problems = new ArrayList<>();
        CrashRig rig = null;
        try {
            rig = CrashRig.createForEscrow(options, "keyed-views", null, Set.of("keyedvars"));
            rig.boot();
            scenario(rig, problems);
            rig.stop();
            String log = rig.log().readAll();
            if (log == null) {
                problems.add("no server log");
            } else {
                for (String code : List.of("MTR-0022", "MTR-0054", "MTR-0057", "MTR-0060", "MTR-0063", "MTR-0064",
                        "MTR-0131", "behavior bridge failed")) {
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
        for (String player : List.of("Alice", "Bob", "Carol")) {
            rig.probe("join", player);
        }

        // V4 and V5: Alice's command opens the trade bound to t1 for her and, with target:, for Bob
        expect(rig, problems, "Alice opens trade t1 for herself and Bob", "dprobe cmd Alice kvtrade t1 Bob",
                M + "OPEN Bob key t1");
        if (!rig.log().readAll().contains(M + "OPEN Alice key t1")) {
            problems.add("Alice's own window did not open bound to t1");
        }
        expect(rig, problems, "Carol watches trade t2", "dprobe cmd Carol kvwatch t2", M + "OPEN Carol key t2");
        settle();
        for (String player : List.of("Alice", "Bob", "Carol")) {
            expectOffer(rig, problems, player, "a fresh window shows no offer", 0);
        }

        // a click in Bob's window writes the offer of the key his window was opened with
        click(rig, "Bob", ADD);
        expectOffer(rig, problems, "Alice", "Bob's click re-renders Alice's window of t1", 5);
        expectOffer(rig, problems, "Bob", "and Bob's own", 5);
        expectOffer(rig, problems, "Carol", "a window of t2 is another key", 0);

        // a command outside any view writes the same key
        expect(rig, problems, "Alice adds 7 to t1 by command", "dprobe cmd Alice kvoffer t1 7",
                "MATERIONE-KEYEDVARS-OFFER Alice trade t1 offer 12");
        settle();
        expectOffer(rig, problems, "Alice", "a command's write to t1 re-renders Alice's window", 12);
        expectOffer(rig, problems, "Bob", "and Bob's", 12);
        expect(rig, problems, "Carol adds 3 to t2", "dprobe cmd Carol kvoffer t2 3",
                "MATERIONE-KEYEDVARS-OFFER Carol trade t2 offer 3");
        settle();
        expectOffer(rig, problems, "Carol", "Carol's window shows t2", 3);
        expectOffer(rig, problems, "Bob", "t2 leaves the windows of t1 alone", 12);

        // the ready flag, marked in Alice's window, shows in both windows of t1 only
        click(rig, "Alice", MARK);
        expectReady(rig, problems, "Alice", "Alice marked t1 ready", true);
        expectReady(rig, problems, "Bob", "Bob sees t1 ready", true);
        expectReady(rig, problems, "Carol", "t2 is not ready", false);

        // the console reaches a keyed value by key, and its write re-renders the viewers of that key
        expect(rig, problems, "the console sets t1's offer", "materione var set t1 keyedvars:offer 20",
                "keyedvars:offer = 20 (key: t1)");
        settle();
        expectOffer(rig, problems, "Alice", "a console write to t1 re-renders Alice's window", 20);
        expectOffer(rig, problems, "Bob", "and Bob's", 20);

        // view.refresh by key runs, and leaves what each window shows as it was
        expect(rig, problems, "Carol refreshes every window of t2", "dprobe cmd Carol kvpoke t2", M + "POKE t2");
        settle();
        expectOffer(rig, problems, "Carol", "a refresh by key renders the same state", 3);

        // V4: Bob's "leave" closes Alice's side of the trade with target:, then his own
        click(rig, "Bob", LEAVE);
        expectClosed(rig, problems, "Alice", "Bob's leave closed Alice's side of the trade");
        expectClosed(rig, problems, "Bob", "and Bob's own");
        if (windowOf(rig, "Carol").isEmpty()) {
            problems.add("Carol's window of t2 was closed by a leave in t1");
        }

        // a view opened with no key renders its variable's own key for its viewer: a write to Alice's wallet reaches her
        // window, not Bob's
        expect(rig, problems, "Alice opens her wallet", "dprobe cmd Alice kvwallet", M + "WALLET Alice");
        expect(rig, problems, "Bob opens his wallet", "dprobe cmd Bob kvwallet", M + "WALLET Bob");
        expect(rig, problems, "the console fills Alice's wallet", "materione var set Alice keyedvars:wallet 9",
                "keyedvars:wallet = 9 (key: Alice)");
        settle();
        expectSlot(rig, problems, "Alice", "Alice's wallet shows her key's value", 13, "GOLD_INGOT*9");
        if (windowOf(rig, "Bob").contains("13:GOLD_INGOT")) {
            problems.add("Bob's wallet shows Alice's value: " + windowOf(rig, "Bob"));
        }
    }

    private static void expect(CrashRig rig, List<String> problems, String what, String command, String marker)
            throws Exception {
        try {
            rig.command(command, marker);
        } catch (IllegalStateException missing) {
            problems.add(what + ": " + missing.getMessage().lines().findFirst().orElse(""));
        }
    }

    private static void click(CrashRig rig, String player, int slot) throws Exception {
        rig.probe("click", player + " " + slot + " 0 PICKUP");
        settle();
    }

    /** A click's render is deferred by a tick when it would meet the click that caused it; a short wait covers it. */
    private static void settle() throws InterruptedException {
        Thread.sleep(600);
    }

    private static void expectOffer(CrashRig rig, List<String> problems, String player, String what, int offer)
            throws Exception {
        String window = windowOf(rig, player);
        boolean shows = window.contains(OFFER_SLOT + ":GOLD_NUGGET");
        boolean right = offer == 0 ? !shows : window.contains(OFFER_SLOT + ":GOLD_NUGGET*" + offer + ",");
        if (window.isEmpty() || !right) {
            problems.add(what + ": expected an offer of " + offer + ", " + player + "'s window is '" + window + "'");
        }
    }

    private static void expectReady(CrashRig rig, List<String> problems, String player, String what, boolean ready)
            throws Exception {
        String window = windowOf(rig, player);
        if (window.isEmpty() || window.contains(READY_SLOT + ":LIME_DYE") != ready) {
            problems.add(what + ": expected ready=" + ready + ", " + player + "'s window is '" + window + "'");
        }
    }

    private static void expectSlot(CrashRig rig, List<String> problems, String player, String what, int slot,
            String item) throws Exception {
        String window = windowOf(rig, player);
        if (!window.contains(slot + ":" + item + ",")) {
            problems.add(what + ": expected " + slot + ":" + item + ", " + player + "'s window is '" + window + "'");
        }
    }

    private static void expectClosed(CrashRig rig, List<String> problems, String player, String what) throws Exception {
        String window = windowOf(rig, player);
        if (!window.isEmpty()) {
            problems.add(what + ": " + player + " still has a window '" + window + "'");
        }
    }

    /**
     * The open top inventory as the probe lists it ({@code slot:MATERIAL*n,...}), or empty when the player has none: the
     * probe lists nothing for the player's own crafting grid.
     */
    private static String windowOf(CrashRig rig, String player) throws Exception {
        String line = rig.probe("inv", player);
        int from = line.indexOf("window=[");
        return from < 0 ? "" : line.substring(from + "window=[".length(), line.indexOf(']', from));
    }

    private static String firstLineWith(String log, String fragment) {
        return log.lines().filter(line -> line.contains(fragment)).findFirst().orElse("");
    }
}
