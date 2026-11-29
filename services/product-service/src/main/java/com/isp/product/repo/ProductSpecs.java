package com.isp.product.repo;

import com.isp.product.domain.Product;
import com.isp.product.domain.ProductStatus;
import com.isp.product.domain.ProductBranch;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class ProductSpecs {
    private ProductSpecs() { }

    /** Soft-deleted products are always excluded. All other filters are optional. */
    public static Specification<Product> filter(String q, UUID categoryId, UUID supplierId, ProductStatus status) {
        return filter(q, categoryId, supplierId, status, null);
    }

    /** branchId != null keeps only products made available in that branch. */
    public static Specification<Product> filter(String q, UUID categoryId, UUID supplierId, ProductStatus status,
                                                UUID branchId) {
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.isNull(root.get("deletedAt")));
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("name")), like),
                        cb.like(cb.lower(root.get("sku")), like),
                        cb.like(cb.lower(root.get("barcode")), like)));
            }
            if (categoryId != null) {
                p.add(cb.equal(root.get("category").get("id"), categoryId));
            }
            if (supplierId != null) {
                p.add(cb.equal(root.get("supplier").get("id"), supplierId));
            }
            if (branchId != null) {
                Subquery<Long> sq = query.subquery(Long.class);
                Root<ProductBranch> pb = sq.from(ProductBranch.class);
                sq.select(cb.literal(1L)).where(cb.equal(pb.get("productId"), root.get("id")),
                        cb.equal(pb.get("branchId"), branchId), cb.isTrue(pb.get("active")));
                p.add(cb.exists(sq));
            }
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
    }
}
