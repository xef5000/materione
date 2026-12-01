package dev.materione.behavior.logic;

import dev.materione.api.logic.ExpressionCompiler;
import dev.materione.api.logic.LiteralText;
import dev.materione.api.logic.LogicContext;
import dev.materione.api.logic.TemplateText;
import dev.materione.api.logic.ValueExpression;
import dev.materione.api.logic.ReadExecutor;
import dev.materione.behavior.expr.EvaluationContext;
import dev.materione.behavior.expr.ExprNode;
import dev.materione.behavior.expr.Expression;
import dev.materione.behavior.expr.ExpressionException;
import dev.materione.behavior.expr.ExpressionParser;
import dev.materione.behavior.expr.FunctionResolver;
import dev.materione.behavior.expr.ResumableExpressions;
import dev.materione.behavior.interp.Template;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;

/**
 * The {@link ExpressionCompiler} the engine hands to {@code ParamReader}: templates and bare
 * expressions compiled by the one expression engine (runtime-systems §2.1). Parsing happens here,
 * at rule load, and binds the calls it finds against its {@link FunctionResolver}; rendering and
 * evaluation are tree walks against the run's context.
 */
public final class EngineExpressions implements ExpressionCompiler {

    /** No function calls: a compiler for a caller with no registry. Calls in its input are unknown-function errors. */
    public static final EngineExpressions INSTANCE = new EngineExpressions(FunctionResolver.NONE);

    private final FunctionResolver functions;
    /** Which inserted expressions displayed text shows as written, or null when none is (logic.md section 47). */
    private final Predicate<ExprNode> displayed;

    private EngineExpressions(FunctionResolver functions) {
        this(functions, null);
    }

    private EngineExpressions(FunctionResolver functions, Predicate<ExprNode> displayed) {
        this.functions = functions;
        this.displayed = displayed;
    }

    /** A compiler whose calls resolve against {@code functions}; the rule parser passes the live registry. */
    public static EngineExpressions with(FunctionResolver functions) {
        return new EngineExpressions(functions == null ? FunctionResolver.NONE : functions);
    }

    /**
     * This compiler, whose templates also know which of their values displayed text shows as written
     * ({@link TemplateText#renderDisplay}, logic.md section 47): those {@code displayed} accepts, typically
     * {@code PlayerText.displayed}.
     */
    public EngineExpressions displaying(Predicate<ExprNode> displayed) {
        return new EngineExpressions(functions, displayed);
    }

    @Override
    public TemplateText template(String source) {
        // throws IllegalArgumentException on a malformed ${...} or an unknown function
        Template.Compiled compiled = Template.compile(source, functions);
        var expressions = compiled.expressions();
        boolean[] literal = new boolean[expressions.size()];
        boolean any = false;
        for (int index = 0; index < literal.length && displayed != null; index++) {
            literal[index] = displayed.test(expressions.get(index).tree());
            any |= literal[index];
        }
        return new EngineTemplate(source, compiled, any ? literal : null);
    }

    @Override
    public ValueExpression expression(String source) {
        try {
            return new EngineExpression(ExpressionParser.parse(source, functions));
        } catch (ExpressionException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    /**
     * The expression engine's view of a run's context, with the run attached for the functions. A
     * context that already holds one (the engine's own) hands it over without allocating.
     */
    public static EvaluationContext evaluationOf(LogicContext context) {
        return context instanceof EvaluationAware aware
                ? aware.evaluation()
                : EvaluationContext.of(context::resolve).withLogic(context);
    }

    /** @param literal which expressions displayed text shows as written, by index; null when none is */
    private record EngineTemplate(String source, Template.Compiled compiled, boolean[] literal) implements TemplateText {
        @Override
        public String renderDisplay(LogicContext context) {
            return literal == null ? render(context) : joined(compiled.renderParts(evaluationOf(context), literal), context);
        }

        @Override
        public CompletionStage<String> renderDisplayResumable(LogicContext context, ReadExecutor executor) {
            if (literal == null) {
                return renderResumable(context, executor);
            }
            return compiled.renderPartsResumable(context, executor, literal).thenApply(parts -> {
                if (!executor.active()) {
                    throw new java.util.concurrent.CancellationException("run ended");
                }
                return joined(parts, context);
            });
        }

        /** The runs as one string: placeholders applied to each stretch between literal runs, never inside one. */
        private static String joined(List<LiteralText.Part> parts, LogicContext context) {
            var out = new StringBuilder();
            var stretch = new StringBuilder();
            for (var part : parts) {
                if (part.literal()) {
                    out.append(context.applyPlaceholders(stretch.toString()));
                    stretch.setLength(0);
                    out.append(LiteralText.wrap(part.text()));
                } else {
                    stretch.append(part.text());
                }
            }
            return out.append(context.applyPlaceholders(stretch.toString())).toString();
        }

        @Override
        public String render(LogicContext context) {
            // ${...} first, then %placeholders%: the order the M2 executors used
            return context.applyPlaceholders(compiled.render(evaluationOf(context)));
        }

        @Override
        public CompletionStage<String> renderResumable(LogicContext context, ReadExecutor executor) {
            return compiled.renderResumable(context, executor).thenApply(text -> {
                if (!executor.active()) {
                    throw new java.util.concurrent.CancellationException("run ended");
                }
                return context.applyPlaceholders(text);
            });
        }
    }

    private record EngineExpression(Expression expression) implements ValueExpression {
        @Override
        public String source() {
            return expression.source();
        }

        @Override
        public Object evaluate(LogicContext context) {
            try {
                return expression.eval(evaluationOf(context));
            } catch (ExpressionException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }

        @Override
        public CompletionStage<Object> evaluateResumable(LogicContext context, ReadExecutor executor) {
            return ResumableExpressions.evaluate(expression.tree(), ResumableExpressions.reads(context, executor));
        }
    }
}
