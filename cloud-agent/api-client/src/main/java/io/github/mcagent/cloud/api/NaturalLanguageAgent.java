package io.github.mcagent.cloud.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.mcagent.core.AgentRuntime;
import io.github.mcagent.core.AgentPlanStep;
import io.github.mcagent.core.AgentPlanTracker;
import io.github.mcagent.protocol.SkillCall;
import io.github.mcagent.protocol.SkillResponse;
import io.github.mcagent.skill.SkillResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * Runs the model -> tool calls -> tool results loop without exposing Minecraft
 * objects to the model. Only AgentRuntime skills can be invoked.
 */
public final class NaturalLanguageAgent {
    private static final String DOCUMENT_SKILL = "agent.read_document";
    private static final String PLAN_SKILL = "agent.set_plan";
    private static final String WEB_SEARCH_SKILL = "agent.web_search";
    private static final String SYSTEM_PROMPT = """
            You are a Minecraft Java Edition agent. Understand the player's goal and use the
            provided tools to act. Observe before making assumptions about the world. Use only
            the available tools; never claim an action succeeded unless its tool result says so.
            Before calling any minecraft_* function for a new goal, call agent_set_plan with the
            ordered atomic Skill steps you intend to execute. Each plan step must name exactly one
            registered minecraft.* Skill and explain its purpose. Execute those Skills in exactly
            that order. If a result changes the required sequence, call agent_set_plan again with
            a replacement plan before continuing.
            minecraft.find_dropped_items only reports nearby dropped items and their coordinates;
            no registered Skill automatically collects dropped items.
            Do not guess crafting layouts. Call minecraft.find_recipe before crafting whenever the
            exact recipe is not already established by a recent tool result. If agent.web_search is
            available, use it only when current public information is needed and summarize the
            relevant result instead of repeating the whole search page.
            The authoritative operational contract is stored at %s. Its contents are intentionally
            not injected into every request. Call the registered agent_read_document function with
            that exact path whenever you need the detailed skill workflows or failure-handling rules.
            Follow the registered tool schemas and do not invent aliases. When the goal is complete
            or cannot be completed with available tools, answer the player briefly in their language.
            """.formatted(MinecraftSkillDocument.path());

    private final OpenAiCompatibleClient client;
    private final AgentRuntime runtime;
    private final String model;
    private final JsonArray tools;
    private final Set<String> skillNames;
    private final AgentPlanTracker planTracker;
    private final WebSearchClient webSearch;
    private final IntSupplier foodLevel;
    private final ConversationContext conversation = new ConversationContext();
    private final AtomicLong sequence = new AtomicLong();
    private final AtomicLong activeRun = new AtomicLong(-1);
    private final AtomicLong conversationGeneration = new AtomicLong();
    private final AtomicReference<RunMemory> activeMemory = new AtomicReference<>();

    public NaturalLanguageAgent(
            OpenAiCompatibleClient client,
            AgentRuntime runtime,
            String model
    ) {
        this(client, runtime, model, AgentPlanTracker.noop(), null, () -> 20);
    }

    public NaturalLanguageAgent(
            OpenAiCompatibleClient client,
            AgentRuntime runtime,
            String model,
            AgentPlanTracker planTracker
    ) {
        this(client, runtime, model, planTracker, null, () -> 20);
    }

    public NaturalLanguageAgent(
            OpenAiCompatibleClient client,
            AgentRuntime runtime,
            String model,
            AgentPlanTracker planTracker,
            WebSearchClient webSearch
    ) {
        this(client, runtime, model, planTracker, webSearch, () -> 20);
    }

    public NaturalLanguageAgent(
            OpenAiCompatibleClient client,
            AgentRuntime runtime,
            String model,
            AgentPlanTracker planTracker,
            WebSearchClient webSearch,
            IntSupplier foodLevel
    ) {
        this.client = Objects.requireNonNull(client, "client");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.model = Objects.requireNonNull(model, "model");
        this.planTracker = Objects.requireNonNull(planTracker, "planTracker");
        this.webSearch = webSearch;
        this.foodLevel = Objects.requireNonNull(foodLevel, "foodLevel");
        JsonObject manifest = runtime.toolManifest();
        this.skillNames = Set.copyOf(manifest.keySet());
        this.tools = createTools(manifest, webSearch != null);
    }

    public CompletionStage<String> submit(String instruction, Consumer<String> progress) {
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(progress, "progress");
        if (active()) cancel();
        long run = sequence.incrementAndGet();
        activeRun.set(run);
        long generation = conversationGeneration.get();
        RunMemory memory = new RunMemory(instruction, generation);
        RunPlan plan = new RunPlan(planTracker, skillNames);
        activeMemory.set(memory);
        String taskId = UUID.randomUUID().toString();
        JsonArray messages = new JsonArray();
        messages.add(message("system", SYSTEM_PROMPT));
        conversation.appendTo(messages);
        messages.add(message("user", instruction));
        progress.accept("AI 正在分析指令……");

        return step(run, taskId, messages, memory, plan, progress)
                .thenApply(answer -> {
                    memory.complete(answer);
                    commit(memory);
                    return answer;
                })
                .whenComplete((ignored, throwable) -> {
                    if (throwable != null) {
                        memory.fail(safeMessage(throwable));
                        commit(memory);
                    }
                    activeMemory.compareAndSet(memory, null);
                    if (activeRun.compareAndSet(run, -1) && throwable != null) {
                        progress.accept("AI 执行失败：" + safeMessage(throwable));
                    }
                });
    }

    public void cancel() {
        activeRun.set(-1);
        planTracker.cancelPlan();
        RunMemory memory = activeMemory.getAndSet(null);
        if (memory != null) {
            memory.fail("任务被玩家或新指令中断");
            commit(memory);
        }
    }

    public void newConversation() {
        activeRun.set(-1);
        planTracker.cancelPlan();
        conversationGeneration.incrementAndGet();
        activeMemory.set(null);
        conversation.clear();
    }

    public boolean active() {
        return activeRun.get() != -1;
    }

    private CompletionStage<String> step(
            long run,
            String taskId,
            JsonArray messages,
            RunMemory memory,
            RunPlan plan,
            Consumer<String> progress
    ) {
        ensureActive(run);
        int currentFood = foodLevel.getAsInt();
        if (memory.newLowFoodWarning(currentFood)) {
            messages.add(message("system",
                    "CURRENT GAME WARNING: food level is " + currentFood
                            + "/20 (3 hunger icons or less). The player cannot sprint. "
                            + "Account for slower movement and eat suitable food before planning "
                            + "long-distance travel when food is available."));
            progress.accept("饱食度过低，当前无法疾跑，已通知 AI");
        }
        return client.complete(model, messages, tools).thenCompose(response -> {
            ensureActive(run);
            JsonObject assistant = firstMessage(response);
            JsonObject storedAssistant = assistant.deepCopy();
            if (!storedAssistant.has("role")) storedAssistant.addProperty("role", "assistant");
            messages.add(storedAssistant);

            JsonArray calls = assistant.has("tool_calls") && assistant.get("tool_calls").isJsonArray()
                    ? assistant.getAsJsonArray("tool_calls") : new JsonArray();
            if (calls.isEmpty()) {
                String answer = text(assistant, "content");
                if (answer.isBlank()) answer = "任务已结束。";
                progress.accept("AI：" + answer);
                activeRun.compareAndSet(run, -1);
                return CompletableFuture.completedFuture(answer);
            }

            CompletionStage<Void> chain = CompletableFuture.completedFuture(null);
            for (JsonElement element : calls) {
                JsonObject call = element.getAsJsonObject();
                chain = chain.thenCompose(ignored ->
                        executeTool(run, taskId, call, messages, memory, plan, progress));
            }
            return chain.thenCompose(ignored -> step(run, taskId, messages, memory, plan, progress));
        });
    }

    private CompletionStage<Void> executeTool(
            long run,
            String taskId,
            JsonObject toolCall,
            JsonArray messages,
            RunMemory memory,
            RunPlan plan,
            Consumer<String> progress
    ) {
        ensureActive(run);
        String callId = text(toolCall, "id");
        JsonObject function = toolCall.getAsJsonObject("function");
        String exposedName = text(function, "name");
        String skillName = exposedName.replaceFirst("_", ".");
        JsonObject arguments;
        try {
            JsonElement parsed = JsonParser.parseString(text(function, "arguments"));
            arguments = parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException exception) {
            arguments = new JsonObject();
        }
        JsonObject resolvedArguments = arguments;
        progress.accept("AI 调用 " + skillName + " " + resolvedArguments);
        if (PLAN_SKILL.equals(skillName)) {
            SkillResponse response = plan.set(callId, taskId, resolvedArguments);
            messages.add(toolResult(callId, response));
            memory.recordTool(skillName, resolvedArguments, response);
            progress.accept(response.result().success()
                    ? "AI 已生成 " + plan.size() + " 个执行步骤"
                    : "AI 规划失败：" + response.result().error());
            return CompletableFuture.completedFuture(null);
        }
        if (WEB_SEARCH_SKILL.equals(skillName)) {
            return executeWebSearch(run, callId, taskId, resolvedArguments, messages, memory, progress);
        }
        SkillCall call = new SkillCall(callId, taskId, skillName, resolvedArguments);
        int planStep = DOCUMENT_SKILL.equals(skillName) ? -1 : plan.begin(skillName);
        if (planStep == RunPlan.MISMATCH) {
            SkillResponse response = plan.mismatch(callId, taskId, skillName);
            messages.add(toolResult(callId, response));
            memory.recordTool(skillName, resolvedArguments, response);
            progress.accept(skillName + " 未执行：与当前规划步骤不一致");
            return CompletableFuture.completedFuture(null);
        }
        CompletionStage<SkillResponse> execution = DOCUMENT_SKILL.equals(skillName)
                ? CompletableFuture.completedFuture(new SkillResponse(
                        callId,
                        taskId,
                        MinecraftSkillDocument.read(text(resolvedArguments, "path"))
                ))
                : runtime.handle(call);
        return execution.thenAccept(result -> {
            ensureActive(run);
            if (planStep >= 0) plan.finish(planStep, result.result().success());
            messages.add(toolResult(callId, result));
            SkillResponse rememberedResult = DOCUMENT_SKILL.equals(skillName)
                    ? documentReadTrace(callId, taskId, result)
                    : result;
            if (memory.recordTool(skillName, resolvedArguments, rememberedResult)) {
                throw new CompletionException(new IllegalStateException(
                        "模型连续重复相同的 Skill 调用和结果，已停止空转并保存上下文"
                ));
            }
            progress.accept(result.result().success()
                    ? skillName + " 完成"
                    : skillName + " 失败：" + result.result().error());
        });
    }

    private CompletionStage<Void> executeWebSearch(
            long run,
            String callId,
            String taskId,
            JsonObject arguments,
            JsonArray messages,
            RunMemory memory,
            Consumer<String> progress
    ) {
        if (webSearch == null) {
            SkillResponse response = new SkillResponse(callId, taskId,
                    SkillResult.failure("web_search_disabled"));
            messages.add(toolResult(callId, response));
            memory.recordTool(WEB_SEARCH_SKILL, arguments, response);
            return CompletableFuture.completedFuture(null);
        }
        String query = text(arguments, "query");
        return webSearch.search(query).handle((data, throwable) -> {
            ensureActive(run);
            SkillResponse response = new SkillResponse(callId, taskId,
                    throwable == null
                            ? SkillResult.success("web_search_completed", data)
                            : SkillResult.failure("web_search_failed: " + safeMessage(throwable)));
            messages.add(toolResult(callId, response));
            memory.recordTool(WEB_SEARCH_SKILL, arguments, response);
            progress.accept(response.result().success()
                    ? "AI web search completed"
                    : "AI web search failed: " + response.result().error());
            return null;
        });
    }

    private static JsonArray createTools(JsonObject manifest, boolean webSearchEnabled) {
        JsonArray result = new JsonArray();
        manifest.entrySet().forEach(entry -> {
            JsonObject definition = entry.getValue().getAsJsonObject();
            JsonObject function = new JsonObject();
            function.addProperty("name", entry.getKey().replace('.', '_'));
            function.addProperty("description", definition.get("description").getAsString());
            function.add("parameters", definition.get("parameters").deepCopy());
            JsonObject tool = new JsonObject();
            tool.addProperty("type", "function");
            tool.add("function", function);
            result.add(tool);
        });
        result.add(documentTool());
        result.add(planTool());
        if (webSearchEnabled) result.add(webSearchTool());
        return result;
    }

    private static JsonObject webSearchTool() {
        JsonObject query = new JsonObject();
        query.addProperty("type", "string");
        query.addProperty("description", "The concise query to send to the configured search engine.");
        JsonObject properties = new JsonObject();
        properties.add("query", query);
        JsonArray required = new JsonArray();
        required.add("query");
        JsonObject parameters = new JsonObject();
        parameters.addProperty("type", "object");
        parameters.add("properties", properties);
        parameters.add("required", required);
        parameters.addProperty("additionalProperties", false);
        JsonObject function = new JsonObject();
        function.addProperty("name", WEB_SEARCH_SKILL.replace('.', '_'));
        function.addProperty("description",
                "Search the public web with the search engine configured by the player.");
        function.add("parameters", parameters);
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");
        tool.add("function", function);
        return tool;
    }

    private static JsonObject planTool() {
        JsonObject skill = new JsonObject();
        skill.addProperty("type", "string");
        skill.addProperty("description", "Exact registered minecraft.* Skill name for this step.");
        JsonObject description = new JsonObject();
        description.addProperty("type", "string");
        description.addProperty("description", "Brief player-language explanation of this step's purpose.");
        JsonObject itemProperties = new JsonObject();
        itemProperties.add("skill", skill);
        itemProperties.add("description", description);
        JsonArray itemRequired = new JsonArray();
        itemRequired.add("skill");
        itemRequired.add("description");
        JsonObject item = new JsonObject();
        item.addProperty("type", "object");
        item.add("properties", itemProperties);
        item.add("required", itemRequired);
        item.addProperty("additionalProperties", false);
        JsonObject steps = new JsonObject();
        steps.addProperty("type", "array");
        steps.addProperty("minItems", 1);
        steps.addProperty("maxItems", 32);
        steps.add("items", item);
        JsonObject properties = new JsonObject();
        properties.add("steps", steps);
        JsonArray required = new JsonArray();
        required.add("steps");
        JsonObject parameters = new JsonObject();
        parameters.addProperty("type", "object");
        parameters.add("properties", properties);
        parameters.add("required", required);
        parameters.addProperty("additionalProperties", false);
        JsonObject function = new JsonObject();
        function.addProperty("name", PLAN_SKILL.replace('.', '_'));
        function.addProperty("description",
                "Set or replace the ordered Minecraft Skill execution plan before acting.");
        function.add("parameters", parameters);
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");
        tool.add("function", function);
        return tool;
    }

    private static JsonObject documentTool() {
        JsonObject path = new JsonObject();
        path.addProperty("type", "string");
        path.addProperty("description", "Exact document path supplied in the system message.");
        JsonObject properties = new JsonObject();
        properties.add("path", path);
        JsonArray required = new JsonArray();
        required.add("path");
        JsonObject parameters = new JsonObject();
        parameters.addProperty("type", "object");
        parameters.add("properties", properties);
        parameters.add("required", required);
        parameters.addProperty("additionalProperties", false);
        JsonObject function = new JsonObject();
        function.addProperty("name", DOCUMENT_SKILL.replace('.', '_'));
        function.addProperty("description",
                "Read the bundled Minecraft agent operational document on demand.");
        function.add("parameters", parameters);
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");
        tool.add("function", function);
        return tool;
    }

    private static SkillResponse documentReadTrace(
            String requestId,
            String taskId,
            SkillResponse response
    ) {
        JsonObject data = new JsonObject();
        data.addProperty("path", MinecraftSkillDocument.path());
        return new SkillResponse(
                requestId,
                taskId,
                response.result().success()
                        ? io.github.mcagent.skill.SkillResult.success("document_read", data)
                        : io.github.mcagent.skill.SkillResult.failure(response.result().error(), data)
        );
    }

    private static JsonObject firstMessage(JsonObject response) {
        if (!response.has("choices") || !response.get("choices").isJsonArray()
                || response.getAsJsonArray("choices").isEmpty()) {
            throw new IllegalStateException("模型响应缺少 choices");
        }
        JsonObject choice = response.getAsJsonArray("choices").get(0).getAsJsonObject();
        if (!choice.has("message") || !choice.get("message").isJsonObject()) {
            throw new IllegalStateException("模型响应缺少 message");
        }
        return choice.getAsJsonObject("message");
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }

    private static JsonObject toolResult(String callId, SkillResponse response) {
        JsonObject message = new JsonObject();
        message.addProperty("role", "tool");
        message.addProperty("tool_call_id", callId);
        message.addProperty("content", response.result().toJson().toString());
        return message;
    }

    private void ensureActive(long run) {
        if (activeRun.get() != run) throw new CompletionException(new InterruptedException("任务已停止"));
    }

    private void commit(RunMemory memory) {
        if (conversationGeneration.get() == memory.generation() && memory.markCommitted()) {
            conversation.append(memory.instruction(), memory.contextAnswer());
        }
    }

    private static String text(JsonObject object, String name) {
        return object != null && object.has(name) && !object.get(name).isJsonNull()
                ? object.get(name).getAsString() : "";
    }

    private static String safeMessage(Throwable throwable) {
        Throwable current = throwable;
        while ((current instanceof CompletionException || current instanceof java.util.concurrent.ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    private static final class RunMemory {
        private static final int MAX_TOOL_TRACES = 24;
        private static final int MAX_TRACE_CHARACTERS = 1_000;
        private static final int MAX_IDENTICAL_RESULTS = 3;

        private final String instruction;
        private final long generation;
        private final java.util.ArrayDeque<String> toolTraces = new java.util.ArrayDeque<>();
        private String outcome;
        private String lastSignature;
        private int identicalResults;
        private boolean committed;
        private boolean lowFood;

        private RunMemory(String instruction, long generation) {
            this.instruction = instruction;
            this.generation = generation;
        }

        synchronized boolean recordTool(
                String skillName,
                JsonObject arguments,
                SkillResponse response
        ) {
            String result = response.result().toJson().toString();
            String trace = skillName + " " + arguments + " -> " + result;
            toolTraces.addLast(compact(trace, MAX_TRACE_CHARACTERS));
            while (toolTraces.size() > MAX_TOOL_TRACES) toolTraces.removeFirst();

            String signature = skillName + "\n" + arguments + "\n" + result;
            if (signature.equals(lastSignature)) {
                identicalResults++;
            } else {
                lastSignature = signature;
                identicalResults = 1;
            }
            return identicalResults >= MAX_IDENTICAL_RESULTS;
        }

        synchronized void complete(String answer) {
            outcome = "完成：" + answer;
        }

        synchronized void fail(String reason) {
            if (outcome == null) outcome = "未完成：" + reason;
        }

        synchronized boolean markCommitted() {
            if (committed) return false;
            committed = true;
            return true;
        }

        synchronized boolean newLowFoodWarning(int food) {
            boolean currentlyLow = food <= 6;
            boolean notify = currentlyLow && !lowFood;
            lowFood = currentlyLow;
            return notify;
        }

        synchronized String contextAnswer() {
            StringBuilder result = new StringBuilder(outcome == null ? "未完成" : outcome);
            if (!toolTraces.isEmpty()) {
                result.append("\n本任务已执行的 Skill：");
                for (String trace : toolTraces) result.append("\n- ").append(trace);
            }
            return result.toString();
        }

        String instruction() {
            return instruction;
        }

        long generation() {
            return generation;
        }

        private static String compact(String value, int limit) {
            String normalized = value.replaceAll("\\s+", " ").trim();
            return normalized.length() <= limit
                    ? normalized
                    : normalized.substring(0, limit - 1) + "…";
        }
    }

    private static final class RunPlan {
        private static final int MISMATCH = -2;
        private static final int MAX_STEPS = 32;

        private final AgentPlanTracker tracker;
        private final Set<String> availableSkills;
        private List<AgentPlanStep> steps = List.of();
        private int next;
        private boolean explicit;

        private RunPlan(AgentPlanTracker tracker, Set<String> availableSkills) {
            this.tracker = tracker;
            this.availableSkills = availableSkills;
        }

        synchronized SkillResponse set(String requestId, String taskId, JsonObject arguments) {
            if (!arguments.has("steps") || !arguments.get("steps").isJsonArray()) {
                return response(requestId, taskId, SkillResult.failure("plan_steps_required"));
            }
            JsonArray values = arguments.getAsJsonArray("steps");
            if (values.isEmpty() || values.size() > MAX_STEPS) {
                return response(requestId, taskId, SkillResult.failure("plan_size_invalid"));
            }
            List<AgentPlanStep> parsed = new ArrayList<>(values.size());
            for (int index = 0; index < values.size(); index++) {
                JsonElement value = values.get(index);
                if (!value.isJsonObject()) {
                    return response(requestId, taskId, SkillResult.failure("plan_step_invalid"));
                }
                JsonObject step = value.getAsJsonObject();
                String skill = text(step, "skill");
                String description = text(step, "description");
                if (!availableSkills.contains(skill) || description.isBlank()) {
                    return response(requestId, taskId, SkillResult.failure("plan_step_invalid"));
                }
                parsed.add(new AgentPlanStep(index + 1, skill, description, "pending"));
            }
            steps = List.copyOf(parsed);
            next = 0;
            explicit = true;
            tracker.setPlan(steps);
            JsonObject data = new JsonObject();
            data.addProperty("step_count", steps.size());
            return response(requestId, taskId, SkillResult.success("plan_set", data));
        }

        synchronized int begin(String skill) {
            if (!explicit) {
                steps = List.of(new AgentPlanStep(1, skill, skill, "pending"));
                next = 0;
                tracker.setPlan(steps);
            }
            if (next >= steps.size() || !steps.get(next).skill().equals(skill)) return MISMATCH;
            tracker.startStep(next);
            return next;
        }

        synchronized void finish(int stepIndex, boolean success) {
            tracker.finishStep(stepIndex, success);
            if (success && stepIndex == next) next++;
        }

        synchronized SkillResponse mismatch(String requestId, String taskId, String actual) {
            JsonObject data = new JsonObject();
            data.addProperty("actual_skill", actual);
            if (next < steps.size()) {
                data.addProperty("expected_skill", steps.get(next).skill());
                data.addProperty("expected_step", next + 1);
            } else {
                data.addProperty("replan_required", true);
            }
            return response(requestId, taskId, SkillResult.failure("plan_step_mismatch", data));
        }

        synchronized int size() {
            return steps.size();
        }

        private static SkillResponse response(String requestId, String taskId, SkillResult result) {
            return new SkillResponse(requestId, taskId, result);
        }
    }
}
