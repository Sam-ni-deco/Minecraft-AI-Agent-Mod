package io.github.mcagent.safety;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public final class ManualControlMonitor {
    private final Clock clock;
    private final Duration quietPeriod;
    private final AtomicReference<Instant> lastInput = new AtomicReference<>(Instant.MIN);

    public ManualControlMonitor(Clock clock, Duration quietPeriod) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.quietPeriod = Objects.requireNonNull(quietPeriod, "quietPeriod");
    }

    public void onPlayerInput() {
        lastInput.set(clock.instant());
    }

    public boolean isManualControlActive() {
        return lastInput.get().plus(quietPeriod).isAfter(clock.instant());
    }
}
