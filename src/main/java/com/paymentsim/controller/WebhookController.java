package com.paymentsim.controller;

import com.paymentsim.dto.WebhookAckResponse;
import com.paymentsim.service.WebhookService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/webhooks")
public class WebhookController {

    private final WebhookService webhookService;

    public WebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping("/provider")
    public ResponseEntity<WebhookAckResponse> receiveProviderWebhook(
            @RequestHeader(value = "X-Provider-Signature", required = false) String signature,
            @RequestBody String rawPayload) {
        return ResponseEntity.ok(webhookService.handleWebhook(rawPayload, signature));
    }
}
