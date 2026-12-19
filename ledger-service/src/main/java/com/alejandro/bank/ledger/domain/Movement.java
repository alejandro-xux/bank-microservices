package com.alejandro.bank.ledger.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.Instant;

// Tabla movement (V1__init.sql + V2__movement_balance_and_hash.sql): una línea del estado de cuenta.
// Record inmutable (R2DBC no tiene lazy loading ni cascadas, spike BANK-114): id null = fila nueva.
@Table("movement")
public record Movement(
		@Id Long id,
		@Column("account_id") Long accountId,
		BigDecimal amount,
		@Column("balance_after") BigDecimal balanceAfter,
		@Column("idempotency_key") String idempotencyKey,
		@Column("request_hash") String requestHash,
		@Column("created_at") Instant createdAt
) {
	// amount siempre en magnitud positiva; la dirección la da la cuenta a la que queda asociado el
	// movimiento (en una transferencia, el origen y el destino tienen cada uno el suyo, BANK-118)
	public static Movement create(Long accountId, BigDecimal amount, BigDecimal balanceAfter,
								   String idempotencyKey, String requestHash) {
		return new Movement(null, accountId, amount, balanceAfter, idempotencyKey, requestHash, Instant.now());
	}

	// Misma clave y misma huella = reintento de esta operación; misma clave y otra huella = 409
	public boolean isSameRequest(String hash) {
		return hash.equals(requestHash);
	}
}
