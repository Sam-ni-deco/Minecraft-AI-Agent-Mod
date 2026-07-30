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

public final class ObserveSkill implements Skill {
    private static final SkillSchema SCHEMA = new SkillSchema(Map.of(
            "radius", SkillSchema.Property.required(SkillSchema.Type.INTEGER).range(1, 64)
    ), false);

    @Override public String name() { return "minecraft.observe"; }
    @Override public String description() {
        return "Observe the nearby loaded world and current inventory without scanning beyond a bounded radius.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.READ_ONLY; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        int radius = arguments.get("radius").getAsInt();
        MinecraftService service = context.service(MinecraftService.class);
        return service.observe(radius).thenCombine(service.inventory(), (observation, inventory) -> {
            JsonObject data = new JsonObject();
            JsonObject player = new JsonObject();
            player.addProperty("x", observation.playerPosition().x());
            player.addProperty("y", observation.playerPosition().y());
            player.addProperty("z", observation.playerPosition().z());
            player.addProperty("health", observation.health());
            player.addProperty("food", observation.food());
            boolean canSprint = observation.food() > 6;
            player.addProperty("can_sprint", canSprint);
            if (!canSprint) {
                player.addProperty("food_warning",
                        "low_food_cannot_sprint_eat_before_long_distance_movement");
            }
            data.add("player", player);
            data.addProperty("dimension", observation.dimension());
            data.addProperty("time", observation.time());
            data.add("nearby_blocks", strings(observation.nearbyBlocks()));
            data.add("nearby_entities", strings(observation.nearbyEntities()));
            JsonArray items = new JsonArray();
            inventory.forEach(item -> {
                JsonObject node = new JsonObject();
                node.addProperty("id", item.id());
                node.addProperty("count", item.count());
                node.addProperty("slot", item.slot());
                if (item.durability() != null) node.addProperty("durability", item.durability());
                if (item.maxDurability() != null) {
                    node.addProperty("max_durability", item.maxDurability());
                }
                items.add(node);
            });
            data.add("inventory", items);
            return SkillResult.success("observed", data);
        });
    }

    private static JsonArray strings(Iterable<String> values) {
        JsonArray result = new JsonArray();
        values.forEach(result::add);
        return result;
    }
}
