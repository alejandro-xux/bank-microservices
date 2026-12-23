package com.alejandro.bank.activity.domain;

import java.util.List;

// Una página de la actividad de una cuenta (BANK-126), de la más reciente a la más antigua, con el total para paginar.
// Los mismos campos que MovementPageResponse de accounts: el cliente pagina igual las dos
public record ActivityPage(List<ActivityItem> items, int page, int size, long totalElements, int totalPages) {

    public static ActivityPage of(List<ActivityItem> items, int page, int size, long totalElements) {
        return new ActivityPage(items, page, size, totalElements, (int) ((totalElements + size - 1) / size));
    }
}
