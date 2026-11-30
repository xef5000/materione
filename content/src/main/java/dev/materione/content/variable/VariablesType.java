package dev.materione.content.variable;

import dev.materione.api.NamespacedId;
import dev.materione.api.content.Allocations;
import dev.materione.api.content.ContentType;
import dev.materione.api.content.PackEmitter;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.api.logic.variable.VariableType;
import dev.materione.api.registry.ParameterSchema;
import dev.materione.api.registry.ParameterType;
import dev.materione.api.registry.SelfDescription;
import dev.materione.api.scheduling.TimerInterval;
import dev.materione.content.Templates;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The {@code variable} content type (logic.md §3.2): a declared persistent variable, read from
 * {@code variables/*.yml}. One file may declare several, one per top-level key, like any content type:
 *
 * <pre>{@code
 * coins:         { scope: player, type: number, default: 0, description: "Shop coins" }
 * daily_claimed: { scope: player, type: boolean, default: false }
 * season:        { scope: server, type: string, default: "spring" }
 * level:         { scope: item,   type: number, default: 1 }     # held by the run's item stack (logic.md §38)
 * tab:           { scope: session, type: string, default: "all" } # held by one open view (views.md §3.4)
 * offer_ready:   { scope: keyed, key: "${args.trade}", type: boolean, default: false, ttl: 60s } # logic.md §38
 * }</pre>
 *
 * <p>The declaration is pack-namespaced by its resource id ({@code shop:coins}). It produces no pack
 * output: the declaration lives in the shadow (the {@code RuntimeVariables} view), and the value lives
 * in the store, so {@link #compile} does nothing. A definition whose scope, type or default does not
 * fit is quarantined by the pipeline, like any other malformed resource; so is a keyed variable with no
 * key or an unreadable ttl, and a variable of another scope that names key, ttl or durable.
 */
public final class VariablesType implements ContentType {

    private static final String KEY = "key";
    private static final String TTL = "ttl";
    private static final String DURABLE = "durable";
    private static final long MILLIS_PER_TICK = 50;

    @Override
    public String name() {
        return "variable";
    }

    @Override
    public String directory() {
        return "variables";
    }

    /** A declared variable is read as {@code vars.<scope>.<pack>.<key>} (logic.md section 3.3, section 20 decision 4). */
    @Override
    public String expressionForm() {
        return "vars.{scope}.{pack}.{id}";
    }

    @Override
    public SelfDescription describe() {
        return new SelfDescription(
                "Variable",
                "A declared variable: stored per player, on the server, on an item stack, in one open view or under a key, "
                        + "typed, with a default. "
                        + "An item variable lives in the stack's own data: two stacks whose item variables differ do not stack together. "
                        + "A session variable belongs to one open view: private to that viewer, kept by view.back, gone when the view closes. "
                        + "A keyed variable is held under the text its key template renders to in the run that reads or writes it, so "
                        + "every run that renders the same key shares one value; it may expire (ttl) and may outlive a restart (durable)",
                List.of(
                        new ParameterSchema("scope", ParameterType.STRING, true, null,
                                "Where the value is stored: player (per player), server (one for the server), item (on the item stack the "
                                        + "run is about; stacks whose values differ do not stack), session (one open view: private to that viewer, "
                                        + "gone when the view closes) or keyed (under the text the key field renders to)",
                                List.of(VariableScope.PLAYER.id(), VariableScope.SERVER.id(), VariableScope.ITEM.id(),
                                        VariableScope.SESSION.id(), VariableScope.KEYED.id()), null, null),
                        new ParameterSchema("type", ParameterType.STRING, true, null,
                                "The value's type: number, string or boolean",
                                List.of(VariableType.NUMBER.id(), VariableType.STRING.id(), VariableType.BOOLEAN.id()),
                                null, null),
                        new ParameterSchema("default", ParameterType.RAW, false, null,
                                "Value read while nothing is stored (of the declared type; 0, empty text or false when omitted)",
                                null, null),
                        new ParameterSchema("description", ParameterType.STRING, false, null,
                                "Note shown in the studio and by /materione var list", null, null),
                        new ParameterSchema(KEY, ParameterType.STRING, false, null,
                                "keyed only, and required there: the key, a template rendered in every run that reads or writes "
                                        + "the variable (${args.trade}); runs that render the same text share one value. Its roots "
                                        + "must be available wherever the variable is used",
                                null, null),
                        new ParameterSchema(TTL, ParameterType.RAW, false, null,
                                "keyed only: how long a written value lives, as whole ticks (20 or more) or a duration such as "
                                        + "30s, 5m or 1h; a write restarts it, and an expired value reads as the default. No expiry "
                                        + "when omitted",
                                null, null),
                        new ParameterSchema(DURABLE, ParameterType.BOOLEAN, false, "false",
                                "keyed only: true keeps values across a restart (in the server's storage folder); false, the "
                                        + "default, keeps them in memory only",
                                null, null)),
                "1.0.0");
    }

    @Override
    public Optional<Object> parse(
            NamespacedId id, Map<String, Object> definition, Map<String, Map<String, Object>> templates) {
        var merged = Templates.merge(definition, id.namespace(), templates);
        if (merged == null) {
            return Optional.empty();
        }
        Optional<VariableScope> scope = VariableScope.of(Templates.text(merged, "scope"));
        Optional<VariableType> type = VariableType.of(Templates.text(merged, "type"));
        if (scope.isEmpty() || type.isEmpty()) {
            return Optional.empty();
        }
        Object description = merged.get("description");
        try {
            return Optional.of(new VariableDeclaration(id, scope.get(), type.get(), merged.get("default"),
                    description instanceof String text ? text : "", keyed(scope.get(), merged)));
        } catch (IllegalArgumentException | ArithmeticException mismatched) {
            // a default that does not fit the type, a keyed variable with no key or a bad ttl, or key, ttl or durable
            // on another scope: the resource is quarantined
            return Optional.empty();
        }
    }

    @Override
    public void compile(Object definition, NamespacedId allocatedModelId, PackEmitter emitter, Allocations allocations) {
        // no pack output: the declaration is runtime state in the shadow, the value is in the store
    }

    /** The keying of a keyed declaration, or null for another scope; throws when the keyed fields do not fit. */
    private static VariableDeclaration.Keyed keyed(VariableScope scope, Map<String, Object> merged) {
        boolean any = merged.containsKey(KEY) || merged.containsKey(TTL) || merged.containsKey(DURABLE);
        if (scope != VariableScope.KEYED) {
            if (any) {
                throw new IllegalArgumentException("key, ttl and durable belong to a keyed variable");
            }
            return null;
        }
        if (!(merged.get(KEY) instanceof String key)) {
            throw new IllegalArgumentException("a keyed variable needs key: text");
        }
        Object durable = merged.getOrDefault(DURABLE, false);
        if (!(durable instanceof Boolean kept)) {
            throw new IllegalArgumentException("durable is true or false");
        }
        return new VariableDeclaration.Keyed(key, ttlMillis(merged.get(TTL)), kept);
    }

    /** A ttl in milliseconds: whole ticks (20 or more) or a duration, written as a timer's interval is; 0 when absent. */
    static long ttlMillis(Object raw) {
        if (raw == null) {
            return 0;
        }
        TimerInterval interval = TimerInterval.parse(raw);
        return interval.kind() == TimerInterval.Kind.TICKS
                ? Math.multiplyExact(interval.amount(), MILLIS_PER_TICK)
                : interval.amount();
    }
}
