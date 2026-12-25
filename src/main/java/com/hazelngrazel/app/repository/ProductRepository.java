package com.hazelngrazel.app.repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hazelngrazel.app.d1.D1Client;
import com.hazelngrazel.app.d1.D1Utils;
import com.hazelngrazel.app.entity.CategoryEntity;
import com.hazelngrazel.app.entity.ProductEntity;
import com.hazelngrazel.app.entity.ProductImageEntity;
import com.hazelngrazel.app.entity.ProductVariantEntity;

@Repository
public class ProductRepository {

    /** Product columns plus the joined category, aliased so names don't collide. */
    private static final String SELECT = "SELECT p.*, "
            + "c.category_name AS c_category_name, c.is_disabled AS c_is_disabled, "
            + "c.created_tm AS c_created_tm, c.updated_tm AS c_updated_tm "
            + "FROM product_entity p LEFT JOIN category_entity c ON c.category_id = p.category_id";

    /**
     * Same as SELECT, plus each product's variants and images as JSON arrays and the total row
     * count (before LIMIT), so a whole page of products loads in ONE round trip to Cloudflare.
     */
    private static final String SELECT_WITH_DETAILS = "SELECT p.*, "
            + "c.category_name AS c_category_name, c.is_disabled AS c_is_disabled, "
            + "c.created_tm AS c_created_tm, c.updated_tm AS c_updated_tm, "
            + "COUNT(*) OVER () AS total_count, "
            + "(SELECT json_group_array(json_object('variant_id', v.variant_id, 'product_id', v.product_id, "
            + "'type', v.\"type\", 'value', v.\"value\", 'price', v.price)) "
            + "FROM product_variant_entity v WHERE v.product_id = p.product_id) AS variants_json, "
            + "(SELECT json_group_array(json_object('id', i.id, 'product_id', i.product_id, "
            + "'image_url', i.image_url, 'position', i.position, 'is_active', i.is_active)) "
            + "FROM product_image_entity i WHERE i.product_id = p.product_id) AS images_json "
            + "FROM product_entity p LEFT JOIN category_entity c ON c.category_id = p.category_id";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<Map<String, Object>>> ROWS = new TypeReference<>() {
    };

    /** A product with its variants (by id) and images (by position). */
    public record ProductWithDetails(ProductEntity product, List<ProductVariantEntity> variants,
            List<ProductImageEntity> images) {
    }

    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "productId", "p.product_id",
            "productName", "p.product_name",
            "createdTm", "p.created_tm",
            "updatedTm", "p.updated_tm");

    private final D1Client d1Client;

    public ProductRepository(D1Client d1Client) {
        this.d1Client = d1Client;
    }

    public Optional<ProductEntity> findById(Long productId) {
        List<Map<String, Object>> rows = d1Client.query(SELECT + " WHERE p.product_id = ?", productId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(map(rows.get(0)));
    }

    /**
     * One page of products with category, variants and images, in a single D1 request.
     * name and isDisabled are optional filters (null = no filter).
     */
    public Page<ProductWithDetails> findPageWithDetails(String name, Boolean isDisabled, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (name != null) {
            conditions.add("LOWER(p.product_name) LIKE LOWER(?)");
            args.add("%" + name + "%");
        }
        if (isDisabled != null) {
            conditions.add("p.is_disabled = ?");
            args.add(D1Utils.toInt(isDisabled, false));
        }
        String whereSql = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        String orderBy = D1Utils.orderBy(pageable, SORT_COLUMNS, " ORDER BY p.product_id DESC");

        List<Map<String, Object>> rows = d1Client.query(
                SELECT_WITH_DETAILS + whereSql + orderBy + " LIMIT ? OFFSET ?",
                D1Utils.args(args, pageable.getPageSize(), pageable.getOffset()));

        long total;
        if (!rows.isEmpty()) {
            total = D1Utils.getLong(rows.get(0), "total_count");
        } else if (pageable.getOffset() == 0) {
            total = 0;
        } else {
            // Page past the end: only then is a separate count needed.
            total = d1Client.queryForLong("SELECT COUNT(*) FROM product_entity p" + whereSql, args.toArray());
        }
        return new PageImpl<>(rows.stream().map(this::mapWithDetails).toList(), pageable, total);
    }

    /** One product with category, variants and images, in a single D1 request. */
    public Optional<ProductWithDetails> findByIdWithDetails(Long productId) {
        List<Map<String, Object>> rows = d1Client.query(SELECT_WITH_DETAILS + " WHERE p.product_id = ?", productId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(mapWithDetails(rows.get(0)));
    }

    /** Up to 5 featured, enabled products (latest updated first), in a single D1 request. */
    public List<ProductWithDetails> findFeaturedWithDetails() {
        return d1Client.query(SELECT_WITH_DETAILS
                + " WHERE p.is_feature = 1 AND p.is_disabled = 0 ORDER BY p.updated_tm DESC LIMIT 5")
                .stream().map(this::mapWithDetails).toList();
    }

    /** Inserts the product only if its category exists. Returns the new id, or -1 if the category is missing. */
    public long insertIfCategoryExists(ProductEntity entity) {
        String now = D1Utils.now();
        Long categoryId = entity.getCategory() != null ? entity.getCategory().getCategoryId() : null;
        long id = d1Client.insert(
                "INSERT INTO product_entity (category_id, product_name, description, is_disabled, is_feature, "
                        + "created_tm, updated_tm) SELECT ?, ?, ?, ?, ?, ?, ? "
                        + "WHERE EXISTS (SELECT 1 FROM category_entity WHERE category_id = ?)",
                categoryId, entity.getProductName(), entity.getDescription(),
                D1Utils.toInt(entity.getIsDisabled(), false), D1Utils.toInt(entity.getIsFeature(), false),
                now, now, categoryId);
        if (id > 0) {
            entity.setProductId(id);
            entity.setCreatedTm(LocalDateTime.parse(now));
            entity.setUpdatedTm(LocalDateTime.parse(now));
        }
        return id;
    }

    /** Sets the disabled flag. Returns false if the product doesn't exist. */
    public boolean updateStatus(Long productId, Boolean isDisabled) {
        return d1Client.execute(
                "UPDATE product_entity SET is_disabled = ?, updated_tm = ? WHERE product_id = ?",
                D1Utils.toInt(isDisabled, false), D1Utils.now(), productId) > 0;
    }

    /** Deletes the product with its variants and images in one request. Returns false if it didn't exist. */
    public boolean deleteWithChildren(Long productId) {
        List<D1Client.D1Result> results = d1Client.batch(List.of(
                ProductVariantRepository.deleteByProductIdStatement(productId),
                ProductImageRepository.deleteByProductIdStatement(productId),
                new D1Client.Statement("DELETE FROM product_entity WHERE product_id = ?", productId)));
        return D1Client.changes(results.get(2)) > 0;
    }

    /** UPDATE statement for D1Client.batch. */
    public static D1Client.Statement updateStatement(ProductEntity entity) {
        Long categoryId = entity.getCategory() != null ? entity.getCategory().getCategoryId() : null;
        return new D1Client.Statement(
                "UPDATE product_entity SET category_id = ?, product_name = ?, description = ?, is_disabled = ?, "
                        + "is_feature = ?, updated_tm = ? WHERE product_id = ?",
                categoryId, entity.getProductName(), entity.getDescription(),
                D1Utils.toInt(entity.getIsDisabled(), false), D1Utils.toInt(entity.getIsFeature(), false),
                D1Utils.now(), entity.getProductId());
    }

    private ProductEntity map(Map<String, Object> row) {
        ProductEntity entity = new ProductEntity();
        entity.setProductId(D1Utils.getLong(row, "product_id"));
        entity.setProductName(D1Utils.getString(row, "product_name"));
        entity.setDescription(D1Utils.getString(row, "description"));
        entity.setIsDisabled(D1Utils.getBoolean(row, "is_disabled"));
        entity.setIsFeature(D1Utils.getBoolean(row, "is_feature"));
        entity.setCreatedTm(D1Utils.getDateTime(row, "created_tm"));
        entity.setUpdatedTm(D1Utils.getDateTime(row, "updated_tm"));

        Long categoryId = D1Utils.getLong(row, "category_id");
        if (categoryId != null) {
            CategoryEntity category = new CategoryEntity();
            category.setCategoryId(categoryId);
            category.setCategoryName(D1Utils.getString(row, "c_category_name"));
            category.setIsDisabled(D1Utils.getBoolean(row, "c_is_disabled"));
            category.setCreatedTm(D1Utils.getDateTime(row, "c_created_tm"));
            category.setUpdatedTm(D1Utils.getDateTime(row, "c_updated_tm"));
            entity.setCategory(category);
        }
        return entity;
    }

    private ProductWithDetails mapWithDetails(Map<String, Object> row) {
        List<ProductVariantEntity> variants = new ArrayList<>(parseJson(row, "variants_json").stream().map(v -> {
            ProductVariantEntity variant = new ProductVariantEntity();
            variant.setVariantId(D1Utils.getLong(v, "variant_id"));
            variant.setProductId(D1Utils.getLong(v, "product_id"));
            variant.setType(D1Utils.getString(v, "type"));
            variant.setValue(D1Utils.getString(v, "value"));
            variant.setPrice(D1Utils.getBigDecimal(v, "price"));
            return variant;
        }).toList());
        variants.sort(Comparator.comparing(ProductVariantEntity::getVariantId,
                Comparator.nullsLast(Comparator.naturalOrder())));

        List<ProductImageEntity> images = new ArrayList<>(parseJson(row, "images_json").stream().map(i -> {
            ProductImageEntity image = new ProductImageEntity();
            image.setId(D1Utils.getLong(i, "id"));
            image.setProductId(D1Utils.getLong(i, "product_id"));
            image.setImageUrl(D1Utils.getString(i, "image_url"));
            image.setPosition(D1Utils.getInt(i, "position"));
            image.setIsActive(D1Utils.getBoolean(i, "is_active"));
            return image;
        }).toList());
        images.sort(Comparator.comparing(ProductImageEntity::getPosition,
                Comparator.nullsLast(Comparator.naturalOrder())));

        return new ProductWithDetails(map(row), variants, images);
    }

    private static List<Map<String, Object>> parseJson(Map<String, Object> row, String column) {
        String json = D1Utils.getString(row, column);
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return JSON.readValue(json, ROWS);
        } catch (Exception e) {
            throw new RuntimeException("Could not read " + column + " from D1 result", e);
        }
    }
}
