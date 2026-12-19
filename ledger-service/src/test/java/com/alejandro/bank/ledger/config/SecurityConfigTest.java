package com.alejandro.bank.ledger.config;

import com.alejandro.bank.ledger.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

// Aplicación completa (mismo patrón que customers-service): lo público responde sin token,
// la API exige autenticación, y con un JWT simulado (mockJwt()) la petición pasa la seguridad.
class SecurityConfigTest extends PostgresIntegrationTest {

	@Autowired
	WebTestClient webTestClient;

	@Test
	void readinessProbeIsPublic() {
		webTestClient.get().uri("/actuator/health/readiness")
				.exchange()
				.expectStatus().isOk();
	}

	@Test
	void openApiDocsArePublic() {
		webTestClient.get().uri("/v3/api-docs")
				.exchange()
				.expectStatus().isOk();
	}

	@Test
	void apiRequiresTokenSinTokenRespondeNoAutenticadoEnProblemDetail() {
		webTestClient.get().uri("/accounts/1")
				.exchange()
				.expectStatus().isUnauthorized()
				.expectHeader().contentType("application/problem+json")
				.expectBody()
				.jsonPath("$.title").isEqualTo("No autenticado");
	}

	@Test
	void conJwtSimuladoLaPeticionPasaLaSeguridad() {
		// Una cuenta que nunca existe (BANK-119 ya tiene GET /accounts/{id} real): el 404, no 401/403,
		// confirma que el filtro de seguridad dejó pasar la petición autenticada hasta el controlador
		webTestClient.mutateWith(mockJwt())
				.get().uri("/accounts/999999999")
				.exchange()
				.expectStatus().isNotFound();
	}
}
