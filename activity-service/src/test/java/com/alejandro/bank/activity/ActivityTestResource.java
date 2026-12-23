package com.alejandro.bank.activity;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Map;

// Lo que necesitan las pruebas, una vez para toda la suite (como FraudTestResource):
// - PostgreSQL (la misma imagen que docker-compose): la base de la actividad, con el esquema de Flyway
// - una llave RSA propia para firmar los tokens (Tokens), validados con la misma configuración OIDC de producción
// Kafka llega con los consumidores (BANK-125)
public class ActivityTestResource implements QuarkusTestResourceLifecycleManager {

    static final String ISSUER = "https://issuer.pruebas";
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.11-alpine");
    static final KeyPair KEYS = keys();

    @Override
    public Map<String, String> start() {
        POSTGRES.start();
        return Map.of(
                "quarkus.spring-cloud-config.enabled", "false",
                // Las dos caras de la misma base (spike BANK-123): la reactiva no se deriva de la de JDBC
                "quarkus.datasource.jdbc.url", POSTGRES.getJdbcUrl(),
                "quarkus.datasource.reactive.url", "postgresql://" + POSTGRES.getHost() + ":"
                        + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName(),
                "quarkus.datasource.username", POSTGRES.getUsername(),
                "quarkus.datasource.password", POSTGRES.getPassword(),
                "quarkus.oidc.public-key", Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded()),
                "quarkus.oidc.token.issuer", ISSUER,
                "quarkus.oidc.token.audience", "bank-api");
    }

    @Override
    public void stop() {
        POSTGRES.stop();
    }

    private static KeyPair keys() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
