package com.alejandro.bank.ledger.repository;

import com.alejandro.bank.ledger.domain.Account;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

public interface AccountRepository extends ReactiveCrudRepository<Account, Long> {
}
