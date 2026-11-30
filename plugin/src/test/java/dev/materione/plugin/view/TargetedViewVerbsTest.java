package dev.materione.plugin.view;

import static org.assertj.core.api.Assertions.assertThat;

import dev.materione.api.NamespacedId;
import dev.materione.api.logic.ActionDescription;
import dev.materione.api.logic.ActionOutcome;
import dev.materione.api.logic.ActionType;
import dev.materione.api.logic.Facets;
import dev.materione.api.logic.ParamReader;
import dev.materione.api.logic.ResolvedTarget;
import dev.materione.api.logic.TargetKind;
import dev.materione.api.logic.variable.StackRef;
import dev.materione.api.logic.variable.VariableBinding;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.behavior.logic.EngineExpressions;
import dev.materione.behavior.logic.MapLogicContext;
import dev.materione.plugin.gui.GuiFixture;
import dev.materione.plugin.gui.Viewer;
import dev.materione.plugin.gui.event.GuiContexts;
import dev.materione.plugin.logic.action.view.CloseViewAction;
import dev.materione.plugin.logic.action.view.OpenViewAction;
import dev.materione.plugin.view.open.OpenRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@code target:} on {@code view.open} and {@code view.close} (views.md section 3.6, row V4), and {@code key:} on an open
 * (row V5): a flow run by one player opens a view for another, bound to a key, and closes the other side of a shared window
 * and nothing else. The target is what the engine resolved (logic.md section 39), handed to the action as its subject.
 */
class TargetedViewVerbsTest {

    private static final String MENU = "menu:\n  title: Menu\n  container: chest_3\n  layers: []\n";
    private static final String TRADE = "trade:\n  title: Trade\n  container: chest_3\n  layers: []\n";

    private GuiFixture f;
    private Player bobPlayer;
    private Viewer bob;
    private final List<LogRecord> logged = new ArrayList<>();
    private final Handler capture = new Handler() {
        @Override
        public void publish(LogRecord record) {
            logged.add(record);
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    };

    @BeforeEach
    void setUp() {
        f = new GuiFixture();
        f.gui(MENU);
        f.gui(TRADE);
        bobPlayer = GuiFixture.player(UUID.randomUUID(), "Bob", new ArrayList<>());
        bob = Viewer.of(bobPlayer);
        Logger.getLogger(OpenViewAction.class.getName()).addHandler(capture);
    }

    @AfterEach
    void tearDown() {
        Logger.getLogger(OpenViewAction.class.getName()).removeHandler(capture);
    }

    /** Alice's run (the fixture's player), in {@code record} when it is a GUI record, carrying {@code stack}. */
    private MapLogicContext alice(ViewerRecord record, StackRef stack) {
        MapLogicContext context = record != null
                ? GuiContexts.build(f.viewer, record, Map.of())
                : new MapLogicContext(Map.of("player", Map.of("name", f.viewer.name()))).with(Facets.PLAYER, f.player);
        return context.withVariables(binding(stack));
    }

    /** The same run, with the step aimed at {@code target}, as the engine hands a targeted action its subject. */
    private static MapLogicContext aimedAt(MapLogicContext context, Player target) {
        return context.with(ResolvedTarget.FACET, new ResolvedTarget() {
            @Override
            public Object anchor() {
                return target;
            }

            @Override
            public TargetKind kind() {
                return TargetKind.PLAYER;
            }

            @Override
            public String describe() {
                return "player " + target.getName();
            }
        });
    }

    private static VariableBinding binding(StackRef stack) {
        return new VariableBinding() {
            @Override
            public Optional<VariableDeclaration> declaration(NamespacedId id) {
                return Optional.empty();
            }

            @Override
            public Optional<Object> stored(VariableDeclaration declaration) {
                return Optional.empty();
            }

            @Override
            public boolean store(VariableDeclaration declaration, Object value) {
                return false;
            }

            @Override
            public Optional<StackRef> stack() {
                return Optional.ofNullable(stack);
            }
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ActionOutcome run(ActionType action, Map<String, Object> params, MapLogicContext context) {
        return action.execute(action.parse(ParamReader.of(params, EngineExpressions.INSTANCE)), context);
    }

    private ViewerRecord openFor(Viewer viewer, String gui, String key) {
        return f.opener.open(OpenRequest.of(viewer, "gui", GuiFixture.id(gui), Map.of(), OpenRequest.Cause.API, null,
                key)).record();
    }

    @Test
    void theOpenAndCloseVerbsAreTargetableAndTheOpenTakesAKey() {
        ActionDescription open = new OpenViewAction(f.bridge.view()).describe();
        ActionDescription close = new CloseViewAction(f.bridge.view()).describe();

        assertThat(open.targetable()).containsExactly(TargetKind.PLAYER);
        assertThat(close.targetable()).containsExactly(TargetKind.PLAYER);
        assertThat(open.self().parameters()).extracting(parameter -> parameter.id()).contains("key", "target");
        assertThat(close.self().parameters()).extracting(parameter -> parameter.id()).contains("target");
    }

    @Test
    void aTargetedOpenOpensTheViewForTheTargetBoundToTheKeyAndNotAboutTheRunsStack() {
        StackRef stack = () -> f.viewer.id();

        ActionOutcome outcome = run(new OpenViewAction(f.bridge.view()), Map.of("view", "trade", "key", "t1"),
                aimedAt(alice(null, stack), bobPlayer));

        assertThat(outcome).isEqualTo(ActionOutcome.OK);
        ViewerRecord bobs = f.sessions.current(bob.id(), "gui").orElseThrow();
        assertThat(bobs.definition()).isEqualTo(GuiFixture.id("trade"));
        assertThat(bobs.key()).contains("t1");
        assertThat(bobs.stack()).as("the run's stack is Alice's, not the view Bob was shown").isEmpty();
        assertThat(f.sessions.current(f.viewer.id(), "gui")).as("the run's own player is left alone").isEmpty();
    }

    @Test
    void anUntargetedOpenBindsTheRunsPlayerToTheRenderedKey() {
        ActionOutcome outcome = run(new OpenViewAction(f.bridge.view()),
                Map.of("view", "trade", "key", "trade-${player.name}"), alice(null, null));

        assertThat(outcome).isEqualTo(ActionOutcome.OK);
        assertThat(f.sessions.current(f.viewer.id(), "gui").orElseThrow().key()).contains("trade-Probe");
    }

    @Test
    void aKeyBoundToAViewThatReadsNoKeyedVariableIsKeptAndReportedOnce() {
        run(new OpenViewAction(f.bridge.view()), Map.of("view", "menu", "key", "t1"), alice(null, null));
        run(new OpenViewAction(f.bridge.view()), Map.of("view", "menu", "key", "t2"), alice(null, null));

        assertThat(f.sessions.current(f.viewer.id(), "gui").orElseThrow().key()).contains("t2");
        assertThat(logged).filteredOn(record -> record.getMessage().startsWith("MTR-0131")).hasSize(1);
    }

    @Test
    void aTargetedCloseWithNoViewClosesTheTargetsSideOfTheRunsSharedWindowOnly() {
        ViewerRecord alices = openFor(f.viewer, "trade", "t1");
        ViewerRecord bobs = openFor(bob, "trade", "t1");

        ActionOutcome outcome = run(new CloseViewAction(f.bridge.view()), Map.of(),
                aimedAt(alice(alices, null), bobPlayer));

        assertThat(outcome).isEqualTo(ActionOutcome.OK);
        assertThat(bobs.endedBecause()).isEqualTo(CloseReason.ACTION);
        assertThat(alices.isOpen()).as("the run's own window is closed by its own view.close").isTrue();
    }

    @Test
    void aTargetedCloseLeavesTheTargetsWindowOfAnotherKeyOrAnotherView() {
        ViewerRecord alices = openFor(f.viewer, "trade", "t1");
        ViewerRecord bobs = openFor(bob, "trade", "t2");

        ActionOutcome otherKey = run(new CloseViewAction(f.bridge.view()), Map.of(),
                aimedAt(alice(alices, null), bobPlayer));
        assertThat(otherKey).isEqualTo(ActionOutcome.failed("the target does not have demo:trade open with the key 't1'"));
        assertThat(bobs.isOpen()).isTrue();

        ViewerRecord bobsMenu = openFor(bob, "menu", null);
        ActionOutcome named = run(new CloseViewAction(f.bridge.view()), Map.of("view", "menu"),
                aimedAt(alice(alices, null), bobPlayer));
        assertThat(named).isEqualTo(ActionOutcome.OK);
        assertThat(bobsMenu.endedBecause()).isEqualTo(CloseReason.ACTION);
        assertThat(alices.isOpen()).isTrue();
    }

    @Test
    void aTargetedCloseFromARunInNoViewClosesTheTargetsCurrentView() {
        ViewerRecord bobs = openFor(bob, "menu", null);

        assertThat(run(new CloseViewAction(f.bridge.view()), Map.of(), aimedAt(alice(null, null), bobPlayer)))
                .isEqualTo(ActionOutcome.OK);
        assertThat(bobs.endedBecause()).isEqualTo(CloseReason.ACTION);
        assertThat(run(new CloseViewAction(f.bridge.view()), Map.of(), aimedAt(alice(null, null), bobPlayer)))
                .isEqualTo(ActionOutcome.failed("the target has no open view"));
    }
}
