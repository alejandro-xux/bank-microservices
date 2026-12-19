package com.alejandro.bank.ledger.web;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

// Máximo 15 enteros: el saldo es NUMERIC(19,2) y la suma no debe desbordarlo
public record DepositRequest(
		@NotNull(message = "es obligatorio")
		@DecimalMin(value = "0.01", message = "debe ser mayor que 0")
		@Digits(integer = 15, fraction = 2, message = "debe tener como máximo 15 enteros y 2 decimales")
		BigDecimal amount
) {
}
