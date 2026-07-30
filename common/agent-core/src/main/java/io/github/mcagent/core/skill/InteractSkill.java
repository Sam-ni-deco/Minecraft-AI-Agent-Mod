package io.github.mcagent.core.skill;

import com.google.gson.JsonObject;
import com.google.gson.Gson;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.BlockPosition;
import io.github.mcagent.minecraft.InteractionRequest;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;

public final class InteractSkill implements Skill {
    private static final Gson GSON = new Gson();
    private static final Set<String> VALID_ACTIONS = Set.of(
            "click_block",
            "open_container",
            "use_item",
            "consume_item",
            "attack_block"
    );
    private static final SkillSchema SCHEMA;

    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("action", SkillSchema.Property.required(SkillSchema.Type.STRING));
        fields.put("x", SkillSchema.Property.optional(SkillSchema.Type.INTEGER));
        fields.put("y", SkillSchema.Property.optional(SkillSchema.Type.INTEGER));
        fields.put("z", SkillSchema.Property.optional(SkillSchema.Type.INTEGER));
        fields.put("hand", SkillSchema.Property.optional(SkillSchema.Type.STRING));
        fields.put("item", SkillSchema.Property.optional(SkillSchema.Type.STRING));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.interact"; }
    @Override public String description() {
        return "Perform exactly one interaction. Action must be one of: click_block, "
                + "open_container, use_item, consume_item, attack_block. consume_item keeps "
                + "using a held food or drink across ticks until one item is consumed.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.INTERACT; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        String action = arguments.get("action").getAsString();
        if (!VALID_ACTIONS.contains(action)) {
            JsonObject data = new JsonObject();
            data.add("valid_actions", GSON.toJsonTree(VALID_ACTIONS.stream().sorted().toList()));
            return java.util.concurrent.CompletableFuture.completedFuture(
                    SkillResult.failure("unsupported_action", data)
            );
        }
        BlockPosition block = null;
        if (arguments.has("x") && arguments.has("y") && arguments.has("z")) {
            block = new BlockPosition(
                    arguments.get("x").getAsInt(),
                    arguments.get("y").getAsInt(),
                    arguments.get("z").getAsInt()
            );
        }
        InteractionRequest request = new InteractionRequest(
                action,
                block,
                optionalString(arguments, "hand"),
                optionalString(arguments, "item")
        );
        return context.service(MinecraftService.class).interact(request).thenApply(result -> {
            JsonObject data = new JsonObject();
            data.addProperty("status", result.status());
            if (result.reason() != null) data.addProperty("reason", result.reason());
            if (!result.data().isEmpty()) {
                data.add("details", GSON.toJsonTree(result.data()));
            }
            return result.success()
                    ? SkillResult.success(result.status(), data)
                    : SkillResult.failure(
                            result.reason() == null ? "interaction_failed" : result.reason(),
                            data
                    );
        });
    }

    private static String optionalString(JsonObject arguments, String key) {
        return arguments.has(key) ? arguments.get(key).getAsString() : null;
    }
}
