package com.alejandro.bank.ledger.service;

import com.alejandro.bank.ledger.domain.Movement;

import java.util.List;

public record MovementPage(List<Movement> content, int page, int size, long totalElements) {
}
