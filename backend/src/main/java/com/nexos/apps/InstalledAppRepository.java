package com.nexos.apps;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InstalledAppRepository extends JpaRepository<InstalledApp, Long> {

    Optional<InstalledApp> findByContainerId(String containerId);

    Optional<InstalledApp> findByAppId(String appId);

    List<InstalledApp> findAllByOrderByCreatedAtDesc();

    boolean existsByAppId(String appId);
}
