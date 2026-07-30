package io.github.mcagent.minecraft;

import java.util.List;
import java.util.concurrent.CompletionStage;

public interface MinecraftService {
    CompletionStage<Observation> observe(int radius);

    CompletionStage<List<BlockPosition>> findBlock(String blockId, int radius, int limit);

    CompletionStage<List<BlockSnapshot>> findBlocks(int radius, int limit);

    CompletionStage<List<InventoryItem>> inventory();

    CompletionStage<InteractionResult> manageInventory(InventoryManagementRequest request);

    CompletionStage<List<DroppedItemSnapshot>> findDroppedItems(String itemId, int radius, int limit);

    CompletionStage<InteractionResult> awaitDroppedItemPickup(String entityId, int timeoutTicks);

    CompletionStage<InteractionResult> interact(InteractionRequest request);

    CompletionStage<InteractionResult> mineBlock(BlockPosition position);

    CompletionStage<InteractionResult> placeBlock(PlaceBlockRequest request);

    CompletionStage<ContainerSnapshot> container();

    CompletionStage<ItemActionResult> transfer(ContainerTransferRequest request);

    CompletionStage<ItemActionResult> craft(CraftRequest request);

    default CompletionStage<List<RecipeSnapshot>> findRecipes(String itemId, int limit) {
        return java.util.concurrent.CompletableFuture.completedFuture(List.of());
    }

    CompletionStage<ItemActionResult> smelt(SmeltRequest request);
}
