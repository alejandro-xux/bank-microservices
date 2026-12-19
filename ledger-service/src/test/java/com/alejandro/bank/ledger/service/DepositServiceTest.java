package com.alejandro.bank.ledger.service;

import com.alejandro.bank.ledger.domain.Movement;
import com.alejandro.bank.ledger.exception.IdempotencyKeyConflictException;
import com.alejandro.bank.ledger.repository.AccountDao;
import com.alejandro.bank.ledger.repository.MovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Pruebas unitarias del servicio con StepVerifier (BANK-117): sin Postgres real, AccountDao y
// MovementRepository van mockeados; el TransactionalOperator se mockea como un simple paso directo
// (pass-through), lo que prueba de verdad es la lógica de idempotencia y conflicto.
class DepositServiceTest {

	private final AccountDao accountDao = mock(AccountDao.class);
	private final MovementRepository movementRepository = mock(MovementRepository.class);
	private final TransactionalOperator txOperator = mock(TransactionalOperator.class);
	private final DepositService service = new DepositService(accountDao, movementRepository, txOperator);

	@BeforeEach
	void transactionalOperatorPasaDeLargo() {
		when(txOperator.transactional(any(Mono.class))).thenAnswer(inv -> inv.getArgument(0));
	}

	@Test
	void depositoNuevoAbonaYRegistraElMovimiento() {
		when(movementRepository.findByAccountIdAndIdempotencyKey(1L, "key-1")).thenReturn(Mono.empty());
		when(accountDao.credit(1L, new BigDecimal("100.00"))).thenReturn(Mono.just(new BigDecimal("600.00")));
		when(movementRepository.save(any(Movement.class))).thenAnswer(inv -> {
			Movement m = inv.getArgument(0);
			return Mono.just(new Movement(42L, m.accountId(), m.amount(), m.balanceAfter(),
					m.idempotencyKey(), m.requestHash(), m.createdAt()));
		});

		StepVerifier.create(service.deposit(1L, "key-1", new BigDecimal("100.00")))
				.assertNext(result -> {
					assertThat(result.replayed()).isFalse();
					assertThat(result.movement().id()).isEqualTo(42L);
					assertThat(result.movement().balanceAfter()).isEqualByComparingTo("600.00");
				})
				.verifyComplete();
	}

	@Test
	void reintentoConLaMismaClaveYMismoMontoDevuelveElMismoMovimientoSinVolverAAbonar() {
		Movement existing = new Movement(7L, 1L, new BigDecimal("100.00"), new BigDecimal("600.00"), "key-1",
				RequestHash.of(1L, new BigDecimal("100.00")), Instant.now());
		when(movementRepository.findByAccountIdAndIdempotencyKey(1L, "key-1")).thenReturn(Mono.just(existing));

		StepVerifier.create(service.deposit(1L, "key-1", new BigDecimal("100.00")))
				.assertNext(result -> {
					assertThat(result.replayed()).isTrue();
					assertThat(result.movement()).isEqualTo(existing);
				})
				.verifyComplete();

		verifyNoInteractions(accountDao);
	}

	@Test
	void mismaClaveConOtroMontoTermina409() {
		Movement existing = new Movement(7L, 1L, new BigDecimal("50.00"), new BigDecimal("550.00"), "key-1",
				RequestHash.of(1L, new BigDecimal("50.00")), Instant.now());
		when(movementRepository.findByAccountIdAndIdempotencyKey(1L, "key-1")).thenReturn(Mono.just(existing));

		StepVerifier.create(service.deposit(1L, "key-1", new BigDecimal("100.00")))
				.expectError(IdempotencyKeyConflictException.class)
				.verify();

		verifyNoInteractions(accountDao);
	}

	@Test
	void dobleClicChocaConElUniqueYReleeElMovimientoQueGano() {
		Movement winner = new Movement(9L, 1L, new BigDecimal("100.00"), new BigDecimal("600.00"), "key-1",
				RequestHash.of(1L, new BigDecimal("100.00")), Instant.now());
		when(movementRepository.findByAccountIdAndIdempotencyKey(1L, "key-1"))
				.thenReturn(Mono.empty())
				.thenReturn(Mono.just(winner));
		when(accountDao.credit(1L, new BigDecimal("100.00"))).thenReturn(Mono.just(new BigDecimal("600.00")));
		when(movementRepository.save(any(Movement.class)))
				.thenReturn(Mono.error(new DataIntegrityViolationException("duplicate key")));

		StepVerifier.create(service.deposit(1L, "key-1", new BigDecimal("100.00")))
				.assertNext(result -> {
					assertThat(result.replayed()).isTrue();
					assertThat(result.movement()).isEqualTo(winner);
				})
				.verifyComplete();
	}
}
