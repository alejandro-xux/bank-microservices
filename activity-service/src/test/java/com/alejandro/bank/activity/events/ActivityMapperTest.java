package com.alejandro.bank.activity.events;

import com.alejandro.bank.activity.domain.ActivityItem;
import com.alejandro.bank.activity.domain.ActivityType;
import com.alejandro.bank.contracts.fraud.v1.FraudRule;
import com.alejandro.bank.contracts.fraud.v1.FraudSuspected;
import com.alejandro.bank.contracts.transfers.v1.TransferCompleted;
import com.alejandro.bank.contracts.transfers.v1.TransferFailed;
import com.google.protobuf.Timestamp;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// De evento a filas, sin Quarkus ni contenedores (BANK-125): cada evento da las filas de las cuentas correctas, y un
// evento a medias (proto3 lo lee sin error) se rechaza para que vaya a la DLT
class ActivityMapperTest {

    private static final Instant AT = Instant.parse("2026-12-23T10:15:30.123456789Z");
    private static final Timestamp TS = Timestamp.newBuilder().setSeconds(AT.getEpochSecond()).setNanos(AT.getNano())
            .build();
    private static final String EVENT = UUID.randomUUID().toString();
    private static final String TRANSFER = UUID.randomUUID().toString();
    private static final String FROM = UUID.randomUUID().toString();
    private static final String TO = UUID.randomUUID().toString();

    @Test
    void completedGivesOneRowPerAccountWithTheSameEvent() {
        List<ActivityItem> items = ActivityMapper.completed(completed().build());

        assertThat(items).containsExactly(
                item(FROM, ActivityType.TRANSFER_OUT, "150.25"),
                item(TO, ActivityType.TRANSFER_IN, "150.25"));
    }

    @Test
    void failedOnlyTouchesTheSourceAccount() {
        TransferFailed event = TransferFailed.newBuilder().setEventId(EVENT).setTransferId(TRANSFER)
                .setFromAccountId(FROM).setFromAccountNumber("191-0000001-0-01").setFromCustomerId("c1")
                .setAmount("99.90").setCurrency("PEN").setReason("Saldo insuficiente").setFailedAt(TS).build();

        assertThat(ActivityMapper.failed(event)).containsExactly(item(FROM, ActivityType.TRANSFER_FAILED, "99.90"));
    }

    @Test
    void fraudOnlyTouchesTheSourceAccount() {
        FraudSuspected event = FraudSuspected.newBuilder().setEventId(EVENT).setTransferEventId(UUID.randomUUID()
                        .toString()).setTransferId(TRANSFER).setFromAccountId(FROM).setToAccountId(TO)
                .setAmount("20000.00").setCurrency("PEN").addRules(FraudRule.FRAUD_RULE_HIGH_AMOUNT).setDetectedAt(TS)
                .build();

        assertThat(ActivityMapper.fraud(event)).containsExactly(item(FROM, ActivityType.FRAUD_ALERT, "20000.00"));
    }

    @Test
    void anEmptyMessageIsRejected() {
        // Lo que da proto3 al leer bytes vacíos o de otro tipo: todos los campos en su valor por defecto
        assertThatThrownBy(() -> ActivityMapper.completed(TransferCompleted.getDefaultInstance()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ActivityMapper.failed(TransferFailed.getDefaultInstance()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ActivityMapper.fraud(FraudSuspected.getDefaultInstance()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anEventWithoutDateOrWithABadAmountIsRejected() {
        assertThatThrownBy(() -> ActivityMapper.completed(completed().clearCompletedAt().build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("completed_at");
        assertThatThrownBy(() -> ActivityMapper.completed(completed().setAmount("cien").build()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ActivityMapper.completed(completed().setToAccountId("no-es-uuid").build()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static TransferCompleted.Builder completed() {
        return TransferCompleted.newBuilder().setEventId(EVENT).setTransferId(TRANSFER)
                .setFromAccountId(FROM).setFromAccountNumber("191-0000001-0-01")
                .setToAccountId(TO).setToAccountNumber("191-0000002-0-01")
                .setFromCustomerId("c1").setToCustomerId("c2")
                .setAmount("150.25").setCurrency("PEN").setCompletedAt(TS);
    }

    private static ActivityItem item(String account, ActivityType type, String amount) {
        return new ActivityItem(UUID.fromString(EVENT), UUID.fromString(account), type, UUID.fromString(TRANSFER),
                new BigDecimal(amount), "PEN", AT);
    }
}
