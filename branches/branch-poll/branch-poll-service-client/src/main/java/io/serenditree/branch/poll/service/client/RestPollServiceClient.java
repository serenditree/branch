package io.serenditree.branch.poll.service.client;

import io.serenditree.branch.poll.model.entities.Poll;
import io.serenditree.branch.poll.service.api.PollServiceClient;
import io.serenditree.fence.authentication.service.api.TokenService;
import io.serenditree.root.rest.client.AbstractClientRest;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.HttpHeaders;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.List;
import java.util.Map;

/**
 * REST Poll client to interact with the poll service.
 *
 * @param <T> {@link Poll}
 */
@Dependent
public class RestPollServiceClient<T> extends AbstractClientRest<Poll> implements PollServiceClient {

    private final String endpoint;
    private final String service;
    private final TokenService tokenService;

    @Inject
    public RestPollServiceClient(
        @ConfigProperty(name = "serenditree.endpoint.poll", defaultValue = "branch-poll:8080/api/v1") String endpoint,
        @ConfigProperty(name = "serenditree.service") String service,
        TokenService tokenService
    ) {
        this.endpoint = endpoint;
        this.service = service;
        this.tokenService = tokenService;
    }

    /**
     * Persists the given polls.
     *
     * @param polls Polls to persist.
     * @return List of persisted polls.
     */
    @Override
    public List<Poll> create(List<Poll> polls) {
        return this.post(polls, "http://" + this.endpoint + "/internal/poll/create");
    }

    /**
     * Retrieves all polls of a user for a data export.
     *
     * @param userId ID of the user.
     * @return JSON array of polls, as the poll service sends it.
     */
    @Override
    public String export(Long userId) {
        return this.getJson("http://" + this.endpoint + "/internal/poll/export/" + userId);
    }

    /**
     * The internal poll endpoint takes system tokens only. A new one for each call.
     *
     * @return Authorization header with a system token.
     */
    @Override
    protected Map<String, Object> buildHeaders() {
        return Map.of(HttpHeaders.AUTHORIZATION, this.tokenService.buildSystemToken(this.service));
    }
}
