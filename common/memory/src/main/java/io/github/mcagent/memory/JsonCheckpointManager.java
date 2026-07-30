package io.github.mcagent.memory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Optional;

public final class JsonCheckpointManager implements CheckpointManager {
    private final Path directory;
    private final Gson gson = new GsonBuilder()
            .registerTypeAdapter(Instant.class, new InstantTypeAdapter())
            .setPrettyPrinting()
            .create();

    public JsonCheckpointManager(Path directory) {
        this.directory = directory.toAbsolutePath().normalize();
    }

    @Override
    public synchronized void save(Checkpoint checkpoint) {
        try {
            Files.createDirectories(directory);
            Path target = pathFor(checkpoint.taskId());
            Path temporary = Files.createTempFile(directory, ".checkpoint-", ".tmp");
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                gson.toJson(checkpoint, writer);
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException unsupportedAtomicMove) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            throw new CheckpointException("Unable to save checkpoint", exception);
        }
    }

    @Override
    public synchronized Optional<Checkpoint> load(String taskId) {
        Path path = pathFor(taskId);
        if (!Files.exists(path)) return Optional.empty();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return Optional.of(gson.fromJson(reader, Checkpoint.class));
        } catch (IOException exception) {
            throw new CheckpointException("Unable to load checkpoint", exception);
        }
    }

    @Override
    public synchronized Optional<Checkpoint> latest() {
        if (!Files.isDirectory(directory)) return Optional.empty();
        try (var paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .map(path -> load(stripSuffix(path.getFileName().toString())).orElseThrow())
                    .max(Comparator.comparing(Checkpoint::createdAt));
        } catch (IOException exception) {
            throw new CheckpointException("Unable to list checkpoints", exception);
        }
    }

    private Path pathFor(String taskId) {
        String safe = taskId.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (safe.isBlank()) throw new IllegalArgumentException("Invalid task id");
        Path result = directory.resolve(safe + ".json").normalize();
        if (!result.startsWith(directory)) throw new IllegalArgumentException("Invalid task id");
        return result;
    }

    private static String stripSuffix(String name) {
        return name.substring(0, name.length() - ".json".length());
    }
}
