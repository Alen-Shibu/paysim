package com.paymentsim.service;

import com.paymentsim.domain.MismatchType;
import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.ProviderTransaction;
import com.paymentsim.domain.ReconciliationMismatch;
import com.paymentsim.domain.ReconciliationReport;
import com.paymentsim.domain.Transaction;
import com.paymentsim.dto.ReconciliationMismatchResponse;
import com.paymentsim.dto.ReconciliationReportResponse;
import com.paymentsim.repository.ProviderTransactionRepository;
import com.paymentsim.repository.ReconciliationMismatchRepository;
import com.paymentsim.repository.ReconciliationReportRepository;
import com.paymentsim.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Periodically compares internal transaction records against the simulated
 * provider's ledger and records any drift (missing records, status mismatch,
 * or amount mismatch) for operational review.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final TransactionRepository transactionRepository;
    private final ProviderTransactionRepository providerRepository;
    private final ReconciliationReportRepository reportRepository;
    private final ReconciliationMismatchRepository mismatchRepository;

    public ReconciliationService(TransactionRepository transactionRepository,
                                 ProviderTransactionRepository providerRepository,
                                 ReconciliationReportRepository reportRepository,
                                 ReconciliationMismatchRepository mismatchRepository) {
        this.transactionRepository = transactionRepository;
        this.providerRepository = providerRepository;
        this.reportRepository = reportRepository;
        this.mismatchRepository = mismatchRepository;
    }

    @Scheduled(fixedDelayString = "${payment-sim.reconciliation.fixed-delay-ms:60000}")
    public void runScheduledReconciliation() {
        ReconciliationReportResponse report = runReconciliation();
        if (report.mismatchCount() > 0) {
            log.warn("Reconciliation run #{} found {} mismatch(es)", report.id(), report.mismatchCount());
        } else {
            log.info("Reconciliation run #{} completed cleanly ({} matched)", report.id(), report.matchedCount());
        }
    }

    @Transactional
    public ReconciliationReportResponse runReconciliation() {
        List<Transaction> internals = transactionRepository.findAll();
        List<ProviderTransaction> providers = providerRepository.findAll();

        Map<String, ProviderTransaction> providerByRef = new LinkedHashMap<>();
        for (ProviderTransaction p : providers) {
            providerByRef.put(p.getTransactionReference(), p);
        }

        Map<String, Transaction> internalByRef = new LinkedHashMap<>();
        for (Transaction t : internals) {
            internalByRef.put(t.getReferenceId(), t);
        }

        List<MismatchDraft> drafts = new ArrayList<>();
        int matched = 0;

        for (Transaction internal : internals) {
            ProviderTransaction provider = providerByRef.get(internal.getReferenceId());

            if (provider == null) {
                // Failed/initiated internal records that never reached the provider are expected to have no provider row.
                if (internal.getStatus() == PaymentStatus.FAILED || internal.getStatus() == PaymentStatus.INITIATED) {
                    matched++;
                } else {
                    drafts.add(new MismatchDraft(
                            internal.getReferenceId(),
                            MismatchType.MISSING_IN_PROVIDER,
                            internal.getStatus(),
                            null,
                            internal.getAmount(),
                            null,
                            "Internal status is " + internal.getStatus() + " but provider has no record"
                    ));
                }
                continue;
            }

            if (internal.getAmount().compareTo(provider.getAmount()) != 0) {
                drafts.add(new MismatchDraft(
                        internal.getReferenceId(),
                        MismatchType.AMOUNT_MISMATCH,
                        internal.getStatus(),
                        provider.getProviderStatus(),
                        internal.getAmount(),
                        provider.getAmount(),
                        "Amount differs: internal=" + internal.getAmount() + ", provider=" + provider.getAmount()
                ));
            } else if (internal.getStatus() != provider.getProviderStatus()) {
                drafts.add(new MismatchDraft(
                        internal.getReferenceId(),
                        MismatchType.STATUS_MISMATCH,
                        internal.getStatus(),
                        provider.getProviderStatus(),
                        internal.getAmount(),
                        provider.getAmount(),
                        "Status differs: internal=" + internal.getStatus() + ", provider=" + provider.getProviderStatus()
                ));
            } else {
                matched++;
            }
        }

        for (ProviderTransaction provider : providers) {
            if (!internalByRef.containsKey(provider.getTransactionReference())) {
                drafts.add(new MismatchDraft(
                        provider.getTransactionReference(),
                        MismatchType.MISSING_IN_INTERNAL,
                        null,
                        provider.getProviderStatus(),
                        null,
                        provider.getAmount(),
                        "Provider recorded transaction " + provider.getProviderReference() + " missing internally"
                ));
            }
        }

        ReconciliationReport report = reportRepository.save(new ReconciliationReport(
                internals.size(),
                providers.size(),
                matched,
                drafts.size()
        ));

        List<ReconciliationMismatch> savedMismatches = new ArrayList<>();
        for (MismatchDraft d : drafts) {
            savedMismatches.add(mismatchRepository.save(new ReconciliationMismatch(
                    report.getId(),
                    d.reference(),
                    d.type(),
                    d.internalStatus(),
                    d.providerStatus(),
                    d.internalAmount(),
                    d.providerAmount(),
                    d.details()
            )));
        }

        return ReconciliationReportResponse.from(
                report,
                savedMismatches.stream().map(ReconciliationMismatchResponse::from).toList()
        );
    }

    @Transactional(readOnly = true)
    public List<ReconciliationReportResponse> listReports() {
        return reportRepository.findAllByOrderByRunAtDescIdDesc().stream()
                .map(report -> ReconciliationReportResponse.from(
                        report,
                        mismatchRepository.findByReportIdOrderByIdAsc(report.getId()).stream()
                                .map(ReconciliationMismatchResponse::from)
                                .toList()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public ReconciliationReportResponse getLatestReport() {
        return reportRepository.findFirstByOrderByRunAtDescIdDesc()
                .map(report -> ReconciliationReportResponse.from(
                        report,
                        mismatchRepository.findByReportIdOrderByIdAsc(report.getId()).stream()
                                .map(ReconciliationMismatchResponse::from)
                                .toList()
                ))
                .orElse(null);
    }

    private record MismatchDraft(
            String reference,
            MismatchType type,
            PaymentStatus internalStatus,
            PaymentStatus providerStatus,
            java.math.BigDecimal internalAmount,
            java.math.BigDecimal providerAmount,
            String details
    ) {
    }
}
