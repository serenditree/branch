package io.serenditree.root.util.oak;

import java.util.regex.Pattern;

public class OakQuery {

    /**
     * Escape character for {@link #escapeLike(String)}: queries must declare it with ESCAPE.
     */
    public static final char LIKE_ESCAPE = '!';
    /**
     * Matches every character but letters and digits, for {@link #escapeRegexp(String)}.
     */
    private static final Pattern NOT_LETTER_OR_DIGIT_PATTERN = Pattern.compile("[^\\p{L}\\p{N}]");

    private OakQuery() {
    }

    /**
     * Escapes the wildcards of LIKE, so that e.g. % does not match everything.
     *
     * @param text User input, or null.
     * @return Text that matches only itself, escaped with {@link #LIKE_ESCAPE}, or null for null.
     */
    public static String escapeLike(final String text) {
        final String escape = String.valueOf(OakQuery.LIKE_ESCAPE);

        return text == null ? null : text
            .replace(escape, escape + escape)
            .replace("%", escape + "%")
            .replace("_", escape + "_");
    }

    /**
     * Escapes everything but letters and digits, so that user input matches only itself in a Lucene regular
     * expression.
     *
     * @param text User input, or null.
     * @return Literal for a regular expression, or null for null.
     */
    public static String escapeRegexp(final String text) {

        return text == null ? null : NOT_LETTER_OR_DIGIT_PATTERN.matcher(text).replaceAll("\\\\$0");
    }
}
