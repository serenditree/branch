package io.serenditree.fence;

import io.quarkus.logging.Log;
import io.serenditree.fence.annotation.FenceContext;
import io.serenditree.fence.annotation.Fenced;
import io.serenditree.fence.annotation.Open;
import io.serenditree.fence.model.FenceHeaders;
import io.serenditree.fence.model.FenceResponse;
import io.serenditree.fence.model.api.FencePrincipal;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.rest.cache.annotation.CacheControlConfig;
import io.serenditree.root.rest.cache.annotation.CustomCacheControl;
import io.serenditree.root.rest.transfer.ApiDescription;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.*;
import org.apache.commons.lang3.tuple.Pair;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Collection;
import java.util.function.Function;
import java.util.function.Predicate;

public abstract class AbstractFenceEndpoint {

    @Inject
    @ConfigProperty(name = "serenditree.service")
    String service;

    @Inject
    @ConfigProperty(name = "serenditree.version")
    String version;

    @Inject
    @ConfigProperty(name = "serenditree.stage")
    String stage;

    @Inject
    @ConfigProperty(name = "quarkus.swagger-ui.always-include")
    boolean swagger;

    @Inject
    @FenceContext
    io.serenditree.fence.model.FenceContext fenceContext;

    @Context
    Request request;

    @Context
    UriInfo uriInfo;

    private CacheControl cacheControl;

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // API
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @GET
    @Path("/")
    @Produces(MediaType.APPLICATION_JSON)
    @Open
    public Response retrieveApiDescription() {
        return Response
            .ok(this.buildApiDescription())
            .build();
    }

    @GET
    @Path("auth/{entityId}/{action}")
    @Produces(MediaType.APPLICATION_JSON)
    @Fenced(rolesAllowed = {RoleType.USER})
    public Response retrieveAuthInformation(
        @PathParam("entityId") String entityId,
        @PathParam("action") String action
    ) {
        Log.error("Retrieval of auth information not handled in filter");
        return Response
            .serverError()
            .build();
    }

    @GET
    @Path("echo")
    @Produces(MediaType.APPLICATION_JSON)
    @Open
    public Response echo(
        @QueryParam("status") Integer status,
        @Context HttpHeaders httpHeaders
    ) {
        return this.buildEcho(status, httpHeaders);
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: RESPONSE BUILDER
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    protected final Predicate<Collection<?>> notNullNotEmpty = result -> result != null && !result.isEmpty();
    protected final Predicate<Boolean> isTrue = Boolean::booleanValue;

    /**
     * Tests and tags results from services and builds a {@link Response} with status code dependent on the predicate.
     *
     * @param result    Result from service.
     * @param predicate Predicate for testing the result.
     * @param success   {@link Response.Status} after successful test.
     * @param error     {@link Response.Status} after failed test.
     * @param <E>       Type of the results from services.
     * @return {@link Response} with {@link EntityTag} and response entity.
     */
    protected <E> Response buildCacheResponse(
        E result,
        Predicate<E> predicate,
        Response.Status success,
        Response.Status error
    ) {
        Response.ResponseBuilder responseBuilder;

        if (predicate.test(result)) {
            EntityTag entityTag = new EntityTag(Integer.toString(result.hashCode()));
            responseBuilder = this.request.evaluatePreconditions(entityTag);

            if (responseBuilder == null) {
                responseBuilder = Response
                    .status(success)
                    .entity(result)
                    .tag(entityTag);
            }
            responseBuilder.cacheControl(this.cacheControl);
        } else {
            responseBuilder = Response.status(error);
            if (result != null) {
                responseBuilder.entity(result);
            }
        }

        return responseBuilder.build();
    }

    /**
     * Tests and tags results from services and builds a {@link Response} with status code dependent on the predicate.
     * This a shorthand version where the success status code is always 200 (OK).
     *
     * @param result    Result from service.
     * @param predicate Predicate for testing the result.
     * @param error     {@link Response.Status} after failed test.
     * @param <E>       Type of the results from services.
     * @return {@link Response} with {@link EntityTag} and response entity.
     */
    protected <E> Response buildCacheResponse(E result, Predicate<E> predicate, Response.Status error) {
        return this.buildCacheResponse(result, predicate, Response.Status.OK, error);
    }

    /**
     * Tests results from services and starts a {@link Response.ResponseBuilder} with status code dependent on the
     * predicate.
     *
     * @param result    Result from service.
     * @param predicate Predicate for testing the result.
     * @param success   {@link Response.Status} after successful test.
     * @param error     {@link Response.Status} after failed test.
     * @param <E>       Type of the results from services.
     * @return {@link Response.ResponseBuilder} with response entity.
     */
    protected <E> Response.ResponseBuilder buildResponseBuilder(
        E result,
        Predicate<E> predicate,
        Response.Status success,
        Response.Status error
    ) {
        Response.ResponseBuilder responseBuilder;

        if (predicate.test(result)) {
            responseBuilder = Response
                .status(success)
                .entity(result);
        } else {
            responseBuilder = Response.status(error);
            if (result != null) {
                responseBuilder.entity(result);
            }
        }

        return responseBuilder;
    }

    /**
     * Tests results from services and builds a {@link Response} with status code dependent on the predicate.
     *
     * @param result    Result from service.
     * @param predicate Predicate for testing the result.
     * @param success   {@link Response.Status} after successful test.
     * @param error     {@link Response.Status} after failed test.
     * @param <E>       Type of the results from services.
     * @return {@link Response} with response entity.
     */
    protected <E> Response buildResponse(
        E result,
        Predicate<E> predicate,
        Response.Status success,
        Response.Status error
    ) {
        return this.buildResponseBuilder(result, predicate, success, error).build();
    }

    /**
     * Tests results from services and builds a {@link Response} with status code dependent on the predicate.
     * This a shorthand version where the success status code is always 200 (OK).
     *
     * @param result    Result from service.
     * @param predicate Predicate for testing the result.
     * @param error     {@link Response.Status} after failed test.
     * @param <E>       Type of the results from services.
     * @return {@link Response} with response entity.
     */
    protected <E> Response buildResponse(E result, Predicate<E> predicate, Response.Status error) {
        return this.buildResponse(result, predicate, Response.Status.OK, error);
    }

    /**
     * Tests results from services and builds a {@link Response} for a file to download, which neither the browser nor
     * a proxy may store. The success status code is always 200 (OK).
     *
     * @param result    Result from service.
     * @param predicate Predicate for testing the result.
     * @param filename  Function for the suggested filename of a successful result.
     * @param error     {@link Response.Status} after failed test.
     * @param <E>       Type of the results from services.
     * @return {@link Response} with response entity, {@code Cache-Control: private, no-store} and, after a successful
     * test, {@code Content-Disposition: attachment}.
     */
    protected <E> Response buildDownloadResponse(
        E result,
        Predicate<E> predicate,
        Function<E, String> filename,
        Response.Status error
    ) {
        final CacheControl noStore = new CacheControl();
        noStore.setPrivate(true);
        noStore.setNoStore(true);
        noStore.setNoTransform(false);

        final Response.ResponseBuilder responseBuilder = this
            .buildResponseBuilder(result, predicate, Response.Status.OK, error)
            .cacheControl(noStore);

        if (predicate.test(result)) {
            responseBuilder.header(
                HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + filename.apply(result) + "\""
            );
        }

        return responseBuilder.build();
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SECURITY
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Returns the {@link FencePrincipal} from the {@link io.serenditree.fence.model.FenceContext}.
     *
     * @return {@link FencePrincipal}
     */
    protected FencePrincipal getPrincipal() {
        return this.fenceContext.getUserPrincipal();
    }

    /**
     * Builds a {@link Response} with security headers from the {@link io.serenditree.fence.model.FenceContext}.
     *
     * @param status HTTP status of the response.
     * @return {@link Response} with security headers.
     */
    protected Response buildFenceResponse(Response.Status status) {
        return this.buildFenceResponse(this.getPrincipal(), status);
    }

    /**
     * Builds a {@link Response} with security headers from a {@link FencePrincipal}. The token goes into the session
     * cookie only, where browser-scripts cannot read it.
     *
     * @param principal Principal with a new token.
     * @param status    HTTP status of the response.
     * @return {@link Response} with security headers.
     */
    protected Response buildFenceResponse(FencePrincipal principal, Response.Status status) {
        return Response
            .status(status)
            .cookie(SessionCookie.of(principal.getToken()))
            .header(FenceHeaders.ID, principal.getId())
            .header(FenceHeaders.USERNAME, principal.getUsername())
            .header(FenceHeaders.VERIFIED, principal.getRoleTypes().contains(RoleType.HUMAN))
            .build();
    }

    /**
     * Builds a {@link Response} that makes the browser delete the session cookie.
     *
     * @return {@link Response} without content.
     */
    protected Response buildSignOutResponse() {
        return Response
            .noContent()
            .cookie(SessionCookie.expired())
            .build();
    }

    /**
     * Builds a response that can be processed by the {@link io.serenditree.fence.interceptor.FenceRecordInterceptor}.
     *
     * @param result    Result from service.
     * @param predicate Predicate for testing the result.
     * @param entityId  ID for the {@link io.serenditree.fence.model.FenceRecord} to create.
     * @param success   {@link Response.Status} after successful test.
     * @param error     {@link Response.Status} after failed test.
     * @param <E>       Type of the results from services.
     * @return {@link Response} with response entity.
     */
    protected <E> Response buildFenceResponse(
        E result,
        Predicate<E> predicate,
        String entityId,
        Response.Status success,
        Response.Status error
    ) {
        return this.buildResponseBuilder(result, predicate, success, error)
            .entity(new FenceResponse(entityId))
            .build();

    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: DEBUG
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private Response buildEcho(final int status, final HttpHeaders httpHeaders) {
        Response.ResponseBuilder responseBuilder = Response.status(status);

        httpHeaders.getRequestHeaders()
            .entrySet()
            .stream()
            .flatMap(entry -> entry
                .getValue()
                .stream()
                .map(value -> Pair.of(entry.getKey(), value))
            )
            .forEach(pair -> responseBuilder.header(pair.getKey(), pair.getValue()));

        return responseBuilder.build();
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB: API DESCRIPTION
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private ApiDescription buildApiDescription() {
        ApiDescription apiDescription = new ApiDescription();

        String servicePath = this.service.split("-")[1];
        UriBuilder uriBuilder = this.uriInfo
            .getBaseUriBuilder()
            .path(servicePath);

        apiDescription.setService("serenditree/" + this.service);
        apiDescription.setVersion(this.version);
        apiDescription.setStage(this.stage);
        apiDescription.setOpenapi(uriBuilder.path("openapi").build().toString());
        apiDescription.setOpenapiJson(uriBuilder.queryParam("format", "json").build().toString());
        if (this.swagger) {
            apiDescription.setSwagger(
                this.uriInfo
                    .getBaseUriBuilder()
                    .path(servicePath)
                    .path("swagger")
                    .build()
                    .toString()
            );
        }

        return apiDescription;
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // CDI
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Inject
    void setCacheControl(@CustomCacheControl CacheControl cacheControl) {
        CacheControlConfig config = this.getClass().getAnnotation(CacheControlConfig.class);

        if (config != null) {
            Log.debugv("CacheControlConfig found: {0}", config);
            cacheControl.setMaxAge(config.maxAge());
            cacheControl.setMustRevalidate(config.mustRevalidate());
            cacheControl.setNoCache(config.noCache());
            cacheControl.setNoStore(config.noStore());
            cacheControl.setNoTransform(config.noTransform());
            cacheControl.setPrivate(config.isPrivate());
            cacheControl.setProxyRevalidate(config.proxyRevalidate());
            cacheControl.setSMaxAge(config.sMaxAge());
        }

        this.cacheControl = cacheControl;
    }
}
