package io.github.mcagent.memory;

import java.util.Optional;

public interface CheckpointManager {
    void save(Checkpoint checkpoint);

    Optional<Checkpoint> load(String taskId);

    Optional<Checkpoint> latest();
}
