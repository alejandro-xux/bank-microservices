package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.domain.Movement;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

// Una línea del estado de cuenta. Montos como texto con 2 decimales, igual que el saldo de la cuenta
public record MovementResponse(
		Long id,
		Long accountId,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		BigDecimal amount,
		// Saldo de la cuenta después de este movimiento
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		BigDecimal balanceAfter,
		Instant createdAt
) {
	public static MovementResponse from(Movement movement) {
		return new MovementResponse(
				movement.id(),
				movement.accountId(),
				movement.amount().setScale(2, RoundingMode.UNNECESSARY),
				movement.balanceAfter().setScale(2, RoundingMode.UNNECESSARY),
				movement.createdAt());
	}
}
