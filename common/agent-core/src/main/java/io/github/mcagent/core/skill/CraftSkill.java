package io.github.mcagent.core.skill;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.BlockPosition;
import io.github.mcagent.minecraft.CraftRequest;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

public final class CraftSkill implements Skill {
    private static final int WORKSTATION_REUSE_RADIUS = 16;
    private static final int WORKSTATION_RESULT_LIMIT = 8;
    private static final Set<String> WORKSTATIONS = Set.of(
            "minecraft:crafting_table",
            "minecraft:furnace",
            "minecraft:blast_furnace",
            "minecraft:smoker",
            "minecraft:stonecutter",
            "minecraft:smithing_table",
            "minecraft:loom",
            "minecraft:cartography_table",
            "minecraft:grindstone"
    );
    private static final SkillSchema SCHEMA;
    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("item", SkillSchema.Property.required(SkillSchema.Type.STRING));
        fields.put("count", SkillSchema.Property.optional(SkillSchema.Type.INTEGER).range(1, 64));
        fields.put("grid", SkillSchema.Property.optional(SkillSchema.Type.ARRAY));
        fields.put("allow_nearby_duplicate", SkillSchema.Property.optional(SkillSchema.Type.BOOLEAN));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.craft"; }
    @Override public String description() {
        return "Craft the requested output count using a known vanilla recipe in the currently "
                + "open player crafting grid or crafting table. Count defaults to 1; request only "
                + "the amount needed. Recipes that inherently output multiple items may produce "
                + "one minimum recipe batch. Nearby workstations are reused by default. Set "
                + "allow_nearby_duplicate=true only when the player explicitly needs another one. "
                + "For an exact layout, pass grid as 4 entries for the inventory 2x2 grid or 9 "
                + "row-major entries for a crafting table; each entry is an item id or null.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.INTERACT; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        MinecraftService service = context.service(MinecraftService.class);
        String item = arguments.get("item").getAsString();
        List<String> grid = new java.util.ArrayList<>();
        if (arguments.has("grid")) {
            JsonArray input = arguments.getAsJsonArray("grid");
            if (input.size() != 4 && input.size() != 9) {
                return CompletableFuture.completedFuture(SkillResult.failure("grid_must_have_4_or_9_entries"));
            }
            for (var element : input) {
                if (element.isJsonNull()) {
                    grid.add("");
                } else if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                    grid.add(element.getAsString());
                } else {
                    return CompletableFuture.completedFuture(SkillResult.failure("grid_entries_must_be_item_ids_or_null"));
                }
            }
        }
        CraftRequest request = new CraftRequest(item,
                arguments.has("count") ? arguments.get("count").getAsInt() : 1, grid);
        boolean allowDuplicate = arguments.has("allow_nearby_duplicate")
                && arguments.get("allow_nearby_duplicate").getAsBoolean();
        if (!allowDuplicate && WORKSTATIONS.contains(item)) {
            return service.findBlock(item, WORKSTATION_REUSE_RADIUS, WORKSTATION_RESULT_LIMIT)
                    .thenCompose(positions -> positions.isEmpty()
                            ? craft(service, request)
                            : CompletableFuture.completedFuture(nearbyWorkstation(item, positions)));
        }
        return craft(service, request);
    }

    private static CompletionStage<SkillResult> craft(MinecraftService service, CraftRequest request) {
        return service.craft(request).thenApply(ItemSkillResults::from);
    }

    private static SkillResult nearbyWorkstation(String item, List<BlockPosition> positions) {
        JsonArray array = new JsonArray();
        positions.forEach(position -> {
            JsonObject node = new JsonObject();
            node.addProperty("x", position.x());
            node.addProperty("y", position.y());
            node.addProperty("z", position.z());
            array.add(node);
        });
        JsonObject data = new JsonObject();
        data.addProperty("workstation", item);
        data.addProperty("recommended_action", "reuse_existing_workstation");
        data.addProperty("replan_required", true);
        data.add("positions", array);
        return SkillResult.failure("nearby_workstation_available", data);
    }
}
