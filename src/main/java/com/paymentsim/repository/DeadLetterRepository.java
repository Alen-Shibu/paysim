package com.paymentsim.repository;

import com.paymentsim.domain.DeadLetterEntry;
import com.paymentsim.domain.DlqStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DeadLetterRepository extends JpaRepository<DeadLetterEntry, Long> {

    List<DeadLetterEntry> findAllByOrderByCreatedAtDesc();

    List<DeadLetterEntry> findByStatusOrderByCreatedAtDesc(DlqStatus status);
}
