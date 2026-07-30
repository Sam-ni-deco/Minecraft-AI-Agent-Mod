package io.github.mcagent;

import com.google.gson.JsonObject;
import io.github.mcagent.context.BasicSkillContext;
import io.github.mcagent.context.GameContext;
import io.github.mcagent.context.Position;
import io.github.mcagent.core.AgentRuntime;
import io.github.mcagent.core.BuiltinSkills;
import io.github.mcagent.core.PermissionPolicy;
import io.github.mcagent.minecraft.BlockPosition;
import io.github.mcagent.minecraft.BlockSnapshot;
import io.github.mcagent.minecraft.InteractionRequest;
import io.github.mcagent.minecraft.InteractionResult;
import io.github.mcagent.minecraft.InventoryItem;
import io.github.mcagent.minecraft.InventoryManagementRequest;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.minecraft.Observation;
import io.github.mcagent.minecraft.PlaceBlockRequest;
import io.github.mcagent.minecraft.ContainerSnapshot;
import io.github.mcagent.minecraft.ContainerTransferRequest;
import io.github.mcagent.minecraft.CraftRequest;
import io.github.mcagent.minecraft.SmeltRequest;
import io.github.mcagent.minecraft.ItemActionResult;
import io.github.mcagent.minecraft.DroppedItemSnapshot;
import io.github.mcagent.navigation.NavigationResult;
import io.github.mcagent.navigation.NavigationService;
import io.github.mcagent.navigation.Target;
import io.github.mcagent.protocol.SkillCall;
import io.github.mcagent.registry.DefaultSkillRegistry;
import io.github.mcagent.safety.SafetyController;
import io.github.mcagent.safety.SafetyReason;
import io.github.mcagent.safety.SafetyStatus;
import io.github.mcagent.skill.PermissionLevel;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentRuntimeTest {
    @Test
    void validatesRoutesAndExecutesAsyncSkill() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.MOVEMENT),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId,
                        game(),
                        Runnable::run,
                        Runnable::run,
                        Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );

        JsonObject arguments = new JsonObject();
        arguments.addProperty("radius", 30);
        var response = runtime.handle(new SkillCall("request-1", "task-1", "minecraft.observe", arguments))
                .toCompletableFuture().join();

        assertTrue(response.result().success());
        assertEquals("overworld", response.result().data().get("dimension").getAsString());
        assertEquals("minecraft:water_bucket", response.result().data()
                .getAsJsonArray("inventory").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(1, response.result().data()
                .getAsJsonArray("inventory").get(0).getAsJsonObject().get("count").getAsInt());
        assertTrue(response.result().data().getAsJsonObject("player").get("can_sprint").getAsBoolean());
        assertTrue(runtime.toolManifest().has("minecraft.navigate"));
        assertTrue(runtime.toolManifest().has("minecraft.mine_block"));
        assertTrue(runtime.toolManifest().has("minecraft.place_block"));
        assertTrue(runtime.toolManifest().has("minecraft.craft"));
        assertTrue(runtime.toolManifest().has("minecraft.find_recipe"));
        assertTrue(runtime.toolManifest().has("minecraft.smelt"));
        assertTrue(runtime.toolManifest().has("minecraft.container"));
        assertTrue(runtime.toolManifest().has("minecraft.container_transfer"));
        assertTrue(runtime.toolManifest().has("minecraft.find_dropped_items"));
        assertFalse(runtime.toolManifest().has("minecraft.collect_dropped_items"));
        assertTrue(runtime.toolManifest().has("minecraft.manage_inventory"));
    }

    @Test
    void rejectsInvalidArgumentsBeforeExecution() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.DANGEROUS),
                normalSafety(),
                ignored -> { throw new AssertionError("context should not be created"); }
        );
        JsonObject arguments = new JsonObject();
        arguments.addProperty("radius", 1000);
        var response = runtime.handle(new SkillCall("request-2", "task-2", "minecraft.observe", arguments))
                .toCompletableFuture().join();
        assertFalse(response.result().success());
    }

    @Test
    void movementPermissionDoesNotAllowInteraction() {
        PermissionPolicy policy = PermissionPolicy.allowThrough(PermissionLevel.MOVEMENT);

        assertTrue(policy.allows(PermissionLevel.READ_ONLY));
        assertTrue(policy.allows(PermissionLevel.MOVEMENT));
        assertFalse(policy.allows(PermissionLevel.INTERACT));
        assertFalse(policy.allows(PermissionLevel.DANGEROUS));
    }

    @Test
    void movementPermissionCannotMineOrPlaceBlocks() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.MOVEMENT),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject arguments = new JsonObject();
        arguments.addProperty("x", 1);
        arguments.addProperty("y", 64);
        arguments.addProperty("z", 2);

        var mine = runtime.handle(new SkillCall("mine-1", "task-mine", "minecraft.mine_block", arguments))
                .toCompletableFuture().join();
        var place = runtime.handle(new SkillCall("place-1", "task-place", "minecraft.place_block", arguments))
                .toCompletableFuture().join();

        assertFalse(mine.result().success());
        assertEquals("permission_denied", mine.result().error());
        assertFalse(place.result().success());
        assertEquals("permission_denied", place.result().error());
    }

    @Test
    void miningAndPlacementAreNormalInteractions() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.INTERACT),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject arguments = new JsonObject();
        arguments.addProperty("x", 1);
        arguments.addProperty("y", 64);
        arguments.addProperty("z", 2);

        var mine = runtime.handle(new SkillCall("mine-normal", "task-mine", "minecraft.mine_block", arguments))
                .toCompletableFuture().join();
        var place = runtime.handle(new SkillCall("place-normal", "task-place", "minecraft.place_block", arguments))
                .toCompletableFuture().join();

        assertTrue(mine.result().success());
        assertEquals("mined", mine.result().data().get("status").getAsString());
        assertTrue(place.result().success());
        assertEquals("placed", place.result().data().get("status").getAsString());
    }

    @Test
    void highestPermissionAlsoExecutesAtomicMineAndPlaceSkills() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.DANGEROUS),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject mineArguments = new JsonObject();
        mineArguments.addProperty("x", 1);
        mineArguments.addProperty("y", 64);
        mineArguments.addProperty("z", 2);
        JsonObject placeArguments = mineArguments.deepCopy();
        placeArguments.addProperty("block", "minecraft:cobblestone");

        var mine = runtime.handle(new SkillCall("mine-2", "task-mine", "minecraft.mine_block", mineArguments))
                .toCompletableFuture().join();
        var place = runtime.handle(new SkillCall("place-2", "task-place", "minecraft.place_block", placeArguments))
                .toCompletableFuture().join();

        assertTrue(mine.result().success());
        assertEquals("mined", mine.result().data().get("status").getAsString());
        assertTrue(place.result().success());
        assertEquals("placed", place.result().data().get("status").getAsString());
    }

    @Test
    void blockedMiningReturnsObstructionDetailsForReplanning() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.INTERACT),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject arguments = new JsonObject();
        arguments.addProperty("x", 99);
        arguments.addProperty("y", 64);
        arguments.addProperty("z", 2);

        var result = runtime.handle(new SkillCall(
                "blocked-mine", "task-blocked-mine", "minecraft.mine_block", arguments
        )).toCompletableFuture().join().result();

        assertFalse(result.success());
        assertEquals("target_blocked", result.error());
        assertTrue(result.data().get("replan_required").getAsBoolean());
        assertEquals("minecraft:stone", result.data().get("blocking_block").getAsString());
        assertEquals(98, result.data().getAsJsonObject("blocking_position").get("x").getAsInt());
    }

    @Test
    void managesHotbarThroughAtomicInventorySkill() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.INTERACT),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject arguments = new JsonObject();
        arguments.addProperty("action", "move_to_hotbar");
        arguments.addProperty("item", "minecraft:stone_pickaxe");
        arguments.addProperty("hotbar_slot", 1);

        var result = runtime.handle(new SkillCall(
                "inventory-1", "inventory-task", "minecraft.manage_inventory", arguments
        )).toCompletableFuture().join().result();

        assertTrue(result.success());
        assertEquals("moved_to_hotbar", result.message());
        assertEquals(1, result.data().get("hotbar_slot").getAsInt());
    }

    @Test
    void searchesDroppedItemsWithoutNavigatingOrPickingThemUp() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.READ_ONLY),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject arguments = new JsonObject();
        arguments.addProperty("item", "minecraft:oak_log");

        var result = runtime.handle(new SkillCall(
                "drops-1", "task-drops", "minecraft.find_dropped_items", arguments
        )).toCompletableFuture().join().result();

        assertTrue(result.success());
        assertEquals("found", result.message());
        assertEquals("minecraft:oak_log", result.data().getAsJsonArray("items")
                .get(0).getAsJsonObject().get("item").getAsString());
        assertEquals(3D, result.data().getAsJsonArray("items")
                .get(0).getAsJsonObject().get("x").getAsDouble());
    }

    @Test
    void findBlockSupportsSpecificAndAllBlockModes() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.READ_ONLY),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject specificArguments = new JsonObject();
        specificArguments.addProperty("block", "minecraft:iron_ore");
        specificArguments.addProperty("radius", 16);
        JsonObject allArguments = new JsonObject();
        allArguments.addProperty("radius", 8);

        var specific = runtime.handle(new SkillCall(
                "find-specific", "find-task", "minecraft.find_block", specificArguments
        )).toCompletableFuture().join().result();
        var all = runtime.handle(new SkillCall(
                "find-all", "find-task", "minecraft.find_block", allArguments
        )).toCompletableFuture().join().result();

        assertTrue(specific.success());
        assertEquals("specific_block", specific.data().get("mode").getAsString());
        assertEquals("line_of_sight", specific.data().get("visibility").getAsString());
        assertEquals(1, specific.data().getAsJsonArray("positions")
                .get(0).getAsJsonObject().get("x").getAsInt());
        assertTrue(specific.data().getAsJsonArray("positions")
                .get(0).getAsJsonObject().get("distance").getAsDouble()
                < specific.data().getAsJsonArray("positions")
                .get(1).getAsJsonObject().get("distance").getAsDouble());
        assertTrue(all.success());
        assertEquals("all_blocks", all.data().get("mode").getAsString());
        assertEquals("line_of_sight", all.data().get("visibility").getAsString());
        assertEquals("minecraft:dirt", all.data().getAsJsonArray("blocks")
                .get(0).getAsJsonObject().get("block").getAsString());
        assertTrue(all.data().getAsJsonArray("blocks")
                .get(0).getAsJsonObject().get("distance").getAsDouble()
                < all.data().getAsJsonArray("blocks")
                .get(1).getAsJsonObject().get("distance").getAsDouble());
    }

    @Test
    void interactionPermissionExecutesCraftAndSmeltSkills() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.INTERACT),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject craftArgs = new JsonObject();
        craftArgs.addProperty("item", "minecraft:crafting_table");
        craftArgs.addProperty("count", 1);
        craftArgs.addProperty("allow_nearby_duplicate", true);
        JsonObject smeltArgs = new JsonObject();
        smeltArgs.addProperty("input", "minecraft:raw_iron");
        smeltArgs.addProperty("fuel", "minecraft:coal");
        smeltArgs.addProperty("count", 1);

        var craft = runtime.handle(new SkillCall("craft-1", "task-craft", "minecraft.craft", craftArgs))
                .toCompletableFuture().join();
        var smelt = runtime.handle(new SkillCall("smelt-1", "task-smelt", "minecraft.smelt", smeltArgs))
                .toCompletableFuture().join();

        assertTrue(craft.result().success());
        assertEquals("crafted", craft.result().data().get("status").getAsString());
        assertTrue(smelt.result().success());
        assertEquals("minecraft:iron_ingot", smelt.result().data().get("item").getAsString());
    }

    @Test
    void refusesToCraftAWorkstationWhenOneIsAlreadyNearby() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.INTERACT),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject arguments = new JsonObject();
        arguments.addProperty("item", "minecraft:crafting_table");

        var result = runtime.handle(new SkillCall(
                "craft-reuse", "task-craft-reuse", "minecraft.craft", arguments
        )).toCompletableFuture().join().result();

        assertFalse(result.success());
        assertEquals("nearby_workstation_available", result.error());
        assertEquals("reuse_existing_workstation",
                result.data().get("recommended_action").getAsString());
        assertEquals(-4, result.data().getAsJsonArray("positions").get(0)
                .getAsJsonObject().get("x").getAsInt());
    }

    @Test
    void interactRejectsUndocumentedActionAliases() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.INTERACT),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject arguments = new JsonObject();
        arguments.addProperty("action", "use");

        var result = runtime.handle(new SkillCall(
                "interact-alias", "task-interact", "minecraft.interact", arguments
        )).toCompletableFuture().join().result();

        assertFalse(result.success());
        assertEquals("unsupported_action", result.error());
        assertTrue(result.data().getAsJsonArray("valid_actions").toString().contains("use_item"));
    }

    @Test
    void interactAcceptsHeldConsumeAction() {
        DefaultSkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        AgentRuntime runtime = new AgentRuntime(
                registry,
                PermissionPolicy.allowThrough(PermissionLevel.INTERACT),
                normalSafety(),
                taskId -> new BasicSkillContext(
                        taskId, game(), Runnable::run, Runnable::run, Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft(), NavigationService.class, navigation())
                )
        );
        JsonObject arguments = new JsonObject();
        arguments.addProperty("action", "consume_item");
        arguments.addProperty("item", "minecraft:bread");
        arguments.addProperty("hand", "main_hand");

        var result = runtime.handle(new SkillCall(
                "consume-food", "task-consume", "minecraft.interact", arguments
        )).toCompletableFuture().join().result();

        assertTrue(result.success());
        assertEquals("completed", result.message());
    }

    private static MinecraftService minecraft() {
        return new MinecraftService() {
            @Override public java.util.concurrent.CompletionStage<Observation> observe(int radius) {
                return CompletableFuture.completedFuture(new Observation(
                        new Position(1, 64, 2), 20, 20, "overworld", 1000,
                        List.of("minecraft:stone"), List.of("minecraft:cow")
                ));
            }
            @Override public java.util.concurrent.CompletionStage<List<BlockPosition>> findBlock(String id, int r, int l) {
                if ("minecraft:crafting_table".equals(id)) {
                    return CompletableFuture.completedFuture(List.of(new BlockPosition(-4, 64, 3)));
                }
                if ("minecraft:iron_ore".equals(id)) {
                    return CompletableFuture.completedFuture(List.of(
                            new BlockPosition(10, 64, 0),
                            new BlockPosition(1, 64, 0),
                            new BlockPosition(4, 64, 0)
                    ));
                }
                return CompletableFuture.completedFuture(List.of());
            }
            @Override public java.util.concurrent.CompletionStage<List<BlockSnapshot>> findBlocks(int radius, int limit) {
                return CompletableFuture.completedFuture(List.of(
                        new BlockSnapshot("minecraft:stone", new BlockPosition(2, 63, 3)),
                        new BlockSnapshot("minecraft:dirt", new BlockPosition(2, 64, 3))
                ));
            }
            @Override public java.util.concurrent.CompletionStage<List<InventoryItem>> inventory() {
                return CompletableFuture.completedFuture(List.of(
                        new InventoryItem("minecraft:water_bucket", 1, null, null, "hotbar_2")
                ));
            }
            @Override public java.util.concurrent.CompletionStage<InteractionResult> manageInventory(
                    InventoryManagementRequest request
            ) {
                return CompletableFuture.completedFuture(new InteractionResult(
                        true,
                        "move_to_hotbar".equals(request.action()) ? "moved_to_hotbar" : "selected",
                        null,
                        Map.of(
                                "hotbar_slot", request.hotbarSlot() == null ? 0 : request.hotbarSlot(),
                                "item", request.itemId() == null ? "minecraft:stone_pickaxe" : request.itemId()
                        )
                ));
            }
            @Override public java.util.concurrent.CompletionStage<List<DroppedItemSnapshot>> findDroppedItems(
                    String itemId, int radius, int limit
            ) {
                return CompletableFuture.completedFuture(List.of(new DroppedItemSnapshot(
                        "00000000-0000-0000-0000-000000000001",
                        itemId == null ? "minecraft:oak_log" : itemId,
                        1,
                        new Position(3, 64, 4),
                        5
                )));
            }
            @Override public java.util.concurrent.CompletionStage<InteractionResult> awaitDroppedItemPickup(
                    String entityId, int timeoutTicks
            ) {
                return CompletableFuture.completedFuture(new InteractionResult(true, "collected", null));
            }
            @Override public java.util.concurrent.CompletionStage<InteractionResult> interact(InteractionRequest request) {
                return CompletableFuture.completedFuture(new InteractionResult(true, "completed", null));
            }
            @Override public java.util.concurrent.CompletionStage<InteractionResult> mineBlock(BlockPosition position) {
                if (position.x() == 99) {
                    return CompletableFuture.completedFuture(new InteractionResult(
                            false,
                            "blocked",
                            "target_blocked",
                            Map.of(
                                    "replan_required", true,
                                    "blocking_block", "minecraft:stone",
                                    "target", Map.of("x", 99, "y", 64, "z", 2),
                                    "blocking_position", Map.of("x", 98, "y", 64, "z", 2)
                            )
                    ));
                }
                return CompletableFuture.completedFuture(new InteractionResult(true, "mined", null));
            }
            @Override public java.util.concurrent.CompletionStage<InteractionResult> placeBlock(PlaceBlockRequest request) {
                return CompletableFuture.completedFuture(new InteractionResult(true, "placed", null));
            }
            @Override public java.util.concurrent.CompletionStage<ContainerSnapshot> container() {
                return CompletableFuture.completedFuture(new ContainerSnapshot("minecraft:chest", 27, List.of()));
            }
            @Override public java.util.concurrent.CompletionStage<ItemActionResult> transfer(ContainerTransferRequest request) {
                return CompletableFuture.completedFuture(
                        new ItemActionResult(true, "transferred", null, request.itemId(), request.count())
                );
            }
            @Override public java.util.concurrent.CompletionStage<ItemActionResult> craft(CraftRequest request) {
                return CompletableFuture.completedFuture(
                        new ItemActionResult(true, "crafted", null, request.itemId(), request.count())
                );
            }
            @Override public java.util.concurrent.CompletionStage<ItemActionResult> smelt(SmeltRequest request) {
                return CompletableFuture.completedFuture(
                        new ItemActionResult(true, "smelted", null, "minecraft:iron_ingot", request.count())
                );
            }
        };
    }

    private static NavigationService navigation() {
        return new NavigationService() {
            @Override public java.util.concurrent.CompletionStage<NavigationResult> navigate(Target target) {
                return CompletableFuture.completedFuture(NavigationResult.arrived());
            }
            @Override public void pause() {}
            @Override public void resume() {}
            @Override public void cancel() {}
        };
    }

    private static GameContext game() {
        return new GameContext() {
            @Override public Position position() { return new Position(0, 64, 0); }
            @Override public double health() { return 20; }
            @Override public int food() { return 20; }
            @Override public boolean onFire() { return false; }
            @Override public boolean drowning() { return false; }
            @Override public boolean fallingDangerously() { return false; }
            @Override public boolean recentlyAttacked() { return false; }
            @Override public List<io.github.mcagent.context.Threat> nearbyThreats() { return List.of(); }
        };
    }

    private static SafetyController normalSafety() {
        return new SafetyController() {
            @Override public SafetyStatus evaluate(GameContext context) { return SafetyStatus.normal(); }
            @Override public void interruptCurrentTask(SafetyReason reason) {}
            @Override public void enterManualControl() {}
            @Override public SafetyStatus currentStatus() { return SafetyStatus.normal(); }
        };
    }
}
