package com.isp.purchasing;

import com.isp.common.web.BusinessException;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.SupplierEvent;
import com.isp.purchasing.service.SupplierService;
import com.isp.purchasing.web.Dtos.SupplierRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Supplier rules on real PostgreSQL: unique names, events, and the one-time import keeping ids. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({com.isp.purchasing.audit.Auditor.class, SupplierService.class, SupplierServiceIT.Config.class})
class SupplierServiceIT {

    @TestConfiguration
    static class Config {
        @Bean com.isp.messaging.audit.AuditClient auditClient(OutboxService outbox, org.springframework.transaction.PlatformTransactionManager tm) { return new com.isp.messaging.audit.AuditClient(outbox, tm, "test"); }
        @Bean
        OutboxService outboxService(JdbcTemplate jdbc) { return new OutboxService(jdbc); }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired SupplierService suppliers;
    @Autowired JdbcTemplate jdbc;

    private static SupplierRequest req(String name) {
        return new SupplierRequest(name, null, null, null, null, null, null, "htg", 45, null);
    }

    @Test
    void createPublishesAndNamesAreUnique() {
        var s = suppliers.create(req("Acme Foods"));
        assertThat(s.currency()).isEqualTo("HTG");
        assertThat(s.paymentTermsDays()).isEqualTo(45);
        assertThat(jdbc.queryForObject("select count(*) from outbox_events where event_type = 'supplier.upserted'",
                Long.class)).isGreaterThanOrEqualTo(1);
        assertThatThrownBy(() -> suppliers.create(req("ACME FOODS"))).isInstanceOf(BusinessException.class);
        var other = suppliers.create(req("Beta Ltd"));
        assertThatThrownBy(() -> suppliers.update(other.id(), req("acme foods"))).isInstanceOf(BusinessException.class);
        suppliers.update(other.id(), req("Beta Limited"));          // renaming to a free name works
    }

    @Test
    void importKeepsIdsAndSkipsExisting() {
        UUID id = UUID.randomUUID();
        var e = new SupplierEvent(id, "Legacy Co", "Ann", "a@x.com", "1", "addr", true, Instant.now());
        assertThat(suppliers.importExisting(List.of(e))).isEqualTo(1);
        assertThat(suppliers.get(id).name()).isEqualTo("Legacy Co");
        assertThat(suppliers.importExisting(List.of(e))).isZero();   // run again: nothing new
    }
}
