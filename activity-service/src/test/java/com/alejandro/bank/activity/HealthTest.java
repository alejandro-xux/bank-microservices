package com.alejandro.bank.activity;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

// Las rutas que usan el HEALTHCHECK de la imagen y los scripts van sin token; todo lo demás pide un token válido
@QuarkusTest
@QuarkusTestResource(ActivityTestResource.class)
public class HealthTest {

    @Test
    void readinessIsUpAndChecksBothFacesOfTheDatabaseAndKafka() {
        // La misma base por JDBC (Flyway) y por el cliente reactivo (el resto del servicio, spike BANK-123), y los
        // consumidores de Kafka (BANK-125)
        given().when().get("/actuator/health/readiness").then()
                .statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.name", hasItem("Database connections health check"))
                .body("checks.name", hasItem("Reactive PostgreSQL connections health check"))
                .body("checks.name", hasItem("SmallRye Reactive Messaging - readiness check"));
    }

    @Test
    void livenessIsUpWithoutToken() {
        given().when().get("/actuator/health/liveness").then().statusCode(200).body("status", equalTo("UP"));
    }

    @Test
    void anythingElseNeedsAToken() {
        given().when().get("/activity").then().statusCode(401);
    }

    @Test
    void aValidTokenPassesTheCheck() {
        // GET /activity llega en BANK-126: con un token válido la respuesta es 404, no 401
        given().header("Authorization", Tokens.admin()).when().get("/activity").then().statusCode(404);
    }
}
