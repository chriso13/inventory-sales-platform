package com.isp.branch;

import com.isp.common.web.BusinessException;
import com.isp.messaging.OutboxService;
import com.isp.branch.domain.Branch;
import com.isp.branch.domain.BusinessMode;
import com.isp.branch.service.Actor;
import com.isp.branch.service.ExchangeRateService;
import com.isp.branch.service.BranchService;
import com.isp.branch.web.Dtos.BranchRequest;
import com.isp.branch.web.Dtos.ConversionDto;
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

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Branch rules on real PostgreSQL: default Main Branch, branch rules, currencies, exchange rates. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({BranchService.class, ExchangeRateService.class, BranchServiceIT.Config.class})
class BranchServiceIT {

    @TestConfiguration
    static class Config {
        @Bean
        OutboxService outboxService(JdbcTemplate jdbc) { return new OutboxService(jdbc); }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired BranchService org;
    @Autowired ExchangeRateService rates;
    @Autowired JdbcTemplate jdbc;

    private static final Actor USER = new Actor("u1", "Admin");

    private BranchRequest branch(String code, String currency) {
        return new BranchRequest(code, "Branch " + code, null, null, currency, true);
    }

    @Test
    void startsWithOneMainBranch() {
        assertThat(org.branches()).hasSize(1);
        assertThat(org.branches().get(0).getId()).isEqualTo(Branch.MAIN_ID);
        assertThat(org.business().isMultiBranch()).isFalse();
    }

    @Test
    void newBranchIsPublished() {
        Branch b = org.createBranch(branch("north", "htg"));
        assertThat(b.getCode()).isEqualTo("NORTH");
        assertThat(b.getCurrency()).isEqualTo("HTG");
        Integer events = jdbc.queryForObject(
                "select count(*) from outbox_events where event_type = 'branch.created'", Integer.class);
        assertThat(events).isEqualTo(1);
    }

    @Test
    void rejectsDuplicateCodesAndBadCurrencies() {
        org.createBranch(branch("EAST", "USD"));
        assertThatThrownBy(() -> org.createBranch(branch("east", "USD"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> org.createBranch(branch("WEST", "XXQ"))).isInstanceOf(BusinessException.class);
    }

    @Test
    void mainBranchCannotBeDeactivated() {
        BranchRequest off = new BranchRequest("MAIN", "Main Branch", null, null, "USD", false);
        assertThatThrownBy(() -> org.updateBranch(Branch.MAIN_ID, off)).isInstanceOf(BusinessException.class);
    }

    @Test
    void multiBranchCannotBeTurnedOffWithTwoActiveBranches() {
        org.createBranch(branch("SOUTH", "USD"));
        assertThatThrownBy(() -> org.updateBusiness("Shop", BusinessMode.MIXED, false, "USD", USER))
                .isInstanceOf(BusinessException.class);
        assertThat(org.updateBusiness("Shop", BusinessMode.MIXED, true, "usd", USER).getDefaultCurrency()).isEqualTo("USD");
    }

    @Test
    void exchangeRatesStayInForceAndInvert() {
        rates.save("USD", "HTG", new BigDecimal("130"), LocalDate.of(2026, 1, 1), USER);
        rates.save("USD", "HTG", new BigDecimal("132"), LocalDate.of(2026, 6, 1), USER);
        assertThat(rates.rate("USD", "HTG", LocalDate.of(2026, 3, 1)).rate()).isEqualByComparingTo("130");
        assertThat(rates.rate("USD", "HTG", LocalDate.of(2026, 7, 1)).rate()).isEqualByComparingTo("132");
        ConversionDto inverse = rates.rate("HTG", "USD", LocalDate.of(2026, 7, 1));
        assertThat(inverse.inverse()).isTrue();
        assertThat(inverse.rate()).isEqualByComparingTo("0.00757576");
        assertThat(rates.rate("USD", "USD", LocalDate.now()).rate()).isEqualByComparingTo("1");
        assertThatThrownBy(() -> rates.rate("USD", "EUR", LocalDate.now())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> rates.rate("USD", "HTG", LocalDate.of(2025, 1, 1))).isInstanceOf(BusinessException.class);
    }

    @Test
    void sameDateRateIsReplacedNotDuplicated() {
        rates.save("EUR", "USD", new BigDecimal("1.05"), LocalDate.of(2026, 2, 2), USER);
        rates.save("EUR", "USD", new BigDecimal("1.07"), LocalDate.of(2026, 2, 2), USER);
        assertThat(rates.list().stream().filter(r -> r.getFromCurrency().equals("EUR")).count()).isEqualTo(1);
        assertThatThrownBy(() -> rates.save("EUR", "EUR", BigDecimal.ONE, LocalDate.now(), USER))
                .isInstanceOf(BusinessException.class);
    }
}
