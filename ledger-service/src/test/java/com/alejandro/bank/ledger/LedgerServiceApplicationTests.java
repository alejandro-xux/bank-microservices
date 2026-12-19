package com.alejandro.bank.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.test.StepVerifier;

// El esqueleto en sí (BANK-115): el contexto levanta y Flyway (JDBC) migra account y movement,
// legible por R2DBC con el mismo Postgres de PostgresIntegrationTest.
class LedgerServiceApplicationTests extends PostgresIntegrationTest {

	@Autowired
	private DatabaseClient db;

	@Test
	void contextLoadsYFlywayMigroLasTablas() {
		StepVerifier.create(db.sql("SELECT count(*) FROM account").map(row -> row.get(0, Long.class)).one())
				.expectNext(0L)
				.verifyComplete();
	}
}
