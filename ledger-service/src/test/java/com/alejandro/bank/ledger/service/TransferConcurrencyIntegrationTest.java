package com.alejandro.bank.ledger.service;

import com.alejandro.bank.ledger.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Prueba de concurrencia que pide BANK-118: transferencias cruzadas simultáneas entre las mismas dos
// cuentas, contra Postgres real (Testcontainers), no pierden plata ni quedan en deadlock. El lock
// ordenado por id (AccountDao.lock, spike BANK-114) es lo que lo garantiza.
class TransferConcurrencyIntegrationTest extends PostgresIntegrationTest {

	private static final Long ACCOUNT_A = 1L;
	private static final Long ACCOUNT_B = 2L;

	@Autowired
	private TransferService transferService;

	@Autowired
	private DatabaseClient db;

	@BeforeEach
	void cuentasLimpiasConSaldoConocido() {
		db.sql("DELETE FROM movement").fetch().rowsUpdated()
				.then(db.sql("DELETE FROM account").fetch().rowsUpdated())
				.then(db.sql("INSERT INTO account (id, balance, currency) VALUES (:id, 1000.00, 'PEN')")
						.bind("id", ACCOUNT_A).fetch().rowsUpdated())
				.then(db.sql("INSERT INTO account (id, balance, currency) VALUES (:id, 1000.00, 'PEN')")
						.bind("id", ACCOUNT_B).fetch().rowsUpdated())
				.block();
	}

	@Test
	void transferenciasCruzadasConcurrentesNoPierdenPlataNiHacenDeadlock() {
		int perDirection = 20;
		BigDecimal amount = new BigDecimal("10.00");

		List<Mono<TransferService.Result>> calls = new ArrayList<>();
		for (int i = 0; i < perDirection; i++) {
			calls.add(transferService.transfer(ACCOUNT_A, ACCOUNT_B, "conc-ab-" + i, amount));
			calls.add(transferService.transfer(ACCOUNT_B, ACCOUNT_A, "conc-ba-" + i, amount));
		}

		List<TransferService.Result> results = Flux.merge(calls).collectList().block(Duration.ofSeconds(30));

		assertThat(results).hasSize(perDirection * 2);

		BigDecimal balanceA = balanceOf(ACCOUNT_A);
		BigDecimal balanceB = balanceOf(ACCOUNT_B);
		// 20 idas y 20 vueltas del mismo monto: el saldo de cada cuenta vuelve exacto, y el total nunca cambia
		assertThat(balanceA).isEqualByComparingTo("1000.00");
		assertThat(balanceB).isEqualByComparingTo("1000.00");
		assertThat(balanceA.add(balanceB)).isEqualByComparingTo("2000.00");
	}

	private BigDecimal balanceOf(Long accountId) {
		return db.sql("SELECT balance FROM account WHERE id = :id")
				.bind("id", accountId)
				.map(row -> row.get("balance", BigDecimal.class))
				.one()
				.block();
	}
}
