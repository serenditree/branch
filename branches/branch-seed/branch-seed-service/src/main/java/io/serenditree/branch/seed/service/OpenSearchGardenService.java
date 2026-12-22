package io.serenditree.branch.seed.service;

import io.quarkus.logging.Log;
import io.serenditree.branch.seed.model.entities.Garden;
import io.serenditree.branch.seed.model.entities.Nutrition;
import io.serenditree.branch.seed.model.filter.SeedFilter;
import io.serenditree.branch.seed.repository.api.GardenRepository;
import io.serenditree.branch.seed.service.api.GardenService;
import io.serenditree.fence.interceptor.FenceRecordCompensation;
import io.serenditree.fence.model.FenceResponse;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.transaction.TransactionSynchronizationRegistry;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import java.io.IOException;
import java.util.List;

@Dependent
public class OpenSearchGardenService implements GardenService {

    private final GardenRepository gardenRepository;
    private final TransactionSynchronizationRegistry transactionRegistry;

    @Inject
    public OpenSearchGardenService(
        GardenRepository gardenRepository,
        TransactionSynchronizationRegistry transactionRegistry
    ) {
        this.gardenRepository = gardenRepository;
        this.transactionRegistry = transactionRegistry;
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public Garden create(Garden garden) {
        garden.prePersist();

        try {
            this.gardenRepository.persist(garden);
        } catch (IOException e) {
            Log.errorv(e, "Error while persisting garden {0}.", garden.getId());
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
        FenceRecordCompensation.onRollback(
            this.transactionRegistry,
            "Creation of garden " + garden.getId(),
            () -> this.gardenRepository.deleteById(garden.getId())
        );

        return garden;
    }

    @Override
    public Garden retrieveById(String id) {
        try {
            return this.gardenRepository.retrieveById(id);
        } catch (IOException e) {
            Log.errorv(e, "Error during retrieval of garden {0}.", id);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }

    @Override
    public List<Garden> retrieveByFilter(SeedFilter filter) {
        try {
            return this.gardenRepository.retrieveByFilter(filter);
        } catch (IOException e) {
            Log.errorv(e, "Error during garden-retrieval by filter {0}.", filter);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }

    @Override
    public List<Garden> retrieveByUser(Long userId) {
        try {
            return this.gardenRepository.retrieveByUser(userId);
        } catch (IOException e) {
            Log.errorv(e, "Error during garden-retrieval by user {0}.", userId);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }

    @Override
    public List<String> retrieveTags(String name) {
        try {
            return this.gardenRepository.retrieveTags(name);
        } catch (IOException e) {
            Log.errorv(e, "Error during garden-tag [{0}] retrieval.", name);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }

    @Override
    public Nutrition water(String id) throws IOException {
        return this.gardenRepository.water(id);
    }

    @Override
    public Nutrition prune(String id) throws IOException {
        return this.gardenRepository.prune(id);
    }

    @Override
    public boolean removeNutrition(String id, Nutrition nutrition) throws IOException {
        return this.gardenRepository.removeNutrition(id, nutrition);
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public FenceResponse delete(String id) {
        try {
            final Garden garden = this.gardenRepository.retrieveById(id);
            // A garden that is gone already leaves nothing to restore, but its fence records are still deleted.
            if (this.gardenRepository.deleteById(id) && garden != null) {
                FenceRecordCompensation.onRollback(
                    this.transactionRegistry,
                    "Deletion of garden " + id,
                    () -> this.gardenRepository.persist(garden)
                );
            }
        } catch (IOException e) {
            Log.errorv(e, "Could not delete garden {0}.", id);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }

        return new FenceResponse(id);
    }

    @Override
    public Long deleteByUser(Long userId) {
        try {
            return this.gardenRepository.deleteByUser(userId);
        } catch (IOException e) {
            Log.errorv(e, "Could not delete garden(s) by user {0}.", userId);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }
}
