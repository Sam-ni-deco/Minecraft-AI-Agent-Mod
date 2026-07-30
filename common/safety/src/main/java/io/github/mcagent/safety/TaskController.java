package io.github.mcagent.safety;

public interface TaskController {
    void pause();

    void cancel();

    TaskSnapshot snapshot();
}
