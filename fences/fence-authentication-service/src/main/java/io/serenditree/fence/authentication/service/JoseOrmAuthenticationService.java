package io.serenditree.fence.authentication.service;

import io.quarkus.logging.Log;
import io.quarkus.runtime.Startup;
import io.serenditree.fence.authentication.service.api.*;
import io.serenditree.fence.authorization.repository.api.AuthorizationRepository;
import io.serenditree.fence.model.FenceRecord;
import io.serenditree.fence.model.Principal;
import io.serenditree.fence.model.Verification;
import io.serenditree.fence.model.api.FencePrincipal;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.rest.transfer.ApiResponse;
import io.serenditree.root.util.maple.Maple;
import io.serenditree.root.util.oak.OakHtml;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.persistence.EntityExistsException;
import jakarta.persistence.NoResultException;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.hibernate.exception.ConstraintViolationException;

/**
 * Service for the initial and/or repeated authentication of clients. If the context provides an implementation of
 * {@link AuthenticationAwareService} it is used for sign-in and sign-up of clients.
 */
@Startup
@RequestScoped
public class JoseOrmAuthenticationService implements AuthenticationService {

    private final TokenService tokenService;
    private final OidcService oidcService;
    private final PasswordService passwordService;
    private final VerificationService verificationService;
    private final AuthorizationRepository authorizationRepository;
    private final Instance<AuthenticationAwareService> authenticationAwareServiceInstance;

    private AuthenticationAwareService authenticationAwareService;

    @Inject
    public JoseOrmAuthenticationService(
        TokenService tokenService,
        OidcService oidcService,
        PasswordService passwordService,
        VerificationService verificationService,
        AuthorizationRepository authorizationRepository,
        Instance<AuthenticationAwareService> authenticationAwareServiceInstance
    ) {
        this.tokenService = tokenService;
        this.oidcService = oidcService;
        this.passwordService = passwordService;
        this.verificationService = verificationService;
        this.authorizationRepository = authorizationRepository;
        this.authenticationAwareServiceInstance = authenticationAwareServiceInstance;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Uses the token of an authenticated user for re-authentication.
     *
     * @param clientUser User that has been initially authenticated.
     * @return {@link FencePrincipal}
     */
    @Override
    public FencePrincipal authenticate(final FencePrincipal clientUser) {
        return this.tokenService.authenticate(clientUser.getToken());
    }

    @Override
    public FencePrincipal authenticateSystem(final FencePrincipal clientService) {
        return this.tokenService.authenticateSystem(clientService.getToken());
    }

    /**
     * Creates a new user using an implementation of {@link AuthorizationRepository}. A {@link FenceRecord} is
     * created to authorize the user to manage the account.
     *
     * @param clientUser Unauthenticated, new user.
     * @return Persisted, authenticated user.
     */
    @Override
    @Transactional
    public FencePrincipal signUp(final FencePrincipal clientUser) {
        this.assertAuthenticationAwareness();
        OakHtml.sanitize(clientUser.getUsername());

        FencePrincipal persistenceUser = this.authenticationAwareService.signUp(clientUser);
        persistenceUser.setToken(this.tokenService.buildToken(persistenceUser));

        this.authorizationRepository.createFenceRecord(new FenceRecord(persistenceUser));

        return persistenceUser;
    }

    /**
     * Authenticates a user using an implementation of {@link AuthenticationAwareService} and
     * {@link PasswordService}.
     *
     * @param clientUser Unauthenticated user.
     * @return Authenticated user with information from persistence, or null if the password is wrong.
     * @throws NoResultException If the username is unknown.
     */
    @Override
    public FencePrincipal signIn(final FencePrincipal clientUser) {
        this.assertAuthenticationAwareness();

        final FencePrincipal persistenceUser = this.authenticationAwareService
            .retrievePrincipalByUsername(clientUser.getUsername());

        FencePrincipal signedIn = null;
        Log.debug("Checking password...");
        if (this.passwordService.verify(persistenceUser.getPassword(), clientUser.getPassword())) {
            Log.debug("User with corresponding password found. Creating token...");
            persistenceUser.setToken(this.tokenService.buildToken(persistenceUser));
            signedIn = persistenceUser;
        } else {
            Log.warnv("Sign-in of user {0} failed: wrong password.", persistenceUser.getId());
            // TODO remember login attempt
        }

        return signedIn;
    }

    /**
     * Verifies an authenticated user with the result of the OIDC authorization code flow the client ran with the ID
     * provider of a country. An ID verifies one account only. Its subject is stored without any link to the account.
     *
     * @param principal    Authenticated user.
     * @param verification Authorization code, PKCE code verifier, nonce and redirect URI.
     * @return Principal with role {@link RoleType#HUMAN} and a new session token.
     */
    @Override
    @Transactional
    public FencePrincipal verify(final FencePrincipal principal, final Verification verification) {
        this.assertAuthenticationAwareness();
        if (principal.getRoleTypes().contains(RoleType.HUMAN)) {
            throw this.buildException(Response.Status.BAD_REQUEST, "Account is already verified.");
        }
        final String subject = this.oidcService.authenticate(verification);
        try {
            this.verificationService.createFenceIdRecord(subject);
        } catch (PersistenceException e) {
            if (e instanceof EntityExistsException ||
                Maple.toCausalChain(e).contains(ConstraintViolationException.class)) {
                Log.warnv("User {0} tried to verify with an ID that has already been used.", principal.getId());
                throw this.buildException(Response.Status.CONFLICT, "ID has already been used for a verification.");
            }
            throw e;
        }
        this.authenticationAwareService.verify(principal);
        FencePrincipal updatedPrincipal = new Principal(principal);
        updatedPrincipal.addRole(RoleType.HUMAN);
        updatedPrincipal.setToken(this.tokenService.buildToken(updatedPrincipal));

        return updatedPrincipal;
    }

    /**
     * Frees the ID that verified the account of a user.
     *
     * @param principal    Authenticated user.
     * @param verification Authorization code, PKCE code verifier, nonce and redirect URI. Ignored if the account is not
     *                     verified.
     */
    @Override
    @Transactional
    public void unverify(final FencePrincipal principal, final Verification verification) {
        if (principal.getRoleTypes().contains(RoleType.HUMAN)) {
            final String subject = this.oidcService.authenticate(verification);
            if (!this.verificationService.deleteFenceIdRecord(subject)) {
                Log.warnv("User {0} tried to free an ID that has not been used for a verification.", principal.getId());
                throw this.buildException(Response.Status.FORBIDDEN, "ID has not been used for a verification.");
            }
        }
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private WebApplicationException buildException(final Response.Status status, final String message) {
        return new WebApplicationException(
            message,
            Response.status(status)
                .type(MediaType.APPLICATION_JSON)
                .entity(new ApiResponse(message))
                .build()
        );
    }

    private void assertAuthenticationAwareness() {
        if (this.authenticationAwareServiceInstance.isUnsatisfied()) {
            throw new UnsupportedOperationException("Unsupported usage of token-only authentication service.");
        }
    }

    /**
     * Checks if the context provides an implementation of {@link AuthenticationAwareService} and sets it if
     * available.
     */
    @PostConstruct
    void init() {
        if (this.authenticationAwareServiceInstance.isAmbiguous()) {
            throw new IllegalStateException(
                "Found more than one implementation of " + AuthenticationAwareService.class.getName()
            );

        } else if (this.authenticationAwareServiceInstance.isResolvable()) {
            this.authenticationAwareService = this.authenticationAwareServiceInstance.get();
            Log.debugv(
                "Constructed {0} with {1}",
                this.getClass().getSimpleName(),
                this.authenticationAwareService.getClass().getName()
            );
        } else {
            Log.debugv("Constructed token-only {0}", this.getClass().getSimpleName());
        }
    }
}
