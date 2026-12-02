package com.asifkarim.invoiceagent.category;

import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final AuditService auditService;

    public CategoryService(CategoryRepository categoryRepository, AuditService auditService) {
        this.categoryRepository = categoryRepository;
        this.auditService = auditService;
    }

    @Transactional
    public CategoryDto create(CategoryRequest request, String actorId, String ipAddress) {
        String name = trimOrNull(request.name());
        if (name == null || name.length() < 2 || name.length() > 60) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "Category name must be between 2 and 60 characters.");
        }
        if (categoryRepository.existsByNameIgnoreCase(name)) {
            throw new ApiException(HttpStatus.CONFLICT, "CATEGORY_EXISTS",
                "A category with this name already exists.");
        }

        Category category = new Category();
        category.setName(name);
        category.setDescription(trimOrNull(request.description()));
        category.setActive(request.isActive() == null || request.isActive());
        category = categoryRepository.save(category);

        auditService.record(
            AuditActorType.USER,
            actorId,
            "CATEGORY_CREATED",
            "category",
            category.getId(),
            Map.of("name", category.getName()),
            ipAddress
        );
        return CategoryDto.from(category);
    }

    @Transactional
    public CategoryDto update(String id, CategoryRequest request, String actorId, String ipAddress) {
        Category category = categoryRepository.findById(id)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Category not found."));

        if (request.name() != null) {
            String trimmed = trimOrNull(request.name());
            if (trimmed == null || trimmed.length() < 2 || trimmed.length() > 60) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Category name must be between 2 and 60 characters.");
            }
            categoryRepository.findByNameIgnoreCase(trimmed)
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new ApiException(HttpStatus.CONFLICT, "CATEGORY_EXISTS",
                        "A category with this name already exists.");
                });
            category.setName(trimmed);
        }
        if (request.description() != null) {
            category.setDescription(trimOrNull(request.description()));
        }
        if (request.isActive() != null) {
            category.setActive(request.isActive());
        }

        category = categoryRepository.save(category);
        auditService.record(
            AuditActorType.USER,
            actorId,
            "CATEGORY_UPDATED",
            "category",
            category.getId(),
            Map.of("name", category.getName(), "isActive", category.isActive()),
            ipAddress
        );
        return CategoryDto.from(category);
    }

    private static String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
