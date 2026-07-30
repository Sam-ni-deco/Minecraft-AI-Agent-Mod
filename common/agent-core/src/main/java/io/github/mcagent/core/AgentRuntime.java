package io.github.mcagent.core;

import com.google.gson.JsonObject;
import io.github.mcagent.protocol.SkillCall;
import io.github.mcagent.protocol.SkillResponse;
import io.github.mcagent.registry.SkillRegistry;
import io.github.mcagent.safety.SafetyController;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

public final class AgentRuntime {
    private final SkillRegistry registry;
    private final PermissionPolicy permissions;
    private final SafetyController safety;
    private final SkillContextFactory contexts;
    private final RuntimeObserver observer;

    public AgentRuntime(
            SkillRegistry registry,
            PermissionPolicy permissions,
            SafetyController safety,
            SkillContextFactory contexts
    ) {
        this(registry, permissions, safety, contexts, RuntimeObserver.noop());
    }

    public AgentRuntime(
            SkillRegistry registry,
            PermissionPolicy permissions,
            SafetyController safety,
            SkillContextFactory contexts,
            RuntimeObserver observer
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.safety = Objects.requireNonNull(safety, "safety");
        this.contexts = Objects.requireNonNull(contexts, "contexts");
        this.observer = Objects.requireNonNull(observer, "observer");
    }

    public CompletionStage<SkillResponse> handle(SkillCall call) {
        Skill skill = registry.find(call.skill()).orElse(null);
        if (skill == null) return completed(call, SkillResult.failure("unknown_skill"));
        if (safety.currentStatus().blocksSkills()) return completed(call, SkillResult.failure("safety_interlock"));
        if (!permissions.allows(skill.permissionLevel())) return completed(call, SkillResult.failure("permission_denied"));

        var validationError = skill.schema().validate(call.arguments());
        if (validationError.isPresent()) return completed(call, SkillResult.failure(validationError.get()));

        try {
            observer.onStarted(call.taskId(), call.skill(), call.arguments());
            return skill.execute(contexts.create(call.taskId()), call.arguments())
                    .handle((result, throwable) -> {
                        if (throwable == null) {
                            observer.onFinished(call.taskId(), call.skill(), result);
                            return new SkillResponse(call.requestId(), call.taskId(), result);
                        }
                        Throwable cause = throwable instanceof CompletionException && throwable.getCause() != null
                                ? throwable.getCause() : throwable;
                        SkillResult failure = SkillResult.failure("execution_failed: " + safeMessage(cause));
                        observer.onFinished(call.taskId(), call.skill(), failure);
                        return new SkillResponse(
                                call.requestId(),
                                call.taskId(),
                                failure
                        );
                    });
        } catch (RuntimeException exception) {
            SkillResult failure = SkillResult.failure("execution_failed: " + safeMessage(exception));
            observer.onFinished(call.taskId(), call.skill(), failure);
            return completed(call, failure);
        }
    }

    public JsonObject toolManifest() {
        JsonObject tools = new JsonObject();
        registry.all().forEach(skill -> {
            JsonObject definition = new JsonObject();
            definition.addProperty("description", skill.description());
            definition.add("parameters", skill.schema().toJsonSchema());
            definition.addProperty("permission", skill.permissionLevel().name().toLowerCase());
            tools.add(skill.name(), definition);
        });
        return tools;
    }

    private static CompletableFuture<SkillResponse> completed(SkillCall call, SkillResult result) {
        return CompletableFuture.completedFuture(new SkillResponse(call.requestId(), call.taskId(), result));
    }

    private static String safeMessage(Throwable throwable) {
        return throwable.getMessage() == null ? throwable.getClass().getSimpleName() : throwable.getMessage();
    }
}
