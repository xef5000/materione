package dev.materione.plugin.logic.variable;

import dev.materione.api.diagnostics.DiagnosticCodes;
import dev.materione.api.logic.LogicContext;
import dev.materione.api.logic.ParamReader;
import dev.materione.api.logic.ParseRejection;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.behavior.logic.VariableKeys;
import java.util.Optional;

/**
 * What a step that names a declared variable needs, shared by {@code set_var} and the {@code var} condition so the two
 * agree: at load, the roots the variable's holder needs from the trigger ({@code item} for an item variable, the roots
 * of the key for a keyed one, logic.md §38); at run time, the stored value, which for a keyed variable is the value
 * under the key the declaration renders in this run.
 */
public final class DeclaredAccess {

    private DeclaredAccess() {}

    /**
     * Declares on {@code params} the roots {@code declaration}'s holder needs, so the trigger is checked when the step
     * loads ({@code MTR-0060}). A keyed variable whose key cannot be rendered is refused ({@code MTR-0022}).
     *
     * @param what the step and the variable, for the message ({@code "set_var writes keyed.trade.offer"})
     */
    public static void requireHolder(VariableDeclaration declaration, ParamReader params, String what) {
        switch (declaration.scope()) {
            case ITEM -> params.requireRoot("item", what);
            case KEYED -> {
                String key = declaration.keyed().key();
                VariableKeys.problem(key).ifPresent(problem -> {
                    throw new ParseRejection(DiagnosticCodes.EXPRESSION_INVALID,
                            declaration.id() + " is keyed by '" + key + "': " + problem);
                });
                for (String root : VariableKeys.roots(key)) {
                    params.requireKeyRoot(root, what + ", whose key '" + key + "' reads " + root);
                }
            }
            default -> { }
        }
    }

    /**
     * The key a keyed variable names in this run, or empty when its key renders to nothing; empty for every other
     * scope.
     */
    public static Optional<String> key(VariableDeclaration declaration, LogicContext context) {
        return declaration.scope() == VariableScope.KEYED
                ? VariableKeys.render(declaration, context)
                : Optional.empty();
    }

    /** The stored value of {@code declaration} for this run; empty when unset, expired or with no holder. */
    public static Optional<Object> stored(VariableDeclaration declaration, LogicContext context) {
        if (declaration.scope() == VariableScope.KEYED) {
            return key(declaration, context).flatMap(key -> context.variables().stored(declaration, key));
        }
        return context.variables().stored(declaration);
    }

    /** The effective value: the stored one, or the declared default. */
    public static Object value(VariableDeclaration declaration, LogicContext context) {
        return stored(declaration, context).orElse(declaration.defaultValue());
    }
}
