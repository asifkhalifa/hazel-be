package com.hazelngrazel.app.config;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.hazelngrazel.app.cache.AppCaches;
import com.hazelngrazel.app.entity.ProfileEntity;
import com.hazelngrazel.app.entity.Role;
import com.hazelngrazel.app.repository.UserRepository;

/**
 * Creates the admin account from ADMIN_EMAIL and ADMIN_PASSWORD on startup if it doesn't exist.
 * An existing account is left alone, so a password changed on the settings page survives restarts,
 * unless ADMIN_RESET_PASSWORD=true.
 */
@Component
public class AdminAccountInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;
    private final boolean resetPassword;

    public AdminAccountInitializer(UserRepository userRepository, PasswordEncoder passwordEncoder,
            @Value("${app.admin.email:}") String email,
            @Value("${app.admin.password:}") String password,
            @Value("${app.admin.reset-password:false}") boolean resetPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.email = email.trim();
        this.password = password;
        this.resetPassword = resetPassword;
    }

    @AppCaches.EvictUsers
    @Override
    public void run(String... args) {
        if (email.isEmpty() || password.isBlank()) {
            log.info("ADMIN_EMAIL and ADMIN_PASSWORD are not both set; no admin account created");
            return;
        }

        Optional<ProfileEntity> existing = userRepository.findByEmailIgnoreCase(email);
        if (existing.isPresent() && !resetPassword) {
            return;
        }

        ProfileEntity admin = existing.orElseGet(ProfileEntity::new);
        if (existing.isEmpty()) {
            admin.setName("Admin User");
            admin.setEmail(email);
        }
        admin.setPassword(passwordEncoder.encode(password));
        admin.setRole(Role.ROLE_ADMIN);
        userRepository.save(admin);
        log.info(existing.isPresent() ? "Admin password reset" : "Admin account created");
    }
}
