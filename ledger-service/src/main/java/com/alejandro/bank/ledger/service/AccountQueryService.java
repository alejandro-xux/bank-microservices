package com.alejandro.bank.ledger.service;

import com.alejandro.bank.ledger.domain.Account;
import com.alejandro.bank.ledger.exception.AccountNotFoundException;
import com.alejandro.bank.ledger.repository.AccountRepository;
import com.alejandro.bank.ledger.repository.MovementRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

// Consultas reactivas de solo lectura (BANK-119): saldo actual y movimientos paginados
@Service
public class AccountQueryService {

	private final AccountRepository accountRepository;
	private final MovementRepository movementRepository;

	public AccountQueryService(AccountRepository accountRepository, MovementRepository movementRepository) {
		this.accountRepository = accountRepository;
		this.movementRepository = movementRepository;
	}

	public Mono<Account> findById(Long accountId) {
		return accountRepository.findById(accountId)
				.switchIfEmpty(Mono.error(new AccountNotFoundException(accountId)));
	}

	// 404 si la cuenta no existe, antes de ir a buscar movimientos que nunca van a aparecer. Mono.defer
	// para que el zip ni se arme mientras no se sepa que la cuenta existe (then() por sí solo no alcanza:
	// sus argumentos ya se habrían evaluado al llamar a este método)
	public Mono<MovementPage> movementHistory(Long accountId, int page, int size) {
		return findById(accountId).then(Mono.defer(() -> Mono.zip(
				movementRepository.findByAccountIdOrderByIdDesc(accountId, PageRequest.of(page, size)).collectList(),
				movementRepository.countByAccountId(accountId),
				(content, totalElements) -> new MovementPage(content, page, size, totalElements))));
	}
}
