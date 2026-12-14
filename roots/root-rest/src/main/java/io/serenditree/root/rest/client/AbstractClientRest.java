package io.serenditree.root.rest.client;

import jakarta.ws.rs.client.*;
import jakarta.ws.rs.core.GenericType;
import jakarta.ws.rs.core.MediaType;

import java.lang.reflect.ParameterizedType;
import java.util.List;
import java.util.Map;

public abstract class AbstractClientRest<T> {

    private final Client client = ClientBuilder.newClient();
    private final Class<T> entityType;

    @SuppressWarnings("unchecked")
    protected AbstractClientRest() {
        ParameterizedType genericSuperclass = (ParameterizedType) this.getClass().getGenericSuperclass();
        this.entityType = (Class<T>) genericSuperclass.getActualTypeArguments()[0];
    }

    protected T post(T request, String target) {

        return this
            .request(this.client.target(target), MediaType.APPLICATION_JSON_TYPE)
            .post(Entity.json(request), this.entityType);
    }

    protected List<T> post(List<T> request, String target) {

        return this
            .request(this.client.target(target), MediaType.APPLICATION_JSON_TYPE)
            .post(Entity.json(request), new GenericType<List<T>>() {});
    }

    protected String getJson(String target) {

        return this
            .request(this.client.target(target), MediaType.APPLICATION_JSON_TYPE)
            .get(String.class);
    }

    protected Map<String, Object> buildHeaders() {
        return Map.of();
    }

    private Invocation.Builder request(final WebTarget target, final MediaType... acceptedTypes) {
        final Invocation.Builder request = target.request(acceptedTypes);
        this.buildHeaders().forEach(request::header);

        return request;
    }
}
