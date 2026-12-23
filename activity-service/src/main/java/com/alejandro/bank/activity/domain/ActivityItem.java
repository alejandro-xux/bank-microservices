package com.alejandro.bank.activity.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

// Una fila de activity_event (BANK-125): lo que le pasó a UNA cuenta por UN evento. Una transferencia completada da dos
// (TRANSFER_OUT y TRANSFER_IN, con el mismo eventId): por eso la identidad es (eventId, accountId) y no solo eventId.
// Sin datos personales: ids, tipo, monto, moneda y fecha (ni números de cuenta ni el motivo de un fallo)
public record ActivityItem(UUID eventId, UUID accountId, ActivityType type, UUID transferId,
                           BigDecimal amount, String currency, Instant occurredAt) {

    public ActivityItem {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (currency.length() != 3) {
            throw new IllegalArgumentException("Moneda ISO 4217 de 3 letras, no '" + currency + "'");
        }
    }
}
