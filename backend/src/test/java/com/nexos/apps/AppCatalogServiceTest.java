package com.nexos.apps;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for AppCatalogService.
 *
 * Uses a temporary catalog file on disk rather than classpath resources,
 * so the tests don't depend on the test classpath configuration.
 */
class AppCatalogServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void catalogJsonIsValidAndParses() throws IOException {
        // Load the bundled catalog JSON directly from the source tree
        Path catalogPath = Path.of("src/main/resources/apps-catalog.json");
        if (!Files.exists(catalogPath)) {
            // Fallback for when running from a different working directory
            catalogPath = Path.of("../src/main/resources/apps-catalog.json");
        }

        List<CatalogEntry> entries = mapper.readValue(catalogPath.toFile(),
                mapper.getTypeFactory().constructCollectionType(List.class, CatalogEntry.class));

        assertFalse(entries.isEmpty(), "Catalog should not be empty");
        assertTrue(entries.size() >= 8, "Expected at least 8 bundled apps");

        // Verify all entries have required fields
        for (CatalogEntry e : entries) {
            assertNotNull(e.id());
            assertNotNull(e.name());
            assertNotNull(e.description());
            assertNotNull(e.category());
            assertNotNull(e.version());
        }
    }

    @Test
    void appDefinitionFilesAreValidJson() throws IOException {
        Path appsDir = Path.of("src/main/resources/apps");
        if (!Files.exists(appsDir)) {
            appsDir = Path.of("../src/main/resources/apps");
        }

        assertTrue(Files.isDirectory(appsDir), "apps directory should exist");

        List<Path> defFiles = Files.list(appsDir)
                .filter(p -> p.toString().endsWith(".json"))
                .toList();

        assertFalse(defFiles.isEmpty(), "Should have at least one app definition");

        for (Path defFile : defFiles) {
            AppDefinition def = mapper.readValue(defFile.toFile(), AppDefinition.class);

            assertNotNull(def.id(), defFile + " must have an id");
            assertNotNull(def.docker(), defFile + " must have docker section");
            assertNotNull(def.docker().image(), defFile + " must have docker.image");
            assertNotNull(def.docker().tag(), defFile + " must have docker.tag");
            assertNotNull(def.requirements(), defFile + " must have requirements");
            assertTrue(def.requirements().architectures().contains("amd64"),
                    defFile + " must support amd64");
            assertTrue(def.requirements().architectures().contains("arm64"),
                    defFile + " must support arm64");
            assertNotNull(def.privileged(), defFile + " must declare privileged flag");
        }
    }

    @Test
    void nginxDefinitionHasCorrectDefaults() throws IOException {
        Path defPath = Path.of("src/main/resources/apps/nginx.json");
        if (!Files.exists(defPath)) {
            defPath = Path.of("../src/main/resources/apps/nginx.json");
        }

        AppDefinition nginx = mapper.readValue(defPath.toFile(), AppDefinition.class);

        assertEquals("nginx", nginx.id());
        assertEquals("nginx", nginx.docker().image());
        assertFalse(nginx.privileged());

        // Should expose port 80 and 443
        assertEquals(2, nginx.ports().size());
        assertTrue(nginx.ports().stream().anyMatch(p -> p.container() == 80));
        assertTrue(nginx.ports().stream().anyMatch(p -> p.container() == 443));

        // Should have volume mounts
        assertFalse(nginx.volumes().isEmpty());
        assertTrue(nginx.volumes().stream().anyMatch(v -> v.name().equals("html")));
        assertTrue(nginx.volumes().stream().anyMatch(v -> v.name().equals("config")));
    }

    @Test
    void jellyfinDefinitionHasCorrectDefaults() throws IOException {
        Path defPath = Path.of("src/main/resources/apps/jellyfin.json");
        if (!Files.exists(defPath)) {
            defPath = Path.of("../src/main/resources/apps/jellyfin.json");
        }

        AppDefinition jellyfin = mapper.readValue(defPath.toFile(), AppDefinition.class);

        assertEquals("jellyfin", jellyfin.id());
        assertEquals("jellyfin/jellyfin", jellyfin.docker().image());
        assertEquals("10.10.3", jellyfin.docker().tag());
        assertEquals(1, jellyfin.ports().size());
        assertEquals(8096, jellyfin.ports().get(0).container());
        assertEquals(8096, jellyfin.ports().get(0).suggestedHost());
        assertTrue(jellyfin.volumes().stream().anyMatch(v -> v.name().equals("config")));
        assertTrue(jellyfin.volumes().stream().anyMatch(v -> v.name().equals("media")));
        assertEquals(512, jellyfin.requirements().minRamMb());
    }
}
