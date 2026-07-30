package io.github.mcagent;

import io.github.mcagent.safety.WaterClutchStateMachine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaterClutchStateMachineTest {
    @Test
    void doesNotActivateWithoutAiControlOrWaterBucket() {
        WaterClutchStateMachine machine = new WaterClutchStateMachine();

        assertEquals(WaterClutchStateMachine.Action.NONE,
                machine.tick(snapshot(false, false, 6D, true, false, false, true, false, true)));
        assertEquals(WaterClutchStateMachine.Action.NONE,
                machine.tick(snapshot(true, false, 6D, true, false, false, false, false, true)));
        assertFalse(machine.active());
    }

    @Test
    void placesWaterCollectsItAndRestoresPlayerState() {
        WaterClutchStateMachine machine = new WaterClutchStateMachine();

        assertEquals(WaterClutchStateMachine.Action.AIM_DOWN,
                machine.tick(snapshot(true, false, 3.5D, true, false, false, true, false, false)));
        assertTrue(machine.active());
        assertEquals(WaterClutchStateMachine.Action.PLACE_WATER,
                machine.tick(snapshot(true, false, 5D, true, false, false, true, false, true)));
        machine.placementResult(true);
        assertEquals(WaterClutchStateMachine.Phase.WATER_PLACED, machine.phase());

        machine.tick(snapshot(true, false, 0D, false, true, true, false, true, true));
        assertEquals(WaterClutchStateMachine.Phase.RECOVERING, machine.phase());
        machine.tick(snapshot(true, false, 0D, false, true, true, false, true, true));
        machine.tick(snapshot(true, false, 0D, false, true, true, false, true, true));
        assertEquals(WaterClutchStateMachine.Action.COLLECT_WATER,
                machine.tick(snapshot(true, false, 0D, false, true, true, false, true, true)));
        machine.collectionResult(true);
        assertEquals(WaterClutchStateMachine.Action.RESTORE_COMPLETE,
                machine.tick(snapshot(true, false, 0D, false, true, false, true, false, true)));
        assertFalse(machine.active());
    }

    @Test
    void manualTakeoverAbortsTheClutch() {
        WaterClutchStateMachine machine = new WaterClutchStateMachine();
        machine.tick(snapshot(true, false, 4D, true, false, false, true, false, false));

        assertEquals(WaterClutchStateMachine.Action.RESTORE_FAILED,
                machine.tick(snapshot(true, true, 5D, true, false, false, true, false, true)));
        assertFalse(machine.active());
    }

    private static WaterClutchStateMachine.Snapshot snapshot(
            boolean aiControlled,
            boolean manual,
            double fallDistance,
            boolean descending,
            boolean onGround,
            boolean inWater,
            boolean waterBucket,
            boolean emptyBucket,
            boolean landingInReach
    ) {
        return new WaterClutchStateMachine.Snapshot(
                aiControlled,
                manual,
                true,
                descending,
                onGround,
                inWater,
                fallDistance,
                waterBucket,
                emptyBucket,
                landingInReach
        );
    }
}
