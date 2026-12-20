package io.serenditree.leaf.user.leaf;

import io.serenditree.branch.user.model.transfer.ExportArchive;
import io.serenditree.branch.user.service.api.UserService;
import io.serenditree.fence.AbstractFenceEndpoint;
import io.serenditree.fence.annotation.*;
import io.serenditree.fence.authentication.service.api.AuthenticationService;
import io.serenditree.fence.authentication.service.api.OidcService;
import io.serenditree.fence.model.Verification;
import io.serenditree.fence.model.enums.FenceActionType;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.log.annotation.Logged;
import io.serenditree.root.rest.cache.CacheControlProducer;
import io.serenditree.root.rest.cache.annotation.CacheControlConfig;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Path("user")
@Logged
@CacheControlConfig(maxAge = CacheControlProducer.DAY_IN_SECONDS)
public class UserLeaf extends AbstractFenceEndpoint {

    private final UserService userService;
    private final AuthenticationService authenticationService;
    private final OidcService oidcService;

    @Inject
    public UserLeaf(
        UserService userService,
        AuthenticationService authenticationService,
        OidcService oidcService
    ) {
        this.userService = userService;
        this.authenticationService = authenticationService;
        this.oidcService = oidcService;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @POST
    @Path("sign-up")
    @Produces(MediaType.APPLICATION_JSON)
    @Fenced
    @SignUp
    public Response signUp() {

        return this.buildFenceResponse(Response.Status.CREATED);
    }

    @POST
    @Path("sign-in")
    @Produces(MediaType.APPLICATION_JSON)
    @Fenced
    @SignIn
    public Response signIn() {

        return this.buildFenceResponse(Response.Status.OK);
    }

    @POST
    @Path("sign-out")
    @Open
    public Response signOut() {

        return this.buildSignOutResponse();
    }

    @GET
    @Path("verify/providers")
    @Produces(MediaType.APPLICATION_JSON)
    @Fenced(rolesAllowed = {RoleType.USER})
    public Response retrieveVerificationProviders() {

        return this.buildResponse(
            this.oidcService.retrieveProviders(),
            Objects::nonNull,
            Response.Status.INTERNAL_SERVER_ERROR
        );
    }

    @PUT
    @Path("verify")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Fenced(rolesAllowed = {RoleType.USER})
    public Response verify(final Verification verification) {

        return this.buildFenceResponse(
            this.authenticationService.verify(this.getPrincipal(), verification),
            Response.Status.OK
        );
    }

    @GET
    @Path("{username}")
    @Produces(MediaType.APPLICATION_JSON)
    @Open
    public Response retrieveByUsername(final @PathParam("username") String username) {

        return this.buildCacheResponse(
            this.userService.retrieveByUsername(username),
            Objects::nonNull,
            Response.Status.NOT_FOUND
        );
    }

    @GET
    @Path("retrieve/{substring}")
    @Produces(MediaType.APPLICATION_JSON)
    @Open
    public Response retrieveBySubstring(final @PathParam("substring") String substring) {

        return this.buildCacheResponse(
            this.userService.retrieveBySubstring(substring),
            this.notNullNotEmpty,
            Response.Status.NOT_FOUND
        );
    }

    @GET
    @Path("export/zip")
    @Produces(ExportArchive.MEDIA_TYPE)
    @Fenced(
        rolesAllowed = {RoleType.USER},
        actionBased = true,
        targetPrincipal = true,
        recordRequired = false,
        recordCount = 2,
        createOrDeleteRecord = true,
        expirationTime = 1,
        expirationUnit = ChronoUnit.WEEKS
    )
    public Response export() {

        return this.buildDownloadResponse(
            this.userService.export(this.getPrincipal().getId()),
            Objects::nonNull,
            ExportArchive::filename,
            Response.Status.NOT_FOUND
        );
    }

    /**
     * Deletes the account of the principal. Verified accounts also free the ID they were verified with, which takes
     * another OIDC authorization code flow with the ID provider: its result is the body. Accounts that are not verified
     * send no body.
     */
    @DELETE
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Fenced(
        rolesAllowed = {RoleType.USER},
        actionBased = true,
        targetPrincipal = true,
        recordRequired = true,
        recordType = FenceActionType.CRUD,
        createOrDeleteRecord = true
    )
    @Cleanup
    @Transactional
    public Response delete(
        final @QueryParam("includeContributions") @DefaultValue("false") boolean includeContributions,
        final Verification verification
    ) {
        final Long id = this.getPrincipal().getId();
        this.authenticationService.unverify(this.getPrincipal(), verification);

        return this.buildFenceResponse(
            this.userService.delete(id, includeContributions),
            result -> result.getId() != null,
            id.toString(),
            Response.Status.OK,
            Response.Status.NOT_FOUND
        );
    }
}
