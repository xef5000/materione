package dev.materione.plugin.logic.variable;

import static org.assertj.core.api.Assertions.assertThat;

import dev.materione.api.NamespacedId;
import dev.materione.api.logic.variable.VariableDeclaration;
import dev.materione.api.logic.variable.VariableOp;
import dev.materione.api.logic.variable.VariableScope;
import dev.materione.api.logic.variable.VariableType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The keyed store (logic.md §38, step 2): values by key, lazy expiry, atomic mutation, a bounded sweep and the file. */
class KeyedValueStoreTest {

    private static VariableDeclaration keyed(String name, VariableType type, Object defaultValue, long ttl,
            boolean durable) {
        return new VariableDeclaration(NamespacedId.of("trade", name), VariableScope.KEYED, type, defaultValue, null,
                new VariableDeclaration.Keyed("${args.trade}", ttl, durable));
    }

    private static final VariableDeclaration OFFER = keyed("offer", VariableType.NUMBER, 0, 0, false);
    private static final VariableDeclaration EXPIRING = keyed("pending", VariableType.STRING, "", 60_000, false);
    private static final VariableDeclaration LEDGER = keyed("ledger", VariableType.NUMBER, 0, 0, true);
    private static final VariableDeclaration LEDGER_TTL = keyed("hold", VariableType.NUMBER, 0, 60_000, true);

    @TempDir
    Path dir;

    private final AtomicLong now = new AtomicLong(1_000_000);

    private KeyedValueStore memory() {
        return new KeyedValueStore(null, warning -> { }, now::get);
    }

    private KeyedValueStore filed(List<String> warnings) {
        return new KeyedValueStore(dir.resolve("keyed-variables.json"), warnings::add, now::get);
    }

    @Test
    void eachKeyHoldsItsOwnValueAndAnUnsetKeyIsEmpty() {
        KeyedValueStore store = memory();

        assertThat(store.write(OFFER, "t1", 5)).isTrue();
        assertThat(store.write(OFFER, "t2", 9)).isTrue();

        assertThat(store.read(OFFER, "t1")).contains(5.0);
        assertThat(store.read(OFFER, "t2")).contains(9.0);
        assertThat(store.read(OFFER, "t3")).isEmpty();
        assertThat(store.write(OFFER, "t1", null)).isTrue();
        assertThat(store.read(OFFER, "t1")).isEmpty();
    }

    @Test
    void aValueThatDoesNotFitTheTypeIsRefusedAndANullKeyNamesNothing() {
        KeyedValueStore store = memory();

        assertThat(store.write(OFFER, "t1", "lots")).isFalse();
        String noKey = null;
        assertThat(store.write(OFFER, noKey, 1)).isFalse();
        assertThat(store.read(OFFER, noKey)).isEmpty();
        assertThat(store.mutate(OFFER, noKey, VariableOp.ADD, 1).ok()).isFalse();
    }

    @Test
    void aValueIsAbsentOnceItsTtlPassesEvenBeforeASweep() {
        KeyedValueStore store = memory();
        store.write(EXPIRING, "t1", "pending");

        now.addAndGet(59_999);
        assertThat(store.read(EXPIRING, "t1")).contains("pending");
        now.addAndGet(1);
        assertThat(store.read(EXPIRING, "t1")).isEmpty();
        assertThat(store.size()).isEqualTo(1); // still held: expiry is lazy, the sweep removes it
    }

    @Test
    void aWriteRestartsTheTtl() {
        KeyedValueStore store = memory();
        store.write(EXPIRING, "t1", "pending");
        now.addAndGet(50_000);
        store.write(EXPIRING, "t1", "accepted");
        now.addAndGet(50_000);

        assertThat(store.read(EXPIRING, "t1")).contains("accepted");
    }

    @Test
    void aMutationOfAnExpiredValueStartsFromTheDefault() {
        VariableDeclaration counter = keyed("count", VariableType.NUMBER, 10, 1_000, false);
        KeyedValueStore store = memory();
        store.mutate(counter, "t1", VariableOp.ADD, 5);
        assertThat(store.read(counter, "t1")).contains(15.0);

        now.addAndGet(1_000);
        var outcome = store.mutate(counter, "t1", VariableOp.ADD, 1);

        assertThat(outcome.ok()).isTrue();
        assertThat(store.read(counter, "t1")).contains(11.0);
    }

    @Test
    void concurrentAddsToOneKeyLoseNoUpdate() throws InterruptedException {
        KeyedValueStore store = memory();
        int threads = 8;
        int adds = 500;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        var start = new CountDownLatch(1);
        try {
            for (int t = 0; t < threads; t++) {
                pool.execute(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    for (int i = 0; i < adds; i++) {
                        store.mutate(OFFER, "t1", VariableOp.ADD, 1);
                    }
                });
            }
            start.countDown();
        } finally {
            pool.shutdown();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(store.read(OFFER, "t1")).contains((double) threads * adds);
    }

    @Test
    void aSweepRemovesExpiredValuesInBoundedBatchesAndKeepsLiveOnes() {
        KeyedValueStore store = memory();
        for (int i = 0; i < 10; i++) {
            store.write(EXPIRING, "t" + i, "x");
        }
        store.write(OFFER, "kept", 1);
        now.addAndGet(60_000);

        assertThat(store.sweep(4)).isEqualTo(4);
        assertThat(store.sweep(100)).isEqualTo(6);
        assertThat(store.sweep(100)).isZero();
        assertThat(store.size()).isEqualTo(1);
        assertThat(store.read(OFFER, "kept")).contains(1.0);
    }

    @Test
    void durableValuesSurviveARestartWithTheirExpiryAndMemoryValuesDoNot() throws Exception {
        var warnings = new ArrayList<String>();
        KeyedValueStore before = filed(warnings);
        before.write(LEDGER, "t1", 40);
        before.write(LEDGER_TTL, "t1", 7);
        before.write(OFFER, "t1", 3);
        assertThat(before.isDirty()).isTrue();
        before.flush();
        assertThat(before.isDirty()).isFalse();

        KeyedValueStore after = filed(warnings);

        assertThat(after.read(LEDGER, "t1")).contains(40.0);
        assertThat(after.read(LEDGER_TTL, "t1")).contains(7.0);
        assertThat(after.read(OFFER, "t1")).isEmpty();
        now.addAndGet(60_000); // the expiry was saved with the value
        assertThat(after.read(LEDGER_TTL, "t1")).isEmpty();
        assertThat(after.read(LEDGER, "t1")).contains(40.0);
        assertThat(warnings).isEmpty();
    }

    @Test
    void aMemoryWriteDoesNotDirtyTheFileAndClearingADurableValueDoes() throws Exception {
        KeyedValueStore store = filed(new ArrayList<>());
        store.write(OFFER, "t1", 3);
        assertThat(store.isDirty()).isFalse();

        store.write(LEDGER, "t1", 1);
        store.flush();
        store.write(LEDGER, "t1", null);
        assertThat(store.isDirty()).isTrue();
        store.flush();

        assertThat(filed(new ArrayList<>()).read(LEDGER, "t1")).isEmpty();
    }

    @Test
    void aCorruptFileIsSetAsideAndTheStoreStartsEmpty() throws Exception {
        Files.writeString(dir.resolve("keyed-variables.json"), "{ not json");
        var warnings = new ArrayList<String>();

        KeyedValueStore store = filed(warnings);

        assertThat(store.size()).isZero();
        assertThat(warnings).singleElement().asString().contains("moved to");
        assertThat(Files.exists(dir.resolve("keyed-variables.json.corrupt"))).isTrue();
    }

    @Test
    void aValueThatNoLongerFitsAChangedTypeReadsAsUnset() {
        KeyedValueStore store = memory();
        store.write(keyed("offer", VariableType.STRING, "", 0, false), "t1", "lots");

        assertThat(store.read(OFFER, "t1")).isEmpty();
    }
}
