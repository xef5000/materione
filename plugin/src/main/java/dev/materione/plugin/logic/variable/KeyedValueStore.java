package dev.materione.plugin.logic.variable;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.materione.api.logic.variable.KeyedVariableStore;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableOp;
import dev.materione.api.logic.variable.VariableOps;
import dev.materione.api.logic.variable.VariableType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The default {@link KeyedVariableStore} (logic.md §38, step 2): values in memory, by variable id then key, each with
 * its expiry beside it. A value written under a {@code durable: true} declaration is also written to a JSON file in the
 * server's storage folder by {@link #flush} and read back at start, with its expiry, so it outlives a restart; a
 * {@code durable: false} value lives in memory only.
 *
 * <p>Expiry is lazy: a read past a value's expiry is absent, whether or not {@link #sweep} has removed it yet, so no
 * reader ever sees a stale value between sweeps. {@link #sweep} removes expired entries in bounded batches, only to keep
 * memory and the file small.
 *
 * <p>Thread-safe: the maps are concurrent, and a mutation of one key is atomic with respect to every other write of
 * that key (it runs in {@link ConcurrentHashMap#compute}). A view on another region may read it (logic.md §38 decision
 * 19).
 */
public final class KeyedValueStore implements KeyedVariableStore {

    /** One stored value: the value of the declared type, when it expires (0 for never), and whether it is saved. */
    record Entry(Object value, long expiresAt, boolean durable) {

        boolean expired(long now) {
            return expiresAt > 0 && now >= expiresAt;
        }
    }

    private final Map<String, ConcurrentHashMap<String, Entry>> values = new ConcurrentHashMap<>();
    private final Path file;
    private final LongSupplier clock;
    private final AtomicLong revision = new AtomicLong();
    private volatile long savedRevision;
    private final Object flushLock = new Object();

    /**
     * Opens the store, reading the durable values in {@code file} when it exists; null keeps every value in memory.
     *
     * @param warnings receives a line for each recovery (a corrupt file set aside)
     */
    public KeyedValueStore(Path file, Consumer<String> warnings, LongSupplier clock) {
        this.file = file;
        this.clock = clock;
        if (file != null) {
            load(warnings);
        }
    }

    @Override
    public Optional<Object> read(VariableDeclaration declaration, String key) {
        Map<String, Entry> byKey = values.get(declaration.id().toString());
        if (byKey == null || key == null) {
            return Optional.empty();
        }
        Entry entry = byKey.get(key);
        if (entry == null || entry.expired(clock.getAsLong())) {
            return Optional.empty();
        }
        // a declaration may have changed type since the value was written: a value that no longer fits reads as unset
        return declaration.type().accepts(entry.value())
                ? declaration.type().coerce(entry.value())
                : Optional.empty();
    }

    @Override
    public boolean write(VariableDeclaration declaration, String key, Object value) {
        if (key == null || (value != null && !declaration.type().accepts(value))) {
            return false;
        }
        Object canonical = value == null ? null : declaration.type().coerce(value).orElseThrow();
        var byKey = values.computeIfAbsent(declaration.id().toString(), ignored -> new ConcurrentHashMap<>());
        Entry previous = canonical == null ? byKey.remove(key) : byKey.put(key, entry(declaration, canonical));
        changed(declaration, previous);
        return true;
    }

    @Override
    public VariableOps.Outcome mutate(
            VariableDeclaration declaration, String key, VariableOp operation, Object operand) {
        if (key == null) {
            return new VariableOps.Outcome(false, null, "no key");
        }
        Object safeOperand = null;
        if (operation == VariableOp.SET || operation == VariableOp.ADD
                || operation == VariableOp.SUBTRACT || operation == VariableOp.MULTIPLY) {
            var checked = operation == VariableOp.SET
                    ? VariableOps.apply(VariableOp.SET, declaration.type(), null, operand)
                    : VariableOps.apply(VariableOp.MULTIPLY, VariableType.NUMBER, 1d, operand);
            if (!checked.ok()) {
                return checked;
            }
            safeOperand = checked.value();
        }
        Object checkedOperand = safeOperand;
        var byKey = values.computeIfAbsent(declaration.id().toString(), ignored -> new ConcurrentHashMap<>());
        var outcome = new VariableOps.Outcome[1];
        var before = new Entry[1];
        long now = clock.getAsLong();
        byKey.compute(key, (ignored, existing) -> {
            before[0] = existing;
            Object current = existing == null || existing.expired(now) || !declaration.type().accepts(existing.value())
                    ? declaration.defaultValue()
                    : existing.value();
            outcome[0] = VariableOps.apply(operation, declaration.type(), current, checkedOperand);
            if (!outcome[0].ok()) {
                return existing;
            }
            return outcome[0].value() == null ? null : entry(declaration, outcome[0].value());
        });
        if (outcome[0].ok()) {
            changed(declaration, before[0]);
        }
        return outcome[0];
    }

    /**
     * Removes up to {@code limit} expired entries, so memory and the file do not keep values no read can see.
     *
     * @return how many were removed
     */
    public int sweep(int limit) {
        long now = clock.getAsLong();
        int removed = 0;
        boolean durableRemoved = false;
        // a variable's key map is never removed, even when empty: a writer may hold it between computeIfAbsent and put,
        // and there is one per declared keyed variable
        for (Iterator<ConcurrentHashMap<String, Entry>> ids = values.values().iterator();
                ids.hasNext() && removed < limit; ) {
            ConcurrentHashMap<String, Entry> byKey = ids.next();
            for (var entries = byKey.entrySet().iterator(); entries.hasNext() && removed < limit; ) {
                var entry = entries.next();
                if (entry.getValue().expired(now) && byKey.remove(entry.getKey(), entry.getValue())) {
                    removed++;
                    durableRemoved |= entry.getValue().durable();
                }
            }
        }
        if (durableRemoved) {
            revision.incrementAndGet();
        }
        return removed;
    }

    /** How many entries are held, expired or not (for tests and {@code /materione var}). */
    public int size() {
        return values.values().stream().mapToInt(Map::size).sum();
    }

    /** True when a change to a durable value has not reached the file yet. */
    public boolean isDirty() {
        return file != null && revision.get() != savedRevision;
    }

    /**
     * Writes the durable values to the file when any changed since the last flush. Atomic: the new content goes to a
     * temporary sibling first and is moved over the file in one step. Expired values are left out.
     *
     * @throws IOException when the file cannot be written; the store stays dirty and a later flush retries
     */
    public void flush() throws IOException {
        if (file == null) {
            return;
        }
        synchronized (flushLock) {
            long saving = revision.get();
            if (saving == savedRevision) {
                return;
            }
            long now = clock.getAsLong();
            var json = new JsonObject();
            for (var id : values.entrySet()) {
                var keys = new JsonObject();
                for (var entry : id.getValue().entrySet()) {
                    Entry value = entry.getValue();
                    if (value.durable() && !value.expired(now)) {
                        var stored = new JsonObject();
                        stored.add("value", toJson(value.value()));
                        if (value.expiresAt() > 0) {
                            stored.addProperty("expires", value.expiresAt());
                        }
                        keys.add(entry.getKey(), stored);
                    }
                }
                if (!keys.isEmpty()) {
                    json.add(id.getKey(), keys);
                }
            }
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(json),
                    StandardCharsets.UTF_8);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            savedRevision = saving;
        }
    }

    private Entry entry(VariableDeclaration declaration, Object value) {
        VariableDeclaration.Keyed keyed = declaration.keyed();
        long ttl = keyed == null ? 0 : keyed.ttlMillis();
        return new Entry(value, ttl > 0 ? clock.getAsLong() + ttl : 0, keyed != null && keyed.durable());
    }

    /** Marks the file stale when a durable value was added, changed or removed. */
    private void changed(VariableDeclaration declaration, Entry previous) {
        boolean durableNow = declaration.keyed() != null && declaration.keyed().durable();
        if (file != null && (durableNow || (previous != null && previous.durable()))) {
            revision.incrementAndGet();
        }
    }

    private void load(Consumer<String> warnings) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
                throw new IllegalStateException("the root is not an object");
            }
            long now = clock.getAsLong();
            for (var id : root.getAsJsonObject().entrySet()) {
                if (!id.getValue().isJsonObject()) {
                    continue;
                }
                var byKey = new ConcurrentHashMap<String, Entry>();
                for (var keyed : id.getValue().getAsJsonObject().entrySet()) {
                    if (!keyed.getValue().isJsonObject()) {
                        continue;
                    }
                    JsonObject stored = keyed.getValue().getAsJsonObject();
                    long expires = stored.has("expires") ? stored.get("expires").getAsLong() : 0;
                    Optional<Object> value = stored.has("value") ? fromJson(stored.get("value")) : Optional.empty();
                    if (value.isPresent() && (expires == 0 || expires > now)) {
                        byKey.put(keyed.getKey(), new Entry(value.get(), expires, true));
                    }
                }
                if (!byKey.isEmpty()) {
                    values.put(id.getKey(), byKey);
                }
            }
        } catch (IOException | RuntimeException unreadable) {
            Path aside = file.resolveSibling(file.getFileName() + ".corrupt");
            try {
                Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
                warnings.accept("keyed variables file unreadable (" + unreadable.getMessage() + "); moved to " + aside);
            } catch (IOException moveFailed) {
                warnings.accept("keyed variables file unreadable (" + unreadable.getMessage() + ") and could not be moved");
            }
            values.clear();
        }
    }

    /** A snapshot of the live entries of one variable, key to value, for {@code /materione var}. */
    public Map<String, Object> live(VariableDeclaration declaration) {
        var out = new LinkedHashMap<String, Object>();
        Map<String, Entry> byKey = values.get(declaration.id().toString());
        if (byKey != null) {
            long now = clock.getAsLong();
            byKey.forEach((key, entry) -> {
                if (!entry.expired(now)) {
                    out.put(key, entry.value());
                }
            });
        }
        return out;
    }

    private static JsonElement toJson(Object value) {
        if (value instanceof Number number) {
            return new JsonPrimitive(number.doubleValue());
        }
        if (value instanceof Boolean bool) {
            return new JsonPrimitive(bool);
        }
        return new JsonPrimitive(String.valueOf(value));
    }

    private static Optional<Object> fromJson(JsonElement element) {
        if (!element.isJsonPrimitive()) {
            return Optional.empty();
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isNumber()) {
            return Optional.of(primitive.getAsDouble());
        }
        if (primitive.isBoolean()) {
            return Optional.of(primitive.getAsBoolean());
        }
        return Optional.of(primitive.getAsString());
    }
}
