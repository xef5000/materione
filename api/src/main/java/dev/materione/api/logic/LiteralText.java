package dev.materione.api.logic;

import java.util.ArrayList;
import java.util.List;

/**
 * Marks the parts of a rendered string that displayed text shows as written (logic.md section 47): a value a player
 * controls, inserted by {@link TemplateText#renderDisplay}. The text pipeline parses everything else as usual (colors,
 * {@code &} codes, Materione's tags, emoji) and puts each marked part back as plain text afterwards, with the style around
 * it.
 *
 * <p>The markers are two Unicode noncharacters, which valid text never carries: a value has them removed before it is
 * wrapped, so a player cannot open or close a marked part.
 */
public final class LiteralText {

    /** Opens a part shown as written. */
    public static final char OPEN = '﷐';
    /** Closes it. */
    public static final char CLOSE = '﷑';

    /**
     * One run of a rendered string.
     *
     * @param text the run, without markers
     * @param literal whether it is shown as written
     */
    public record Part(String text, boolean literal) {}

    private LiteralText() {}

    /** {@code value} marked to be shown as written, with any noncharacter it held removed. */
    public static String wrap(String value) {
        return OPEN + clean(value == null ? "" : value) + CLOSE;
    }

    /** Whether {@code text} holds a marked part. */
    public static boolean marked(String text) {
        return text != null && text.indexOf(OPEN) >= 0;
    }

    /** {@code text} with its markers removed: what a surface that shows plain text displays, and what is measured. */
    public static String strip(String text) {
        if (!marked(text)) {
            return text;
        }
        var out = new StringBuilder(text.length());
        for (int at = 0; at < text.length(); at++) {
            char c = text.charAt(at);
            if (c != OPEN && c != CLOSE) {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** {@code text} split into its runs, in order; an unclosed marker runs to the end. */
    public static List<Part> parts(String text) {
        var parts = new ArrayList<Part>();
        if (text == null || text.isEmpty()) {
            return parts;
        }
        int at = 0;
        while (at < text.length()) {
            int open = text.indexOf(OPEN, at);
            if (open < 0) {
                parts.add(new Part(text.substring(at), false));
                break;
            }
            if (open > at) {
                parts.add(new Part(text.substring(at, open), false));
            }
            int close = text.indexOf(CLOSE, open + 1);
            int end = close < 0 ? text.length() : close;
            parts.add(new Part(text.substring(open + 1, end), true));
            at = close < 0 ? text.length() : close + 1;
        }
        return parts;
    }

    /** {@code value} without the noncharacters U+FDD0 to U+FDEF, which this class and the text pipeline reserve. */
    static String clean(String value) {
        boolean dirty = false;
        for (int at = 0; at < value.length() && !dirty; at++) {
            char c = value.charAt(at);
            dirty = c >= '﷐' && c <= '﷯';
        }
        if (!dirty) {
            return value;
        }
        var out = new StringBuilder(value.length());
        for (int at = 0; at < value.length(); at++) {
            char c = value.charAt(at);
            if (c < '﷐' || c > '﷯') {
                out.append(c);
            }
        }
        return out.toString();
    }
}
