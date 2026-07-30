package io.github.mcagent.navigation;

import java.util.concurrent.CompletionStage;

public interface NavigationService {
    CompletionStage<NavigationResult> navigate(Target target);

    void pause();

    void resume();

    void cancel();
}
