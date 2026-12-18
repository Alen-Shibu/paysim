package com.paymentsim.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paymentsim.config.SimulatorProperties;
import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.Transaction;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.dto.ProviderWebhookPayload;
import com.paymentsim.dto.ReconciliationReportResponse;
import com.paymentsim.service.DeadLetterService;
import com.paymentsim.service.HmacSignatureUtil;
import com.paymentsim.service.IdempotencyService.IdempotentResult;
import com.paymentsim.service.PaymentService;
import com.paymentsim.service.ReconciliationService;
import com.paymentsim.service.WebhookService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Controller
public class DashboardController {

    private final PaymentService paymentService;
    private final DeadLetterService deadLetterService;
    private final ReconciliationService reconciliationService;
    private final WebhookService webhookService;
    private final SimulatorProperties properties;
    private final ObjectMapper objectMapper;

    public DashboardController(PaymentService paymentService,
                               DeadLetterService deadLetterService,
                               ReconciliationService reconciliationService,
                               WebhookService webhookService,
                               SimulatorProperties properties,
                               ObjectMapper objectMapper) {
        this.paymentService = paymentService;
        this.deadLetterService = deadLetterService;
        this.reconciliationService = reconciliationService;
        this.webhookService = webhookService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/")
    public String home() {
        return "redirect:/dashboard";
    }

    @GetMapping("/dashboard")
    public String transactionsPage(Model model) {
        List<PaymentResponse> transactions = paymentService.listPayments();
        long completedCount = transactions.stream().filter(t -> t.status() == PaymentStatus.COMPLETED).count();
        long authorizedCount = transactions.stream().filter(t -> t.status() == PaymentStatus.AUTHORIZED).count();
        long failedCount = transactions.stream().filter(t -> t.status() == PaymentStatus.FAILED).count();

        model.addAttribute("activePage", "transactions");
        model.addAttribute("transactions", transactions);
        model.addAttribute("totalCount", transactions.size());
        model.addAttribute("completedCount", completedCount);
        model.addAttribute("authorizedCount", authorizedCount);
        model.addAttribute("failedCount", failedCount);
        return "transactions";
    }

    @PostMapping("/dashboard/payments")
    public String createPaymentFromForm(
            @RequestParam String merchantId,
            @RequestParam String customerId,
            @RequestParam BigDecimal amount,
            @RequestParam String currency,
            @RequestParam(required = false) String idempotencyKey,
            @RequestParam(defaultValue = "false") boolean simulateFailure,
            RedirectAttributes redirectAttributes) {
        String effectiveKey = (idempotencyKey == null || idempotencyKey.isBlank())
                ? "web-" + UUID.randomUUID()
                : idempotencyKey.trim();
        try {
            PaymentRequest request = new PaymentRequest(merchantId, customerId, amount, currency, simulateFailure);
            IdempotentResult result = paymentService.submitPayment(effectiveKey, request);
            String note = result.replayed() ? " (idempotent replay)" : "";
            redirectAttributes.addFlashAttribute("message",
                    "Payment " + result.response().referenceId() + " -> " + result.response().status() + note);
        } catch (RuntimeException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/dashboard";
    }

    @PostMapping("/dashboard/payments/{referenceId}/webhook")
    public String simulateWebhook(
            @PathVariable String referenceId,
            @RequestParam String eventType,
            RedirectAttributes redirectAttributes) {
        try {
            String eventId = "evt-ui-" + UUID.randomUUID();
            ProviderWebhookPayload payload = new ProviderWebhookPayload(
                    eventId,
                    eventType,
                    referenceId,
                    null,
                    "payment.failed".equals(eventType) ? "Simulated failure from dashboard" : null
            );
            String rawJson = objectMapper.writeValueAsString(payload);
            String signature = HmacSignatureUtil.sign(rawJson, properties.getWebhook().getSecret());
            var ack = webhookService.handleWebhook(rawJson, signature);
            redirectAttributes.addFlashAttribute("message",
                    "Webhook " + eventType + " for " + referenceId + ": " + ack.processingStatus());
        } catch (JsonProcessingException | RuntimeException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/dashboard";
    }

    @PostMapping("/dashboard/payments/{referenceId}/refund")
    public String refundPayment(@PathVariable String referenceId, RedirectAttributes redirectAttributes) {
        try {
            PaymentResponse updated = paymentService.transitionPayment(referenceId, PaymentStatus.REFUNDED);
            redirectAttributes.addFlashAttribute("message",
                    "Transaction " + updated.referenceId() + " transitioned to " + updated.status());
        } catch (RuntimeException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/dashboard";
    }

    @GetMapping("/dlq")
    public String dlqPage(Model model) {
        model.addAttribute("activePage", "dlq");
        model.addAttribute("entries", deadLetterService.listAll());
        return "dlq";
    }

    @PostMapping("/dashboard/dlq/{id}/retry")
    public String retryDlqEntry(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            Transaction original = deadLetterService.getOriginalTransaction(id);
            String retryKey = "dlq-retry-" + id + "-" + UUID.randomUUID();
            IdempotentResult result = paymentService.submitPayment(
                    retryKey,
                    new PaymentRequest(
                            original.getMerchantId(),
                            original.getCustomerId(),
                            original.getAmount(),
                            original.getCurrency(),
                            false
                    )
            );
            deadLetterService.markRetried(id, result.response().referenceId());
            redirectAttributes.addFlashAttribute("message",
                    "DLQ #" + id + " retried as " + result.response().referenceId() + " (" + result.response().status() + ")");
        } catch (RuntimeException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/dlq";
    }

    @PostMapping("/dashboard/dlq/{id}/resolve")
    public String resolveDlqEntry(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            deadLetterService.markResolved(id);
            redirectAttributes.addFlashAttribute("message", "DLQ #" + id + " marked RESOLVED.");
        } catch (RuntimeException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/dlq";
    }

    @GetMapping("/reconciliation")
    public String reconciliationPage(Model model) {
        List<ReconciliationReportResponse> reports = reconciliationService.listReports();
        ReconciliationReportResponse latest = reports.isEmpty() ? null : reports.get(0);

        model.addAttribute("activePage", "reconciliation");
        model.addAttribute("latestReport", latest);
        model.addAttribute("reports", reports);
        return "reconciliation";
    }

    @PostMapping("/dashboard/reconciliation/run")
    public String runReconciliation(RedirectAttributes redirectAttributes) {
        ReconciliationReportResponse report = reconciliationService.runReconciliation();
        redirectAttributes.addFlashAttribute("message",
                "Reconciliation run #" + report.id() + " finished: " + report.status()
                        + " (" + report.matchedCount() + " matched, " + report.mismatchCount() + " mismatches)");
        return "redirect:/reconciliation";
    }
}
