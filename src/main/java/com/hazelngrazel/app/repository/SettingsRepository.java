package com.hazelngrazel.app.repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.hazelngrazel.app.d1.D1Client;
import com.hazelngrazel.app.d1.D1Utils;
import com.hazelngrazel.app.entity.SettingsEntity;

@Repository
public class SettingsRepository {

    private final D1Client d1Client;

    public SettingsRepository(D1Client d1Client) {
        this.d1Client = d1Client;
    }

    public Optional<SettingsEntity> findById(Long id) {
        List<Map<String, Object>> rows = d1Client.query("SELECT * FROM settings_entity WHERE id = ?", id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(map(rows.get(0)));
    }

    /** Inserts or updates the settings row (the id is always set, 1 by default). */
    public SettingsEntity save(SettingsEntity entity) {
        if (entity.getId() == null) {
            entity.setId(1L);
        }
        d1Client.execute(
                "INSERT INTO settings_entity (id, store_name, store_email, whatsapp_number, currency_symbol, "
                        + "store_address, card_cost, tax_rate, is_maintenance_mode) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT(id) DO UPDATE SET store_name = excluded.store_name, "
                        + "store_email = excluded.store_email, whatsapp_number = excluded.whatsapp_number, "
                        + "currency_symbol = excluded.currency_symbol, store_address = excluded.store_address, "
                        + "card_cost = excluded.card_cost, tax_rate = excluded.tax_rate, "
                        + "is_maintenance_mode = excluded.is_maintenance_mode",
                entity.getId(), entity.getStoreName(), entity.getStoreEmail(), entity.getWhatsappNumber(),
                entity.getCurrencySymbol(), entity.getStoreAddress(), entity.getCardCost(), entity.getTaxRate(),
                D1Utils.toInt(entity.getIsMaintenanceMode(), false));
        return entity;
    }

    private SettingsEntity map(Map<String, Object> row) {
        SettingsEntity entity = new SettingsEntity();
        entity.setId(D1Utils.getLong(row, "id"));
        entity.setStoreName(D1Utils.getString(row, "store_name"));
        entity.setStoreEmail(D1Utils.getString(row, "store_email"));
        entity.setWhatsappNumber(D1Utils.getString(row, "whatsapp_number"));
        entity.setCurrencySymbol(D1Utils.getString(row, "currency_symbol"));
        entity.setStoreAddress(D1Utils.getString(row, "store_address"));
        entity.setCardCost(D1Utils.getBigDecimal(row, "card_cost"));
        entity.setTaxRate(D1Utils.getBigDecimal(row, "tax_rate"));
        entity.setIsMaintenanceMode(D1Utils.getBoolean(row, "is_maintenance_mode"));
        return entity;
    }
}
