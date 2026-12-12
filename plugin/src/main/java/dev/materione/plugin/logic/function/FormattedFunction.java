package dev.materione.plugin.logic.function;

import static dev.materione.plugin.logic.function.FunctionArgs.param;

import dev.materione.api.logic.ExpressionFunction;
import dev.materione.api.logic.FunctionDescription;
import dev.materione.api.logic.KeepsFormatting;
import dev.materione.api.logic.LogicContext;
import dev.materione.api.registry.ParameterType;
import dev.materione.api.registry.SelfDescription;
import java.util.List;

/**
 * {@code formatted(text)}: the text unchanged, read for formatting when it is displayed (logic.md section 47). Displayed
 * text shows a value a player may control (a string variable, an argument) as written; {@code formatted} says the author
 * knows the value is formatting the server wrote, such as a rank prefix kept in a string variable. It changes nothing
 * outside displayed text: a console command still treats the value as text a player controls.
 */
public final class FormattedFunction implements ExpressionFunction, KeepsFormatting {

    @Override
    public String id() {
        return "formatted";
    }

    @Override
    public FunctionDescription describe() {
        return FunctionDescription.of(new SelfDescription("Formatted",
                "The text unchanged, with its colors and tags read when it is displayed. Displayed text shows a value a "
                        + "player may control (a string variable, an argument) as written; use this only for formatting "
                        + "the server itself wrote, such as a rank prefix",
                List.of(param("text", ParameterType.STRING, true, "The formatted text")),
                "2.1.0"), ParameterType.STRING);
    }

    @Override
    public Object call(List<Object> arguments, LogicContext context) {
        return FunctionArgs.text(arguments.get(0)).orElse(null);
    }
}
