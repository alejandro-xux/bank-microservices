package com.alejandro.bank.ledger.repository;

import com.alejandro.bank.ledger.exception.AccountNotFoundException;
import com.alejandro.bank.ledger.exception.InsufficientFundsException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;

// Spring Data R2DBC no tiene @Lock como JPA (spike BANK-114); para un depósito (una sola cuenta) no
// hace falta un SELECT ... FOR UPDATE aparte: el propio UPDATE ya toma el lock de fila hasta el commit,
// igual que haría un SELECT FOR UPDATE + UPDATE. Una transferencia (BANK-118) sí necesita el lock
// explícito con lock(), ordenado por id, porque toca dos cuentas antes de confirmar ninguna.
@Component
public class AccountDao {

	private final DatabaseClient db;

	public AccountDao(DatabaseClient db) {
		this.db = db;
	}

	// Bloquea la fila hasta el commit (spike BANK-114); llamar siempre en el mismo orden (el id menor
	// primero) para que dos transferencias cruzadas no se abracen en un deadlock
	public Mono<Void> lock(Long accountId) {
		return db.sql("SELECT id FROM account WHERE id = :id FOR UPDATE")
				.bind("id", accountId)
				.fetch()
				.first()
				.switchIfEmpty(Mono.error(new AccountNotFoundException(accountId)))
				.then();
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

	// Supone la cuenta ya bloqueada con lock(); 0 filas = fondos insuficientes (nunca "no existe": eso
	// ya lo habría lanzado el lock())
	public Mono<BigDecimal> debit(Long accountId, BigDecimal amount) {
		return db.sql("UPDATE account SET balance = balance - :amount, updated_at = now() "
						+ "WHERE id = :id AND balance >= :amount RETURNING balance")
				.bind("amount", amount)
				.bind("id", accountId)
				.map(row -> row.get("balance", BigDecimal.class))
				.first()
				.switchIfEmpty(Mono.error(new InsufficientFundsException(accountId)));
	}
}
