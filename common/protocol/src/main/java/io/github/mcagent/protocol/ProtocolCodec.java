package io.github.mcagent.protocol;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

public final class ProtocolCodec {
    private final Gson gson = new Gson();

    public SkillCall decodeSkillCall(String payload) {
        try {
            JsonObject json = gson.fromJson(payload, JsonObject.class);
            if (json == null || !"skill_call".equals(string(json, "type"))) {
                throw new ProtocolException("Expected type=skill_call");
            }
            String requestId = string(json, "request_id");
            String taskId = string(json, "task_id");
            String skill = string(json, "skill");
            JsonObject arguments = json.has("arguments") && json.get("arguments").isJsonObject()
                    ? json.getAsJsonObject("arguments") : new JsonObject();
            return new SkillCall(requestId, taskId, skill, arguments);
        } catch (JsonParseException | IllegalStateException exception) {
            throw new ProtocolException("Invalid JSON payload", exception);
        }
    }

    public String encodeSkillResponse(SkillResponse response) {
        JsonObject json = new JsonObject();
        json.addProperty("type", "skill_result");
        json.addProperty("request_id", response.requestId());
        json.addProperty("task_id", response.taskId());
        json.add("result", response.result().toJson());
        return gson.toJson(json);
    }

    private static String string(JsonObject object, String name) {
        if (!object.has(name) || !object.get(name).isJsonPrimitive()) {
            throw new ProtocolException("Missing string field: " + name);
        }
        return object.get(name).getAsString();
    }
}
