package io.github.mcagent.minecraft;

import java.util.List;

public record RecipeSnapshot(
        String recipeId,
        String type,
        String outputItemId,
        int outputCount,
        int width,
        int height,
        List<String> ingredients,
        List<String> grid,
        boolean requiresCraftingTable
) {
    public RecipeSnapshot {
        ingredients = List.copyOf(ingredients);
        grid = List.copyOf(grid);
    }
}
