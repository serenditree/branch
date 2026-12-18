package io.serenditree.fence.interceptor;

import io.serenditree.fence.annotation.Cleanup;
import io.serenditree.fence.annotation.Fenced;
import io.serenditree.fence.authorization.repository.api.AuthorizationRepository;
import io.serenditree.fence.model.FenceRecord;
import io.serenditree.fence.model.api.FenceEntity;
import io.serenditree.fence.model.api.FencePrincipal;
import io.serenditree.root.util.oak.OakDate;
import jakarta.interceptor.InvocationContext;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class})
class FenceRecordInterceptorTest {

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // BEFORE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private static final FenceEntity<Long> ENTITY = () -> 7L;

    @Mock
    FencePrincipal principal;

    @Mock
    AuthorizationRepository authorizationRepository;

    @Mock
    InvocationContext invocationContext;

    @Mock
    Response response;

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // TESTS
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * A successful request creates a record named after the method, with the configured expiration.
     */
    @Test
    void createsRecordForSuccessfulRequestTest() throws Exception {
        when(this.principal.getId()).thenReturn(42L);
        when(this.response.getStatusInfo()).thenReturn(Response.Status.OK);
        when(this.response.getEntity()).thenReturn(ENTITY);

        assertSame(this.response, this.intercept("export"));

        final ArgumentCaptor<FenceRecord> captor = ArgumentCaptor.forClass(FenceRecord.class);
        verify(this.authorizationRepository).createFenceRecord(captor.capture());
        verifyNoMoreInteractions(this.authorizationRepository);

        final FenceRecord fenceRecord = captor.getValue();
        assertEquals("7", fenceRecord.getEntityId());
        assertEquals(42L, fenceRecord.getUserId());
        assertEquals("export", fenceRecord.getAction());
        assertTrue(fenceRecord.getExpiration().isAfter(OakDate.now().plusDays(6)));
        assertTrue(fenceRecord.getExpiration().isBefore(OakDate.now().plusDays(8)));
    }

    /**
     * A failed request without entity passes through: no record and no exception.
     */
    @Test
    void ignoresFailedRequestWithoutEntityTest() throws Exception {
        when(this.response.getStatusInfo()).thenReturn(Response.Status.NOT_FOUND);

        assertSame(this.response, this.intercept("export"));

        verifyNoInteractions(this.authorizationRepository);
    }

    /**
     * A failed deletion keeps the records of the entity.
     */
    @Test
    void ignoresFailedDeletionTest() throws Exception {
        when(this.response.getStatusInfo()).thenReturn(Response.Status.NOT_FOUND);
        lenient().when(this.response.getEntity()).thenReturn(ENTITY);

        assertSame(this.response, this.intercept("delete"));

        verifyNoInteractions(this.authorizationRepository);
    }

    /**
     * A successful deletion deletes the records of the entity, and with {@link Cleanup} those of the user as well.
     */
    @Test
    void deletesRecordsForSuccessfulDeletionTest() throws Exception {
        when(this.response.getStatusInfo()).thenReturn(Response.Status.OK);
        when(this.response.getEntity()).thenReturn(ENTITY);

        assertSame(this.response, this.intercept("delete"));

        verify(this.authorizationRepository).deleteFenceRecordsByEntity("7");
        verify(this.authorizationRepository).deleteFenceRecordsByUser("7");
        verifyNoMoreInteractions(this.authorizationRepository);
    }

    /**
     * A successful request without {@link FenceEntity} is a misconfiguration and rejected.
     */
    @Test
    void rejectsSuccessfulRequestWithoutFenceEntityTest() throws Exception {
        when(this.response.getStatusInfo()).thenReturn(Response.Status.OK);
        when(this.response.getEntity()).thenReturn("no fence entity");

        assertThrows(SecurityException.class, () -> this.intercept("export"));

        verifyNoInteractions(this.authorizationRepository);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // UTIL
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Intercepts the given method of {@link Resource}, which returns {@link #response}.
     *
     * @param method Name of the method.
     * @return Result of the interceptor.
     * @throws Exception Exception of the interceptor.
     */
    private Object intercept(final String method) throws Exception {
        when(this.invocationContext.getMethod()).thenReturn(Resource.class.getMethod(method));
        when(this.invocationContext.proceed()).thenReturn(this.response);

        return new FenceRecordInterceptor(this.principal, this.authorizationRepository)
            .aroundInvoke(this.invocationContext);
    }

    /**
     * Resource methods whose annotations configure the interceptor.
     */
    static class Resource {

        @GET
        @Fenced(
            createOrDeleteRecord = true,
            recordRequired = false,
            expirationTime = 1,
            expirationUnit = ChronoUnit.WEEKS
        )
        public void export() {
            // Only its annotations are used.
        }

        @DELETE
        @Fenced(createOrDeleteRecord = true)
        @Cleanup
        public void delete() {
            // Only its annotations are used.
        }
    }
}
