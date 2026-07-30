package io.github.mcagent.safety;

import io.github.mcagent.context.GameContext;
import io.github.mcagent.memory.Checkpoint;
import io.github.mcagent.memory.CheckpointManager;

import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public final class DefaultSafetyController implements SafetyController {
    private static final double DANGER_HEALTH = 8.0;
    private static final double CRITICAL_HEALTH = 2.0;

    private final CheckpointManager checkpoints;
    private final TaskController tasks;
    private final EmergencyActions emergencyActions;
    private final Clock clock;
    private final AtomicReference<SafetyStatus> status = new AtomicReference<>(SafetyStatus.normal());

    public DefaultSafetyController(
            CheckpointManager checkpoints,
            TaskController tasks,
            EmergencyActions emergencyActions,
            Clock clock
    ) {
        this.checkpoints = Objects.requireNonNull(checkpoints, "checkpoints");
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.emergencyActions = Objects.requireNonNull(emergencyActions, "emergencyActions");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public synchronized SafetyStatus evaluate(GameContext context) {
        return evaluate(context, false);
    }

    public synchronized SafetyStatus evaluate(GameContext context, boolean suppressDangerousFall) {
        SafetyStatus next = classify(context, suppressDangerousFall);
        SafetyStatus previous = status.get();
        if (previous.level() == SafetyLevel.MANUAL_CONTROL && next.level() == SafetyLevel.NORMAL) {
            return previous;
        }
        status.set(next);
        if (!next.blocksSkills() || next.equals(previous)) return next;

        interruptCurrentTask(next.reason());
        if (next.level() == SafetyLevel.EMERGENCY_EXIT) {
            tasks.cancel();
            emergencyActions.exitWorld();
        } else if (next.level() == SafetyLevel.SURVIVAL_MODE || next.level() == SafetyLevel.DANGER) {
            emergencyActions.seekSafety();
        }
        return next;
    }

    @Override
    public synchronized void interruptCurrentTask(SafetyReason reason) {
        tasks.pause();
        TaskSnapshot task = tasks.snapshot();
        checkpoints.save(new Checkpoint(
                task.taskId(),
                task.skill(),
                "paused",
                reason.name().toLowerCase(),
                lastContextPosition.get(),
                task.progress(),
                clock.instant()
        ));
    }

    @Override
    public synchronized void enterManualControl() {
        if (status.get().level() == SafetyLevel.MANUAL_CONTROL) return;
        status.set(new SafetyStatus(
                SafetyLevel.MANUAL_CONTROL,
                SafetyReason.PLAYER_INPUT,
                "player input detected"
        ));
        interruptCurrentTask(SafetyReason.PLAYER_INPUT);
    }

    @Override
    public synchronized void clearInterlock() {
        status.set(SafetyStatus.normal());
    }

    private final AtomicReference<io.github.mcagent.context.Position> lastContextPosition =
            new AtomicReference<>(new io.github.mcagent.context.Position(0, 0, 0));

    private SafetyStatus classify(GameContext context, boolean suppressDangerousFall) {
        lastContextPosition.set(context.position());
        if (context.health() <= CRITICAL_HEALTH) {
            return new SafetyStatus(SafetyLevel.EMERGENCY_EXIT, SafetyReason.CRITICAL_HEALTH, "critical health");
        }
        if (context.onFire()) return survival(SafetyReason.FIRE, "player is on fire");
        if (context.drowning()) return survival(SafetyReason.DROWNING, "player is drowning");
        if (!suppressDangerousFall && context.fallingDangerously()) {
            return survival(SafetyReason.DANGEROUS_FALL, "dangerous fall");
        }
        if (context.recentlyAttacked()) return survival(SafetyReason.ENEMY_ATTACK, "player was attacked");
        int hostileCount = context.nearbyThreats().stream()
                .filter(threat -> threat.distance() <= 12)
                .mapToInt(io.github.mcagent.context.Threat::count)
                .sum();
        if (hostileCount >= 4) return survival(SafetyReason.HOSTILE_CROWD, "hostile crowd nearby");
        if (context.health() <= DANGER_HEALTH) {
            return new SafetyStatus(SafetyLevel.DANGER, SafetyReason.LOW_HEALTH, "low health");
        }
        return SafetyStatus.normal();
    }

    private static SafetyStatus survival(SafetyReason reason, String message) {
        return new SafetyStatus(SafetyLevel.SURVIVAL_MODE, reason, message);
    }

    @Override
    public SafetyStatus currentStatus() {
        return status.get();
    }
}
