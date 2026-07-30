package io.github.mcagent.context;

import java.time.Clock;
import java.util.concurrent.Executor;

public interface SkillContext {
    String taskId();

    GameContext game();

    Executor workerExecutor();

    Executor gameThreadExecutor();

    Clock clock();

    <T> T service(Class<T> serviceType);
}
