package dev.materione.api.logic;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The typed arguments a resource declares, by name: a command document's {@code args:} (logic.md section 40) or a GUI's
 * {@code open.args} (section 6.1). The runtime checks every value against its declared type before a run sees it, so a
 * step can rely on the type at load: an argument declared {@code int}, {@code number}, {@code boolean}, {@code player} or
 * {@code choice} holds no text a player chose, and one declared {@code string} does (section 46).
 */
public final class DeclaredArguments {

    /** The argument type whose value is text a player typed. */
    public static final String TEXT = "string";

    private DeclaredArguments() {}

    /**
     * The arguments {@code resource} declares, name to type, in authored order; empty when it declares none or the
     * declaration is malformed (the content type reports that).
     *
     * @param resource the resource's fields as YAML reads them
     */
    public static Map<String, String> of(Map<?, ?> resource) {
        if (resource == null) {
            return Map.of();
        }
        Object args = resource.get("args");
        if (args == null && resource.get("open") instanceof Map<?, ?> open) {
            args = open.get("args");
        }
        if (!(args instanceof List<?> list)) {
            return Map.of();
        }
        var types = new LinkedHashMap<String, String>();
        for (Object entry : list) {
            if (entry instanceof Map<?, ?> arg && arg.get("name") instanceof String name
                    && arg.get("type") instanceof String type) {
                types.put(name, type);
            }
        }
        return Collections.unmodifiableMap(types);
    }
}
