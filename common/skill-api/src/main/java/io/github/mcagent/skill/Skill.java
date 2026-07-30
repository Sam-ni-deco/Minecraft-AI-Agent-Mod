package io.github.mcagent.skill;

import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;

import java.util.concurrent.CompletionStage;

public interface Skill {
    String name();

    String description();

    SkillSchema schema();

    PermissionLevel permissionLevel();

    CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments);
}
