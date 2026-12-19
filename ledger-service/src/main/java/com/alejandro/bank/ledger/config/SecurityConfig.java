package com.alejandro.bank.ledger.config;

import com.alejandro.bank.ledger.security.ProblemDetailSecurityHandlers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

	// Rutas sin token: probes de AKS y documentación de la API (mismo patrón que customers-service)
	private static final String[] PUBLIC_PATHS = {
			"/actuator/health/**",
			"/v3/api-docs/**",
			"/swagger-ui.html",
			"/swagger-ui/**",
			"/webjars/swagger-ui/**"
	};

	// API stateless: cada petición trae su JWT (Bearer), sin sesión ni cookies, por eso CSRF no aplica.
	// Sin roles todavía: BANK-117/118 (depósitos y transferencias) deciden si hace falta distinguir
	// ADMIN/CUSTOMER, como en customers-service y accounts-service
	@Bean
	public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, JsonMapper jsonMapper) {
		ProblemDetailSecurityHandlers handlers = new ProblemDetailSecurityHandlers(jsonMapper);
		return http
				.csrf(ServerHttpSecurity.CsrfSpec::disable)
				.securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
				.authorizeExchange(exchanges -> exchanges
						.pathMatchers(PUBLIC_PATHS).permitAll()
						.anyExchange().authenticated())
				.exceptionHandling(exceptions -> exceptions
						.authenticationEntryPoint(handlers.authenticationEntryPoint())
						.accessDeniedHandler(handlers.accessDeniedHandler()))
				.oauth2ResourceServer(oauth2 -> oauth2
						.jwt(Customizer.withDefaults())
						.authenticationEntryPoint(handlers.authenticationEntryPoint())
						.accessDeniedHandler(handlers.accessDeniedHandler()))
				.build();
	}
}
