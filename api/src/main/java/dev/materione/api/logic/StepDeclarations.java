package dev.materione.api.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What a step declares about itself while its parameters are read, for the engine to check when the step loads: the
 * variable roots it needs, the roots the key of a keyed variable it names needs, and the templates that reach a sink with
 * privileges no player has. A {@link ParamReader} and the readers of its sections share one, so a declaration made in a
 * nested mapping belongs to the step.
 */
public final class StepDeclarations {

    /**
     * A template whose inserted values reach a sink that runs with privileges no player has.
     *
     * @param source the template as authored
     * @param sink what receives it, for the message ("the console command")
     */
    public record PrivilegedText(String source, String sink) {}

    private final Map<String, String> roots = new LinkedHashMap<>();
    private final Map<String, String> keyRoots = new LinkedHashMap<>();
    private final List<PrivilegedText> privileged = new ArrayList<>();

    StepDeclarations() {}

    /**
     * Declares that this step reads or writes something that exists only when the trigger provides the variable root
     * {@code root} ({@code item} for an item-scoped variable, logic.md §38). The engine checks it against the
     * trigger's roots when the step loads and reports {@code MTR-0060} when the trigger provides none, the check
     * {@code ${root.x}} gets, for a reference that is not written as a template.
     *
     * @param reason what needs the root, for the message ("set_var writes item.rpg.level")
     */
    void requireRoot(String root, String reason) {
        roots.putIfAbsent(Objects.requireNonNull(root, "root"), reason == null ? "" : reason);
    }

    Map<String, String> requiredRoots() {
        return Collections.unmodifiableMap(roots);
    }

    /**
     * Declares a root that the key of a keyed variable this step names reads ({@code args} for a key
     * {@code ${args.trade}}, logic.md §38). It is checked like {@link #requireRoot}, except where the step runs in a view:
     * a view opened with a key names every keyed value by that key, so there the key's own roots are not needed
     * (views.md §6.2).
     *
     * @param reason what needs the root, for the message
     */
    void requireKeyRoot(String root, String reason) {
        keyRoots.putIfAbsent(Objects.requireNonNull(root, "root"), reason == null ? "" : reason);
    }

    Map<String, String> requiredKeyRoots() {
        return Collections.unmodifiableMap(keyRoots);
    }

    /**
     * Declares that the values {@code template} inserts reach {@code sink}, which runs with privileges no player has (a
     * console command, logic.md section 46). When the step loads, the engine warns ({@code MTR-0139}) about each inserted
     * value a player controls. A step whose author marked its text as checked does not declare it.
     */
    void privilegedText(TemplateText template, String sink) {
        privileged.add(new PrivilegedText(Objects.requireNonNull(template, "template").source(),
                sink == null ? "" : sink));
    }

    List<PrivilegedText> privilegedTexts() {
        return Collections.unmodifiableList(privileged);
    }
}
