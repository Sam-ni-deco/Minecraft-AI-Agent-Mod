package io.github.mcagent.navigation.path;

import java.util.List;

public record PathSearchResult(Status status, List<PathPosition> positions) {
    public enum Status {
        SEARCHING,
        COMPLETE,
        SEGMENT,
        FAILED
    }

    public PathSearchResult {
        positions = List.copyOf(positions);
    }

    public static PathSearchResult searching() {
        return new PathSearchResult(Status.SEARCHING, List.of());
    }

    public static PathSearchResult failed() {
        return new PathSearchResult(Status.FAILED, List.of());
    }
}
