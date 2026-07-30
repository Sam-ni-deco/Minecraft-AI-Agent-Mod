package io.github.mcagent.cloud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.mcagent.skill.PermissionLevel;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public record AgentConnectionConfig(
        boolean enabled,
        String websocketUrl,
        String bearerToken,
        PermissionLevel maximumPermission,
        int workerThreads,
        boolean aiEnabled,
        String apiBaseUrl,
        String apiKey,
        String model,
        boolean webSearchEnabled,
        String webSearchEngine,
        int configVersion
) {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int CURRENT_CONFIG_VERSION = 4;

    public AgentConnectionConfig {
        if (websocketUrl == null || websocketUrl.isBlank()) websocketUrl = "ws://127.0.0.1:8765/minecraft";
        if (maximumPermission == null) maximumPermission = PermissionLevel.INTERACT;
        if (workerThreads < 1 || workerThreads > 8) workerThreads = 2;
        if (apiBaseUrl == null || apiBaseUrl.isBlank()) apiBaseUrl = "https://api.openai.com";
        if (apiKey == null) apiKey = "";
        if (model == null || model.isBlank()) model = "gpt-5.6";
        if (webSearchEngine == null || webSearchEngine.isBlank()) webSearchEngine = "BI";
        webSearchEngine = webSearchEngine.trim().toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("GL", "BD", "BI").contains(webSearchEngine)) webSearchEngine = "BI";
    }

    public AgentConnectionConfig(
            boolean enabled,
            String websocketUrl,
            String bearerToken,
            PermissionLevel maximumPermission,
            int workerThreads,
            boolean aiEnabled,
            String apiBaseUrl,
            String apiKey,
            String model,
            int configVersion
    ) {
        this(enabled, websocketUrl, bearerToken, maximumPermission, workerThreads, aiEnabled,
                apiBaseUrl, apiKey, model, false, "BI", configVersion);
    }

    public URI endpoint() {
        URI uri = URI.create(websocketUrl);
        if (!"ws".equalsIgnoreCase(uri.getScheme()) && !"wss".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("websocketUrl must use ws or wss");
        }
        return uri;
    }

    public static AgentConnectionConfig loadOrCreate(Path path) {
        Path normalized = path.toAbsolutePath().normalize();
        try {
            if (!Files.exists(normalized)) {
                AgentConnectionConfig defaults = new AgentConnectionConfig(
                        false, "ws://127.0.0.1:8765/minecraft", "", PermissionLevel.INTERACT, 2,
                        false, "https://api.openai.com", "", "gpt-5.6",
                        false, "BI", CURRENT_CONFIG_VERSION
                );
                Files.createDirectories(normalized.getParent());
                write(normalized, defaults);
                return defaults;
            }
            try (Reader reader = Files.newBufferedReader(normalized, StandardCharsets.UTF_8)) {
                AgentConnectionConfig loaded = GSON.fromJson(reader, AgentConnectionConfig.class);
                if (loaded == null) throw new IllegalArgumentException("Configuration is empty");
                boolean legacy = loaded.configVersion < CURRENT_CONFIG_VERSION;
                PermissionLevel permission = loaded.maximumPermission;
                if (loaded.configVersion < 2
                        && (permission == null || permission == PermissionLevel.MOVEMENT)) {
                    permission = PermissionLevel.INTERACT;
                }
                AgentConnectionConfig normalizedConfig = new AgentConnectionConfig(
                        loaded.enabled,
                        loaded.websocketUrl,
                        loaded.bearerToken,
                        permission,
                        loaded.workerThreads,
                        loaded.aiEnabled,
                        loaded.apiBaseUrl,
                        loaded.apiKey,
                        loaded.model,
                        loaded.webSearchEnabled,
                        loaded.webSearchEngine,
                        CURRENT_CONFIG_VERSION
                );
                if (legacy) write(normalized, normalizedConfig);
                return normalizedConfig;
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load agent config: " + normalized, exception);
        }
    }

    private static void write(Path path, AgentConnectionConfig config) throws IOException {
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            GSON.toJson(config, writer);
        }
    }
}
