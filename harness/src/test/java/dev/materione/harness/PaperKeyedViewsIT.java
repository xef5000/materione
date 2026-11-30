package dev.materione.harness;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Views over keyed state on a real Paper server (views.md section 6.2, rows V4 and V5): two players in one window bound to a
 * trade share its keyed state, a write to that trade re-renders both and no other trade's window, and one closes the other's
 * side with a target. See {@link KeyedViewsRunner}.
 */
@Tag("integration")
class PaperKeyedViewsIT {

    @Test
    void twoPlayersInAWindowBoundToOneKeyShareItsStateAndAWriteToItReRendersBoth() {
        HarnessResult result = new KeyedViewsRunner().run(HarnessOptions.fromProperties());
        assertThat(result.ok()).as(result.summary()).isTrue();
    }
}
