package com.isp.credit.gateway;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Development gateway (default). Never use in production: it accepts whatever the confirm button says. */
@Component
@ConditionalOnProperty(name = "credit.card-gateway", havingValue = "mock", matchIfMissing = true)
public class MockCardGateway implements CardGateway {

    @Override
    public String createIntent(UUID paymentId, long amountCents, String description) {
        return "cpi_mock_" + paymentId.toString().replace("-", "");
    }
}
