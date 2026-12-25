package com.hazelngrazel.app.repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.hazelngrazel.app.d1.D1Client;
import com.hazelngrazel.app.d1.D1Utils;
import com.hazelngrazel.app.entity.ProfileEntity;
import com.hazelngrazel.app.entity.Role;

@Repository
public class UserRepository {

    private final D1Client d1Client;

    public UserRepository(D1Client d1Client) {
        this.d1Client = d1Client;
    }

    public Optional<ProfileEntity> findByEmailIgnoreCase(String email) {
        List<Map<String, Object>> rows = d1Client.query(
                "SELECT * FROM profile_entity WHERE email = ? COLLATE NOCASE", email);
        return rows.isEmpty() ? Optional.empty() : Optional.of(map(rows.get(0)));
    }

    public ProfileEntity save(ProfileEntity user) {
        String role = user.getRole() != null ? user.getRole().name() : null;
        if (user.getUsrId() == null) {
            long id = d1Client.insert(
                    "INSERT INTO profile_entity (name, email, password, role) VALUES (?, ?, ?, ?)",
                    user.getName(), user.getEmail(), user.getPassword(), role);
            user.setUsrId(id);
        } else {
            d1Client.execute(
                    "UPDATE profile_entity SET name = ?, email = ?, password = ?, role = ? WHERE usr_id = ?",
                    user.getName(), user.getEmail(), user.getPassword(), role, user.getUsrId());
        }
        return user;
    }

    private ProfileEntity map(Map<String, Object> row) {
        ProfileEntity entity = new ProfileEntity();
        entity.setUsrId(D1Utils.getLong(row, "usr_id"));
        entity.setName(D1Utils.getString(row, "name"));
        entity.setEmail(D1Utils.getString(row, "email"));
        entity.setPassword(D1Utils.getString(row, "password"));
        String role = D1Utils.getString(row, "role");
        entity.setRole(role == null ? null : Role.valueOf(role));
        return entity;
    }
}
