package io.github.mcagent.navigation.path;

public record PathPosition(int x, int y, int z) {
    public double horizontalDistanceTo(double otherX, double otherZ) {
        return Math.hypot(x + 0.5D - otherX, z + 0.5D - otherZ);
    }
}
