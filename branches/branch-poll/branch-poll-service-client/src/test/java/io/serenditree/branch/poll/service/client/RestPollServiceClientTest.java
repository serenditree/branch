package io.serenditree.branch.poll.service.client;

import io.serenditree.branch.poll.model.entities.Poll;
import io.serenditree.fence.authentication.service.api.TokenService;
import jakarta.ws.rs.core.HttpHeaders;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RestPollServiceClientTest {

    @Mock
    TokenService tokenService;

    @Test
    void buildHeadersTest() {
        when(this.tokenService.buildSystemToken("branch-seed")).thenReturn("token");
        final RestPollServiceClient<Poll> client = new RestPollServiceClient<>(
            "localhost:8083/api/v1",
            "branch-seed",
            this.tokenService
        );

        assertEquals(Map.of(HttpHeaders.AUTHORIZATION, "token"), client.buildHeaders());
        client.buildHeaders();
        verify(this.tokenService, times(2)).buildSystemToken("branch-seed");
    }
}
