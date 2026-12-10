package io.serenditree.fence.authentication.service;

import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VerificationConfigTest {

    @Test
    void environmentTest() {
        // Providers are configured by environment variables only, without matching keys in application.yml.
        SmallRyeConfig config = new SmallRyeConfigBuilder()
            .withSources(
                new EnvConfigSource(
                    Map.of(
                        "SERENDITREE_FENCE_VERIFICATION_PROVIDERS_AT_URL", "https://at.example/realm",
                        "SERENDITREE_FENCE_VERIFICATION_PROVIDERS_AT_ID", "at-client",
                        "SERENDITREE_FENCE_VERIFICATION_PROVIDERS_AT_SECRET", "at-secret",
                        "SERENDITREE_FENCE_VERIFICATION_PROVIDERS_DE_URL", "https://de.example/realm",
                        "SERENDITREE_FENCE_VERIFICATION_PROVIDERS_DE_ID", "de-client",
                        "SERENDITREE_FENCE_VERIFICATION_PROVIDERS_DE_SECRET", "de-secret",
                        "SERENDITREE_FENCE_VERIFICATION_PROVIDERS_DE_SCOPE", "openid profile"
                    ),
                    300
                )
            )
            .withMapping(VerificationConfig.class)
            .build();
        Map<String, VerificationConfig.Provider> providers = config
            .getConfigMapping(VerificationConfig.class)
            .providers();

        assertEquals(2, providers.size());
        assertEquals("https://at.example/realm", providers.get("at").url());
        assertEquals("at-client", providers.get("at").id());
        assertEquals("at-secret", providers.get("at").secret());
        assertEquals("openid", providers.get("at").scope());
        assertEquals("openid profile", providers.get("de").scope());
    }

    @Test
    void emptyTest() {
        // Services without verification start without providers.
        SmallRyeConfig config = new SmallRyeConfigBuilder()
            .withMapping(VerificationConfig.class)
            .build();

        assertTrue(config.getConfigMapping(VerificationConfig.class).providers().isEmpty());
    }
}
