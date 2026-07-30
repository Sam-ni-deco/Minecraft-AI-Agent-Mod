package io.github.mcagent.core;

import io.github.mcagent.safety.SafetyStatus;

import java.util.List;

public record AgentStatusSnapshot(
        boolean connected,
        String currentSkill,
        String status,
        SafetyStatus safety,
        String detail,
        List<AgentPlanStep> plan,
        int currentPlanStep
) {
    public AgentStatusSnapshot {
        plan = List.copyOf(plan);
    }
}
