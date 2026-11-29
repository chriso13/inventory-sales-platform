package com.isp.purchasing.repo;

import com.isp.purchasing.domain.GoodsReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface GoodsReceiptRepository extends JpaRepository<GoodsReceipt, UUID> {
    List<GoodsReceipt> findByPoIdOrderByReceivedAtAsc(UUID poId);
}
