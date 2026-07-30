package io.github.mcagent.minecraft;

public record InventoryItem(String id, int count, Integer durability, Integer maxDurability, String slot) {
}
