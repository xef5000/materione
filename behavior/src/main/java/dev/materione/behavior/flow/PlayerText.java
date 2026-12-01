package dev.materione.behavior.flow;

import dev.materione.api.NamespacedId;
import dev.materione.api.logic.DeclaredArguments;
import dev.materione.api.logic.SafeInCommands;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.api.logic.variable.VariableType;
import dev.materione.api.registry.ParameterType;
import dev.materione.behavior.expr.ExprNode;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Which parts of an inserted expression are text a player controls (logic.md section 46): what the check for a console
 * command's inserted values reports ({@code MTR-0139}).
 *
 * <p>A player controls a {@code string} argument ({@code args.x}, or {@code view.args.x} of a GUI), an argument the
 * resource does not declare (a named flow's call argument), a view's key ({@code view.key}), a declared {@code string}
 * variable (its value may have come from anywhere, a prompt's answer among others) and a dialog input ({@code input.x}).
 * Facts the server computes ({@code player.name}, {@code item.amount}), numbers, booleans, enumerated choices and online
 * players are not. A value is followed through the expression: only {@code +} can carry text through an operator (it
 * concatenates when either side is text), a function that returns a number or a boolean carries none, and a function
 * marked {@link SafeInCommands} makes its result safe whatever it reads. A run's local variables, which have no
 * declaration, and PlaceholderAPI tokens are not followed.
 */
final class PlayerText {

    /** The root of a dialog's typed inputs (dialogs.md section 5). */
    static final String INPUT_ROOT = "input";

    /**
     * What the classifier knows about the resource the step belongs to.
     *
     * @param arguments the typed arguments the resource declares, name to type ({@link DeclaredArguments})
     * @param variables the declared variables, by id
     */
    record Sources(Map<String, String> arguments, Function<NamespacedId, Optional<VariableDeclaration>> variables) {}

    private PlayerText() {}

    /** The paths in {@code tree} whose value a player controls, each with what it is, in the order written. */
    static List<String> in(ExprNode tree, Sources sources) {
        var found = new LinkedHashSet<String>();
        collect(tree, sources, found);
        return List.copyOf(found);
    }

    private static void collect(ExprNode node, Sources sources, Set<String> found) {
        switch (node) {
            case ExprNode.Path path -> describe(path.segments(), sources).ifPresent(found::add);
            // the other binary operators, and both unary ones, give a number or a boolean
            case ExprNode.Binary binary -> {
                if ("+".equals(binary.operator())) {
                    collect(binary.left(), sources, found);
                    collect(binary.right(), sources, found);
                }
            }
            case ExprNode.Ternary ternary -> {
                collect(ternary.ifTrue(), sources, found);
                collect(ternary.ifFalse(), sources, found);
            }
            case ExprNode.Call call -> {
                if (!(call.function() instanceof SafeInCommands) && !givesNoText(call.function().describe().returns())) {
                    call.arguments().forEach(argument -> collect(argument, sources, found));
                }
            }
            case ExprNode.Unary ignored -> { }
            case ExprNode.Num ignored -> { }
            case ExprNode.Str ignored -> { }
            case ExprNode.Bool ignored -> { }
            case ExprNode.Null ignored -> { }
        }
    }

    private static boolean givesNoText(ParameterType returns) {
        return returns == ParameterType.INTEGER || returns == ParameterType.DECIMAL
                || returns == ParameterType.BOOLEAN || returns == ParameterType.ENUM;
    }

    /** What a path is when a player controls its value, or empty. */
    private static Optional<String> describe(List<String> segments, Sources sources) {
        String path = String.join(".", segments);
        String root = segments.get(0);
        if (root.equals("args") && segments.size() >= 2) {
            return argument(path, segments.get(1), sources);
        }
        if (root.equals("view") && segments.size() >= 3 && segments.get(1).equals("args")) {
            return argument(path, segments.get(2), sources);
        }
        if (root.equals("view") && segments.size() == 2 && segments.get(1).equals("key")) {
            return Optional.of(path + " (the key the view was opened with)");
        }
        if (root.equals(INPUT_ROOT) && segments.size() >= 2) {
            return Optional.of(path + " (a dialog input)");
        }
        if (root.equals("vars") && segments.size() >= 4 && VariableScope.of(segments.get(1)).isPresent()) {
            try {
                NamespacedId id = NamespacedId.of(segments.get(2), segments.get(3));
                return sources.variables().apply(id)
                        .filter(declaration -> declaration.type() == VariableType.STRING)
                        .map(declaration -> path + " (a string variable)");
            } catch (IllegalArgumentException malformed) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private static Optional<String> argument(String path, String name, Sources sources) {
        String type = sources.arguments().get(name);
        if (type == null) {
            return Optional.of(path + " (an argument with no declared type)");
        }
        return DeclaredArguments.TEXT.equals(type) ? Optional.of(path + " (a string argument)") : Optional.empty();
    }
}
