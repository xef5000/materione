package dev.materione.harness;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Keyed variables on a real Paper server (logic.md §38, step 2, #499): one value per key, shared by every player whose run
 * names that key, reached by key from {@code /materione var}, and kept across a restart only when durable. See
 * {@link KeyedVarsRunner}.
 */
@Tag("integration")
class PaperKeyedVarsIT {

    @Test
    void twoPlayersWhoNameOneKeyShareOneValueAndADurableValueSurvivesARestart() {
        HarnessResult result = new KeyedVarsRunner().run(HarnessOptions.fromProperties());
        assertThat(result.ok()).as(result.summary()).isTrue();
    }
}
