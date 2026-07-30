package io.github.mcagent.core;

import io.github.mcagent.context.SkillContext;

@FunctionalInterface
public interface SkillContextFactory {
    SkillContext create(String taskId);
}
