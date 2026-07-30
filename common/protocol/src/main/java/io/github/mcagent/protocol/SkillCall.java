package io.github.mcagent.protocol;

import com.google.gson.JsonObject;

import java.util.Objects;

public record SkillCall(String requestId, String taskId, String skill, JsonObject arguments) {
    public SkillCall {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(taskId, "taskId");
        Objects.requireNonNull(skill, "skill");
        arguments = arguments == null ? new JsonObject() : arguments.deepCopy();
    }
}
