package io.github.mcagent.core.skill;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.Map;
import java.util.concurrent.CompletionStage;

public final class ContainerSkill implements Skill {
    private static final SkillSchema SCHEMA = new SkillSchema(Map.of(), false);

    @Override public String name() { return "minecraft.container"; }
    @Override public String description() {
        return "Inspect the currently open workstation or container and list its numbered slots.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.READ_ONLY; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        return context.service(MinecraftService.class).container().thenApply(snapshot -> {
            JsonObject data = new JsonObject();
            data.addProperty("type", snapshot.type());
            data.addProperty("container_slots", snapshot.containerSlots());
            JsonArray slots = new JsonArray();
            snapshot.slots().forEach(slot -> {
                JsonObject node = new JsonObject();
                node.addProperty("slot", slot.slot());
                node.addProperty("area", slot.area());
                node.addProperty("item", slot.itemId());
                node.addProperty("count", slot.count());
                slots.add(node);
            });
            data.add("slots", slots);
            return SkillResult.success("observed", data);
        });
    }
}
