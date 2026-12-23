package com.alejandro.bank.activity.live;

import com.alejandro.bank.activity.domain.ActivityItem;
import com.alejandro.bank.activity.domain.ActivityType;
import io.vertx.core.json.JsonObject;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

// El aviso de PostgreSQL (NOTIFY) que lleva una fila nueva de activity_event a todas las réplicas (BANK-127). Va en JSON
// en el canal "activity": una fila ocupa ~300 bytes, lejos del tope de 8000 de PostgreSQL. El monto como texto, para no
// perder decimales
public final class ActivityNotice {

    public static final String CHANNEL = "activity";

    private ActivityNotice() {
    }

    public static String toJson(ActivityItem item) {
        return new JsonObject()
                .put("eventId", item.eventId().toString())
                .put("accountId", item.accountId().toString())
                .put("type", item.type().name())
                .put("transferId", item.transferId().toString())
                .put("amount", item.amount().toPlainString())
                .put("currency", item.currency())
                .put("occurredAt", item.occurredAt().toString())
                .encode();
    }

    public static ActivityItem fromJson(String payload) {
        JsonObject json = new JsonObject(payload);
        return new ActivityItem(UUID.fromString(json.getString("eventId")), UUID.fromString(json.getString("accountId")),
                ActivityType.valueOf(json.getString("type")), UUID.fromString(json.getString("transferId")),
                new BigDecimal(json.getString("amount")), json.getString("currency"),
                Instant.parse(json.getString("occurredAt")));
    }
}
