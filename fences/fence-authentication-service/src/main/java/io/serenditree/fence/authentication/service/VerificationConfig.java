package io.serenditree.fence.authentication.service;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.util.Map;

/**
 * OIDC providers for the verification of users, by lower-case country code.
 * Pass entries {@code serenditree/oidc/<country>.{url,id,secret}} become
 * {@code SERENDITREE_FENCE_VERIFICATION_PROVIDERS_AT_URL}.
 */
@ConfigMapping(prefix = "serenditree.fence.verification")
public interface VerificationConfig {

    Map<String, Provider> providers();

    interface Provider {

        /**
         * Issuer URL. The discovery document is expected at {@code <url>/.well-known/openid-configuration}.
         */
        String url();

        /**
         * Client ID.
         */
        String id();

        /**
         * Client secret.
         */
        String secret();

        /**
         * Requested scopes. Only the subject is used, so nothing but {@code openid} is needed by default.
         */
        @WithDefault("openid")
        String scope();
    }
}
