package com.paymentsim.repository;

import com.paymentsim.domain.ReconciliationMismatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReconciliationMismatchRepository extends JpaRepository<ReconciliationMismatch, Long> {

    List<ReconciliationMismatch> findByReportIdOrderByIdAsc(Long reportId);
}
