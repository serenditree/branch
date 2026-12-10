package io.serenditree.root.rest.exception;

import io.serenditree.root.rest.transfer.ApiResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.ServerErrorException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

public class ApiExceptionResponse {

    private ApiExceptionResponse() {
    }

    public static BadRequestException badRequest(final String message) {
        return new BadRequestException(
            message,
            ApiExceptionResponse.buildResponse(Response.Status.BAD_REQUEST, message)
        );
    }

    public static ServerErrorException badGateway(final String message) {
        return new ServerErrorException(
            message,
            ApiExceptionResponse.buildResponse(Response.Status.BAD_GATEWAY, message)
        );
    }

    public static ForbiddenException forbidden(final String message) {
        return new ForbiddenException(
            message,
            ApiExceptionResponse.buildResponse(Response.Status.FORBIDDEN, message)
        );
    }

    private static Response buildResponse(final Response.Status status, final String message) {
        return Response
            .status(status)
            .type(MediaType.APPLICATION_JSON)
            .entity(new ApiResponse(message))
            .build();
    }
}
