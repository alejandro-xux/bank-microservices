package com.alejandro.bank.ledger;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Base de las pruebas de integración (mismo patrón que accounts-service): un PostgreSQL real,
// compartido por todas las clases que heredan de aquí porque usan el mismo contexto de Spring.
// @ServiceConnection publica a la vez las propiedades JDBC (Flyway) y R2DBC (runtime), spike BANK-114.
@SpringBootTest
@AutoConfigureWebTestClient
public abstract class PostgresIntegrationTest {

	@ServiceConnection
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

	static {
		POSTGRES.start();
	}
}
