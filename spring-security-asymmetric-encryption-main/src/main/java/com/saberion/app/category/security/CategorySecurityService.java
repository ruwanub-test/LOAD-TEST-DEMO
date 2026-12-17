package com.saberion.app.category.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.saberion.app.category.Category;
import com.saberion.app.category.CategoryRepository;
import com.saberion.app.user.User;

@Service
@RequiredArgsConstructor
@Slf4j
public class CategorySecurityService {

    private final CategoryRepository categoryRepository;

    @Transactional(readOnly = true)
    public boolean isCategoryOwner(final String categoryId) {
        final Authentication authentication = SecurityContextHolder
                .getContext()
                .getAuthentication();
        final String userId = ((User) authentication.getPrincipal()).getId();
        final Category category = this.categoryRepository.findById(categoryId)
                                                         .orElseThrow(() -> new RuntimeException("Category not found"));
        return category.getCreatedBy()
                       .equals(userId) || category.getCreatedBy()
                                                  .equals("APP");
    }
}
