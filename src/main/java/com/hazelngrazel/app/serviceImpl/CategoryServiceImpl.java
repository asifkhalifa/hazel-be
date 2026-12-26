package com.hazelngrazel.app.serviceImpl;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import com.hazelngrazel.app.cache.AppCaches;
import com.hazelngrazel.app.cache.CacheKeys;
import com.hazelngrazel.app.cache.ReadThroughCache;
import com.hazelngrazel.app.cache.Snapshot;
import com.hazelngrazel.app.dto.CategoryRequest;
import com.hazelngrazel.app.entity.CategoryEntity;
import com.hazelngrazel.app.repository.CategoryRepository;
import com.hazelngrazel.app.serviceI.CategoryServiceI;

@Service
public class CategoryServiceImpl implements CategoryServiceI {

	private static final String NOT_FOUND = "Category data not found";

	@Autowired
	CategoryRepository categoryRepository;

	@Autowired
	ReadThroughCache cache;

	@AppCaches.EvictCategories
	@Override
	public void createCategory(CategoryRequest request) {
		String name = requireName(request);
		// One D1 request: insert only if no category has this name (any case)
		if (!categoryRepository.insertIfNameFree(name)) {
			throw new RuntimeException("Category name is already present");
		}
	}

	/** Answered from memory; D1 is queried per request only if there are too many categories for a snapshot. */
	@Override
	public Page<CategoryEntity> getAllCategories(int page, int size, String status, String name) {
		Pageable pageable = PageRequest.of(page, size);
		String nameFilter = (name != null && !name.trim().isEmpty()) ? name.trim() : null;
		Boolean isDisabled = (status != null && !status.trim().isEmpty())
				? status.equalsIgnoreCase("DISABLED")
				: null;
		Snapshot<CategoryEntity> all = snapshot();
		if (all.complete()) {
			return all.page(category -> (isDisabled == null || isDisabled.equals(category.getIsDisabled()))
					&& Snapshot.nameMatches(category.getCategoryName(), nameFilter), pageable);
		}
		// One D1 request: rows + total count
		return cache.get(AppCaches.CATEGORY_LIST, CacheKeys.list(page, size, status, name),
				() -> categoryRepository.findPage(nameFilter, isDisabled, pageable));
	}

	@Override
	public void refreshCache() {
		cache.refresh(AppCaches.CATEGORY_LIST, Snapshot.KEY, this::loadSnapshot);
	}

	private Snapshot<CategoryEntity> snapshot() {
		return cache.get(AppCaches.CATEGORY_LIST, Snapshot.KEY, this::loadSnapshot);
	}

	/** All categories, oldest first, in one D1 request. */
	private Snapshot<CategoryEntity> loadSnapshot() {
		return Snapshot.of(categoryRepository.findPage(null, null, Snapshot.REQUEST));
	}

	@Override
	public CategoryEntity getCategoryById(Long categoryId) {
		return snapshot().rows().stream()
				.filter(category -> categoryId.equals(category.getCategoryId()))
				.findFirst()
				.orElseGet(() -> cache.get(AppCaches.CATEGORY_BY_ID, categoryId,
						() -> categoryRepository.findById(categoryId)
								.orElseThrow(() -> new RuntimeException(NOT_FOUND))));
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
