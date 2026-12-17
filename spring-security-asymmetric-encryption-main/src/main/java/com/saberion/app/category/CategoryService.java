package com.saberion.app.category;

import java.util.List;

import com.saberion.app.category.request.CategoryRequest;
import com.saberion.app.category.request.CategoryUpdateRequest;
import com.saberion.app.category.response.CategoryResponse;

public interface CategoryService {

    String createCategory(CategoryRequest request, String userId);

    void updateCategory(CategoryUpdateRequest request, String catId, String userId);

    List<CategoryResponse> findAllByOwner(String userId);

    CategoryResponse findCategoryById(String catId);

    void deleteCategoryById(String catId);
}
