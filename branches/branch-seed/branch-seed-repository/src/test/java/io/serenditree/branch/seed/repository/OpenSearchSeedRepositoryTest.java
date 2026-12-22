package io.serenditree.branch.seed.repository;

import io.serenditree.branch.seed.model.entities.Nutrition;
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
import org.opensearch.client.opensearch._types.Result;
import org.opensearch.client.opensearch.core.DeleteByQueryRequest;
import org.opensearch.client.opensearch.core.DeleteByQueryResponse;
import org.opensearch.client.opensearch.core.UpdateRequest;
import org.opensearch.client.opensearch.core.UpdateResponse;
import org.opensearch.client.opensearch.indices.OpenSearchIndicesClient;
import org.opensearch.client.opensearch.indices.RefreshRequest;

import java.io.IOException;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith({MockitoExtension.class, LogLevelExtension.class})
@SuppressWarnings("unchecked")
class OpenSearchSeedRepositoryTest {

    static {
        // Read when OpenSearchAbstractSeedRepository is initialized.
        System.setProperty("serenditree.seed.retention", "21");
    }

    private static final Long USER_ID = 42L;
    private static final String SEED_ID = "seed-id";

    @Mock
    OpenSearchClient client;
    @Mock
    OpenSearchIndicesClient indicesClient;
    @Captor
    ArgumentCaptor<DeleteByQueryRequest> deleteRequests;
    @Captor
    ArgumentCaptor<UpdateRequest<Void, ?>> updateRequests;

    OpenSearchSeedRepository repository;

    @BeforeEach
    void setUp() throws IOException {
        // The builder variants are final and delegate to the request variants, which are stubbed in the tests.
        // They are lenient because each test uses only some of them.
        lenient().when(this.client.indices()).thenReturn(this.indicesClient);
        lenient().when(this.indicesClient.refresh(any(Function.class))).thenCallRealMethod();
        lenient().when(this.client.deleteByQuery(any(Function.class))).thenCallRealMethod();
        lenient().when(this.client.update(any(Function.class), eq(Void.class))).thenCallRealMethod();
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
    // WATER
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void waterTest() throws IOException {
        final UpdateResponse<Void> response = mock(UpdateResponse.class);
        when(this.client.update(any(UpdateRequest.class), eq(Void.class))).thenReturn(response);

        final Nutrition nutrition = this.repository.water(SEED_ID);
        assertEquals(1, nutrition.getValue());
        // The returned entry is the one sent, so that it can be removed again.
        assertSame(nutrition, this.captureUpdate().script().inline().params().get("nutrition").to(Nutrition.class));
    }

    @Test
    void removeWaterTest() throws IOException {
        final Nutrition nutrition = new Nutrition(-1);
        final UpdateResponse<Void> response = this.buildResponse(Result.Updated);
        when(this.client.update(any(UpdateRequest.class), eq(Void.class))).thenReturn(response);

        assertTrue(this.repository.removeNutrition(SEED_ID, nutrition));
        final UpdateRequest<Void, ?> request = this.captureUpdate();
        assertEquals("seed", request.index());
        assertEquals(SEED_ID, request.id());
        assertTrue(request.script().inline().source().contains("ctx._source[params.field]"));
        assertEquals("water", request.script().inline().params().get("field").to(String.class));
        assertSame(nutrition, request.script().inline().params().get("nutrition").to(Nutrition.class));
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void removeWaterNoMatchTest() throws IOException {
        // The script found no matching entry and left the document as it was.
        final UpdateResponse<Void> response = this.buildResponse(Result.NoOp);
        when(this.client.update(any(UpdateRequest.class), eq(Void.class))).thenReturn(response);

        assertFalse(this.repository.removeNutrition(SEED_ID, new Nutrition(1)));
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // UTIL
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private UpdateResponse<Void> buildResponse(final Result result) {
        final UpdateResponse<Void> response = mock(UpdateResponse.class);
        when(response.result()).thenReturn(result);

        return response;
    }

    private UpdateRequest<Void, ?> captureUpdate() throws IOException {
        verify(this.client).update(this.updateRequests.capture(), eq(Void.class));

        return this.updateRequests.getValue();
    }

    private DeleteByQueryResponse buildResponse(final Long deleted, final Long conflicts) {
        final DeleteByQueryResponse response = mock(DeleteByQueryResponse.class);
        when(response.deleted()).thenReturn(deleted);
        when(response.versionConflicts()).thenReturn(conflicts);

        return response;
    }

}
