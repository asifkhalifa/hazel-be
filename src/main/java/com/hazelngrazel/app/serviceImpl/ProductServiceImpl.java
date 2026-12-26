package com.hazelngrazel.app.serviceImpl;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hazelngrazel.app.cache.AppCaches;
import com.hazelngrazel.app.cache.CacheKeys;
import com.hazelngrazel.app.cache.ReadThroughCache;
import com.hazelngrazel.app.cache.Snapshot;
import com.hazelngrazel.app.d1.D1Client;
import com.hazelngrazel.app.dto.ProductRequest;
import com.hazelngrazel.app.dto.ProductResponse;
import com.hazelngrazel.app.dto.ProductVariantRequest;
import com.hazelngrazel.app.entity.CategoryEntity;
import com.hazelngrazel.app.entity.ProductEntity;
import com.hazelngrazel.app.entity.ProductImageEntity;
import com.hazelngrazel.app.helper.FileUploadHelper;
import com.hazelngrazel.app.repository.CategoryRepository;
import com.hazelngrazel.app.repository.ProductImageRepository;
import com.hazelngrazel.app.repository.ProductRepository;
import com.hazelngrazel.app.repository.ProductVariantRepository;
import com.hazelngrazel.app.serviceI.ProductServiceI;

@Service
public class ProductServiceImpl implements ProductServiceI {

	@Autowired
	CategoryRepository categoryRepository;

	@Autowired
	ProductRepository productRepository;

	@Autowired
	ProductImageRepository productImageRepository;

	@Autowired
	FileUploadHelper fileUploadHelper;

	@Autowired
	D1Client d1Client;

	@Autowired
	ReadThroughCache cache;

	@Autowired
	@Qualifier("ioExecutor")
	ExecutorService ioExecutor;

	private final ObjectMapper objectMapper = new ObjectMapper();

	/** An image from imagesMetadata: an existing one (id) or a new upload (file). */
	private record ImageSlot(Long existingId, MultipartFile file, int position, boolean isActive) {
	}

	/**
	 * D1 requests: 1 (insert, only if the category exists) + 1 batch (all images and variants).
	 * Image uploads to Cloudinary run in parallel.
	 */
	@AppCaches.EvictProducts
	@Override
	public void saveProduct(ProductRequest request) {

	    CategoryEntity category = new CategoryEntity();
	    category.setCategoryId(request.getCategoryId());

	    ProductEntity product = new ProductEntity();
	    product.setCategory(category);
	    product.setProductName(request.getProductName());
	    product.setDescription(request.getDescription());
	    product.setIsDisabled(request.getIsDisabled());
	    product.setIsFeature(request.getIsFeature() != null ? request.getIsFeature() : false);

	    long productId = productRepository.insertIfCategoryExists(product);
	    if (productId < 0) {
	        throw new RuntimeException("Category Not Found");
	    }

	    List<Map<String, Object>> metaList = parseImagesMetadata(request);
	    List<D1Client.Statement> writes = new ArrayList<>();

	    if (!metaList.isEmpty() && request.getFiles() != null) {
	        List<ImageSlot> newImages = imageSlots(metaList, request.getFiles()).stream()
	                .filter(slot -> slot.file() != null)
	                .toList();
	        List<String> urls = uploadAll(newImages.stream().map(ImageSlot::file).toList());
	        for (int i = 0; i < newImages.size(); i++) {
	            ImageSlot slot = newImages.get(i);
	            writes.add(ProductImageRepository.insertStatement(productId, urls.get(i), slot.position(), slot.isActive()));
	        }
	    } else if (request.getFile() != null && !request.getFile().isEmpty()) {
	        String url = uploadAll(List.of(request.getFile())).get(0);
	        writes.add(ProductImageRepository.insertStatement(productId, url, 0, true));
	    }

	    addVariantInserts(writes, productId, request.getVariants());
	    d1Client.batch(writes);
	}

	/** Answered from memory; D1 is queried per request only if there are too many products for a snapshot. */
	@Override
	public Page<ProductResponse> getAllProducts(int page, int size, String status, String name) {

	    Pageable pageable = PageRequest.of(page, size, Sort.by("productId").descending());

	    String nameFilter = (name != null && !name.trim().isEmpty()) ? name.trim() : null;
	    Boolean isDisabled = (status != null && !status.trim().isEmpty())
	            ? status.equalsIgnoreCase("DISABLED")
	            : null;

	    Snapshot<ProductResponse> all = snapshot();
	    if (all.complete()) {
	        return all.page(product -> (isDisabled == null || isDisabled.equals(product.getIsDisabled()))
	                && Snapshot.nameMatches(product.getProductName(), nameFilter), pageable);
	    }
	    // One D1 request: products + category + variants + images + total count
	    return cache.get(AppCaches.PRODUCT_LIST, CacheKeys.list(page, size, status, name),
	            () -> productRepository.findPageWithDetails(nameFilter, isDisabled, pageable).map(this::toResponse));
	}

	@Override
	public void refreshCache() {
	    cache.refresh(AppCaches.PRODUCT_LIST, Snapshot.KEY, this::loadSnapshot);
	}

	private Snapshot<ProductResponse> snapshot() {
	    return cache.get(AppCaches.PRODUCT_LIST, Snapshot.KEY, this::loadSnapshot);
	}

	/** All products, newest first, in one D1 request. */
	private Snapshot<ProductResponse> loadSnapshot() {
	    return Snapshot.of(productRepository.findPageWithDetails(null, null, Snapshot.REQUEST).map(this::toResponse));
	}

	/** One D1 request. */
	@AppCaches.EvictProducts
	@Override
	public void deleteProduct(Long productId, Boolean isDisabled) {
	    if (!productRepository.updateStatus(productId, isDisabled)) {
	        throw new RuntimeException("Product not found");
	    }
	}

	/**
	 * D1 requests: the product, category and current images are read in parallel, then every change
	 * (images, product, variants) is written in one batch, which D1 applies all-or-nothing.
	 * Image uploads to Cloudinary run in parallel.
	 */
	@AppCaches.EvictProducts
	@Override
	public void updateProduct(Long productId, ProductRequest request) {
	    CompletableFuture<Optional<ProductEntity>> productRead = async(() -> productRepository.findById(productId));
	    CompletableFuture<Optional<CategoryEntity>> categoryRead =
	            async(() -> categoryRepository.findById(request.getCategoryId()));
	    CompletableFuture<List<ProductImageEntity>> imagesRead =
	            async(() -> productImageRepository.findByProductIdOrderByPositionAsc(productId));

	    ProductEntity product = join(productRead)
	            .orElseThrow(() -> new RuntimeException("Product not found"));
	    CategoryEntity category = join(categoryRead)
	            .orElseThrow(() -> new RuntimeException("Category not found"));

	    product.setCategory(category);
	    product.setProductName(request.getProductName());
	    product.setDescription(request.getDescription());
	    if (request.getIsDisabled() != null) {
	        product.setIsDisabled(request.getIsDisabled());
	    }
	    if (request.getIsFeature() != null) {
	        product.setIsFeature(request.getIsFeature());
	    }

	    List<Map<String, Object>> metaList = parseImagesMetadata(request);
	    List<D1Client.Statement> writes = new ArrayList<>();

	    if (!metaList.isEmpty()) {
	        List<ImageSlot> slots = imageSlots(metaList, request.getFiles());
	        Map<Long, ProductImageEntity> current = join(imagesRead).stream()
	                .collect(Collectors.toMap(ProductImageEntity::getId, Function.identity()));

	        // Remove images that are no longer listed
	        Set<Long> keptIds = new HashSet<>();
	        slots.forEach(slot -> {
	            if (slot.existingId() != null) {
	                keptIds.add(slot.existingId());
	            }
	        });
	        for (Long id : current.keySet()) {
	            if (!keptIds.contains(id)) {
	                writes.add(ProductImageRepository.deleteStatement(id));
	            }
	        }

	        List<ImageSlot> newImages = slots.stream().filter(slot -> slot.file() != null).toList();
	        List<String> urls = uploadAll(newImages.stream().map(ImageSlot::file).toList());

	        int uploadIndex = 0;
	        for (ImageSlot slot : slots) {
	            if (slot.file() != null) {
	                writes.add(ProductImageRepository.insertStatement(
	                        productId, urls.get(uploadIndex++), slot.position(), slot.isActive()));
	            } else if (slot.existingId() != null && current.containsKey(slot.existingId())) {
	                writes.add(ProductImageRepository.updatePositionStatement(
	                        slot.existingId(), slot.position(), slot.isActive()));
	            }
	        }
	    } else if (request.getFile() != null && !request.getFile().isEmpty()) {
	        String url = uploadAll(List.of(request.getFile())).get(0);
	        writes.add(ProductImageRepository.deleteByProductIdStatement(productId));
	        writes.add(ProductImageRepository.insertStatement(productId, url, 0, true));
	    }

	    writes.add(ProductRepository.updateStatement(product));
	    writes.add(ProductVariantRepository.deleteByProductIdStatement(productId));
	    addVariantInserts(writes, productId, request.getVariants());

	    d1Client.batch(writes);
	}

	@Override
	public ProductResponse getProductById(Long productId) {
	    return snapshot().rows().stream()
	            .filter(product -> productId.equals(product.getProductId()))
	            .findFirst()
	            .orElseGet(() -> cache.get(AppCaches.PRODUCT_BY_ID, productId,
	                    () -> productRepository.findByIdWithDetails(productId)
	                            .map(this::toResponse)
	                            .orElseThrow(() -> new RuntimeException("Product not found"))));
	}

	/** One D1 request (variants, images and product deleted together). */
	@AppCaches.EvictProducts
	@Override
	public void hardDeleteProduct(Long productId) {
	    if (!productRepository.deleteWithChildren(productId)) {
	        throw new RuntimeException("Product not found");
	    }
	}

	/** Up to 5 featured, enabled products, latest updated first. */
	@Override
	public List<ProductResponse> getFeaturedProducts() {
	    Snapshot<ProductResponse> all = snapshot();
	    if (all.complete()) {
	        return all.rows().stream()
	                .filter(product -> Boolean.TRUE.equals(product.getIsFeature())
	                        && Boolean.FALSE.equals(product.getIsDisabled()))
	                .sorted(Comparator.comparing(ProductResponse::getUpdatedTm,
	                        Comparator.nullsFirst(Comparator.naturalOrder())).reversed())
	                .limit(5)
	                .toList();
	    }
	    return cache.get(AppCaches.FEATURED_PRODUCTS, Snapshot.KEY,
	            () -> productRepository.findFeaturedWithDetails().stream().map(this::toResponse).toList());
	}

	private ProductResponse toResponse(ProductRepository.ProductWithDetails details) {
	    ProductEntity entity = details.product();
	    List<ProductImageEntity> images = details.images();

	    ProductResponse response = new ProductResponse();
	    response.setProductId(entity.getProductId());
	    response.setCategory(entity.getCategory());
	    response.setProductName(entity.getProductName());
	    response.setDescription(entity.getDescription());
	    response.setIsDisabled(entity.getIsDisabled());
	    response.setIsFeature(entity.getIsFeature());
	    response.setCreatedTm(entity.getCreatedTm());
	    response.setUpdatedTm(entity.getUpdatedTm());
	    response.setVariants(details.variants());
	    response.setImages(images);

	    // Primary image: first active one by position, else the first image
	    String primaryUrl = images.stream()
	            .filter(img -> Boolean.TRUE.equals(img.getIsActive()))
	            .map(ProductImageEntity::getImageUrl)
	            .findFirst()
	            .orElse(images.isEmpty() ? null : images.get(0).getImageUrl());
	    response.setImageUrl(primaryUrl);

	    return response;
	}

	// ---- helpers ----

	private List<Map<String, Object>> parseImagesMetadata(ProductRequest request) {
	    String json = request.getImagesMetadata();
	    if (json == null || json.trim().isEmpty()) {
	        return List.of();
	    }
	    try {
	        return objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {});
	    } catch (Exception e) {
	        throw new RuntimeException("Failed to parse images metadata: " + e.getMessage());
	    }
	}

	/**
	 * Turns imagesMetadata into slots, in order. "existing" entries keep their id; "new" entries get
	 * their file from files[tempIndex] (skipped if the index or file is missing).
	 */
	private static List<ImageSlot> imageSlots(List<Map<String, Object>> metaList, List<MultipartFile> files) {
	    List<ImageSlot> slots = new ArrayList<>();
	    for (Map<String, Object> meta : metaList) {
	        String type = (String) meta.get("type");
	        int position = ((Number) meta.get("position")).intValue();
	        boolean isActive = meta.get("isActive") != null ? (Boolean) meta.get("isActive") : true;

	        if ("existing".equals(type)) {
	            Number id = (Number) meta.get("id");
	            if (id != null) {
	                slots.add(new ImageSlot(id.longValue(), null, position, isActive));
	            }
	        } else if ("new".equals(type) && files != null) {
	            int tempIndex = ((Number) meta.get("tempIndex")).intValue();
	            if (tempIndex >= 0 && tempIndex < files.size()) {
	                MultipartFile file = files.get(tempIndex);
	                if (file != null && !file.isEmpty()) {
	                    slots.add(new ImageSlot(null, file, position, isActive));
	                }
	            }
	        }
	    }
	    return slots;
	}

	/** Uploads all files to Cloudinary at the same time; returns their URLs in the same order. */
	private List<String> uploadAll(List<MultipartFile> files) {
	    List<CompletableFuture<String>> uploads = files.stream()
	            .map(file -> async(() -> (String) fileUploadHelper.uploadFile(file).get("secure_url")))
	            .toList();
	    return uploads.stream().map(ProductServiceImpl::join).toList();
	}

	private static void addVariantInserts(List<D1Client.Statement> writes, Long productId,
	        List<ProductVariantRequest> variants) {
	    if (variants == null) {
	        return;
	    }
	    for (ProductVariantRequest v : variants) {
	        writes.add(ProductVariantRepository.insertStatement(productId, v.getType(), v.getValue(), v.getPrice()));
	    }
	}

	private <T> CompletableFuture<T> async(Supplier<T> task) {
	    return CompletableFuture.supplyAsync(task, ioExecutor);
	}

	/** Waits for a result, rethrowing the task's own RuntimeException (so API error messages stay the same). */
	private static <T> T join(CompletableFuture<T> future) {
	    try {
	        return future.join();
	    } catch (CompletionException e) {
	        if (e.getCause() instanceof RuntimeException cause) {
	            throw cause;
	        }
	        throw e;
	    }
	}
}
