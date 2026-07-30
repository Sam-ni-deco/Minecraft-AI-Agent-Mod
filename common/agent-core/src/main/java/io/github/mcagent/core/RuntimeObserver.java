package io.github.mcagent.core;

import com.google.gson.JsonObject;
import io.github.mcagent.skill.SkillResult;

public interface RuntimeObserver {
    void onStarted(String taskId, String skill, JsonObject arguments);

    void onFinished(String taskId, String skill, SkillResult result);

    static RuntimeObserver noop() {
        return new RuntimeObserver() {
            @Override public void onStarted(String taskId, String skill, JsonObject arguments) {
            }

            @Override public void onFinished(String taskId, String skill, SkillResult result) {
            }
        };
    }
}
