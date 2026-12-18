package io.serenditree.fence;

import io.serenditree.fence.authentication.service.api.TokenService;
import io.serenditree.fence.model.FenceHeaders;
import jakarta.ws.rs.core.NewCookie;

/**
 * Builds the cookie that carries the session token to browsers. Scripts cannot read it (HttpOnly), it travels only
 * over HTTPS (Secure), and only with requests from the same site (SameSite=Strict).
 */
public final class SessionCookie {

    private SessionCookie() {
    }

    /**
     * Builds the cookie for a new session token. It is kept as long as the token is valid.
     *
     * @param token Signed and encrypted session token.
     * @return Cookie with the token.
     */
    public static NewCookie of(final String token) {

        return SessionCookie.build(token, (int) TokenService.SESSION_LIFETIME.toSeconds());
    }

    /**
     * Builds a cookie that makes browsers delete the session cookie.
     *
     * @return Empty cookie that expires at once.
     */
    public static NewCookie expired() {

        return SessionCookie.build("", 0);
    }

    private static NewCookie build(final String value, final int maxAge) {

        return new NewCookie.Builder(FenceHeaders.SESSION_COOKIE)
            .value(value)
            .path("/")
            .maxAge(maxAge)
            .secure(true)
            .httpOnly(true)
            .sameSite(NewCookie.SameSite.STRICT)
            .build();
    }
}
