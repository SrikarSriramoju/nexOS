package com.nexos.auth;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import com.password4j.Argon2Function;
import com.password4j.Hash;

@Component
public class Argon2PasswordEncoder implements PasswordEncoder {

    private final Argon2Function encoder = Argon2Function.getInstance(
            65536,   // memory (KB) — 64 MB
            3,       // iterations (time cost)
            1,       // parallelism
            32,      // hash length
            com.password4j.types.Argon2.ID
    );

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null) {
            return false;
        }
        try {
            return encoder.check(rawPassword.toString(), encodedPassword);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public String encode(CharSequence rawPassword) {
        if (rawPassword == null) {
            throw new IllegalArgumentException("Password must not be null");
        }
        Hash hash = encoder.hash(rawPassword.toString());
        return hash.getResult();
    }

    /**
     * SHA-256 hex digest of a token, used as a cookie-safe lookup key.
     * Argon2id hashes contain ',' and '$' which are invalid in Set-Cookie
     * values per RFC 6265, so we use SHA-256 to address sessions by cookie.
     */
    public String sha256Hex(String value) {
        if (value == null) return null;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}