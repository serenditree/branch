package io.serenditree.leaf.user.integration;

import io.restassured.RestAssured;
import io.restassured.config.ObjectMapperConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.http.Cookie;
import io.restassured.http.Header;
import io.restassured.http.Headers;
import io.restassured.mapper.ObjectMapperType;
import io.restassured.response.Response;
import io.serenditree.branch.user.model.entities.User;
import io.serenditree.fence.model.FenceHeaders;
import io.serenditree.fence.model.enums.RoleType;
import io.serenditree.root.test.authentication.Authenticator;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response.Status;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class UserLeafTest {

    static final String USERNAME = UUID.randomUUID().toString().substring(1, 20);
    static final String PASSWORD = UUID.randomUUID().toString();
    static final Headers FENCE_HEADERS = new Headers(
        new Header(FenceHeaders.USERNAME, USERNAME),
        new Header(FenceHeaders.PASSWORD, PASSWORD)
    );

    static Long userId;
    static Header fenceHeader;

    @BeforeAll
    static void beforeAll() {
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
        RestAssured.baseURI = "http://localhost/api/v1/user";
        RestAssured.port = 8081;
        RestAssured.config = RestAssuredConfig
            .config()
            .objectMapperConfig(
                ObjectMapperConfig
                    .objectMapperConfig()
                    .defaultObjectMapperType(ObjectMapperType.JSONB)
            );
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SIGN UP
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    @Order(1)
    void signUp() {
        Response response = given()
            .headers(FENCE_HEADERS)
            .when()
            .post("sign-up")
            .then()
            .statusCode(Status.CREATED.getStatusCode())
            .header(FenceHeaders.USERNAME, equalTo(USERNAME))
            .header(FenceHeaders.ID, not(blankOrNullString()))
            // Only in the cookie, where scripts cannot read it.
            .header(HttpHeaders.AUTHORIZATION, nullValue())
            .extract()
            .response();
        userId = Long.parseLong(response.getHeader(FenceHeaders.ID));

        Cookie cookie = response.getDetailedCookie(FenceHeaders.SESSION_COOKIE);
        assertThat(cookie.getValue(), not(blankOrNullString()));
        assertThat(cookie.isHttpOnly(), is(true));
        assertThat(cookie.isSecured(), is(true));
        assertThat(cookie.getSameSite(), equalToIgnoringCase("Strict"));
        assertThat(cookie.getPath(), equalTo("/"));
        assertThat(cookie.getMaxAge(), equalTo(24 * 60 * 60L));
        fenceHeader = new Header(HttpHeaders.AUTHORIZATION, cookie.getValue());
    }

    @ParameterizedTest
    @MethodSource("signUpHeadersSource")
    @Order(2)
    void signUpInvalid(Headers headers, Status expectedStatus) {
        given()
            .headers(headers)
            .when()
            .post("sign-up")
            .then()
            .statusCode(expectedStatus.getStatusCode())
            .header(FenceHeaders.USERNAME, nullValue())
            .header(FenceHeaders.ID, nullValue())
            .header(HttpHeaders.SET_COOKIE, nullValue());
    }

    /**
     * Matrix parameters would bypass the rate limit of the gateway.
     */
    @ParameterizedTest
    @ValueSource(strings = {"sign-up;x=1", "sign-up;", ";x=1/sign-up"})
    @Order(2)
    void signUpMatrixParameters(String path) {
        given()
            .urlEncodingEnabled(false)
            .headers(FENCE_HEADERS)
            .when()
            .post(path)
            .then()
            .statusCode(Status.BAD_REQUEST.getStatusCode())
            .body("message", equalTo("Matrix parameters are not supported."));
    }

    static Stream<Arguments> signUpHeadersSource() {
        return Stream.of(
            // Already exists.
            Arguments.of(
                FENCE_HEADERS,
                Status.CONFLICT
            ),
            // Missing username or password.
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.PASSWORD, PASSWORD)
                ),
                Status.BAD_REQUEST
            ),
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, UUID.randomUUID().toString().substring(0, 20))
                ),
                Status.BAD_REQUEST
            ),
            // Weak password.
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, UUID.randomUUID().toString()),
                    new Header(FenceHeaders.PASSWORD, "password")
                ),
                Status.BAD_REQUEST
            ),
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, UUID.randomUUID().toString()),
                    new Header(FenceHeaders.PASSWORD, "word-list")
                ),
                Status.BAD_REQUEST
            ),
            // Invalid email
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, UUID.randomUUID().toString()),
                    new Header(FenceHeaders.PASSWORD, PASSWORD),
                    new Header(FenceHeaders.EMAIL, "invalid")
                ),
                Status.BAD_REQUEST
            ),
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, UUID.randomUUID().toString()),
                    new Header(FenceHeaders.PASSWORD, PASSWORD),
                    new Header(FenceHeaders.EMAIL, "invalid@")
                ),
                Status.BAD_REQUEST
            ),
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, UUID.randomUUID().toString()),
                    new Header(FenceHeaders.PASSWORD, PASSWORD),
                    new Header(FenceHeaders.EMAIL, "invalid@email")
                ),
                Status.BAD_REQUEST
            ),
            // Email longer than its column.
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, UUID.randomUUID().toString().substring(0, 20)),
                    new Header(FenceHeaders.PASSWORD, PASSWORD),
                    new Header(FenceHeaders.EMAIL, "x".repeat(250) + "@domain.com")
                ),
                Status.BAD_REQUEST
            ),
            // Username too long.
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, "x".repeat(21)),
                    new Header(FenceHeaders.PASSWORD, PASSWORD)
                ),
                Status.BAD_REQUEST
            )
        );
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // SIGN IN
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    @Order(3)
    void signIn() {
        given()
            .headers(FENCE_HEADERS)
            .when()
            .post("sign-in")
            .then()
            .statusCode(Status.OK.getStatusCode())
            .header(FenceHeaders.USERNAME, equalTo(USERNAME))
            .header(FenceHeaders.ID, equalTo(userId.toString()))
            .cookie(FenceHeaders.SESSION_COOKIE, not(blankOrNullString()));
    }

    @Test
    @Order(3)
    void sessionCookie() {
        // The cookie counts only with the custom header, which other sites cannot send without a CORS preflight.
        given()
            .cookie(FenceHeaders.SESSION_COOKIE, fenceHeader.getValue())
            .header(FenceHeaders.REQUESTED_WITH, "test")
            .when()
            .get("verify/providers")
            .then()
            .statusCode(Status.OK.getStatusCode());
        given()
            .cookie(FenceHeaders.SESSION_COOKIE, fenceHeader.getValue())
            .when()
            .get("verify/providers")
            .then()
            .statusCode(Status.UNAUTHORIZED.getStatusCode());
    }

    @Test
    @Order(3)
    void signOut() {
        Cookie cookie = given()
            .when()
            .post("sign-out")
            .then()
            .statusCode(Status.NO_CONTENT.getStatusCode())
            .extract()
            .detailedCookie(FenceHeaders.SESSION_COOKIE);

        // Expires the cookie at once.
        assertThat(cookie.getValue(), emptyOrNullString());
        assertThat(cookie.getMaxAge(), equalTo(0L));
    }

    @ParameterizedTest
    @MethodSource("signInHeadersSource")
    @Order(3)
    void signInWrongUsernameOrPassword(Headers headers, Status expectedStatus, String expectedMessage) {
        given()
            .headers(headers)
            .when()
            .post("sign-in")
            .then()
            .statusCode(expectedStatus.getStatusCode())
            .header(HttpHeaders.SET_COOKIE, nullValue())
            .body("message", equalTo(expectedMessage));
    }

    static Stream<Arguments> signInHeadersSource() {
        return Stream.of(
            // Wrong username.
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, USERNAME.substring(1)),
                    new Header(FenceHeaders.PASSWORD, PASSWORD)
                ),
                Status.UNAUTHORIZED,
                "Unknown username."
            ),
            // Wrong password.
            Arguments.of(
                new Headers(
                    new Header(FenceHeaders.USERNAME, USERNAME),
                    new Header(FenceHeaders.PASSWORD, USERNAME)
                ),
                Status.UNAUTHORIZED,
                "Wrong password."
            )
        );
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // RETRIEVE BY USERNAME
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @ParameterizedTest
    @MethodSource("usernameSource")
    @Order(4)
    void retrieveByUsername(String username, Status expectedStatus) {
        io.restassured.response.Response response = given()
            .pathParam("username", username)
            .when()
            .get("{username}")
            .then()
            .statusCode(expectedStatus.getStatusCode())
            .extract()
            .response();

        if (expectedStatus == Status.OK) {
            User user = response.as(User.class);
            assertThat(user.getId(), equalTo(userId));
            assertThat(user.getUsername(), equalTo(USERNAME));
            assertThat(user.getPassword(), nullValue());
            assertThat(user.getRoles(), iterableWithSize(1));
            assertThat(user.getRoles().iterator().next().getRoleType(), equalTo(RoleType.USER));
        }
    }

    static Stream<Arguments> usernameSource() {
        return Stream.of(
            Arguments.of(USERNAME, Status.OK),
            Arguments.of(USERNAME.substring(1), Status.NOT_FOUND)
        );
    }

    @Test
    @Order(7)
    void retrieveByUsernameNotFound() {
        given()
            .pathParam("username", USERNAME)
            .when()
            .get("{username}")
            .then()
            .statusCode(Status.NOT_FOUND.getStatusCode());
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // RETRIEVE BY SUBSTRING
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @ParameterizedTest
    @MethodSource("substringSource")
    @Order(5)
    void retrieveBySubstring(String substring, Status expectedStatus) {
        given()
            .pathParam("substring", substring)
            .when()
            .get("retrieve/{substring}")
            .then()
            .statusCode(expectedStatus.getStatusCode())
            .contentType(ContentType.JSON)
            .body("$", expectedStatus == Status.OK ? iterableWithSize(1) : iterableWithSize(0));
    }

    static Stream<Arguments> substringSource() {
        return Stream.of(
            Arguments.of(USERNAME.substring(0, 2), Status.OK),
            Arguments.of(USERNAME.substring(1), Status.NOT_FOUND)
        );
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // EXPORT
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @Test
    @Order(5)
    void export() throws IOException {
        final byte[] archive = given()
            .header(fenceHeader)
            .when()
            .get("export/zip")
            .then()
            .statusCode(Status.OK.getStatusCode())
            .contentType("application/zip")
            .header(HttpHeaders.CACHE_CONTROL, containsString("no-store"))
            .header(HttpHeaders.CONTENT_DISPOSITION, startsWith("attachment"))
            .extract()
            .asByteArray();

        final Map<String, String> files = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                files.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(files.keySet(), containsInAnyOrder("user.json", "seeds.json", "gardens.json", "polls.json"));
        assertThat(files.get("user.json"), containsString(USERNAME));
        assertThat(files.get("user.json"), not(containsString("password")));
        assertThat(files.get("seeds.json"), equalTo("[]"));

        // Twice a week.
        given()
            .header(fenceHeader)
            .when()
            .get("export/zip")
            .then()
            .statusCode(Status.OK.getStatusCode());
        given()
            .header(fenceHeader)
            .when()
            .get("export/zip")
            .then()
            .statusCode(Status.FORBIDDEN.getStatusCode());
    }

    @Test
    @Order(5)
    void exportUnauthorized() {
        given()
            .header(Authenticator.NOOP_HEADER)
            .when()
            .get("export/zip")
            .then()
            .statusCode(Status.UNAUTHORIZED.getStatusCode());
    }

    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    // DELETE
    // /////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    @ParameterizedTest
    @MethodSource("deleteSource")
    @Order(6)
    void delete(Header header, Status expectedStatus) {
        given()
            .header(header)
            .queryParam("includeContributions", false)
            .when()
            .delete()
            .then()
            .statusCode(expectedStatus.getStatusCode());
    }

    static Stream<Arguments> deleteSource() {
        return Stream.of(
            Arguments.of(Authenticator.NOOP_HEADER, Status.UNAUTHORIZED),
            Arguments.of(fenceHeader, Status.OK),
            // The CRUD record of the sign-up is gone, although the token is still valid.
            Arguments.of(fenceHeader, Status.FORBIDDEN)
        );
    }
}
