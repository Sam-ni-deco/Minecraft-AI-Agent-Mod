package io.github.mcagent.fabric.v262.adapter;

import io.github.mcagent.context.Position;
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
import io.github.mcagent.minecraft.ContainerSlot;
import io.github.mcagent.minecraft.ContainerTransferRequest;
import io.github.mcagent.minecraft.CraftRequest;
import io.github.mcagent.minecraft.SmeltRequest;
import io.github.mcagent.minecraft.ItemActionResult;
import io.github.mcagent.minecraft.DroppedItemSnapshot;
import io.github.mcagent.minecraft.RecipeSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;

public final class FabricMinecraftService implements MinecraftService {
    private static final int BLOCKS_PER_TICK = 8192;
    private static final int MAX_SCAN_TICKS = 400;
    private final Minecraft client;
    private final Queue<ScanJob> scans = new ConcurrentLinkedQueue<>();
    private BlockAction blockAction;
    private MenuAction menuAction;
    private PickupAction pickupAction;
    private ConsumeAction consumeAction;

    public FabricMinecraftService(Minecraft client) {
        this.client = client;
    }

    public void tick() {
        if (blockAction != null && blockAction.tick()) blockAction = null;
        if (menuAction != null && menuAction.tick()) menuAction = null;
        if (pickupAction != null && pickupAction.tick()) pickupAction = null;
        if (consumeAction != null && consumeAction.tick()) consumeAction = null;
        ScanJob job = scans.peek();
        if (job == null) return;
        if (job.process(BLOCKS_PER_TICK)) scans.poll();
    }

    public void cancelPending(String reason) {
        if (blockAction != null) {
            blockAction.fail(reason);
            blockAction = null;
        }
        if (menuAction != null) {
            menuAction.fail(reason);
            menuAction = null;
        }
        if (pickupAction != null) {
            pickupAction.fail(reason);
            pickupAction = null;
        }
        if (consumeAction != null) {
            consumeAction.fail(reason);
            consumeAction = null;
        }
        ScanJob job;
        while ((job = scans.poll()) != null) job.fail(reason);
    }

    public boolean hasActiveBlockAction() {
        return blockAction != null || menuAction != null;
    }

    @Override
    public CompletionStage<Observation> observe(int radius) {
        CompletableFuture<Observation> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            int bounded = Math.min(radius, 64);
            var player = client.player;
            var level = client.level;
            List<String> entities = new ArrayList<>();
            double radiusSquared = (double) bounded * bounded;
            for (Entity entity : level.entitiesForRendering()) {
                if (entity != player && entity.distanceToSqr(player) <= radiusSquared) {
                    entities.add(net.minecraft.world.entity.EntityType.getKey(entity.getType()).toString());
                    if (entities.size() >= 128) break;
                }
            }
            scans.add(new ObserveScan(
                    player.getBlockX(), player.getBlockY(), player.getBlockZ(), bounded,
                    new Position(player.getX(), player.getY(), player.getZ()),
                    player.getHealth(), player.getFoodData().getFoodLevel(),
                    level.dimension().identifier().toString(), level.getGameTime(),
                    entities, future
            ));
        });
        return future;
    }

    @Override
    public CompletionStage<List<BlockPosition>> findBlock(String blockId, int radius, int limit) {
        CompletableFuture<List<BlockPosition>> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            Identifier id = Identifier.tryParse(blockId);
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
                future.completeExceptionally(new IllegalArgumentException("Unknown block: " + blockId));
                return;
            }
            Block block = BuiltInRegistries.BLOCK.getValue(id);
            int bounded = Math.min(radius, 128);
            var player = client.player;
            scans.add(new FindBlockScan(
                    player.getBlockX(), player.getBlockY(), player.getBlockZ(),
                    bounded, block, Math.min(limit, 128), player.getEyePosition(), future
            ));
        });
        return future;
    }

    @Override
    public CompletionStage<List<BlockSnapshot>> findBlocks(int radius, int limit) {
        CompletableFuture<List<BlockSnapshot>> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            int bounded = Math.min(radius, 32);
            var player = client.player;
            scans.add(new FindBlocksScan(
                    player.getBlockX(),
                    player.getBlockY(),
                    player.getBlockZ(),
                    bounded,
                    Math.min(limit, 512),
                    player.getEyePosition(),
                    future
            ));
        });
        return future;
    }

    @Override
    public CompletionStage<List<InventoryItem>> inventory() {
        return onClient(() -> {
            var inventory = client.player.getInventory();
            List<InventoryItem> result = new ArrayList<>();
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack.isEmpty()) continue;
                result.add(new InventoryItem(
                        BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                        stack.getCount(),
                        stack.isDamageableItem() ? stack.getMaxDamage() - stack.getDamageValue() : null,
                        stack.isDamageableItem() ? stack.getMaxDamage() : null,
                        slot < 9 ? "hotbar_" + slot : "slot_" + slot
                ));
            }
            return List.copyOf(result);
        });
    }

    @Override
    public CompletionStage<InteractionResult> manageInventory(InventoryManagementRequest request) {
        return onClient(() -> {
            var inventory = client.player.getInventory();
            if ("select_hotbar".equals(request.action())) {
                int slot = request.hotbarSlot() != null
                        ? request.hotbarSlot()
                        : findInventoryItem(request.itemId(), 0, 9);
                if (slot < 0 || slot > 8) {
                    return new InteractionResult(false, "failed", "item_not_in_hotbar");
                }
                if (request.itemId() != null
                        && !request.itemId().equals(itemId(inventory.getItem(slot)))) {
                    return new InteractionResult(false, "failed", "hotbar_item_mismatch");
                }
                inventory.setSelectedSlot(slot);
                return new InteractionResult(true, "selected", null, Map.of(
                        "hotbar_slot", slot,
                        "item", itemId(inventory.getItem(slot))
                ));
            }
            if ("move_to_hotbar".equals(request.action())) {
                int source = request.sourceSlot() != null
                        ? request.sourceSlot()
                        : findInventoryItem(request.itemId(), 0, 36);
                int target = request.hotbarSlot() == null ? -1 : request.hotbarSlot();
                if (source < 0 || source >= 36) {
                    return new InteractionResult(false, "failed", "source_item_not_found");
                }
                if (target < 0 || target > 8) {
                    return new InteractionResult(false, "failed", "invalid_hotbar_slot");
                }
                if (request.itemId() != null
                        && !request.itemId().equals(itemId(inventory.getItem(source)))) {
                    return new InteractionResult(false, "failed", "source_item_mismatch");
                }
                if (source != target) {
                    if (client.gameMode == null) {
                        return new InteractionResult(false, "failed", "no_interaction_manager");
                    }
                    AbstractContainerMenu handler = client.player.inventoryMenu;
                    client.gameMode.handleContainerInput(
                            handler.containerId,
                            inventoryHandlerSlot(source),
                            target,
                            ContainerInput.SWAP,
                            client.player
                    );
                }
                return new InteractionResult(true, "moved_to_hotbar", null, Map.of(
                        "source_slot", source,
                        "hotbar_slot", target,
                        "item", request.itemId() == null
                                ? itemId(inventory.getItem(target))
                                : request.itemId()
                ));
            }
            return new InteractionResult(false, "failed", "unsupported_action");
        });
    }

    @Override
    public CompletionStage<List<DroppedItemSnapshot>> findDroppedItems(String itemId, int radius, int limit) {
        return onClient(() -> {
            int boundedRadius = Math.min(radius, 32);
            int boundedLimit = Math.min(limit, 32);
            String expected = normalizeId(itemId);
            List<DroppedItemSnapshot> result = new ArrayList<>();
            for (ItemEntity entity : client.level.getEntitiesOfClass(
                    ItemEntity.class,
                    client.player.getBoundingBox().inflate(boundedRadius),
                    entity -> entity.isAlive() && !entity.getItem().isEmpty()
            )) {
                String actual = BuiltInRegistries.ITEM.getKey(entity.getItem().getItem()).toString();
                if (expected != null && !expected.equals(actual)) continue;
                double distance = Math.sqrt(entity.distanceToSqr(client.player));
                if (distance > boundedRadius) continue;
                result.add(new DroppedItemSnapshot(
                        entity.getStringUUID(),
                        actual,
                        entity.getItem().getCount(),
                        new Position(entity.getX(), entity.getY(), entity.getZ()),
                        distance
                ));
            }
            result.sort(Comparator.comparingDouble(DroppedItemSnapshot::distance));
            return List.copyOf(result.subList(0, Math.min(boundedLimit, result.size())));
        });
    }

    @Override
    public CompletionStage<InteractionResult> awaitDroppedItemPickup(String entityId, int timeoutTicks) {
        CompletableFuture<InteractionResult> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            if (pickupAction != null) {
                future.complete(new InteractionResult(false, "failed", "pickup_action_busy"));
                return;
            }
            UUID id;
            try {
                id = UUID.fromString(entityId);
            } catch (IllegalArgumentException exception) {
                future.complete(new InteractionResult(false, "failed", "invalid_entity_id"));
                return;
            }
            pickupAction = new PickupAction(client.level, id, Math.max(1, timeoutTicks), future);
        });
        return future;
    }

    @Override
    public CompletionStage<InteractionResult> interact(InteractionRequest request) {
        if ("consume_item".equals(request.action())) {
            return consumeItem(request);
        }
        return onClient(() -> {
            if (client.gameMode == null) return new InteractionResult(false, "failed", "no_interaction_manager");
            InteractionHand hand = "off_hand".equalsIgnoreCase(request.hand())
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            return switch (request.action()) {
                case "use_item" -> {
                    var result = client.gameMode.useItem(client.player, hand);
                    yield new InteractionResult(result.consumesAction(), result.consumesAction() ? "used" : "rejected", null);
                }
                case "click_block", "open_container" -> interactBlock(request, hand);
                case "attack_block" -> {
                    if (request.block() == null) yield new InteractionResult(false, "failed", "block_required");
                    BlockPos pos = pos(request.block());
                    BlockHitResult hit = lookAt(pos);
                    if (hit == null) yield new InteractionResult(false, "failed", "target_not_visible");
                    if (!hit.getBlockPos().equals(pos)) yield blockedMiningResult(pos, hit);
                    boolean accepted = client.gameMode.startDestroyBlock(pos, hit.getDirection());
                    yield new InteractionResult(accepted, accepted ? "attacked" : "rejected", null);
                }
                default -> new InteractionResult(false, "failed", "unsupported_action");
            };
        });
    }

    private CompletionStage<InteractionResult> consumeItem(InteractionRequest request) {
        CompletableFuture<InteractionResult> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            if (consumeAction != null) {
                future.complete(new InteractionResult(false, "failed", "consume_action_busy"));
                return;
            }
            InteractionHand hand = "off_hand".equalsIgnoreCase(request.hand())
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            if (hand == InteractionHand.MAIN_HAND && request.itemId() != null) {
                int slot = findInventoryItem(request.itemId(), 0, 9);
                if (slot < 0) {
                    future.complete(new InteractionResult(false, "failed", "item_not_in_hotbar"));
                    return;
                }
                client.player.getInventory().setSelectedSlot(slot);
            }
            ItemStack stack = client.player.getItemInHand(hand);
            ItemUseAnimation action = stack.getUseAnimation();
            if (action != ItemUseAnimation.EAT && action != ItemUseAnimation.DRINK) {
                future.complete(new InteractionResult(false, "failed", "held_item_not_consumable"));
                return;
            }
            if (client.gameMode == null) {
                future.complete(new InteractionResult(false, "failed", "no_interaction_manager"));
                return;
            }
            String item = itemId(stack);
            int before = inventoryCount(item);
            var result = client.gameMode.useItem(client.player, hand);
            if (!result.consumesAction()) {
                future.complete(new InteractionResult(false, "failed", "consume_rejected"));
                return;
            }
            client.options.keyUse.setDown(true);
            consumeAction = new ConsumeAction(
                    client.level, hand, item, before,
                    client.player.getFoodData().getFoodLevel(), future
            );
        });
        return future;
    }

    @Override
    public CompletionStage<InteractionResult> mineBlock(BlockPosition position) {
        CompletableFuture<InteractionResult> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            if (blockAction != null) {
                future.complete(new InteractionResult(false, "failed", "block_action_busy"));
                return;
            }
            BlockPos target = pos(position);
            if (!client.level.hasChunk(target.getX() >> 4, target.getZ() >> 4)) {
                future.complete(new InteractionResult(false, "failed", "chunk_not_loaded"));
                return;
            }
            if (!inReach(target)) {
                future.complete(new InteractionResult(false, "failed", "out_of_reach"));
                return;
            }
            var state = client.level.getBlockState(target);
            if (state.isAir()) {
                future.complete(new InteractionResult(false, "failed", "target_is_air"));
                return;
            }
            if (state.getDestroySpeed(client.level, target) < 0) {
                future.complete(new InteractionResult(false, "failed", "unbreakable_block"));
                return;
            }
            ToolSelection tool = selectMiningTool(state);
            if (!tool.available()) {
                future.complete(new InteractionResult(false, "failed", tool.reason(), Map.of(
                        "block", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),
                        "required_tool", true,
                        "suitable_tool_slot", tool.inventorySlot(),
                        "recommended_action", tool.inventorySlot() >= 0
                                ? "move_suitable_tool_to_hotbar"
                                : "obtain_suitable_tool"
                )));
                return;
            }
            BlockHitResult hit = lookAt(target);
            if (hit == null) {
                future.complete(new InteractionResult(false, "failed", "target_not_visible"));
                return;
            }
            if (!hit.getBlockPos().equals(target)) {
                future.complete(blockedMiningResult(target, hit));
                return;
            }
            if (client.gameMode == null || !client.gameMode.startDestroyBlock(target, hit.getDirection())) {
                future.complete(new InteractionResult(false, "failed", "mining_rejected"));
                return;
            }
            blockAction = new MineAction(
                    client.level, target, state.getBlock(), hit.getDirection(), tool.itemId(), future
            );
        });
        return future;
    }

    @Override
    public CompletionStage<InteractionResult> placeBlock(PlaceBlockRequest request) {
        CompletableFuture<InteractionResult> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            if (blockAction != null) {
                future.complete(new InteractionResult(false, "failed", "block_action_busy"));
                return;
            }
            BlockPos target = pos(request.position());
            if (!client.level.hasChunk(target.getX() >> 4, target.getZ() >> 4)) {
                future.complete(new InteractionResult(false, "failed", "chunk_not_loaded"));
                return;
            }
            if (!inReach(target)) {
                future.complete(new InteractionResult(false, "failed", "out_of_reach"));
                return;
            }
            if (!client.level.getBlockState(target).canBeReplaced()) {
                future.complete(new InteractionResult(false, "failed", "target_not_replaceable"));
                return;
            }
            InteractionHand hand = "off_hand".equalsIgnoreCase(request.hand())
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            String expected = normalizeId(request.blockId());
            ItemStack stack = selectBlockItem(hand, expected);
            if (stack == null) {
                future.complete(new InteractionResult(false, "failed",
                        expected == null ? "held_item_is_not_block" : "block_not_in_hotbar"));
                return;
            }
            String actual = blockId(stack);
            Direction face = findPlacementFace(target);
            if (face == null) {
                future.complete(new InteractionResult(false, "failed", "no_support_block"));
                return;
            }
            BlockPos support = target.relative(face.getOpposite());
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support), face, support, false);
            if (client.gameMode == null) {
                future.complete(new InteractionResult(false, "failed", "no_interaction_manager"));
                return;
            }
            var result = client.gameMode.useItemOn(client.player, hand, hit);
            if (!result.consumesAction()) {
                future.complete(new InteractionResult(false, "failed", "placement_rejected"));
                return;
            }
            blockAction = new PlaceAction(client.level, target, actual, future);
        });
        return future;
    }

    @Override
    public CompletionStage<ContainerSnapshot> container() {
        return onClient(() -> {
            AbstractContainerMenu handler = client.player.containerMenu;
            int containerSlots = Math.max(0, handler.slots.size() - 36);
            List<ContainerSlot> result = new ArrayList<>();
            for (int index = 0; index < handler.slots.size(); index++) {
                ItemStack stack = handler.getSlot(index).getItem();
                if (!stack.isEmpty()) result.add(new ContainerSlot(
                        index,
                        index < containerSlots ? "container" : "player",
                        BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                        stack.getCount()
                ));
            }
            Identifier type = handler instanceof InventoryMenu
                    ? Identifier.withDefaultNamespace("player")
                    : BuiltInRegistries.MENU.getKey(handler.getType());
            return new ContainerSnapshot(type == null ? handler.getClass().getSimpleName() : type.toString(),
                    containerSlots, List.copyOf(result));
        });
    }

    @Override
    public CompletionStage<ItemActionResult> transfer(ContainerTransferRequest request) {
        CompletableFuture<ItemActionResult> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            if (menuAction != null) {
                future.complete(itemFailure("menu_action_busy"));
                return;
            }
            AbstractContainerMenu handler = client.player.containerMenu;
            int boundary = Math.max(0, handler.slots.size() - 36);
            if (boundary == 0) {
                future.complete(itemFailure("no_container_open"));
                return;
            }
            boolean toContainer = "to_container".equalsIgnoreCase(request.direction());
            boolean toPlayer = "to_player".equalsIgnoreCase(request.direction());
            if (!toContainer && !toPlayer) {
                future.complete(itemFailure("invalid_direction"));
                return;
            }
            String item = normalizeId(request.itemId());
            int from = toContainer ? boundary : 0;
            int to = toContainer ? handler.slots.size() : boundary;
            int before = count(handler, item, from, to);
            if (before == 0) {
                future.complete(itemFailure("item_not_found_in_source"));
                return;
            }
            if (request.targetSlot() != null) {
                future.complete(transferExact(handler, item, from, to, request));
            } else {
                menuAction = new TransferAction(handler, item, from, to, before, request.count(), future);
            }
        });
        return future;
    }

    @Override
    public CompletionStage<ItemActionResult> craft(CraftRequest request) {
        CompletableFuture<ItemActionResult> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            if (menuAction != null) {
                future.complete(itemFailure("menu_action_busy"));
                return;
            }
            AbstractContainerMenu handler = client.player.containerMenu;
            if (!(handler instanceof CraftingMenu) && !(handler instanceof InventoryMenu)) {
                future.complete(itemFailure("crafting_grid_not_open"));
                return;
            }
            String item = normalizeId(request.itemId());
            var parameters = SlotDisplayContext.fromLevel(client.level);
            var recipe = client.player.getRecipeBook().getCollections().stream()
                    .flatMap(collection -> collection.getRecipes().stream())
                    .filter(entry -> entry.display() instanceof ShapedCraftingRecipeDisplay
                            || entry.display() instanceof ShapelessCraftingRecipeDisplay)
                    .filter(entry -> item.equals(BuiltInRegistries.ITEM.getKey(
                            entry.display().result().resolveForFirstStack(parameters).getItem()).toString()))
                    .findFirst();
            if (request.grid().isEmpty() && recipe.isEmpty()) {
                future.complete(itemFailure("known_recipe_not_found"));
                return;
            }
            int before = inventoryCount(item);
            Runnable fillRecipe;
            if (!request.grid().isEmpty()) {
                int gridSize = handler instanceof CraftingMenu ? 9 : 4;
                if (request.grid().size() != gridSize) {
                    future.complete(itemFailure(gridSize == 9
                            ? "crafting_table_requires_9_grid_entries"
                            : "inventory_crafting_requires_4_grid_entries"));
                    return;
                }
                ItemActionResult arranged = arrangeCraftingGrid(handler, request.grid(), gridSize);
                if (!arranged.success()) {
                    future.complete(arranged);
                    return;
                }
                fillRecipe = () -> {};
            } else {
                fillRecipe = () ->
                        client.gameMode.handlePlaceRecipe(handler.containerId, recipe.get().id(), false);
                fillRecipe.run();
            }
            menuAction = new CraftAction(handler, item, before, request.count(), fillRecipe, future);
        });
        return future;
    }

    @Override
    public CompletionStage<List<RecipeSnapshot>> findRecipes(String itemId, int limit) {
        return onClient(() -> {
            String wanted = normalizeId(itemId);
            var parameters = SlotDisplayContext.fromLevel(client.level);
            List<RecipeSnapshot> results = new ArrayList<>();
            client.player.getRecipeBook().getCollections().stream()
                    .flatMap(collection -> collection.getRecipes().stream())
                    .filter(entry -> entry.display() instanceof ShapedCraftingRecipeDisplay
                            || entry.display() instanceof ShapelessCraftingRecipeDisplay)
                    .filter(entry -> wanted.equals(BuiltInRegistries.ITEM.getKey(
                            entry.display().result().resolveForFirstStack(parameters).getItem()).toString()))
                    .limit(limit)
                    .forEach(entry -> {
                        ItemStack output = entry.display().result().resolveForFirstStack(parameters);
                        List<String> ingredients = new ArrayList<>();
                        List<String> grid = new ArrayList<>();
                        int width = 0;
                        int height = 0;
                        String type;
                        if (entry.display() instanceof ShapedCraftingRecipeDisplay shaped) {
                            type = "shaped";
                            width = shaped.width();
                            height = shaped.height();
                            List<String> compact = new ArrayList<>();
                            shaped.ingredients().forEach(display -> {
                                String value = recipeItemId(display.resolveForFirstStack(parameters));
                                compact.add(value);
                                if (!value.isEmpty()) ingredients.add(value);
                            });
                            int canvas = width > 2 || height > 2 ? 3 : 2;
                            for (int row = 0; row < canvas; row++) {
                                for (int column = 0; column < canvas; column++) {
                                    int compactIndex = row * width + column;
                                    grid.add(row < height && column < width && compactIndex < compact.size()
                                            ? compact.get(compactIndex) : "");
                                }
                            }
                        } else {
                            type = "shapeless";
                            ((ShapelessCraftingRecipeDisplay) entry.display()).ingredients()
                                    .forEach(display -> {
                                        String value = recipeItemId(display.resolveForFirstStack(parameters));
                                        if (!value.isEmpty()) ingredients.add(value);
                                    });
                        }
                        results.add(new RecipeSnapshot(entry.id().toString(), type,
                                BuiltInRegistries.ITEM.getKey(output.getItem()).toString(), output.getCount(),
                                width, height, ingredients, grid,
                                width > 2 || height > 2 || ingredients.size() > 4));
                    });
            return List.copyOf(results);
        });
    }

    @Override
    public CompletionStage<ItemActionResult> smelt(SmeltRequest request) {
        CompletableFuture<ItemActionResult> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            if (menuAction != null) {
                future.complete(itemFailure("menu_action_busy"));
                return;
            }
            AbstractContainerMenu handler = client.player.containerMenu;
            if (!(handler instanceof AbstractFurnaceMenu)) {
                future.complete(itemFailure("furnace_not_open"));
                return;
            }
            String input = normalizeId(request.inputItemId());
            String fuel = normalizeId(request.fuelItemId());
            int boundary = handler.slots.size() - 36;
            int inputSlot = findSlot(handler, input, boundary, handler.slots.size());
            int fuelSlot = findSlot(handler, fuel, boundary, handler.slots.size());
            if (inputSlot < 0) {
                future.complete(itemFailure("input_not_found"));
                return;
            }
            if (fuelSlot < 0) {
                future.complete(itemFailure("fuel_not_found"));
                return;
            }
            clickQuickMove(handler, inputSlot);
            clickQuickMove(handler, fuelSlot);
            menuAction = new SmeltAction(handler, request.count(), future);
        });
        return future;
    }

    private InteractionResult interactBlock(InteractionRequest request, InteractionHand hand) {
        if (request.block() == null) return new InteractionResult(false, "failed", "block_required");
        BlockPos pos = pos(request.block());
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var result = client.gameMode.useItemOn(client.player, hand, hit);
        return new InteractionResult(result.consumesAction(), result.consumesAction() ? "interacted" : "rejected", null);
    }

    private static BlockPos pos(BlockPosition value) {
        return new BlockPos(value.x(), value.y(), value.z());
    }

    private boolean inReach(BlockPos position) {
        return client.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(position)) <= 25.0;
    }

    private BlockHitResult lookAt(BlockPos target) {
        if (client.player == null) return null;
        Vec3 eye = client.player.getEyePosition();
        Vec3 center = Vec3.atCenterOf(target);
        double dx = center.x - eye.x;
        double dy = center.y - eye.y;
        double dz = center.z - eye.z;
        double horizontal = Math.hypot(dx, dz);
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, horizontal)));
        HitResult result = client.player.pick(5.0D, 1.0F, false);
        return result instanceof BlockHitResult hit ? hit : null;
    }

    private InteractionResult blockedMiningResult(BlockPos target, BlockHitResult hit) {
        BlockPos obstruction = hit.getBlockPos();
        return new InteractionResult(false, "blocked", "target_blocked", Map.of(
                "replan_required", true,
                "blocking_block",
                BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(obstruction).getBlock()).toString(),
                "target", blockPosition(target),
                "blocking_position", blockPosition(obstruction)
        ));
    }

    private static Map<String, Integer> blockPosition(BlockPos position) {
        return Map.of("x", position.getX(), "y", position.getY(), "z", position.getZ());
    }

    private ItemStack selectBlockItem(InteractionHand hand, String expected) {
        if (hand == InteractionHand.OFF_HAND) {
            ItemStack stack = client.player.getOffhandItem();
            return matchesBlock(stack, expected) ? stack : null;
        }
        var inventory = client.player.getInventory();
        if (expected != null) {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack candidate = inventory.getItem(slot);
                if (matchesBlock(candidate, expected)) {
                    inventory.setSelectedSlot(slot);
                    return candidate;
                }
            }
            return null;
        }
        ItemStack selected = inventory.getSelectedItem();
        return matchesBlock(selected, null) ? selected : null;
    }

    private static boolean matchesBlock(ItemStack stack, String expected) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) return false;
        return expected == null || expected.equals(blockId(stack));
    }

    private static String blockId(ItemStack stack) {
        return BuiltInRegistries.BLOCK.getKey(((BlockItem) stack.getItem()).getBlock()).toString();
    }

    private int findInventoryItem(String expected, int from, int to) {
        if (expected == null) return -1;
        var inventory = client.player.getInventory();
        for (int slot = from; slot < Math.min(to, inventory.getContainerSize()); slot++) {
            if (expected.equals(itemId(inventory.getItem(slot)))) return slot;
        }
        return -1;
    }

    private static int inventoryHandlerSlot(int inventorySlot) {
        return inventorySlot < 9 ? 36 + inventorySlot : inventorySlot;
    }

    private static String itemId(ItemStack stack) {
        return stack == null || stack.isEmpty()
                ? "minecraft:air"
                : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private ToolSelection selectMiningTool(net.minecraft.world.level.block.state.BlockState state) {
        var inventory = client.player.getInventory();
        boolean required = state.requiresCorrectToolForDrops();
        int bestSlot = -1;
        float bestSpeed = -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack candidate = inventory.getItem(slot);
            boolean suitable = candidate.isCorrectToolForDrops(state);
            if (required && !suitable) continue;
            float speed = candidate.getDestroySpeed(state);
            if (bestSlot < 0 || speed > bestSpeed) {
                bestSlot = slot;
                bestSpeed = speed;
            }
        }
        if (required && bestSlot < 0) {
            for (int slot = 9; slot < Math.min(36, inventory.getContainerSize()); slot++) {
                if (inventory.getItem(slot).isCorrectToolForDrops(state)) {
                    return new ToolSelection(false, "suitable_tool_not_in_hotbar", null, slot);
                }
            }
            return new ToolSelection(false, "missing_required_tool", null, -1);
        }
        if (bestSlot >= 0) inventory.setSelectedSlot(bestSlot);
        ItemStack selected = inventory.getSelectedItem();
        return new ToolSelection(true, null, itemId(selected), bestSlot);
    }

    private record ToolSelection(boolean available, String reason, String itemId, int inventorySlot) {
    }

    private static String normalizeId(String id) {
        if (id == null || id.isBlank()) return null;
        Identifier parsed = Identifier.tryParse(id);
        return parsed == null ? id : parsed.toString();
    }

    private Direction findPlacementFace(BlockPos target) {
        Direction[] preferred = {
                Direction.UP, Direction.NORTH, Direction.SOUTH,
                Direction.EAST, Direction.WEST, Direction.DOWN
        };
        for (Direction face : preferred) {
            BlockPos support = target.relative(face.getOpposite());
            var state = client.level.getBlockState(support);
            if (!state.isAir() && !state.canBeReplaced()) return face;
        }
        return null;
    }

    private int inventoryCount(String itemId) {
        int count = 0;
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && itemId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static int count(AbstractContainerMenu handler, String itemId, int from, int to) {
        int count = 0;
        for (int index = from; index < to; index++) {
            ItemStack stack = handler.getSlot(index).getItem();
            if (!stack.isEmpty() && itemId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static int findSlot(AbstractContainerMenu handler, String itemId, int from, int to) {
        for (int index = from; index < to; index++) {
            ItemStack stack = handler.getSlot(index).getItem();
            if (!stack.isEmpty() && itemId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) return index;
        }
        return -1;
    }

    private ItemActionResult transferExact(AbstractContainerMenu handler, String item, int from, int to,
                                           ContainerTransferRequest request) {
        int target = request.targetSlot();
        if (target < 0 || target >= handler.slots.size() || target >= from && target < to) {
            return itemFailure("target_slot_not_in_destination");
        }
        int source = request.sourceSlot() == null
                ? findSlot(handler, item, from, to)
                : request.sourceSlot();
        if (source < from || source >= to || source >= handler.slots.size()) {
            return itemFailure("source_slot_not_in_source");
        }
        ItemStack sourceStack = handler.getSlot(source).getItem();
        if (sourceStack.isEmpty()
                || !item.equals(BuiltInRegistries.ITEM.getKey(sourceStack.getItem()).toString())) {
            return itemFailure("source_slot_item_mismatch");
        }
        ItemStack targetStack = handler.getSlot(target).getItem();
        if (!handler.getCarried().isEmpty()) return itemFailure("cursor_not_empty");
        if (!handler.getSlot(target).mayPlace(sourceStack)) return itemFailure("target_slot_rejects_item");
        if (!targetStack.isEmpty() && !ItemStack.isSameItemSameComponents(sourceStack, targetStack)) {
            return itemFailure("target_slot_contains_different_item");
        }
        int capacity = sourceStack.getMaxStackSize() - targetStack.getCount();
        int moved = Math.min(request.count(), Math.min(sourceStack.getCount(), capacity));
        if (moved <= 0) return itemFailure("target_slot_full");
        clickPickup(handler, source, 0);
        if (moved == sourceStack.getCount()) {
            clickPickup(handler, target, 0);
        } else {
            for (int index = 0; index < moved; index++) clickPickup(handler, target, 1);
            clickPickup(handler, source, 0);
        }
        return new ItemActionResult(true, "transferred", null, item, moved);
    }

    private ItemActionResult arrangeCraftingGrid(AbstractContainerMenu handler, List<String> grid, int gridSize) {
        for (int slot = 1; slot <= gridSize; slot++) {
            if (!handler.getSlot(slot).getItem().isEmpty()) clickQuickMove(handler, slot);
        }
        int boundary = handler.slots.size() - 36;
        for (int index = 0; index < gridSize; index++) {
            String item = grid.get(index);
            if (item == null || item.isBlank()) continue;
            item = normalizeId(item);
            ItemActionResult moved = transferExact(handler, item, boundary, handler.slots.size(),
                    new ContainerTransferRequest("to_container", item, 1, null, index + 1));
            if (!moved.success()) return moved;
        }
        return new ItemActionResult(true, "crafting_grid_arranged", null, null, 0);
    }

    private static String recipeItemId(ItemStack stack) {
        return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private void clickQuickMove(AbstractContainerMenu handler, int slot) {
        client.gameMode.handleContainerInput(
                handler.containerId, slot, 0, ContainerInput.QUICK_MOVE, client.player
        );
    }

    private void clickPickup(AbstractContainerMenu handler, int slot, int button) {
        client.gameMode.handleContainerInput(
                handler.containerId, slot, button, ContainerInput.PICKUP, client.player
        );
    }

    private static ItemActionResult itemFailure(String reason) {
        return new ItemActionResult(false, "failed", reason, null, 0);
    }

    private abstract class MenuAction {
        final AbstractContainerMenu handler;
        final CompletableFuture<ItemActionResult> future;
        int ticks;

        MenuAction(AbstractContainerMenu handler, CompletableFuture<ItemActionResult> future) {
            this.handler = handler;
            this.future = future;
        }

        final boolean tick() {
            if (client.player == null || client.player.containerMenu != handler) {
                fail("container_closed");
                return true;
            }
            return update();
        }

        abstract boolean update();

        void fail(String reason) {
            future.complete(itemFailure(reason));
        }
    }

    private final class TransferAction extends MenuAction {
        private final String item;
        private final int from;
        private final int to;
        private final int before;
        private final int requested;

        TransferAction(AbstractContainerMenu handler, String item, int from, int to, int before, int requested,
                       CompletableFuture<ItemActionResult> future) {
            super(handler, future);
            this.item = item;
            this.from = from;
            this.to = to;
            this.before = before;
            this.requested = requested;
        }

        @Override boolean update() {
            int remaining = count(handler, item, from, to);
            int moved = before - remaining;
            if (moved >= requested || (moved > 0 && remaining == 0)) {
                future.complete(new ItemActionResult(true, "transferred", null, item, moved));
                return true;
            }
            if (++ticks > 40) {
                if (moved > 0) future.complete(new ItemActionResult(true, "transferred", null, item, moved));
                else fail("transfer_timeout");
                return true;
            }
            if (ticks % 3 == 1) {
                int slot = findSlot(handler, item, from, to);
                if (slot >= 0) clickQuickMove(handler, slot);
            }
            return false;
        }
    }

    private final class CraftAction extends MenuAction {
        private final String item;
        private final int before;
        private final int requested;
        private final Runnable fillRecipe;

        CraftAction(AbstractContainerMenu handler, String item, int before, int requested, Runnable fillRecipe,
                    CompletableFuture<ItemActionResult> future) {
            super(handler, future);
            this.item = item;
            this.before = before;
            this.requested = requested;
            this.fillRecipe = fillRecipe;
        }

        @Override boolean update() {
            int produced = inventoryCount(item) - before;
            if (produced >= requested) {
                future.complete(new ItemActionResult(true, "crafted", null, item, produced));
                return true;
            }
            ItemStack output = handler.getSlot(0).getItem();
            if (!output.isEmpty() && item.equals(BuiltInRegistries.ITEM.getKey(output.getItem()).toString())) {
                clickQuickMove(handler, 0);
            } else if (ticks > 0 && ticks % 5 == 0) {
                fillRecipe.run();
            }
            if (++ticks > 100) {
                if (produced > 0) future.complete(new ItemActionResult(true, "crafted", null, item, produced));
                else fail("crafting_failed_or_missing_ingredients");
                return true;
            }
            return false;
        }
    }

    private final class SmeltAction extends MenuAction {
        private final int requested;
        private int collected;
        private String outputItem;

        SmeltAction(AbstractContainerMenu handler, int requested, CompletableFuture<ItemActionResult> future) {
            super(handler, future);
            this.requested = requested;
        }

        @Override boolean update() {
            ItemStack output = handler.getSlot(2).getItem();
            if (!output.isEmpty()) {
                String item = BuiltInRegistries.ITEM.getKey(output.getItem()).toString();
                if (outputItem == null) outputItem = item;
                if (!outputItem.equals(item)) {
                    fail("smelting_output_changed");
                    return true;
                }
                collected += output.getCount();
                clickQuickMove(handler, 2);
            }
            if (collected >= requested) {
                future.complete(new ItemActionResult(true, "smelted", null, outputItem, collected));
                return true;
            }
            if (++ticks > Math.max(1200, requested * 400)) {
                if (collected > 0) future.complete(new ItemActionResult(true, "smelted", null, outputItem, collected));
                else fail("smelting_timeout_or_invalid_input");
                return true;
            }
            return false;
        }
    }

    private abstract class BlockAction {
        final Object worldIdentity;
        final BlockPos target;
        final CompletableFuture<InteractionResult> future;
        int ticks;

        BlockAction(Object worldIdentity, BlockPos target, CompletableFuture<InteractionResult> future) {
            this.worldIdentity = worldIdentity;
            this.target = target;
            this.future = future;
        }

        final boolean tick() {
            if (client.level != worldIdentity || client.player == null) {
                fail("world_changed");
                return true;
            }
            return update();
        }

        abstract boolean update();

        void fail(String reason) {
            future.complete(new InteractionResult(false, "failed", reason));
        }
    }

    private final class MineAction extends BlockAction {
        private final Block original;
        private final String tool;
        private Direction face;

        MineAction(Object worldIdentity, BlockPos target, Block original, Direction face, String tool,
                   CompletableFuture<InteractionResult> future) {
            super(worldIdentity, target, future);
            this.original = original;
            this.tool = tool;
            this.face = face;
        }

        @Override boolean update() {
            var state = client.level.getBlockState(target);
            if (state.isAir()) {
                future.complete(new InteractionResult(true, "mined", null, Map.of(
                        "block", BuiltInRegistries.BLOCK.getKey(original).toString(),
                        "tool", tool
                )));
                return true;
            }
            if (!state.is(original)) {
                fail("target_changed");
                return true;
            }
            if (!inReach(target)) {
                client.gameMode.stopDestroyBlock();
                fail("out_of_reach");
                return true;
            }
            if (++ticks > 400) {
                client.gameMode.stopDestroyBlock();
                fail("mining_timeout");
                return true;
            }
            BlockHitResult hit = lookAt(target);
            if (hit == null) {
                client.gameMode.stopDestroyBlock();
                fail("target_not_visible");
                return true;
            }
            if (!hit.getBlockPos().equals(target)) {
                client.gameMode.stopDestroyBlock();
                future.complete(blockedMiningResult(target, hit));
                return true;
            }
            face = hit.getDirection();
            if (client.gameMode.continueDestroyBlock(target, face)) {
                client.player.swing(InteractionHand.MAIN_HAND);
            }
            return false;
        }

        @Override void fail(String reason) {
            if (client.gameMode != null) client.gameMode.stopDestroyBlock();
            super.fail(reason);
        }
    }

    private final class PickupAction {
        private final Object worldIdentity;
        private final UUID entityId;
        private final int timeoutTicks;
        private final CompletableFuture<InteractionResult> future;
        private int ticks;

        PickupAction(
                Object worldIdentity,
                UUID entityId,
                int timeoutTicks,
                CompletableFuture<InteractionResult> future
        ) {
            this.worldIdentity = worldIdentity;
            this.entityId = entityId;
            this.timeoutTicks = timeoutTicks;
            this.future = future;
        }

        boolean tick() {
            if (client.level != worldIdentity || client.player == null) {
                fail("world_changed");
                return true;
            }
            Entity entity = client.level.getEntity(entityId);
            if (entity == null || !entity.isAlive()) {
                future.complete(new InteractionResult(true, "collected", null));
                return true;
            }
            if (++ticks > timeoutTicks) {
                fail("pickup_timeout");
                return true;
            }
            return false;
        }

        void fail(String reason) {
            future.complete(new InteractionResult(false, "failed", reason));
        }
    }

    private final class ConsumeAction {
        private final Object worldIdentity;
        private final InteractionHand hand;
        private final String item;
        private final int beforeCount;
        private final int beforeFood;
        private final CompletableFuture<InteractionResult> future;
        private int ticks;

        ConsumeAction(Object worldIdentity, InteractionHand hand, String item, int beforeCount, int beforeFood,
                      CompletableFuture<InteractionResult> future) {
            this.worldIdentity = worldIdentity;
            this.hand = hand;
            this.item = item;
            this.beforeCount = beforeCount;
            this.beforeFood = beforeFood;
            this.future = future;
        }

        boolean tick() {
            if (client.level != worldIdentity || client.player == null) {
                fail("world_changed");
                return true;
            }
            client.options.keyUse.setDown(true);
            if (inventoryCount(item) < beforeCount
                    || client.player.getFoodData().getFoodLevel() > beforeFood) {
                release();
                future.complete(new InteractionResult(true, "consumed", null, Map.of(
                        "item", item,
                        "hand", hand == InteractionHand.OFF_HAND ? "off_hand" : "main_hand"
                )));
                return true;
            }
            if (++ticks > 100) {
                fail("consume_timeout");
                return true;
            }
            return false;
        }

        void fail(String reason) {
            release();
            future.complete(new InteractionResult(false, "failed", reason));
        }

        private void release() {
            client.options.keyUse.setDown(false);
            if (client.player != null) client.player.stopUsingItem();
        }
    }

    private final class PlaceAction extends BlockAction {
        private final String expected;

        PlaceAction(Object worldIdentity, BlockPos target, String expected,
                    CompletableFuture<InteractionResult> future) {
            super(worldIdentity, target, future);
            this.expected = expected;
        }

        @Override boolean update() {
            var state = client.level.getBlockState(target);
            if (!state.canBeReplaced()) {
                String placed = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                if (expected.equals(placed)) {
                    future.complete(new InteractionResult(true, "placed", null));
                } else {
                    fail("unexpected_block_placed");
                }
                return true;
            }
            if (++ticks > 40) {
                fail("placement_timeout");
                return true;
            }
            return false;
        }
    }

    private <T> CompletionStage<T> onClient(Supplier<T> supplier) {
        CompletableFuture<T> future = new CompletableFuture<>();
        client.execute(() -> {
            if (!ready(future)) return;
            try {
                future.complete(supplier.get());
            } catch (RuntimeException exception) {
                future.completeExceptionally(exception);
            }
        });
        return future;
    }

    private boolean ready(CompletableFuture<?> future) {
        if (client.player != null && client.level != null) return true;
        future.completeExceptionally(new IllegalStateException("Player is not in a world"));
        return false;
    }

    private abstract class ScanJob {
        final Object worldIdentity = client.level;
        final int[] xs;
        final int[] ys;
        final int[] zs;
        int xIndex;
        int yIndex;
        int zIndex;
        int ticks;

        ScanJob(int cx, int cy, int cz, int radius, int verticalRadius) {
            xs = centeredRange(cx - radius, cx + radius, cx);
            ys = centeredRange(
                    Math.max(client.level.getMinY(), cy - verticalRadius),
                    Math.min(client.level.getMaxY() - 1, cy + verticalRadius),
                    cy
            );
            zs = centeredRange(cz - radius, cz + radius, cz);
        }

        final boolean process(int budget) {
            if (client.level != worldIdentity || client.level == null) {
                fail("world_changed");
                return true;
            }
            ticks++;
            for (int checked = 0; checked < budget; checked++) {
                if (zIndex >= zs.length) {
                    complete();
                    return true;
                }
                int x = xs[xIndex];
                int y = ys[yIndex];
                int z = zs[zIndex];
                if (client.level.hasChunk(x >> 4, z >> 4)) visit(new BlockPos(x, y, z));
                advance();
                if (isSatisfied()) {
                    complete();
                    return true;
                }
            }
            if (ticks >= MAX_SCAN_TICKS) {
                complete();
                return true;
            }
            return false;
        }

        private void advance() {
            xIndex++;
            if (xIndex < xs.length) return;
            xIndex = 0;
            yIndex++;
            if (yIndex < ys.length) return;
            yIndex = 0;
            zIndex++;
        }

        private int[] centeredRange(int minimum, int maximum, int center) {
            int[] result = new int[maximum - minimum + 1];
            int index = 0;
            if (center >= minimum && center <= maximum) result[index++] = center;
            for (int distance = 1; index < result.length; distance++) {
                int positive = center + distance;
                if (positive <= maximum) result[index++] = positive;
                int negative = center - distance;
                if (negative >= minimum) result[index++] = negative;
            }
            return result;
        }

        abstract void visit(BlockPos pos);
        abstract boolean isSatisfied();
        abstract void complete();
        abstract void fail(String reason);
    }

    private final class ObserveScan extends ScanJob {
        private final Set<String> blocks = new LinkedHashSet<>();
        private final Position position;
        private final double health;
        private final int food;
        private final String dimension;
        private final long time;
        private final List<String> entities;
        private final CompletableFuture<Observation> future;

        ObserveScan(int cx, int cy, int cz, int radius, Position position, double health, int food,
                    String dimension, long time, List<String> entities, CompletableFuture<Observation> future) {
            super(cx, cy, cz, radius, Math.min(radius, 16));
            this.position = position;
            this.health = health;
            this.food = food;
            this.dimension = dimension;
            this.time = time;
            this.entities = List.copyOf(entities);
            this.future = future;
        }

        @Override void visit(BlockPos pos) {
            var state = client.level.getBlockState(pos);
            if (!state.isAir()) blocks.add(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        }
        @Override boolean isSatisfied() { return blocks.size() >= 128; }
        @Override void complete() {
            future.complete(new Observation(position, health, food, dimension, time, List.copyOf(blocks), entities));
        }
        @Override void fail(String reason) { future.completeExceptionally(new IllegalStateException(reason)); }
    }

    private final class FindBlockScan extends ScanJob {
        private final Block block;
        private final int limit;
        private final int scanLimit;
        private final List<BlockPosition> positions = new ArrayList<>();
        private final Vec3 eye;
        private final CompletableFuture<List<BlockPosition>> future;

        FindBlockScan(int cx, int cy, int cz, int radius, Block block, int limit, Vec3 eye,
                      CompletableFuture<List<BlockPosition>> future) {
            super(cx, cy, cz, radius, radius);
            this.block = block;
            this.limit = limit;
            this.scanLimit = Math.min(512, limit * 4);
            this.eye = eye;
            this.future = future;
        }
        @Override void visit(BlockPos pos) {
            if (client.level.getBlockState(pos).is(block) && isVisibleBlock(pos, eye)) {
                positions.add(new BlockPosition(pos.getX(), pos.getY(), pos.getZ()));
            }
        }
        @Override boolean isSatisfied() { return positions.size() >= scanLimit; }
        @Override void complete() {
            positions.sort(Comparator.comparingDouble(position -> squaredDistance(
                    eye.x, eye.y, eye.z, position.x(), position.y(), position.z()
            )));
            future.complete(List.copyOf(positions.subList(0, Math.min(limit, positions.size()))));
        }
        @Override void fail(String reason) { future.completeExceptionally(new IllegalStateException(reason)); }
    }

    private final class FindBlocksScan extends ScanJob {
        private final int limit;
        private final List<BlockSnapshot> blocks = new ArrayList<>();
        private final Vec3 eye;
        private final CompletableFuture<List<BlockSnapshot>> future;

        FindBlocksScan(int cx, int cy, int cz, int radius, int limit, Vec3 eye,
                       CompletableFuture<List<BlockSnapshot>> future) {
            super(cx, cy, cz, radius, radius);
            this.limit = limit;
            this.eye = eye;
            this.future = future;
        }

        @Override void visit(BlockPos pos) {
            var state = client.level.getBlockState(pos);
            if (!state.isAir() && isVisibleBlock(pos, eye)) {
                blocks.add(new BlockSnapshot(
                        BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),
                        new BlockPosition(pos.getX(), pos.getY(), pos.getZ())
                ));
            }
        }
        @Override boolean isSatisfied() { return blocks.size() >= limit; }
        @Override void complete() { future.complete(List.copyOf(blocks)); }
        @Override void fail(String reason) { future.completeExceptionally(new IllegalStateException(reason)); }
    }

    private boolean isVisibleBlock(BlockPos pos, Vec3 eye) {
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = pos.relative(direction);
            if (client.level.getBlockState(neighbor).blocksMotion()) continue;
            Vec3 target = Vec3.atCenterOf(pos).add(
                    direction.getStepX() * 0.501D,
                    direction.getStepY() * 0.501D,
                    direction.getStepZ() * 0.501D
            );
            HitResult hit = client.level.clip(new ClipContext(
                    eye,
                    target,
                    ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE,
                    client.player
            ));
            if (hit instanceof BlockHitResult blockHit && blockHit.getBlockPos().equals(pos)) {
                return true;
            }
        }
        return false;
    }

    private static double squaredDistance(
            double fromX, double fromY, double fromZ,
            double toX, double toY, double toZ
    ) {
        double x = toX + 0.5D - fromX;
        double y = toY + 0.5D - fromY;
        double z = toZ + 0.5D - fromZ;
        return x * x + y * y + z * z;
    }
}
