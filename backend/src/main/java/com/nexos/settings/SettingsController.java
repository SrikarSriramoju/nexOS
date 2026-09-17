package com.nexos.settings;

import com.nexos.auth.User;
import com.nexos.auth.UserService;
import com.nexos.auth.model.UpdateUserSettingsRequest;
import com.nexos.auth.model.UserInfo;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final UserService userService;

    public SettingsController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/user")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public UserInfo me(Authentication authentication) {
        User user = currentUser(authentication);
        return new UserInfo(user.getId(), user.getUsername(), user.getRole());
    }

    @PutMapping("/user")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public Map<String, String> updateUser(
            @RequestBody UpdateUserSettingsRequest request,
            Authentication authentication) {
        User user = currentUser(authentication);
        boolean changed = false;
        boolean usernameChanged = request.username() != null && !request.username().isBlank()
                && !request.username().trim().equals(user.getUsername());

        if (usernameChanged) {
            user = userService.updateUsername(user, request.username());
            changed = true;
        }

        if (request.newPassword() != null && !request.newPassword().isBlank()) {
            userService.changePassword(user, request.currentPassword(), request.newPassword());
            changed = true;
        }

        if (!changed) {
            throw new IllegalArgumentException("No settings changes were provided");
        }

        return Map.of("message", "Settings updated; please log in again");
    }

    private User currentUser(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof User user) {
            return user;
        }
        throw new IllegalArgumentException("Not authenticated");
    }
}
