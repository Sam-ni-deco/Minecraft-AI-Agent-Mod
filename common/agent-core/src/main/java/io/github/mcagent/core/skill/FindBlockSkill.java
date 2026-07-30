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
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

public final class FindBlockSkill implements Skill {
    private static final int RESULT_LIMIT = 128;
    private static final int ALL_BLOCK_RESULT_LIMIT = 512;
    private static final int ALL_BLOCK_MAX_RADIUS = 32;
    private static final SkillSchema SCHEMA;

    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("block", SkillSchema.Property.optional(SkillSchema.Type.STRING));
        fields.put("radius", SkillSchema.Property.required(SkillSchema.Type.INTEGER).range(1, 128));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.find_block"; }
    @Override public String description() {
        return "Search blocks observable in a 360-degree view around the player: a block is visible "
                + "when an unobstructed ray exists from the player's eyes to an exposed face, "
                + "independent of current camera direction. Provide block and radius to find one "
                + "visible block type. Omit block and provide radius (maximum 32) to list visible "
                + "nearby non-air blocks. Results are nearest-first, bounded, and incremental.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.READ_ONLY; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        int radius = arguments.get("radius").getAsInt();
        MinecraftService service = context.service(MinecraftService.class);
        var player = context.game().position();
        if (!arguments.has("block")) {
            if (radius > ALL_BLOCK_MAX_RADIUS) {
                JsonObject data = new JsonObject();
                data.addProperty("maximum_radius", ALL_BLOCK_MAX_RADIUS);
                return CompletableFuture.completedFuture(
                        SkillResult.failure("all_blocks_radius_too_large", data)
                );
            }
            return service.findBlocks(radius, ALL_BLOCK_RESULT_LIMIT).thenApply(blocks -> {
                List<io.github.mcagent.minecraft.BlockSnapshot> sorted = blocks.stream()
                        .sorted(Comparator.comparingDouble(block -> squaredDistance(
                                player.x(), player.y(), player.z(),
                                block.position().x(), block.position().y(), block.position().z()
                        )))
                        .toList();
                JsonArray array = new JsonArray();
                sorted.forEach(block -> {
                    JsonObject node = new JsonObject();
                    node.addProperty("block", block.blockId());
                    node.addProperty("x", block.position().x());
                    node.addProperty("y", block.position().y());
                    node.addProperty("z", block.position().z());
                    node.addProperty("distance", Math.sqrt(squaredDistance(
                            player.x(), player.y(), player.z(),
                            block.position().x(), block.position().y(), block.position().z()
                    )));
                    array.add(node);
                });
                JsonObject data = new JsonObject();
                data.addProperty("mode", "all_blocks");
                data.addProperty("visibility", "line_of_sight");
                data.addProperty("found", !blocks.isEmpty());
                data.addProperty("truncated", blocks.size() >= ALL_BLOCK_RESULT_LIMIT);
                data.add("blocks", array);
                return SkillResult.success(blocks.isEmpty() ? "not_found" : "found", data);
            });
        }
        String block = arguments.get("block").getAsString();
        return service.findBlock(block, radius, RESULT_LIMIT).thenApply(positions -> {
            List<io.github.mcagent.minecraft.BlockPosition> sorted = positions.stream()
                    .sorted(Comparator.comparingDouble(position -> squaredDistance(
                            player.x(), player.y(), player.z(),
                            position.x(), position.y(), position.z()
                    )))
                    .toList();
            JsonArray array = new JsonArray();
            sorted.forEach(position -> {
                JsonObject node = new JsonObject();
                node.addProperty("x", position.x());
                node.addProperty("y", position.y());
                node.addProperty("z", position.z());
                node.addProperty("distance", Math.sqrt(squaredDistance(
                        player.x(), player.y(), player.z(),
                        position.x(), position.y(), position.z()
                )));
                array.add(node);
            });
            JsonObject data = new JsonObject();
            data.addProperty("mode", "specific_block");
            data.addProperty("visibility", "line_of_sight");
            data.addProperty("block", block);
            data.addProperty("found", !positions.isEmpty());
            data.add("positions", array);
            return SkillResult.success(positions.isEmpty() ? "not_found" : "found", data);
        });
    }

    private static double squaredDistance(
            double fromX, double fromY, double fromZ,
            double toX, double toY, double toZ
    ) {
        double x = toX - fromX;
        double y = toY - fromY;
        double z = toZ - fromZ;
        return x * x + y * y + z * z;
    }
}
