package io.github.mcagent.minecraft;

public record PlaceBlockRequest(
        BlockPosition position,
        String blockId,
        String hand
) {
}
