package dev.materione.api.logic;

/**
 * Marks an {@link ExpressionFunction} whose value is safe to insert into a command that runs with privileges no player
 * has, whatever its arguments are: a single word with no selector, a number. When a step loads, the check for player
 * text in a console command (logic.md section 46, {@code MTR-0139}) treats a call to such a function as safe and does not
 * look inside it. The built-in {@code word(text)} is one; an addon may mark its own.
 *
 * <p>A function that carries this mark must keep its promise for every input: it returns a safe value or fails.
 */
public interface SafeInCommands {
}
