package io.serenditree.fence.authentication.service.api;

import io.serenditree.fence.model.api.FencePrincipal;

import java.time.Duration;

public interface TokenService {

    /**
     * How long a session token is valid, and its cookie kept.
     */
    Duration SESSION_LIFETIME = Duration.ofDays(1);

    FencePrincipal authenticate(String token);

    FencePrincipal authenticateSystem(String token);

    String buildToken(FencePrincipal principal);

    String buildSystemToken(String service);
}
