package io.github.mcagent.safety;

/**
 * Minecraft-independent state machine for an emergency water-bucket clutch.
 * Platform adapters perform the actual inventory and interaction operations.
 */
public final class WaterClutchStateMachine {
    public static final double TRIGGER_FALL_DISTANCE = 3.0D;
    private static final int MAX_AIM_TICKS = 40;
    private static final int MAX_PLACED_TICKS = 40;
    private static final int RECOVERY_DELAY_TICKS = 3;
    private static final int MAX_RECOVERY_TICKS = 40;

    public enum Phase {
        IDLE,
        AIMING,
        WATER_PLACED,
        RECOVERING,
        RESTORING
    }

    public enum Action {
        NONE,
        AIM_DOWN,
        PLACE_WATER,
        COLLECT_WATER,
        RESTORE_COMPLETE,
        RESTORE_FAILED
    }

    public record Snapshot(
            boolean aiControlled,
            boolean manualControl,
            boolean inWorld,
            boolean descending,
            boolean onGround,
            boolean inWater,
            double fallDistance,
            boolean hasWaterBucket,
            boolean hasEmptyBucket,
            boolean landingInReach
    ) {}

    private Phase phase = Phase.IDLE;
    private int phaseTicks;
    private int placementAttempts;
    private int collectionAttempts;

    public Action tick(Snapshot snapshot) {
        return switch (phase) {
            case IDLE -> idle(snapshot);
            case AIMING -> aiming(snapshot);
            case WATER_PLACED -> waterPlaced(snapshot);
            case RECOVERING -> recovering(snapshot);
            case RESTORING -> restoring();
        };
    }

    public void placementResult(boolean accepted) {
        if (phase != Phase.AIMING) {
            return;
        }
        placementAttempts++;
        if (accepted) {
            phase = Phase.WATER_PLACED;
            phaseTicks = 0;
        }
    }

    public void collectionResult(boolean accepted) {
        if (phase != Phase.RECOVERING) {
            return;
        }
        collectionAttempts++;
        if (accepted) {
            phase = Phase.RESTORING;
            phaseTicks = 0;
        }
    }

    public Phase phase() {
        return phase;
    }

    public boolean active() {
        return phase != Phase.IDLE;
    }

    private Action idle(Snapshot snapshot) {
        if (!snapshot.aiControlled()
                || snapshot.manualControl()
                || !snapshot.inWorld()
                || !snapshot.descending()
                || snapshot.onGround()
                || snapshot.fallDistance() < TRIGGER_FALL_DISTANCE
                || !snapshot.hasWaterBucket()) {
            return Action.NONE;
        }
        phase = Phase.AIMING;
        phaseTicks = 0;
        placementAttempts = 0;
        collectionAttempts = 0;
        return snapshot.landingInReach() ? Action.PLACE_WATER : Action.AIM_DOWN;
    }

    private Action aiming(Snapshot snapshot) {
        phaseTicks++;
        if (!snapshot.inWorld() || snapshot.manualControl()) {
            reset();
            return Action.RESTORE_FAILED;
        }
        if (snapshot.onGround() || !snapshot.descending() || phaseTicks > MAX_AIM_TICKS
                || placementAttempts >= 8 || !snapshot.hasWaterBucket()) {
            reset();
            return Action.RESTORE_FAILED;
        }
        return snapshot.landingInReach() ? Action.PLACE_WATER : Action.AIM_DOWN;
    }

    private Action waterPlaced(Snapshot snapshot) {
        phaseTicks++;
        if (!snapshot.inWorld() || snapshot.manualControl()) {
            reset();
            return Action.RESTORE_FAILED;
        }
        if (phaseTicks > MAX_PLACED_TICKS) {
            reset();
            return Action.RESTORE_FAILED;
        }
        if (snapshot.onGround() || snapshot.inWater() || !snapshot.descending()) {
            phase = Phase.RECOVERING;
            phaseTicks = 0;
        }
        return Action.AIM_DOWN;
    }

    private Action recovering(Snapshot snapshot) {
        phaseTicks++;
        if (!snapshot.inWorld() || snapshot.manualControl()) {
            reset();
            return Action.RESTORE_FAILED;
        }
        if (phaseTicks > MAX_RECOVERY_TICKS || collectionAttempts >= 8) {
            reset();
            return Action.RESTORE_FAILED;
        }
        if (phaseTicks < RECOVERY_DELAY_TICKS || !snapshot.hasEmptyBucket()) {
            return Action.AIM_DOWN;
        }
        return Action.COLLECT_WATER;
    }

    private Action restoring() {
        reset();
        return Action.RESTORE_COMPLETE;
    }

    private void reset() {
        phase = Phase.IDLE;
        phaseTicks = 0;
        placementAttempts = 0;
        collectionAttempts = 0;
    }
}
