package io.serenditree.branch.seed.service;

import io.serenditree.branch.poll.model.entities.Poll;
import io.serenditree.branch.poll.service.api.PollServiceClient;
import io.serenditree.branch.seed.model.entities.Nutrition;
import io.serenditree.branch.seed.model.entities.Seed;
import io.serenditree.branch.seed.repository.api.SeedRepository;
import io.serenditree.branch.seed.service.api.GardenService;
import io.serenditree.root.data.geo.model.LonLat;
import io.serenditree.root.test.extension.LogLevel;
import io.serenditree.root.test.extension.LogLevelExtension;
import io.serenditree.root.test.extension.LogLevels;
import jakarta.enterprise.event.Event;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.InternalServerErrorException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.opensearch.client.opensearch._types.ErrorResponse;
import org.opensearch.client.opensearch._types.OpenSearchException;

import java.io.IOException;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@ExtendWith(LogLevelExtension.class)
class OpenSearchSeedServiceTest {

    private static final String SEED_ID = "seed";
    private static final String GARDEN_ID = "garden";
    private static final Nutrition WATER = new Nutrition(1);
    private static final Nutrition PRUNE = new Nutrition(-1);
    private static final Nutrition GARDEN_WATER = new Nutrition(1);
    private static final Nutrition GARDEN_PRUNE = new Nutrition(-1);

    @Mock
    SeedRepository seedRepository;
    @Mock
    GardenService gardenService;
    @Mock
    PollServiceClient pollServiceClient;
    @Mock
    Event<Seed> onCreation;
    @Mock
    Event<String> onDeletion;
    @Mock
    TransactionSynchronizationRegistry transactionRegistry;

    OpenSearchSeedService seedService;

    @BeforeEach
    void setUp() {
        this.seedService = new OpenSearchSeedService(
            this.seedRepository,
            this.gardenService,
            this.pollServiceClient,
            this.onCreation,
            this.onDeletion,
            this.transactionRegistry
        );
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // CREATE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void createTest() throws IOException {
        final Poll poll = new Poll("poll");
        final Seed seed = this.buildSeedWithPoll(poll);
        final List<Poll> created = List.of(new Poll("created"));
        when(this.pollServiceClient.create(List.of(poll))).thenReturn(created);

        assertSame(seed, this.seedService.create(seed));
        verify(this.seedRepository).persist(seed);
        assertEquals(seed.getId(), poll.getSeedId());
        assertSame(created, seed.getPolls());
        verify(this.onCreation).fire(seed);
        // A commit keeps the seed.
        this.complete(Status.STATUS_COMMITTED);
        verify(this.seedRepository, never()).deleteById(any());
        verify(this.onDeletion, never()).fire(any());
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void createRollbackTest() throws IOException {
        final Seed seed = this.buildNewSeed();

        assertSame(seed, this.seedService.create(seed));
        // The fence record of the seed could not be created.
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.seedRepository).deleteById(seed.getId());
        // Without polls there is nothing to delete elsewhere.
        verify(this.onDeletion, never()).fire(any());
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void createWithPollsRollbackTest() throws IOException {
        final Poll poll = new Poll("poll");
        final Seed seed = this.buildSeedWithPoll(poll);
        when(this.pollServiceClient.create(List.of(poll))).thenReturn(List.of(new Poll("created")));

        this.seedService.create(seed);
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.seedRepository).deleteById(seed.getId());
        verify(this.onDeletion).fire(seed.getId());
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void createPersistFailureTest() throws IOException {
        final Seed seed = this.buildNewSeed();
        doThrow(new IOException("unavailable")).when(this.seedRepository).persist(seed);

        final WebApplicationException e = assertThrows(
            WebApplicationException.class,
            () -> this.seedService.create(seed)
        );
        assertEquals(Response.Status.BAD_GATEWAY.getStatusCode(), e.getResponse().getStatus());
        verifyNoInteractions(this.transactionRegistry);
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void createInvalidPollsTest() throws IOException {
        final Seed seed = this.buildSeedWithPoll(new Poll("poll"));
        when(this.pollServiceClient.create(any())).thenThrow(new BadRequestException());

        final WebApplicationException e = assertThrows(
            WebApplicationException.class,
            () -> this.seedService.create(seed)
        );
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), e.getResponse().getStatus());
        this.assertDiscarded(seed);
    }

    @ParameterizedTest
    @MethodSource("pollFailureSource")
    @LogLevel(LogLevels.OFF)
    void createPollFailureTest(final RuntimeException failure) throws IOException {
        final Seed seed = this.buildSeedWithPoll(new Poll("poll"));
        when(this.pollServiceClient.create(any())).thenThrow(failure);

        final WebApplicationException e = assertThrows(
            WebApplicationException.class,
            () -> this.seedService.create(seed)
        );
        assertEquals(Response.Status.BAD_GATEWAY.getStatusCode(), e.getResponse().getStatus());
        this.assertDiscarded(seed);
    }

    static Stream<RuntimeException> pollFailureSource() {
        return Stream.of(
            // Unreachable, or no response in time. The polls may have been stored nevertheless.
            new ProcessingException("timeout"),
            new InternalServerErrorException(),
            new IllegalStateException("unreadable response")
        );
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void createDiscardFailureTest() throws IOException {
        final Seed seed = this.buildSeedWithPoll(new Poll("poll"));
        when(this.pollServiceClient.create(any())).thenThrow(new ProcessingException("timeout"));
        when(this.seedRepository.deleteById(any())).thenThrow(new IOException("unavailable"));

        final WebApplicationException e = assertThrows(
            WebApplicationException.class,
            () -> this.seedService.create(seed)
        );
        assertEquals(Response.Status.BAD_GATEWAY.getStatusCode(), e.getResponse().getStatus());
        // The failed clean-up is logged, and does not disturb the completion of the transaction.
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.onCreation, never()).fire(any());
        verify(this.onDeletion, never()).fire(any());
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // DELETE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void deleteTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(this.buildSeed(null));
        when(this.seedRepository.deleteById(SEED_ID)).thenReturn(true);

        assertEquals(SEED_ID, this.seedService.delete(SEED_ID).getId());
        verify(this.onDeletion).fire(SEED_ID);
        this.complete(Status.STATUS_COMMITTED);
        verify(this.seedRepository, never()).persist(any());
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void deleteRollbackTest() throws IOException {
        final Seed seed = this.buildSeed(GARDEN_ID);
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(seed);
        when(this.seedRepository.deleteById(SEED_ID)).thenReturn(true);

        this.seedService.delete(SEED_ID);
        // The fence records of the seed could not be deleted. The seed is stored again as it was.
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.seedRepository).persist(seed);
    }

    @Test
    void deleteMissingTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(null);

        assertThrows(InternalServerErrorException.class, () -> this.seedService.delete(SEED_ID));
        verify(this.seedRepository, never()).deleteById(any());
        verify(this.onDeletion, never()).fire(any());
        verifyNoInteractions(this.transactionRegistry);
    }

    @Test
    void deleteFailureTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(this.buildSeed(null));
        when(this.seedRepository.deleteById(SEED_ID)).thenReturn(false);

        assertThrows(InternalServerErrorException.class, () -> this.seedService.delete(SEED_ID));
        verify(this.onDeletion, never()).fire(any());
        verifyNoInteractions(this.transactionRegistry);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // WATER and PRUNE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void waterTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(this.buildSeed(GARDEN_ID));
        when(this.seedRepository.water(SEED_ID)).thenReturn(WATER);

        assertEquals(SEED_ID, this.seedService.water(SEED_ID).getId());
        // The garden of the stored seed, and only after the seed.
        InOrder order = inOrder(this.seedRepository, this.gardenService);
        order.verify(this.seedRepository).water(SEED_ID);
        order.verify(this.gardenService).water(GARDEN_ID);
        // A commit keeps both waters.
        this.complete(Status.STATUS_COMMITTED);
        verify(this.seedRepository, never()).removeNutrition(any(), any());
        verify(this.gardenService, never()).removeNutrition(any(), any());
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void waterRollbackTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(this.buildSeed(GARDEN_ID));
        when(this.seedRepository.water(SEED_ID)).thenReturn(WATER);

        when(this.gardenService.water(GARDEN_ID)).thenReturn(GARDEN_WATER);

        this.seedService.water(SEED_ID);
        // The fence record that allows one water per day could not be created, so the added entries are removed.
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.seedRepository).removeNutrition(SEED_ID, WATER);
        verify(this.gardenService).removeNutrition(GARDEN_ID, GARDEN_WATER);
        verify(this.seedRepository, never()).prune(any());
        verify(this.gardenService, never()).prune(any());
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void pruneRollbackTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(this.buildSeed(GARDEN_ID));
        when(this.seedRepository.prune(SEED_ID)).thenReturn(PRUNE);

        when(this.gardenService.prune(GARDEN_ID)).thenReturn(GARDEN_PRUNE);

        this.seedService.prune(SEED_ID);
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.seedRepository).removeNutrition(SEED_ID, PRUNE);
        verify(this.gardenService).removeNutrition(GARDEN_ID, GARDEN_PRUNE);
        verify(this.seedRepository, never()).water(any());
        verify(this.gardenService, never()).water(any());
    }

    @Test
    void pruneTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(this.buildSeed(GARDEN_ID));
        when(this.seedRepository.prune(SEED_ID)).thenReturn(PRUNE);

        assertEquals(SEED_ID, this.seedService.prune(SEED_ID).getId());
        InOrder order = inOrder(this.seedRepository, this.gardenService);
        order.verify(this.seedRepository).prune(SEED_ID);
        order.verify(this.gardenService).prune(GARDEN_ID);
    }

    @Test
    void withoutGardenTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(this.buildSeed(null));
        when(this.seedRepository.water(SEED_ID)).thenReturn(WATER);
        when(this.seedRepository.prune(SEED_ID)).thenReturn(PRUNE);

        assertEquals(SEED_ID, this.seedService.water(SEED_ID).getId());
        assertEquals(SEED_ID, this.seedService.prune(SEED_ID).getId());
        verifyNoInteractions(this.gardenService);
    }

    @Test
    void missingSeedTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(null);

        assertThrows(NotFoundException.class, () -> this.seedService.water(SEED_ID));
        assertThrows(NotFoundException.class, () -> this.seedService.prune(SEED_ID));
        verify(this.seedRepository, never()).water(any());
        verify(this.seedRepository, never()).prune(any());
        verifyNoInteractions(this.gardenService);
        verifyNoInteractions(this.transactionRegistry);
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void gardenFailureTest() throws IOException {
        when(this.seedRepository.retrieveById(SEED_ID)).thenReturn(this.buildSeed(GARDEN_ID));
        when(this.seedRepository.water(SEED_ID)).thenReturn(WATER);
        when(this.seedRepository.prune(SEED_ID)).thenReturn(PRUNE);
        when(this.gardenService.water(GARDEN_ID)).thenThrow(
            new OpenSearchException(
                ErrorResponse.of(
                    response -> response
                        .status(404)
                        .error(error -> error.type("document_missing_exception").reason("missing"))
                )
            )
        );
        when(this.gardenService.prune(GARDEN_ID)).thenThrow(new IOException("unavailable"));

        // The seed has been updated, so the request succeeds and its fence record is written.
        assertEquals(SEED_ID, this.seedService.water(SEED_ID).getId());
        assertEquals(SEED_ID, this.seedService.prune(SEED_ID).getId());
        // Only the updates of the seed are undone on rollback. The garden was not updated.
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.transactionRegistry, times(2)).registerInterposedSynchronization(any());
        verify(this.seedRepository).removeNutrition(SEED_ID, WATER);
        verify(this.seedRepository).removeNutrition(SEED_ID, PRUNE);
        verify(this.gardenService, never()).removeNutrition(any(), any());
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // UTIL
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private Seed buildNewSeed() {
        final Seed seed = new Seed();
        seed.setTitle("seed");
        seed.setLocation(new LonLat(16.36, 48.21));

        return seed;
    }

    private Seed buildSeedWithPoll(final Poll poll) {
        final Seed seed = this.buildNewSeed();
        seed.setPolls(List.of(poll));

        return seed;
    }

    private void assertDiscarded(final Seed seed) throws IOException {
        verify(this.seedRepository).persist(seed);
        // The seed is deleted when the failure rolls the transaction back, not before.
        verify(this.seedRepository, never()).deleteById(any());
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.seedRepository).deleteById(seed.getId());
        // Removes polls that were stored although the request failed.
        verify(this.onDeletion).fire(seed.getId());
        verify(this.onCreation, never()).fire(any());
    }

    /**
     * Completes the transaction with the given status, as the transaction manager would.
     *
     * @param status Status of the completed transaction.
     */
    private void complete(final int status) {
        final ArgumentCaptor<Synchronization> captor = ArgumentCaptor.forClass(Synchronization.class);
        verify(this.transactionRegistry, atLeastOnce()).registerInterposedSynchronization(captor.capture());
        for (Synchronization synchronization : captor.getAllValues()) {
            synchronization.beforeCompletion();
            synchronization.afterCompletion(status);
        }
    }

    private Seed buildSeed(final String gardenId) {
        final Seed seed = new Seed();
        seed.setId(SEED_ID);
        seed.setGardenId(gardenId);

        return seed;
    }
}
