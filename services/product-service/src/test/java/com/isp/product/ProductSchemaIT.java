package com.isp.product;

import com.isp.product.domain.Category;
import com.isp.product.domain.Product;
import com.isp.product.repo.CategoryRepository;
import com.isp.product.repo.ProductRepository;
import com.isp.product.repo.ProductSpecs;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the Flyway migration on real PostgreSQL and checks that the JPA mapping matches it (ddl-auto=validate). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class ProductSchemaIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    @Test
    void savesAndSearchesProducts() {
        Category c = new Category();
        c.setName("Beverages");
        categories.saveAndFlush(c);

        Product p = new Product();
        p.setSku("COLA-330");
        p.setBarcode("123456789012");
        p.setName("Cola 330ml");
        p.setCategory(c);
        p.setPurchasePrice(new BigDecimal("0.40"));
        p.setSellingPrice(new BigDecimal("1.25"));
        products.saveAndFlush(p);

        assertThat(products.findBySkuAndDeletedAtIsNull("COLA-330")).isPresent();
        assertThat(products.findByBarcodeAndDeletedAtIsNull("123456789012")).isPresent();
        assertThat(products.findAll(ProductSpecs.filter("cola", c.getId(), null, null))).hasSize(1);
        assertThat(products.findAll(ProductSpecs.filter("nothing", null, null, null))).isEmpty();
    }
}
