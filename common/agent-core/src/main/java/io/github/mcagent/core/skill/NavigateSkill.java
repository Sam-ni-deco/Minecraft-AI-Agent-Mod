package io.github.mcagent.core.skill;

import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.navigation.NavigationService;
import io.github.mcagent.navigation.Target;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.Map;
import java.util.concurrent.CompletionStage;

public final class NavigateSkill implements Skill {
    private static final SkillSchema SCHEMA = new SkillSchema(Map.of(
            "x", SkillSchema.Property.required(SkillSchema.Type.NUMBER),
            "y", SkillSchema.Property.optional(SkillSchema.Type.NUMBER),
            "z", SkillSchema.Property.required(SkillSchema.Type.NUMBER)
    ), false);

    @Override public String name() { return "minecraft.navigate"; }
    @Override public String description() { return "Navigate safely to coordinates; Y is optional and terrain-adjusted by the platform."; }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.MOVEMENT; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        Double y = arguments.has("y") ? arguments.get("y").getAsDouble() : null;
        Target target = new Target(arguments.get("x").getAsDouble(), y, arguments.get("z").getAsDouble());
        return context.service(NavigationService.class).navigate(target).thenApply(result -> {
            JsonObject data = new JsonObject();
            data.addProperty("status", result.status().name().toLowerCase());
            if (result.reason() != null) data.addProperty("reason", result.reason());
            return result.success()
                    ? SkillResult.success(result.status().name().toLowerCase(), data)
                    : SkillResult.failure(result.reason() == null ? "navigation_failed" : result.reason());
        });
    }
}
