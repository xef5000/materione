package dev.materione.plugin.logic.variable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.materione.api.NamespacedId;
import dev.materione.api.auth.ActorContext;
import dev.materione.api.diagnostics.Diagnostic;
import dev.materione.api.logic.ActionOutcome;
import dev.materione.api.logic.ParamReader;
import dev.materione.api.logic.ParseRejection;
import dev.materione.api.logic.Threading;
import dev.materione.api.logic.variable.CompileEnvironment;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.api.logic.variable.VariableType;
import dev.materione.behavior.logic.EngineExpressions;
import dev.materione.behavior.logic.MapLogicContext;
import dev.materione.core.runtime.RuntimeVariables;
import dev.materione.plugin.logic.action.SetVarAction;
import dev.materione.plugin.logic.condition.VarCondition;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The keyed scope through {@code set_var}, the {@code var} condition, an expression and the API, against the real service
 * (logic.md §38, step 2): two runs that render the same key share one value, another key has its own, and a run that
 * cannot render its key reads the default and cannot write.
 */
class KeyedScopeFlowTest {

    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final NamespacedId OFFER = NamespacedId.of("trade", "offer");
    private static final NamespacedId READY = NamespacedId.of("trade", "ready");
    private static final NamespacedId BROKEN = NamespacedId.of("trade", "broken");
    private static final VariableDeclaration OFFER_DECL = new VariableDeclaration(OFFER, VariableScope.KEYED,
            VariableType.NUMBER, 0, "Coins offered", new VariableDeclaration.Keyed("${args.trade}", 60_000, false));
    private static final VariableDeclaration READY_DECL = new VariableDeclaration(READY, VariableScope.KEYED,
            VariableType.BOOLEAN, false, null, new VariableDeclaration.Keyed("${args.trade}-${args.side}", 0, false));
    private static final VariableDeclaration BROKEN_DECL = new VariableDeclaration(BROKEN, VariableScope.KEYED,
            VariableType.NUMBER, 0, null, new VariableDeclaration.Keyed("${vars.keyed.trade.offer}", 0, false));
    private static final Map<NamespacedId, VariableDeclaration> DECLARED =
            Map.of(OFFER, OFFER_DECL, READY, READY_DECL, BROKEN, BROKEN_DECL);

    @TempDir
    Path dir;

    private final AtomicLong now = new AtomicLong(5_000_000);
    private final List<Diagnostic> diagnostics = new ArrayList<>();
    private final SetVarAction setVar = new SetVarAction();
    private final VarCondition varCondition = new VarCondition();

    private VariableService service() {
        var service = new VariableService(
                new PdcVariableStore(uuid -> Optional.empty()),
                new ServerVariableStore(dir.resolve("variables.json"), warning -> { }),
                () -> new RuntimeVariables(new LinkedHashMap<>(DECLARED)), diagnostics::add);
        service.keyedStore(new KeyedValueStore(null, warning -> { }, now::get));
        return service;
    }

    private static ParamReader reader(Map<String, Object> params) {
        return ParamReader.of(params, EngineExpressions.INSTANCE,
                CompileEnvironment.of("trade", id -> Optional.ofNullable(DECLARED.get(id))));
    }

    private static Map<String, Object> params(Object... keyValues) {
        var map = new LinkedHashMap<String, Object>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    /** A run for {@code player} whose command arguments are {@code args}. */
    private static MapLogicContext run(VariableService service, UUID player, Map<String, Object> args) {
        return new MapLogicContext(Map.of("args", args)).withVariables(service.bind(player));
    }

    private ActionOutcome offer(MapLogicContext context, int amount) {
        return setVar.execute(setVar.parse(reader(params("var", "keyed.offer", "op", "add", "value", amount))), context);
    }

    @Test
    void twoRunsThatNameTheSameKeyShareOneValueAndAnotherKeyHasItsOwn() {
        VariableService service = service();
        MapLogicContext steveOnT1 = run(service, STEVE, Map.of("trade", "t1"));
        MapLogicContext alexOnT1 = run(service, ALEX, Map.of("trade", "t1"));
        MapLogicContext alexOnT2 = run(service, ALEX, Map.of("trade", "t2"));

        assertThat(offer(steveOnT1, 30)).isEqualTo(ActionOutcome.OK);
        assertThat(offer(alexOnT1, 12)).isEqualTo(ActionOutcome.OK);
        assertThat(offer(alexOnT2, 5)).isEqualTo(ActionOutcome.OK);

        assertThat(steveOnT1.value("vars.keyed.trade.offer")).isEqualTo(42.0);
        assertThat(alexOnT1.value("vars.keyed.trade.offer")).isEqualTo(42.0);
        assertThat(alexOnT2.value("vars.keyed.trade.offer")).isEqualTo(5.0);
        assertThat(diagnostics).isEmpty();
    }

    @Test
    void theKeyIsAWholeTemplateNotOnePath() {
        VariableService service = service();
        MapLogicContext buyer = run(service, STEVE, Map.of("trade", "t1", "side", "buyer"));
        MapLogicContext seller = run(service, ALEX, Map.of("trade", "t1", "side", "seller"));

        setVar.execute(setVar.parse(reader(params("var", "keyed.ready", "value", true))), buyer);

        assertThat(buyer.value("vars.keyed.trade.ready")).isEqualTo(true);
        assertThat(seller.value("vars.keyed.trade.ready")).isEqualTo(false);
        assertThat(service.api().getKeyed(READY, "t1-buyer").value()).isEqualTo(true);
    }

    @Test
    void theVarConditionAndAnExpressionReadTheValueUnderTheRunsKey() {
        VariableService service = service();
        MapLogicContext context = run(service, STEVE, Map.of("trade", "t1"));
        VarCondition.Params atLeast = varCondition.parse(reader(params("var", "keyed.offer", "op", ">=", "value", 10)));
        assertThat(varCondition.test(atLeast, context)).isFalse();

        offer(run(service, ALEX, Map.of("trade", "t1")), 10);

        assertThat(varCondition.test(atLeast, context)).isTrue();
        assertThat(context.value("vars.keyed.trade.offer")).isEqualTo(10.0);
    }

    @Test
    void anExpiredValueReadsTheDefaultEverywhere() {
        VariableService service = service();
        MapLogicContext context = run(service, STEVE, Map.of("trade", "t1"));
        offer(context, 7);

        now.addAndGet(60_000);

        assertThat(context.value("vars.keyed.trade.offer")).isEqualTo(0.0);
        assertThat(service.api().getKeyed(OFFER, "t1").value()).isEqualTo(0.0);
        offer(context, 1);
        assertThat(context.value("vars.keyed.trade.offer")).isEqualTo(1.0);
    }

    @Test
    void aRunThatCannotRenderItsKeyReadsTheDefaultAndCannotWrite() {
        VariableService service = service();
        MapLogicContext noArgs = new MapLogicContext(Map.of()).withVariables(service.bind(STEVE));
        offer(run(service, ALEX, Map.of("trade", "")), 3); // an empty key names nothing either

        assertThat(noArgs.value("vars.keyed.trade.offer")).isEqualTo(0.0);
        ActionOutcome outcome = offer(noArgs, 5);

        assertThat(outcome).isInstanceOf(ActionOutcome.Failed.class);
        assertThat(((ActionOutcome.Failed) outcome).reason()).contains("renders to nothing");
        assertThat(service.keyedValues().size()).isZero();
    }

    @Test
    void aStepThatNamesAKeyedVariableNeedsTheRootsOfItsKeyAndRunsOnAnyThread() {
        ParamReader reader = reader(params("var", "keyed.offer", "value", 4));
        SetVarAction.Params parsed = setVar.parse(reader);

        assertThat(reader.requiredKeyRoots()).containsOnlyKeys("args");
        assertThat(reader.requiredKeyRoots().get("args"))
                .contains("trade:offer").contains("${args.trade}");
        assertThat(setVar.threading(parsed)).isEqualTo(Threading.ANY);

        ParamReader condition = reader(params("var", "trade:ready", "value", true));
        varCondition.parse(condition);
        assertThat(condition.requiredKeyRoots()).containsOnlyKeys("args");
    }

    @Test
    void aKeyThatReadsAKeyedVariableIsRefusedWhereItIsUsed() {
        assertThatThrownBy(() -> setVar.parse(reader(params("var", "keyed.broken", "value", 1))))
                .isInstanceOf(ParseRejection.class)
                .satisfies(rejection -> assertThat(((ParseRejection) rejection).code().code()).isEqualTo("MTR-0022"))
                .hasMessageContaining("may not read a keyed variable");
    }

    @Test
    void theApiReachesAKeyedValueByKeyAndRefusesAPlayerHolder() {
        VariableService service = service();
        ActorContext console = ActorContext.console();

        assertThat(service.api().setKeyed(console, OFFER, "t9", 11).ok()).isTrue();
        assertThat(run(service, STEVE, Map.of("trade", "t9")).value("vars.keyed.trade.offer")).isEqualTo(11.0);
        assertThat(service.api().setKeyed(console, OFFER, "t9", "lots").diagnostics().get(0).code().code())
                .isEqualTo("MTR-0064");
        assertThat(service.api().getKeyed(NamespacedId.of("trade", "nothing"), "t9").ok()).isFalse();
        assertThat(service.api().getResult(OFFER, STEVE).diagnostics().get(0).message()).contains("by key");
        assertThat(service.api().set(console, OFFER, STEVE, 1).ok()).isFalse();
    }

    @Test
    void theWriteObserverHearsTheKeyAKeyedWriteLandedUnder() {
        VariableService service = service();
        var heard = new ArrayList<String>();
        service.writeObserver(new VariableWriteObserver() {
            @Override
            public void written(VariableDeclaration declaration, UUID holder) {
                heard.add("uuid " + declaration.id());
            }

            @Override
            public void keyedWritten(VariableDeclaration declaration, String key) {
                heard.add(declaration.id() + " " + key);
            }
        });

        offer(run(service, STEVE, Map.of("trade", "t1")), 1);
        service.api().setKeyed(ActorContext.console(), OFFER, "t2", 3);

        assertThat(heard).containsExactly("trade:offer t1", "trade:offer t2");
    }
}
