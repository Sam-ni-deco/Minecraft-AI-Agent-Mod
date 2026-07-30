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

public final class InventorySkill implements Skill {
    private static final SkillSchema SCHEMA = new SkillSchema(Map.of(), false);

    @Override public String name() { return "minecraft.inventory"; }
    @Override public String description() { return "Inspect inventory, equipment, tools and durability."; }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.READ_ONLY; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        return context.service(MinecraftService.class).inventory().thenApply(items -> {
            JsonArray array = new JsonArray();
            items.forEach(item -> {
                JsonObject node = new JsonObject();
                node.addProperty("id", item.id());
                node.addProperty("count", item.count());
                node.addProperty("slot", item.slot());
                if (item.durability() != null) node.addProperty("durability", item.durability());
                if (item.maxDurability() != null) node.addProperty("max_durability", item.maxDurability());
                array.add(node);
            });
            JsonObject data = new JsonObject();
            data.add("items", array);
            return SkillResult.success("inventory", data);
        });
    }
}
