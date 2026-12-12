package dev.materione.plugin.logic.function;

import static dev.materione.plugin.logic.function.FunctionArgs.param;

import dev.materione.api.logic.ExpressionFunction;
import dev.materione.api.logic.FunctionDescription;
import dev.materione.api.logic.LogicContext;
import dev.materione.api.logic.SafeInCommands;
import dev.materione.api.registry.ParameterType;
import dev.materione.api.registry.SelfDescription;
import java.util.List;
import java.util.regex.Pattern;

/**
 * {@code word(text)}: the text when it is one word that is safe to insert into a command, and a failure otherwise
 * (logic.md section 46). A word is 1 to 128 ASCII letters, digits and {@code _ . : -}, starting with a letter, a digit or
 * {@code _}: a player name, a number, a namespaced id or a key fits; a space (a second argument), a leading {@code @} (a
 * selector), a leading {@code -} (a flag) or {@code /} does not. A failure fails the step that inserts it, so the
 * command does not run with the text left out.
 */
public final class WordFunction implements ExpressionFunction, SafeInCommands {

    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.:-]{0,127}");

    @Override
    public String id() {
        return "word";
    }

    @Override
    public FunctionDescription describe() {
        return FunctionDescription.of(new SelfDescription("Word",
                "The text when it is one word safe to insert into a command: 1 to 128 letters, digits and _ . : -, "
                        + "starting with a letter, a digit or _. Anything else (a space, a selector such as @a, a "
                        + "leading -) fails the step, so the command does not run",
                List.of(param("text", ParameterType.STRING, true, "The text to check")),
                "2.1.0"), ParameterType.STRING);
    }

    @Override
    public Object call(List<Object> arguments, LogicContext context) {
        String text = FunctionArgs.text(arguments.get(0)).orElse("");
        if (!WORD.matcher(text).matches()) {
            // the value itself is not repeated: it is text a player chose
            throw new IllegalArgumentException("word: the value is not one safe word (" + text.length()
                    + " characters; letters, digits and _ . : - only, starting with a letter, a digit or _)");
        }
        return text;
    }
}
