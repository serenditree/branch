package io.serenditree.root.util.oak;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OakQueryTest {

    @ParameterizedTest
    @MethodSource("escapeLikeSource")
    void escapeLikeTest(final String expected, final String text) {
        assertEquals(expected, OakQuery.escapeLike(text));
    }

    static Stream<Arguments> escapeLikeSource() {
        return Stream.of(
            Arguments.of("plain", "plain"),
            Arguments.of("!%", "%"),
            Arguments.of("a!_b", "a_b"),
            Arguments.of("!!!%", "!%"),
            Arguments.of("100!%!_!!", "100%_!"),
            // No wildcards: left as they are.
            Arguments.of("query 'n' query", "query 'n' query"),
            Arguments.of("", ""),
            Arguments.of(null, null)
        );
    }

    @ParameterizedTest
    @MethodSource("escapeRegexpSource")
    void escapeRegexpTest(final String expected, final String text) {
        assertEquals(expected, OakQuery.escapeRegexp(text));
    }

    static Stream<Arguments> escapeRegexpSource() {
        return Stream.of(
            Arguments.of("tag", "tag"),
            Arguments.of("grüße2", "grüße2"),
            Arguments.of("c\\+\\+", "c++"),
            Arguments.of("\\.\\*\\|\\(a\\)\\{9\\}", ".*|(a){9}"),
            Arguments.of("query\\ \\'n\\'\\ query", "query 'n' query"),
            Arguments.of("", ""),
            Arguments.of(null, null)
        );
    }
}
