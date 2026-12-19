package com.alejandro.bank.ledger;

import io.r2dbc.spi.ConnectionFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;

// Spike BANK-114: Boot no publica un TransactionalOperator por sí solo (equivalente reactivo de
// @Transactional, porque R2DBC no tiene hilo fijo para un ThreadLocal); hay que construirlo a
// mano sobre el ReactiveTransactionManager. BANK-117/118 lo usan para depósitos y transferencias.
@Configuration
public class R2dbcTxConfig {

	@Bean
	public ReactiveTransactionManager transactionManager(ConnectionFactory connectionFactory) {
		return new R2dbcTransactionManager(connectionFactory);
	}

	@Bean
	public TransactionalOperator transactionalOperator(ReactiveTransactionManager transactionManager) {
		return TransactionalOperator.create(transactionManager);
	}
}
