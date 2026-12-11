package io.serenditree.root.util.oak;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OakPasswordTest {

    @ParameterizedTest
    @MethodSource("passwordSource")
    void passwordTest(boolean expected, String plaintext) {
        assertEquals(expected, OakPassword.password(plaintext));
    }

    static Stream<Arguments> passwordSource() {
        return Stream.of(
            Arguments.of(true, "JdWlSV,PSIB}1rQ=]U@iS"),
            Arguments.of(true, "rand-word-list-is-good"),
            Arguments.of(true, "rand-word-list-good"),
            Arguments.of(false, "is-bad"),
            Arguments.of(false, "Jd,1*****"),
            Arguments.of(true, "correct horse battery staple"),
            Arguments.of(true, "correcthorsebatterystaple"),
            Arguments.of(true, "a569b17e-edcc-40eb-b94a-09ff267f0456"),
            Arguments.of(false, null),
            Arguments.of(false, ""),
            // Repeats of an earlier part.
            Arguments.of(false, "Jd,1******"),
            Arguments.of(false, "aaaaaaaaaaaaaaaa"),
            Arguments.of(false, "Aa1!Aa1!Aa1!Aa1!Aa1!"),
            Arguments.of(false, "passwordpasswordpassword"),
            Arguments.of(false, "Jd,1-Jd,1-Jd,1-Jd,1-Jd,1"),
            // Runs with a constant step.
            Arguments.of(false, "abcdefghijklmnopqrstuvwxyz"),
            Arguments.of(false, "1234567890987654321"),
            Arguments.of(false, "Aa1!02468ACEGIKMOQSUWY")
        );
    }

    @Test
    void passwordLongTest() {
        final Random random = new Random(42);
        final String randomText = random.ints(20_000, 33, 127)
            .mapToObj(Character::toString)
            .collect(Collectors.joining());

        // Sign-up is open to anyone: the check must stay fast for header-sized input.
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> assertTrue(OakPassword.password(randomText)));
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> assertFalse(OakPassword.password("a".repeat(20_000))));
    }

    @ParameterizedTest
    @MethodSource("passwordHashSource")
    void passwordHashTest(boolean expected, String hash) {
        assertEquals(expected, OakPassword.passwordHash(hash));
    }

    static Stream<Arguments> passwordHashSource() {
        return Stream.of(
            Arguments.of(true, "$argon2id$v=1$m=1,t=1,p=1$salt$hash"),
            Arguments.of(true, "$argon2id$v=10$m=10,t=10,p=10$salt$hash"),
            Arguments.of(true, "$argon2i$v=10$m=10,t=10,p=10$salt$hash"),
            Arguments.of(true, "$argon2d$v=10$m=10,t=10,p=10$salt$hash"),
            Arguments.of(false, "$argon2id$v=1$m=1,t=t,p=1$salt$hash"),
            Arguments.of(false, "$argon2id$m=1,t=1,p=1$salt$hash"),
            Arguments.of(false, "$argon2id$v=1$m=1,t=1,p=1$hash")
        );
    }
}
