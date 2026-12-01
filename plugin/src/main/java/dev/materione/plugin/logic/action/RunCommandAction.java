package dev.materione.plugin.logic.action;

import dev.materione.api.logic.ActionDescription;
import dev.materione.api.logic.ActionOutcome;
import dev.materione.api.logic.ActionType;
import dev.materione.api.logic.Facets;
import dev.materione.api.logic.LogicCategory;
import dev.materione.api.logic.LogicContext;
import dev.materione.api.logic.ParamReader;
import dev.materione.api.logic.ReadExecutor;
import dev.materione.api.logic.TemplateText;
import dev.materione.api.logic.Threading;
import dev.materione.api.registry.ParameterSchema;
import dev.materione.api.registry.ParameterType;
import dev.materione.api.registry.SelfDescription;
import dev.materione.plugin.logic.support.ResolvedText;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.function.BooleanSupplier;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * {@code run_command: "say hi"} or {@code run_command: {command, as: console|player|op}}: runs a
 * server command, with {@code ${...}} and {@code %placeholders%} filled in.
 *
 * <p>The thread depends on the sender (logic.md §16): the console may touch any region, so it runs
 * on the {@link Threading#GLOBAL} thread; {@code as: player|op} executes as the player and so runs
 * in the player's region. The type's headline {@link #threading()} is the console default.
 *
 * <p>The step fails when the server has no command by that name, or when the command throws, whoever sends it, so a
 * {@code require} around it takes its {@code else}. Success means only that a command was found and ran: Bukkit does not
 * report whether a command did what was meant, so a vanilla command naming a player who is not online still succeeds.
 */
public final class RunCommandAction implements ActionType<RunCommandAction.Params> {

    /** Who runs the command. */
    public enum Sender { CONSOLE, PLAYER, OP }

    /** The switch by which the author says they checked the text a player controls that the command inserts. */
    public static final String TRUSTED_TEXT = "trusted_text";

    /** The parsed step. */
    public record Params(TemplateText command, Sender sender) {}

    /** Runs a command line as the console; true when the server found a command for it. */
    @FunctionalInterface
    public interface Console {
        boolean dispatch(String command);
    }

    private final Console console;

    /** The action on the server's own console. */
    public RunCommandAction() {
        this(command -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
    }

    /** The action on a given console (tests). */
    public RunCommandAction(Console console) {
        this.console = console;
    }

    @Override
    public String id() {
        return "run_command";
    }

    @Override
    public ActionDescription describe() {
        return new ActionDescription(new SelfDescription("Run command",
                "Runs a server command; %player% and ${...} are filled in. Fails when the server has no such command "
                        + "or it throws; success means it ran, not that it changed anything",
                List.of(
                        new ParameterSchema("command", ParameterType.STRING, true, null,
                                "Command without the leading slash", null, null).acceptingExpression(),
                        new ParameterSchema("as", ParameterType.ENUM, false, "console", "Who runs it",
                                List.of("console", "player", "op"), null),
                        new ParameterSchema(TRUSTED_TEXT, ParameterType.BOOLEAN, false, "false",
                                "The author checked what the command does with the text a player controls that it "
                                        + "inserts (a string argument, a view's arguments, a string variable). A console "
                                        + "or op command that inserts such text otherwise loads with a warning "
                                        + "(MTR-0139); word(...) inserts a single safe word instead",
                                null, null)),
                "2.1.0"), LogicCategory.SERVER, "command");
    }

    @Override
    public Threading threading() {
        return Threading.GLOBAL;
    }

    @Override
    public Threading threading(Params params) {
        return params.sender() == Sender.CONSOLE ? Threading.GLOBAL : Threading.PLAYER_REGION;
    }

    @Override
    public Params parse(ParamReader params) {
        Sender sender = Sender.valueOf(params.choice("as", "console", List.of("console", "player", "op"))
                .toUpperCase(java.util.Locale.ROOT));
        TemplateText command = params.template("command");
        // a console or op command runs with permissions the player lacks: the text a player controls in it is reported
        // at load unless the author marked it checked (logic.md section 46)
        if (sender != Sender.PLAYER && !params.bool(TRUSTED_TEXT, false)) {
            params.privilegedText(command, sender == Sender.CONSOLE ? "the console command" : "the op command");
        }
        return new Params(command, sender);
    }

    @Override
    public ActionOutcome execute(Params params, LogicContext context) {
        String rendered = params.command().render(context);
        String command = rendered.startsWith("/") ? rendered.substring(1) : rendered;
        if (params.sender() == Sender.CONSOLE) {
            return outcome(rendered, "the server has no command '", () -> console.dispatch(command));
        }
        Player player = context.facet(Facets.PLAYER).orElse(null);
        if (player == null) {
            return ActionOutcome.failed("event has no player");
        }
        if (params.sender() == Sender.PLAYER) {
            return outcome(rendered, "player has no command '", () -> player.performCommand(command));
        }
        boolean previousOp = player.isOp();
        try {
            player.setOp(true);
            return outcome(rendered, "player has no command '", () -> player.performCommand(command));
        } finally {
            player.setOp(previousOp);
        }
    }

    /** {@code OK} when the command was found and ran; a failure naming the command otherwise. */
    private static ActionOutcome outcome(String rendered, String missing, BooleanSupplier run) {
        try {
            return run.getAsBoolean() ? ActionOutcome.OK : ActionOutcome.failed(missing + rendered + "'");
        } catch (RuntimeException failure) {
            String reason = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            return ActionOutcome.failed("command '" + rendered + "' failed: " + reason);
        }
    }

    @Override
    public CompletionStage<ActionOutcome> executeResumable(Params params, LogicContext context, ReadExecutor reads) {
        return ResolvedText.resolve(params.command(), context, reads)
                .thenCompose(text -> reads.on(threading(params),
                        () -> execute(new Params(text, params.sender()), context)));
    }
}
