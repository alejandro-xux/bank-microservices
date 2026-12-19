package com.alejandro.bank.ledger.exception;

// 409: la Idempotency-Key ya se usó con otros datos (no es un reintento)
public class IdempotencyKeyConflictException extends RuntimeException {
	public IdempotencyKeyConflictException(String key) {
		super("La Idempotency-Key " + key + " ya se usó con otros datos; use una clave nueva para otra operación");
	}
}
