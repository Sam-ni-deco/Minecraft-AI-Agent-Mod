package io.github.mcagent.core.skill;

import com.google.gson.JsonObject;
import io.github.mcagent.minecraft.ItemActionResult;
import io.github.mcagent.skill.SkillResult;

final class ItemSkillResults {
    private ItemSkillResults() {
    }

    static SkillResult from(ItemActionResult result) {
        if (!result.success()) return SkillResult.failure(
                result.reason() == null ? "item_action_failed" : result.reason()
        );
        JsonObject data = new JsonObject();
        data.addProperty("status", result.status());
        if (result.itemId() != null) data.addProperty("item", result.itemId());
        data.addProperty("count", result.count());
        return SkillResult.success(result.status(), data);
    }
}
