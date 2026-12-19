package com.alejandro.bank.ledger.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.Instant;

// Tabla account (V1__init.sql). Solo lectura por este lado: el saldo se cambia con AccountDao
// (UPDATE atómico), nunca guardando este record completo
@Table("account")
public record Account(
		@Id Long id,
		BigDecimal balance,
		String currency,
		@Column("created_at") Instant createdAt,
		@Column("updated_at") Instant updatedAt
) {
}
