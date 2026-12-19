package com.alejandro.bank.ledger.web;

import com.alejandro.bank.ledger.service.MovementPage;

import java.util.List;

// Forma propia de la página (no la de Spring Data: no es estable entre versiones)
public record MovementPageResponse(
		List<MovementResponse> content,
		int page,
		int size,
		long totalElements,
		int totalPages
) {
	public static MovementPageResponse from(MovementPage page) {
		int totalPages = page.size() == 0 ? 0 : (int) Math.ceil((double) page.totalElements() / page.size());
		return new MovementPageResponse(
				page.content().stream().map(MovementResponse::from).toList(),
				page.page(),
				page.size(),
				page.totalElements(),
				totalPages);
	}
}
