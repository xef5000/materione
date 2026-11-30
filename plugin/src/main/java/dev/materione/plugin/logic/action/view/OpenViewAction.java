package dev.materione.plugin.logic.action.view;

import dev.materione.api.NamespacedId;
import dev.materione.api.content.ViewFacet;
import dev.materione.api.diagnostics.DiagnosticCodes;
import dev.materione.api.logic.ActionDescription;
import dev.materione.api.logic.ActionOutcome;
import dev.materione.api.logic.ActionType;
import dev.materione.api.logic.LogicCategory;
import dev.materione.api.logic.LogicContext;
import dev.materione.api.logic.ParamReader;
import dev.materione.api.logic.ReadExecutor;
import dev.materione.api.logic.Subjects;
import dev.materione.api.logic.TargetKind;
import dev.materione.api.logic.TemplateText;
import dev.materione.api.logic.Threading;
import dev.materione.api.logic.variable.StackRef;
import dev.materione.api.registry.ParameterSchema;
import dev.materione.api.registry.ParameterType;
import dev.materione.api.registry.SelfDescription;
import dev.materione.plugin.view.ReadsIndex;
import dev.materione.plugin.view.ViewBridge;
import dev.materione.plugin.view.ViewKinds;
import dev.materione.plugin.view.ViewParams;
import dev.materione.plugin.view.ViewRef;
import dev.materione.plugin.view.ViewRun;
import dev.materione.plugin.view.open.OpenRequest;
import dev.materione.plugin.view.open.OpenResult;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * {@code view.open: shop} or {@code view.open: {view: shop, args: {category: tools}}}: opens a view for the player
 * through the kind's opener and the shared {@code OpenGate} (logic.md §6.1, views.md §3.6), replacing the window they
 * have of that kind. One verb for every {@code opened} kind (a GUI now, a dialog with #6): it resolves the reference
 * across the registered kinds and hands the open to the one that owns the definition, so it names no kind. It works
 * from any rule (an item, a block, a click), not only from inside a view; when the run is in a view, that view goes on
 * the player's view history.
 *
 * <p>The name is a qualified id, or a bare name that means the definition of that name in the run's own pack, else the
 * only definition of that name. Naming a view whose kind is not {@code opened} (a HUD, which shows itself) is a load
 * diagnostic when the id is written statically, and fails here when it is not.
 *
 * <p>{@code target:} opens the view for another player (views.md §3.6, row V4; logic.md §39): the open runs on that
 * player's thread and replaces their window, and the view does not carry the run's item stack, which is the run's
 * player's. {@code key:} binds the view to a key (row V5, §6.2): the view reads and writes every keyed variable under
 * that key, so two players who open the same definition with the same key share its keyed state, and a write to that
 * key re-renders both. A key is a label, not a container; it holds no data.
 */
public final class OpenViewAction implements ActionType<OpenViewAction.Params> {

    private static final Logger LOG = Logger.getLogger(OpenViewAction.class.getName());

    /** The views {@code MTR-0131} was reported for, with the reads index of the reload it was reported in. */
    private static final Map<ViewRef, ReadsIndex> UNREAD_KEY_REPORTED = new ConcurrentHashMap<>();

    /** The parsed step: the view as written, the argument templates, and the key template or null. */
    public record Params(String view, String kind, Map<String, TemplateText> args, TemplateText key) {

        public Params {
            args = Map.copyOf(args);
        }

        public Params(String view, String kind, Map<String, TemplateText> args) {
            this(view, kind, args, null);
        }
    }

    private final ViewBridge bridge;

    public OpenViewAction(ViewBridge bridge) {
        this.bridge = bridge;
    }

    @Override
    public String id() {
        return "view.open";
    }

    @Override
    public ActionDescription describe() {
        return new ActionDescription(new SelfDescription("Open view",
                "Opens a view for the player, or for the player given as a target, replacing the one they have of that "
                        + "kind; the old one goes on the view history",
                List.of(
                        new ParameterSchema("view", ParameterType.REFERENCE, true, null,
                                "The view to open: pack:id, or a name in this view's pack", null, null)
                                .withWidget("reference", "view"),
                        new ParameterSchema("kind", ParameterType.STRING, false, null,
                                "The view kind (gui, dialog) when the id is shared by two kinds, which an id alone cannot "
                                        + "tell apart", null, null),
                        new ParameterSchema("args", ParameterType.RAW, false, null,
                                "Arguments the view opens with, name to text; templates allowed", null, null),
                        new ParameterSchema("key", ParameterType.STRING, false, null,
                                "Bind the view to this key: every keyed variable it reads and writes is this key's, so "
                                        + "players who open it with the same key share them; templates allowed",
                                null, null).acceptingExpression()),
                "1.1.0"), LogicCategory.GUI, "view").withTargets(TargetKind.PLAYER);
    }

    @Override
    public Threading threading() {
        return Threading.PLAYER_REGION;
    }

    @Override
    public Params parse(ParamReader params) {
        String view = params.text("view");
        var args = new LinkedHashMap<String, TemplateText>();
        if (params.has("args")) {
            ParamReader section = params.section("args");
            for (String name : section.keys()) {
                args.put(name, section.template(name));
            }
        }
        return new Params(view, ViewParams.optional(params, "kind"), args,
                params.optionalTemplate("key").orElse(null));
    }

    @Override
    public ActionOutcome execute(Params params, LogicContext context) {
        Prepared prepared = prepare(params, context);
        if (prepared.failure() != null) {
            return ActionOutcome.failed(prepared.failure());
        }
        var args = new LinkedHashMap<String, String>();
        params.args().forEach((name, template) -> args.put(name, template.render(context)));
        return open(prepared, args, params.key() == null ? null : params.key().render(context));
    }

    @Override
    public CompletionStage<ActionOutcome> executeResumable(
            Params params, LogicContext context, ReadExecutor reads) {
        return reads.on(threading(), () -> prepare(params, context)).thenCompose(prepared -> {
            if (prepared.failure() != null) {
                return CompletableFuture.completedFuture(ActionOutcome.failed(prepared.failure()));
            }
            CompletionStage<Map<String, String>> arguments = CompletableFuture.completedFuture(new LinkedHashMap<>());
            for (var entry : params.args().entrySet()) {
                arguments = arguments.thenCompose(values -> entry.getValue().renderResumable(context, reads)
                        .thenApply(value -> {
                            values.put(entry.getKey(), value);
                            return values;
                        }));
            }
            CompletionStage<String> key = params.key() == null
                    ? CompletableFuture.completedFuture(null)
                    : params.key().renderResumable(context, reads);
            return arguments.thenCombine(key, (args, bound) -> new Rendered(args, bound))
                    .thenCompose(rendered -> reads.on(threading(), () -> open(prepared, rendered.args(), rendered.key())));
        });
    }

    private Prepared prepare(Params params, LogicContext context) {
        ViewRun run;
        try {
            run = ViewRun.ofSubject(bridge, context);
        } catch (ViewRun.Refused refused) {
            return new Prepared(null, null, null, refused.getMessage());
        }
        NamespacedId near = run.record() == null ? null : run.record().definition();
        String nearKind = run.record() == null ? null : run.record().kind();
        ViewKinds.Resolution resolution = run.services().kinds().resolve(params.view(), near, nearKind, params.kind());
        if (!resolution.ok()) {
            return new Prepared(run, null, null, resolution.problem());
        }
        ViewKinds.Resolved target = resolution.found();
        if (target.kind().facet().viewerRule() != ViewFacet.ViewerRule.OPENED) {
            return new Prepared(run, null, null, "'" + params.view() + "' is a " + target.kind().contentType()
                    + ", which shows itself to players for whom its condition holds; no verb opens it");
        }
        // the run's stack is its own player's: a view opened for another player is not about it
        StackRef stack = Subjects.targeted(context) ? null : context.variables().stack().orElse(null);
        return new Prepared(run, target, stack, null);
    }

    private static ActionOutcome open(Prepared prepared, Map<String, String> args, String key) {
        String kind = prepared.target().kind().contentType();
        NamespacedId id = prepared.target().id();
        if (key != null && !key.isEmpty()) {
            reportUnreadKey(prepared.run().services(), new ViewRef(kind, id), key);
        }
        OpenResult result = prepared.target().kind().open(OpenRequest.of(
                prepared.run().viewer(), kind, id, args, OpenRequest.Cause.ACTION, prepared.stack(), key));
        return result.ok() ? ActionOutcome.OK : ActionOutcome.failed(result.reason());
    }

    /** {@code MTR-0131}, once per view per reload: a key bound to a view that reads no keyed variable names nothing. */
    private static void reportUnreadKey(ViewBridge.Services services, ViewRef view, String key) {
        ReadsIndex reads = services.refresher().reads();
        if (reads.readsKeyed(view) || UNREAD_KEY_REPORTED.put(view, reads) == reads) {
            return;
        }
        LOG.warning(DiagnosticCodes.VIEW_KEY_UNREAD.code() + ": view.open binds the key '" + key + "' to "
                + view.kind() + " " + view.definition() + ", which reads no keyed variable; the key names no value "
                + "there (it still sets view.key and is found by view.refresh {key})");
    }

    private record Prepared(ViewRun run, ViewKinds.Resolved target, StackRef stack, String failure) {}

    private record Rendered(Map<String, String> args, String key) {}
}
