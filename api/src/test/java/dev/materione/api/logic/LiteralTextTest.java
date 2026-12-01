package dev.materione.api.logic;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The marks displayed text uses for a part shown as written (logic.md section 47). */
class LiteralTextTest {

    @Test
    void aWrappedValueSplitsBackIntoItsPartsAndStripsToWhatIsShown() {
        String text = "<gold>Hi " + LiteralText.wrap("<red>X") + "!";

        assertThat(LiteralText.marked(text)).isTrue();
        assertThat(LiteralText.parts(text)).containsExactly(
                new LiteralText.Part("<gold>Hi ", false),
                new LiteralText.Part("<red>X", true),
                new LiteralText.Part("!", false));
        assertThat(LiteralText.strip(text)).isEqualTo("<gold>Hi <red>X!");
        assertThat(LiteralText.marked("plain")).isFalse();
        assertThat(LiteralText.strip("plain")).isEqualTo("plain");
    }

    @Test
    void aValueCannotCloseItsOwnPartOrOpenAnother() {
        String forged = "a" + LiteralText.CLOSE + "<red>b" + LiteralText.OPEN + "c﷥";

        assertThat(LiteralText.parts(LiteralText.wrap(forged)))
                .containsExactly(new LiteralText.Part("a<red>bc", true));
    }

    @Test
    void anUnclosedMarkRunsToTheEnd() {
        assertThat(LiteralText.parts("x" + LiteralText.OPEN + "y"))
                .containsExactly(new LiteralText.Part("x", false), new LiteralText.Part("y", true));
    }
}
