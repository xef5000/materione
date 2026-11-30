package dev.materione.plugin.logic.variable;

import dev.materione.api.ApiResult;
import dev.materione.api.NamespacedId;
import dev.materione.api.diagnostics.DiagnosticCodes;
import dev.materione.api.logic.ReadUnavailableException;
import dev.materione.api.logic.variable.StackRef;
import dev.materione.api.logic.variable.StackVariableStore;
import dev.materione.api.logic.variable.VariableDeclaration;
import java.util.Optional;
import java.util.UUID;

/**
 * The item scope as {@code VariablesApi} reaches it (logic.md §38): the stack a player holds in the main hand, since an
 * API call names a player and not a stack. A run is given its own stack by its trigger and does not come through here.
 *
 * @param stackStore the item scope's store, or null when there is none
 * @param held finds the stack a player holds
 */
record HeldItemAccess(StackVariableStore stackStore, HeldStacks held) {

    /** The value on the stack {@code player} holds; an empty hand, an offline player or null reads the default. */
    ApiResult<Object> get(VariableDeclaration declared, UUID player) {
        if (stackStore == null) {
            return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED,
                    declared.id() + ": item variables are not available");
        }
        try {
            Optional<StackRef> stack = player == null ? Optional.empty() : held.mainHand(player);
            if (stack.isEmpty()) {
                return ApiResult.ok(declared.defaultValue());
            }
            return ApiResult.ok(stackStore.read(declared, stack.get()).orElse(declared.defaultValue()));
        } catch (ReadUnavailableException unavailable) {
            return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED,
                    declared.id() + " is unavailable: " + unavailable.getMessage());
        }
    }

    /** Writes {@code stored} (null clears it) on the stack {@code player} holds; fails when the hand is empty. */
    ApiResult<Object> set(VariableDeclaration declared, NamespacedId id, UUID player, Object stored) {
        if (stackStore == null) {
            return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED, id + ": item variables are not available");
        }
        if (player == null) {
            return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED,
                    id + " is an item variable: name the player holding the item");
        }
        Optional<StackRef> stack;
        try {
            stack = held.mainHand(player);
        } catch (ReadUnavailableException unavailable) {
            return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED,
                    id + " is unavailable: " + unavailable.getMessage());
        }
        if (stack.isEmpty() || !stackStore.write(declared, stack.get(), stored)) {
            return ApiResult.fail(DiagnosticCodes.VARIABLE_STORE_FAILED,
                    id + " could not be written (the player is offline, holds nothing, or the store refused)");
        }
        return ApiResult.ok(stored == null ? declared.defaultValue() : stored);
    }
}
