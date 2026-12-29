package io.serenditree.fence;

import io.serenditree.root.rest.transfer.ApiResponse;
import io.vertx.core.http.HttpServerRequest;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

/**
 * Rejects paths with matrix parameters. No endpoint uses them, and they are ignored when a request is matched to its
 * resource method. The gateway does not ignore them, so {@code sign-up;x=1} could bypass rules for {@code sign-up} like
 * rate limits.
 */
public class FenceMatrixParameterFilter {

    static final String MESSAGE = "Matrix parameters are not supported.";

    /**
     * Checks the raw path, where an encoded semicolon (%3B) is still distinguishable.
     *
     * @param request {@link HttpServerRequest}
     * @return Response that aborts the request, or null to proceed.
     */
    @ServerRequestFilter(preMatching = true)
    public Response filter(final HttpServerRequest request) {
        Response response = null;
        if (request.path().indexOf(';') != -1) {
            response = Response
                .status(Response.Status.BAD_REQUEST)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(new ApiResponse(MESSAGE))
                .build();
        }

        return response;
    }
}
