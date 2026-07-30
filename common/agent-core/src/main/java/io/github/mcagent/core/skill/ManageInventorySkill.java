package io.github.mcagent.core.skill;

import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.InventoryManagementRequest;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

public final class ManageInventorySkill implements Skill {
    private static final Set<String> ACTIONS = Set.of("select_hotbar", "move_to_hotbar");
    private static final SkillSchema SCHEMA;

    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("action", SkillSchema.Property.required(SkillSchema.Type.STRING));
        fields.put("item", SkillSchema.Property.optional(SkillSchema.Type.STRING));
        fields.put("source_slot", SkillSchema.Property.optional(SkillSchema.Type.INTEGER).range(0, 35));
        fields.put("hotbar_slot", SkillSchema.Property.optional(SkillSchema.Type.INTEGER).range(0, 8));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.manage_inventory"; }
    @Override public String description() {
        return "Manage the player inventory atomically. select_hotbar selects an item already in "
                + "the hotbar by item ID or hotbar_slot. move_to_hotbar moves an item or source_slot "
                + "to hotbar_slot. Inspect inventory first and do not invent slot numbers.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.INTERACT; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        String action = arguments.get("action").getAsString();
        if (!ACTIONS.contains(action)) {
            JsonObject data = new JsonObject();
            data.addProperty("valid_actions", "move_to_hotbar, select_hotbar");
            return CompletableFuture.completedFuture(SkillResult.failure("unsupported_action", data));
        }
        String item = string(arguments, "item");
        Integer source = integer(arguments, "source_slot");
        Integer hotbar = integer(arguments, "hotbar_slot");
        if ("select_hotbar".equals(action) && item == null && hotbar == null) {
            return CompletableFuture.completedFuture(SkillResult.failure("item_or_hotbar_slot_required"));
        }
        if ("move_to_hotbar".equals(action)
                && (hotbar == null || (item == null && source == null))) {
            return CompletableFuture.completedFuture(
                    SkillResult.failure("source_and_hotbar_slot_required")
            );
        }
        InventoryManagementRequest request =
                new InventoryManagementRequest(action, item, source, hotbar);
        return context.service(MinecraftService.class).manageInventory(request)
                .thenApply(result -> {
                    JsonObject data = new JsonObject();
                    data.addProperty("action", action);
                    if (result.status() != null) data.addProperty("status", result.status());
                    result.data().forEach((key, value) ->
                            data.add(key, new com.google.gson.Gson().toJsonTree(value)));
                    return result.success()
                            ? SkillResult.success(result.status(), data)
                            : SkillResult.failure(
                                    result.reason() == null ? "inventory_management_failed" : result.reason(),
                                    data
                            );
                });
    }

    private static String string(JsonObject arguments, String name) {
        return arguments.has(name) ? arguments.get(name).getAsString() : null;
    }

    private static Integer integer(JsonObject arguments, String name) {
        return arguments.has(name) ? arguments.get(name).getAsInt() : null;
    }
}
