package io.github.mcagent.core.skill;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.minecraft.RecipeSnapshot;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;

public final class FindRecipeSkill implements Skill {
    private static final SkillSchema SCHEMA;
    static {
        Map<String, SkillSchema.Property> fields = new LinkedHashMap<>();
        fields.put("item", SkillSchema.Property.required(SkillSchema.Type.STRING));
        fields.put("limit", SkillSchema.Property.optional(SkillSchema.Type.INTEGER).range(1, 32));
        SCHEMA = new SkillSchema(fields, false);
    }

    @Override public String name() { return "minecraft.find_recipe"; }
    @Override public String description() {
        return "Search the in-game recipe book for recipes producing an item. Returns shaped "
                + "row-major grid positions or shapeless ingredients and whether a crafting table is required.";
    }
    @Override public SkillSchema schema() { return SCHEMA; }
    @Override public PermissionLevel permissionLevel() { return PermissionLevel.READ_ONLY; }

    @Override
    public CompletionStage<SkillResult> execute(SkillContext context, JsonObject arguments) {
        int limit = arguments.has("limit") ? arguments.get("limit").getAsInt() : 8;
        return context.service(MinecraftService.class)
                .findRecipes(arguments.get("item").getAsString(), limit)
                .thenApply(FindRecipeSkill::result);
    }

    private static SkillResult result(java.util.List<RecipeSnapshot> recipes) {
        JsonArray values = new JsonArray();
        for (RecipeSnapshot recipe : recipes) {
            JsonObject node = new JsonObject();
            node.addProperty("recipe_id", recipe.recipeId());
            node.addProperty("type", recipe.type());
            node.addProperty("output", recipe.outputItemId());
            node.addProperty("output_count", recipe.outputCount());
            node.addProperty("width", recipe.width());
            node.addProperty("height", recipe.height());
            node.addProperty("requires_crafting_table", recipe.requiresCraftingTable());
            JsonArray ingredients = new JsonArray();
            recipe.ingredients().forEach(ingredients::add);
            node.add("ingredients", ingredients);
            JsonArray grid = new JsonArray();
            recipe.grid().forEach(value -> {
                if (value.isEmpty()) grid.add(com.google.gson.JsonNull.INSTANCE);
                else grid.add(value);
            });
            node.add("grid", grid);
            values.add(node);
        }
        JsonObject data = new JsonObject();
        data.addProperty("found", !recipes.isEmpty());
        data.add("recipes", values);
        return SkillResult.success("recipe_search_completed", data);
    }
}
