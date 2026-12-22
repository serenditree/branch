package io.serenditree.branch.seed.service;

import io.quarkus.logging.Log;
import io.serenditree.branch.poll.model.entities.Poll;
import io.serenditree.branch.poll.service.api.PollServiceClient;
import io.serenditree.branch.seed.model.entities.Nutrition;
import io.serenditree.branch.seed.model.entities.Seed;
import io.serenditree.branch.seed.model.filter.SeedFilter;
import io.serenditree.branch.seed.repository.api.SeedRepository;
import io.serenditree.branch.seed.service.api.GardenService;
import io.serenditree.branch.seed.service.api.SeedService;
import io.serenditree.fence.interceptor.FenceRecordCompensation;
import io.serenditree.fence.model.FenceResponse;
import io.serenditree.root.rest.exception.ApiExceptionResponse;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.transaction.TransactionSynchronizationRegistry;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.InternalServerErrorException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.opensearch.client.opensearch._types.OpenSearchException;

import java.io.IOException;
import java.util.List;

@Dependent
public class OpenSearchSeedService implements SeedService {

    private final SeedRepository seedRepository;
    private final GardenService gardenService;
    private final PollServiceClient pollServiceClient;
    private final Event<Seed> onCreation;
    private final Event<String> onDeletion;
    private final TransactionSynchronizationRegistry transactionRegistry;

    @Inject
    public OpenSearchSeedService(
        SeedRepository seedRepository,
        GardenService gardenService,
        PollServiceClient pollServiceClient,
        Event<Seed> onCreation,
        Event<String> onDeletion,
        TransactionSynchronizationRegistry transactionRegistry
    ) {
        this.seedRepository = seedRepository;
        this.gardenService = gardenService;
        this.pollServiceClient = pollServiceClient;
        this.onCreation = onCreation;
        this.onDeletion = onDeletion;
        this.transactionRegistry = transactionRegistry;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Override
    @SuppressWarnings("java:S2139")
    @Transactional(Transactional.TxType.MANDATORY)
    public Seed create(Seed seed) {
        seed.prePersist();
        final boolean withPolls = seed.getPolls() != null && !seed.getPolls().isEmpty();

        try {
            this.seedRepository.persist(seed);
        } catch (IOException e) {
            Log.errorv(e, "Error while persisting seed {0}.", seed.getId());
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
        FenceRecordCompensation.onRollback(
            this.transactionRegistry,
            "Creation of seed " + seed.getId(),
            () -> this.discard(seed.getId(), withPolls)
        );

        if (withPolls) {
            seed.setPolls(this.createPolls(seed));
        }
        this.onCreation.fire(seed);

        return seed;
    }

    @Override
    public Seed retrieveById(String id) {
        try {
            return this.seedRepository.retrieveById(id);
        } catch (IOException e) {
            Log.errorv(e, "Error during retrieval of seed {0}.", id);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }

    @Override
    public List<Seed> retrieveByFilter(SeedFilter filter) {
        try {
            return this.seedRepository.retrieveByFilter(filter);
        } catch (IOException e) {
            Log.errorv(e, "Error during seed-retrieval by filter {0}.", filter);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }

    @Override
    public List<Seed> retrieveByUser(Long userId) {
        try {
            return this.seedRepository.retrieveByUser(userId);
        } catch (IOException e) {
            Log.errorv(e, "Error during seed-retrieval by user {0}.", userId);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }

    @Override
    public List<String> retrieveTags(String name) {
        try {
            // TODO the lowercase filter of the standard analyzer should take care of that.
            return this.seedRepository.retrieveTags(name.toLowerCase());
        } catch (IOException e) {
            Log.errorv(e, "Error during seed-tag [{0}] retrieval.", name);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public FenceResponse water(String id) {
        return this.waterOrPrune(id, true);
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public FenceResponse prune(String id) {
        return this.waterOrPrune(id, false);
    }

    @Override
    @Transactional(Transactional.TxType.MANDATORY)
    public FenceResponse delete(String id) {
        try {
            final Seed seed = this.seedRepository.retrieveById(id);
            if (seed != null && this.seedRepository.deleteById(id)) {
                FenceRecordCompensation.onRollback(
                    this.transactionRegistry,
                    "Deletion of seed " + id,
                    () -> this.seedRepository.persist(seed)
                );
                this.onDeletion.fire(id);
            } else {
                throw new InternalServerErrorException("Could not delete seed " + id + ".");
            }
        } catch (IOException e) {
            Log.errorv("Could not delete seed {0}.", id);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }

        return new FenceResponse(id);
    }

    @Override
    public Long deleteByUser(Long userId) {
        try {
            return this.seedRepository.deleteByUser(userId);
        } catch (IOException e) {
            Log.errorv(e, "Could not delete seed(s) by user {0}.", userId);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private List<Poll> createPolls(final Seed seed) {
        final List<Poll> polls;
        try {
            for (Poll poll : seed.getPolls()) {
                poll.setSeedId(seed.getId());
            }
            polls = this.pollServiceClient.create(seed.getPolls());
        } catch (RuntimeException e) {
            // The seed is discarded when the exception rolls the transaction back.
            throw this.buildPollException(seed.getId(), e);
        }

        return polls;
    }

    private FenceResponse waterOrPrune(final String id, final boolean water) {
        final String action = water ? "water" : "prune";
        final String update = water ? "Watering" : "Pruning";
        final Seed seed;
        final Nutrition nutrition;

        try {
            seed = this.seedRepository.retrieveById(id);
            if (seed == null) {
                throw new NotFoundException("Seed " + id + " not found.");
            }
            nutrition = water ? this.seedRepository.water(id) : this.seedRepository.prune(id);
        } catch (IOException e) {
            Log.errorv(e, "Could not {0} seed {1}.", action, id);
            throw new WebApplicationException(e, Response.Status.BAD_GATEWAY);
        }
        FenceRecordCompensation.onRollback(
            this.transactionRegistry,
            update + " of seed " + id,
            () -> this.seedRepository.removeNutrition(id, nutrition)
        );

        this.waterOrPruneGarden(id, water, seed, update, action);

        return new FenceResponse(id);
    }

    private void waterOrPruneGarden(String id, boolean water, Seed seed, String update, String action) {
        if (seed.getGardenId() != null) {
            final String gardenId = seed.getGardenId();
            try {
                final Nutrition gardenNutrition = water ?
                    this.gardenService.water(gardenId) :
                    this.gardenService.prune(gardenId);
                FenceRecordCompensation.onRollback(
                    this.transactionRegistry,
                    update + " of garden " + gardenId + " of seed " + id,
                    () -> this.gardenService.removeNutrition(gardenId, gardenNutrition)
                );
            } catch (IOException | OpenSearchException e) {
                Log.warnv(e, "Could not {0} garden {1} of seed {2}.", action, seed.getGardenId(), id);
            }
        }
    }

    private void discard(final String id, final boolean withPolls) throws IOException {
        this.seedRepository.deleteById(id);
        if (withPolls) {
            this.onDeletion.fire(id);
        }
    }

    private WebApplicationException buildPollException(final String id, final RuntimeException exception) {
        final WebApplicationException pollException;
        if (exception instanceof WebApplicationException e &&
            e.getResponse().getStatus() == Response.Status.BAD_REQUEST.getStatusCode()) {
            Log.warnv("Polls of seed {0} rejected: {1}", id, e.getMessage());
            pollException = ApiExceptionResponse.badRequest("Invalid polls.");
        } else {
            Log.errorv(exception, "Could not create the polls of seed {0}.", id);
            pollException = new WebApplicationException(exception, Response.Status.BAD_GATEWAY);
        }

        return pollException;
    }
}
