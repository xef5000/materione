package dev.materione.api.logic;

/**
 * Marks an {@link ExpressionFunction} whose value displayed text parses for formatting even when a player may have
 * written what it reads (logic.md section 47). Displayed text shows a value a player controls as written; a call to such
 * a function says the author knows the value is formatting the server wrote, such as a rank prefix kept in a string
 * variable. The built-in {@code formatted(text)} is one.
 *
 * <p>It concerns displayed text only: a console command still treats the value as text a player controls (section 46).
 */
public interface KeepsFormatting {
}
