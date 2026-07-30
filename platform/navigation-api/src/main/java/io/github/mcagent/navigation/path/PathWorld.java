package io.github.mcagent.navigation.path;

/**
 * Minimal world view used by the pathfinder. Implementations must only be
 * queried from the Minecraft client thread.
 */
public interface PathWorld {
    boolean isLoaded(int x, int z);

    boolean isPassable(int x, int y, int z);

    boolean isSafeSupport(int x, int y, int z);

    default boolean isHazard(int x, int y, int z) {
        return false;
    }
}
