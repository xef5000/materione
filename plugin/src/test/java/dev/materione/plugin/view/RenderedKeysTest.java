package dev.materione.plugin.view;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The keys a viewer opened with no key resolved in its last render (views.md section 5.3): a write to one of them finds the
 * viewer, a key the next render no longer reads stops matching, and a render past the limit matches every key.
 */
class RenderedKeysTest {

    private final RenderedKeys keys = new RenderedKeys();

    @Test
    void aKeyMatchesFromTheMomentTheRenderResolvesItUntilARenderNoLongerReadsIt() {
        RenderedKeys.Trace first = keys.begin();
        first.accept("alice");
        assertThat(keys.matches("alice")).as("before the render ends: a write meanwhile is not lost").isTrue();
        assertThat(first.finish()).isFalse();
        assertThat(keys.matches("bob")).isFalse();

        RenderedKeys.Trace second = keys.begin();
        second.accept("bob");
        second.finish();
        assertThat(keys.matches("bob")).isTrue();
        assertThat(keys.matches("alice")).as("the last render did not read it").isFalse();
    }

    @Test
    void aRenderPastTheLimitMatchesEveryKeyUntilARenderWithinItAgain() {
        RenderedKeys.Trace wide = keys.begin();
        for (int i = 0; i <= RenderedKeys.LIMIT; i++) {
            wide.accept("k" + i);
        }
        assertThat(wide.finish()).isTrue();
        assertThat(keys.overflowing()).isTrue();
        assertThat(keys.matches("anything")).isTrue();

        RenderedKeys.Trace narrow = keys.begin();
        narrow.accept("k1");
        narrow.accept("k1");
        assertThat(narrow.finish()).isFalse();
        assertThat(keys.overflowing()).isFalse();
        assertThat(keys.matches("k1")).isTrue();
        assertThat(keys.matches("anything")).isFalse();
    }
}
