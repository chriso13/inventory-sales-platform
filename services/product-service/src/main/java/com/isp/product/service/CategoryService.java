package com.isp.product.service;

import com.isp.common.web.BusinessException;
import com.isp.messaging.audit.AuditEvent;
import com.isp.product.audit.Auditor;
import com.isp.product.domain.Category;
import com.isp.product.repo.CategoryRepository;
import com.isp.product.repo.ProductRepository;
import com.isp.product.web.Dtos.CategoryDto;
import com.isp.product.web.Dtos.CategoryNode;
import com.isp.product.web.Dtos.CategoryRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Two levels only: category -> subcategory. */
@Service
public class CategoryService {

    private final CategoryRepository categories;
    private final ProductRepository products;
    private final Auditor auditor;

    public CategoryService(CategoryRepository categories, ProductRepository products, Auditor auditor) {
        this.categories = categories;
        this.products = products;
        this.auditor = auditor;
    }

    @Transactional(readOnly = true)
    public List<CategoryDto> list() {
        return categories.findAll(Sort.by("name")).stream().map(CategoryDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<CategoryNode> tree() {
        List<Category> all = categories.findAll(Sort.by("name"));
        Map<UUID, List<CategoryNode>> childrenByParent = new LinkedHashMap<>();
        for (Category c : all) {
            if (c.getParent() != null) {
                childrenByParent.computeIfAbsent(c.getParent().getId(), k -> new ArrayList<>())
                        .add(new CategoryNode(c.getId(), c.getName(), c.getDescription(), c.isActive(), List.of()));
            }
        }
        return all.stream().filter(c -> c.getParent() == null)
                .map(c -> new CategoryNode(c.getId(), c.getName(), c.getDescription(), c.isActive(),
                        childrenByParent.getOrDefault(c.getId(), List.of())))
                .toList();
    }

    @Transactional
    public CategoryDto create(CategoryRequest r) {
        Category parent = resolveParent(r.parentId());
        String name = r.name().trim();
        ensureUniqueAmongSiblings(name, parent == null ? null : parent.getId(), null);
        Category c = new Category();
        c.setName(name);
        c.setDescription(r.description());
        c.setParent(parent);
        if (r.active() != null) {
            c.setActive(r.active());
        }
        Category saved = categories.save(c);
        audit("CREATE", saved, "Category " + saved.getName() + " created", null, snap(saved));
        return CategoryDto.from(saved);
    }

    @Transactional
    public CategoryDto update(UUID id, CategoryRequest r) {
        Category c = find(id);
        Category parent = resolveParent(r.parentId());
        if (parent != null && (parent.getId().equals(id) || categories.existsByParent_Id(id))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.category_depth");
        }
        String name = r.name().trim();
        ensureUniqueAmongSiblings(name, parent == null ? null : parent.getId(), id);
        Map<String, Object> before = snap(c);
        c.setName(name);
        c.setDescription(r.description());
        c.setParent(parent);
        if (r.active() != null) {
            c.setActive(r.active());
        }
        audit("UPDATE", c, "Category " + c.getName() + " changed", before, snap(c));
        return CategoryDto.from(c);
    }

    @Transactional
    public void delete(UUID id) {
        Category c = find(id);
        if (categories.existsByParent_Id(id) || products.existsByCategory_Id(id)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.category_in_use");
        }
        categories.delete(c);
        audit("DELETE", c, "Category " + c.getName() + " deleted", snap(c), null);
    }

    private static Map<String, Object> snap(Category c) {
        return Auditor.map("name", c.getName(), "description", c.getDescription(),
                "parentId", c.getParent() == null ? null : c.getParent().getId(), "active", c.isActive());
    }

    private void audit(String action, Category c, String summary, Map<String, Object> before, Map<String, Object> after) {
        auditor.save(auditor.line("PRODUCT", action).entity("CATEGORY", c.getId(), c.getName())
                .outcome(AuditEvent.SUCCESS).summary(summary).before(before).after(after));
    }

    private Category find(UUID id) {
        return categories.findById(id).orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
    }

    private Category resolveParent(UUID parentId) {
        if (parentId == null) {
            return null;
        }
        Category parent = find(parentId);
        if (parent.getParent() != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.category_depth");
        }
        return parent;
    }

    private void ensureUniqueAmongSiblings(String name, UUID parentId, UUID selfId) {
        List<Category> same = parentId == null
                ? categories.findByNameIgnoreCaseAndParentIsNull(name)
                : categories.findByNameIgnoreCaseAndParent_Id(name, parentId);
        if (same.stream().anyMatch(c -> !c.getId().equals(selfId))) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.category");
        }
    }
}
