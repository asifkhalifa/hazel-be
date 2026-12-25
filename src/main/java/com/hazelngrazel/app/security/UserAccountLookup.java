package com.hazelngrazel.app.security;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

import com.hazelngrazel.app.cache.AppCaches;
import com.hazelngrazel.app.repository.UserRepository;

/**
 * Cached user lookup. The JWT filter loads the user on every authenticated request; caching it
 * saves a Cloudflare D1 round trip per admin call. Cleared when a password or account changes.
 */
@Component
public class UserAccountLookup {

    /** Immutable copy of what authentication needs (never cache Spring's mutable User object). */
    public record UserAccount(String email, String passwordHash, String role) {
    }

    private final UserRepository userRepository;

    public UserAccountLookup(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /** Returns null if there is no such user (null results are not cached). */
    @Cacheable(cacheNames = AppCaches.USERS, key = "#email.toLowerCase()", unless = "#result == null")
    public UserAccount find(String email) {
        return userRepository.findByEmailIgnoreCase(email)
                .map(u -> new UserAccount(u.getEmail(), u.getPassword(), u.getRole().name()))
                .orElse(null);
    }
}
