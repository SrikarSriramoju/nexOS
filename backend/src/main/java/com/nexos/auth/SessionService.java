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
    public SessionResult createSession(User user, String userAgent, String ipAddress) {
        String refreshToken = jwtService.generateRefreshToken(user);
        String refreshTokenHash = passwordEncoder.encode(refreshToken);
        String refreshTokenLookup = passwordEncoder.sha256Hex(refreshToken);

        Session session = Session.builder()
                .user(user)
                .refreshTokenHash(refreshTokenHash)
                .refreshTokenLookup(refreshTokenLookup)
                .expiresAt(Instant.now().plusSeconds(jwtService.getRefreshTokenTtlSeconds()))
                .userAgent(userAgent)
                .ipAddress(ipAddress)
                .build();

        Session saved = sessionRepository.save(session);
        return new SessionResult(saved, refreshToken);
    }

    public record SessionResult(Session session, String refreshToken) {}

    public record RefreshResult(String accessToken, String refreshToken) {}

    @Transactional
    public Optional<RefreshResult> refreshAccessToken(String refreshToken, String userAgent, String ipAddress) {
        if (refreshToken == null) return Optional.empty();

        String lookup = passwordEncoder.sha256Hex(refreshToken);
        var sessionOpt = sessionRepository.findByRefreshTokenLookup(lookup);
        if (sessionOpt.isEmpty()) return Optional.empty();

        Session session = sessionOpt.get();
        if (!passwordEncoder.matches(refreshToken, session.getRefreshTokenHash())) {
            return Optional.empty();
        }
        if (!session.isValid()) {
            sessionRepository.delete(session);
            return Optional.empty();
        }

        User user = session.getUser();
        String newRefreshToken = jwtService.generateRefreshToken(user);
        String newLookup = passwordEncoder.sha256Hex(newRefreshToken);
        String newHash = passwordEncoder.encode(newRefreshToken);

        session.setRevokedAt(Instant.now());
        sessionRepository.save(session);

        Session replacement = Session.builder()
                .user(user)
                .refreshTokenHash(newHash)
                .refreshTokenLookup(newLookup)
                .expiresAt(Instant.now().plusSeconds(jwtService.getRefreshTokenTtlSeconds()))
                .userAgent(userAgent != null ? userAgent : session.getUserAgent())
                .ipAddress(ipAddress != null ? ipAddress : session.getIpAddress())
                .build();
        sessionRepository.save(replacement);

        return Optional.of(new RefreshResult(jwtService.generateAccessToken(user), newRefreshToken));
    }

    @Transactional
    public void revokeSession(String refreshToken) {
        if (refreshToken == null) return;
        String lookup = passwordEncoder.sha256Hex(refreshToken);
        sessionRepository.findByRefreshTokenLookup(lookup).ifPresent(session -> {
            if (passwordEncoder.matches(refreshToken, session.getRefreshTokenHash())) {
                session.setRevokedAt(Instant.now());
                sessionRepository.save(session);
            }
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
}
