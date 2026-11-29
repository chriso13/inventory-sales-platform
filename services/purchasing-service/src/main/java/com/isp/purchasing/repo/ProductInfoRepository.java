package com.isp.purchasing.repo;

import com.isp.purchasing.domain.ProductInfo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProductInfoRepository extends JpaRepository<ProductInfo, UUID> { }
