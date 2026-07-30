package io.github.mcagent;

import com.google.gson.JsonObject;
import io.github.mcagent.context.GameContext;
import io.github.mcagent.context.Position;
import io.github.mcagent.context.Threat;
import io.github.mcagent.memory.InMemoryCheckpointManager;
import io.github.mcagent.memory.JsonCheckpointManager;
import io.github.mcagent.safety.DefaultSafetyController;
import io.github.mcagent.safety.EmergencyActions;
import io.github.mcagent.safety.SafetyLevel;
import io.github.mcagent.safety.SafetyReason;
import io.github.mcagent.safety.TaskController;
import io.github.mcagent.safety.TaskSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SafetyAcceptanceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-30T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void attackDuringNavigationPausesAndCheckpoints() {
        Fixture fixture = new Fixture();
        var status = fixture.controller.evaluate(context(20, true, List.of()));

        assertEquals(SafetyLevel.SURVIVAL_MODE, status.level());
        assertTrue(fixture.tasks.paused);
        assertEquals("enemy_attack", fixture.checkpoints.load("task-123").orElseThrow().reason());
        assertTrue(fixture.actions.soughtSafety);
    }

    @Test
    void hostileCrowdEntersSurvivalMode() {
        Fixture fixture = new Fixture();
        var status = fixture.controller.evaluate(context(
                20,
                false,
                List.of(new Threat("minecraft:zombie", 5, 2), new Threat("minecraft:skeleton", 7, 2))
        ));

        assertEquals(SafetyLevel.SURVIVAL_MODE, status.level());
        assertEquals(SafetyReason.HOSTILE_CROWD, status.reason());
        assertTrue(fixture.tasks.paused);
    }

    @Test
    void criticalHealthSavesCancelsAndExitsWorld() {
        Fixture fixture = new Fixture();
        var status = fixture.controller.evaluate(context(2, false, List.of()));

        assertEquals(SafetyLevel.EMERGENCY_EXIT, status.level());
        assertTrue(fixture.tasks.paused);
        assertTrue(fixture.tasks.cancelled);
        assertTrue(fixture.actions.exited);
        assertTrue(fixture.checkpoints.load("task-123").isPresent());
    }

    @Test
    void checkpointSurvivesReentry(@TempDir Path directory) {
        JsonCheckpointManager firstSession = new JsonCheckpointManager(directory);
        Fixture fixture = new Fixture(firstSession);
        fixture.controller.evaluate(context(2, false, List.of()));

        JsonCheckpointManager secondSession = new JsonCheckpointManager(directory);
        var restored = secondSession.latest().orElseThrow();
        assertEquals("task-123", restored.taskId());
        assertEquals("minecraft.navigate", restored.skill());
        assertEquals(500, restored.progress().get("target_x").getAsInt());
    }

    @Test
    void playerInputPausesAi() {
        Fixture fixture = new Fixture();
        fixture.controller.enterManualControl();

        assertEquals(SafetyLevel.MANUAL_CONTROL, fixture.controller.currentStatus().level());
        assertTrue(fixture.tasks.paused);
        assertFalse(fixture.actions.exited);
        assertEquals("player_input", fixture.checkpoints.load("task-123").orElseThrow().reason());
    }

    @Test
    void activeWaterClutchSuppressesOnlyTheDangerousFallSignal() {
        Fixture fixture = new Fixture();
        GameContext falling = context(20, false, List.of(), true);

        var protectedStatus = fixture.controller.evaluate(falling, true);

        assertEquals(SafetyLevel.NORMAL, protectedStatus.level());
        assertFalse(fixture.tasks.paused);

        var fallbackStatus = fixture.controller.evaluate(falling, false);
        assertEquals(SafetyLevel.SURVIVAL_MODE, fallbackStatus.level());
        assertEquals(SafetyReason.DANGEROUS_FALL, fallbackStatus.reason());
        assertTrue(fixture.tasks.paused);
    }

    private static GameContext context(double health, boolean attacked, List<Threat> threats) {
        return context(health, attacked, threats, false);
    }

    private static GameContext context(
            double health,
            boolean attacked,
            List<Threat> threats,
            boolean fallingDangerously
    ) {
        return new GameContext() {
            @Override public Position position() { return new Position(100, 64, 200); }
            @Override public double health() { return health; }
            @Override public int food() { return 18; }
            @Override public boolean onFire() { return false; }
            @Override public boolean drowning() { return false; }
            @Override public boolean fallingDangerously() { return fallingDangerously; }
            @Override public boolean recentlyAttacked() { return attacked; }
            @Override public List<Threat> nearbyThreats() { return threats; }
        };
    }

    private static final class Fixture {
        final InMemoryCheckpointManager checkpoints;
        final FakeTasks tasks = new FakeTasks();
        final FakeActions actions = new FakeActions();
        final DefaultSafetyController controller;

        Fixture() {
            this(new InMemoryCheckpointManager());
        }

        Fixture(io.github.mcagent.memory.CheckpointManager checkpointManager) {
            this.checkpoints = checkpointManager instanceof InMemoryCheckpointManager memory ? memory : null;
            this.controller = new DefaultSafetyController(checkpointManager, tasks, actions, CLOCK);
        }
    }

    private static final class FakeTasks implements TaskController {
        boolean paused;
        boolean cancelled;

        @Override public void pause() { paused = true; }
        @Override public void cancel() { cancelled = true; }

        @Override
        public TaskSnapshot snapshot() {
            JsonObject progress = new JsonObject();
            progress.addProperty("target_x", 500);
            progress.addProperty("target_z", 300);
            return new TaskSnapshot("task-123", "minecraft.navigate", progress);
        }
    }

    private static final class FakeActions implements EmergencyActions {
        boolean soughtSafety;
        boolean exited;

        @Override public void seekSafety() { soughtSafety = true; }
        @Override public void exitWorld() { exited = true; }
    }
}
