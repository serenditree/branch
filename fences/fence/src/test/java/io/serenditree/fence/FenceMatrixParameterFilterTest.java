package io.serenditree.fence;

import io.serenditree.root.rest.transfer.ApiResponse;
import io.vertx.core.http.HttpServerRequest;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FenceMatrixParameterFilterTest {

    private final FenceMatrixParameterFilter filter = new FenceMatrixParameterFilter();

    @ParameterizedTest
    @ValueSource(strings = {
        "/api/v1/user/sign-up;x=1",
        "/api/v1/user/sign-up;",
        "/api/v1/user;x=1/sign-up"
    })
    void rejectTest(String path) {
        final Response response = this.filter.filter(this.buildRequest(path));

        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
        assertEquals(FenceMatrixParameterFilter.MESSAGE, ((ApiResponse) response.getEntity()).getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/api/v1/user/sign-up",
        "/api/v1/user/a%3Bb"
    })
    void proceedTest(String path) {
        assertNull(this.filter.filter(this.buildRequest(path)));
    }

    private HttpServerRequest buildRequest(final String path) {
        final HttpServerRequest request = mock(HttpServerRequest.class);
        when(request.path()).thenReturn(path);

        return request;
    }
}
