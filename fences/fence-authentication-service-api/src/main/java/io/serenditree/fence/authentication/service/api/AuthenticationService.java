package io.serenditree.fence.authentication.service.api;

import io.serenditree.fence.model.Verification;
import io.serenditree.fence.model.api.FencePrincipal;

public interface AuthenticationService {
    FencePrincipal authenticate(FencePrincipal principal);

    FencePrincipal authenticateSystem(FencePrincipal principal);

    FencePrincipal signUp(FencePrincipal principal);

    FencePrincipal signIn(FencePrincipal principal);

    FencePrincipal verify(FencePrincipal principal, Verification verification);

    void unverify(FencePrincipal principal, Verification verification);
}
