package io.github.mcagent.cloud.api;

import com.google.gson.JsonObject;
import io.github.mcagent.skill.SkillResult;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class MinecraftSkillDocument {
    private static final String RESOURCE = "/minecraft-agent/SKILL.md";

    private MinecraftSkillDocument() {
    }

    static String path() {
        return RESOURCE;
    }

    static SkillResult read(String requestedPath) {
        if (!RESOURCE.equals(requestedPath)) {
            JsonObject data = new JsonObject();
            data.addProperty("available_path", RESOURCE);
            return SkillResult.failure("document_not_available", data);
        }
        JsonObject data = new JsonObject();
        data.addProperty("path", RESOURCE);
        data.addProperty("content", load());
        return SkillResult.success("document_read", data);
    }

    private static String load() {
        try (InputStream input = MinecraftSkillDocument.class.getResourceAsStream(RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Missing bundled skill document: " + RESOURCE);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read bundled skill document: " + RESOURCE, exception);
        }
    }
}
