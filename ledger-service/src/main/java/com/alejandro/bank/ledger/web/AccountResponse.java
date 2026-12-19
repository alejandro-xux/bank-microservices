package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.domain.Account;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

public record AccountResponse(
		Long id,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		BigDecimal balance,
		String currency,
		Instant updatedAt
) {
	public static AccountResponse from(Account account) {
		return new AccountResponse(
				account.id(),
				account.balance().setScale(2, RoundingMode.UNNECESSARY),
				account.currency(),
				account.updatedAt());
	}
}
