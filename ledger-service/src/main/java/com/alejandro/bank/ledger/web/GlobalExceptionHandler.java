package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.exception.AccountNotFoundException;
import com.alejandro.bank.ledger.exception.IdempotencyKeyConflictException;
import com.alejandro.bank.ledger.exception.InsufficientFundsException;
import com.alejandro.bank.ledger.exception.SameAccountException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.ServerWebInputException;

import java.util.List;
import java.util.Map;

// Errores en ProblemDetail, mismo formato que customers-service (versión WebFlux)
@RestControllerAdvice
public class GlobalExceptionHandler {

	// 400: un campo con @Valid no cumple sus reglas (@NotNull, @DecimalMin, @Digits...)
	@ExceptionHandler(WebExchangeBindException.class)
	public ProblemDetail handleValidation(WebExchangeBindException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(
				HttpStatus.BAD_REQUEST, "La solicitud tiene campos inválidos");
		problem.setTitle("Datos inválidos");

		List<Map<String, String>> errors = ex.getFieldErrors().stream()
				.map(error -> Map.of(
						"field", error.getField(),
						"message", String.valueOf(error.getDefaultMessage())))
				.toList();
		problem.setProperty("errors", errors);
		return problem;
	}

	// 400: el cuerpo no es JSON válido, o falta un header/parámetro obligatorio (como Idempotency-Key)
	@ExceptionHandler(ServerWebInputException.class)
	public ProblemDetail handleBadInput(ServerWebInputException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(
				HttpStatus.BAD_REQUEST, "El cuerpo de la solicitud no es válido, o falta un parámetro obligatorio");
		problem.setTitle("Solicitud mal formada");
		return problem;
	}

	// 400: un @PathVariable/@RequestParam no cumple sus reglas
	@ExceptionHandler(HandlerMethodValidationException.class)
	public ProblemDetail handleParameterValidation(HandlerMethodValidationException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(
				HttpStatus.BAD_REQUEST, "La solicitud tiene parámetros inválidos");
		problem.setTitle("Datos inválidos");

		List<Map<String, String>> errors = ex.getParameterValidationResults().stream()
				.flatMap(result -> result.getResolvableErrors().stream()
						.map(error -> Map.of(
								"field", String.valueOf(result.getMethodParameter().getParameterName()),
								"message", String.valueOf(error.getDefaultMessage()))))
				.toList();
		problem.setProperty("errors", errors);
		return problem;
	}

	// 404: la cuenta no existe
	@ExceptionHandler(AccountNotFoundException.class)
	public ProblemDetail handleAccountNotFound(AccountNotFoundException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
		problem.setTitle("Recurso no encontrado");
		return problem;
	}

	// 409: la Idempotency-Key ya se usó con otros datos
	@ExceptionHandler(IdempotencyKeyConflictException.class)
	public ProblemDetail handleIdempotencyConflict(IdempotencyKeyConflictException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
		problem.setTitle("Idempotency-Key en conflicto");
		return problem;
	}

	// 400: transferir a la misma cuenta
	@ExceptionHandler(SameAccountException.class)
	public ProblemDetail handleSameAccount(SameAccountException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
		problem.setTitle("Datos inválidos");
		return problem;
	}

	// 422: fondos insuficientes en la cuenta de origen
	@ExceptionHandler(InsufficientFundsException.class)
	public ProblemDetail handleInsufficientFunds(InsufficientFundsException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage());
		problem.setTitle("Fondos insuficientes");
		return problem;
	}
}
