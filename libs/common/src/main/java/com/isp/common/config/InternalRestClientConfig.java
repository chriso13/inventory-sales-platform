package com.isp.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.ClientHttpRequestFactories;
import org.springframework.boot.web.client.ClientHttpRequestFactorySettings;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Load-balanced (Eureka) RestClient for service-to-service REST calls: http://user-service/internal/...
 * Adds the internal API key header and short timeouts.
 */
@Configuration
public class InternalRestClientConfig {

    @Bean
    @LoadBalanced
    RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    RestClient internalRestClient(@LoadBalanced RestClient.Builder builder,
                                  @Value("${internal.api-key:}") String apiKey) {
        var settings = ClientHttpRequestFactorySettings.DEFAULTS
                .withConnectTimeout(Duration.ofSeconds(2))
                .withReadTimeout(Duration.ofSeconds(5));
        return builder.clone()
                .requestFactory(ClientHttpRequestFactories.get(settings))
                .defaultHeader("X-Internal-Key", apiKey)
                .build();
    }
}
