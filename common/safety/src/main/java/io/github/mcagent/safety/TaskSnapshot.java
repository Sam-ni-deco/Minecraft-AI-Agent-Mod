package io.github.mcagent.safety;

import com.google.gson.JsonObject;

public record TaskSnapshot(String taskId, String skill, JsonObject progress) {
    public TaskSnapshot {
        progress = progress == null ? new JsonObject() : progress.deepCopy();
    }
}
