package com.alejandro.bank.ledger.service;

import com.alejandro.bank.ledger.domain.Movement;
import com.alejandro.bank.ledger.exception.IdempotencyKeyConflictException;
import com.alejandro.bank.ledger.exception.InsufficientFundsException;
import com.alejandro.bank.ledger.exception.SameAccountException;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Pruebas unitarias del servicio con StepVerifier (BANK-118), AccountDao/MovementRepository mockeados
// y TransactionalOperator como pass-through (igual patrón que DepositServiceTest)
class TransferServiceTest {

	private final AccountDao accountDao = mock(AccountDao.class);
	private final MovementRepository movementRepository = mock(MovementRepository.class);
	private final TransactionalOperator txOperator = mock(TransactionalOperator.class);
	private final TransferService service = new TransferService(accountDao, movementRepository, txOperator);

	@BeforeEach
	void transactionalOperatorPasaDeLargo() {
		when(txOperator.transactional(any(Mono.class))).thenAnswer(inv -> inv.getArgument(0));
	}

	@Test
	void transferenciaNuevaDebitaElOrigenYAcreditaElDestino() {
		when(movementRepository.findByAccountIdAndIdempotencyKey(1L, "tx-1")).thenReturn(Mono.empty());
		when(accountDao.lock(1L)).thenReturn(Mono.empty());
		when(accountDao.lock(2L)).thenReturn(Mono.empty());
		when(accountDao.debit(1L, new BigDecimal("50.00"))).thenReturn(Mono.just(new BigDecimal("450.00")));
		when(accountDao.credit(2L, new BigDecimal("50.00"))).thenReturn(Mono.just(new BigDecimal("150.00")));
		when(movementRepository.save(any(Movement.class))).thenAnswer(inv -> {
			Movement m = inv.getArgument(0);
			return Mono.just(new Movement(m.accountId() == 1L ? 10L : 11L, m.accountId(), m.amount(),
					m.balanceAfter(), m.idempotencyKey(), m.requestHash(), m.createdAt()));
		});

		StepVerifier.create(service.transfer(1L, 2L, "tx-1", new BigDecimal("50.00")))
				.assertNext(result -> {
					assertThat(result.replayed()).isFalse();
					assertThat(result.debit().accountId()).isEqualTo(1L);
					assertThat(result.debit().balanceAfter()).isEqualByComparingTo("450.00");
					assertThat(result.credit().accountId()).isEqualTo(2L);
					assertThat(result.credit().balanceAfter()).isEqualByComparingTo("150.00");
				})
				.verifyComplete();
	}

	@Test
	void mismaCuentaDeOrigenYDestinoTermina400SinTocarNada() {
		StepVerifier.create(service.transfer(1L, 1L, "tx-1", new BigDecimal("50.00")))
				.expectError(SameAccountException.class)
				.verify();

		verifyNoInteractions(accountDao, movementRepository);
	}

	@Test
	void fondosInsuficientesPropagaLaExcepcion() {
		when(movementRepository.findByAccountIdAndIdempotencyKey(1L, "tx-1")).thenReturn(Mono.empty());
		when(accountDao.lock(1L)).thenReturn(Mono.empty());
		when(accountDao.lock(2L)).thenReturn(Mono.empty());
		when(accountDao.debit(1L, new BigDecimal("50.00")))
				.thenReturn(Mono.error(new InsufficientFundsException(1L)));

		StepVerifier.create(service.transfer(1L, 2L, "tx-1", new BigDecimal("50.00")))
				.expectError(InsufficientFundsException.class)
				.verify();
	}

	@Test
	void reintentoConLaMismaClaveYMismoMontoNoVuelveAMoverPlata() {
		Movement debit = new Movement(10L, 1L, new BigDecimal("50.00"), new BigDecimal("450.00"), "tx-1",
				RequestHash.of(1L, 2L, new BigDecimal("50.00")), Instant.now());
		Movement credit = new Movement(11L, 2L, new BigDecimal("50.00"), new BigDecimal("150.00"), "tx-1",
				RequestHash.of(1L, 2L, new BigDecimal("50.00")), Instant.now());
		when(movementRepository.findByAccountIdAndIdempotencyKey(1L, "tx-1")).thenReturn(Mono.just(debit));
		when(movementRepository.findByAccountIdAndIdempotencyKey(2L, "tx-1")).thenReturn(Mono.just(credit));

		StepVerifier.create(service.transfer(1L, 2L, "tx-1", new BigDecimal("50.00")))
				.assertNext(result -> {
					assertThat(result.replayed()).isTrue();
					assertThat(result.debit()).isEqualTo(debit);
					assertThat(result.credit()).isEqualTo(credit);
				})
				.verifyComplete();

		verifyNoInteractions(accountDao);
	}

	@Test
	void mismaClaveConOtroMontoTermina409() {
		Movement debit = new Movement(10L, 1L, new BigDecimal("20.00"), new BigDecimal("480.00"), "tx-1",
				RequestHash.of(1L, 2L, new BigDecimal("20.00")), Instant.now());
		when(movementRepository.findByAccountIdAndIdempotencyKey(1L, "tx-1")).thenReturn(Mono.just(debit));

		StepVerifier.create(service.transfer(1L, 2L, "tx-1", new BigDecimal("50.00")))
				.expectError(IdempotencyKeyConflictException.class)
				.verify();

		verifyNoInteractions(accountDao);
	}

	@Test
	void dobleClicChocaConElUniqueYReleeLosDosMovimientosQueGanaron() {
		Movement debit = new Movement(10L, 1L, new BigDecimal("50.00"), new BigDecimal("450.00"), "tx-1",
				RequestHash.of(1L, 2L, new BigDecimal("50.00")), Instant.now());
		Movement credit = new Movement(11L, 2L, new BigDecimal("50.00"), new BigDecimal("150.00"), "tx-1",
				RequestHash.of(1L, 2L, new BigDecimal("50.00")), Instant.now());
		when(movementRepository.findByAccountIdAndIdempotencyKey(1L, "tx-1"))
				.thenReturn(Mono.empty())
				.thenReturn(Mono.just(debit));
		when(movementRepository.findByAccountIdAndIdempotencyKey(2L, "tx-1")).thenReturn(Mono.just(credit));
		when(accountDao.lock(1L)).thenReturn(Mono.empty());
		when(accountDao.lock(2L)).thenReturn(Mono.empty());
		when(accountDao.debit(1L, new BigDecimal("50.00"))).thenReturn(Mono.just(new BigDecimal("450.00")));
		when(movementRepository.save(any(Movement.class)))
				.thenReturn(Mono.error(new DataIntegrityViolationException("duplicate key")));

		StepVerifier.create(service.transfer(1L, 2L, "tx-1", new BigDecimal("50.00")))
				.assertNext(result -> {
					assertThat(result.replayed()).isTrue();
					assertThat(result.debit()).isEqualTo(debit);
					assertThat(result.credit()).isEqualTo(credit);
				})
				.verifyComplete();
	}
}
