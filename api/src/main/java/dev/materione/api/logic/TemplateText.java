package dev.materione.api.logic;

import java.util.concurrent.CompletionStage;

/**
 * A parameter value that may contain {@code ${expression}} segments and {@code %placeholder%}
 * tokens (logic.md §2.5: every parameter is a template). Obtained from
 * {@link ParamReader#template}; the malformed-{@code ${}} check happens at that call, at load, so
 * rendering cannot fail on syntax.
 *
 * <p>Rendering is a pure read of the context (an expression that cannot evaluate renders as an
 * empty or partial value or throws {@link IllegalStateException}; the engine contains it). It is
 * cheap enough for the click path: the source was parsed once.
 */
public interface TemplateText {

    /** The authored text, as written. */
    String source();

    /**
     * Renders against {@code context}: evaluates each {@code ${...}} segment, then applies
     * {@link LogicContext#applyPlaceholders}.
     */
    String render(LogicContext context);

    /** Renders once, allowing registered reads to continue on their owners. */
    default CompletionStage<String> renderResumable(LogicContext context, ReadExecutor executor) {
        return executor.on(Threading.ANY, () -> render(context));
    }

    /**
     * Renders for displayed text (logic.md section 47): as {@link #render}, except that the value of each
     * {@code ${...}} a player may control is marked with {@link LiteralText}, so the text pipeline shows it as written,
     * and {@code %placeholders%} are applied around it, never inside it. A template that knows nothing of its values
     * renders as {@link #render} does.
     */
    default String renderDisplay(LogicContext context) {
        return render(context);
    }

    /** {@link #renderDisplay}, allowing registered reads to continue on their owners. */
    default CompletionStage<String> renderDisplayResumable(LogicContext context, ReadExecutor executor) {
        return renderResumable(context, executor);
    }
}
