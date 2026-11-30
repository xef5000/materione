package dev.materione.api.logic.variable;

import dev.materione.api.ApiResult;
import dev.materione.api.NamespacedId;
import dev.materione.api.auth.ActorContext;
import dev.materione.api.diagnostics.DiagnosticCodes;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Declared persistent variables, read and written from Java (logic.md §3.3, §8; reached as
 * {@code api.logic().variables()}). The same declarations and stores the flows use, so an addon's
 * value and a rule's value are one value.
 *
 * <p>Reads are free. A write checks the actor's {@code materione.var} node first, like every other
 * runtime operation (MTR-0055), and fails with a diagnostic rather than throwing.
 */
public interface VariablesApi {

    /** Every declaration the live content defines, in pack order. */
    Collection<VariableDeclaration> declarations();

    /** The declaration of {@code id}, or empty when no live pack declares it. */
    Optional<VariableDeclaration> declaration(NamespacedId id);

    /**
     * The effective value of {@code id} for {@code player}: the stored value, or the declared default
     * when nothing is stored. Empty when the variable is undeclared or an online player's value is
     * unavailable on this thread and no acknowledged snapshot exists. A player-scope variable read
     * for an offline player (or for null) reads as the default, because that player's stored value is
     * not reachable from the server until they are online.
     * On Folia an off-owner read may return the latest acknowledged immutable snapshot; use
     * {@link #getResult} to distinguish an unavailable read from an undeclared variable.
     *
     * @param player the holder for player scope; ignored for server scope (pass null). For item scope (logic.md §38)
     *        the stack is the one {@code player} holds in the main hand: an empty hand, an offline player or null reads
     *        as the default
     */
    Optional<Object> get(NamespacedId id, UUID player);

    /** Like {@link #get}, with an explicit failure when no value can be supplied. */
    default ApiResult<Object> getResult(NamespacedId id, UUID player) {
        return get(id, player).map(ApiResult::ok)
                .orElseGet(() -> ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED,
                        "variable is undeclared or unavailable: " + id));
    }

    /**
     * Stores {@code value} for {@code player}; {@code null} clears it, so the next read returns the
     * default. For item scope the write lands on the stack {@code player} holds in the main hand, and fails
     * (MTR-0065) when the hand is empty.
     *
     * @return the stored value on success; a failure carries MTR-0055 (no {@code materione.var}),
     *         MTR-0063 (undeclared), MTR-0064 (the value does not fit the type) or MTR-0065 (no holder,
     *         or the store could not be written)
     */
    ApiResult<Object> set(ActorContext actor, NamespacedId id, UUID player, Object value);

    /**
     * The effective value of the keyed variable {@code id} under {@code key} (logic.md §38): the stored value, or the
     * declared default when nothing is stored or it has expired. {@link #get} cannot reach a keyed variable, because a
     * player does not name a key.
     *
     * @return a failure with MTR-0063 when {@code id} is not a declared keyed variable
     */
    default ApiResult<Object> getKeyed(NamespacedId id, String key) {
        return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED, "keyed variables are unavailable: " + id);
    }

    /**
     * Stores {@code value} for the keyed variable {@code id} under {@code key}; {@code null} clears it. The write
     * restarts the value's expiry.
     *
     * @return the stored value on success; a failure carries MTR-0055, MTR-0063, MTR-0064 or MTR-0065 as {@link #set}
     */
    default ApiResult<Object> setKeyed(ActorContext actor, NamespacedId id, String key, Object value) {
        return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED, "keyed variables are unavailable: " + id);
    }
}
