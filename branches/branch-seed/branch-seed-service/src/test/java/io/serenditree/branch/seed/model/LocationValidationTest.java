package io.serenditree.branch.seed.model;

import io.serenditree.branch.seed.model.entities.Garden;
import io.serenditree.branch.seed.model.entities.Seed;
import io.serenditree.root.data.geo.model.LonLat;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that {@code @Valid} on the location of seeds and gardens applies the bounds of {@link LonLat}.
 */
class LocationValidationTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        validatorFactory = Validation
            .byDefaultProvider()
            .configure()
            .messageInterpolator(new ParameterMessageInterpolator())
            .buildValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        validatorFactory.close();
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // TESTS
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void acceptsLocationOnBounds() {
        Seed seed = new Seed();
        seed.setLocation(new LonLat(-180.0, 90.0));

        assertTrue(validator.validate(seed).isEmpty());
    }

    @Test
    void acceptsMissingLocation() {
        assertTrue(validator.validate(new Seed()).isEmpty());
    }

    @Test
    void rejectsLongitudeOutOfBounds() {
        Seed seed = new Seed();
        seed.setLocation(new LonLat(180.1, 48.21));

        assertEquals(Set.of("location.lon"), this.violatedPaths(validator.validate(seed)));
    }

    @Test
    void rejectsLatitudeOutOfBounds() {
        Garden garden = new Garden();
        garden.setLocation(new LonLat(16.36, -90.1));

        assertEquals(Set.of("location.lat"), this.violatedPaths(validator.validate(garden)));
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SUB
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    private <T> Set<String> violatedPaths(final Set<ConstraintViolation<T>> violations) {
        return violations
            .stream()
            .map(violation -> violation.getPropertyPath().toString())
            .collect(Collectors.toSet());
    }
}
