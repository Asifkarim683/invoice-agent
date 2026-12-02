package com.asifkarim.invoiceagent.category;

import com.asifkarim.invoiceagent.auth.AuthenticatedUser;
import com.asifkarim.invoiceagent.user.UserRole;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {

    private final CategoryRepository categoryRepository;

    public CategoryController(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @GetMapping
    public List<CategoryDto> listCategories(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        List<Category> categories = (currentUser != null && currentUser.role() == UserRole.ADMIN)
            ? categoryRepository.findAllByOrderByNameAsc()
            : categoryRepository.findAllByIsActiveTrueOrderByNameAsc();
        return categories.stream().map(CategoryDto::from).toList();
    }
}
