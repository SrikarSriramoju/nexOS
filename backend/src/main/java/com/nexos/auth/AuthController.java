package com.nexos.auth;

import com.nexos.auth.model.ChangePasswordRequest;
import com.nexos.auth.model.LoginRequest;
import com.nexos.auth.model.LoginResponse;
import com.nexos.auth.model.UserInfo;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final JwtService jwtService;
    private final SessionService sessionService;

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request, HttpServletRequest httpRequest, HttpServletResponse response) {
        var userOpt = userService.findByUsername(request.username());
        if (userOpt.isEmpty()) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid credentials"));
        }

        User user = userOpt.get();
        if (!userService.verifyPassword(user, request.password())) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid credentials"));
        }

        String accessToken = jwtService.generateAccessToken(user);
        SessionService.SessionResult result = sessionService.createSession(
                user,
                httpRequest.getHeader("User-Agent"),
                httpRequest.getRemoteAddr()
        );

        addRefreshCookie(response, result.refreshToken(), httpRequest, jwtService.getRefreshTokenTtlSeconds());
        userService.updateLastLogin(user);

        return ResponseEntity.ok(new LoginResponse(user.getId(), user.getUsername(), user.getRole(), accessToken));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = getRefreshToken(request);
        if (refreshToken == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Refresh token not found"));
        }

        return sessionService.refreshAccessToken(
                        refreshToken,
                        request.getHeader("User-Agent"),
                        request.getRemoteAddr()
                )
                .map(result -> {
                    addRefreshCookie(response, result.refreshToken(), request, jwtService.getRefreshTokenTtlSeconds());
                    return ResponseEntity.ok(Map.of("accessToken", result.accessToken()));
                })
                .orElse(ResponseEntity.status(401).body(Map.of("error", "Invalid or expired refresh token")));
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = getRefreshToken(request);
        if (refreshToken != null) {
            sessionService.revokeSession(refreshToken);
        }

        addRefreshCookie(response, "", request, 0);
        return ResponseEntity.ok(Map.of("message", "Logged out"));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return ResponseEntity.status(401).body(Map.of("error", "Not authenticated"));
        }

        String token = authHeader.substring(7);
        if (!jwtService.validateToken(token)) {
            return ResponseEntity.status(401).body(Map.of("error", "Token expired or invalid"));
        }

        var userOpt = userService.findByUsername(jwtService.getUsernameFromToken(token));
        return userOpt.<ResponseEntity<?>>map(user ->
                        ResponseEntity.ok(new UserInfo(user.getId(), user.getUsername(), user.getRole())))
                .orElse(ResponseEntity.status(401).body(Map.of("error", "User not found")));
    }

    @PostMapping("/change-password")
    public ResponseEntity<?> changePassword(@RequestBody ChangePasswordRequest request, HttpServletRequest httpRequest) {
        String username = getAuthenticatedUsername(httpRequest);
        if (username == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Not authenticated"));
        }

        try {
            userService.changePassword(username, request.currentPassword(), request.newPassword());
            return ResponseEntity.ok(Map.of("message", "Password changed; please log in again"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    private String getAuthenticatedUsername(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) return null;
        String token = authHeader.substring(7);
        return jwtService.validateToken(token) ? jwtService.getUsernameFromToken(token) : null;
    }

    private String getRefreshToken(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()) {
            if ("refresh_token".equals(cookie.getName())) return cookie.getValue();
        }
        return null;
    }

    private void addRefreshCookie(HttpServletResponse response, String value, HttpServletRequest request, long maxAgeSeconds) {
        ResponseCookie cookie = ResponseCookie.from("refresh_token", value)
                .httpOnly(true)
                .secure(request.isSecure())
                .path("/")
                .maxAge(Duration.ofSeconds(maxAgeSeconds))
                .sameSite("Strict")
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
