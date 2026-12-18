package com.paymentsim.repository;

import com.paymentsim.domain.ProviderTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProviderTransactionRepository extends JpaRepository<ProviderTransaction, Long> {

    Optional<ProviderTransaction> findByTransactionReference(String transactionReference);
}
