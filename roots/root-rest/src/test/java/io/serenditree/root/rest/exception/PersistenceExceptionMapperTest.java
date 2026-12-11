package io.serenditree.root.rest.exception;

import jakarta.persistence.EntityExistsException;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.PersistenceException;
import jakarta.ws.rs.core.Response;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PersistenceExceptionMapperTest {

    private final PersistenceExceptionMapper mapper = new PersistenceExceptionMapper();

    @Test
    void uniqueViolationTest() {
        final ConstraintViolationException violation = this.buildViolation(ConstraintKind.UNIQUE);

        assertEquals(Response.Status.CONFLICT.getStatusCode(), this.mapper.toResponse(violation).getStatus());
        // Also when wrapped, e.g. by a failed commit.
        final PersistenceException wrapped = new PersistenceException("Commit failed", violation);
        assertEquals(Response.Status.CONFLICT.getStatusCode(), this.mapper.toResponse(wrapped).getStatus());
        assertTrue(PersistenceExceptionMapper.isUniqueViolation(wrapped));
    }

    @Test
    void otherViolationTest() {
        final ConstraintViolationException violation = this.buildViolation(ConstraintKind.NOT_NULL);

        assertEquals(
            Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(),
            this.mapper.toResponse(violation).getStatus()
        );
        assertFalse(PersistenceExceptionMapper.isUniqueViolation(violation));
        assertFalse(PersistenceExceptionMapper.isUniqueViolation(new IllegalStateException()));
    }

    @Test
    void entityTest() {
        assertEquals(
            Response.Status.NOT_FOUND.getStatusCode(),
            this.mapper.toResponse(new EntityNotFoundException()).getStatus()
        );
        assertEquals(
            Response.Status.BAD_REQUEST.getStatusCode(),
            this.mapper.toResponse(new EntityExistsException()).getStatus()
        );
    }

    private ConstraintViolationException buildViolation(final ConstraintKind kind) {
        return new ConstraintViolationException(
            "could not execute statement",
            new SQLException("duplicate key value violates unique constraint", "23505"),
            "insert into \"FenceRecord\"",
            kind,
            "FenceRecord_pkey"
        );
    }
}
