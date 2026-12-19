package com.alejandro.bank.ledger.service;

import com.alejandro.bank.ledger.domain.Movement;
import com.alejandro.bank.ledger.exception.IdempotencyKeyConflictException;
import com.alejandro.bank.ledger.exception.SameAccountException;
import com.alejandro.bank.ledger.repository.AccountDao;
import com.alejandro.bank.ledger.repository.MovementRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;

// Transferencia reactiva entre dos cuentas del mismo ledger-service (BANK-118): sin SAGA ni mainframe,
// todo en una sola transacción. Lock pesimista a mano (spike BANK-114), ordenado por id de cuenta, para
// que dos transferencias cruzadas (A→B y B→A a la vez) no se abracen en un deadlock. Idempotencia igual
// que en el depósito, resuelta por el lado de la cuenta de origen.
@Service
public class TransferService {

	private final AccountDao accountDao;
	private final MovementRepository movementRepository;
	private final TransactionalOperator txOperator;

	public TransferService(AccountDao accountDao, MovementRepository movementRepository,
							TransactionalOperator txOperator) {
		this.accountDao = accountDao;
		this.movementRepository = movementRepository;
		this.txOperator = txOperator;
	}

	// replayed = true si la clave ya tenía esta misma transferencia (no se movió plata otra vez)
	public record Result(Movement debit, Movement credit, boolean replayed) {
	}

	public Mono<Result> transfer(Long fromAccountId, Long toAccountId, String idempotencyKey, BigDecimal amount) {
		if (fromAccountId.equals(toAccountId)) {
			return Mono.error(new SameAccountException());
		}
		String hash = RequestHash.of(fromAccountId, toAccountId, amount);
		return movementRepository.findByAccountIdAndIdempotencyKey(fromAccountId, idempotencyKey)
				.flatMap(existingDebit -> replay(toAccountId, idempotencyKey, existingDebit, hash))
				.switchIfEmpty(Mono.defer(() ->
						executeTransfer(fromAccountId, toAccountId, amount, idempotencyKey, hash)));
	}

	private Mono<Result> executeTransfer(Long fromAccountId, Long toAccountId, BigDecimal amount,
										  String idempotencyKey, String hash) {
		long firstId = Math.min(fromAccountId, toAccountId);
		long secondId = Math.max(fromAccountId, toAccountId);

		Mono<Result> work = accountDao.lock(firstId)
				.then(accountDao.lock(secondId))
				.then(Mono.defer(() -> accountDao.debit(fromAccountId, amount)))
				.flatMap(fromBalance -> movementRepository.save(
						Movement.create(fromAccountId, amount, fromBalance, idempotencyKey, hash)))
				.flatMap(debit -> accountDao.credit(toAccountId, amount)
						.flatMap(toBalance -> movementRepository.save(
								Movement.create(toAccountId, amount, toBalance, idempotencyKey, hash)))
						.map(credit -> new Result(debit, credit, false)));

		return txOperator.transactional(work)
				.onErrorResume(DataIntegrityViolationException.class, ex ->
						movementRepository.findByAccountIdAndIdempotencyKey(fromAccountId, idempotencyKey)
								.flatMap(winner -> replay(toAccountId, idempotencyKey, winner, hash))
								.switchIfEmpty(Mono.error(ex)));
	}

	private Mono<Result> replay(Long toAccountId, String idempotencyKey, Movement debit, String hash) {
		if (!debit.isSameRequest(hash)) {
			return Mono.error(new IdempotencyKeyConflictException(idempotencyKey));
		}
		return movementRepository.findByAccountIdAndIdempotencyKey(toAccountId, idempotencyKey)
				.map(credit -> new Result(debit, credit, true));
	}
}
