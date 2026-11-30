package dev.materione.plugin.view;

import static org.assertj.core.api.Assertions.assertThat;

import dev.materione.api.NamespacedId;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.plugin.gui.GuiFixture;
import dev.materione.plugin.gui.GuiReads;
import dev.materione.plugin.gui.Viewer;
import dev.materione.plugin.gui.event.GuiContexts;
import dev.materione.plugin.gui.input.ClickKind;
import dev.materione.plugin.gui.input.GuiClick;
import dev.materione.plugin.gui.render.GuiRenderer;
import dev.materione.plugin.gui.render.RenderReporter;
import dev.materione.plugin.gui.session.GuiViewerState;
import dev.materione.plugin.view.open.OpenRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Views over keyed state (views.md section 6.2, row V5) on the real GUI runtime: a view opened with a key reads and writes
 * every keyed variable under that key, in its renders and in its rules, so two players who open one definition with one key
 * share its keyed state, and a write to that key, from either window or from outside, re-renders exactly the viewers of that
 * key. A view opened with no key renders each variable's own key for its viewer, and a write to a key its last render
 * resolved finds it.
 */
class KeyedViewsTest {

    private static final String TRADE = """
            trade:
              title: Trade
              container: chest_3
              layers:
                - id: offer
                  type: item
                  slot: 11
                  item: missing:nugget
                  visible_if: "vars.keyed.demo.offer > 0"
                - id: add
                  type: item
                  slot: 15
                  item: missing:emerald
              behavior:
                - on: gui.click
                  layer: add
                  do:
                    - set_var: {var: keyed.offer, op: add, value: 5}
            """;

    private static final String WALLET = """
            wallet:
              title: Wallet
              container: chest_3
              layers:
                - id: coins
                  type: item
                  slot: 13
                  item: missing:ingot
                  visible_if: "vars.keyed.demo.wallet > 0"
            """;

    private GuiFixture f;
    private VariableDeclaration offer;
    private VariableDeclaration wallet;
    private final AtomicLong tick = new AtomicLong(10);
    private final List<Runnable> queue = new ArrayList<>();
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private Viewer bob;
    private Viewer carol;

    @BeforeEach
    void setUp() {
        f = new GuiFixture();
        // the trade's offer is keyed by a command argument, which a view never has: a view opened with a key names it
        offer = f.variables.declareKeyed("demo", "offer", "${args.trade}", 0);
        // the wallet is keyed by the player, which a view renders for its own viewer
        wallet = f.variables.declareKeyed("demo", "wallet", "${player.name}", 0);
        f.windows.renderer = new GuiRenderer(RenderReporter.SILENT, f.variables.service());
        f.gui(TRADE);
        f.gui(WALLET);
        assertThat(f.diagnostics).as("a keyed read in a view needs none of its key's roots")
                .noneMatch(problem -> problem.code().code().equals("MTR-0060"));
        bob = Viewer.of(GuiFixture.player(UUID.randomUUID(), "Bob", new ArrayList<>()));
        carol = Viewer.of(GuiFixture.player(UUID.randomUUID(), "Carol", new ArrayList<>()));
        for (Viewer viewer : List.of(f.viewer, bob, carol)) {
            viewers.put(viewer.id(), viewer);
        }
        var index = ReadsIndex.of(GuiReads.of(f.view(), f.logic.lookup(), f.rerenders()));
        f.reads = index;
        var scheduler = new ViewScheduler(f.sessions, f.kinds, tick::get,
                (player, delay, task, retired) -> queue.add(task), viewers::get, ViewScheduler.RenderCounter.NONE);
        f.variables.service().writeObserver(new ViewChanges(() -> index, f.sessions, f.kinds, scheduler));
    }

    private ViewerRecord open(Viewer viewer, String gui, String key) {
        ViewerRecord record = f.opener.open(OpenRequest.of(viewer, "gui", GuiFixture.id(gui), Map.of(),
                OpenRequest.Cause.API, null, key)).record();
        assertThat(record).as("opened " + gui + " for " + viewer.name()).isNotNull();
        return record;
    }

    private void runQueue() {
        tick.incrementAndGet();
        List<Runnable> due = List.copyOf(queue);
        queue.clear();
        due.forEach(Runnable::run);
    }

    private static boolean shows(ViewerRecord record, int slot) {
        return GuiViewerState.of(record).rendered().slots().containsKey(slot);
    }

    @Test
    void twoViewersOpenedWithOneKeyShareItsValueAndAWriteToItReRendersBothAndNoOtherKey() {
        ViewerRecord alice = open(f.viewer, "trade", "t1");
        ViewerRecord bobs = open(bob, "trade", "t1");
        ViewerRecord carols = open(carol, "trade", "t2");
        assertThat(shows(alice, 11) || shows(bobs, 11) || shows(carols, 11)).isFalse();
        f.windows.log.clear();

        // a write from outside any view (a command run, the API) under the key t1
        assertThat(f.variables.putKeyed(offer, "t1", 12)).isTrue();
        runQueue();

        assertThat(shows(alice, 11)).as("Alice's window, bound to t1").isTrue();
        assertThat(shows(bobs, 11)).as("Bob's window, bound to t1").isTrue();
        assertThat(shows(carols, 11)).as("Carol's window is bound to t2").isFalse();
        assertThat(f.windows.log).as("only the viewers of t1 rendered").hasSize(2);
    }

    @Test
    void aRuleInAViewOpenedWithAKeyWritesUnderThatKey() {
        ViewerRecord alice = open(f.viewer, "trade", "t1");
        ViewerRecord bobs = open(bob, "trade", "t1");
        ViewerRecord carols = open(carol, "trade", "t2");

        // Bob clicks "add" in his window: the rule's set_var names the offer of t1, though no args.trade exists there
        f.router.route(new GuiClick(bob, bobs, 15, ClickKind.LEFT, 0));
        runQueue();

        assertThat(f.variables.getKeyed(offer, "t1")).isEqualTo(5.0);
        assertThat(f.variables.getKeyed(offer, "t2")).isEqualTo(0.0);
        assertThat(shows(alice, 11)).as("the other viewer of t1 re-rendered").isTrue();
        assertThat(shows(carols, 11)).isFalse();
    }

    @Test
    void aViewOpenedWithAKeyOffersItAsViewKeyAndANewKeyIsANewValue() {
        ViewerRecord alice = open(f.viewer, "trade", "t1");
        assertThat(alice.key()).contains("t1");
        assertThat(GuiContexts.build(f.viewer, alice, Map.of()).value("view.key")).isEqualTo("t1");

        f.variables.putKeyed(offer, "t9", 3);
        runQueue();
        assertThat(shows(alice, 11)).as("a write to another key does not reach it").isFalse();
        assertThat(f.sessions.showingKey("t1")).containsExactly(alice);
        assertThat(f.sessions.showingKey("t9")).isEmpty();
    }

    @Test
    void aViewOpenedWithNoKeyRendersEachVariablesOwnKeyAndAWriteToThatKeyFindsIt() {
        ViewerRecord alices = open(f.viewer, "wallet", null);
        ViewerRecord bobs = open(bob, "wallet", null);
        assertThat(alices.key()).isEmpty();
        assertThat(alices.renderedKeys().matches("Probe")).as("the render resolved the viewer's own key").isTrue();
        assertThat(bobs.renderedKeys().matches("Bob")).isTrue();
        f.windows.log.clear();

        f.variables.putKeyed(wallet, "Probe", 4);
        runQueue();

        assertThat(shows(alices, 13)).as("the viewer whose render resolved Probe").isTrue();
        assertThat(shows(bobs, 13)).as("Bob's wallet is another key").isFalse();
        assertThat(f.windows.log).hasSize(1);
    }

    @Test
    void theKeyIsNotTheViewKeyWhenTheViewWasOpenedWithNone() {
        ViewerRecord alice = open(f.viewer, "trade", null);

        // the offer's key (${args.trade}) cannot be rendered in a view, and the view names none: nothing is offered
        f.variables.putKeyed(offer, "t1", 7);
        runQueue();
        assertThat(shows(alice, 11)).isFalse();
        f.router.route(new GuiClick(f.viewer, alice, 15, ClickKind.LEFT, 0));
        assertThat(f.variables.getKeyed(offer, "t1")).as("a write with no key names no value").isEqualTo(7.0);
        assertThat(alice.renderedKeys().overflowing()).isFalse();
    }

    @Test
    void backReopensAViewUnderTheKeyItWasOpenedWith() {
        ViewerRecord trade = open(f.viewer, "trade", "t1");
        open(f.viewer, "wallet", null);

        ViewerRecord.Snapshot snapshot = f.sessions.history(f.viewer.id()).peek().orElseThrow();
        assertThat(snapshot.key()).isEqualTo("t1");
        ViewerRecord back = f.opener.open(OpenRequest.back(f.viewer, snapshot)).record();

        assertThat(back.definition()).isEqualTo(NamespacedId.of(GuiFixture.PACK, "trade"));
        assertThat(back.key()).contains("t1");
        assertThat(trade.isOpen()).isFalse();
    }
}
