package com.alejandro.bank.ledger.repository;

import com.alejandro.bank.ledger.domain.Movement;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

public interface MovementRepository extends ReactiveCrudRepository<Movement, Long> {

	// Reintento (BANK-117): ¿ya existe un movimiento con esta clave para esta cuenta?
	Mono<Movement> findByAccountIdAndIdempotencyKey(Long accountId, String idempotencyKey);
}
