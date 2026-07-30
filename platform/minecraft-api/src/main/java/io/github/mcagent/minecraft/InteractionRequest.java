package io.github.mcagent.minecraft;

public record InteractionRequest(
        String action,
        BlockPosition block,
        String hand,
        String itemId
) {
}
