package com.paymentsim.repository;

import com.paymentsim.domain.ReconciliationReport;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReconciliationReportRepository extends JpaRepository<ReconciliationReport, Long> {

    List<ReconciliationReport> findAllByOrderByRunAtDescIdDesc();

    Optional<ReconciliationReport> findFirstByOrderByRunAtDescIdDesc();
}
