package com.isp.payment.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.isp.common.web.BusinessException;
import com.isp.payment.gateway.StripeSignature;
import com.isp.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Public endpoint called by Stripe. Trust comes from the signature, not from a token. We do not read the result
 * from the webhook body: it only tells us which PaymentIntent changed, and we then ask Stripe for its real state.
 */
@Hidden
@RestController
@RequestMapping("/api/v1/payments/stripe")
public class StripeWebhookController {

    private final PaymentService service;
    private final ObjectMapper mapper = new ObjectMapper();
    private final String secret;

    public StripeWebhookController(PaymentService service,
                                   @Value("${payments.stripe.webhook-secret:}") String secret) {
        this.service = service;
        this.secret = secret;
    }

    @PostMapping("/webhook")
    @ResponseStatus(HttpStatus.OK)
    public void webhook(@RequestBody String payload,
                        @RequestHeader(value = "Stripe-Signature", required = false) String signature) throws Exception {
        if (!StripeSignature.verify(payload, signature, secret, 300, Instant.now())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.webhook_invalid");
        }
        JsonNode event = mapper.readTree(payload);
        String type = event.path("type").asText();
        if (type.startsWith("payment_intent.")) {
            service.syncCardByIntent(event.path("data").path("object").path("id").asText());
        }
    }
}
