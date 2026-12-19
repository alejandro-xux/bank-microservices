package com.alejandro.bank.ledger.repository;

import com.alejandro.bank.ledger.exception.AccountNotFoundException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;

// Spring Data R2DBC no tiene @Lock como JPA (spike BANK-114); para un depósito (una sola cuenta) no
// hace falta un SELECT ... FOR UPDATE aparte: el propio UPDATE ya toma el lock de fila hasta el commit,
// igual que haría un SELECT FOR UPDATE + UPDATE. La transferencia de BANK-118 sí necesita el lock
// explícito, ordenado por id, porque toca dos cuentas antes de confirmar ninguna.
@Component
public class AccountDao {

	private final DatabaseClient db;

	public AccountDao(DatabaseClient db) {
		this.db = db;
	}

	// Devuelve el saldo nuevo; vacío si la cuenta no existe
	public Mono<BigDecimal> credit(Long accountId, BigDecimal amount) {
		return db.sql("UPDATE account SET balance = balance + :amount, updated_at = now() "
						+ "WHERE id = :id RETURNING balance")
				.bind("amount", amount)
				.bind("id", accountId)
				.map(row -> row.get("balance", BigDecimal.class))
				.first()
				.switchIfEmpty(Mono.error(new AccountNotFoundException(accountId)));
	}
}
