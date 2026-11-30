package dev.materione.behavior.expr;

import dev.materione.api.NamespacedId;
import java.util.Set;

/** Which variable roots an expression reads ({@code player} in {@code player.level > 3}). */
public final class ExprRoots {

    /**
     * The roots the key of a keyed variable reads (logic.md §38): {@code args} for a declaration whose key is
     * {@code ${args.trade}}, empty for an id that is not a declared keyed variable.
     */
    @FunctionalInterface
    public interface KeyRoots {

        /** No keyed variable is known: a keyed read adds no roots of its key. */
        KeyRoots NONE = id -> Set.of();

        Set<String> of(NamespacedId keyed);
    }

    private ExprRoots() {}

    /** As {@link #collect(ExprNode, Set, KeyRoots)}, knowing no keyed variable's key. */
    public static void collect(ExprNode node, Set<String> roots) {
        collect(node, roots, KeyRoots.NONE);
    }

    /**
     * Adds the first segment of every variable path in {@code node} to {@code roots}. A read of an item-scoped
     * variable ({@code vars.item.pack.key}, logic.md §38) is a read of the run's item stack, so it also adds
     * {@code item}: a trigger or GUI that provides no {@code item} root cannot name a stack, and the usual
     * unknown-root check (MTR-0060) says so. A read of a keyed variable ({@code vars.keyed.pack.key}) renders its key
     * in the run, so it also adds the roots of that key ({@code keys}).
     */
    public static void collect(ExprNode node, Set<String> roots, KeyRoots keys) {
        switch (node) {
            case ExprNode.Path path -> {
                if (!path.segments().isEmpty()) {
                    roots.add(path.segments().get(0));
                    scoped(path.segments(), roots, keys);
                }
            }
            case ExprNode.Unary unary -> collect(unary.operand(), roots, keys);
            case ExprNode.Binary binary -> {
                collect(binary.left(), roots, keys);
                collect(binary.right(), roots, keys);
            }
            case ExprNode.Ternary ternary -> {
                collect(ternary.condition(), roots, keys);
                collect(ternary.ifTrue(), roots, keys);
                collect(ternary.ifFalse(), roots, keys);
            }
            case ExprNode.Call call -> call.arguments().forEach(argument -> collect(argument, roots, keys));
            case ExprNode.Num ignored -> { }
            case ExprNode.Str ignored -> { }
            case ExprNode.Bool ignored -> { }
            case ExprNode.Null ignored -> { }
        }
    }

    private static void scoped(java.util.List<String> segments, Set<String> roots, KeyRoots keys) {
        if (segments.size() <= 2 || !"vars".equals(segments.get(0))) {
            return;
        }
        String scope = segments.get(1);
        if ("item".equals(scope)) {
            roots.add("item");
        } else if ("keyed".equals(scope) && segments.size() >= 4) {
            try {
                roots.addAll(keys.of(NamespacedId.of(segments.get(2), segments.get(3))));
            } catch (IllegalArgumentException malformed) {
                // not a variable id: nothing more is read
            }
        }
    }
}
