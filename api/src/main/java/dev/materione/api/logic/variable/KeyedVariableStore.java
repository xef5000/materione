package dev.materione.api.logic.variable;

import java.util.Optional;
import java.util.UUID;

/**
 * The key-addressed view of the {@link VariableStore} port for {@link VariableScope#KEYED} (logic.md §38, step 2).
 * As {@link StackVariableStore} does for the item scope, it adds overloads that take the holder the scope needs, here
 * the rendered key, without changing a {@code UUID}-keyed adapter; a cross-server adapter (#25) implements this
 * interface to share keyed values between servers.
 *
 * <p>Implementations hold values, never defaults: an unset or expired value reads as empty, and the caller supplies
 * the declaration's default. Expiry is the store's: a value written under a declaration with a
 * {@link VariableDeclaration.Keyed#ttlMillis() ttl} reads as empty once it is older than that, whether or not anything
 * has removed it yet, and a write refreshes it. Values are already of the declared type. A keyed store is safe to call
 * from any thread.
 */
public interface KeyedVariableStore extends VariableStore {

    /** Always {@link VariableScope#KEYED}. */
    @Override
    default VariableScope scope() {
        return VariableScope.KEYED;
    }

    /** A keyed store has no UUID holder; the key-aware methods below are its contract. */
    @Override
    default Optional<Object> read(VariableDeclaration declaration, UUID holder) {
        return Optional.empty();
    }

    /** A keyed store refuses a UUID holder; callers provide the rendered key. */
    @Override
    default boolean write(VariableDeclaration declaration, UUID holder, Object value) {
        return false;
    }

    /** The live value under {@code key}, or empty when none is stored or it has expired. */
    Optional<Object> read(VariableDeclaration declaration, String key);

    /**
     * Stores {@code value} under {@code key}, or clears it when it is null, and restarts its expiry.
     *
     * @return false when the value does not fit the declared type or the store refused it
     */
    boolean write(VariableDeclaration declaration, String key, Object value);

    /**
     * Atomically applies a pure operation to the value under {@code key} with respect to every other write of that key,
     * reading an expired value as the default.
     */
    VariableOps.Outcome mutate(VariableDeclaration declaration, String key, VariableOp operation, Object operand);
}
