package io.serenditree.branch.seed.service;

import io.serenditree.branch.seed.model.entities.Garden;
import io.serenditree.branch.seed.repository.api.GardenRepository;
import io.serenditree.root.data.geo.model.LngLat;
import io.serenditree.root.test.extension.LogLevel;
import io.serenditree.root.test.extension.LogLevelExtension;
import io.serenditree.root.test.extension.LogLevels;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@ExtendWith(LogLevelExtension.class)
class OpenSearchGardenServiceTest {

    private static final String GARDEN_ID = "garden";

    @Mock
    GardenRepository gardenRepository;
    @Mock
    TransactionSynchronizationRegistry transactionRegistry;

    OpenSearchGardenService gardenService;

    @BeforeEach
    void setUp() {
        this.gardenService = new OpenSearchGardenService(this.gardenRepository, this.transactionRegistry);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // CREATE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void createTest() throws IOException {
        final Garden garden = this.buildNewGarden();

        assertSame(garden, this.gardenService.create(garden));
        verify(this.gardenRepository).persist(garden);
        this.complete(Status.STATUS_COMMITTED);
        verify(this.gardenRepository, never()).deleteById(any());
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void createRollbackTest() throws IOException {
        final Garden garden = this.buildNewGarden();

        this.gardenService.create(garden);
        // The fence record of the garden could not be created.
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.gardenRepository).deleteById(garden.getId());
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // DELETE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void deleteTest() throws IOException {
        when(this.gardenRepository.retrieveById(GARDEN_ID)).thenReturn(this.buildGarden());
        when(this.gardenRepository.deleteById(GARDEN_ID)).thenReturn(true);

        assertEquals(GARDEN_ID, this.gardenService.delete(GARDEN_ID).getId());
        this.complete(Status.STATUS_COMMITTED);
        verify(this.gardenRepository, never()).persist(any());
    }

    @Test
    @LogLevel(LogLevels.OFF)
    void deleteRollbackTest() throws IOException {
        final Garden garden = this.buildGarden();
        when(this.gardenRepository.retrieveById(GARDEN_ID)).thenReturn(garden);
        when(this.gardenRepository.deleteById(GARDEN_ID)).thenReturn(true);

        this.gardenService.delete(GARDEN_ID);
        // The fence records of the garden could not be deleted. The garden is stored again as it was.
        this.complete(Status.STATUS_ROLLEDBACK);
        verify(this.gardenRepository).persist(garden);
    }

    @Test
    void deleteMissingTest() throws IOException {
        when(this.gardenRepository.retrieveById(GARDEN_ID)).thenReturn(null);
        when(this.gardenRepository.deleteById(GARDEN_ID)).thenReturn(false);

        // Its fence records are deleted nevertheless, and there is nothing to restore.
        assertEquals(GARDEN_ID, this.gardenService.delete(GARDEN_ID).getId());
        verifyNoInteractions(this.transactionRegistry);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // UTIL
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private Garden buildNewGarden() {
        final Garden garden = new Garden();
        garden.setTitle("garden");
        garden.setLocation(new LngLat(16.36, 48.21));

        return garden;
    }

    private Garden buildGarden() {
        final Garden garden = new Garden();
        garden.setId(GARDEN_ID);

        return garden;
    }

    /**
     * Completes the transaction with the given status, as the transaction manager would.
     *
     * @param status Status of the completed transaction.
     */
    private void complete(final int status) {
        final ArgumentCaptor<Synchronization> captor = ArgumentCaptor.forClass(Synchronization.class);
        verify(this.transactionRegistry).registerInterposedSynchronization(captor.capture());
        captor.getValue().afterCompletion(status);
    }
}
