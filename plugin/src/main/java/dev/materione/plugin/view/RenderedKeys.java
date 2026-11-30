package dev.materione.plugin.view;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The keys of {@code keyed} variables a viewer's last render resolved (views.md section 5.3): a view opened without a
 * key renders each keyed variable's own key, and a write to that key must find the viewer. At most {@link #LIMIT} per
 * viewer; a render that resolves more {@linkplain #overflowing() overflows}, and the viewer then matches every key.
 *
 * <p>Written by the viewer's own render, on its owner thread; read by the write observer from any thread. A render adds
 * each key as it resolves it, before it reads the value, so a write that lands during the render finds the key; when
 * the render ends, the keys it no longer read are dropped.
 */
public final class RenderedKeys {

    /** The most keys a viewer is matched by one at a time (views.md section 5.3). */
    public static final int LIMIT = 16;

    private final Set<String> keys = ConcurrentHashMap.newKeySet();
    private volatile boolean overflowing;

    /** Whether a write to {@code key} reaches this viewer. */
    public boolean matches(String key) {
        return overflowing || keys.contains(key);
    }

    /** Whether the last render resolved more than {@link #LIMIT} keys, so every key matches. */
    public boolean overflowing() {
        return overflowing;
    }

    /** Starts recording one render. */
    public Trace begin() {
        return new Trace();
    }

    /** The keys one render resolves. Not thread-safe: a render runs on one thread. */
    public final class Trace implements Consumer<String> {

        private final Set<String> seen = new HashSet<>();

        private Trace() {}

        @Override
        public void accept(String key) {
            if (seen.add(key)) {
                if (seen.size() > LIMIT) {
                    overflowing = true;
                } else {
                    keys.add(key);
                }
            }
        }

        /**
         * Ends the render: drops the keys it did not read.
         *
         * @return true when it resolved more than {@link #LIMIT} keys
         */
        public boolean finish() {
            keys.retainAll(seen);
            boolean over = seen.size() > LIMIT;
            overflowing = over;
            return over;
        }
    }
}
