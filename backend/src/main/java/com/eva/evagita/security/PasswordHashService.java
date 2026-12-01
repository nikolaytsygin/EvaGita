package com.eva.evagita.security;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class PasswordHashService {

    private final PasswordEncoder passwordEncoder;
    private final String dummyHash;

    public PasswordHashService(PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode(java.util.UUID.randomUUID().toString());
    }

    public String encode(String rawPassword) {
        return passwordEncoder.encode(rawPassword);
    }

    public boolean matches(String rawPassword, String storedPassword) {
        boolean supported = isBcryptHash(storedPassword);
        try {
            // Invalid formats still perform BCrypt work, including unknown accounts.
            boolean matches = passwordEncoder.matches(
                    rawPassword == null ? "" : rawPassword,
                    supported ? storedPassword : dummyHash);
            return rawPassword != null && supported && matches;
        } catch (IllegalArgumentException invalidPassword) {
            return false;
        }
    }

    public boolean isBcryptHash(String value) {
        return value != null
                && value.matches("\\$2[aby]\\$(0[4-9]|[12][0-9]|3[01])\\$[./A-Za-z0-9]{53}");
    }
}
