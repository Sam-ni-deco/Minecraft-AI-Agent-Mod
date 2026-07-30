package io.github.mcagent.protocol;

import io.github.mcagent.skill.SkillResult;

public record SkillResponse(String requestId, String taskId, SkillResult result) {
}
