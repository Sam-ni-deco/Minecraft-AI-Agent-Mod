package io.github.mcagent.skill;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

public record SkillResult(boolean success, String message, String error, JsonObject data) {
    public static SkillResult success(String message, JsonObject data) {
        return new SkillResult(true, message, null, data == null ? new JsonObject() : data);
    }

    public static SkillResult failure(String error) {
        return new SkillResult(false, null, error, new JsonObject());
    }

    public static SkillResult failure(String error, JsonObject data) {
        return new SkillResult(false, null, error, data == null ? new JsonObject() : data);
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("success", success);
        if (message != null) json.addProperty("message", message);
        else json.add("message", JsonNull.INSTANCE);
        if (error != null) json.addProperty("error", error);
        json.add("data", data);
        return json;
    }
}
