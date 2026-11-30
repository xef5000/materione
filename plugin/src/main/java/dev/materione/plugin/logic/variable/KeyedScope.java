package dev.materione.plugin.logic.variable;

import dev.materione.api.ApiResult;
import dev.materione.api.NamespacedId;
import dev.materione.api.auth.ActorContext;
import dev.materione.api.diagnostics.Diagnostic;
import dev.materione.api.diagnostics.DiagnosticCodes;
import dev.materione.api.diagnostics.Severity;
import dev.materione.api.logic.variable.KeyedVariableStore;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import java.io.IOException;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The {@code keyed} scope's part of {@link VariableService} (logic.md §38, step 2): the registered store, its upkeep (the
 * durable file's flush and the bounded sweep of expired values) and the API's reads and writes by key.
 */
final class KeyedScope {

    /** At most this many expired keyed values are removed per upkeep tick (logic.md §38 decision 19). */
    static final int SWEEP_BATCH = 1_024;

    private final Function<NamespacedId, Optional<VariableDeclaration>> declared;
    private final Consumer<Diagnostic> diagnostics;
    private volatile KeyedValueStore values;
    private volatile KeyedVariableStore observed;

    KeyedScope(Function<NamespacedId, Optional<VariableDeclaration>> declared, Consumer<Diagnostic> diagnostics) {
        this.declared = declared;
        this.diagnostics = diagnostics;
    }

    /** Registers the store; returns the observed port the runs reach it through. */
    KeyedVariableStore register(KeyedValueStore store, Supplier<VariableWriteObserver> observer) {
        values = store;
        observed = new ObservedKeyedVariableStore(store, observer);
        return observed;
    }

    /** The registered store, or null. */
    KeyedValueStore values() {
        return values;
    }

    /** Writes the durable values when any changed; a failure is reported (MTR-0065) and retried next tick. */
    void flush() {
        KeyedValueStore store = values;
        if (store == null) {
            return;
        }
        try {
            store.flush();
        } catch (IOException failed) {
            diagnostics.accept(new Diagnostic(DiagnosticCodes.VARIABLE_STORE_FAILED, Severity.WARN,
                    "durable keyed variables could not be written: " + failed.getMessage(), null, null,
                    "check that the server's storage folder is writable; the write is retried"));
        }
    }

    /** Removes a bounded batch of expired values. */
    void sweep() {
        KeyedValueStore store = values;
        if (store != null) {
            store.sweep(SWEEP_BATCH);
        }
    }

    /** A keyed variable is reached by its key, which a player does not name. */
    static ApiResult<Object> refusedForPlayer(NamespacedId id) {
        return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED,
                id + " is a keyed variable: read and write it by key (getKeyed, setKeyed)");
    }

    /** {@code VariablesApi.getKeyed}: the value under {@code key}, or the default. */
    ApiResult<Object> get(NamespacedId id, String key) {
        Optional<VariableDeclaration> found = keyedDeclaration(id);
        if (found.isEmpty()) {
            return undeclared(id);
        }
        VariableDeclaration declaration = found.get();
        KeyedVariableStore store = observed;
        if (store == null) {
            return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED, id + ": keyed variables are not available");
        }
        return ApiResult.ok(key == null || key.isEmpty()
                ? declaration.defaultValue()
                : store.read(declaration, key).orElse(declaration.defaultValue()));
    }

    /** {@code VariablesApi.setKeyed}: checks the actor and the type, then writes under {@code key}. */
    ApiResult<Object> set(ActorContext actor, NamespacedId id, String key, Object value) {
        if (!actor.hasPermission(VariableService.PERMISSION)) {
            return ApiResult.fail(DiagnosticCodes.PERMISSION_DENIED, "no " + VariableService.PERMISSION + " permission");
        }
        Optional<VariableDeclaration> found = keyedDeclaration(id);
        if (found.isEmpty()) {
            return undeclared(id);
        }
        VariableDeclaration declaration = found.get();
        Object stored = null;
        if (value != null) {
            Optional<Object> coerced = declaration.type().coerce(value);
            if (coerced.isEmpty()) {
                return ApiResult.fail(DiagnosticCodes.VARIABLE_TYPE_MISMATCH,
                        "'" + value + "' is not a " + declaration.type().id() + " (" + id + ")");
            }
            stored = coerced.get();
        }
        KeyedVariableStore store = observed;
        if (key == null || key.isEmpty() || store == null || !store.write(declaration, key, stored)) {
            return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED,
                    id + " could not be written (no key, or the store refused)");
        }
        return ApiResult.ok(stored == null ? declaration.defaultValue() : stored);
    }

    private Optional<VariableDeclaration> keyedDeclaration(NamespacedId id) {
        return declared.apply(id).filter(declaration -> declaration.scope() == VariableScope.KEYED);
    }

    private static ApiResult<Object> undeclared(NamespacedId id) {
        return ApiResult.fail(DiagnosticCodes.VARIABLE_UNDECLARED, id + " is not a declared keyed variable");
    }
}
