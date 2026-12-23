package com.alejandro.bank.gateway;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// La ruta /api/activity/** (BANK-128) frente al servicio simulado: /api/activity → /activity y /api/activity/stream →
// /activity/stream, con la query intacta, el mismo token y su propio circuito ("activity").
// El stream va por la misma ruta, con circuito y 3 s de timeout: los dos miden hasta los headers, no el cuerpo. La
// prueba del stream con silencios de 4 s lo deja fijado: si alguien agrega un timeout que corte cuerpos, falla
@Testcontainers
class ActivityRouteIntegrationTest extends GatewayIntegrationTestSupport {

    private static final int WINDOW = 4;

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:8.8.3-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void activityRouteProperties(DynamicPropertyRegistry registry) {
        registry.add("REDIS_HOST", redis::getHost);
        registry.add("REDIS_PORT", () -> redis.getMappedPort(6379));
        registry.add("LEDGER_SERVICE_URI", () -> "http://localhost:" + FAKE_CUSTOMERS.getAddress().getPort());
        for (String circuit : new String[] {"activity", "ledger"}) {
            registry.add("resilience4j.circuitbreaker.instances." + circuit + ".sliding-window-size", () -> WINDOW);
            registry.add("resilience4j.circuitbreaker.instances." + circuit + ".minimum-number-of-calls", () -> WINDOW);
        }
    }

    @Autowired
    CircuitBreakerRegistry circuitBreakers;

    String ana;

    @BeforeEach
    void reset() throws Exception {
        circuitBreakers.circuitBreaker("activity").reset();
        circuitBreakers.circuitBreaker("ledger").reset();
        circuitBreakers.circuitBreaker("customers").reset();
        redis.execInContainer("redis-cli", "FLUSHALL");
        ana = token("ana", "ana-local");
    }

    @Test
    void theQueryArrivesWithoutApiPrefixWithItsQueryAndTheSameToken() throws Exception {
        HttpResponse<String> response = get("/api/activity?accountId=abc-123&page=1&size=5", ana);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(RECEIVED).extracting(Received::path).containsExactly("/activity");
        assertThat(RECEIVED.getLast().query()).isEqualTo("accountId=abc-123&page=1&size=5");
        assertThat(RECEIVED.getLast().authorization()).isEqualTo("Bearer " + ana);
    }

    @Test
    void withoutTokenTheGatewayAnswers401AndActivityIsNotCalled() throws Exception {
        assertThat(get("/api/activity?accountId=abc-123", null).statusCode()).isEqualTo(401);
        assertThat(get("/api/activity/stream?accountId=abc-123", null).statusCode()).isEqualTo(401);
        assertThat(RECEIVED).isEmpty();
    }

    // Todo el stream llega, aunque entre evento y evento pasen 4 s y el timeout (response-timeout y time limiter del
    // circuito) sea de 3 s. Para el circuito es UNA llamada exitosa: terminó al llegar los headers
    @Test
    void theStreamCrossesTheGatewayWithoutBeingCut() throws Exception {
        long start = System.nanoTime();
        List<String> data = streamData("/api/activity/stream?accountId=abc-123");

        assertThat(data).containsExactly("{\"n\":1}", "{\"n\":2}", "{\"n\":3}");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThan(STREAM_GAP.multipliedBy(2));
        assertThat(RECEIVED).extracting(Received::path).containsExactly("/activity/stream");
        assertThat(RECEIVED.getLast().query()).isEqualTo("accountId=abc-123");
        assertThat(circuit("activity").getMetrics().getNumberOfSuccessfulCalls()).isEqualTo(1);
        assertThat(circuit("activity").getMetrics().getNumberOfFailedCalls()).isZero();
    }

    // activity responde 503 a propósito cuando accounts no contesta: pasa al cliente tal cual y no abre su circuito
    @Test
    void activitysOwn503DoesNotOpenItsCircuit() throws Exception {
        for (int i = 0; i < WINDOW + 2; i++) {
            assertThat(get("/api/activity?accountId=abc-123&fake=503", ana).statusCode()).isEqualTo(503);
        }
        assertThat(circuit("activity").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(RECEIVED).hasSize(WINDOW + 2);
    }

    // Un 500 sí cuenta: el circuito de activity se abre, y el de ledger sigue cerrado
    @Test
    void anOpenActivityCircuitDoesNotAffectLedger() throws Exception {
        for (int i = 0; i < WINDOW; i++) {
            assertThat(get("/api/activity?accountId=abc-123&fake=500", ana).statusCode()).isEqualTo(503);
        }

        assertThat(circuit("activity").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(circuit("ledger").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(get("/api/ledger/accounts/abc-123", ana).statusCode()).isEqualTo(200);
    }

    private List<String> streamData(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + ana)
                .header("Accept", "text/event-stream")
                .timeout(Duration.ofSeconds(30))
                .build();
        HttpResponse<Stream<String>> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofLines());
        try (Stream<String> lines = response.body()) {
            return lines.filter(line -> line.startsWith("data:")).map(line -> line.substring(5).trim()).toList();
        } catch (RuntimeException cut) {
            return List.of();
        }
    }

    private CircuitBreaker circuit(String name) {
        return circuitBreakers.circuitBreaker(name);
    }
}
