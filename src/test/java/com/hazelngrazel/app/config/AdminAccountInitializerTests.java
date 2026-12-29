package com.hazelngrazel.app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.hazelngrazel.app.entity.ProfileEntity;
import com.hazelngrazel.app.entity.Role;
import com.hazelngrazel.app.repository.UserRepository;

class AdminAccountInitializerTests {

    private static final String EMAIL = "owner@example.com";

    private final UserRepository users = mock(UserRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private void run(String email, String password, boolean reset) {
        new AdminAccountInitializer(users, encoder, email, password, reset).run();
    }

    private ProfileEntity saved() {
        ArgumentCaptor<ProfileEntity> captor = ArgumentCaptor.forClass(ProfileEntity.class);
        verify(users).save(captor.capture());
        return captor.getValue();
    }

    private ProfileEntity existing() {
        ProfileEntity user = new ProfileEntity();
        user.setUsrId(7L);
        user.setName("Owner");
        user.setEmail(EMAIL);
        user.setPassword(encoder.encode("old-pass"));
        user.setRole(Role.ROLE_ADMIN);
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
        return user;
    }

    @Test
    void createsMissingAdminWithHashedPassword() {
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.empty());
        run(EMAIL, "test-pass", false);
        ProfileEntity admin = saved();
        assertThat(admin.getUsrId()).isNull();
        assertThat(admin.getEmail()).isEqualTo(EMAIL);
        assertThat(admin.getRole()).isEqualTo(Role.ROLE_ADMIN);
        assertThat(encoder.matches("test-pass", admin.getPassword())).isTrue();
    }

    @Test
    void keepsExistingPasswordByDefault() {
        existing();
        run(EMAIL, "test-pass", false);
        verify(users, never()).save(any());
    }

    @Test
    void resetsExistingPasswordWhenAsked() {
        existing();
        run(EMAIL, "test-pass", true);
        ProfileEntity admin = saved();
        assertThat(admin.getUsrId()).isEqualTo(7L);
        assertThat(admin.getName()).isEqualTo("Owner");
        assertThat(encoder.matches("test-pass", admin.getPassword())).isTrue();
    }

    @Test
    void doesNothingWhenNotConfigured() {
        run("", "", true);
        run(EMAIL, "", true);
        verifyNoInteractions(users);
    }
}
