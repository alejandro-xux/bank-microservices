package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.Map;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

// Endpoint completo con Postgres real (Testcontainers, BANK-114/BANK-116): depósito normal, reintento,
// conflicto de Idempotency-Key, validación y cuenta inexistente
class AccountControllerDepositTest extends PostgresIntegrationTest {

	private static final Long ACCOUNT_ID = 1L;

	@Autowired
	private WebTestClient webTestClient;

	@Autowired
	private DatabaseClient db;

	@BeforeEach
	void cuentaLimpiaConSaldoConocido() {
		db.sql("DELETE FROM movement").fetch().rowsUpdated()
				.then(db.sql("DELETE FROM account").fetch().rowsUpdated())
				.then(db.sql("INSERT INTO account (id, balance, currency) VALUES (:id, 500.00, 'PEN')")
						.bind("id", ACCOUNT_ID).fetch().rowsUpdated())
				.block();
	}

	@Test
	void depositoNuevoQuedaRegistradoYSumaElSaldo() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/accounts/{id}/deposits", ACCOUNT_ID)
				.header("Idempotency-Key", "dep-1")
				.bodyValue(Map.of("amount", "100.00"))
				.exchange()
				.expectStatus().isCreated()
				.expectHeader().doesNotExist("Idempotent-Replayed")
				.expectBody()
				.jsonPath("$.accountId").isEqualTo(1)
				.jsonPath("$.amount").isEqualTo("100.00")
				.jsonPath("$.balanceAfter").isEqualTo("600.00");
	}

	@Test
	void reintentoConLaMismaClaveYElMismoMontoNoVuelveASumar() {
		Map<String, String> body = Map.of("amount", "100.00");

		webTestClient.mutateWith(mockJwt())
				.post().uri("/accounts/{id}/deposits", ACCOUNT_ID)
				.header("Idempotency-Key", "dep-retry")
				.bodyValue(body)
				.exchange()
				.expectStatus().isCreated();

		webTestClient.mutateWith(mockJwt())
				.post().uri("/accounts/{id}/deposits", ACCOUNT_ID)
				.header("Idempotency-Key", "dep-retry")
				.bodyValue(body)
				.exchange()
				.expectStatus().isCreated()
				.expectHeader().valueEquals("Idempotent-Replayed", "true")
				.expectBody()
				.jsonPath("$.balanceAfter").isEqualTo("600.00");

		assertSaldo("600.00");
	}

	@Test
	void mismaClaveConOtroMontoTermina409() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/accounts/{id}/deposits", ACCOUNT_ID)
				.header("Idempotency-Key", "dep-conflict")
				.bodyValue(Map.of("amount", "100.00"))
				.exchange()
				.expectStatus().isCreated();

		webTestClient.mutateWith(mockJwt())
				.post().uri("/accounts/{id}/deposits", ACCOUNT_ID)
				.header("Idempotency-Key", "dep-conflict")
				.bodyValue(Map.of("amount", "200.00"))
				.exchange()
				.expectStatus().isEqualTo(409);

		assertSaldo("600.00");
	}

	@Test
	void sinIdempotencyKeyDevuelve400() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/accounts/{id}/deposits", ACCOUNT_ID)
				.bodyValue(Map.of("amount", "100.00"))
				.exchange()
				.expectStatus().isBadRequest();
	}

	@Test
	void montoNoPositivoDevuelve400() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/accounts/{id}/deposits", ACCOUNT_ID)
				.header("Idempotency-Key", "dep-invalid")
				.bodyValue(Map.of("amount", "0"))
				.exchange()
				.expectStatus().isBadRequest();
	}

	@Test
	void cuentaInexistenteDevuelve404() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/accounts/{id}/deposits", 999999L)
				.header("Idempotency-Key", "dep-404")
				.bodyValue(Map.of("amount", "100.00"))
				.exchange()
				.expectStatus().isNotFound();
	}

	private void assertSaldo(String expected) {
		BigDecimal balance = db.sql("SELECT balance FROM account WHERE id = :id")
				.bind("id", ACCOUNT_ID)
				.map(row -> row.get("balance", BigDecimal.class))
				.one()
				.block();
		org.assertj.core.api.Assertions.assertThat(balance).isEqualByComparingTo(expected);
	}
}
