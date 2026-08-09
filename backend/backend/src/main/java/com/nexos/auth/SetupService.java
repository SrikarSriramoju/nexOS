package com.nexos.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SetupService {

    private final SetupStatusRepository setupStatusRepository;
    private final UserService userService;

    public SetupStatus getStatus() {
        return setupStatusRepository.findById(1L)
                .orElseGet(SetupStatus::notInitialized);
    }

    @Transactional
    public SetupStatus initialize(String serverName, String username, String password, String filesystemRoot) {
        SetupStatus status = getStatus();
        if (status.isInitialized()) {
            throw new IllegalStateException("NexOS is already initialized");
        }

        // Create admin user
        userService.createUser(username, password);

        // Update setup status
        SetupStatus initialized = status.initialized(serverName, filesystemRoot);
        return setupStatusRepository.save(initialized);
    }
}