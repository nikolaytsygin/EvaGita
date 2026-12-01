package com.eva.evagita.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordHashServiceTest {

    private PasswordHashService passwordHashService;

    @BeforeEach
    void setUp() {
        passwordHashService = new PasswordHashService(
                new BCryptPasswordEncoder()
        );
    }

    @Test
    void shouldHashPlaintextPassword() {
        String hash = passwordHashService.encode("password");

        assertNotEquals("password", hash);
        assertTrue(passwordHashService.isBcryptHash(hash));
        assertTrue(passwordHashService.matches("password", hash));
    }

    @Test
    void shouldEncodeBcryptShapedInputAsPlaintext() {
        String input = passwordHashService.encode("original");
        String encoded = passwordHashService.encode(input);
        assertNotEquals(input, encoded);
        assertTrue(passwordHashService.matches(input, encoded));
        assertFalse(passwordHashService.matches("original", encoded));
    }

    @ParameterizedTest
    @EnumSource(BCryptPasswordEncoder.BCryptVersion.class)
    void checksEachBcryptVariant(BCryptPasswordEncoder.BCryptVersion variant) {
        String hash = new BCryptPasswordEncoder(variant, 4).encode("password");
        assertTrue(passwordHashService.matches("password", hash));
        assertFalse(passwordHashService.matches("wrong", hash));
    }

    @ParameterizedTest
    @ValueSource(strings = {"legacy", "{unknown}password", "$2a$10$short", "$2a$10$!",
            "$2b$99$aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "$2x$10$aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "$2y$10$aaaaaaaaaaaaaaaaaaaaaaaaaa!aaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void rejectsExactMatchWithUnsupportedStoredValue(String stored) {
        assertFalse(passwordHashService.matches(stored, stored));
    }
}
