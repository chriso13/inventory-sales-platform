package com.isp.sales.repo;

import com.isp.sales.domain.CustomerInfo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CustomerInfoRepository extends JpaRepository<CustomerInfo, UUID> { }
