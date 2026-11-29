package com.isp.credit.repo;

import com.isp.credit.domain.CreditSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CreditSettingsRepository extends JpaRepository<CreditSettings, Integer> { }
