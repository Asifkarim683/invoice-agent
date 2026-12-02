package com.asifkarim.invoiceagent.category;

import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.auth.AuthenticatedUser;
import com.asifkarim.invoiceagent.user.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {

    private final CategoryRepository categoryRepository;
    private final CategoryService categoryService;

    public CategoryController(CategoryRepository categoryRepository, CategoryService categoryService) {
        this.categoryRepository = categoryRepository;
        this.categoryService = categoryService;
    }

    @GetMapping
    public List<CategoryDto> listCategories(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        List<Category> categories = (currentUser != null && currentUser.role() == UserRole.ADMIN)
            ? categoryRepository.findAllByOrderByNameAsc()
            : categoryRepository.findAllByIsActiveTrueOrderByNameAsc();
        return categories.stream().map(CategoryDto::from).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<CategoryDto> createCategory(
        @Valid @RequestBody CategoryRequest request,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest servletRequest
    ) {
        CategoryDto created = categoryService.create(request, currentUser.id(), AuditService.extractIp(servletRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public CategoryDto updateCategory(
        @PathVariable String id,
        @Valid @RequestBody CategoryRequest request,
        @AuthenticationPrincipal AuthenticatedUser currentUser,
        HttpServletRequest servletRequest
    ) {
        return categoryService.update(id, request, currentUser.id(), AuditService.extractIp(servletRequest));
    }
}
