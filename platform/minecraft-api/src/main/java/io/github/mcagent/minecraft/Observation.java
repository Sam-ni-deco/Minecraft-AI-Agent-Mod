package io.github.mcagent.minecraft;

import io.github.mcagent.context.Position;

import java.util.List;

public record Observation(
        Position playerPosition,
        double health,
        int food,
        String dimension,
        long time,
        List<String> nearbyBlocks,
        List<String> nearbyEntities
) {
    public Observation {
        nearbyBlocks = List.copyOf(nearbyBlocks);
        nearbyEntities = List.copyOf(nearbyEntities);
    }
}
