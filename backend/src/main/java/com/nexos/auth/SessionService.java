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
        // Argon2id hash for verification, SHA-256 hash for cookie lookup.
        // The Argon2id hash contains ',' and '$' which are invalid in a
        // Set-Cookie value (RFC 6265), so we never put it in the cookie.
        String refreshTokenHash = passwordEncoder.encode(refreshToken);
        String refreshTokenLookup = passwordEncoder.sha256Hex(refreshToken);

        Session session = Session.builder()
                .user(user)
                .refreshTokenHash(refreshTokenHash)
                .refreshTokenLookup(refreshTokenLookup)
                .expiresAt(Instant.now().plusSeconds(jwtService.getAccessTokenTtlSeconds() * 24 * 30))
                .userAgent(userAgent)
                .ipAddress(ipAddress)
                .build();

        Session saved = sessionRepository.save(session);
        return new SessionResult(saved, refreshToken);
    }

    /** Returned by createSession so the controller can put the plain token in the cookie. */
    public record SessionResult(Session session, String refreshToken) {}

    @Transactional
    public Optional<String> refreshAccessToken(String refreshToken, String userAgent, String ipAddress) {
        if (refreshToken == null) return Optional.empty();
        // The cookie carries the plain refresh token. We look up the session
        // by SHA-256 lookup key (cookie-safe: no commas, no '$') and then
        // verify the plain token against the Argon2id hash for security.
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
        return Optional.of(jwtService.generateAccessToken(session.getUser()));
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
