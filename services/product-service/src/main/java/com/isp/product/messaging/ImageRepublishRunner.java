package com.isp.product.messaging;

import com.isp.product.service.ProductService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Products created before pictures travelled with the product event are unknown to the POS. On the first start after
 * the upgrade every product is published once more; the marker row makes sure it never runs again.
 */
@Component
public class ImageRepublishRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(ImageRepublishRunner.class);
    private static final String JOB = "republish-products-with-image";

    private final ProductService products;
    private final JdbcTemplate jdbc;

    public ImageRepublishRunner(ProductService products, JdbcTemplate jdbc) {
        this.products = products;
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            Integer claimed = jdbc.update("insert into one_time_jobs (name) values (?) on conflict do nothing", JOB);
            if (claimed != null && claimed > 0) {
                log.info("Republished {} products so the POS gets their pictures", products.republishAll());
            }
        } catch (RuntimeException e) {
            log.warn("Could not republish products: {}", e.getMessage());
            jdbc.update("delete from one_time_jobs where name = ?", JOB);
        }
    }
}
