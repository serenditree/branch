package io.serenditree.branch.seed.model;

import io.serenditree.branch.seed.model.filter.SeedFilter;
import io.serenditree.root.data.geo.model.LonLatBounds;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Checks that the bounds of a {@link SeedFilter} are read through the {@code @JsonbCreator} of {@link LonLatBounds}.
 */
class SeedFilterJsonbTest {

    private static final String FILTER = """
        {
          "bounds": {
            "southWest": {"lon": 16.25, "lat": 48.19},
            "northEast": {"lon": 16.46, "lat": 48.22}
          }
        }
        """;

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // TESTS
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    void readsBounds() throws Exception {
        try (Jsonb jsonb = JsonbBuilder.create()) {
            LonLatBounds bounds = jsonb.fromJson(FILTER, SeedFilter.class).getBounds();

            assertEquals(16.25, bounds.getWest());
            assertEquals(48.19, bounds.getSouth());
            assertEquals(16.46, bounds.getEast());
            assertEquals(48.22, bounds.getNorth());
        }
    }
}
