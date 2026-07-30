package io.github.mcagent.minecraft;

import io.github.mcagent.context.Position;

public record DroppedItemSnapshot(
        String entityId,
        String itemId,
        int count,
        Position position,
        double distance
) {
}
