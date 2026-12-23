package io.serenditree.fence.extras.janitor.integration;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.smallrye.config.source.yaml.YamlConfigSource;
import jakarta.ws.rs.core.Response.Status;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@EnabledIf("cleanupEnabled")
class FenceJanitorTest {

    static boolean cleanupEnabled() {
        try {
            return Boolean.parseBoolean(
                new YamlConfigSource(
                    Path.of("../../../leaves/leaf-user/src/main/resources/application.yml")
                        .toUri()
                        .toURL()
                ).getValue("serenditree.fence.cleanup.enabled")
            );
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @BeforeAll
    static void beforeAll() {
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
        RestAssured.baseURI = "http://localhost/api/v1/internal/fence";
        RestAssured.port = 8081;
    }

    @Test
    void cleanupTest() {
        String result = given()
            .when()
            .get("cleanup")
            .then()
            .statusCode(Status.OK.getStatusCode())
            .contentType(ContentType.TEXT)
            .extract()
            .asString();

        assertNotNull(result);
        assertEquals("0", result);
    }
}
