package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

// Endpoint completo con Postgres real (Testcontainers): saldo actual e historial paginado
class AccountQueriesIntegrationTest extends PostgresIntegrationTest {

	private static final Long ACCOUNT_ID = 1L;

	@Autowired
	private WebTestClient webTestClient;

	@Autowired
	private DatabaseClient db;

	@BeforeEach
	void cuentaConMovimientosConocidos() {
		db.sql("DELETE FROM movement").fetch().rowsUpdated()
				.then(db.sql("DELETE FROM account").fetch().rowsUpdated())
				.then(db.sql("INSERT INTO account (id, balance, currency) VALUES (:id, 500.00, 'PEN')")
						.bind("id", ACCOUNT_ID).fetch().rowsUpdated())
				.then(insertMovement(1, "10.00", "110.00"))
				.then(insertMovement(2, "20.00", "130.00"))
				.then(insertMovement(3, "30.00", "500.00"))
				.block();
	}

	private Mono<Long> insertMovement(int i, String amount, String balanceAfter) {
		return db.sql("INSERT INTO movement (account_id, amount, balance_after, idempotency_key, request_hash) "
						+ "VALUES (:accountId, :amount, :balanceAfter, :key, :hash)")
				.bind("accountId", ACCOUNT_ID)
				.bind("amount", new BigDecimal(amount))
				.bind("balanceAfter", new BigDecimal(balanceAfter))
				.bind("key", "seed-" + i)
				.bind("hash", "seed-hash-" + i)
				.fetch().rowsUpdated();
	}

	@Test
	void findByIdDevuelveElSaldoActual() {
		webTestClient.mutateWith(mockJwt())
				.get().uri("/accounts/{id}", ACCOUNT_ID)
				.exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.id").isEqualTo(1)
				.jsonPath("$.balance").isEqualTo("500.00")
				.jsonPath("$.currency").isEqualTo("PEN");
	}

	@Test
	void findByIdDeCuentaInexistenteDevuelve404() {
		webTestClient.mutateWith(mockJwt())
				.get().uri("/accounts/999999999")
				.exchange()
				.expectStatus().isNotFound();
	}

	@Test
	void movementsDevuelveLaPaginaDelMasRecienteAlMasAntiguo() {
		webTestClient.mutateWith(mockJwt())
				.get().uri("/accounts/{id}/movements?page=0&size=2", ACCOUNT_ID)
				.exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.content.length()").isEqualTo(2)
				.jsonPath("$.content[0].amount").isEqualTo("30.00")
				.jsonPath("$.content[1].amount").isEqualTo("20.00")
				.jsonPath("$.page").isEqualTo(0)
				.jsonPath("$.size").isEqualTo(2)
				.jsonPath("$.totalElements").isEqualTo(3)
				.jsonPath("$.totalPages").isEqualTo(2);
	}

	@Test
	void movementsSegundaPaginaTraeElRestante() {
		webTestClient.mutateWith(mockJwt())
				.get().uri("/accounts/{id}/movements?page=1&size=2", ACCOUNT_ID)
				.exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.content.length()").isEqualTo(1)
				.jsonPath("$.content[0].amount").isEqualTo("10.00");
	}

	@Test
	void movementsDeCuentaInexistenteDevuelve404() {
		webTestClient.mutateWith(mockJwt())
				.get().uri("/accounts/999999999/movements")
				.exchange()
				.expectStatus().isNotFound();
	}

	@Test
	void movementsConSizeFueraDeRangoDevuelve400() {
		webTestClient.mutateWith(mockJwt())
				.get().uri("/accounts/{id}/movements?size=51", ACCOUNT_ID)
				.exchange()
				.expectStatus().isBadRequest();
	}

	@Test
	void movementsConPageNegativaDevuelve400() {
		webTestClient.mutateWith(mockJwt())
				.get().uri("/accounts/{id}/movements?page=-1", ACCOUNT_ID)
				.exchange()
				.expectStatus().isBadRequest();
	}
}
