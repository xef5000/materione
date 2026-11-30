package dev.materione.plugin.logic.variable;

import dev.materione.api.logic.variable.KeyedVariableStore;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableOp;
import dev.materione.api.logic.variable.VariableOps;
import dev.materione.api.logic.variable.VariableScope;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Wraps the keyed store so a {@link VariableWriteObserver} hears every write that succeeded, on both paths of the port
 * ({@link #write} and {@link #mutate}), with the key it landed under. Reads pass through. An observer that throws is
 * reported once and the write stands.
 */
final class ObservedKeyedVariableStore implements KeyedVariableStore {

    private static final Logger LOG = Logger.getLogger(ObservedKeyedVariableStore.class.getName());
    private static final AtomicBoolean REPORTED = new AtomicBoolean();

    private final KeyedVariableStore delegate;
    private final Supplier<VariableWriteObserver> observer;

    ObservedKeyedVariableStore(KeyedVariableStore delegate, Supplier<VariableWriteObserver> observer) {
        this.delegate = delegate;
        this.observer = observer;
    }

    @Override
    public VariableScope scope() {
        return delegate.scope();
    }

    @Override
    public Optional<Object> read(VariableDeclaration declaration, String key) {
        return delegate.read(declaration, key);
    }

    @Override
    public boolean write(VariableDeclaration declaration, String key, Object value) {
        boolean written = delegate.write(declaration, key, value);
        if (written) {
            notifyObserver(declaration, key);
        }
        return written;
    }

    @Override
    public VariableOps.Outcome mutate(
            VariableDeclaration declaration, String key, VariableOp operation, Object operand) {
        VariableOps.Outcome outcome = delegate.mutate(declaration, key, operation, operand);
        if (outcome.ok()) {
            notifyObserver(declaration, key);
        }
        return outcome;
    }

    private void notifyObserver(VariableDeclaration declaration, String key) {
        try {
            observer.get().keyedWritten(declaration, key);
        } catch (RuntimeException failure) {
            if (REPORTED.compareAndSet(false, true)) {
                LOG.log(Level.WARNING, "A keyed variable write observer threw; the write stands (reported once)",
                        failure);
            }
        }
    }
}
