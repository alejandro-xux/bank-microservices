package com.alejandro.bank.activity;

import com.alejandro.bank.contracts.fraud.v1.FraudRule;
import com.alejandro.bank.contracts.fraud.v1.FraudSuspected;
import com.alejandro.bank.contracts.fraud.v1.FraudTopics;
import com.alejandro.bank.contracts.transfers.v1.TransferCompleted;
import com.alejandro.bank.contracts.transfers.v1.TransferFailed;
import com.alejandro.bank.contracts.transfers.v1.TransferTopics;
import com.google.protobuf.Timestamp;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Los consumidores de punta a punta (BANK-125): Kafka y PostgreSQL reales (Testcontainers), la app sin tocar. Se publica
// como lo hacen accounts y fraud, y se mira la tabla con JDBC desde fuera.
// Para probar que algo NO pasó (un duplicado que no suma filas, un tipo que se ignora) se publica después un evento
// "testigo" con la misma clave: cae en la misma partición, así que cuando el testigo ya está en la tabla, el anterior
// ya se procesó
@QuarkusTest
@QuarkusTestResource(ActivityTestResource.class)
class ActivityEventsTest {

    private static final String DLT = ActivityTestResource.DEAD_LETTER_TOPIC;

    @Test
    void aCompletedTransferLeavesOneRowPerAccount() throws Exception {
        TransferCompleted event = completed(UUID.randomUUID().toString(), "150.25");

        publish(TransferTopics.TOPIC, event.getFromAccountId(), TransferTopics.TRANSFER_COMPLETED, event.toByteArray());

        await().atMost(TestKafka.WAIT).until(() -> rows(event.getEventId()).size() == 2);
        assertThat(rows(event.getEventId())).containsExactlyInAnyOrder(
                new Row(event.getFromAccountId(), "TRANSFER_OUT", event.getTransferId(), "PEN"),
                new Row(event.getToAccountId(), "TRANSFER_IN", event.getTransferId(), "PEN"));
        assertThat(amount(event.getEventId())).isEqualByComparingTo("150.25");
    }

    // Kafka entrega al menos una vez: el mismo evento dos veces deja las mismas 2 filas. Sin ON CONFLICT DO NOTHING en
    // ActivityStore, la segunda vez choca con la clave, el mensaje va a la DLT, y esta prueba falla
    @Test
    void theSameEventTwiceDoesNotAddRows() throws Exception {
        String from = UUID.randomUUID().toString();
        TransferCompleted event = completed(from, "10.00");
        TransferCompleted marker = completed(from, "11.00");

        publish(TransferTopics.TOPIC, from, TransferTopics.TRANSFER_COMPLETED, event.toByteArray());
        publish(TransferTopics.TOPIC, from, TransferTopics.TRANSFER_COMPLETED, event.toByteArray());
        publish(TransferTopics.TOPIC, from, TransferTopics.TRANSFER_COMPLETED, marker.toByteArray());

        await().atMost(TestKafka.WAIT).until(() -> rows(marker.getEventId()).size() == 2);
        assertThat(rows(event.getEventId())).hasSize(2);
        assertThat(TestKafka.read(DLT, from)).isEmpty();
    }

    @Test
    void aFailedTransferLeavesOneRowOnTheSourceAccount() throws Exception {
        TransferFailed event = TransferFailed.newBuilder().setEventId(UUID.randomUUID().toString())
                .setTransferId(UUID.randomUUID().toString()).setFromAccountId(UUID.randomUUID().toString())
                .setFromAccountNumber("191-0000001-0-01").setFromCustomerId("c1").setAmount("99.90")
                .setCurrency("USD").setReason("Saldo insuficiente").setFailedAt(now()).build();

        publish(TransferTopics.TOPIC, event.getFromAccountId(), TransferTopics.TRANSFER_FAILED, event.toByteArray());

        await().atMost(TestKafka.WAIT).until(() -> rows(event.getEventId()).size() == 1);
        assertThat(rows(event.getEventId())).containsExactly(
                new Row(event.getFromAccountId(), "TRANSFER_FAILED", event.getTransferId(), "USD"));
    }

    @Test
    void aFraudAlertLeavesOneRowOnTheSourceAccount() throws Exception {
        FraudSuspected event = FraudSuspected.newBuilder().setEventId(UUID.randomUUID().toString())
                .setTransferEventId(UUID.randomUUID().toString()).setTransferId(UUID.randomUUID().toString())
                .setFromAccountId(UUID.randomUUID().toString()).setToAccountId(UUID.randomUUID().toString())
                .setAmount("20000.00").setCurrency("PEN").addRules(FraudRule.FRAUD_RULE_HIGH_AMOUNT)
                .setDetectedAt(now()).build();

        publish(FraudTopics.TOPIC, event.getFromAccountId(), FraudTopics.FRAUD_SUSPECTED, event.toByteArray());

        await().atMost(TestKafka.WAIT).until(() -> rows(event.getEventId()).size() == 1);
        assertThat(rows(event.getEventId())).containsExactly(
                new Row(event.getFromAccountId(), "FRAUD_ALERT", event.getTransferId(), "PEN"));
    }

    // Sin header nadie puede saber qué es: va a la DLT, y el consumo sigue con el siguiente
    @Test
    void aMessageWithoutEventTypeGoesToTheDeadLetterTopic() throws Exception {
        String from = UUID.randomUUID().toString();
        TransferCompleted event = completed(from, "5.00");
        TransferCompleted next = completed(from, "6.00");

        publish(TransferTopics.TOPIC, from, null, event.toByteArray());
        publish(TransferTopics.TOPIC, from, TransferTopics.TRANSFER_COMPLETED, next.toByteArray());

        await().atMost(TestKafka.WAIT).until(() -> rows(next.getEventId()).size() == 2);
        assertThat(TestKafka.awaitAny(DLT, from)).hasSize(1);
        assertThat(rows(event.getEventId())).isEmpty();
    }

    // Un TransferCompleted que no se puede leer, o al que le falta algo, también está roto
    @Test
    void anUnreadablePayloadGoesToTheDeadLetterTopic() throws Exception {
        String from = UUID.randomUUID().toString();

        publish(TransferTopics.TOPIC, from, TransferTopics.TRANSFER_COMPLETED,
                "esto no es protobuf".getBytes(StandardCharsets.UTF_8));
        publish(TransferTopics.TOPIC, from, TransferTopics.TRANSFER_COMPLETED, new byte[0]);

        await().atMost(TestKafka.WAIT).until(() -> TestKafka.read(DLT, from).size() == 2);
    }

    // Un tipo que no conocemos es de otro (un evento nuevo de otro servicio): se ignora, sin DLT y sin filas
    @Test
    void anUnknownEventTypeIsIgnored() throws Exception {
        String from = UUID.randomUUID().toString();
        TransferCompleted unknown = completed(from, "7.00");
        TransferCompleted marker = completed(from, "8.00");

        publish(TransferTopics.TOPIC, from, "TransferReversed", unknown.toByteArray());
        publish(TransferTopics.TOPIC, from, TransferTopics.TRANSFER_COMPLETED, marker.toByteArray());

        await().atMost(TestKafka.WAIT).until(() -> rows(marker.getEventId()).size() == 2);
        assertThat(rows(unknown.getEventId())).isEmpty();
        assertThat(TestKafka.read(DLT, from)).isEmpty();
    }

    private record Row(String accountId, String type, String transferId, String currency) {
    }

    private static void publish(String topic, String key, String type, byte[] value) throws Exception {
        TestKafka.publish(topic, key, type, value);
    }

    private static TransferCompleted completed(String from, String amount) {
        return TransferCompleted.newBuilder().setEventId(UUID.randomUUID().toString())
                .setTransferId(UUID.randomUUID().toString())
                .setFromAccountId(from).setFromAccountNumber("191-0000001-0-01")
                .setToAccountId(UUID.randomUUID().toString()).setToAccountNumber("191-0000002-0-01")
                .setFromCustomerId("c1").setToCustomerId("c2")
                .setAmount(amount).setCurrency("PEN").setCompletedAt(now()).build();
    }

    private static Timestamp now() {
        Instant now = Instant.now();
        return Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()).build();
    }

    private static List<Row> rows(String eventId) throws SQLException {
        try (Connection connection = connection();
             PreparedStatement query = connection.prepareStatement("""
                     SELECT account_id, event_type, transfer_id, currency
                     FROM activity_event WHERE event_id = ?::uuid""")) {
            query.setString(1, eventId);
            List<Row> rows = new ArrayList<>();
            try (ResultSet result = query.executeQuery()) {
                while (result.next()) {
                    rows.add(new Row(result.getString(1), result.getString(2), result.getString(3),
                            result.getString(4)));
                }
            }
            return rows;
        }
    }

    private static BigDecimal amount(String eventId) throws SQLException {
        try (Connection connection = connection();
             PreparedStatement query = connection.prepareStatement(
                     "SELECT DISTINCT amount FROM activity_event WHERE event_id = ?::uuid")) {
            query.setString(1, eventId);
            try (ResultSet result = query.executeQuery()) {
                result.next();
                return result.getBigDecimal(1);
            }
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(ActivityTestResource.jdbcUrl(), ActivityTestResource.jdbcUser(),
                ActivityTestResource.jdbcPassword());
    }
}
