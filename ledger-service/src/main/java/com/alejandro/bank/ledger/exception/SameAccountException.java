package com.alejandro.bank.ledger.exception;

public class SameAccountException extends RuntimeException {
	public SameAccountException() {
		super("La cuenta de origen y la de destino no pueden ser la misma");
	}
}
