package io.github.mcagent.core;

import java.util.Objects;

public record AgentPlanStep(
        int number,
        String skill,
        String description,
        String state
) {
    public AgentPlanStep {
        if (number < 1) throw new IllegalArgumentException("number must be positive");
        skill = Objects.requireNonNull(skill, "skill");
        description = Objects.requireNonNull(description, "description");
        state = Objects.requireNonNull(state, "state");
    }

    public AgentPlanStep withState(String value) {
        return new AgentPlanStep(number, skill, description, value);
    }
}
