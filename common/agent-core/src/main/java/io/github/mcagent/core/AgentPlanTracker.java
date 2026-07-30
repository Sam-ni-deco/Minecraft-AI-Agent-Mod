package io.github.mcagent.core;

import java.util.List;

public interface AgentPlanTracker {
    void setPlan(List<AgentPlanStep> steps);

    void startStep(int stepIndex);

    void finishStep(int stepIndex, boolean success);

    void cancelPlan();

    static AgentPlanTracker noop() {
        return new AgentPlanTracker() {
            @Override public void setPlan(List<AgentPlanStep> steps) {}
            @Override public void startStep(int stepIndex) {}
            @Override public void finishStep(int stepIndex, boolean success) {}
            @Override public void cancelPlan() {}
        };
    }
}
