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
}