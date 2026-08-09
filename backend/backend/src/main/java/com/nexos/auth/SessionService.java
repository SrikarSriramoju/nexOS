package com.nexos.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SessionService {

    private final SessionRepository sessionRepository;
    private final JwtService jwtService;
    private final Argon2PasswordEncoder passwordEncoder;

    @Transactional
    public Session createSession(User user, String userAgent, String ipAddress) {
        String refreshToken = jwtService.generateRefreshToken(user);
        String refreshTokenHash = hashToken(refreshToken);

        Session session = Session.builder()
                .user(user)
                .refreshTokenHash(refreshTokenHash)
                .expiresAt(Instant.now().plusSeconds(jwtService.getAccessTokenTtlSeconds() * 24 * 30)) // 30 days for refresh
                .userAgent(userAgent)
                .ipAddress(ipAddress)
                .build();

        return sessionRepository.save(session);
    }

    @Transactional
    public Optional<String> refreshAccessToken(String refreshToken, String userAgent, String ipAddress) {
        String refreshTokenHash = hashToken(refreshToken);
        Optional<Session> sessionOpt = sessionRepository.findByRefreshTokenHash(refreshTokenHash);

        if (sessionOpt.isEmpty()) {
            return Optional.empty();
        }

        Session session = sessionOpt.get();
        if (!session.isValid()) {
            sessionRepository.delete(session);
            return Optional.empty();
        }

        // Optional: verify user agent / IP for additional security
        // if (!session.getUserAgent().equals(userAgent) || !session.getIpAddress().equals(ipAddress))

        String newAccessToken = jwtService.generateAccessToken(session.getUser());
        return Optional.of(newAccessToken);
    }

    @Transactional
    public void revokeSession(String refreshToken) {
        String refreshTokenHash = hashToken(refreshToken);
        sessionRepository.findByRefreshTokenHash(refreshTokenHash)
                .ifPresent(session -> {
                    session.setRevokedAt(Instant.now());
                    sessionRepository.save(session);
                });
    }

    @Transactional
    public void revokeAllUserSessions(User user) {
        sessionRepository.revokeAllUserSessions(user, Instant.now());
    }

    @Transactional
    public void cleanupExpiredSessions() {
        sessionRepository.deleteExpiredSessions(Instant.now());
    }

    private String hashToken(String token) {
        // We hash the refresh token before storing (similar to password hashing)
        return passwordEncoder.encode(token);
    }

    public boolean verifyRefreshToken(String refreshToken, String storedHash) {
        return passwordEncoder.matches(refreshToken, storedHash);
    }
}