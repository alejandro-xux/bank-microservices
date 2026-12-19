package com.alejandro.bank.ledger.exception;

public class InsufficientFundsException extends RuntimeException {
	public InsufficientFundsException(Long accountId) {
		super("Fondos insuficientes en la cuenta " + accountId);
	}
}
