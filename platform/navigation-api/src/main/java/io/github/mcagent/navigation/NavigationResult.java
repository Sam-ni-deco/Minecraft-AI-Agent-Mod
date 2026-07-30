package io.github.mcagent.navigation;

public record NavigationResult(boolean success, NavigationStatus status, String reason) {
    public static NavigationResult arrived() {
        return new NavigationResult(true, NavigationStatus.ARRIVED, null);
    }

    public static NavigationResult failed(NavigationStatus status, String reason) {
        return new NavigationResult(false, status, reason);
    }
}
