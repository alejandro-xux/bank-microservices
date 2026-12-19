package com.alejandro.bank.ledger.web;

final class IdempotencyHeaders {

	// Clave que el cliente genera por operación y repite en cada reintento
	static final String IDEMPOTENCY_KEY = "Idempotency-Key";

	// En la respuesta: esta operación ya se había hecho con esa clave; no se repitió
	static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

	private IdempotencyHeaders() {
	}
}
