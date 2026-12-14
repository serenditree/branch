package io.serenditree.fence.authorization.service;

import io.serenditree.fence.annotation.Fenced;
import io.serenditree.fence.authorization.repository.api.AuthorizationRepository;
import io.serenditree.fence.authorization.service.api.AuthorizationService;
import io.serenditree.fence.model.FenceRecord;
import io.serenditree.fence.model.api.FencePrincipal;
import io.serenditree.fence.model.enums.FenceActionType;
import io.serenditree.fence.model.enums.RoleType;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class})
class OrmAuthorizationServiceTest {

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // BEFORE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Mock
    FencePrincipal authenticatedUser;

    @Mock
    Fenced fenced;

    @Mock
    UriInfo uriInfo;

    @Mock
    ContainerRequestContext containerRequestContext;

    @Mock
    MultivaluedMap<String, String> parameters;

    @Mock
    FenceRecord fenceRecord;

    @Mock
    AuthorizationRepository authorizationRepository;

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // TESTS
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Authorized because in role and the requirement that a valid {@link FenceRecord} is present is met.
     */
    @Test
    void isAuthorizedActionBasedRecordRequiredInRoleTest() {
        when(this.authenticatedUser.isInRole(any())).thenReturn(true);

        when(this.fenced.actionBased()).thenReturn(true);
        when(this.fenced.recordType()).thenReturn(FenceActionType.CRUD);
        when(this.fenced.recordRequired()).thenReturn(true);
        when(this.fenced.rolesAllowed()).thenReturn(new RoleType[]{RoleType.USER});

        when(this.parameters.getFirst("id")).thenReturn("1");
        when(this.uriInfo.getPathParameters(anyBoolean())).thenReturn(this.parameters);


        List<FenceRecord> records = Collections.singletonList(this.fenceRecord);
        when(this.authorizationRepository.retrieveFenceRecords(anyString(), anyString(), anyString()))
            .thenReturn(records);

        AuthorizationService authorizationService = new OrmAuthorizationService();
        authorizationService.setAuthorizationRepository(this.authorizationRepository);

        boolean authorized = authorizationService.isAuthorized(
            this.authenticatedUser,
            this.fenced,
            this.getClass().getMethods()[0],
            this.uriInfo,
            this.containerRequestContext
        );

        assertTrue(authorized);
    }

    /**
     * Authorized because in role and the requirement that no {@link FenceRecord} is present is met.
     */
    @Test
    void isAuthorizedActionBasedNoRecordRequiredInRoleTest() {
        when(this.authenticatedUser.isInRole(any())).thenReturn(true);

        when(this.fenced.actionBased()).thenReturn(true);
        when(this.fenced.recordType()).thenReturn(FenceActionType.METHOD);
        when(this.fenced.recordRequired()).thenReturn(false);
        when(this.fenced.rolesAllowed()).thenReturn(new RoleType[]{RoleType.USER});

        when(this.parameters.getFirst("id")).thenReturn("1");
        when(this.uriInfo.getPathParameters(anyBoolean())).thenReturn(this.parameters);

        when(this.authorizationRepository.retrieveFenceRecords(anyString(), anyString(), anyString()))
            .thenReturn(Collections.emptyList());

        AuthorizationService authorizationService = new OrmAuthorizationService();
        authorizationService.setAuthorizationRepository(this.authorizationRepository);

        boolean authorized = authorizationService.isAuthorized(
            this.authenticatedUser,
            this.fenced,
            this.getClass().getMethods()[0],
            this.uriInfo,
            this.containerRequestContext
        );

        assertTrue(authorized);
    }

    /**
     * The principal is the target: its own records are checked, and the path needs no ID.
     */
    @Test
    void isAuthorizedActionBasedPrincipalTargetTest() throws NoSuchMethodException {
        when(this.authenticatedUser.isInRole(any())).thenReturn(true);
        when(this.authenticatedUser.getId()).thenReturn(42L);

        when(this.fenced.actionBased()).thenReturn(true);
        when(this.fenced.targetPrincipal()).thenReturn(true);
        when(this.fenced.recordType()).thenReturn(FenceActionType.METHOD);
        when(this.fenced.recordRequired()).thenReturn(false);
        when(this.fenced.rolesAllowed()).thenReturn(new RoleType[]{RoleType.USER});

        when(this.uriInfo.getPathParameters(anyBoolean())).thenReturn(this.parameters);

        when(this.authorizationRepository.retrieveFenceRecords("42", "42", "export"))
            .thenReturn(Collections.emptyList());

        AuthorizationService authorizationService = new OrmAuthorizationService();
        authorizationService.setAuthorizationRepository(this.authorizationRepository);

        boolean authorized = authorizationService.isAuthorized(
            this.authenticatedUser,
            this.fenced,
            Resource.class.getMethod("export"),
            this.uriInfo,
            this.containerRequestContext
        );

        assertTrue(authorized);
    }

    /**
     * With the principal as target, an ID in the path is ambiguous and rejected.
     */
    @Test
    void isAuthorizedActionBasedPrincipalTargetWithPathIdTest() {
        when(this.authenticatedUser.isInRole(any())).thenReturn(true);

        when(this.fenced.actionBased()).thenReturn(true);
        when(this.fenced.targetPrincipal()).thenReturn(true);
        when(this.fenced.recordType()).thenReturn(FenceActionType.METHOD);
        when(this.fenced.rolesAllowed()).thenReturn(new RoleType[]{RoleType.USER});

        when(this.parameters.getFirst("id")).thenReturn("1");
        when(this.uriInfo.getPathParameters(anyBoolean())).thenReturn(this.parameters);

        AuthorizationService authorizationService = new OrmAuthorizationService();
        authorizationService.setAuthorizationRepository(this.authorizationRepository);

        assertThrows(
            SecurityException.class,
            () -> authorizationService.isAuthorized(
                this.authenticatedUser,
                this.fenced,
                this.getClass().getMethods()[0],
                this.uriInfo,
                this.containerRequestContext
            )
        );
        verifyNoInteractions(this.authorizationRepository);
    }

    /**
     * Without the principal as target, a path without ID is a misconfiguration and rejected.
     */
    @Test
    void isAuthorizedActionBasedWithoutPathIdTest() {
        when(this.authenticatedUser.isInRole(any())).thenReturn(true);

        when(this.fenced.actionBased()).thenReturn(true);
        when(this.fenced.recordType()).thenReturn(FenceActionType.CRUD);
        when(this.fenced.rolesAllowed()).thenReturn(new RoleType[]{RoleType.USER});

        when(this.uriInfo.getPathParameters(anyBoolean())).thenReturn(this.parameters);

        AuthorizationService authorizationService = new OrmAuthorizationService();
        authorizationService.setAuthorizationRepository(this.authorizationRepository);

        assertThrows(
            SecurityException.class,
            () -> authorizationService.isAuthorized(
                this.authenticatedUser,
                this.fenced,
                this.getClass().getMethods()[0],
                this.uriInfo,
                this.containerRequestContext
            )
        );
        verifyNoInteractions(this.authorizationRepository);
    }

    /**
     * Auth information is about the principal's own records only, whatever the request says.
     */
    @Test
    void isAuthorizedAuthInformationOfPrincipalTest() {
        when(this.authenticatedUser.getId()).thenReturn(42L);
        lenient().when(this.parameters.getFirst("userId")).thenReturn("7");
        when(this.parameters.getFirst("entityId")).thenReturn("seed");
        when(this.parameters.getFirst("action")).thenReturn("water");
        when(this.uriInfo.getPathParameters(anyBoolean())).thenReturn(this.parameters);

        when(this.authorizationRepository.retrieveFenceRecords("42", "seed", "water"))
            .thenReturn(Collections.emptyList());

        AuthorizationService authorizationService = new OrmAuthorizationService();
        authorizationService.setAuthorizationRepository(this.authorizationRepository);

        assertTrue(authorizationService.isAuthorized(this.authenticatedUser, this.uriInfo));
        verify(this.authorizationRepository).retrieveFenceRecords("42", "seed", "water");
        verifyNoMoreInteractions(this.authorizationRepository);
    }

    /**
     * Users are not authorized because they are not in the required role.
     */
    @Test
    void isNotAuthorizedNotInRoleTest() {
        when(this.authenticatedUser.isInRole(any())).thenReturn(false);

        when(this.fenced.rolesAllowed()).thenReturn(new RoleType[]{RoleType.USER});

        AuthorizationService authorizationService = new OrmAuthorizationService();
        authorizationService.setAuthorizationRepository(this.authorizationRepository);

        boolean authorized = authorizationService.isAuthorized(
            this.authenticatedUser,
            this.fenced,
            this.getClass().getMethods()[0],
            this.uriInfo,
            this.containerRequestContext
        );

        assertFalse(authorized);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // UTIL
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Records of type METHOD are named after the resource method.
     */
    static class Resource {
        public void export() {
            // Only its name is used.
        }
    }
}
