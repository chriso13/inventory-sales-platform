package com.isp.product.repo;

import com.isp.product.domain.Category;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {
    List<Category> findByNameIgnoreCaseAndParentIsNull(String name);
    List<Category> findByNameIgnoreCaseAndParent_Id(String name, UUID parentId);
    boolean existsByParent_Id(UUID parentId);
}
