package dev.materione.behavior.logic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.materione.api.NamespacedId;
import dev.materione.api.logic.variable.VariableBinding;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableRef;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.api.logic.variable.VariableType;
import dev.materione.behavior.expr.ExprRoots;
import dev.materione.behavior.expr.ExpressionParser;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The key of a keyed variable (logic.md §38, step 2): rendered in the run, checked for what it reads. */
class VariableKeysTest {

    private static final NamespacedId OFFER = NamespacedId.of("trade", "offer");
    private static final VariableDeclaration OFFER_DECL = new VariableDeclaration(OFFER, VariableScope.KEYED,
            VariableType.NUMBER, 0, null, new VariableDeclaration.Keyed("trade-${args.trade}", 0, false));

    /** A binding over one keyed map, recording which key each call named. */
    private static final class KeyedBinding implements VariableBinding {
        final Map<String, Object> values = new HashMap<>();

        @Override
        public Optional<VariableDeclaration> declaration(NamespacedId id) {
            return OFFER.equals(id) ? Optional.of(OFFER_DECL) : Optional.empty();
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
        public Optional<Object> stored(VariableDeclaration declaration, String key) {
            return Optional.ofNullable(values.get(key));
        }
    }

    @Test
    void aViewOpenedWithAKeyNamesEveryKeyedValueByThatKey() {
        var binding = new KeyedBinding();
        binding.values.put("t7", 7.0);
        // a view's context has no args: the key it was opened with names the value
        var view = new MapLogicContext(Map.of("view", Map.of("key", "t7"))).withVariables(binding)
                .with(VariableKeys.BINDING, VariableKeys.Binding.of("t7"));

        assertThat(view.value("vars.keyed.trade.offer")).isEqualTo(7.0);
        assertThat(VariableKeys.render(OFFER_DECL, view)).contains("t7");
    }

    @Test
    void aViewOpenedWithNoKeyRendersTheTemplateAndRecordsTheKeyItRendered() {
        var seen = new java.util.ArrayList<String>();
        var view = new MapLogicContext(Map.of("args", Map.of("trade", "t1")))
                .with(VariableKeys.BINDING, new VariableKeys.Binding(null, seen::add));

        assertThat(VariableKeys.render(OFFER_DECL, view)).contains("trade-t1");
        assertThat(seen).containsExactly("trade-t1");
        assertThat(VariableKeys.Binding.of("").key()).as("an empty key is none").isNull();
    }

    @Test
    void aStepRunsInAViewWhereTheRootsOfferView() {
        assertThat(VariableKeys.inView(java.util.Set.of("player", "view", "vars"))).isTrue();
        assertThat(VariableKeys.inView(java.util.Set.of("player", "args"))).isFalse();
        assertThat(VariableKeys.inView(null)).as("an unknown schema is not a view").isFalse();
    }

    @Test
    void aReadRendersTheKeyInTheRunAndReadsTheValueUnderIt() {
        var binding = new KeyedBinding();
        binding.values.put("trade-t1", 42.0);
        var t1 = new MapLogicContext(Map.of("args", Map.of("trade", "t1"))).withVariables(binding);
        var t2 = new MapLogicContext(Map.of("args", Map.of("trade", "t2"))).withVariables(binding);

        assertThat(t1.value("vars.keyed.trade.offer")).isEqualTo(42.0);
        assertThat(t2.value("vars.keyed.trade.offer")).isEqualTo(0.0); // nothing under trade-t2: the default
        assertThat(VariableKeys.render(OFFER_DECL, t1)).contains("trade-t1");
    }

    @Test
    void aKeyThatRendersToNothingNamesNoValue() {
        VariableDeclaration bare = new VariableDeclaration(OFFER, VariableScope.KEYED, VariableType.NUMBER, 0, null,
                new VariableDeclaration.Keyed("${args.trade}", 0, false));
        var none = new MapLogicContext(Map.of()).withVariables(new KeyedBinding());

        assertThat(VariableKeys.render(bare, none)).isEmpty();
        assertThat(VariableKeys.render(new VariableDeclaration(OFFER, VariableScope.SERVER, VariableType.NUMBER, 0, null),
                none)).isEmpty();
    }

    @Test
    void aKeyMayCallNoFunctionAndReadNoKeyedVariable() {
        assertThat(VariableKeys.problem("${args.trade}")).isEmpty();
        assertThat(VariableKeys.problem("constant")).isEmpty();
        assertThat(VariableKeys.problem("${vars.keyed.trade.offer}")).hasValueSatisfying(
                problem -> assertThat(problem).contains("may not read a keyed variable"));
        assertThat(VariableKeys.problem("${lower(args.trade)}")).hasValueSatisfying(
                problem -> assertThat(problem).contains("calls no function"));
        assertThat(VariableKeys.problem(" ")).isPresent();
    }

    @Test
    void aKeyedReadCountsTheRootsItsKeyReads() {
        var roots = new LinkedHashSet<String>();
        ExprRoots.collect(ExpressionParser.parse("vars.keyed.trade.offer > 3").tree(), roots,
                VariableKeys.rootsOf(id -> OFFER.equals(id) ? Optional.of(OFFER_DECL) : Optional.empty()));

        assertThat(roots).containsExactlyInAnyOrder("vars", "args");
    }

    @Test
    void withoutKnowingTheDeclarationAKeyedReadAddsOnlyVars() {
        var roots = new LinkedHashSet<String>();
        ExprRoots.collect(ExpressionParser.parse("vars.keyed.trade.offer > 3").tree(), roots);

        assertThat(roots).containsExactly("vars");
    }

    @Test
    void keyedIsAReservedScopeWordAndAScopedReference() {
        assertThat(VariableRef.parse("keyed.offer", "trade"))
                .isEqualTo(new VariableRef.Persistent(VariableScope.KEYED, OFFER));
        assertThatThrownBy(() -> VariableRef.parse("keyed", "trade"))
                .hasMessageContaining("reserved scope word");
    }
}
