package io.github.mcagent.safety;

import java.util.Objects;

public record SafetyStatus(SafetyLevel level, SafetyReason reason, String message) {
    public SafetyStatus {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(message, "message");
    }

    public static SafetyStatus normal() {
        return new SafetyStatus(SafetyLevel.NORMAL, SafetyReason.NONE, "normal");
    }

    public boolean blocksSkills() {
        return level != SafetyLevel.NORMAL;
    }
}
