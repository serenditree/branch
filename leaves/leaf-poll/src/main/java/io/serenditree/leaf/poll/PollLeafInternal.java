package io.serenditree.leaf.poll;

import io.serenditree.branch.poll.model.entities.Poll;
import io.serenditree.branch.poll.service.api.PollService;
import io.serenditree.fence.AbstractFenceEndpoint;
import io.serenditree.fence.annotation.Fenced;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.log.annotation.Logged;
import io.serenditree.root.rest.cache.annotation.CacheControlConfig;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.Objects;

/**
 * Endpoints for other services only.
 */
@Path("internal/poll")
@Logged
@CacheControlConfig(noCache = true)
@Fenced(rolesAllowed = {RoleType.SYSTEM})
public class PollLeafInternal extends AbstractFenceEndpoint {

    private final PollService pollService;

    @Inject
    public PollLeafInternal(PollService pollService) {
        this.pollService = pollService;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @POST
    @Path("create")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Transactional
    public Response create(final List<@Valid Poll> polls) {

        return this.buildResponse(
            this.pollService.create(polls),
            this.notNullNotEmpty,
            Response.Status.CREATED,
            Response.Status.INTERNAL_SERVER_ERROR
        );
    }

    /**
     * Retrieves all polls of a user for the data export of the user service.
     *
     * @param userId ID of the user.
     * @return All polls of the user, possibly none.
     */
    @GET
    @Path("export/{id}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response export(@PathParam("id") Long userId) {

        return this.buildResponse(
            this.pollService.retrieveByUser(userId),
            Objects::nonNull,
            Response.Status.INTERNAL_SERVER_ERROR
        );
    }
}
