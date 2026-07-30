package io.github.mcagent.memory;

import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class InMemoryCheckpointManager implements CheckpointManager {
    private final ConcurrentMap<String, Checkpoint> checkpoints = new ConcurrentHashMap<>();

    @Override
    public void save(Checkpoint checkpoint) {
        checkpoints.put(checkpoint.taskId(), checkpoint);
    }

    @Override
    public Optional<Checkpoint> load(String taskId) {
        return Optional.ofNullable(checkpoints.get(taskId));
    }

    @Override
    public Optional<Checkpoint> latest() {
        return checkpoints.values().stream().max(Comparator.comparing(Checkpoint::createdAt));
    }
}
