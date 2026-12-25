package com.hazelngrazel.app.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.stereotype.Service;


@Service
public class CustomUserDetailsService implements UserDetailsService {

	@Autowired
    UserAccountLookup userAccountLookup;

    @Override
    public UserDetails loadUserByUsername(String email) {
        UserAccountLookup.UserAccount user = userAccountLookup.find(email);

        if (user == null) {
            throw new RuntimeException("User Not Found..");
        }

        // A fresh User every time: Spring Security clears its password after login
        return org.springframework.security.core.userdetails.User
                .withUsername(user.email())
                .password(user.passwordHash())
                .authorities(user.role())
                .build();
    }
}
