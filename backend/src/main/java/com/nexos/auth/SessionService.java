package com.nexos.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class SessionService {

    private final SessionRepository sessionRepository;
    private final JwtService jwtService;
    private final Argon2PasswordEncoder passwordEncoder;

    @Transactional
    public Session createSession(User user, String userAgent, String ipAddress) {
        String refreshToken = jwtService.generateRefreshToken(user);
        String refreshTokenHash = passwordEncoder.encode(refreshToken);

        Session session = Session.builder()
                .user(user)
                .refreshTokenHash(refreshTokenHash)
                .expiresAt(Instant.now().plusSeconds(jwtService.getAccessTokenTtlSeconds() * 24 * 30))
                .userAgent(userAgent)
                .ipAddress(ipAddress)
                .build();

        return sessionRepository.save(session);
    }

    @Transactional
    public Optional<String> refreshAccessToken(String refreshToken, String userAgent, String ipAddress) {
        // Look up by hashed token: we hash the incoming refresh token using
        // the same Argon2 encoder and find a matching row.
        // Because Argon2 uses a random salt, the same plaintext produces a
        // different hash each time. So we must look up by trying to verify
        // every session against the incoming token. This is O(n) per refresh
        // — fine for single-user home-server, but a smarter design (e.g.
        // store a deterministic hash like SHA-256) would scale better.
        for (Session session : sessionRepository.findAll()) {
            if (session.getRefreshTokenHash() != null
                    && passwordEncoder.matches(refreshToken, session.getRefreshTokenHash())) {
                if (!session.isValid()) {
                    sessionRepository.delete(session);
                    return Optional.empty();
                }
                String newAccessToken = jwtService.generateAccessToken(session.getUser());
                return Optional.of(newAccessToken);
            }
        }
        return Optional.empty();
    }

    @Transactional
    public void revokeSession(String refreshToken) {
        for (Session session : sessionRepository.findAll()) {
            if (session.getRefreshTokenHash() != null
                    && passwordEncoder.matches(refreshToken, session.getRefreshTokenHash())) {
                session.setRevokedAt(Instant.now());
                sessionRepository.save(session);
                return;
            }
        }
    }

    @Transactional
    public void revokeAllUserSessions(User user) {
        sessionRepository.revokeAllUserSessions(user, Instant.now());
    }

    @Transactional
    public void cleanupExpiredSessions() {
        sessionRepository.deleteExpiredSessions(Instant.now());
    }
}
