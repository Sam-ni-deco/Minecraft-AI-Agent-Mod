package io.github.mcagent.context;

import java.util.List;

public interface GameContext {
    Position position();

    double health();

    int food();

    boolean onFire();

    boolean drowning();

    boolean fallingDangerously();

    boolean recentlyAttacked();

    List<Threat> nearbyThreats();

    default boolean inWorld() {
        return true;
    }
}
