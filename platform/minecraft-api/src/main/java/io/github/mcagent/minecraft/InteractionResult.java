package io.github.mcagent.minecraft;

import java.util.Map;

public record InteractionResult(boolean success, String status, String reason, Map<String, Object> data) {
    public InteractionResult(boolean success, String status, String reason) {
        this(success, status, reason, Map.of());
    }

    public InteractionResult {
        data = data == null ? Map.of() : Map.copyOf(data);
    }
}
