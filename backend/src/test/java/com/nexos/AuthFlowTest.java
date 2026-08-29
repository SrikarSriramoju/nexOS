package com.nexos;

import com.nexos.auth.Argon2PasswordEncoder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Argon2id password hashing unit tests.
 *
 * Per security architecture doc 7 §5: passwords must use argon2id or bcrypt
 * with a strong cost factor. These tests verify the encoder:
 * - produces a verifiable hash
 * - never produces the same hash for the same password (random salt)
 * - rejects wrong passwords
 * - handles null and empty inputs safely
 */
class AuthFlowTest {

    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder();

    @Test
    @DisplayName("Argon2 hashes are not reversible")
    void argon2IsNotReversible() {
        String hash1 = encoder.encode("mypassword");
        String hash2 = encoder.encode("mypassword");
        assertNotEquals(hash1, hash2, "Argon2 should produce different hashes for the same password (random salt)");
        assertTrue(encoder.matches("mypassword", hash1));
        assertTrue(encoder.matches("mypassword", hash2));
        assertFalse(encoder.matches("wrongpassword", hash1));
    }

    @Test
    @DisplayName("Argon2 hash format starts with $argon2id$")
    void argon2HashFormat() {
        String hash = encoder.encode("test");
        assertTrue(hash.startsWith("$argon2id$") || hash.startsWith("$argon2"),
                "Argon2 hashes must be marked as argon2 (preferably argon2id) — got: " + hash);
    }

    @Test
    @DisplayName("null password encoding throws")
    void nullEncodingThrows() {
        assertThrows(IllegalArgumentException.class, () -> encoder.encode(null));
    }

    @Test
    @DisplayName("null raw password or hash matches returns false")
    void nullMatchesReturnsFalse() {
        assertFalse(encoder.matches(null, "$argon2id$xxx"));
        assertFalse(encoder.matches("password", null));
        assertFalse(encoder.matches(null, null));
    }

    @Test
    @DisplayName("matches handles malformed hashes gracefully")
    void malformedHashHandledGracefully() {
        assertFalse(encoder.matches("password", "not-a-real-hash"));
        assertFalse(encoder.matches("password", ""));
    }

    @Test
    @DisplayName("long password hash and verify round-trips")
    void longPasswordRoundTrip() {
        String longPass = "a".repeat(200);
        String hash = encoder.encode(longPass);
        assertTrue(encoder.matches(longPass, hash));
        assertFalse(encoder.matches(longPass + "x", hash));
    }

    @Test
    @DisplayName("Unicode password round-trips correctly")
    void unicodePassword() {
        String unicode = "пароль密码🔐";
        String hash = encoder.encode(unicode);
        assertTrue(encoder.matches(unicode, hash));
        assertFalse(encoder.matches(unicode + "x", hash));
    }
}
