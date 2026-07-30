package io.github.mcagent.core.skill;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;

public final class FindDroppedItemsSkill implements Skill {
    private static final int SEARCH_RADIUS = 32;
    private static final int RESULT_LIMIT = 64;
    private static final SkillSchema SCHEMA;

    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("item", SkillSchema.Property.optional(SkillSchema.Type.STRING));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.find_dropped_items"; }
    @Override public String description() {
        return "Search loaded nearby dropped-item entities within 32 blocks. Optionally filter by "
                + "namespaced item ID. Returns entity IDs, item IDs, counts, distances, and positions; "
                + "it does not navigate or pick items up.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.READ_ONLY; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        String item = arguments.has("item") ? arguments.get("item").getAsString() : null;
        return context.service(MinecraftService.class)
                .findDroppedItems(item, SEARCH_RADIUS, RESULT_LIMIT)
                .thenApply(found -> {
                    JsonArray items = new JsonArray();
                    found.forEach(drop -> {
                        JsonObject value = new JsonObject();
                        value.addProperty("entity_id", drop.entityId());
                        value.addProperty("item", drop.itemId());
                        value.addProperty("count", drop.count());
                        value.addProperty("distance", drop.distance());
                        value.addProperty("x", drop.position().x());
                        value.addProperty("y", drop.position().y());
                        value.addProperty("z", drop.position().z());
                        items.add(value);
                    });
                    JsonObject data = new JsonObject();
                    data.addProperty("found", !found.isEmpty());
                    data.addProperty("radius", SEARCH_RADIUS);
                    if (item != null) data.addProperty("item_filter", item);
                    data.add("items", items);
                    return SkillResult.success(found.isEmpty() ? "not_found" : "found", data);
                });
    }
}
