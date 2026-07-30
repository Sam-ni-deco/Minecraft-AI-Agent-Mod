package io.github.mcagent.safety;

import io.github.mcagent.context.GameContext;

public interface SafetyController {
    SafetyStatus evaluate(GameContext context);

    void interruptCurrentTask(SafetyReason reason);

    void enterManualControl();

    default void clearInterlock() {
    }

    SafetyStatus currentStatus();
}
