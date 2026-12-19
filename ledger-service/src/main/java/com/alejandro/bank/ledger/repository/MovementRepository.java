package com.alejandro.bank.ledger.repository;

import com.alejandro.bank.ledger.domain.Movement;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface MovementRepository extends ReactiveCrudRepository<Movement, Long> {

	// Reintento (BANK-117/118): ¿ya existe un movimiento con esta clave para esta cuenta?
	Mono<Movement> findByAccountIdAndIdempotencyKey(Long accountId, String idempotencyKey);

	// Historial paginado (BANK-119), del más reciente al más antiguo. Spring Data R2DBC traduce el
	// Pageable a LIMIT/OFFSET en la misma consulta (paginación nativa, sin N+1); el total va aparte
	// porque los repositorios reactivos no devuelven Page (exigiría un conteo bloqueante)
	Flux<Movement> findByAccountIdOrderByIdDesc(Long accountId, Pageable pageable);

	Mono<Long> countByAccountId(Long accountId);
}
