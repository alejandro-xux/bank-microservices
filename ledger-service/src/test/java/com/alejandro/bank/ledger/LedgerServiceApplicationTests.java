package com.alejandro.bank.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import reactor.test.StepVerifier;

// El esqueleto en sí (BANK-115): el contexto levanta, Flyway (JDBC) migra account y movement, y
// se puede leer la tabla por R2DBC con el mismo @ServiceConnection que validó el spike BANK-114.
@SpringBootTest
class LedgerServiceApplicationTests {

	@ServiceConnection
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

	static {
		POSTGRES.start();
	}

	@Autowired
	private DatabaseClient db;

	@Test
	void contextLoadsYFlywayMigroLasTablas() {
		StepVerifier.create(db.sql("SELECT count(*) FROM account").map(row -> row.get(0, Long.class)).one())
				.expectNext(0L)
				.verifyComplete();
	}
}
