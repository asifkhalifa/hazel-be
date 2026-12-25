package com.hazelngrazel.app.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import com.hazelngrazel.app.d1.D1Client;
import com.hazelngrazel.app.d1.D1Utils;
import com.hazelngrazel.app.entity.CategoryEntity;

@Repository
public class CategoryRepository {

    private final D1Client d1Client;

    public CategoryRepository(D1Client d1Client) {
        this.d1Client = d1Client;
    }

    /**
     * One page of categories plus the total count, in a single D1 request.
     * name and isDisabled are optional filters (null = no filter).
     */
    public Page<CategoryEntity> findPage(String name, Boolean isDisabled, Pageable pageable) {
        List<String> conditions = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (name != null) {
            conditions.add("LOWER(category_name) LIKE LOWER(?)");
            args.add("%" + name + "%");
        }
        if (isDisabled != null) {
            conditions.add("is_disabled = ?");
            args.add(D1Utils.toInt(isDisabled, false));
        }
        String whereSql = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);

        List<Map<String, Object>> rows = d1Client.query(
                "SELECT *, COUNT(*) OVER () AS total_count FROM category_entity" + whereSql
                        + " ORDER BY category_id ASC LIMIT ? OFFSET ?",
                D1Utils.args(args, pageable.getPageSize(), pageable.getOffset()));

        long total;
        if (!rows.isEmpty()) {
            total = D1Utils.getLong(rows.get(0), "total_count");
        } else if (pageable.getOffset() == 0) {
            total = 0;
        } else {
            // Page past the end: only then is a separate count needed.
            total = d1Client.queryForLong("SELECT COUNT(*) FROM category_entity" + whereSql, args.toArray());
        }
        return new PageImpl<>(rows.stream().map(this::map).toList(), pageable, total);
    }

    public Optional<CategoryEntity> findById(Long categoryId) {
        List<Map<String, Object>> rows = d1Client.query(
                "SELECT * FROM category_entity WHERE category_id = ?", categoryId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(map(rows.get(0)));
    }

    /** Inserts the category unless one with the same name (any case) exists. Returns false on a duplicate. */
    public boolean insertIfNameFree(String categoryName) {
        String now = D1Utils.now();
        return d1Client.insert(
                "INSERT INTO category_entity (category_name, is_disabled, created_tm, updated_tm) "
                        + "SELECT ?, 0, ?, ? WHERE NOT EXISTS "
                        + "(SELECT 1 FROM category_entity WHERE category_name = ? COLLATE NOCASE)",
                categoryName, now, now, categoryName) > 0;
    }

    /**
     * Renames the category unless another category already has that name (any case).
     * Returns false if nothing was updated (category missing or name taken).
     */
    public boolean renameIfNameFree(Long categoryId, String categoryName) {
        return d1Client.execute(
                "UPDATE category_entity SET category_name = ?, updated_tm = ? WHERE category_id = ? "
                        + "AND NOT EXISTS (SELECT 1 FROM category_entity "
                        + "WHERE category_name = ? COLLATE NOCASE AND category_id <> ?)",
                categoryName, D1Utils.now(), categoryId, categoryName, categoryId) > 0;
    }

    /** Sets the disabled flag. Returns false if the category doesn't exist. */
    public boolean updateStatus(Long categoryId, Boolean isDisabled) {
        return d1Client.execute(
                "UPDATE category_entity SET is_disabled = ?, updated_tm = ? WHERE category_id = ?",
                D1Utils.toInt(isDisabled, false), D1Utils.now(), categoryId) > 0;
    }

    /** Deletes the category unless products use it. Returns false if nothing was deleted. */
    public boolean deleteIfUnused(Long categoryId) {
        return d1Client.execute(
                "DELETE FROM category_entity WHERE category_id = ? "
                        + "AND NOT EXISTS (SELECT 1 FROM product_entity WHERE category_id = ?)",
                categoryId, categoryId) > 0;
    }

    private CategoryEntity map(Map<String, Object> row) {
        CategoryEntity entity = new CategoryEntity();
        entity.setCategoryId(D1Utils.getLong(row, "category_id"));
        entity.setCategoryName(D1Utils.getString(row, "category_name"));
        entity.setIsDisabled(D1Utils.getBoolean(row, "is_disabled"));
        entity.setCreatedTm(D1Utils.getDateTime(row, "created_tm"));
        entity.setUpdatedTm(D1Utils.getDateTime(row, "updated_tm"));
        return entity;
    }
}
