package com.hazelngrazel.app.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import com.hazelngrazel.app.d1.D1Client;
import com.hazelngrazel.app.d1.D1Utils;
import com.hazelngrazel.app.entity.GalleryEntity;

@Repository
public class GalleryRepository {

    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "id", "id",
            "createdTm", "created_tm",
            "updatedTm", "updated_tm");

    private final D1Client d1Client;

    public GalleryRepository(D1Client d1Client) {
        this.d1Client = d1Client;
    }

    public Page<GalleryEntity> findAll(Pageable pageable) {
        return page(null, List.of(), pageable);
    }

    public Page<GalleryEntity> findAllByIsDisabled(Boolean isDisabled, Pageable pageable) {
        return page("is_disabled = ?", List.of(D1Utils.toInt(isDisabled, false)), pageable);
    }

    /** Sets the disabled flag. Returns false if the image doesn't exist. */
    public boolean updateStatus(Long id, Boolean isDisabled) {
        return d1Client.execute("UPDATE gallery_entity SET is_disabled = ?, updated_tm = ? WHERE id = ?",
                D1Utils.toInt(isDisabled, false), D1Utils.now(), id) > 0;
    }

    public GalleryEntity save(GalleryEntity entity) {
        String now = D1Utils.now();
        int disabled = D1Utils.toInt(entity.getIsDisabled(), false);
        if (entity.getId() == null) {
            long id = d1Client.insert(
                    "INSERT INTO gallery_entity (image_url, is_disabled, created_tm, updated_tm) VALUES (?, ?, ?, ?)",
                    entity.getImageUrl(), disabled, now, now);
            entity.setId(id);
            entity.setCreatedTm(LocalDateTime.parse(now));
        } else {
            d1Client.execute(
                    "UPDATE gallery_entity SET image_url = ?, is_disabled = ?, updated_tm = ? WHERE id = ?",
                    entity.getImageUrl(), disabled, now, entity.getId());
        }
        entity.setUpdatedTm(LocalDateTime.parse(now));
        return entity;
    }

    /** Rows + total count in a single D1 request. */
    private Page<GalleryEntity> page(String where, List<Object> whereArgs, Pageable pageable) {
        String whereSql = where == null ? "" : " WHERE " + where;
        String orderBy = D1Utils.orderBy(pageable, SORT_COLUMNS, " ORDER BY id DESC");
        List<Map<String, Object>> rows = d1Client.query(
                "SELECT *, COUNT(*) OVER () AS total_count FROM gallery_entity" + whereSql + orderBy
                        + " LIMIT ? OFFSET ?",
                D1Utils.args(whereArgs, pageable.getPageSize(), pageable.getOffset()));
        long total;
        if (!rows.isEmpty()) {
            total = D1Utils.getLong(rows.get(0), "total_count");
        } else if (pageable.getOffset() == 0) {
            total = 0;
        } else {
            // Page past the end: only then is a separate count needed.
            total = d1Client.queryForLong("SELECT COUNT(*) FROM gallery_entity" + whereSql, whereArgs.toArray());
        }
        return new PageImpl<>(rows.stream().map(this::map).toList(), pageable, total);
    }

    private GalleryEntity map(Map<String, Object> row) {
        GalleryEntity entity = new GalleryEntity();
        entity.setId(D1Utils.getLong(row, "id"));
        entity.setImageUrl(D1Utils.getString(row, "image_url"));
        entity.setIsDisabled(D1Utils.getBoolean(row, "is_disabled"));
        entity.setCreatedTm(D1Utils.getDateTime(row, "created_tm"));
        entity.setUpdatedTm(D1Utils.getDateTime(row, "updated_tm"));
        return entity;
    }
}
