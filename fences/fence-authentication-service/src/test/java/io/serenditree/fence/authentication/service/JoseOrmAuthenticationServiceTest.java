package io.serenditree.fence.authentication.service;

import io.serenditree.fence.authentication.service.api.*;
import io.serenditree.fence.authorization.repository.api.AuthorizationRepository;
import io.serenditree.fence.model.Principal;
import io.serenditree.fence.model.Verification;
import io.serenditree.fence.model.api.FencePrincipal;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.test.extension.LogLevel;
import io.serenditree.root.test.extension.LogLevelExtension;
import io.serenditree.root.test.extension.LogLevels;
import jakarta.enterprise.inject.Instance;
import jakarta.persistence.NoResultException;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith({MockitoExtension.class, LogLevelExtension.class})
class JoseOrmAuthenticationServiceTest {

    private static final String SUBJECT = "atsubject";

    @Mock
    TokenService tokenService;

    @Mock
    OidcService oidcService;

    @Mock
    PasswordService passwordService;

    @Mock
    VerificationService verificationService;

    @Mock
    AuthorizationRepository authorizationRepository;

    @Mock
    Instance<AuthenticationAwareService> authenticationAwareServiceInstance;

    @Mock
    AuthenticationAwareService authenticationAwareService;

    JoseOrmAuthenticationService authenticationService;

    FencePrincipal principal;

    Verification verification;

    @BeforeEach
    void setUp() {
        when(this.authenticationAwareServiceInstance.isResolvable()).thenReturn(true);
        when(this.authenticationAwareServiceInstance.get()).thenReturn(this.authenticationAwareService);

        this.authenticationService = new JoseOrmAuthenticationService(
            this.tokenService,
            this.oidcService,
            this.passwordService,
            this.verificationService,
            this.authorizationRepository,
            this.authenticationAwareServiceInstance
        );
        this.authenticationService.init();

        this.principal = new Principal(1L, "test", null, "session-token", null);
        this.principal.addRole(RoleType.USER);
        this.verification = new Verification("at", "code", "verifier", "https://serenditree.io/user/settings", "nonce");
    }

    @Test
    void authenticateSystemTest() {
        final FencePrincipal client = new Principal(null, null, null, "system-token", null);
        final FencePrincipal service = new Principal(0L, "branch-seed", null, null, null);
        when(this.tokenService.authenticateSystem("system-token")).thenReturn(service);

        assertSame(service, this.authenticationService.authenticateSystem(client));
        verify(this.tokenService, never()).authenticate(any());
    }

    @Test
    void verifyTest() {
        when(this.oidcService.authenticate(this.verification)).thenReturn(SUBJECT);
        when(this.tokenService.buildToken(any())).thenReturn("verified-session-token");

        FencePrincipal verified = this.authenticationService.verify(this.principal, this.verification);

        verify(this.verificationService).createFenceIdRecord(SUBJECT);
        verify(this.authenticationAwareService).verify(this.principal);
        assertTrue(verified.getRoleTypes().contains(RoleType.HUMAN));
        assertEquals("verified-session-token", verified.getToken());
    }

    @Test
    void verifyRejectedTest() {
        // The provider rejected the code or the ID token is invalid.
        when(this.oidcService.authenticate(this.verification)).thenThrow(new ForbiddenException());

        assertThrows(
            ForbiddenException.class,
            () -> this.authenticationService.verify(this.principal, this.verification)
        );
        verifyNoInteractions(this.verificationService, this.authenticationAwareService);
    }

    @Test
    void verifyAlreadyVerifiedTest() {
        // No ID is used up for an account that is already verified.
        this.principal.addRole(RoleType.HUMAN);

        this.assertStatus(Response.Status.BAD_REQUEST);
        verifyNoInteractions(this.oidcService, this.verificationService, this.authenticationAwareService);
    }

    @Test
    @LogLevel(LogLevels.SEVERE)
    void verifyUsedIdTest() {
        when(this.oidcService.authenticate(this.verification)).thenReturn(SUBJECT);
        doThrow(new ConstraintViolationException("Duplicate subject", new SQLException("Duplicate", "23505"), "pk"))
            .when(this.verificationService)
            .createFenceIdRecord(SUBJECT);

        this.assertStatus(Response.Status.CONFLICT);
        verifyNoInteractions(this.authenticationAwareService);
    }

    @Test
    void unverifyTest() {
        this.principal.addRole(RoleType.HUMAN);
        when(this.oidcService.authenticate(this.verification)).thenReturn(SUBJECT);
        when(this.verificationService.deleteFenceIdRecord(SUBJECT)).thenReturn(true);

        this.authenticationService.unverify(this.principal, this.verification);

        verify(this.verificationService).deleteFenceIdRecord(SUBJECT);
    }

    @Test
    void unverifyUnverifiedTest() {
        // Accounts that are not verified are deleted without an ID.
        this.authenticationService.unverify(this.principal, null);

        verifyNoInteractions(this.oidcService, this.verificationService);
    }

    @Test
    @LogLevel(LogLevels.SEVERE)
    void unverifyRejectedTest() {
        this.principal.addRole(RoleType.HUMAN);
        when(this.oidcService.authenticate(null)).thenThrow(new BadRequestException());

        assertThrows(BadRequestException.class, () -> this.authenticationService.unverify(this.principal, null));
        verifyNoInteractions(this.verificationService);
    }

    @Test
    @LogLevel(LogLevels.SEVERE)
    void unverifyUnusedIdTest() {
        // An ID that has not verified any account, eg of another country.
        this.principal.addRole(RoleType.HUMAN);
        when(this.oidcService.authenticate(this.verification)).thenReturn(SUBJECT);
        when(this.verificationService.deleteFenceIdRecord(SUBJECT)).thenReturn(false);

        WebApplicationException e = assertThrows(
            WebApplicationException.class,
            () -> this.authenticationService.unverify(this.principal, this.verification)
        );
        assertEquals(Response.Status.FORBIDDEN.getStatusCode(), e.getResponse().getStatus());
    }

    @Test
    void signInTest() {
        when(this.authenticationAwareService.retrievePrincipalByUsername("test")).thenReturn(this.storedUser());
        when(this.passwordService.verify("stored-hash", "password")).thenReturn(true);
        when(this.tokenService.buildToken(any())).thenReturn("session-token");

        FencePrincipal signedIn = this.authenticationService.signIn(this.clientUser("password"));

        assertEquals(1L, signedIn.getId());
        assertEquals("session-token", signedIn.getToken());
    }

    @Test
    @LogLevel(LogLevels.SEVERE)
    void signInWrongPasswordTest() {
        when(this.authenticationAwareService.retrievePrincipalByUsername("test")).thenReturn(this.storedUser());
        when(this.passwordService.verify("stored-hash", "wrong")).thenReturn(false);

        assertNull(this.authenticationService.signIn(this.clientUser("wrong")));
        verifyNoInteractions(this.tokenService);
    }

    @Test
    void signInUnknownUsernameTest() {
        when(this.authenticationAwareService.retrievePrincipalByUsername("test")).thenThrow(new NoResultException());

        assertThrows(NoResultException.class, () -> this.authenticationService.signIn(this.clientUser("password")));
        verifyNoInteractions(this.passwordService, this.tokenService);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private FencePrincipal storedUser() {
        return new Principal(1L, "test", "stored-hash", null, null);
    }

    private FencePrincipal clientUser(final String password) {
        return new Principal(null, "test", password, null, null);
    }

    private void assertStatus(final Response.Status status) {
        WebApplicationException e = assertThrows(
            WebApplicationException.class,
            () -> this.authenticationService.verify(this.principal, this.verification)
        );
        assertEquals(status.getStatusCode(), e.getResponse().getStatus());
        assertNotNull(e.getResponse().getEntity());
    }
}
