package io.github.mcagent.core;

import com.google.gson.JsonObject;
import io.github.mcagent.safety.SafetyStatus;
import io.github.mcagent.safety.TaskController;
import io.github.mcagent.safety.TaskSnapshot;
import io.github.mcagent.skill.SkillResult;

import java.util.Objects;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public final class AgentStatusStore implements RuntimeObserver, TaskController, AgentPlanTracker {
    private final Runnable pauseAction;
    private final Runnable cancelAction;
    private final AtomicReference<TaskSnapshot> currentTask = new AtomicReference<>(
            new TaskSnapshot("idle", "none", new JsonObject())
    );
    private final AtomicReference<AgentStatusSnapshot> status = new AtomicReference<>(
            new AgentStatusSnapshot(
                    false, "none", "idle", SafetyStatus.normal(), "not connected", List.of(), -1
            )
    );

    public AgentStatusStore(Runnable pauseAction, Runnable cancelAction) {
        this.pauseAction = Objects.requireNonNull(pauseAction, "pauseAction");
        this.cancelAction = Objects.requireNonNull(cancelAction, "cancelAction");
    }

    @Override
    public void onStarted(String taskId, String skill, JsonObject arguments) {
        currentTask.set(new TaskSnapshot(taskId, skill, arguments));
        status.updateAndGet(previous -> new AgentStatusSnapshot(
                previous.connected(), skill, "running", previous.safety(), "executing",
                previous.plan(), previous.currentPlanStep()
        ));
    }

    @Override
    public void onFinished(String taskId, String skill, SkillResult result) {
        status.updateAndGet(previous -> new AgentStatusSnapshot(
                previous.connected(),
                skill,
                result.success() ? "completed" : "failed",
                previous.safety(),
                result.success() ? result.message() : result.error(),
                previous.plan(),
                previous.currentPlanStep()
        ));
    }

    public void setConnected(boolean connected) {
        status.updateAndGet(previous -> new AgentStatusSnapshot(
                connected,
                previous.currentSkill(),
                previous.status(),
                previous.safety(),
                connected ? "connected" : "disconnected",
                previous.plan(),
                previous.currentPlanStep()
        ));
    }

    public void setSafety(SafetyStatus safety) {
        status.updateAndGet(previous -> new AgentStatusSnapshot(
                previous.connected(),
                previous.currentSkill(),
                safety.blocksSkills() ? "paused" : previous.status(),
                safety,
                safety.message(),
                previous.plan(),
                previous.currentPlanStep()
        ));
    }

    public void setStatus(String value, String detail) {
        status.updateAndGet(previous -> new AgentStatusSnapshot(
                previous.connected(), previous.currentSkill(), value, previous.safety(), detail,
                previous.plan(), previous.currentPlanStep()
        ));
    }

    @Override
    public void setPlan(List<AgentPlanStep> steps) {
        List<AgentPlanStep> normalized = new ArrayList<>(steps.size());
        for (int index = 0; index < steps.size(); index++) {
            AgentPlanStep step = steps.get(index);
            normalized.add(new AgentPlanStep(
                    index + 1, step.skill(), step.description(), "pending"
            ));
        }
        status.updateAndGet(previous -> new AgentStatusSnapshot(
                previous.connected(), previous.currentSkill(), "planning", previous.safety(),
                "plan received", normalized, -1
        ));
    }

    @Override
    public void startStep(int stepIndex) {
        status.updateAndGet(previous -> {
            List<AgentPlanStep> plan = replaceState(previous.plan(), stepIndex, "running");
            return new AgentStatusSnapshot(
                    previous.connected(), previous.currentSkill(), "running", previous.safety(),
                    "executing plan step", plan, stepIndex
            );
        });
    }

    @Override
    public void finishStep(int stepIndex, boolean success) {
        status.updateAndGet(previous -> {
            List<AgentPlanStep> plan = replaceState(
                    previous.plan(), stepIndex, success ? "completed" : "failed"
            );
            boolean complete = success && !plan.isEmpty()
                    && plan.stream().allMatch(step -> "completed".equals(step.state()));
            return new AgentStatusSnapshot(
                    previous.connected(), previous.currentSkill(),
                    complete ? "completed" : success ? "running" : "failed", previous.safety(),
                    success ? "plan step completed" : "plan step failed",
                    plan, complete ? -1 : stepIndex
            );
        });
    }

    @Override
    public void cancelPlan() {
        status.updateAndGet(previous -> {
            List<AgentPlanStep> plan = previous.currentPlanStep() < 0
                    ? previous.plan()
                    : replaceState(previous.plan(), previous.currentPlanStep(), "cancelled");
            return new AgentStatusSnapshot(
                    previous.connected(), previous.currentSkill(), "cancelled", previous.safety(),
                    "plan cancelled", plan, -1
            );
        });
    }

    private static List<AgentPlanStep> replaceState(
            List<AgentPlanStep> plan,
            int stepIndex,
            String state
    ) {
        if (stepIndex < 0 || stepIndex >= plan.size()) return plan;
        List<AgentPlanStep> updated = new ArrayList<>(plan);
        updated.set(stepIndex, updated.get(stepIndex).withState(state));
        return List.copyOf(updated);
    }

    public AgentStatusSnapshot snapshotStatus() {
        return status.get();
    }

    @Override
    public void pause() {
        pauseAction.run();
        setStatus("paused", "task paused");
    }

    @Override
    public void cancel() {
        cancelAction.run();
        cancelPlan();
    }

    @Override
    public TaskSnapshot snapshot() {
        return currentTask.get();
    }
}
