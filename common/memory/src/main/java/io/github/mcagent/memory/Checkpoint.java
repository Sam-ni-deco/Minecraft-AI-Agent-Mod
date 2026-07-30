package io.github.mcagent.memory;

import com.google.gson.JsonObject;
import io.github.mcagent.context.Position;

import java.time.Instant;
import java.util.Objects;

public record Checkpoint(
        String taskId,
        String skill,
        String status,
        String reason,
        Position position,
        JsonObject progress,
        Instant createdAt
) {
    public Checkpoint {
        Objects.requireNonNull(taskId, "taskId");
        Objects.requireNonNull(skill, "skill");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(position, "position");
        progress = progress == null ? new JsonObject() : progress.deepCopy();
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
