package com.paymentsim.controller;

import com.paymentsim.dto.ReconciliationReportResponse;
import com.paymentsim.service.ReconciliationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/reconciliation")
public class ReconciliationController {

    private final ReconciliationService reconciliationService;

    public ReconciliationController(ReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @PostMapping("/run")
    public ReconciliationReportResponse runNow() {
        return reconciliationService.runReconciliation();
    }

    @GetMapping("/reports")
    public List<ReconciliationReportResponse> listReports() {
        return reconciliationService.listReports();
    }

    @GetMapping("/reports/latest")
    public ResponseEntity<ReconciliationReportResponse> getLatest() {
        ReconciliationReportResponse latest = reconciliationService.getLatestReport();
        return latest != null ? ResponseEntity.ok(latest) : ResponseEntity.noContent().build();
    }
}
