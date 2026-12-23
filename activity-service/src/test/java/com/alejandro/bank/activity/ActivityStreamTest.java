package com.alejandro.bank.activity;

import com.alejandro.bank.contracts.transfers.v1.TransferCompleted;
import com.alejandro.bank.contracts.transfers.v1.TransferTopics;
import com.google.protobuf.Timestamp;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// GET /activity/stream de punta a punta (BANK-127): se publica en Kafka como lo hace accounts, el consumidor guarda,
// PostgreSQL avisa (NOTIFY) y el evento sale por SSE. Kafka y PostgreSQL reales (Testcontainers), un cliente SSE del JDK.
// Para probar que algo NO llegó (otra cuenta, un duplicado) se publica después un evento "testigo" de la cuenta del
// stream: cuando el testigo llegó, lo anterior ya pasó por todo el camino
@QuarkusTest
@QuarkusTestResource(ActivityTestResource.class)
class ActivityStreamTest {

    @TestHTTPResource("/")
    URI base;

    @Test
    void anEventPublishedInKafkaArrivesOnTheStream() throws Exception {
        String account = UUID.randomUUID().toString();
        try (SseClient stream = SseClient.open(base, account, Tokens.admin()).awaitReady()) {
            TransferCompleted event = publish(account, "25.50");

            await().atMost(TestKafka.WAIT).until(() -> stream.eventIds().contains(event.getEventId()));
            assertThat(stream.events().getFirst().getString("type")).isEqualTo("TRANSFER_OUT");
            assertThat(stream.events().getFirst().getString("amount")).isEqualTo("25.50");
        }
    }

    @Test
    void anEventOfAnotherAccountDoesNotArrive() throws Exception {
        String account = UUID.randomUUID().toString();
        try (SseClient stream = SseClient.open(base, account, Tokens.admin()).awaitReady()) {
            TransferCompleted other = publish(UUID.randomUUID().toString(), "1.00");
            TransferCompleted marker = publish(account, "2.00");

            await().atMost(TestKafka.WAIT).until(() -> stream.eventIds().contains(marker.getEventId()));
            assertThat(stream.eventIds()).doesNotContain(other.getEventId());
        }
    }

    @Test
    void twoClientsGetTheSameEvent() throws Exception {
        String account = UUID.randomUUID().toString();
        try (SseClient first = SseClient.open(base, account, Tokens.admin()).awaitReady();
             SseClient second = SseClient.open(base, account, Tokens.admin()).awaitReady()) {
            TransferCompleted event = publish(account, "3.00");

            await().atMost(TestKafka.WAIT).until(() -> first.eventIds().contains(event.getEventId())
                    && second.eventIds().contains(event.getEventId()));
        }
    }

    // Kafka entrega al menos una vez, pero el aviso sale solo para una fila nueva: el cliente lo ve una vez
    @Test
    void aDuplicatedEventArrivesOnlyOnce() throws Exception {
        String account = UUID.randomUUID().toString();
        try (SseClient stream = SseClient.open(base, account, Tokens.admin()).awaitReady()) {
            TransferCompleted event = completed(account, "4.00");
            TestKafka.publish(TransferTopics.TOPIC, account, TransferTopics.TRANSFER_COMPLETED, event.toByteArray());
            TestKafka.publish(TransferTopics.TOPIC, account, TransferTopics.TRANSFER_COMPLETED, event.toByteArray());
            TransferCompleted marker = publish(account, "5.00");

            await().atMost(TestKafka.WAIT).until(() -> stream.eventIds().contains(marker.getEventId()));
            assertThat(stream.eventIds()).containsOnlyOnce(event.getEventId());
        }
    }

    @Test
    void aClientThatLeavesDoesNotAffectTheOthers() throws Exception {
        String account = UUID.randomUUID().toString();
        try (SseClient stays = SseClient.open(base, account, Tokens.admin()).awaitReady()) {
            SseClient leaves = SseClient.open(base, account, Tokens.admin()).awaitReady();
            leaves.close();

            TransferCompleted event = publish(account, "6.00");

            await().atMost(TestKafka.WAIT).until(() -> stays.eventIds().contains(event.getEventId()));
        }
    }

    // Nadie sigue recibiendo con un token vencido: el servidor cierra el stream, y el cliente vuelve con uno nuevo
    @Test
    void theStreamEndsWhenTheTokenExpires() throws Exception {
        try (SseClient stream = SseClient.open(base, UUID.randomUUID().toString(), Tokens.admin(3)).awaitReady()) {
            await().atMost(Duration.ofSeconds(10)).until(stream::ended);
        }
    }

    @Test
    void someoneElsesAccountIs403AndNoStreamOpens() throws Exception {
        UUID account = UUID.randomUUID();
        FakeAccounts.respond(account, 403);
        try (SseClient stream = SseClient.open(base, account.toString(), Tokens.customer())) {
            assertThat(stream.status()).isEqualTo(403);
        }
    }

    @Test
    void withoutTokenIs401() throws Exception {
        try (SseClient stream = SseClient.open(base, UUID.randomUUID().toString(), null)) {
            assertThat(stream.status()).isEqualTo(401);
        }
    }

    private static TransferCompleted publish(String fromAccount, String amount) throws Exception {
        TransferCompleted event = completed(fromAccount, amount);
        TestKafka.publish(TransferTopics.TOPIC, fromAccount, TransferTopics.TRANSFER_COMPLETED, event.toByteArray());
        return event;
    }

    private static TransferCompleted completed(String from, String amount) {
        Instant now = Instant.now();
        return TransferCompleted.newBuilder().setEventId(UUID.randomUUID().toString())
                .setTransferId(UUID.randomUUID().toString())
                .setFromAccountId(from).setFromAccountNumber("191-0000001-0-01")
                .setToAccountId(UUID.randomUUID().toString()).setToAccountNumber("191-0000002-0-01")
                .setFromCustomerId("c1").setToCustomerId("c2")
                .setAmount(amount).setCurrency("PEN")
                .setCompletedAt(Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()))
                .build();
    }
}
