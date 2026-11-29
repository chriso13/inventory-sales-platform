package com.isp.product.repo;

import com.isp.product.domain.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {
    boolean existsBySku(String sku);
    boolean existsByBarcode(String barcode);
    boolean existsByCategory_Id(UUID categoryId);
    boolean existsBySupplier_Id(UUID supplierId);
    Optional<Product> findBySkuAndDeletedAtIsNull(String sku);
    Optional<Product> findByBarcodeAndDeletedAtIsNull(String barcode);
}
