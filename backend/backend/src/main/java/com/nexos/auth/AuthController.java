package com.nexos.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final JwtService jwtService;
    private final SessionService sessionService;

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request, HttpServletResponse response, HttpServletRequest httpRequest) {
        var userOpt = userService.findByUsername(request.username());
        if (userOpt.isEmpty()) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid credentials"));
        }

        User user = userOpt.get();
        if (!userService.verifyPassword(user, request.password())) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid credentials"));
        }

        String accessToken = jwtService.generateAccessToken(user);
        Session session = sessionService.createSession(user, httpRequest.getHeader("User-Agent"), httpRequest.getRemoteAddr());

        // Set refresh token as httpOnly cookie
        Cookie refreshCookie = new Cookie("refresh_token", session.getRefreshTokenHash());
        refreshCookie.setHttpOnly(true);
        refreshCookie.setSecure(true); // Requires HTTPS in production
        refreshCookie.setPath("/");
        refreshCookie.setMaxAge((int) (jwtService.getAccessTokenTtlSeconds() * 24 * 30)); // 30 days
        refreshCookie.setAttribute("SameSite", "Strict");
        response.addCookie(refreshCookie);

        // Update last login
        userService.updateLastLogin(user);

        return ResponseEntity.ok(new LoginResponse(user.getId(), user.getUsername(), user.getRole(), accessToken));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(HttpServletRequest request) {
        // Get refresh token from cookie
        String refreshToken = null;
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if ("refresh_token".equals(cookie.getName())) {
                    refreshToken = cookie.getValue();
                    break;
                }
            }
        }

        if (refreshToken == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Refresh token not found"));
        }

        // Note: We store the hash, so we need to look up by hash
        // The session service handles this
        // For simplicity, we'll need to match the hash
        return sessionService.refreshAccessToken(refreshToken, request.getHeader("User-Agent"), request.getRemoteAddr())
                .map(token -> ResponseEntity.ok(Map.of("accessToken", token)))
                .orElse(ResponseEntity.status(401).body(Map.of("error", "Invalid or expired refresh token")));
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpServletRequest request, HttpServletResponse response) {
        // Clear refresh token cookie
        Cookie cookie = new Cookie("refresh_token", "");
        cookie.setHttpOnly(true);
        cookie.setSecure(true);
        cookie.setPath("/");
        cookie.setMaxAge(0);
        cookie.setAttribute("SameSite", "Strict");
        response.addCookie(cookie);

        // Revoke session
        if (request.getCookies() != null) {
            for (Cookie c : request.getCookies()) {
                if ("refresh_token".equals(c.getName())) {
                    sessionService.revokeSession(c.getValue());
                    break;
                }
            }
        }

        return ResponseEntity.ok(Map.of("message", "Logged out"));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(HttpServletRequest request) {
        // The JWT filter will have set the user in the request
        // For now, we'll extract from auth header
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return ResponseEntity.status(401).body(Map.of("error", "Not authenticated"));
        }

        String token = authHeader.substring(7);
        if (!jwtService.validateToken(token)) {
            return ResponseEntity.status(401).body(Map.of("error", "Token expired or invalid"));
        }

        Long userId = jwtService.getUserIdFromToken(token);
        var userOpt = userService.findByUsername(jwtService.getUsernameFromToken(token));

        return userOpt.<ResponseEntity<?>>map(user -> ResponseEntity.ok(new UserInfo(user.getId(), user.getUsername(), user.getRole())))
                .orElse(ResponseEntity.status(401).body(Map.of("error", "User not found")));
    }

    public record LoginRequest(String username, String password) {}
    public record LoginResponse(Long id, String username, String role, String accessToken) {}
    public record UserInfo(Long id, String username, String role) {}
}