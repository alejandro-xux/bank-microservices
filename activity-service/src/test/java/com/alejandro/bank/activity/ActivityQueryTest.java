package com.alejandro.bank.activity;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;

// GET /activity de punta a punta (BANK-126): PostgreSQL real (Testcontainers), tokens firmados y un accounts de mentira
// (FakeAccounts) que decide si la cuenta es del cliente. Cada prueba usa una cuenta nueva: no se pisan entre ellas
@QuarkusTest
@QuarkusTestResource(ActivityTestResource.class)
class ActivityQueryTest {

    private static final Instant BASE = Instant.parse("2026-12-20T10:00:00Z");

    @Test
    void anAdminSeesAnyAccountNewestFirstWithoutAskingAccounts() throws SQLException {
        UUID account = UUID.randomUUID();
        insert(account, "TRANSFER_OUT", 1);
        insert(account, "TRANSFER_IN", 3);
        insert(account, "FRAUD_ALERT", 2);

        given().header("Authorization", Tokens.admin()).queryParam("accountId", account.toString())
                .when().get("/activity")
                .then().statusCode(200)
                .body("items.type", contains("TRANSFER_IN", "FRAUD_ALERT", "TRANSFER_OUT"))
                .body("items[0].amount", equalTo("150.25"))
                .body("items[0].currency", equalTo("PEN"))
                .body("items[0].occurredAt", equalTo("2026-12-20T10:03:00Z"))
                .body("page", equalTo(0)).body("size", equalTo(20))
                .body("totalElements", equalTo(3)).body("totalPages", equalTo(1));

        assertThat(FakeAccounts.callsFor(account)).isEmpty();
    }

    @Test
    void pagesCarryTheTotal() throws SQLException {
        UUID account = UUID.randomUUID();
        for (int minute = 1; minute <= 5; minute++) {
            insert(account, "TRANSFER_OUT", minute);
        }

        // Página 1 de tamaño 2: la 3.ª y la 4.ª más recientes (minutos 3 y 2)
        given().header("Authorization", Tokens.admin())
                .queryParam("accountId", account.toString()).queryParam("page", 1).queryParam("size", 2)
                .when().get("/activity")
                .then().statusCode(200)
                .body("items.occurredAt", contains("2026-12-20T10:03:00Z", "2026-12-20T10:02:00Z"))
                .body("totalElements", equalTo(5)).body("totalPages", equalTo(3));
    }

    @Test
    void anAccountWithoutActivityGivesAnEmptyPage() {
        given().header("Authorization", Tokens.admin()).queryParam("accountId", UUID.randomUUID().toString())
                .when().get("/activity")
                .then().statusCode(200)
                .body("items", empty()).body("totalElements", equalTo(0)).body("totalPages", equalTo(0));
    }

    // accounts recibe el MISMO token del cliente: aplica su propia regla del dueño
    @Test
    void aCustomerSeesTheirOwnAccount() throws SQLException {
        UUID account = UUID.randomUUID();
        insert(account, "TRANSFER_IN", 1);
        FakeAccounts.respond(account, 200);
        String token = Tokens.customer();

        given().header("Authorization", token).queryParam("accountId", account.toString())
                .when().get("/activity")
                .then().statusCode(200).body("totalElements", equalTo(1));

        assertThat(FakeAccounts.callsFor(account)).extracting(FakeAccounts.Call::authorization)
                .containsExactly(token);
    }

    // Ajena (403) o inexistente (404) para accounts: el mismo 403, sin revelar qué ids existen
    @ParameterizedTest
    @CsvSource({"403", "404"})
    void aCustomerCannotSeeSomeoneElsesAccount(int accountsAnswer) throws SQLException {
        UUID account = UUID.randomUUID();
        insert(account, "TRANSFER_IN", 1);
        FakeAccounts.respond(account, accountsAnswer);

        given().header("Authorization", Tokens.customer()).queryParam("accountId", account.toString())
                .when().get("/activity")
                .then().statusCode(403)
                .contentType("application/problem+json")
                .body("title", equalTo("Acceso denegado"))
                .body("instance", equalTo("/activity"));
    }

    // Sin la respuesta de accounts no se puede decidir: 503, nunca se abre la puerta por las dudas
    @Test
    void ifAccountsFailsTheAnswerIs503() {
        UUID account = UUID.randomUUID();
        FakeAccounts.respond(account, 500);

        given().header("Authorization", Tokens.customer()).queryParam("accountId", account.toString())
                .when().get("/activity")
                .then().statusCode(503).body("title", equalTo("Servicio no disponible"));
    }

    @Test
    void ifAccountsDoesNotAnswerTheTimeoutGives503() {
        UUID account = UUID.randomUUID();
        FakeAccounts.hang(account);

        given().header("Authorization", Tokens.customer()).queryParam("accountId", account.toString())
                .when().get("/activity")
                .then().statusCode(503);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "                                     | 0  | 20 | accountId",
            "no-es-uuid                           | 0  | 20 | accountId",
            "11111111-1111-1111-1111-111111111111 | -1 | 20 | page",
            "11111111-1111-1111-1111-111111111111 | x  | 20 | page",
            "11111111-1111-1111-1111-111111111111 | 0  | 0  | size",
            "11111111-1111-1111-1111-111111111111 | 0  | 51 | size"})
    void invalidParametersGive400WithTheField(String accountId, String page, String size, String field) {
        var request = given().header("Authorization", Tokens.admin()).queryParam("page", page)
                .queryParam("size", size);
        if (accountId != null) {
            request.queryParam("accountId", accountId);
        }
        request.when().get("/activity")
                .then().statusCode(400)
                .contentType("application/problem+json")
                .body("title", equalTo("Datos inválidos"))
                .body("errors[0].field", equalTo(field));
    }

    @Test
    void withoutTokenIs401() {
        given().queryParam("accountId", UUID.randomUUID().toString())
                .when().get("/activity")
                .then().statusCode(401)
                .header("WWW-Authenticate", "Bearer")
                .contentType("application/problem+json")
                .body("title", equalTo("No autenticado"));
    }

    @Test
    void aTokenWithoutABankRoleIs403() {
        given().header("Authorization", Tokens.noRoles()).queryParam("accountId", UUID.randomUUID().toString())
                .when().get("/activity")
                .then().statusCode(403).body("title", equalTo("Acceso denegado"));
    }

    // Una fila a las 10:<minute>, 150.25 PEN
    private static void insert(UUID account, String type, int minute) throws SQLException {
        try (Connection connection = DriverManager.getConnection(ActivityTestResource.jdbcUrl(),
                ActivityTestResource.jdbcUser(), ActivityTestResource.jdbcPassword());
             PreparedStatement insert = connection.prepareStatement("""
                     INSERT INTO activity_event
                         (event_id, account_id, event_type, transfer_id, amount, currency, occurred_at)
                     VALUES (?, ?, ?, ?, 150.25, 'PEN', ?)""")) {
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, account);
            insert.setString(3, type);
            insert.setObject(4, UUID.randomUUID());
            insert.setTimestamp(5, Timestamp.from(BASE.plusSeconds(60L * minute)));
            insert.executeUpdate();
        }
    }
}
