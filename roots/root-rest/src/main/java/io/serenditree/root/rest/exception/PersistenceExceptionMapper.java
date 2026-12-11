package io.serenditree.root.rest.exception;

import io.serenditree.root.util.maple.Maple;
import jakarta.persistence.EntityExistsException;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.NoResultException;
import jakarta.persistence.PersistenceException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.hibernate.exception.ConstraintViolationException;

@Provider
public class PersistenceExceptionMapper implements ExceptionMapper<PersistenceException> {

    @Override
    public Response toResponse(PersistenceException persistenceException) {
        final Throwable rootCause = Maple.toRootCause(persistenceException);
        final Response.Status status;
        if (rootCause instanceof EntityNotFoundException || rootCause instanceof NoResultException) {
            status = Response.Status.NOT_FOUND;
        } else if (rootCause instanceof EntityExistsException) {
            status = Response.Status.BAD_REQUEST;
        } else if (PersistenceExceptionMapper.isUniqueViolation(persistenceException)) {
            // A concurrent request has stored the same thing first, e.g. the same vote.
            status = Response.Status.CONFLICT;
        } else {
            status = Response.Status.INTERNAL_SERVER_ERROR;
        }

        return Response
            .status(status)
            .build();
    }

    /**
     * Checks whether a unique or primary key constraint was violated.
     *
     * @param throwable Exception thrown by Hibernate or wrapping one.
     * @return True if any cause is a unique violation.
     */
    public static boolean isUniqueViolation(final Throwable throwable) {
        boolean unique = false;
        for (Throwable cause = throwable; cause != null && !unique; cause = cause.getCause()) {
            unique = cause instanceof ConstraintViolationException violation &&
                     violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE;
        }

        return unique;
    }
}
