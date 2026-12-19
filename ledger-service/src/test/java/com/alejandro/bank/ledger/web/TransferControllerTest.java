package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.math.BigDecimal;
import java.util.Map;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

// Endpoint completo con Postgres real (Testcontainers): transferencia normal, reintento, conflicto,
// fondos insuficientes, misma cuenta y cuenta inexistente
class TransferControllerTest extends PostgresIntegrationTest {

	private static final Long ACCOUNT_A = 1L;
	private static final Long ACCOUNT_B = 2L;

	@Autowired
	private WebTestClient webTestClient;

	@Autowired
	private DatabaseClient db;

	@BeforeEach
	void cuentasLimpiasConSaldoConocido() {
		db.sql("DELETE FROM movement").fetch().rowsUpdated()
				.then(db.sql("DELETE FROM account").fetch().rowsUpdated())
				.then(db.sql("INSERT INTO account (id, balance, currency) VALUES (:id, 500.00, 'PEN')")
						.bind("id", ACCOUNT_A).fetch().rowsUpdated())
				.then(db.sql("INSERT INTO account (id, balance, currency) VALUES (:id, 100.00, 'PEN')")
						.bind("id", ACCOUNT_B).fetch().rowsUpdated())
				.block();
	}

	@Test
	void transferenciaNuevaMueveElDineroEntreLasDosCuentas() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/transfers")
				.header("Idempotency-Key", "tx-1")
				.bodyValue(Map.of("fromAccountId", ACCOUNT_A, "toAccountId", ACCOUNT_B, "amount", "50.00"))
				.exchange()
				.expectStatus().isCreated()
				.expectHeader().doesNotExist("Idempotent-Replayed")
				.expectBody()
				.jsonPath("$.fromAccountId").isEqualTo(1)
				.jsonPath("$.toAccountId").isEqualTo(2)
				.jsonPath("$.fromBalanceAfter").isEqualTo("450.00")
				.jsonPath("$.toBalanceAfter").isEqualTo("150.00");
	}

	@Test
	void reintentoConLaMismaClaveYElMismoMontoNoVuelveAMoverPlata() {
		Map<String, Object> body = Map.of("fromAccountId", ACCOUNT_A, "toAccountId", ACCOUNT_B, "amount", "50.00");

		webTestClient.mutateWith(mockJwt())
				.post().uri("/transfers")
				.header("Idempotency-Key", "tx-retry")
				.bodyValue(body)
				.exchange()
				.expectStatus().isCreated();

		webTestClient.mutateWith(mockJwt())
				.post().uri("/transfers")
				.header("Idempotency-Key", "tx-retry")
				.bodyValue(body)
				.exchange()
				.expectStatus().isCreated()
				.expectHeader().valueEquals("Idempotent-Replayed", "true")
				.expectBody()
				.jsonPath("$.fromBalanceAfter").isEqualTo("450.00")
				.jsonPath("$.toBalanceAfter").isEqualTo("150.00");
	}

	@Test
	void mismaClaveConOtroMontoTermina409() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/transfers")
				.header("Idempotency-Key", "tx-conflict")
				.bodyValue(Map.of("fromAccountId", ACCOUNT_A, "toAccountId", ACCOUNT_B, "amount", "50.00"))
				.exchange()
				.expectStatus().isCreated();

		webTestClient.mutateWith(mockJwt())
				.post().uri("/transfers")
				.header("Idempotency-Key", "tx-conflict")
				.bodyValue(Map.of("fromAccountId", ACCOUNT_A, "toAccountId", ACCOUNT_B, "amount", "99.00"))
				.exchange()
				.expectStatus().isEqualTo(409);
	}

	@Test
	void fondosInsuficientesDevuelve422() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/transfers")
				.header("Idempotency-Key", "tx-insufficient")
				.bodyValue(Map.of("fromAccountId", ACCOUNT_B, "toAccountId", ACCOUNT_A, "amount", "99999.00"))
				.exchange()
				.expectStatus().isEqualTo(422);
	}

	@Test
	void mismaCuentaDeOrigenYDestinoDevuelve400() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/transfers")
				.header("Idempotency-Key", "tx-same")
				.bodyValue(Map.of("fromAccountId", ACCOUNT_A, "toAccountId", ACCOUNT_A, "amount", "10.00"))
				.exchange()
				.expectStatus().isBadRequest();
	}

	@Test
	void cuentaDestinoInexistenteDevuelve404() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/transfers")
				.header("Idempotency-Key", "tx-404")
				.bodyValue(Map.of("fromAccountId", ACCOUNT_A, "toAccountId", 999999, "amount", "10.00"))
				.exchange()
				.expectStatus().isNotFound();
	}

	@Test
	void sinIdempotencyKeyDevuelve400() {
		webTestClient.mutateWith(mockJwt())
				.post().uri("/transfers")
				.bodyValue(Map.of("fromAccountId", ACCOUNT_A, "toAccountId", ACCOUNT_B, "amount", "10.00"))
				.exchange()
				.expectStatus().isBadRequest();
	}
}
