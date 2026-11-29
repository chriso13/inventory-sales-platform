package com.isp.payment.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Stripe REST API (no SDK): PaymentIntents + Refunds, form-encoded, with idempotency keys. */
@Component
@ConditionalOnProperty(name = "payments.card-gateway", havingValue = "stripe")
public class StripeCardGateway implements CardGateway {

    private final RestClient http;

    public StripeCardGateway(@Value("${payments.stripe.secret-key:}") String secretKey,
                             @Value("${payments.stripe.api-base:https://api.stripe.com}") String apiBase) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("payments.card-gateway=stripe requires STRIPE_SECRET_KEY");
        }
        this.http = RestClient.builder().baseUrl(apiBase)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + secretKey).build();
    }

    @Override
    public Intent createIntent(UUID paymentId, long amountCents, String description, Map<String, String> metadata) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("amount", Long.toString(amountCents));
        form.add("currency", "usd");
        // Stripe no longer accepts payment_method_types for new accounts: the methods come from the Dashboard settings.
        // Redirect-based methods are excluded so the in-page card form can finish without leaving the POS.
        form.add("automatic_payment_methods[enabled]", "true");
        form.add("automatic_payment_methods[allow_redirects]", "never");
        form.add("description", description);
        metadata.forEach((k, v) -> form.add("metadata[" + k + "]", v));
        JsonNode json = call(() -> http.post().uri("/v1/payment_intents")
                .header("Idempotency-Key", "pi-" + paymentId)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JsonNode.class));
        return toIntent(json);
    }

    @Override
    public Intent retrieve(String intentId) {
        JsonNode json = call(() -> http.get()
                .uri("/v1/payment_intents/{id}?expand[]=latest_charge", intentId).retrieve().body(JsonNode.class));
        return toIntent(json);
    }

    @Override
    public void cancel(String intentId) {
        call(() -> http.post().uri("/v1/payment_intents/{id}/cancel", intentId)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(new LinkedMultiValueMap<String, String>())
                .retrieve().body(JsonNode.class));
    }

    @Override
    public String refund(String intentId, long amountCents, String idempotencyKey) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("payment_intent", intentId);
        form.add("amount", Long.toString(amountCents));
        JsonNode json = call(() -> http.post().uri("/v1/refunds").header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JsonNode.class));
        return json.path("id").asText();
    }

    static Intent toIntent(JsonNode j) {
        String funding = j.path("latest_charge").path("payment_method_details").path("card").path("funding")
                .asText(null);
        String error = j.path("last_payment_error").path("message").asText(null);
        return new Intent(j.path("id").asText(), j.path("client_secret").asText(null), j.path("status").asText(),
                funding, error);
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            throw new GatewayException("Stripe error " + e.getStatusCode().value() + ": "
                    + e.getResponseBodyAsString(), e);
        } catch (RestClientException e) {
            throw new GatewayException("Stripe unreachable", e);
        }
    }
}
