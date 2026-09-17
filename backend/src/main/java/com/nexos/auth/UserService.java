package com.nexos.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final Argon2PasswordEncoder passwordEncoder;
    private final SessionService sessionService;

    @Transactional
    public User createUser(String username, String rawPassword) {
        if (userRepository.existsByUsername(username)) {
            throw new IllegalArgumentException("Username already exists");
        }
        String hash = passwordEncoder.encode(rawPassword);
        return userRepository.save(User.of(username, hash));
    }

    public Optional<User> findByUsername(String username) {
        return userRepository.findByUsername(username);
    }

    public boolean verifyPassword(User user, String rawPassword) {
        return rawPassword != null && passwordEncoder.matches(rawPassword, user.getPasswordHash());
    }

    @Transactional
    public void updateLastLogin(User user) {
        user.setLastLogin(Instant.now());
        userRepository.save(user);
    }

    @Transactional
    public void changePassword(String username, String currentPassword, String newPassword) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        changePassword(user, currentPassword, newPassword);
    }

    @Transactional
    public void changePassword(User user, String currentPassword, String newPassword) {
        validateNewPassword(newPassword);
        if (!verifyPassword(user, currentPassword)) {
            throw new IllegalArgumentException("Current password is incorrect");
        }
        if (verifyPassword(user, newPassword)) {
            throw new IllegalArgumentException("New password must be different from the current password");
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        sessionService.revokeAllUserSessions(user);
    }

    @Transactional
    public User updateUsername(User user, String newUsername) {
        if (newUsername == null || newUsername.isBlank()) {
            throw new IllegalArgumentException("Username is required");
        }
        String username = newUsername.trim();
        if (username.length() < 3 || username.length() > 50) {
            throw new IllegalArgumentException("Username must be between 3 and 50 characters");
        }
        if (!username.equals(user.getUsername()) && userRepository.existsByUsername(username)) {
            throw new IllegalArgumentException("Username already exists");
        }
        user.setUsername(username);
        User saved = userRepository.save(user);
        sessionService.revokeAllUserSessions(saved);
        return saved;
    }

    private void validateNewPassword(String newPassword) {
        if (newPassword == null || newPassword.length() < 12) {
            throw new IllegalArgumentException("Password must be at least 12 characters");
        }
        if (newPassword.equals(newPassword.toLowerCase()) || newPassword.equals(newPassword.toUpperCase())) {
            throw new IllegalArgumentException("Password must contain both uppercase and lowercase letters");
        }
        if (newPassword.chars().noneMatch(Character::isDigit)) {
            throw new IllegalArgumentException("Password must contain at least one number");
        }
    }
}
