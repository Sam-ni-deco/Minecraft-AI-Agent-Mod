package io.github.mcagent.core.skill;

import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.minecraft.SmeltRequest;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;

public final class SmeltSkill implements Skill {
    private static final SkillSchema SCHEMA;
    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("input", SkillSchema.Property.required(SkillSchema.Type.STRING));
        fields.put("fuel", SkillSchema.Property.required(SkillSchema.Type.STRING));
        fields.put("count", SkillSchema.Property.optional(SkillSchema.Type.INTEGER).range(1, 64));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.smelt"; }
    @Override public String description() {
        return "Load input and fuel into the currently open furnace, blast furnace, or smoker, wait for cooking, and collect the output.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.INTERACT; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        return context.service(MinecraftService.class).smelt(new SmeltRequest(
                arguments.get("input").getAsString(),
                arguments.get("fuel").getAsString(),
                arguments.has("count") ? arguments.get("count").getAsInt() : 1
        )).thenApply(ItemSkillResults::from);
    }
}
