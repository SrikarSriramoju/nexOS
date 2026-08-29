package com.nexos.auth;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false, length = 50)
    private String username;

    @Column(nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private String role = "ADMIN";

    @Column(name = "created_at")
    private Instant createdAt = Instant.now();

    @Column(name = "last_login")
    private Instant lastLogin;

    public static User of(String username, String passwordHash) {
        return User.builder()
                .username(username)
                .passwordHash(passwordHash)
                .role("ADMIN")
                .build();
    }
}