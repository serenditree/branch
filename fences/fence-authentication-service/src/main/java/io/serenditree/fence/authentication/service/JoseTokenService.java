package io.serenditree.fence.authentication.service;

import io.quarkus.logging.Log;
import io.serenditree.fence.annotation.Enc;
import io.serenditree.fence.annotation.Fence;
import io.serenditree.fence.annotation.Sig;
import io.serenditree.fence.authentication.service.api.AuthenticationService;
import io.serenditree.fence.authentication.service.api.TokenService;
import io.serenditree.fence.model.FenceContext;
import io.serenditree.fence.model.Principal;
import io.serenditree.fence.model.api.FencePrincipal;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.rest.transfer.ApiResponse;
import io.serenditree.root.util.maple.Maple;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.jose4j.jwe.ContentEncryptionAlgorithmIdentifiers;
import org.jose4j.jwe.JsonWebEncryption;
import org.jose4j.jwe.KeyManagementAlgorithmIdentifiers;
import org.jose4j.jwk.JsonWebKey;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.MalformedClaimException;
import org.jose4j.jwt.consumer.InvalidJwtException;
import org.jose4j.jwt.consumer.JwtConsumer;
import org.jose4j.jwt.consumer.JwtContext;
import org.jose4j.jwx.HeaderParameterNames;
import org.jose4j.lang.JoseException;

/**
 * Builds and verifies JOSE session tokens. Every token carries a type header, and tokens of another or no type are
 * rejected.
 */
@Dependent
public class JoseTokenService implements TokenService {

    public static final String JWT_ISSUER = "serenditree.io";
    public static final String JWT_USERNAME_KEY = "username";
    public static final String JWT_ROLES_KEY = "roles";
    public static final String JWT_TYPE_SESSION = "session+jwt";
    public static final String JWT_TYPE_SYSTEM = "system+jwt";

    private static final String WWW_AUTHENTICATE = FenceContext.AUTHENTICATION_SCHEME + " realm=\"serenditree.io\"";
    private static final String JWE_CONTENT_TYPE = "JWT";
    private static final int JWT_EXPIRATION_TIME_MINUTES = 60 * 24;
    private static final int JWT_SYSTEM_EXPIRATION_TIME_MINUTES = 1;
    private static final long SYSTEM_ID = 0L;

    private final JwtConsumer jwtConsumer;
    private final JsonWebKey jwkSignature;
    private final JsonWebKey jwkEncryption;

    @Inject
    public JoseTokenService(
        @Fence JwtConsumer jwtConsumer,
        @Sig JsonWebKey jwkSignature,
        @Enc JsonWebKey jwkEncryption
    ) {
        this.jwtConsumer = jwtConsumer;
        this.jwkSignature = jwkSignature;
        this.jwkEncryption = jwkEncryption;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Retrieves user information from a signed and encrypted session token of a user that is already signed in.
     * Tokens of another or no type are rejected.
     *
     * @param token Signed and encrypted session token.
     * @return {@link FencePrincipal} extracted from token. Verified user information.
     */
    @Override
    public FencePrincipal authenticate(final String token) {
        return this.authenticate(token, JWT_TYPE_SESSION);
    }

    /**
     * Retrieves the calling service from a signed and encrypted system token. Tokens of another or no type are
     * rejected.
     *
     * @param token Signed and encrypted system token.
     * @return {@link FencePrincipal} of the calling service, with the role SYSTEM.
     */
    @Override
    public FencePrincipal authenticateSystem(final String token) {
        return this.authenticate(token, JWT_TYPE_SYSTEM);
    }

    /**
     * Builds a JOSE session token for a Principal who has already been authenticated by {@link AuthenticationService}
     * i.e. by username and password or oauth.
     *
     * @param principal Encapsulated ID information.
     * @return Signed and encrypted JWT.
     */
    @Override
    public String buildToken(final FencePrincipal principal) {
        return this.serialize(this.buildJwtClaims(principal, JWT_EXPIRATION_TIME_MINUTES), JWT_TYPE_SESSION);
    }

    /**
     * Builds a JOSE system token for one call to another service. Roles are hierarchical, so SYSTEM would pass every
     * user endpoint: the own type keeps it to endpoints for services.
     *
     * @param service Name of the calling service.
     * @return Signed and encrypted JWT.
     */
    @Override
    public String buildSystemToken(final String service) {
        final Principal system = new Principal(SYSTEM_ID, service, null, null, null);
        system.addRole(RoleType.SYSTEM);

        return this.serialize(this.buildJwtClaims(system, JWT_SYSTEM_EXPIRATION_TIME_MINUTES), JWT_TYPE_SYSTEM);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: AUTHENTICATE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Retrieves the principal from a signed and encrypted token of the expected type.
     *
     * @param token        Signed and encrypted token.
     * @param expectedType Type the token must have.
     * @return {@link FencePrincipal} extracted from token.
     */
    private FencePrincipal authenticate(final String token, final String expectedType) {
        FencePrincipal principal;

        try {
            // Retrieve user-claims/information
            JwtContext jwtContext = this.jwtConsumer.process(token);
            // The innermost structure is the signed JWT: the signature covers its header.
            String type = jwtContext.getJoseObjects().getFirst().getHeader(HeaderParameterNames.TYPE);
            if (!expectedType.equals(type)) {
                String message = "Invalid token type: " + type;
                Log.warn(message);
                throw new NotAuthorizedException(message);
            }
            JwtClaims jwtClaims = jwtContext.getJwtClaims();

            // Create Principal
            principal = new Principal();
            principal.setId(Long.parseLong(jwtClaims.getSubject()));
            principal.setUsername(jwtClaims.getStringClaimValue(JWT_USERNAME_KEY));
            principal.setToken(token);
            principal.setRoleTypes(
                Maple.mapList(
                    jwtClaims.getStringListClaimValue(JWT_ROLES_KEY),
                    RoleType::valueOf
                )
            );

        } catch (InvalidJwtException e) {
            ApiResponse apiResponse = new ApiResponse("Invalid claims provided: " + e.getMessage());
            if (e.hasExpired()) {
                throw new NotAuthorizedException(
                    Response.status(Response.Status.UNAUTHORIZED)
                        .entity(apiResponse)
                        .header(HttpHeaders.WWW_AUTHENTICATE, WWW_AUTHENTICATE)
                        .build()
                );
            } else {
                Log.warn(apiResponse.getMessage());
                throw new NotAuthorizedException(apiResponse.getMessage());
            }
        } catch (MalformedClaimException e) {
            String message = "Could not process malformed claims: " + e.getMessage();
            Log.warn(message);
            throw new NotAuthorizedException(message);
        } catch (NumberFormatException e) {
            String message = "Could not retrieve subject claim: " + e.getMessage();
            Log.warn(message);
            throw new NotAuthorizedException(message);
        }

        return principal;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: BUILD TOKEN
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private JwtClaims buildJwtClaims(final FencePrincipal principal, final int minutes) {
        JwtClaims jwtClaims = new JwtClaims();

        jwtClaims.setIssuer(JWT_ISSUER);
        jwtClaims.setExpirationTimeMinutesInTheFuture(minutes);
        jwtClaims.setGeneratedJwtId();
        jwtClaims.setIssuedAtToNow();
        // Principal information
        jwtClaims.setSubject(principal.getId().toString());
        jwtClaims.setStringClaim(JWT_USERNAME_KEY, principal.getUsername());
        jwtClaims.setStringListClaim(
            JWT_ROLES_KEY,
            Maple.mapList(principal.getRoleTypes(), RoleType::toString)
        );

        return jwtClaims;
    }

    private String serialize(JwtClaims jwtClaims, String type) {
        String jwt;
        try {
            jwt = this.buildJsonWebSignature(jwtClaims, type).getCompactSerialization();
        } catch (JoseException e) {
            String message = "Could not serialize JWT: " + e.getMessage();
            Log.warn(message);
            throw new NotAuthorizedException(message);
        }

        String jweSerialization;
        try {
            jweSerialization = this.buildJsonWebEncryption(jwt).getCompactSerialization();
        } catch (JoseException e) {
            String message = "Could not serialize JWE: " + e.getMessage();
            Log.warn(message);
            throw new NotAuthorizedException(message);
        }

        return jweSerialization;
    }

    private JsonWebSignature buildJsonWebSignature(JwtClaims jwtClaims, String type) {
        JsonWebSignature jws = new JsonWebSignature();

        jws.setAlgorithmHeaderValue(AlgorithmIdentifiers.HMAC_SHA512);
        jws.setHeader(HeaderParameterNames.TYPE, type);
        jws.setKey(this.jwkSignature.getKey());
        jws.setKeyIdHeaderValue(this.jwkSignature.getKeyId());
        jws.setPayload(jwtClaims.toJson());

        return jws;
    }

    private JsonWebEncryption buildJsonWebEncryption(String jwt) {
        JsonWebEncryption jwe = new JsonWebEncryption();

        jwe.setAlgorithmHeaderValue(KeyManagementAlgorithmIdentifiers.DIRECT);
        jwe.setContentTypeHeaderValue(JWE_CONTENT_TYPE);
        jwe.setEncryptionMethodHeaderParameter(ContentEncryptionAlgorithmIdentifiers.AES_256_CBC_HMAC_SHA_512);
        jwe.setKey(this.jwkEncryption.getKey());
        jwe.setKeyIdHeaderValue(this.jwkEncryption.getKeyId());
        jwe.setPayload(jwt);

        return jwe;
    }
}
