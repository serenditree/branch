package io.serenditree.branch.seed.fence;

import io.quarkus.logging.Log;
import io.serenditree.branch.seed.model.entities.Garden;
import io.serenditree.branch.seed.model.entities.Seed;
import io.serenditree.branch.seed.model.filter.SeedFilter;
import io.serenditree.branch.seed.service.api.GardenService;
import io.serenditree.branch.seed.service.api.SeedService;
import io.serenditree.fence.AbstractFenceDecorator;
import io.serenditree.fence.model.FenceRecordAssertion;
import io.serenditree.fence.model.enums.FenceActionType;
import io.serenditree.root.rest.exception.ApiExceptionResponse;
import io.serenditree.root.util.oak.OakHtml;
import jakarta.annotation.Priority;
import jakarta.decorator.Decorator;
import jakarta.decorator.Delegate;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.interceptor.Interceptor;

@Decorator
@Priority(Interceptor.Priority.APPLICATION + 100)
@Dependent
public abstract class SeedFence extends AbstractFenceDecorator implements SeedService {

    protected SeedService seedService;
    private final GardenService gardenService;

    @Inject
    protected SeedFence(@Delegate SeedService seedService, GardenService gardenService) {
        this.seedService = seedService;
        this.gardenService = gardenService;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Override
    public Seed create(Seed seed) {
        Log.debugv("Applying fence-decoration with principal {0}.", this.principal.getId());
        // First: the checks for trails depend on what is derived.
        this.deriveReferences(seed);
        // Only owners extend their trails, or start trails from their seeds.
        if (seed.getTrailId() != null) {
            this.assertOwner(this.retrieveTrailSeed(seed.getTrailId()).getId());
        }
        if (seed.getParentId() != null && seed.isTrail()) {
            this.assertOwner(seed.getParentId());
        }
        this.sanitize(seed);
        seed.setUserId(this.principal.getId());
        seed.setUsername(this.principal.getUsername());
        if (seed.getPolls() != null) {
            seed.getPolls().forEach(poll -> poll.setUserId(this.principal.getId()));
        }

        return this.seedService.create(seed);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Checks the references of a new seed, and takes what follows from them from the referenced entities rather than
     * from the client: a branch of a seed is placed at that seed and belongs to its garden, a seed in a garden is
     * placed at the garden, and a seed on a trail is a trail seed.
     *
     * @param seed Seed from user input.
     */
    private void deriveReferences(final Seed seed) {
        if (seed.getParentId() != null) {
            final Seed parent = this.seedService.retrieveById(seed.getParentId());
            if (parent == null) {
                throw ApiExceptionResponse.badRequest("Unknown parent seed.");
            }
            seed.setGardenId(parent.getGardenId());
            seed.setLocation(parent.getLocation());
        } else if (seed.getGardenId() != null) {
            final Garden garden = this.gardenService.retrieveById(seed.getGardenId());
            if (garden == null) {
                throw ApiExceptionResponse.badRequest("Unknown garden.");
            }
            seed.setLocation(garden.getLocation());
        }
        if (seed.getTrailId() != null) {
            seed.setTrail(true);
        }
    }

    /**
     * Retrieves a seed that stands for its trail.
     *
     * @param trailId ID of the trail.
     * @return Seed of the trail.
     */
    private Seed retrieveTrailSeed(final String trailId) {
        Seed trailSeed = this.seedService.retrieveById(trailId);
        if (trailSeed == null) {
            final SeedFilter filter = new SeedFilter();
            filter.setTrailId(trailId);
            filter.setLimit(1);
            trailSeed = this.seedService.retrieveByFilter(filter).stream().findFirst().orElse(null);
        }
        if (trailSeed == null || !trailSeed.isTrail() || !trailId.equals(trailSeed.getTrailId())) {
            throw ApiExceptionResponse.badRequest("Unknown trail.");
        }

        return trailSeed;
    }

    /**
     * Asserts that the principal owns an entity: the fence record of its creation is required.
     *
     * @param entityId ID of the entity.
     */
    private void assertOwner(final String entityId) {
        this.authorizationService.assertThat(
            FenceRecordAssertion.fluentBuilder()
                .setUserId(this.principal.getId().toString())
                .setEntityId(entityId)
                .setActionType(FenceActionType.CRUD)
                .setRecordRequired(true)
                .build()
        );
    }

    /**
     * Checks if there are HTML tags present.
     *
     * @param seed Seed from user input.
     */
    private void sanitize(final Seed seed) {
        OakHtml.sanitize(seed.getTitle());
        OakHtml.sanitize(seed.getText());
        if (seed.getTags() != null) {
            seed.getTags().forEach(OakHtml::sanitize);
        }
        if (seed.getPolls() != null) {
            seed.getPolls().forEach(poll -> {
                OakHtml.sanitize(poll.getTitle());
                // Missing options are rejected by the poll service.
                if (poll.getOptions() != null) {
                    poll.getOptions().forEach(option -> OakHtml.sanitize(option.getText()));
                }
            });
        }
    }
}
