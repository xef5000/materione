package dev.materione.api.logic.variable;

import dev.materione.api.NamespacedId;
import java.util.Objects;

/**
 * One declared persistent variable, as the {@code variable} content type defines it (logic.md §3.2).
 *
 * <p>The id is pack-namespaced ({@code shop:coins}); the declaration's pack owns it. The default is
 * already coerced to the type, so a read of a never-written variable needs no further checks.
 *
 * @param id the pack-namespaced key
 * @param scope where the value is stored
 * @param type the value's type
 * @param defaultValue the value a read returns while nothing is stored (never null)
 * @param description the author's note, shown by the studio and {@code /materione var list}
 * @param keyed how a {@link VariableScope#KEYED} variable is keyed, kept and expired (logic.md §38); null for every
 *     other scope
 */
public record VariableDeclaration(
        NamespacedId id, VariableScope scope, VariableType type, Object defaultValue, String description,
        Keyed keyed) {

    public VariableDeclaration {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(type, "type");
        if (scope == VariableScope.KEYED && keyed == null) {
            throw new IllegalArgumentException(id + ": a keyed variable needs a key");
        }
        if (scope != VariableScope.KEYED && keyed != null) {
            throw new IllegalArgumentException(id + ": only a keyed variable takes key, ttl or durable");
        }
        if (defaultValue == null) {
            defaultValue = type.defaultValue();
        }
        defaultValue = type.coerce(defaultValue).orElseThrow(() -> new IllegalArgumentException(
                id + ": default does not fit type " + type.id()));
        description = description == null ? "" : description;
    }

    /** A declaration of any scope but {@link VariableScope#KEYED}. */
    public VariableDeclaration(
            NamespacedId id, VariableScope scope, VariableType type, Object defaultValue, String description) {
        this(id, scope, type, defaultValue, description, null);
    }

    /** The pack that declares the variable (the namespace of {@link #id()}). */
    public String pack() {
        return id.namespace();
    }

    /**
     * The keying of a {@link VariableScope#KEYED} variable (logic.md §38 decisions 14 to 16).
     *
     * @param key the template a run renders to name the value it reads or writes ({@code ${args.trade}}); rendered in
     *     the context of every read and write, so one declaration is one family of values
     * @param ttlMillis how long a written value lives, in milliseconds; 0 for no expiry. A write refreshes it
     * @param durable whether values outlive a restart (the {@code storage/} file) or live in memory only
     */
    public record Keyed(String key, long ttlMillis, boolean durable) {

        public Keyed {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("a keyed variable needs a key");
            }
            if (ttlMillis < 0) {
                throw new IllegalArgumentException("ttl must not be negative");
            }
        }

        /** Whether written values expire. */
        public boolean expires() {
            return ttlMillis > 0;
        }
    }
}
