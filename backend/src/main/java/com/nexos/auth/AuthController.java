package com.nexos.auth;

import com.nexos.auth.model.LoginRequest;
import com.nexos.auth.model.LoginResponse;
import com.nexos.auth.model.UserInfo;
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
    public ResponseEntity<?> login(@RequestBody LoginRequest request, HttpServletResponse response) {
        var userOpt = userService.findByUsername(request.username());
        if (userOpt.isEmpty()) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid credentials"));
        }

        User user = userOpt.get();
        if (!userService.verifyPassword(user, request.password())) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid credentials"));
        }

        String accessToken = jwtService.generateAccessToken(user);
        SessionService.SessionResult result = sessionService.createSession(user, null, null);

        Cookie refreshCookie = new Cookie("refresh_token", result.refreshToken());
        refreshCookie.setHttpOnly(true);
        refreshCookie.setSecure(true);
        refreshCookie.setPath("/");
        refreshCookie.setMaxAge((int) (jwtService.getAccessTokenTtlSeconds() * 24 * 30));
        refreshCookie.setAttribute("SameSite", "Strict");
        response.addCookie(refreshCookie);

        userService.updateLastLogin(user);

        return ResponseEntity.ok(new LoginResponse(user.getId(), user.getUsername(), user.getRole(), accessToken));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(HttpServletRequest request) {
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

        return sessionService.refreshAccessToken(refreshToken, null, null)
                .map(token -> ResponseEntity.ok(Map.of("accessToken", token)))
                .orElse(ResponseEntity.status(401).body(Map.of("error", "Invalid or expired refresh token")));
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpServletRequest request, HttpServletResponse response) {
        Cookie cookie = new Cookie("refresh_token", "");
        cookie.setHttpOnly(true);
        cookie.setSecure(true);
        cookie.setPath("/");
        cookie.setMaxAge(0);
        cookie.setAttribute("SameSite", "Strict");
        response.addCookie(cookie);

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
}
