package io.serenditree.fence.authentication.service.api;

import io.serenditree.fence.model.api.FencePrincipal;

public interface TokenService {
    FencePrincipal authenticate(String token);

    FencePrincipal authenticateSystem(String token);

    String buildToken(FencePrincipal principal);

    String buildSystemToken(String service);
}
