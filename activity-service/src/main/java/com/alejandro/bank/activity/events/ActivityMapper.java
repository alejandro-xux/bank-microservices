package com.alejandro.bank.activity.events;

import com.alejandro.bank.activity.domain.ActivityItem;
import com.alejandro.bank.activity.domain.ActivityType;
import com.alejandro.bank.contracts.fraud.v1.FraudSuspected;
import com.alejandro.bank.contracts.transfers.v1.TransferCompleted;
import com.alejandro.bank.contracts.transfers.v1.TransferFailed;
import com.google.protobuf.Timestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// De evento a filas de actividad (BANK-125). Funciones puras: sin Quarkus, sin base y sin Kafka, se prueban solas
// (ActivityMapperTest). Un evento al que le falta algo obligatorio lanza IllegalArgumentException: el consumidor la deja
// pasar y el mensaje va a la DLT. proto3 lee un mensaje vacío sin error (spike BANK-66, K8), así que esta validación es
// la única que detecta un evento a medias
final class ActivityMapper {

    private ActivityMapper() {
    }

    // Dos filas con el mismo eventId: el dinero sale de una cuenta y entra a la otra
    static List<ActivityItem> completed(TransferCompleted event) {
        UUID eventId = uuid(event.getEventId(), "event_id");
        UUID transferId = uuid(event.getTransferId(), "transfer_id");
        BigDecimal amount = amount(event.getAmount());
        String currency = required(event.getCurrency(), "currency");
        Instant at = instant(event.hasCompletedAt(), event.getCompletedAt(), "completed_at");
        return List.of(
                new ActivityItem(eventId, uuid(event.getFromAccountId(), "from_account_id"), ActivityType.TRANSFER_OUT,
                        transferId, amount, currency, at),
                new ActivityItem(eventId, uuid(event.getToAccountId(), "to_account_id"), ActivityType.TRANSFER_IN,
                        transferId, amount, currency, at));
    }

    // Solo la cuenta origen: la destino nunca se enteró. El motivo (reason) no se guarda: es texto libre de
    // accounts-service y podría mostrarle al cliente detalles internos
    static List<ActivityItem> failed(TransferFailed event) {
        return List.of(new ActivityItem(uuid(event.getEventId(), "event_id"),
                uuid(event.getFromAccountId(), "from_account_id"), ActivityType.TRANSFER_FAILED,
                uuid(event.getTransferId(), "transfer_id"), amount(event.getAmount()),
                required(event.getCurrency(), "currency"),
                instant(event.hasFailedAt(), event.getFailedAt(), "failed_at")));
    }

    // Solo la cuenta origen: la destino no debe ver una alerta sobre la transferencia de otra persona. Las reglas que
    // dispararon la alerta tampoco se guardan: son del análisis interno del banco
    static List<ActivityItem> fraud(FraudSuspected event) {
        return List.of(new ActivityItem(uuid(event.getEventId(), "event_id"),
                uuid(event.getFromAccountId(), "from_account_id"), ActivityType.FRAUD_ALERT,
                uuid(event.getTransferId(), "transfer_id"), amount(event.getAmount()),
                required(event.getCurrency(), "currency"),
                instant(event.hasDetectedAt(), event.getDetectedAt(), "detected_at")));
    }

    private static String required(String value, String field) {
        if (value.isBlank()) {
            throw new IllegalArgumentException("Evento sin " + field);
        }
        return value;
    }

    // UUID.fromString ya lanza IllegalArgumentException con un texto que no es UUID
    private static UUID uuid(String value, String field) {
        return UUID.fromString(required(value, field));
    }

    // El monto viaja como texto (contracts, BANK-67) para no perder decimales; NumberFormatException también es una
    // IllegalArgumentException
    private static BigDecimal amount(String value) {
        return new BigDecimal(required(value, "amount"));
    }

    private static Instant instant(boolean present, Timestamp value, String field) {
        if (!present) {
            throw new IllegalArgumentException("Evento sin " + field);
        }
        return Instant.ofEpochSecond(value.getSeconds(), value.getNanos());
    }
}
