package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.domain.Movement;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

public record TransferResponse(
		Long fromAccountId,
		Long toAccountId,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		BigDecimal amount,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		BigDecimal fromBalanceAfter,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		BigDecimal toBalanceAfter,
		Instant createdAt
) {
	public static TransferResponse from(Movement debit, Movement credit) {
		return new TransferResponse(
				debit.accountId(),
				credit.accountId(),
				debit.amount().setScale(2, RoundingMode.UNNECESSARY),
				debit.balanceAfter().setScale(2, RoundingMode.UNNECESSARY),
				credit.balanceAfter().setScale(2, RoundingMode.UNNECESSARY),
				debit.createdAt());
	}
}
