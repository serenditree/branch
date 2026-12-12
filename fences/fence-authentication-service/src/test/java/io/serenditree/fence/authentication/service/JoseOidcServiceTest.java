package io.serenditree.fence.authentication.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.serenditree.fence.model.Verification;
import io.serenditree.fence.model.VerificationProvider;
import io.serenditree.root.test.extension.LogLevel;
import io.serenditree.root.test.extension.LogLevelExtension;
import io.serenditree.root.test.extension.LogLevels;
import jakarta.json.bind.JsonbBuilder;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.jose4j.json.JsonUtil;
import org.jose4j.jwa.AlgorithmConstraints;
import org.jose4j.jwk.JsonWebKey;
import org.jose4j.jwk.JsonWebKeySet;
import org.jose4j.jwk.RsaJsonWebKey;
import org.jose4j.jwk.RsaJwkGenerator;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.NumericDate;
import org.jose4j.keys.HmacKey;
import org.jose4j.lang.JoseException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the code exchange and the ID token validation against a local OIDC provider.
 */
@ExtendWith(LogLevelExtension.class)
class JoseOidcServiceTest {

    private static final String CLIENT_ID = "at-client";
    // Contains a character that is form-encoded for HTTP basic authentication.
    private static final String CLIENT_SECRET = "at:secret";
    private static final String POST_CLIENT_ID = "ch-client";
    private static final String POST_CLIENT_SECRET = "ch-secret";
    private static final String REDIRECT_URI = "https://serenditree.io/user/settings";
    private static final String NONCE = "nonce";
    private static final String SUBJECT = "subject";

    private static HttpServer server;
    private static String baseUrl;
    private static RsaJsonWebKey signingKey;

    // Response of the token endpoint and the last request it received.
    private static volatile int tokenStatus;
    private static volatile String tokenResponse;
    private static volatile String tokenRequest;
    private static volatile String tokenAuthorization;

    private JoseOidcService oidcService;

    private record TestProvider(
        String url,
        String id,
        String secret,
        String scope
    ) implements VerificationConfig.Provider {
    }

    @BeforeAll
    static void startProvider() throws Exception {
        signingKey = RsaJwkGenerator.generateJwk(2048);
        signingKey.setKeyId("signing");
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        baseUrl = "http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":" + server.getAddress().getPort();

        // Client authentication with HTTP basic (default), with a form post, and a provider of another issuer.
        server.createContext(
            "/basic/.well-known/openid-configuration",
            exchange -> respond(exchange, 200, discovery("/basic", null))
        );
        server.createContext(
            "/post/.well-known/openid-configuration",
            exchange -> respond(exchange, 200, discovery("/post", List.of("client_secret_post")))
        );
        server.createContext(
            "/foreign/.well-known/openid-configuration",
            exchange -> respond(exchange, 200, discovery("/basic", null))
        );
        server.createContext(
            "/certs",
            exchange -> respond(
                exchange,
                200,
                new JsonWebKeySet(signingKey).toJson(JsonWebKey.OutputControlLevel.PUBLIC_ONLY)
            )
        );
        server.createContext(
            "/token", exchange -> {
                tokenRequest = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                tokenAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
                respond(exchange, tokenStatus, tokenResponse);
            }
        );
        server.start();
    }

    @AfterAll
    static void stopProvider() {
        server.stop(0);
    }

    @BeforeEach
    void setUp() throws Exception {
        this.oidcService = new JoseOidcService(
            () -> Map.of(
                "at", new TestProvider(baseUrl + "/basic", CLIENT_ID, CLIENT_SECRET, "openid"),
                "ch", new TestProvider(baseUrl + "/post", POST_CLIENT_ID, POST_CLIENT_SECRET, "openid profile"),
                "de", new TestProvider(baseUrl + "/foreign", "de-client", "de-secret", "openid")
            ),
            JsonbBuilder.create()
        );
        this.respondWithIdToken(_ -> {});
        tokenRequest = null;
        tokenAuthorization = null;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // PROVIDERS
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    @LogLevel(LogLevels.OFF)
    void retrieveProvidersTest() {
        List<VerificationProvider> providers = this.oidcService.retrieveProviders();

        // The provider whose discovery document names another issuer is skipped.
        assertEquals(List.of("at", "ch"), providers.stream().map(VerificationProvider::getCountry).toList());
        assertEquals(baseUrl + "/basic/auth", providers.getFirst().getAuthorizationEndpoint());
        assertEquals(CLIENT_ID, providers.getFirst().getClientId());
        assertEquals("openid", providers.getFirst().getScope());
        assertEquals("openid profile", providers.getLast().getScope());
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // CODE EXCHANGE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void authenticateTest() {
        assertEquals(
            "at" + JoseOidcService.OIDC_COUNTRY_CODE_SEPARATOR + SUBJECT,
            this.oidcService.authenticate(this.verification("at"))
        );

        assertTrue(tokenRequest.contains("grant_type=authorization_code"));
        assertTrue(tokenRequest.contains("code=code"));
        assertTrue(tokenRequest.contains("code_verifier=verifier"));
        assertTrue(tokenRequest.contains("redirect_uri=" + URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)));
        assertFalse(tokenRequest.contains("client_secret"));
        assertEquals(
            "Basic " + Base64.getEncoder().encodeToString("at-client:at%3Asecret".getBytes(StandardCharsets.UTF_8)),
            tokenAuthorization
        );
    }

    @Test
    void clientSecretPostTest() throws Exception {
        this.respondWithIdToken(claims -> {
            claims.setIssuer(baseUrl + "/post");
            claims.setAudience(POST_CLIENT_ID);
        });

        assertEquals(
            "ch" + JoseOidcService.OIDC_COUNTRY_CODE_SEPARATOR + SUBJECT,
            this.oidcService.authenticate(this.verification("ch"))
        );
        assertTrue(tokenRequest.contains("client_id=" + POST_CLIENT_ID));
        assertTrue(tokenRequest.contains("client_secret=" + POST_CLIENT_SECRET));
        assertNull(tokenAuthorization);
    }

    @Test
    void authorizedPartyTest() throws Exception {
        this.respondWithIdToken(claims -> {
            claims.setAudience(CLIENT_ID, "other-client");
            claims.setStringClaim("azp", CLIENT_ID);
        });

        assertEquals(
            "at" + JoseOidcService.OIDC_COUNTRY_CODE_SEPARATOR + SUBJECT,
            this.oidcService.authenticate(this.verification("at"))
        );
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void authorizationCodeRejectedTest() {
        // Invalid, expired, used or foreign code, or wrong code verifier.
        tokenStatus = 400;
        tokenResponse = "{\"error\":\"invalid_grant\",\"error_description\":\"Code not valid\"}";

        this.assertStatus(Response.Status.FORBIDDEN, this.verification("at"));
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void providerErrorTest() {
        // Wrong client credentials are a misconfiguration, not the fault of the user.
        tokenStatus = 401;
        tokenResponse = "{\"error\":\"invalid_client\"}";
        this.assertStatus(Response.Status.BAD_GATEWAY, this.verification("at"));

        tokenStatus = 200;
        tokenResponse = "{\"access_token\":\"token\"}";
        this.assertStatus(Response.Status.BAD_GATEWAY, this.verification("at"));
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // ID TOKEN
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    @LogLevel(LogLevels.OFF)
    void invalidIdTokenTest() throws Exception {
        final List<Consumer<JwtClaims>> invalidClaims = List.of(
            claims -> claims.setStringClaim("nonce", "other-nonce"),
            claims -> claims.unsetClaim("nonce"),
            claims -> claims.setAudience("other-client"),
            claims -> claims.setAudience(CLIENT_ID, "other-client"),
            claims -> claims.setIssuer(baseUrl + "/post"),
            claims -> claims.setExpirationTime(NumericDate.fromSeconds(NumericDate.now().getValue() - 300)),
            claims -> claims.unsetClaim("sub")
        );
        for (Consumer<JwtClaims> invalid : invalidClaims) {
            this.respondWithIdToken(invalid);
            this.assertStatus(Response.Status.FORBIDDEN, this.verification("at"));
        }

        // Signed with an unknown key, with the client secret (HMAC) and not at all.
        RsaJsonWebKey otherKey = RsaJwkGenerator.generateJwk(2048);
        otherKey.setKeyId("other");
        final List<String> invalidSignatures = List.of(
            this.sign(
                this.claims(),
                otherKey.getPrivateKey(),
                otherKey.getKeyId(),
                AlgorithmIdentifiers.RSA_USING_SHA256
            ),
            this.sign(this.claims(), new HmacKey(new byte[32]), null, AlgorithmIdentifiers.HMAC_SHA256),
            this.sign(this.claims(), null, null, AlgorithmIdentifiers.NONE)
        );
        for (String idToken : invalidSignatures) {
            tokenResponse = this.tokens(idToken);
            this.assertStatus(Response.Status.FORBIDDEN, this.verification("at"));
        }
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // INPUT
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    @LogLevel(LogLevels.OFF)
    void invalidVerificationTest() {
        this.assertStatus(Response.Status.BAD_REQUEST, null);
        this.assertStatus(
            Response.Status.BAD_REQUEST,
            new Verification("at", "code", "verifier", REDIRECT_URI, null)
        );
        this.assertStatus(Response.Status.BAD_REQUEST, this.verification("xx"));
        // Discovery document of another issuer.
        this.assertStatus(Response.Status.BAD_GATEWAY, this.verification("de"));
        assertNull(tokenRequest);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private void assertStatus(final Response.Status status, final Verification verification) {
        WebApplicationException e = assertThrows(
            WebApplicationException.class,
            () -> this.oidcService.authenticate(verification)
        );
        assertEquals(status.getStatusCode(), e.getResponse().getStatus());
        assertNotNull(e.getResponse().getEntity());
    }

    private Verification verification(final String country) {
        return new Verification(country, "code", "verifier", REDIRECT_URI, NONCE);
    }

    private void respondWithIdToken(final Consumer<JwtClaims> customizer) throws JoseException {
        JwtClaims claims = this.claims();
        customizer.accept(claims);
        tokenStatus = 200;
        tokenResponse = this.tokens(
            this.sign(claims, signingKey.getPrivateKey(), signingKey.getKeyId(), AlgorithmIdentifiers.RSA_USING_SHA256)
        );
    }

    private JwtClaims claims() {
        JwtClaims claims = new JwtClaims();
        claims.setIssuer(baseUrl + "/basic");
        claims.setAudience(CLIENT_ID);
        claims.setSubject(SUBJECT);
        claims.setStringClaim("nonce", NONCE);
        claims.setIssuedAtToNow();
        claims.setExpirationTimeMinutesInTheFuture(5);

        return claims;
    }

    private String sign(
        final JwtClaims claims,
        final Key key,
        final String keyId,
        final String algorithm
    ) throws JoseException {
        JsonWebSignature jws = new JsonWebSignature();
        jws.setPayload(claims.toJson());
        jws.setAlgorithmHeaderValue(algorithm);
        jws.setAlgorithmConstraints(AlgorithmConstraints.NO_CONSTRAINTS);
        if (key != null) {
            jws.setKey(key);
        }
        if (keyId != null) {
            jws.setKeyIdHeaderValue(keyId);
        }

        return jws.getCompactSerialization();
    }

    private String tokens(final String idToken) {
        return JsonUtil.toJson(Map.of("access_token", "token", "token_type", "Bearer", "id_token", idToken));
    }

    private static String discovery(final String realm, final List<String> authenticationMethods) {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("issuer", baseUrl + realm);
        document.put("authorization_endpoint", baseUrl + realm + "/auth");
        document.put("token_endpoint", baseUrl + "/token");
        document.put("jwks_uri", baseUrl + "/certs");
        if (authenticationMethods != null) {
            document.put("token_endpoint_auth_methods_supported", authenticationMethods);
        }

        return JsonUtil.toJson(document);
    }

    private static void respond(final HttpExchange exchange, final int status, final String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream outputStream = exchange.getResponseBody()) {
            outputStream.write(bytes);
        }
    }
}
