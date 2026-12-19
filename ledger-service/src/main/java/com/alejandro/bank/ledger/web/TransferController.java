package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.service.TransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/transfers")
@Tag(name = "Transfers", description = "Transferencias entre cuentas del ledger reactivo (E15)")
public class TransferController {

	private final TransferService transferService;

	public TransferController(TransferService transferService) {
		this.transferService = transferService;
	}

	@PostMapping
	@Operation(summary = "Transferir entre dos cuentas del mismo ledger, reactivo e idempotente")
	@ApiResponse(responseCode = "201", description = "Transferencia aplicada. En un reintento con la misma clave, "
			+ "la misma respuesta con el header Idempotent-Replayed: true")
	@ApiResponse(responseCode = "400", description = "Datos inválidos, cuenta de origen igual a la de destino, o falta la Idempotency-Key")
	@ApiResponse(responseCode = "404", description = "Alguna de las dos cuentas no existe")
	@ApiResponse(responseCode = "409", description = "La Idempotency-Key ya se usó con otros datos")
	@ApiResponse(responseCode = "422", description = "Fondos insuficientes en la cuenta de origen")
	public Mono<ResponseEntity<TransferResponse>> transfer(
			@Parameter(description = "Clave nueva por cada transferencia; la misma en cada reintento")
			@RequestHeader(IdempotencyHeaders.IDEMPOTENCY_KEY) String idempotencyKey,
			@Valid @RequestBody TransferRequest request) {
		return transferService.transfer(request.fromAccountId(), request.toAccountId(), idempotencyKey, request.amount())
				.map(result -> {
					ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED);
					if (result.replayed()) {
						response.header(IdempotencyHeaders.IDEMPOTENT_REPLAYED, "true");
					}
					return response.body(TransferResponse.from(result.debit(), result.credit()));
				});
	}
}
