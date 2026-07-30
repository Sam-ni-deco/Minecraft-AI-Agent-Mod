package io.github.mcagent.core.skill;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.github.mcagent.minecraft.BlockPosition;
import io.github.mcagent.minecraft.InteractionResult;
import io.github.mcagent.skill.SkillResult;

final class SkillResults {
    private static final Gson GSON = new Gson();

    private SkillResults() {
    }

    static SkillResult fromInteraction(InteractionResult result, BlockPosition position) {
        if (!result.success()) {
            return SkillResult.failure(
                    result.reason() == null ? "action_failed" : result.reason(),
                    GSON.toJsonTree(result.data()).getAsJsonObject()
            );
        }
        JsonObject data = GSON.toJsonTree(result.data()).getAsJsonObject();
        data.addProperty("status", result.status());
        JsonObject target = new JsonObject();
        target.addProperty("x", position.x());
        target.addProperty("y", position.y());
        target.addProperty("z", position.z());
        data.add("position", target);
        return SkillResult.success(result.status(), data);
    }
}
