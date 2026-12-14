package io.serenditree.leaf.seed.leaf;

import io.serenditree.branch.seed.service.api.SeedService;
import io.serenditree.fence.AbstractFenceEndpoint;
import io.serenditree.fence.annotation.Fenced;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.log.annotation.Logged;
import io.serenditree.root.rest.cache.annotation.CacheControlConfig;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.Objects;

/**
 * Endpoints for other services only.
 */
@Path("internal/seed")
@Logged
@CacheControlConfig(noCache = true)
@Fenced(rolesAllowed = {RoleType.SYSTEM})
public class SeedLeafInternal extends AbstractFenceEndpoint {

    private final SeedService seedService;

    @Inject
    public SeedLeafInternal(SeedService seedService) {
        this.seedService = seedService;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Retrieves all seeds of a user for data export.
     *
     * @param userId ID of the user.
     * @return All seeds of the user, possibly none.
     */
    @GET
    @Path("export/{id}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response export(@PathParam("id") Long userId) {

        return this.buildResponse(
            this.seedService.retrieveByUser(userId),
            Objects::nonNull,
            Response.Status.INTERNAL_SERVER_ERROR
        );
    }
}
