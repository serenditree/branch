package io.serenditree.fence.model;

import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VerificationTest {

    @Test
    void toStringTest() {
        final Verification verification = new Verification(
            "at",
            "code",
            "verifier",
            "https://serenditree.io/user/settings",
            "nonce"
        );

        // Verifications end up in logs: no code, code verifier or nonce.
        assertEquals(
            "{\"country\":\"at\",\"redirectUri\":\"https://serenditree.io/user/settings\"}",
            verification.toString()
        );
    }

    @Test
    void deserializationTest() throws Exception {
        try (Jsonb jsonb = JsonbBuilder.create()) {
            final Verification verification = jsonb.fromJson(
                "{\"country\":\"at\",\"code\":\"code\",\"codeVerifier\":\"verifier\","
                + "\"redirectUri\":\"https://serenditree.io/user/settings\",\"nonce\":\"nonce\"}",
                Verification.class
            );

            // Request bodies still carry the fields that are hidden from serialization.
            assertEquals("code", verification.getCode());
            assertEquals("verifier", verification.getCodeVerifier());
            assertEquals("nonce", verification.getNonce());
        }
    }
}
