package dev.materione.content.variable;

import static org.assertj.core.api.Assertions.assertThat;

import dev.materione.api.NamespacedId;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.api.logic.variable.VariableType;
import dev.materione.api.registry.ParameterType;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class VariablesTypeTest {

    private final VariablesType type = new VariablesType();
    private final Map<String, Map<String, Object>> templates = Map.of();

    private static Map<String, Object> definition(Object... keyValues) {
        var map = new LinkedHashMap<String, Object>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    private static NamespacedId id(String value) {
        return NamespacedId.of("shop", value);
    }

    @Nested
    class Schema {

        @Test
        void theTypeIsNamedVariableAndLivesInVariablesDirectory() {
            assertThat(type.name()).isEqualTo("variable");
            assertThat(type.directory()).isEqualTo("variables");
        }

        @Test
        void theSelfDescriptionListsTheKeysWithTheirChoices() {
            var parameters = type.describe().parameters();

            assertThat(parameters).extracting(p -> p.id())
                    .containsExactly("scope", "type", "default", "description", "key", "ttl", "durable");
            assertThat(parameters.get(0).required()).isTrue();
            assertThat(parameters.get(0).allowedValues())
                    .containsExactly("player", "server", "item", "session", "keyed");
            assertThat(parameters.get(1).allowedValues()).containsExactly("number", "string", "boolean");
            assertThat(parameters.get(2).type()).isEqualTo(ParameterType.RAW);
        }
    }

    @Nested
    class Parse {

        @Test
        void aPlayerNumberWithDefaultAndDescription() {
            var parsed = type.parse(id("coins"), definition(
                    "scope", "player", "type", "number", "default", 0, "description", "Shop coins"), templates);

            assertThat(parsed).contains(new VariableDeclaration(
                    id("coins"), VariableScope.PLAYER, VariableType.NUMBER, 0.0d, "Shop coins"));
        }

        @Test
        void anItemNumberIsHeldByTheStackAndTheDescriptionSaysDifferingStacksDoNotStack() {
            var parsed = type.parse(id("level"), definition(
                    "scope", "item", "type", "number", "default", 1, "description", "Weapon level"), templates);

            assertThat(parsed).contains(new VariableDeclaration(
                    id("level"), VariableScope.ITEM, VariableType.NUMBER, 1.0d, "Weapon level"));
            assertThat(type.describe().description()).contains("do not stack");
            assertThat(type.describe().parameters().get(0).description()).contains("do not stack");
        }

        @Test
        void aSessionVariableIsTypedAndDefaultedLikeAnyOtherScope() {
            var parsed = type.parse(id("tab"), definition(
                    "scope", "session", "type", "string", "default", "all", "description", "Selected tab"), templates);

            assertThat(parsed).contains(new VariableDeclaration(
                    id("tab"), VariableScope.SESSION, VariableType.STRING, "all", "Selected tab"));
            assertThat(type.describe().parameters().get(0).description()).contains("one open view");
        }

        @Test
        void aServerStringDefaultsToTheEmptyText() {
            var parsed = type.parse(id("motd"), definition("scope", "server", "type", "string"), templates);

            assertThat(parsed.orElseThrow()).isInstanceOfSatisfying(VariableDeclaration.class, declaration -> {
                assertThat(declaration.scope()).isEqualTo(VariableScope.SERVER);
                assertThat(declaration.defaultValue()).isEqualTo("");
                assertThat(declaration.description()).isEmpty();
            });
        }

        @Test
        void aBooleanDefaultsToFalse() {
            var parsed = type.parse(id("claimed"), definition("scope", "player", "type", "boolean"), templates);

            assertThat(parsed.orElseThrow()).isInstanceOfSatisfying(VariableDeclaration.class,
                    declaration -> assertThat(declaration.defaultValue()).isEqualTo(false));
        }

        @Test
        void rejectsAnUnknownScopeOrType() {
            assertThat(type.parse(id("x"), definition("scope", "world", "type", "number"), templates)).isEmpty();
            assertThat(type.parse(id("x"), definition("scope", "player", "type", "int"), templates)).isEmpty();
            assertThat(type.parse(id("x"), definition("type", "number"), templates)).isEmpty();
        }

        @Test
        void rejectsADefaultOfTheWrongType() {
            assertThat(type.parse(id("coins"),
                    definition("scope", "player", "type", "number", "default", "lots"), templates)).isEmpty();
            assertThat(type.parse(id("claimed"),
                    definition("scope", "player", "type", "boolean", "default", "yes"), templates)).isEmpty();
        }

        @Test
        void unknownKeysAreIgnoredAndTheDefinitionIsUntouched() {
            var raw = definition("scope", "player", "type", "number", "x-note", "kept");
            var parsed = type.parse(id("coins"), raw, templates);

            assertThat(parsed).isPresent();
            assertThat(raw).containsEntry("x-note", "kept");
        }

        @Test
        void aKeyedVariableCarriesItsKeyTtlAndDurability() {
            var parsed = type.parse(id("offer"), definition("scope", "keyed", "key", "${args.trade}", "type", "number",
                    "ttl", "60s", "durable", true), templates);

            assertThat(parsed).contains(new VariableDeclaration(id("offer"), VariableScope.KEYED, VariableType.NUMBER,
                    0.0d, "", new VariableDeclaration.Keyed("${args.trade}", 60_000, true)));
        }

        @Test
        void aKeyedTtlIsWholeTicksOrADurationAndIsOptional() {
            assertThat(VariablesType.ttlMillis(null)).isZero();
            assertThat(VariablesType.ttlMillis(40)).isEqualTo(2_000);
            assertThat(VariablesType.ttlMillis("1m30s")).isEqualTo(90_000);
            var plain = type.parse(id("ready"), definition("scope", "keyed", "key", "${args.trade}", "type", "boolean"),
                    templates);
            assertThat(plain.orElseThrow()).isInstanceOfSatisfying(VariableDeclaration.class, declaration -> {
                assertThat(declaration.keyed().expires()).isFalse();
                assertThat(declaration.keyed().durable()).isFalse();
            });
        }

        @Test
        void aKeyedVariableWithNoKeyOrAnUnreadableTtlOrDurableIsRejected() {
            assertThat(type.parse(id("x"), definition("scope", "keyed", "type", "number"), templates)).isEmpty();
            assertThat(type.parse(id("x"), definition("scope", "keyed", "key", " ", "type", "number"), templates))
                    .isEmpty();
            assertThat(type.parse(id("x"), definition("scope", "keyed", "key", "k", "type", "number", "ttl", "soon"),
                    templates)).isEmpty();
            assertThat(type.parse(id("x"), definition("scope", "keyed", "key", "k", "type", "number", "ttl", 5),
                    templates)).isEmpty(); // fewer than 20 ticks, as a timer's interval
            assertThat(type.parse(id("x"), definition("scope", "keyed", "key", "k", "type", "number", "durable", "yes"),
                    templates)).isEmpty();
        }

        @Test
        void keyTtlOrDurableOnAnotherScopeIsRejected() {
            assertThat(type.parse(id("x"), definition("scope", "player", "type", "number", "key", "k"), templates))
                    .isEmpty();
            assertThat(type.parse(id("x"), definition("scope", "server", "type", "number", "ttl", "60s"), templates))
                    .isEmpty();
            assertThat(type.parse(id("x"), definition("scope", "item", "type", "number", "durable", false), templates))
                    .isEmpty();
        }

        @Test
        void compileProducesNoPackOutput() {
            // the declaration is runtime state; the type emits nothing into the pack
            type.compile(new Object(), id("coins"), null, null);
        }
    }
}
