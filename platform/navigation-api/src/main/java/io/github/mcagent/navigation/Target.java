package io.github.mcagent.navigation;

public record Target(double x, Double y, double z) {
    public boolean hasExplicitY() {
        return y != null;
    }
}
