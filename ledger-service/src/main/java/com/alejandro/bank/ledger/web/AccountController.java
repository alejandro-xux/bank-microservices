package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.service.DepositService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/accounts")
@Tag(name = "Accounts", description = "Cuentas del ledger reactivo (E15)")
public class AccountController {

	private final DepositService depositService;

	public AccountController(DepositService depositService) {
		this.depositService = depositService;
	}

	@PostMapping("/{id}/deposits")
	@Operation(summary = "Registrar un depósito, reactivo e idempotente")
	@ApiResponse(responseCode = "201", description = "Movimiento registrado; balanceAfter es el saldo nuevo. "
			+ "En un reintento con la misma clave, el mismo movimiento con el header Idempotent-Replayed: true")
	@ApiResponse(responseCode = "400", description = "Monto ausente, no positivo o con más de 2 decimales, o falta la Idempotency-Key")
	@ApiResponse(responseCode = "404", description = "La cuenta no existe")
	@ApiResponse(responseCode = "409", description = "La Idempotency-Key ya se usó con otros datos")
	public Mono<ResponseEntity<MovementResponse>> deposit(
			@PathVariable Long id,
			@Parameter(description = "Clave nueva por cada depósito; la misma en cada reintento")
			@RequestHeader(IdempotencyHeaders.IDEMPOTENCY_KEY) String idempotencyKey,
			@Valid @RequestBody DepositRequest request) {
		return depositService.deposit(id, idempotencyKey, request.amount())
				.map(result -> {
					ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED);
					if (result.replayed()) {
						response.header(IdempotencyHeaders.IDEMPOTENT_REPLAYED, "true");
					}
					return response.body(MovementResponse.from(result.movement()));
				});
	}
}
