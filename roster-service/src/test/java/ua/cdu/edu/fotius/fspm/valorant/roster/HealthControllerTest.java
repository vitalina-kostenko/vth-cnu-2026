package ua.cdu.edu.fotius.fspm.valorant.roster;

import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@MicronautTest
@DisplayName("GIVEN roster-service is running")
class HealthControllerTest {

    @Inject
    @Client("/")
    HttpClient client;

    @Test
    @DisplayName("WHEN GET /api/v1/health THEN 200 OK with status UP")
    void testHealthReturns200() {
        var res = client.toBlocking().exchange(HttpRequest.GET("/api/v1/health"), String.class);
        assertEquals(HttpStatus.OK, res.getStatus());
        String body = res.body();
        assertNotNull(body);
        assertTrue(body.contains("\"status\":\"UP\""), "Expected status UP, got: " + body);
        assertTrue(body.contains("\"service\":\"roster-service\""), "Expected service name, got: " + body);
        assertTrue(body.contains("\"database\":\"UP\""), "Expected database UP, got: " + body);
    }

    @Test
    @DisplayName("WHEN /health is called WITHOUT a Bearer token THEN it is still public (not 401)")
    void testHealthIsPublic() {
        var res = client.toBlocking().exchange(HttpRequest.GET("/api/v1/health"), String.class);
        assertNotEquals(HttpStatus.UNAUTHORIZED, res.getStatus());
        assertEquals(HttpStatus.OK, res.getStatus());
    }
}
