package com.alejandro.bank.activity.web;

import com.alejandro.bank.activity.domain.ActivityItem;
import com.alejandro.bank.activity.domain.ActivityPage;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// La respuesta de GET /activity (BANK-126), con los campos de paginación de MovementPageResponse de accounts. Cada línea
// sin accountId: es la cuenta que se pidió
public record ActivityPageResponse(List<Line> items, int page, int size, long totalElements, int totalPages) {

    // El monto como texto ("10.00"), igual que accounts y los eventos: un número JSON pierde los decimales exactos en
    // un cliente JavaScript
    public record Line(UUID eventId, String type, UUID transferId,
                       @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount, String currency,
                       Instant occurredAt) {

        static Line from(ActivityItem item) {
            return new Line(item.eventId(), item.type().name(), item.transferId(), item.amount(), item.currency(),
                    item.occurredAt());
        }
    }

    static ActivityPageResponse from(ActivityPage page) {
        return new ActivityPageResponse(page.items().stream().map(Line::from).toList(), page.page(), page.size(),
                page.totalElements(), page.totalPages());
    }
}
