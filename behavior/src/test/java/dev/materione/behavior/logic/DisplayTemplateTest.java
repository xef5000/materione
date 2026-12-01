package dev.materione.behavior.logic;

import static org.assertj.core.api.Assertions.assertThat;

import dev.materione.api.NamespacedId;
import dev.materione.api.logic.ExpressionFunction;
import dev.materione.api.logic.FunctionDescription;
import dev.materione.api.logic.KeepsFormatting;
import dev.materione.api.logic.LiteralText;
import dev.materione.api.logic.LogicContext;
import dev.materione.api.logic.ReadExecutor;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.api.logic.variable.VariableType;
import dev.materione.api.registry.ParameterSchema;
import dev.materione.api.registry.ParameterType;
import dev.materione.api.registry.SelfDescription;
import dev.materione.behavior.expr.ExpressionParser;
import dev.materione.behavior.expr.FunctionResolver;
import dev.materione.behavior.expr.PlayerText;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * A template rendered for displayed text (logic.md section 47): a value a player may control is marked to be shown as
 * written and kept out of placeholders; a server fact, a number and the author's own formatting are not; a function
 * marked {@link KeepsFormatting} lets the author keep formatting the server wrote.
 */
class DisplayTemplateTest {

    /** A {@code keep(text)} marked {@link KeepsFormatting}. */
    private static final class Keep implements ExpressionFunction, KeepsFormatting {
        @Override
        public String id() {
            return "keep";
        }

        @Override
        public FunctionDescription describe() {
            return FunctionDescription.of(new SelfDescription("Keep", "", List.of(
                    new ParameterSchema("text", ParameterType.STRING, true, null, "", null, null)), "1.0.0"),
                    ParameterType.STRING);
        }

        @Override
        public Object call(List<Object> arguments, LogicContext context) {
            return arguments.get(0);
        }
    }

    private static final FunctionResolver FUNCTIONS =
            name -> name.equals("keep") ? Optional.of(new Keep()) : Optional.empty();

    private static Optional<VariableDeclaration> variable(NamespacedId id) {
        return switch (id.toString()) {
            case "shop:nick" -> Optional.of(new VariableDeclaration(id, VariableScope.PLAYER, VariableType.STRING, "", ""));
            case "shop:coins" -> Optional.of(new VariableDeclaration(id, VariableScope.PLAYER, VariableType.NUMBER, 0d, ""));
            default -> Optional.empty();
        };
    }

    private final EngineExpressions display =
            EngineExpressions.with(FUNCTIONS).displaying(PlayerText.displayed(DisplayTemplateTest::variable));

    private final LogicContext context = new MapLogicContext(Map.of(
            "args", Map.of("name", "<red>X %secret%", "count", 3d),
            "player", Map.of("name", "Alex"),
            "view", Map.of("key", "k<b>")))
            .withPlaceholders(text -> text.replace("%secret%", "LEAK").replace("%server%", "Lobby"));

    @Test
    void aValueAPlayerControlsIsMarkedAndPlaceholdersAreNotAppliedInsideIt() {
        var template = display.template("Hi ${args.name} on %server%, key ${view.key}");

        assertThat(template.renderDisplay(context))
                .isEqualTo("Hi " + LiteralText.wrap("<red>X %secret%") + " on Lobby, key " + LiteralText.wrap("k<b>"));
        // a command renders as it always did
        assertThat(template.render(context)).isEqualTo("Hi <red>X LEAK on Lobby, key k<b>");
    }

    @Test
    void serverFactsNumbersAndTheAuthorsFormattingAreNotMarked() {
        assertThat(display.template("<yellow>${player.name} ${args.count * 2} ${'<b>' + player.name}")
                .renderDisplay(context)).isEqualTo("<yellow>Alex 6 <b>Alex");
        assertThat(display.template("${keep(args.name)}").renderDisplay(context)).isEqualTo("<red>X LEAK");
    }

    @Test
    void formattingWrittenInTheSameExpressionAsPlayerTextIsShownAsWrittenWithIt() {
        assertThat(display.template("${'<gold>' + args.name}").renderDisplay(context))
                .isEqualTo(LiteralText.wrap("<gold><red>X %secret%"));
    }

    @Test
    void aStringVariableIsPlayerTextAndANumberVariableIsNot() {
        var displayed = PlayerText.displayed(DisplayTemplateTest::variable);

        assertThat(displayed.test(ExpressionParser.parse("vars.player.shop.nick", FUNCTIONS).tree())).isTrue();
        assertThat(displayed.test(ExpressionParser.parse("vars.player.shop.coins", FUNCTIONS).tree())).isFalse();
        assertThat(displayed.test(ExpressionParser.parse("keep(vars.player.shop.nick)", FUNCTIONS).tree())).isFalse();
    }

    @Test
    void theResumableRenderGivesTheSameStringAndACompilerThatDisplaysNothingRendersAsBefore() {
        var template = display.template("Hi ${args.name} on %server%");

        assertThat(template.renderDisplayResumable(context, ReadExecutor.INLINE).toCompletableFuture().join())
                .isEqualTo(template.renderDisplay(context));
        assertThat(EngineExpressions.with(FUNCTIONS).template("Hi ${args.name}").renderDisplay(context))
                .isEqualTo("Hi <red>X LEAK");
    }
}
