package com.alejandro.bank.ledger.exception;

public class AccountNotFoundException extends RuntimeException {
	public AccountNotFoundException(Long id) {
		super("No existe la cuenta " + id);
	}
}
