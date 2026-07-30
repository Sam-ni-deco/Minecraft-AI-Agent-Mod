package io.github.mcagent.context;

import java.util.Objects;

public record Threat(String entityType, double distance, int count) {
    public Threat {
        Objects.requireNonNull(entityType, "entityType");
        if (distance < 0 || count < 1) {
            throw new IllegalArgumentException("Invalid threat");
        }
    }
}
