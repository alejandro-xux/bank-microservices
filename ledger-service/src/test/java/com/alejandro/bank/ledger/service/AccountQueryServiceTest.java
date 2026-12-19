package com.alejandro.bank.ledger.service;

import com.alejandro.bank.ledger.domain.Account;
import com.alejandro.bank.ledger.domain.Movement;
import com.alejandro.bank.ledger.exception.AccountNotFoundException;
import com.alejandro.bank.ledger.repository.AccountRepository;
import com.alejandro.bank.ledger.repository.MovementRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccountQueryServiceTest {

	private final AccountRepository accountRepository = mock(AccountRepository.class);
	private final MovementRepository movementRepository = mock(MovementRepository.class);
	private final AccountQueryService service = new AccountQueryService(accountRepository, movementRepository);

	@Test
	void findByIdDevuelveLaCuenta() {
		Account account = new Account(1L, new BigDecimal("500.00"), "PEN", Instant.now(), Instant.now());
		when(accountRepository.findById(1L)).thenReturn(Mono.just(account));

		StepVerifier.create(service.findById(1L))
				.expectNext(account)
				.verifyComplete();
	}

	@Test
	void findByIdDeCuentaInexistenteTermina404() {
		when(accountRepository.findById(1L)).thenReturn(Mono.empty());

		StepVerifier.create(service.findById(1L))
				.expectError(AccountNotFoundException.class)
				.verify();
	}

	@Test
	void movementHistoryDeCuentaInexistenteNoConsultaMovimientos() {
		when(accountRepository.findById(1L)).thenReturn(Mono.empty());

		StepVerifier.create(service.movementHistory(1L, 0, 20))
				.expectError(AccountNotFoundException.class)
				.verify();

		verifyNoInteractions(movementRepository);
	}

	@Test
	void movementHistoryDevuelveLaPaginaConElTotal() {
		Account account = new Account(1L, new BigDecimal("500.00"), "PEN", Instant.now(), Instant.now());
		Movement m1 = new Movement(2L, 1L, new BigDecimal("50.00"), new BigDecimal("500.00"), "k2", "h2", Instant.now());
		Movement m2 = new Movement(1L, 1L, new BigDecimal("50.00"), new BigDecimal("450.00"), "k1", "h1", Instant.now());
		when(accountRepository.findById(1L)).thenReturn(Mono.just(account));
		when(movementRepository.findByAccountIdOrderByIdDesc(eq(1L), any(Pageable.class)))
				.thenReturn(Flux.just(m1, m2));
		when(movementRepository.countByAccountId(1L)).thenReturn(Mono.just(7L));

		StepVerifier.create(service.movementHistory(1L, 0, 2))
				.assertNext(page -> {
					assertThat(page.content()).containsExactly(m1, m2);
					assertThat(page.page()).isZero();
					assertThat(page.size()).isEqualTo(2);
					assertThat(page.totalElements()).isEqualTo(7L);
				})
				.verifyComplete();
	}
}
