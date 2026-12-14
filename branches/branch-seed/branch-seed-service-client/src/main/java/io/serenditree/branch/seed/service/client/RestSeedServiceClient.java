package io.serenditree.branch.seed.service.client;

import io.serenditree.branch.seed.model.entities.Seed;
import io.serenditree.branch.seed.service.api.SeedServiceClient;
import io.serenditree.fence.authentication.service.api.TokenService;
import io.serenditree.root.rest.client.AbstractClientRest;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.HttpHeaders;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Map;

/**
 * REST client to interact with the seed service.
 */
@Dependent
public class RestSeedServiceClient extends AbstractClientRest<Seed> implements SeedServiceClient {

    private final String endpoint;
    private final String service;
    private final TokenService tokenService;

    @Inject
    public RestSeedServiceClient(
        @ConfigProperty(name = "serenditree.endpoint.seed", defaultValue = "branch-seed:8080/api/v1") String endpoint,
        @ConfigProperty(name = "serenditree.service") String service,
        TokenService tokenService
    ) {
        this.endpoint = endpoint;
        this.service = service;
        this.tokenService = tokenService;
    }

    /**
     * Retrieves all seeds of a user for a data export.
     *
     * @param userId ID of the user.
     * @return JSON array of seeds, as the seed service sends it.
     */
    @Override
    public String exportSeeds(Long userId) {
        return this.getJson("http://" + this.endpoint + "/internal/seed/export/" + userId);
    }

    /**
     * Retrieves all gardens of a user for a data export.
     *
     * @param userId ID of the user.
     * @return JSON array of gardens, as the seed service sends it.
     */
    @Override
    public String exportGardens(Long userId) {
        return this.getJson("http://" + this.endpoint + "/internal/garden/export/" + userId);
    }

    /**
     * The internal seed endpoints take system tokens only. A new one for each call.
     *
     * @return Authorization header with a system token.
     */
    @Override
    protected Map<String, Object> buildHeaders() {
        return Map.of(HttpHeaders.AUTHORIZATION, this.tokenService.buildSystemToken(this.service));
    }
}
