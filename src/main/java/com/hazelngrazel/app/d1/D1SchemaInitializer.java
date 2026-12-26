package com.hazelngrazel.app.d1;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/** Creates the SQLite schema in Cloudflare D1 on application startup if it does not exist. */
@Component
@Lazy(false) // nothing injects this bean, so lazy initialization would skip it
@ConditionalOnProperty(name = "cloudflare.d1.init-schema", havingValue = "true", matchIfMissing = true)
public class D1SchemaInitializer {

    private static final List<String> DDL = List.of(
            "CREATE TABLE IF NOT EXISTS category_entity (" +
                    "category_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "category_name TEXT UNIQUE, " +
                    "is_disabled INTEGER DEFAULT 0, " +
                    "created_tm TEXT, " +
                    "updated_tm TEXT)",

            "CREATE TABLE IF NOT EXISTS product_entity (" +
                    "product_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "category_id INTEGER, " +
                    "product_name TEXT, " +
                    "description TEXT, " +
                    "is_disabled INTEGER DEFAULT 0, " +
                    "is_feature INTEGER DEFAULT 0, " +
                    "created_tm TEXT, " +
                    "updated_tm TEXT, " +
                    "FOREIGN KEY (category_id) REFERENCES category_entity(category_id))",

            "CREATE TABLE IF NOT EXISTS profile_entity (" +
                    "usr_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "name TEXT, " +
                    "email TEXT UNIQUE NOT NULL, " +
                    "password TEXT, " +
                    "role TEXT)",

            "CREATE TABLE IF NOT EXISTS settings_entity (" +
                    "id INTEGER PRIMARY KEY, " +
                    "store_name TEXT, " +
                    "store_email TEXT, " +
                    "whatsapp_number TEXT, " +
                    "currency_symbol TEXT, " +
                    "store_address TEXT, " +
                    "card_cost REAL, " +
                    "tax_rate REAL, " +
                    "is_maintenance_mode INTEGER DEFAULT 0)",

            "CREATE TABLE IF NOT EXISTS gallery_entity (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "image_url TEXT, " +
                    "created_tm TEXT, " +
                    "is_disabled INTEGER DEFAULT 0, " +
                    "updated_tm TEXT)",

            "CREATE TABLE IF NOT EXISTS product_variant_entity (" +
                    "variant_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "product_id INTEGER, " +
                    "\"type\" TEXT, " +
                    "\"value\" TEXT, " +
                    "price REAL, " +
                    "FOREIGN KEY (product_id) REFERENCES product_entity(product_id))",

            "CREATE TABLE IF NOT EXISTS product_image_entity (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "product_id INTEGER, " +
                    "image_url TEXT, " +
                    "position INTEGER, " +
                    "is_active INTEGER DEFAULT 1, " +
                    "FOREIGN KEY (product_id) REFERENCES product_entity(product_id))",

            // Indexes for the per-product variant/image lookups and the product list filters
            "CREATE INDEX IF NOT EXISTS idx_variant_product ON product_variant_entity(product_id)",
            "CREATE INDEX IF NOT EXISTS idx_image_product ON product_image_entity(product_id, position)",
            "CREATE INDEX IF NOT EXISTS idx_product_category ON product_entity(category_id)",
            "CREATE INDEX IF NOT EXISTS idx_product_feature ON product_entity(is_feature, is_disabled, updated_tm)"
    );

    private final D1Client d1Client;

    public D1SchemaInitializer(D1Client d1Client) {
        this.d1Client = d1Client;
    }

    @PostConstruct
    public void initSchema() {
        // All tables and indexes in one request
        d1Client.batch(DDL.stream().map(D1Client.Statement::new).toList());
    }
}
