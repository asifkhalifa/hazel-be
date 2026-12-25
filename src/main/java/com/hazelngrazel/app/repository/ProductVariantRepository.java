package com.hazelngrazel.app.repository;

import java.math.BigDecimal;

import com.hazelngrazel.app.d1.D1Client;

/** SQL for product variants, as statements for D1Client.batch (several writes in one request). */
public final class ProductVariantRepository {

    private ProductVariantRepository() {
    }

    public static D1Client.Statement insertStatement(Long productId, String type, String value, BigDecimal price) {
        return new D1Client.Statement(
                "INSERT INTO product_variant_entity (product_id, \"type\", \"value\", price) VALUES (?, ?, ?, ?)",
                productId, type, value, price);
    }

    public static D1Client.Statement deleteByProductIdStatement(Long productId) {
        return new D1Client.Statement("DELETE FROM product_variant_entity WHERE product_id = ?", productId);
    }
}
