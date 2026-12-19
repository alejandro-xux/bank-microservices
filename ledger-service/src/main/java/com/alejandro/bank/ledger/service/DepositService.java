package com.alejandro.bank.ledger.service;

import com.alejandro.bank.ledger.domain.Movement;
import com.alejandro.bank.ledger.exception.IdempotencyKeyConflictException;
import com.alejandro.bank.ledger.repository.AccountDao;
import com.alejandro.bank.ledger.repository.MovementRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;

// Depósito idempotente (BANK-117), reactivo de punta a punta: resuelve la Idempotency-Key fuera de la
// transacción (reintento normal) y, si no existe, abona y registra el movimiento dentro de un
// TransactionalOperator (spike BANK-114). Un doble clic con la misma clave choca con el UNIQUE de
// movement; esta transacción se deshace y se relee la que ganó.
@Service
public class DepositService {

	private final AccountDao accountDao;
	private final MovementRepository movementRepository;
	private final TransactionalOperator txOperator;

	public DepositService(AccountDao accountDao, MovementRepository movementRepository,
						   TransactionalOperator txOperator) {
		this.accountDao = accountDao;
		this.movementRepository = movementRepository;
		this.txOperator = txOperator;
	}

	// replayed = true si la clave ya tenía este mismo depósito (no se sumó otra vez)
	public record Result(Movement movement, boolean replayed) {
	}

	public Mono<Result> deposit(Long accountId, String idempotencyKey, BigDecimal amount) {
		String hash = RequestHash.of(accountId, amount);
		return movementRepository.findByAccountIdAndIdempotencyKey(accountId, idempotencyKey)
				.flatMap(existing -> replay(existing, hash, idempotencyKey))
				.switchIfEmpty(Mono.defer(() -> executeDeposit(accountId, amount, idempotencyKey, hash)));
	}

	private Mono<Result> executeDeposit(Long accountId, BigDecimal amount, String idempotencyKey, String hash) {
		Mono<Result> work = accountDao.credit(accountId, amount)
				.flatMap(newBalance -> movementRepository.save(
						Movement.deposit(accountId, amount, newBalance, idempotencyKey, hash)))
				.map(movement -> new Result(movement, false));

		return txOperator.transactional(work)
				.onErrorResume(DataIntegrityViolationException.class, ex ->
						movementRepository.findByAccountIdAndIdempotencyKey(accountId, idempotencyKey)
								.flatMap(winner -> replay(winner, hash, idempotencyKey))
								.switchIfEmpty(Mono.error(ex)));
	}

	private static Mono<Result> replay(Movement movement, String hash, String idempotencyKey) {
		if (!movement.isSameRequest(hash)) {
			return Mono.error(new IdempotencyKeyConflictException(idempotencyKey));
		}
		return Mono.just(new Result(movement, true));
	}
}
