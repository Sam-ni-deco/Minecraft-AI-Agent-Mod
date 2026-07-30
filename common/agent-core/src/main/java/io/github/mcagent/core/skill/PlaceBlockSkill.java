package io.github.mcagent.core.skill;

import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.BlockPosition;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.minecraft.PlaceBlockRequest;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;

public final class PlaceBlockSkill implements Skill {
    private static final SkillSchema SCHEMA;

    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("x", SkillSchema.Property.required(SkillSchema.Type.INTEGER));
        fields.put("y", SkillSchema.Property.required(SkillSchema.Type.INTEGER));
        fields.put("z", SkillSchema.Property.required(SkillSchema.Type.INTEGER));
        fields.put("block", SkillSchema.Property.optional(SkillSchema.Type.STRING));
        fields.put("hand", SkillSchema.Property.optional(SkillSchema.Type.STRING));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.place_block"; }
    @Override public String description() {
        return "Place exactly one block into a nearby replaceable position using a matching hotbar item or held block.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.INTERACT; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        BlockPosition position = MineBlockSkill.position(arguments);
        PlaceBlockRequest request = new PlaceBlockRequest(
                position,
                optional(arguments, "block"),
                optional(arguments, "hand")
        );
        return context.service(MinecraftService.class).placeBlock(request)
                .thenApply(result -> SkillResults.fromInteraction(result, position));
    }

    private static String optional(JsonObject arguments, String key) {
        return arguments.has(key) ? arguments.get(key).getAsString() : null;
    }
}
