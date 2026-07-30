package io.github.mcagent.context;

import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;

public record BasicSkillContext(
        String taskId,
        GameContext game,
        Executor workerExecutor,
        Executor gameThreadExecutor,
        Clock clock,
        Map<Class<?>, Object> services
) implements SkillContext {
    public BasicSkillContext {
        Objects.requireNonNull(taskId, "taskId");
        Objects.requireNonNull(game, "game");
        Objects.requireNonNull(workerExecutor, "workerExecutor");
        Objects.requireNonNull(gameThreadExecutor, "gameThreadExecutor");
        Objects.requireNonNull(clock, "clock");
        services = Map.copyOf(services);
    }

    @Override
    public <T> T service(Class<T> serviceType) {
        Object service = services.get(serviceType);
        if (service == null) {
            throw new IllegalStateException("No service registered for " + serviceType.getName());
        }
        return serviceType.cast(service);
    }
}
