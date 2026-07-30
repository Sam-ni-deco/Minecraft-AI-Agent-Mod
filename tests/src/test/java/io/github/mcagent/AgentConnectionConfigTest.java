package io.github.mcagent;

import io.github.mcagent.cloud.AgentConnectionConfig;
import io.github.mcagent.skill.PermissionLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class AgentConnectionConfigTest {
    @Test
    void newConfigurationAllowsNormalInteractionsByDefault(@TempDir Path directory) {
        AgentConnectionConfig config = AgentConnectionConfig.loadOrCreate(
                directory.resolve("minecraft-ai-agent.json")
        );

        assertEquals(PermissionLevel.INTERACT, config.maximumPermission());
    }

    @Test
    void legacyMovementConfigurationIsMigratedOnce(@TempDir Path directory) throws IOException {
        Path path = directory.resolve("minecraft-ai-agent.json");
        Files.writeString(path, """
                {
                  "enabled": false,
                  "maximumPermission": "MOVEMENT"
                }
                """);

        AgentConnectionConfig migrated = AgentConnectionConfig.loadOrCreate(path);

        assertEquals(PermissionLevel.INTERACT, migrated.maximumPermission());
        assertEquals(4, migrated.configVersion());
        assertFalse(migrated.webSearchEnabled());
        assertEquals("BI", migrated.webSearchEngine());
        assertTrue(Files.readString(path).contains("\"configVersion\": 4"));
        assertTrue(!Files.readString(path).contains("maxAgentSteps"));
    }
}
