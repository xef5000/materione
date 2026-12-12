package dev.materione.plugin.logic.support;

import dev.materione.api.logic.LogicContext;
import dev.materione.api.logic.ReadExecutor;
import dev.materione.api.logic.TemplateText;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Freezes an already-rendered parameter without evaluating it or its placeholders a second time. */
public record ResolvedText(String source) implements TemplateText {
    @Override public String render(LogicContext context) {
        return source;
    }

    public static CompletionStage<TemplateText> resolve(TemplateText text, LogicContext context, ReadExecutor reads) {
        return text.renderResumable(context, reads).thenApply(ResolvedText::new);
    }

    public static CompletionStage<Optional<TemplateText>> resolve(
            Optional<TemplateText> text, LogicContext context, ReadExecutor reads) {
        return text.isEmpty() ? CompletableFuture.completedFuture(Optional.empty())
                : resolve(text.get(), context, reads).thenApply(Optional::of);
    }

    /**
     * Freezes text rendered for display ({@link TemplateText#renderDisplay}, logic.md section 47): the values a player
     * controls stay marked to be shown as written, and rendering the frozen text, for display or not, gives that string.
     */
    public static CompletionStage<TemplateText> resolveDisplay(TemplateText text, LogicContext context, ReadExecutor reads) {
        return text.renderDisplayResumable(context, reads).thenApply(ResolvedText::new);
    }

    /** {@link #resolveDisplay(TemplateText, LogicContext, ReadExecutor)} for an optional parameter. */
    public static CompletionStage<Optional<TemplateText>> resolveDisplay(
            Optional<TemplateText> text, LogicContext context, ReadExecutor reads) {
        return text.isEmpty() ? CompletableFuture.completedFuture(Optional.empty())
                : resolveDisplay(text.get(), context, reads).thenApply(Optional::of);
    }
}
