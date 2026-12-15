package io.serenditree.branch.seed.repository;

import io.serenditree.root.test.extension.LogLevel;
import io.serenditree.root.test.extension.LogLevelExtension;
import io.serenditree.root.test.extension.LogLevels;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.Conflicts;
import org.opensearch.client.opensearch.core.DeleteByQueryRequest;
import org.opensearch.client.opensearch.core.DeleteByQueryResponse;
import org.opensearch.client.opensearch.indices.OpenSearchIndicesClient;
import org.opensearch.client.opensearch.indices.RefreshRequest;

import java.io.IOException;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith({MockitoExtension.class, LogLevelExtension.class})
class OpenSearchSeedRepositoryTest {

    static {
        // Read when OpenSearchAbstractSeedRepository is initialized.
        System.setProperty("serenditree.seed.retention", "21");
    }

    private static final Long USER_ID = 42L;

    @Mock
    OpenSearchClient client;
    @Mock
    OpenSearchIndicesClient indicesClient;
    @Captor
    ArgumentCaptor<DeleteByQueryRequest> deleteRequests;

    OpenSearchSeedRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws IOException {
        // The builder variants are final and delegate to the request variants, which are stubbed in the tests.
        when(this.client.indices()).thenReturn(this.indicesClient);
        when(this.indicesClient.refresh(any(Function.class))).thenCallRealMethod();
        when(this.client.deleteByQuery(any(Function.class))).thenCallRealMethod();
        this.repository = new OpenSearchSeedRepository();
        this.repository.setClient(this.client);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // DELETE BY USER
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void deleteByUserTest() throws IOException {
        final DeleteByQueryResponse response = this.buildResponse(5L, 0L);
        when(this.client.deleteByQuery(any(DeleteByQueryRequest.class))).thenReturn(response);

        assertEquals(5L, this.repository.deleteByUser(USER_ID));
        verify(this.client).deleteByQuery(this.deleteRequests.capture());
        final DeleteByQueryRequest request = this.deleteRequests.getValue();
        assertEquals(List.of("seed"), request.index());
        assertEquals(Conflicts.Proceed, request.conflicts());
    }

    @Test
    void deleteByUserConflictTest() throws IOException {
        // A document was updated between search and deletion: it remains, so the query is repeated.
        final DeleteByQueryResponse first = this.buildResponse(1L, 1L);
        final DeleteByQueryResponse second = this.buildResponse(1L, 0L);
        when(this.client.deleteByQuery(any(DeleteByQueryRequest.class))).thenReturn(first, second);

        assertEquals(2L, this.repository.deleteByUser(USER_ID));
        // The search behind each query sees the state after the previous one.
        final InOrder order = inOrder(this.indicesClient, this.client);
        for (int i = 0; i < 2; i++) {
            order.verify(this.indicesClient).refresh(any(RefreshRequest.class));
            order.verify(this.client).deleteByQuery(any(DeleteByQueryRequest.class));
        }
        verify(this.client, times(2)).deleteByQuery(this.deleteRequests.capture());
        this.deleteRequests.getAllValues().forEach(request -> assertEquals(Conflicts.Proceed, request.conflicts()));
    }

    @Test
    @LogLevel(LogLevels.SEVERE)
    void deleteByUserPersistentConflictTest() throws IOException {
        final DeleteByQueryResponse response = this.buildResponse(0L, 1L);
        when(this.client.deleteByQuery(any(DeleteByQueryRequest.class))).thenReturn(response);

        // Gives up after three attempts instead of failing: a failed message would stop the consumer.
        assertEquals(0L, this.repository.deleteByUser(USER_ID));
        verify(this.client, times(3)).deleteByQuery(any(DeleteByQueryRequest.class));
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // UTIL
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private DeleteByQueryResponse buildResponse(final Long deleted, final Long conflicts) {
        final DeleteByQueryResponse response = mock(DeleteByQueryResponse.class);
        when(response.deleted()).thenReturn(deleted);
        when(response.versionConflicts()).thenReturn(conflicts);

        return response;
    }

}
