package io.serenditree.fence.authentication.service;

import io.quarkus.logging.Log;
import io.serenditree.fence.authentication.service.api.OidcService;
import io.serenditree.fence.model.Verification;
import io.serenditree.fence.model.VerificationProvider;
import io.serenditree.root.rest.exception.ApiExceptionResponse;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.ServerErrorException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.core.*;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.jose4j.http.Get;
import org.jose4j.jwa.AlgorithmConstraints;
import org.jose4j.jwk.HttpsJwks;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.MalformedClaimException;
import org.jose4j.jwt.consumer.ErrorCodeValidator;
import org.jose4j.jwt.consumer.InvalidJwtException;
import org.jose4j.jwt.consumer.JwtConsumerBuilder;
import org.jose4j.keys.resolvers.HttpsJwksVerificationKeyResolver;
import org.jose4j.keys.resolvers.VerificationKeyResolver;

import java.lang.reflect.Type;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Verifies users with the OIDC authorization code flow of the ID provider of their country. The client runs the flow
 * with PKCE up to the authorization code. This service redeems the code as confidential client and validates the ID
 * token. Only its subject is used.
 * Rejected verifications fail with 403, never with 401: the session of the user is valid, and clients treat a 401 as
 * an expired session. Unavailable or misconfigured providers fail with 502.
 */
@ApplicationScoped
public class JoseOidcService implements OidcService {

    static final String OIDC_COUNTRY_CODE_SEPARATOR = "-";

    private static final String DISCOVERY_PATH = "/.well-known/openid-configuration";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int ALLOWED_CLOCK_SKEW_SECONDS = 30;
    private static final String CLIENT_SECRET_BASIC = "client_secret_basic";
    private static final String CLIENT_SECRET_POST = "client_secret_post";
    private static final String INVALID_GRANT = "invalid_grant";
    private static final Type JSON_OBJECT = new GenericType<Map<String, Object>>() {
    }.getType();
    private static final AlgorithmConstraints SIGNATURE_ALGORITHMS = new AlgorithmConstraints(
        AlgorithmConstraints.ConstraintType.PERMIT,
        AlgorithmIdentifiers.RSA_USING_SHA256,
        AlgorithmIdentifiers.RSA_USING_SHA384,
        AlgorithmIdentifiers.RSA_USING_SHA512,
        AlgorithmIdentifiers.RSA_PSS_USING_SHA256,
        AlgorithmIdentifiers.RSA_PSS_USING_SHA384,
        AlgorithmIdentifiers.RSA_PSS_USING_SHA512,
        AlgorithmIdentifiers.ECDSA_USING_P256_CURVE_AND_SHA256,
        AlgorithmIdentifiers.ECDSA_USING_P384_CURVE_AND_SHA384,
        AlgorithmIdentifiers.ECDSA_USING_P521_CURVE_AND_SHA512,
        AlgorithmIdentifiers.EDDSA
    );

    private final VerificationConfig verificationConfig;
    private final Jsonb jsonb;
    private final Client client;
    private final Map<String, Provider> providers = new ConcurrentHashMap<>();

    /**
     * Discovered provider. Signing keys are fetched on demand and refreshed when an unknown key ID shows up.
     */
    private record Provider(
        VerificationConfig.Provider config,
        String issuer,
        String authorizationEndpoint,
        String tokenEndpoint,
        boolean clientSecretPost,
        VerificationKeyResolver keyResolver
    ) {
    }

    @Inject
    public JoseOidcService(VerificationConfig verificationConfig, Jsonb jsonb) {
        this.verificationConfig = verificationConfig;
        this.jsonb = jsonb;
        this.client = ClientBuilder.newBuilder()
            .connectTimeout(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
            .readTimeout(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
            .build();
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Lists the configured providers that are available. Unavailable providers are skipped.
     *
     * @return Providers ordered by country.
     */
    @Override
    public List<VerificationProvider> retrieveProviders() {
        final List<VerificationProvider> verificationProviders = new ArrayList<>();

        this.verificationConfig
            .providers()
            .keySet()
            .stream()
            .sorted()
            .forEach(
                country -> {
                    try {
                        final Provider provider = this.retrieveProvider(country);
                        verificationProviders.add(
                            new VerificationProvider(
                                country,
                                provider.authorizationEndpoint(),
                                provider.config().id(),
                                provider.config().scope()
                            )
                        );
                    } catch (WebApplicationException _) {
                        Log.warnv("Skipping unavailable ID provider {0}.", country);
                    }
                }
            );

        return verificationProviders;
    }

    /**
     * Redeems the authorization code with the client secret and the PKCE code verifier, and validates the ID token.
     *
     * @param verification Result of the authorization code flow the client ran.
     * @return Subject of the ID token, prefixed with the country of the provider.
     */
    @Override
    public String authenticate(final Verification verification) {
        if (verification == null || StringUtils.isAnyBlank(
            verification.getCountry(),
            verification.getCode(),
            verification.getCodeVerifier(),
            verification.getRedirectUri(),
            verification.getNonce()
        )) {
            throw ApiExceptionResponse.badRequest("Incomplete verification.");
        }

        final String country = verification.getCountry();
        if (!this.verificationConfig.providers().containsKey(country)) {
            throw ApiExceptionResponse.badRequest("Unknown ID provider.");
        }

        final Provider provider = this.retrieveProvider(country);

        final String idToken = this.redeem(country, provider, verification);
        if (StringUtils.isBlank(idToken)) {
            throw this.badGateway(country, "Token response without ID token.");
        }

        return country + OIDC_COUNTRY_CODE_SEPARATOR + this.validate(country, provider, idToken, verification);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: DISCOVERY
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private Provider retrieveProvider(final String country) {
        Provider provider = this.providers.get(country);

        if (provider == null) {
            provider = this.discover(country, this.verificationConfig.providers().get(country));
            this.providers.putIfAbsent(country, provider);
        }

        return provider;
    }

    private Provider discover(final String country, final VerificationConfig.Provider config) {
        final Map<String, Object> document;
        try (
            Response response = this.invoke(
                country,
                () -> this.client
                    .target(Strings.CS.removeEnd(config.url(), "/") + DISCOVERY_PATH)
                    .request(MediaType.APPLICATION_JSON_TYPE)
                    .get()
            )
        ) {
            if (response.getStatus() != Response.Status.OK.getStatusCode()) {
                throw this.badGateway(country, "Discovery failed with status " + response.getStatus() + ".");
            }
            document = this.readJson(country, response);
        }

        if (!config.url().equals(document.get("issuer"))) {
            throw this.badGateway(country, "Issuer does not match the configured URL.");
        }

        return new Provider(
            config,
            config.url(),
            this.getString(country, "authorization_endpoint", document),
            this.getString(country, "token_endpoint", document),
            this.isClientSecretPost(country, document),
            this.getResolver(country, document)
        );
    }

    private HttpsJwksVerificationKeyResolver getResolver(String country, Map<String, Object> document) {
        final Get get = new Get();
        get.setConnectTimeout((int) TIMEOUT.toMillis());
        get.setReadTimeout((int) TIMEOUT.toMillis());

        final HttpsJwks httpsJwks = new HttpsJwks(this.getString(country, "jwks_uri", document));
        httpsJwks.setSimpleHttpGet(get);

        Log.debugv("Discovered ID provider {0}.", country);

        return new HttpsJwksVerificationKeyResolver(httpsJwks);
    }

    private boolean isClientSecretPost(String country, Map<String, Object> document) {
        final Object methods = document.get("token_endpoint_auth_methods_supported");
        final List<?> authenticationMethods = methods instanceof List<?> list ? list : List.of(CLIENT_SECRET_BASIC);
        final boolean clientSecretPost = !authenticationMethods.contains(CLIENT_SECRET_BASIC);

        if (clientSecretPost && !authenticationMethods.contains(CLIENT_SECRET_POST)) {
            throw this.badGateway(country, "No supported client authentication method.");
        }

        return clientSecretPost;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: CODE EXCHANGE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private String redeem(final String country, final Provider provider, final Verification verification) {
        final Form form = new Form()
            .param("grant_type", "authorization_code")
            .param("code", verification.getCode())
            .param("redirect_uri", verification.getRedirectUri())
            .param("code_verifier", verification.getCodeVerifier());
        final Invocation.Builder request = this.client
            .target(provider.tokenEndpoint())
            .request(MediaType.APPLICATION_JSON_TYPE);

        if (provider.clientSecretPost()) {
            form.param("client_id", provider.config().id());
            form.param("client_secret", provider.config().secret());
        } else {
            request.header(
                HttpHeaders.AUTHORIZATION,
                "Basic " + Base64
                    .getEncoder()
                    .encodeToString(
                        String.join(
                            ":",
                            URLEncoder.encode(provider.config().id(), StandardCharsets.UTF_8),
                            URLEncoder.encode(provider.config().secret(), StandardCharsets.UTF_8)
                        ).getBytes(StandardCharsets.UTF_8)
                    )
            );
        }

        return this.getIdToken(country, request, form);
    }

    private String getIdToken(String country, Invocation.Builder request, Form form) {
        final Map<String, Object> tokens;
        try (Response response = this.invoke(country, () -> request.post(Entity.form(form)))) {
            tokens = this.readJson(country, response);

            if (response.getStatus() == Response.Status.BAD_REQUEST.getStatusCode() &&
                INVALID_GRANT.equals(tokens.get("error"))) {
                // Invalid, expired, used or foreign code, wrong redirect URI or code verifier.
                Log.warnv(
                    "ID provider {0} rejected the authorization code: {1}",
                    country,
                    tokens.get("error_description")
                );
                throw ApiExceptionResponse.forbidden("Authorization code rejected.");
            } else if (response.getStatus() != Response.Status.OK.getStatusCode()) {
                throw this.badGateway(
                    country,
                    "Token request failed with status " + response.getStatus() + ": " + tokens.get("error") + "."
                );
            }
        }
        return this.getString(country, "id_token", tokens);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: ID TOKEN
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private String validate(
        final String country,
        final Provider provider,
        final String idToken,
        final Verification verification
    ) {
        final ForbiddenException forbiddenException = ApiExceptionResponse.forbidden("Invalid ID token");
        final String subject;

        try {
            final JwtClaims claims = new JwtConsumerBuilder()
                .setRequireExpirationTime()
                .setRequireIssuedAt()
                .setRequireSubject()
                .setAllowedClockSkewInSeconds(ALLOWED_CLOCK_SKEW_SECONDS)
                .setExpectedIssuer(provider.issuer())
                .setExpectedAudience(provider.config().id())
                .setJwsAlgorithmConstraints(SIGNATURE_ALGORITHMS)
                .setVerificationKeyResolver(provider.keyResolver())
                .build()
                .processToClaims(idToken);

            // With several audiences, this client must be an authorized party.
            if (claims.getAudience().size() > 1 &&
                !provider.config().id().equals(claims.getStringClaimValue("azp"))) {
                Log.warnv("ID token of provider {0} is authorized for another party.", country);
                throw forbiddenException;
            }
            // Binds the ID token to the authorization request the client started.
            if (!verification.getNonce().equals(claims.getStringClaimValue("nonce"))) {
                Log.warnv("ID token of provider {0} has a wrong nonce.", country);
                throw forbiddenException;
            }
            subject = claims.getSubject();
        } catch (InvalidJwtException e) {
            // The message of the exception contains all claims. Never log the subject.
            Log.warnv(
                "Invalid ID token of provider {0}: {1}",
                country,
                e.getErrorDetails().stream().map(ErrorCodeValidator.Error::getErrorMessage).toList()
            );
            throw forbiddenException;
        } catch (MalformedClaimException _) {
            Log.warnv("Malformed ID token of provider {0}.", country);
            throw forbiddenException;
        }

        return subject;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: UTIL
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private Response invoke(final String country, final Supplier<Response> invocation) {
        try {
            return invocation.get();
        } catch (ProcessingException e) {
            throw this.badGateway(country, "Request failed: " + e.getMessage());
        }
    }

    private Map<String, Object> readJson(final String country, final Response response) {
        try {
            return this.jsonb.fromJson(response.readEntity(String.class), JSON_OBJECT);
        } catch (ProcessingException | IllegalStateException | JsonbException _) {
            throw this.badGateway(country, "Unreadable response with status " + response.getStatus() + ".");
        }
    }

    private String getString(final String country, final String key, final Map<String, Object> json) {
        String value = json.get(key) instanceof String v ? v : null;

        if (StringUtils.isBlank(value)) {
            throw this.badGateway(country, "Missing key in discovery document: " + key);
        }

        return value;
    }

    private ServerErrorException badGateway(final String country, final String reason) {
        Log.errorv("ID provider {0}: {1}", country, reason);

        return ApiExceptionResponse.badGateway("ID provider " + country + " is unavailable.");
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // CDI
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @PreDestroy
    void close() {
        this.client.close();
    }
}
