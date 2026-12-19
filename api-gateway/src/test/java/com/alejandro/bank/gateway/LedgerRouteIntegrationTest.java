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

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Ruta /api/ledger/** (BANK-120) frente al servicio simulado: enruta con StripPrefix=2 (quita /api y
// /ledger, a diferencia de accounts/customers que solo quitan /api: su recurso externo "ledger" no es el
// nombre de ningún path propio de ledger-service, que sigue siendo /accounts/** y /transfers), reenvía
// token e Idempotency-Key, y tiene su propio balde de rate limit y su propio circuito
@Testcontainers
class LedgerRouteIntegrationTest extends GatewayIntegrationTestSupport {

	private static final int WINDOW = 4;
	private static final int BURST = 10;

	@Container
	static GenericContainer<?> redis = new GenericContainer<>("redis:8.8.3-alpine").withExposedPorts(6379);

	@DynamicPropertySource
	static void ledgerRouteProperties(DynamicPropertyRegistry registry) {
		registry.add("REDIS_HOST", redis::getHost);
		registry.add("REDIS_PORT", () -> redis.getMappedPort(6379));
		registry.add("LEDGER_SERVICE_URI", () -> "http://localhost:" + FAKE_CUSTOMERS.getAddress().getPort());
		registry.add("RATE_LIMIT_REPLENISH", () -> 1);
		registry.add("RATE_LIMIT_BURST", () -> BURST);
		for (String circuit : new String[] {"customers", "ledger"}) {
			registry.add("resilience4j.circuitbreaker.instances." + circuit + ".sliding-window-size", () -> WINDOW);
			registry.add("resilience4j.circuitbreaker.instances." + circuit + ".minimum-number-of-calls", () -> WINDOW);
		}
	}

	@Autowired
	CircuitBreakerRegistry circuitBreakers;

	String ana;

	@BeforeEach
	void reset() throws Exception {
		circuitBreakers.circuitBreaker("customers").reset();
		circuitBreakers.circuitBreaker("ledger").reset();
		redis.execInContainer("redis-cli", "FLUSHALL");
		ana = token("ana", "ana-local");
	}

	@Test
	void ledgerPathsArriveWithoutApiAndLedgerPrefixesAndWithTheSameToken() throws Exception {
		HttpResponse<String> response = get("/api/ledger/accounts/abc-123", ana);
		assertThat(response.statusCode()).isEqualTo(200);

		assertThat(RECEIVED).extracting(Received::path).containsExactly("/accounts/abc-123");
		assertThat(RECEIVED).extracting(Received::authorization).containsOnly("Bearer " + ana);
	}

	@Test
	void transfersCarryTheIdempotencyKeyBothWays() throws Exception {
		String key = UUID.randomUUID().toString();

		HttpResponse<String> response = post("/api/ledger/transfers", ana, key, "{\"amount\":\"10.00\"}");

		assertThat(response.statusCode()).isEqualTo(201);
		assertThat(response.headers().firstValue("Idempotent-Replayed")).hasValue("true");
		assertThat(RECEIVED.getLast().path()).isEqualTo("/transfers");
		assertThat(RECEIVED.getLast().idempotencyKey()).isEqualTo(key);
	}

	@Test
	void withoutTokenTheGatewayAnswers401AndLedgerIsNotCalled() throws Exception {
		assertThat(get("/api/ledger/accounts/abc-123", null).statusCode()).isEqualTo(401);
		assertThat(RECEIVED).isEmpty();
	}

	@Test
	void anOpenLedgerCircuitDoesNotAffectCustomers() throws Exception {
		for (int i = 0; i < WINDOW; i++) {
			// El 500 de FAKE_CUSTOMERS cuenta como fallo y dispara el fallback, que responde 503
			assertThat(get("/api/ledger/error", ana).statusCode()).isEqualTo(503);
		}

		assertThat(circuit("ledger").getState()).isEqualTo(CircuitBreaker.State.OPEN);
		assertThat(circuit("customers").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
		assertThat(get("/api/customers/me", ana).statusCode()).isEqualTo(200);
	}

	@Test
	void eachRouteHasItsOwnRateLimitBucket() throws Exception {
		int status = 200;
		for (int i = 0; i < BURST + 3 && status != 429; i++) {
			status = get("/api/customers/me", ana).statusCode();
		}
		assertThat(status).isEqualTo(429);

		assertThat(get("/api/ledger/accounts/abc-123", ana).statusCode()).isEqualTo(200);
	}

	private CircuitBreaker circuit(String name) {
		return circuitBreakers.circuitBreaker(name);
	}
}
