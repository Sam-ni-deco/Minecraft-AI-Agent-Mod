package io.github.mcagent.minecraft;

public record InventoryManagementRequest(
        String action,
        String itemId,
        Integer sourceSlot,
        Integer hotbarSlot
) {
}
