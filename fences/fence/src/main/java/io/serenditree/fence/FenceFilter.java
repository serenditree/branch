package io.serenditree.fence;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.Tracer;
import io.quarkus.logging.Log;
import io.serenditree.fence.annotation.*;
import io.serenditree.fence.authentication.service.api.AuthenticationService;
import io.serenditree.fence.authorization.service.api.AuthorizationService;
import io.serenditree.fence.model.FenceHeaders;
import io.serenditree.fence.model.Principal;
import io.serenditree.fence.model.api.FencePrincipal;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.rest.exception.PersistenceExceptionMapper;
import io.serenditree.root.rest.transfer.ApiResponse;
import io.serenditree.root.util.maple.Maple;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import jakarta.persistence.NoResultException;
import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.microprofile.config.ConfigProvider;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Custom {@link ContainerRequestFilter} that handles authentication and authorization before a request reaches the
 * requested resource method. Security information is added to the {@link io.serenditree.fence.model.FenceContext}.
 */
@jakarta.ws.rs.ext.Provider
@Priority(Priorities.AUTHENTICATION)
public class FenceFilter implements ContainerRequestFilter {

    private static final String FENCE_TRACER_FILTER = FenceFilter.class.getSimpleName() + ".filter";

    private static final String UNHANDLED_ERROR = ConfigProvider
        .getConfig()
        .getValue("serenditree.fence.error", String.class);

    /**
     * Name of {@link AbstractFenceEndpoint#retrieveAuthInformation}, which this filter answers itself.
     */
    private static final String AUTH_INFORMATION = "retrieveAuthInformation";

    private final Provider<AuthenticationService> authenticationService;
    private final Provider<AuthorizationService> authorizationService;
    private final Provider<Event<io.serenditree.fence.model.FenceContext>> authenticationEvent;
    private final Provider<Tracer> fenceTracer;
    private final ResourceInfo resourceInfo;

    @Inject
    public FenceFilter(
        Provider<AuthenticationService> authenticationService,
        Provider<AuthorizationService> authorizationService,
        Provider<Tracer> fenceTracer,
        @FenceContext Provider<Event<io.serenditree.fence.model.FenceContext>> authenticationEvent,
        @Context ResourceInfo resourceInfo
    ) {
        this.authenticationService = authenticationService;
        this.authorizationService = authorizationService;
        this.fenceTracer = fenceTracer;
        this.authenticationEvent = authenticationEvent;
        this.resourceInfo = resourceInfo;
    }

    /**
     * Collects request information and dispatches to auth-methods when preconditions are met. If a resource method
     * does not contain any authorization information, i.e. an annotation of type {@link Fenced} or {@link Open} on the
     * method or {@link Fenced} on its resource class, the request is aborted.
     *
     * @param containerRequestContext {@link ContainerRequestContext}
     */
    @Override
    public void filter(final ContainerRequestContext containerRequestContext) {
        final Span fenceSpan = this.fenceTracer.get().spanBuilder(FENCE_TRACER_FILTER)
            .setParent(io.opentelemetry.context.Context.current().with(Span.current()))
            .setSpanKind(SpanKind.INTERNAL)
            .startSpan();

        try {
            final String request = "Request [" + containerRequestContext.getUriInfo().getPath() + "]";
            // Assure that authorization is defined and that the client is authorized to request the
            // target resource!
            final Fenced fenced = this.resolveFenced();
            if (fenced != null) {
                Log.debugv("{0} needs authorization or is for authentication purposes.", request);
                this.applyAuthenticationAndAuthorization(containerRequestContext, fenced);
            } else if (!this.resourceInfo.getResourceMethod().isAnnotationPresent(Open.class)) {
                // To avoid unintentional access, (new) resources without auth-annotations are blocked per default.
                Log.errorv("{0} has no authorization information.", request);
                this.abortWith(
                    containerRequestContext,
                    Response.Status.FORBIDDEN,
                    request + " is not yet available."
                );
            }
        } catch (WebApplicationException e) {
            throw e;
        } catch (Exception e) {
            Log.error(UNHANDLED_ERROR, e);
            this.abortWith(
                containerRequestContext,
                Response.Status.INTERNAL_SERVER_ERROR,
                UNHANDLED_ERROR
            );
        } finally {
            fenceSpan.end();
        }
    }

    /**
     * Dispatches to sign up/in methods or methods for authentication and authorization.
     *
     * @param containerRequestContext {@link ContainerRequestContext}
     * @param fenced                  Authorization of the matched method.
     */
    private void applyAuthenticationAndAuthorization(
        final ContainerRequestContext containerRequestContext,
        final Fenced fenced
    ) {

        final Method method = this.resourceInfo.getResourceMethod();
        FencePrincipal notAuthenticatedUser = this.createPrincipal(containerRequestContext);

        if (method.isAnnotationPresent(SignUp.class)) {
            // SIGN UP
            Log.debug("Sign up initiated...");
            this.signUp(containerRequestContext, notAuthenticatedUser);
        } else if (method.isAnnotationPresent(SignIn.class)) {
            // SIGN IN
            Log.debug("Sign in initiated...");
            this.signIn(containerRequestContext, notAuthenticatedUser);
        } else if (StringUtils.isNotBlank(notAuthenticatedUser.getToken())) {
            // AUTHENTICATION
            // User is already signed in and should have a valid token.
            Log.debug("Authentication initiated...");
            // Token verification and recreation of the user with verified information only.
            final FencePrincipal authenticatedUser = FenceFilter.isSystemRequest(fenced)
                ? this.authenticationService.get().authenticateSystem(notAuthenticatedUser)
                : this.authenticationService.get().authenticate(notAuthenticatedUser);

            if (authenticatedUser != null) {
                // AUTHORIZATION
                Log.debugv("Authenticated user: {0}", authenticatedUser);
                Log.debug("Authorization initiated...");
                // Only for requests that reach their resource method.
                if (this.applyAuthorization(containerRequestContext, authenticatedUser, fenced)) {
                    this.authenticationEvent
                        .get()
                        .fire(new io.serenditree.fence.model.FenceContext(authenticatedUser, true));
                }
            } else {
                this.abortWith(
                    containerRequestContext,
                    Response.Status.UNAUTHORIZED,
                    "Authentication failed."
                );
            }
        } else {
            Log.warnv(
                "Unauthenticated user tried to access matched resource [{0}::{1}].",
                method.getDeclaringClass().getSimpleName(),
                method.getName()
            );

            // With the challenge, leaf signs out once the browser has dropped an expired session cookie.
            containerRequestContext.abortWith(
                Response.status(Response.Status.UNAUTHORIZED)
                    .header(
                        HttpHeaders.WWW_AUTHENTICATE,
                        io.serenditree.fence.model.FenceContext.AUTHENTICATION_CHALLENGE
                    )
                    .entity(new ApiResponse("Authentication required."))
                    .build()
            );
        }
    }

    /**
     * Checks if an already authenticated user is authorized for the requested resource. Responsibility is delegated
     * to an implementation of {@link AuthorizationService} and if the authorization fails the request is aborted.
     *
     * @param containerRequestContext {@link ContainerRequestContext}
     * @param authenticatedUser       Authenticated user.
     * @param fenced                  Authorization of the matched method.
     * @return True if the request may reach its resource method.
     */
    private boolean applyAuthorization(
        final ContainerRequestContext containerRequestContext,
        final FencePrincipal authenticatedUser,
        final Fenced fenced
    ) {
        boolean authorized = false;

        if (this.isAuthInformationRequest()) {
            if (this.authorizationService.get().isAuthorized(authenticatedUser, containerRequestContext.getUriInfo())) {
                this.abortWith(
                    containerRequestContext,
                    Response.Status.OK,
                    "User is authorized to request the desired resource."
                );
            } else {
                this.abortWith(
                    containerRequestContext,
                    Response.Status.FORBIDDEN,
                    "User is not authorized to request the desired resource."
                );
            }
        } else {
            authorized = this.authorizationService.get().isAuthorized(
                authenticatedUser,
                fenced,
                this.resourceInfo.getResourceMethod(),
                containerRequestContext.getUriInfo(),
                containerRequestContext
            );
            if (authorized) {
                // Authorization ok
                Log.debugv(
                    "Authenticated user is authorized for matched resource [{0}::{1}].",
                    this.resourceInfo.getResourceClass().getSimpleName(),
                    this.resourceInfo.getResourceMethod().getName()
                );
            } else {
                // Authorization failed
                Log.warnv(
                    "Authenticated user is not authorized for matched resource [{0}::{1}]",
                    this.resourceInfo.getResourceClass().getSimpleName(),
                    this.resourceInfo.getResourceMethod().getName()
                );
                this.abortWith(
                    containerRequestContext,
                    Response.Status.FORBIDDEN,
                    "User is not authorized to request the desired resource."
                );
            }
        }

        return authorized;
    }

    /**
     * Resolves the authorization of the matched method: its own {@link Fenced}, or else, unless the method is
     * {@link Open}, that of its resource class. A class-level {@link Fenced} therefore also covers methods added later
     * without annotations.
     *
     * @return {@link Fenced}, or null for methods that are open or have no authorization information.
     */
    private Fenced resolveFenced() {
        final Method method = this.resourceInfo.getResourceMethod();
        Fenced fenced = method.getAnnotation(Fenced.class);
        if (fenced == null && !method.isAnnotationPresent(Open.class)) {
            fenced = this.resourceInfo.getResourceClass().getAnnotation(Fenced.class);
        }

        return fenced;
    }

    /**
     * Checks if the matched method is meant for other services, i.e. allows the role SYSTEM. Such methods take system
     * tokens only, and all others session tokens only: roles are hierarchical, so a system token would pass every
     * user endpoint.
     *
     * @param fenced Authorization of the matched method.
     * @return True for requests from other services.
     */
    private static boolean isSystemRequest(final Fenced fenced) {
        return Arrays
            .asList(fenced.rolesAllowed())
            .contains(RoleType.SYSTEM);
    }

    /**
     * Checks if the matched method is {@link AbstractFenceEndpoint#retrieveAuthInformation}.
     * The request path is not used: it is decoded, so it may contain /auth/ elsewhere, e.g. in an encoded ID.
     *
     * @return True for requests about fence records.
     */
    private boolean isAuthInformationRequest() {
        final Method method = this.resourceInfo.getResourceMethod();

        return AbstractFenceEndpoint.class.equals(method.getDeclaringClass()) &&
               AUTH_INFORMATION.equals(method.getName());
    }

    /**
     * Uses an implementation {@link AuthenticationService} for the registration of new users and adds the created
     * {@link FencePrincipal} to the {@link io.serenditree.fence.model.FenceContext}.
     *
     * @param containerRequestContext {@link ContainerRequestContext}
     * @param clientUser              {@link FencePrincipal} holding basic auth-relevant information.
     */
    private void signUp(
        final ContainerRequestContext containerRequestContext,
        final FencePrincipal clientUser
    ) {
        try {
            FencePrincipal persistenceUser = this.authenticationService.get().signUp(clientUser);
            this.authenticationEvent.get().fire(new io.serenditree.fence.model.FenceContext(persistenceUser, true));
        } catch (Exception e) {
            final Throwable rootCause = Maple.toRootCause(e);
            // The violation may surface on commit, wrapped in an exception that is not a PersistenceException.
            if (PersistenceExceptionMapper.isUniqueViolation(e)) {
                this.abortWith(
                    containerRequestContext,
                    Response.Status.CONFLICT,
                    "Username or email already exists."
                );
            } else if (rootCause instanceof ConstraintViolationException violations) {
                this.abortWith(
                    containerRequestContext,
                    Response.Status.BAD_REQUEST,
                    FenceFilter.toMessage(violations)
                );
            } else if (rootCause instanceof BadRequestException) {
                this.abortWith(
                    containerRequestContext,
                    Response.Status.BAD_REQUEST,
                    rootCause.getMessage()
                );
            } else {
                // Not passed on: database messages may contain the failing row, including the password hash.
                Log.error("Sign-up failed.", e);
                this.abortWith(
                    containerRequestContext,
                    Response.Status.INTERNAL_SERVER_ERROR,
                    "Sign-up failed."
                );
            }
        }
    }

    /**
     * Uses an implementation {@link AuthenticationService} to check the authenticity of clients and adds a verified
     * {@link FencePrincipal} with security token to the {@link io.serenditree.fence.model.FenceContext}. Identity is
     * checked by means of username
     * and password.
     *
     * @param containerRequestContext {@link ContainerRequestContext}
     * @param clientUser              {@link FencePrincipal} holding basic auth-relevant information.
     */
    private void signIn(
        final ContainerRequestContext containerRequestContext,
        final FencePrincipal clientUser
    ) {
        if (StringUtils.isBlank(clientUser.getUsername()) || StringUtils.isBlank(clientUser.getPassword())) {
            this.abortWith(
                containerRequestContext,
                Response.Status.BAD_REQUEST,
                "Username and password are required."
            );
        } else {
            // No WWW-Authenticate header on the 401s: leaf signs out on a 401 with one.
            try {
                final FencePrincipal persistenceUser = this.authenticationService.get().signIn(clientUser);
                if (persistenceUser != null) {
                    this.authenticationEvent
                        .get()
                        .fire(new io.serenditree.fence.model.FenceContext(persistenceUser, true));
                } else {
                    this.abortWith(containerRequestContext, Response.Status.UNAUTHORIZED, "Wrong password.");
                }
            } catch (NoResultException e) {
                Log.warn("Sign-in failed: Unknown username.");
                this.abortWith(containerRequestContext, Response.Status.UNAUTHORIZED, "Unknown username.");
            }
        }
    }

    private FencePrincipal createPrincipal(final ContainerRequestContext containerRequestContext) {
        this.assertHeaders(containerRequestContext);

        Long id = null;
        String idHeader = containerRequestContext.getHeaderString(FenceHeaders.ID);

        if (StringUtils.isNotBlank(idHeader)) {
            id = Long.parseLong(idHeader);
        }

        return new Principal(
            id,
            containerRequestContext.getHeaderString(FenceHeaders.USERNAME),
            containerRequestContext.getHeaderString(FenceHeaders.PASSWORD),
            this.readToken(containerRequestContext),
            containerRequestContext.getHeaderString(FenceHeaders.EMAIL)
        );
    }

    /**
     * Reads the token from the Authorization header, which services and other clients without cookies send, or else
     * from the session cookie of browsers. The cookie counts only together with {@link FenceHeaders#REQUESTED_WITH}:
     * a custom header needs a CORS preflight, so other sites cannot send it along with the cookie.
     *
     * @param containerRequestContext {@link ContainerRequestContext}
     * @return Token, or null if there is none.
     */
    private String readToken(final ContainerRequestContext containerRequestContext) {
        String token = containerRequestContext.getHeaderString(HttpHeaders.AUTHORIZATION);
        final Cookie cookie = containerRequestContext.getCookies().get(FenceHeaders.SESSION_COOKIE);

        if (StringUtils.isBlank(token) && cookie != null) {
            if (containerRequestContext.getHeaderString(FenceHeaders.REQUESTED_WITH) != null) {
                token = cookie.getValue();
            } else {
                Log.warnv("Session cookie without header {0} ignored.", FenceHeaders.REQUESTED_WITH);
            }
        }

        return token;
    }

    private void assertHeaders(final ContainerRequestContext containerRequestContext) {
        containerRequestContext.getHeaders().forEach((key, value) -> {
            if (value.size() > 1) {
                Log.warnv("Multiple entries for header '{0}'", key);
                if (key.startsWith(FenceHeaders.PREFIX) || key.equals(HttpHeaders.AUTHORIZATION)) {
                    this.abortWith(
                        containerRequestContext,
                        Response.Status.BAD_REQUEST,
                        "Duplicated authorization headers found."
                    );
                }
            }
        });
    }

    /**
     * Lists the violated constraints without the class names Hibernate puts in the exception's message.
     *
     * @param exception Failed bean validation.
     * @return E.g. {@code username: size must be between 2 and 20}.
     */
    private static String toMessage(final ConstraintViolationException exception) {

        return exception.getConstraintViolations()
            .stream()
            .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
            .sorted()
            .collect(Collectors.joining("; "));
    }

    private void abortWith(
        final ContainerRequestContext containerRequestContext,
        final Response.Status status,
        final String message
    ) {
        containerRequestContext.abortWith(
            Response.status(status)
                .entity(new ApiResponse(message))
                .build()
        );
    }
}
