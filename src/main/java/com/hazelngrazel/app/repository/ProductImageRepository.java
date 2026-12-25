package com.hazelngrazel.app.repository;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import com.hazelngrazel.app.d1.D1Client;
import com.hazelngrazel.app.d1.D1Utils;
import com.hazelngrazel.app.entity.ProductImageEntity;

@Repository
public class ProductImageRepository {

    private final D1Client d1Client;

    public ProductImageRepository(D1Client d1Client) {
        this.d1Client = d1Client;
    }

    public List<ProductImageEntity> findByProductIdOrderByPositionAsc(Long productId) {
        return d1Client.query(
                "SELECT * FROM product_image_entity WHERE product_id = ? ORDER BY position ASC", productId)
                .stream().map(this::map).toList();
    }

    // ---- Statements for D1Client.batch (several writes in one request) ----

    public static D1Client.Statement insertStatement(Long productId, String imageUrl, Integer position, Boolean isActive) {
        return new D1Client.Statement(
                "INSERT INTO product_image_entity (product_id, image_url, position, is_active) VALUES (?, ?, ?, ?)",
                productId, imageUrl, position, D1Utils.toInt(isActive, true));
    }

    public static D1Client.Statement updatePositionStatement(Long id, Integer position, Boolean isActive) {
        return new D1Client.Statement(
                "UPDATE product_image_entity SET position = ?, is_active = ? WHERE id = ?",
                position, D1Utils.toInt(isActive, true), id);
    }

    public static D1Client.Statement deleteStatement(Long id) {
        return new D1Client.Statement("DELETE FROM product_image_entity WHERE id = ?", id);
    }

    public static D1Client.Statement deleteByProductIdStatement(Long productId) {
        return new D1Client.Statement("DELETE FROM product_image_entity WHERE product_id = ?", productId);
    }

    private ProductImageEntity map(Map<String, Object> row) {
        ProductImageEntity entity = new ProductImageEntity();
        entity.setId(D1Utils.getLong(row, "id"));
        entity.setProductId(D1Utils.getLong(row, "product_id"));
        entity.setImageUrl(D1Utils.getString(row, "image_url"));
        entity.setPosition(D1Utils.getInt(row, "position"));
        entity.setIsActive(D1Utils.getBoolean(row, "is_active"));
        return entity;
    }
}
