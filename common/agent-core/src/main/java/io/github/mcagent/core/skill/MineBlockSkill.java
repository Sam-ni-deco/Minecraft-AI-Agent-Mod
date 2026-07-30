package io.github.mcagent.core.skill;

import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.BlockPosition;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;

public final class MineBlockSkill implements Skill {
    private static final SkillSchema SCHEMA;

    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("x", SkillSchema.Property.required(SkillSchema.Type.INTEGER));
        fields.put("y", SkillSchema.Property.required(SkillSchema.Type.INTEGER));
        fields.put("z", SkillSchema.Property.required(SkillSchema.Type.INTEGER));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.mine_block"; }
    @Override public String description() {
        return "Mine exactly one nearby visible block at the supplied coordinates and wait until it is broken. "
                + "The runtime automatically selects a suitable hotbar tool and refuses blocks that require a "
                + "missing tool. "
                + "If another block obstructs the line of sight, no block is attacked and the result identifies "
                + "the obstruction so you can observe and replan.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.INTERACT; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        BlockPosition position = position(arguments);
        return context.service(MinecraftService.class).mineBlock(position)
                .thenApply(result -> SkillResults.fromInteraction(result, position));
    }

    static BlockPosition position(JsonObject arguments) {
        return new BlockPosition(
                arguments.get("x").getAsInt(),
                arguments.get("y").getAsInt(),
                arguments.get("z").getAsInt()
        );
    }
}
