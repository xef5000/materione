package dev.materione.behavior.logic.authoring;

import dev.materione.api.ApiResult;
import dev.materione.api.NamespacedId;
import dev.materione.api.auth.ActorContext;
import dev.materione.api.authoring.AuthoringApi;
import dev.materione.api.authoring.AuthoringApi.DocumentView;
import dev.materione.api.authoring.AuthoringApi.FieldEdit;
import dev.materione.api.authoring.AuthoringApi.SetFieldsRequest;
import dev.materione.api.diagnostics.Diagnostic;
import dev.materione.api.diagnostics.DiagnosticCodes;
import dev.materione.api.diagnostics.Severity;
import dev.materione.api.logic.LogicAuthoringApi;
import dev.materione.api.logic.LogicEdit;
import dev.materione.behavior.flow.FlowCompiler;
import dev.materione.behavior.logic.LogicLookup;
import dev.materione.behavior.logic.VariableOverlayLookup;
import dev.materione.behavior.logic.recipe.RecipeExpander;
import dev.materione.behavior.rule.ParsedRules;
import dev.materione.behavior.rule.UnfiredTriggers;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The {@link LogicAuthoringApi} over the document store (logic.md §8, api.md §3.3). Reads and writes go
 * through {@link AuthoringApi}: an edit is one revision-checked {@code setFields} that rewrites the
 * resource's {@code behavior:} and {@code flows:} values, so D6 holds (one pipeline, no shortcut).
 * Validation runs the real {@link FlowCompiler} over the draft with the registries' lookup.
 *
 * <p>The edit applies to a copy of the resource first ({@link LogicEditor}); a refused edit writes
 * nothing, and an edit that changes nothing writes nothing. Only the resources that carry logic are
 * addressable: items, blocks, furniture and GUIs, one resource per file.
 */
public final class LogicAuthoringApiImpl implements LogicAuthoringApi {

    /**
     * The folders whose documents hold a resource with {@code behavior:} (gui.md §2, items, blocks, furniture, and the
     * host-less rule documents of logic.md §37). The furniture folder is {@code furnitures/}, as the pack layout names it.
     */
    private static final List<String> RESOURCE_FOLDERS =
            List.of("items/", "blocks/", "furnitures/", "guis/", "rules/", "commands/");
    private static final String FOLDER_HINT = "items/, blocks/, furnitures/, guis/, rules/ or commands/";

    /**
     * The folder of command documents (logic.md §40). Their flow is the top-level {@code do:}, not a {@code behavior:}
     * list, so the step paths are {@code do.<i>...} and the rule edits do not apply.
     */
    static final String COMMAND_FOLDER = "commands/";

    /** The trigger a command's {@code do:} runs under. */
    static final String COMMAND_TRIGGER = "command.run";

    /** The keys the logic edits write for a document in {@code path}'s folder. */
    private static List<String> editedKeys(String path) {
        return path != null && path.startsWith(COMMAND_FOLDER) ? List.of("do", "flows") : List.of("behavior", "flows");
    }

    private final AuthoringApi authoring;
    private final LogicLookup lookup;
    private final RecipeExpander recipes;

    /**
     * @param authoring the authoring API the reads and the writes go through
     * @param lookup the registries actions, conditions and triggers are resolved against
     */
    public LogicAuthoringApiImpl(AuthoringApi authoring, LogicLookup lookup) {
        this.authoring = Objects.requireNonNull(authoring, "authoring");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.recipes = new RecipeExpander(this.lookup);
    }

    /** A resource's authored mapping, with the file it lives in. */
    record Loaded(String pack, String path, String resourceId, int revision, Map<String, Object> resource) {}

    @Override
    public ApiResult<LogicView> get(String pack, String path) {
        ApiResult<Loaded> loaded = load(pack, path);
        if (!loaded.ok()) {
            return ApiResult.fail(loaded.diagnostics());
        }
        return ApiResult.ok(view(loaded.value()));
    }

    @Override
    public ApiResult<LogicView> edit(ActorContext actor, LogicEditRequest request) {
        ApiResult<Loaded> loaded = load(request.pack(), request.path());
        if (!loaded.ok()) {
            return ApiResult.fail(loaded.diagnostics());
        }
        Loaded before = loaded.value();
        if (before.revision() != request.expectedRevision()) {
            return new ApiResult<>(false, null, List.of(new Diagnostic(
                    DiagnosticCodes.EDITOR_DOCUMENT_CONFLICT, Severity.WARN,
                    before.path() + " is at revision " + before.revision() + ", not " + request.expectedRevision(),
                    null, null, "re-read the logic and re-apply your change")));
        }
        ApiResult<List<FieldEdit>> planned = plan(before, request.edits());
        if (!planned.ok()) {
            return ApiResult.fail(planned.diagnostics());
        }
        List<FieldEdit> fields = planned.value();
        if (fields.isEmpty()) {
            return ApiResult.ok(view(before), compileProblems(before));
        }
        ApiResult<DocumentView> saved;
        try {
            saved = authoring.setFields(actor, new SetFieldsRequest(
                    before.pack(), before.path(), before.revision(), fields));
        } catch (RuntimeException failure) {
            return ApiResult.fail(Diagnostic.error(DiagnosticCodes.PIPELINE_STAGE_FAILED,
                    failure.getMessage() != null ? failure.getMessage() : failure.toString()));
        }
        if (!saved.ok()) {
            return ApiResult.fail(saved.diagnostics());
        }
        ApiResult<Loaded> after = fromDocument(before.pack(), before.path(), saved.value());
        if (!after.ok()) {
            return ApiResult.fail(after.diagnostics());
        }
        Loaded now = after.value();
        return ApiResult.ok(view(now), compileProblems(now));
    }

    @Override
    public ApiResult<List<FieldEdit>> stage(
            String pack, String path, Map<String, Object> document, List<LogicEdit> edits) {
        ApiResult<Loaded> loaded = inMemory(pack, path, document);
        if (!loaded.ok()) {
            return ApiResult.fail(loaded.diagnostics());
        }
        return plan(loaded.value(), edits);
    }

    /**
     * The edits applied to a copy of the resource, in order: the field edits that take the file there, or the
     * refusal of the first edit that cannot apply. The one place an edit list is applied, for {@link #edit} and
     * for {@link #stage} alike.
     */
    private ApiResult<List<FieldEdit>> plan(Loaded before, List<LogicEdit> edits) {
        Map<String, Object> working = copyOf(before.resource());
        var editor = new LogicEditor(working, lookup, before.path().startsWith(COMMAND_FOLDER));
        try {
            for (LogicEdit edit : edits) {
                editor.apply(edit);
            }
        } catch (LogicRefusal refused) {
            return ApiResult.fail(refused.diagnostic(NamespacedId.of(before.pack(), before.resourceId())));
        }
        return ApiResult.ok(changedFields(before, working));
    }

    @Override
    public ApiResult<List<Diagnostic>> validate(LogicDraft draft) {
        String resourceId = draft.resourceId() == null ? "draft" : draft.resourceId();
        NamespacedId owner;
        try {
            owner = NamespacedId.of(draft.pack(), resourceId);
        } catch (IllegalArgumentException malformed) {
            return ApiResult.fail(Diagnostic.error(DiagnosticCodes.CONTENT_SCHEMA_INVALID,
                    "'" + draft.pack() + ":" + resourceId + "' is not a valid pack and id"));
        }
        List<Object> behavior = withTrigger(draft.behavior(), draft.trigger());
        Map<String, Object> flows = draft.flows().isEmpty() ? null : draft.flows();
        LogicLookup view = draft.variables() == null ? lookup : new VariableOverlayLookup(lookup, draft.variables());
        ParsedRules parsed = FlowCompiler.compile(owner, behavior, flows, view, draft.arguments());
        if (draft.host() == null || draft.host().isBlank()) {
            return ApiResult.ok(parsed.problems());
        }
        // the check the shadow build makes where the host is known (logic.md section 37)
        var problems = new ArrayList<>(parsed.problems());
        problems.addAll(UnfiredTriggers.check(parsed.rules(), view, draft.host(), owner));
        return ApiResult.ok(problems);
    }

    @Override
    public ApiResult<List<Map<String, Object>>> instantiate(InstantiateRequest request) {
        return recipes.expand(request);
    }

    // ------------------------------------------------------------------
    // reads

    /** The file's one resource, or the reason it cannot be addressed by this surface. */
    private ApiResult<Loaded> load(String pack, String path) {
        if (path == null || RESOURCE_FOLDERS.stream().noneMatch(path::startsWith)) {
            return ApiResult.fail(Diagnostic.error(DiagnosticCodes.CONTENT_SCHEMA_INVALID,
                    "'" + path + "' is not a document that holds logic (" + FOLDER_HINT + ")"));
        }
        ApiResult<DocumentView> document = authoring.getDocument(pack, path);
        if (!document.ok()) {
            return ApiResult.fail(document.diagnostics());
        }
        return fromDocument(pack, path, document.value());
    }

    /** A file's parsed tree held in memory (the caller owns its revision), when it is a document this surface addresses. */
    private static ApiResult<Loaded> inMemory(String pack, String path, Map<String, Object> tree) {
        if (path == null || RESOURCE_FOLDERS.stream().noneMatch(path::startsWith)) {
            return ApiResult.fail(Diagnostic.error(DiagnosticCodes.CONTENT_SCHEMA_INVALID,
                    "'" + path + "' is not a document that holds logic (" + FOLDER_HINT + ")"));
        }
        return fromTree(pack, path, tree, 0);
    }

    private static ApiResult<Loaded> fromDocument(String pack, String path, DocumentView document) {
        return fromTree(pack, path, document.parsed(), document.revision());
    }

    private static ApiResult<Loaded> fromTree(String pack, String path, Map<String, Object> tree, int revision) {
        if (tree == null) {
            return ApiResult.fail(Diagnostic.error(DiagnosticCodes.CONTENT_PARSE_FAILED,
                    "document " + path + " does not parse as YAML"));
        }
        String resourceId = null;
        Map<String, Object> resource = null;
        int count = 0;
        for (Map.Entry<String, Object> entry : tree.entrySet()) {
            if (entry.getValue() instanceof Map<?, ?> mapping) {
                count++;
                resourceId = entry.getKey();
                resource = StepShape.stringKeyed(mapping);
            }
        }
        if (count != 1) {
            return ApiResult.fail(Diagnostic.error(DiagnosticCodes.CONTENT_SCHEMA_INVALID, count == 0
                    ? "the document holds no resource" : "the document holds " + count
                    + " resources; the logic API works on one resource per file"));
        }
        return ApiResult.ok(new Loaded(pack, path, resourceId, revision, resource));
    }

    private static LogicView view(Loaded loaded) {
        if (loaded.path().startsWith(COMMAND_FOLDER)) {
            return LogicViews.command(loaded.pack(), loaded.path(), loaded.resourceId(), loaded.revision(),
                    loaded.resource());
        }
        return LogicViews.view(loaded.pack(), loaded.path(), loaded.resourceId(), loaded.revision(), loaded.resource());
    }

    /** The compiler's problems for the resource as it stands: the warnings an accepted edit reports. */
    private List<Diagnostic> compileProblems(Loaded loaded) {
        NamespacedId owner = NamespacedId.of(loaded.pack(), loaded.resourceId());
        Map<String, Object> resource = loaded.resource();
        if (loaded.path().startsWith(COMMAND_FOLDER)) {
            // a command's flow is its do:, compiled as the runtime compiles it (logic.md section 40), with the
            // document's own keys (its throttle and its typed args)
            return FlowCompiler.document(owner, COMMAND_TRIGGER, resource.get("do"), resource.get("flows"), resource,
                    lookup).problems();
        }
        return FlowCompiler.compile(owner, resource.get("behavior"), resource.get("flows"), lookup,
                dev.materione.api.logic.DeclaredArguments.of(resource)).problems();
    }

    // ------------------------------------------------------------------
    // writes

    /** The field edits that take the file from {@code before} to {@code after}: whole values, or a removal. */
    private static List<FieldEdit> changedFields(Loaded before, Map<String, Object> after) {
        var fields = new ArrayList<FieldEdit>();
        for (String key : editedKeys(before.path())) {
            Object was = before.resource().get(key);
            Object now = after.get(key);
            if (Objects.equals(was, now)) {
                continue;
            }
            List<String> field = List.of(before.resourceId(), key);
            fields.add(now == null ? FieldEdit.removal(field) : new FieldEdit(field, now));
        }
        return fields;
    }

    private static Map<String, Object> copyOf(Map<String, Object> resource) {
        @SuppressWarnings("unchecked")
        Map<String, Object> copy = (Map<String, Object>) LogicTree.copy(resource);
        return copy;
    }

    /** The draft's rules, with the trigger as the {@code on:} of each rule that names none. */
    private static List<Object> withTrigger(List<Object> behavior, String trigger) {
        if (trigger == null || trigger.isBlank()) {
            return behavior;
        }
        var out = new ArrayList<Object>(behavior.size());
        for (Object entry : behavior) {
            if (entry instanceof Map<?, ?> rule && !(rule.get("on") instanceof String on && !on.isBlank())) {
                var withOn = new LinkedHashMap<String, Object>();
                withOn.put("on", trigger);
                rule.forEach((key, value) -> withOn.put(String.valueOf(key), value));
                out.add(withOn);
            } else {
                out.add(entry);
            }
        }
        return out;
    }
}
