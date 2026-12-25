package com.hazelngrazel.app.serviceImpl;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import com.hazelngrazel.app.cache.AppCaches;
import com.hazelngrazel.app.dto.CategoryRequest;
import com.hazelngrazel.app.entity.CategoryEntity;
import com.hazelngrazel.app.repository.CategoryRepository;
import com.hazelngrazel.app.serviceI.CategoryServiceI;

@Service
public class CategoryServiceImpl implements CategoryServiceI {

	private static final String NOT_FOUND = "Category data not found";

	@Autowired
	CategoryRepository categoryRepository;

	@AppCaches.EvictCategories
	@Override
	public void createCategory(CategoryRequest request) {
		String name = requireName(request);
		// One D1 request: insert only if no category has this name (any case)
		if (!categoryRepository.insertIfNameFree(name)) {
			throw new RuntimeException("Category name is already present");
		}
	}

	@Cacheable(cacheNames = AppCaches.CATEGORY_LIST, key = "T(com.hazelngrazel.app.cache.CacheKeys).list(#p0, #p1, #p2, #p3)")
	@Override
	public Page<CategoryEntity> getAllCategories(int page, int size, String status, String name) {
		Pageable pageable = PageRequest.of(page, size);
		String nameFilter = (name != null && !name.trim().isEmpty()) ? name.trim() : null;
		Boolean isDisabled = (status != null && !status.trim().isEmpty())
				? status.equalsIgnoreCase("DISABLED")
				: null;
		// One D1 request: rows + total count
		return categoryRepository.findPage(nameFilter, isDisabled, pageable);
	}

	@Cacheable(AppCaches.CATEGORY_BY_ID)
	@Override
	public CategoryEntity getCategoryById(Long categoryId) {
		return categoryRepository.findById(categoryId)
				.orElseThrow(() -> new RuntimeException(NOT_FOUND));
	}

	@AppCaches.EvictCategories
	@Override
	public void updateCategory(Long categoryId, CategoryRequest request) {
		String name = requireName(request);
		// One D1 request in the normal case; a second only to explain a failure
		if (!categoryRepository.renameIfNameFree(categoryId, name)) {
			if (categoryRepository.findById(categoryId).isEmpty()) {
				throw new RuntimeException(NOT_FOUND);
			}
			throw new RuntimeException("Category name is already present");
		}
	}

	@AppCaches.EvictCategories
	@Override
	public void deleteCategory(Long categoryId, Boolean isDisabled) {
		if (!categoryRepository.updateStatus(categoryId, isDisabled)) {
			throw new RuntimeException(NOT_FOUND);
		}
	}

	@AppCaches.EvictCategories
	@Override
	public void hardDeleteCategory(Long categoryId) {
		// One D1 request in the normal case; a second only to explain a failure
		if (!categoryRepository.deleteIfUnused(categoryId)) {
			if (categoryRepository.findById(categoryId).isEmpty()) {
				throw new RuntimeException(NOT_FOUND);
			}
			throw new RuntimeException("Cannot delete category because it is linked to active products. Please delete or reassign products first.");
		}
	}

	private static String requireName(CategoryRequest request) {
		if (request.getCategoryName() == null || request.getCategoryName().trim().isEmpty()) {
			throw new RuntimeException("Category name is required");
		}
		return request.getCategoryName().trim();
	}
}
