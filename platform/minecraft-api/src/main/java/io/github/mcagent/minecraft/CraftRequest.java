package io.github.mcagent.minecraft;

import java.util.List;

public record CraftRequest(String itemId, int count, List<String> grid) {
    public CraftRequest {
        grid = grid == null ? List.of() : List.copyOf(grid);
    }

    public CraftRequest(String itemId, int count) {
        this(itemId, count, List.of());
    }
}
