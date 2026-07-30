package io.github.mcagent.core.skill;

import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.ContainerTransferRequest;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;

public final class ContainerTransferSkill implements Skill {
    private static final SkillSchema SCHEMA;
    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("direction", SkillSchema.Property.required(SkillSchema.Type.STRING));
        fields.put("item", SkillSchema.Property.required(SkillSchema.Type.STRING));
        fields.put("count", SkillSchema.Property.optional(SkillSchema.Type.INTEGER).range(1, 64));
        fields.put("source_slot", SkillSchema.Property.optional(SkillSchema.Type.INTEGER).range(0, 255));
        fields.put("target_slot", SkillSchema.Property.optional(SkillSchema.Type.INTEGER).range(0, 255));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.container_transfer"; }
    @Override public String description() {
        return "Move items between the player inventory and the currently open workstation or container. "
                + "Direction is to_container or to_player. Use source_slot and target_slot from "
                + "minecraft.container to place an exact item count into a specific slot; omit "
                + "target_slot to keep the legacy quick-move behavior.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.INTERACT; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        int count = arguments.has("count") ? arguments.get("count").getAsInt() : 1;
        return context.service(MinecraftService.class).transfer(new ContainerTransferRequest(
                arguments.get("direction").getAsString(),
                arguments.get("item").getAsString(),
                count,
                arguments.has("source_slot") ? arguments.get("source_slot").getAsInt() : null,
                arguments.has("target_slot") ? arguments.get("target_slot").getAsInt() : null
        )).thenApply(ItemSkillResults::from);
    }
}
