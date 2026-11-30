package dev.materione.behavior.logic;

import dev.materione.api.NamespacedId;
import dev.materione.api.logic.ContextFacet;
import dev.materione.api.logic.LogicContext;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.behavior.expr.ExprRoots;
import dev.materione.behavior.expr.FunctionResolver;
import dev.materione.behavior.interp.Template;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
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
 *
 * <p><b>In a view</b> (views.md §6.2) the key comes from the view, not from the template: a view opened with a key
 * ({@code view.open: {view: trade, key: "${args.trade}"}}) reads and writes every keyed variable under that key, in its
 * renders and in the rules it runs, as a view opened by an item run reads the item scope from its stack. A view opened
 * without one renders each template as any run does, and records the keys it rendered so a write to one of them can
 * find it. Both travel in the {@link #BINDING} facet of the view's contexts.
 */
public final class VariableKeys {

    private static final String KEYED_PATH = "vars.keyed";

    /** The root every view's context offers ({@code view.*}); a step compiled where it exists runs in a view. */
    public static final String VIEW_ROOT = "view";

    /**
     * A view's key binding, carried by the contexts of its renders and its runs (views.md §6.2).
     *
     * @param key the key the view was opened with; null for a view opened with none, which renders each template
     * @param resolved told each key a template rendered to in this context: a render records them on its viewer, so
     *     the write observer can match a write to that key (views.md §5.3)
     */
    public record Binding(String key, Consumer<String> resolved) {

        /** A view opened with no key, recording nothing. */
        public static final Binding UNBOUND = new Binding(null, null);

        public Binding {
            key = key == null || key.isEmpty() ? null : key;
            resolved = resolved == null ? ignored -> { } : resolved;
        }

        /** A view opened with {@code key}, or with none when it is null or empty. */
        public static Binding of(String key) {
            return new Binding(key, null);
        }
    }

    /** The facet a view's contexts carry its {@link Binding} in. */
    public static final ContextFacet<Binding> BINDING = ContextFacet.of("materione:key-binding", Binding.class);

    private VariableKeys() {}

    /**
     * Whether a step compiled against {@code roots} runs in a view: such a step names its keyed values by the view's key
     * and needs none of a key's own roots. Null roots (an unknown trigger schema) are not a view.
     */
    public static boolean inView(Set<String> roots) {
        return roots != null && roots.contains(VIEW_ROOT);
    }

    /**
     * The key {@code declaration} names in {@code context}, or empty when it cannot name one (an unusable template, or
     * empty text, such as {@code ${args.trade}} in a run with no such argument). In a view opened with a key, that key.
     */
    public static Optional<String> render(VariableDeclaration declaration, LogicContext context) {
        if (declaration.keyed() == null) {
            return Optional.empty();
        }
        Optional<Binding> binding = context.facet(BINDING);
        if (binding.isPresent() && binding.get().key() != null) {
            return Optional.of(binding.get().key());
        }
        String source = declaration.keyed().key();
        if (problem(source).isPresent()) {
            return Optional.empty();
        }
        String key = Template.render(source, EngineExpressions.evaluationOf(context));
        if (key.isEmpty()) {
            return Optional.empty();
        }
        binding.ifPresent(bound -> bound.resolved().accept(key));
        return Optional.of(key);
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
