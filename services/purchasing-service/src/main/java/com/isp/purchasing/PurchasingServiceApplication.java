package com.isp.purchasing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.web.config.EnableSpringDataWebSupport;

/** Suppliers, purchase orders and goods receipts. */
@SpringBootApplication(scanBasePackages = {"com.isp.purchasing", "com.isp.common"})
@EnableSpringDataWebSupport(pageSerializationMode = EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO)
public class PurchasingServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PurchasingServiceApplication.class, args);
    }
}
