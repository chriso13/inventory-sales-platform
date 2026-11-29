package com.isp.branch.repo;

import com.isp.branch.domain.ExchangeRate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExchangeRateRepository extends JpaRepository<ExchangeRate, UUID> {
    Optional<ExchangeRate> findByFromCurrencyAndToCurrencyAndEffectiveDate(String from, String to, LocalDate date);

    /** Latest rate in force on a date (effective date on or before it). */
    Optional<ExchangeRate> findFirstByFromCurrencyAndToCurrencyAndEffectiveDateLessThanEqualOrderByEffectiveDateDesc(
            String from, String to, LocalDate date);

    List<ExchangeRate> findAllByOrderByEffectiveDateDescFromCurrencyAsc();
}
