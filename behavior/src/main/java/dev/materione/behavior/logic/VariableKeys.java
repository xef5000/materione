package dev.materione.behavior.logic;

import dev.materione.api.NamespacedId;
import dev.materione.api.logic.LogicContext;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.behavior.expr.ExprRoots;
import dev.materione.behavior.expr.FunctionResolver;
import dev.materione.behavior.interp.Template;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Renders the key of a {@code keyed} variable (logic.md §38, step 2): the declaration's {@code key:} template evaluated in
 * the run that reads or writes the variable. One place renders it, so an expression read, a {@code set_var} and a
 * {@code var} condition in the same run name the same value.
 *
 * <p>A key is a template of paths: it calls no function (it is compiled without the function registry, as
 * {@link Template#render} is) and it may not read a keyed variable, which would make a key depend on a key. Both are
 * reported when the variable is used ({@link #problem}); at run time such a key, and one that renders to empty text,
 * names no value: a read is the default and a write is refused.
 */
public final class VariableKeys {

    private static final String KEYED_PATH = "vars.keyed";

    private VariableKeys() {}

    /**
     * The key {@code declaration} names in {@code context}, or empty when it cannot name one (an unusable template, or
     * empty text, such as {@code ${args.trade}} in a run with no such argument).
     */
    public static Optional<String> render(VariableDeclaration declaration, LogicContext context) {
        if (declaration.keyed() == null) {
            return Optional.empty();
        }
        String source = declaration.keyed().key();
        if (problem(source).isPresent()) {
            return Optional.empty();
        }
        String key = Template.render(source, EngineExpressions.evaluationOf(context));
        return key.isEmpty() ? Optional.empty() : Optional.of(key);
    }

    /** What is wrong with a key template, or empty when it can be rendered. */
    public static Optional<String> problem(String source) {
        if (source == null || source.isBlank()) {
            return Optional.of("the key is empty");
        }
        if (source.contains(KEYED_PATH)) {
            return Optional.of("a key may not read a keyed variable");
        }
        try {
            Template.validate(source);
        } catch (IllegalArgumentException malformed) {
            return Optional.of("the key is not a valid template (a key calls no function): " + malformed.getMessage());
        }
        return Optional.empty();
    }

    /**
     * The roots each keyed variable's key reads, through {@code declared} (a compile-time lookup), for
     * {@link ExprRoots#collect(dev.materione.behavior.expr.ExprNode, Set, ExprRoots.KeyRoots)}.
     */
    public static ExprRoots.KeyRoots rootsOf(
            Function<NamespacedId, Optional<VariableDeclaration>> declared) {
        return id -> declared.apply(id)
                .filter(declaration -> declaration.scope() == VariableScope.KEYED)
                .map(declaration -> roots(declaration.keyed().key()))
                .orElse(Set.of());
    }

    /** The variable roots a key template reads ({@code args} for {@code ${args.trade}}); empty for an unusable key. */
    public static Set<String> roots(String source) {
        var roots = new LinkedHashSet<String>();
        if (problem(source).isPresent()) {
            return roots;
        }
        Template.compile(source, FunctionResolver.NONE).expressions()
                .forEach(expression -> ExprRoots.collect(expression.tree(), roots));
        return roots;
    }
}
