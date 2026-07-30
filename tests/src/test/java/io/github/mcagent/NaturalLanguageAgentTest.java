package io.github.mcagent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import io.github.mcagent.cloud.api.NaturalLanguageAgent;
import io.github.mcagent.cloud.api.OpenAiCompatibleClient;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.core.AgentRuntime;
import io.github.mcagent.core.AgentStatusStore;
import io.github.mcagent.core.PermissionPolicy;
import io.github.mcagent.registry.DefaultSkillRegistry;
import io.github.mcagent.safety.SafetyController;
import io.github.mcagent.safety.SafetyReason;
import io.github.mcagent.safety.SafetyStatus;
import io.github.mcagent.skill.PermissionLevel;
import io.github.mcagent.skill.Skill;
import io.github.mcagent.skill.SkillResult;
import io.github.mcagent.skill.SkillSchema;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NaturalLanguageAgentTest {
    @Test
    void receivesAnOrderedPlanAndTracksTheCurrentHudStep() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        List<JsonObject> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            bodies.add(JsonParser.parseString(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8
            )).getAsJsonObject());
            int request = requests.incrementAndGet();
            String response = switch (request) {
                case 1 -> """
                        {"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{
                          "id":"plan-1","type":"function","function":{
                            "name":"agent_set_plan",
                            "arguments":"{\\"steps\\":[{\\"skill\\":\\"minecraft.find_block\\",\\"description\\":\\"查找最近的铁矿\\"}]}"
                          }}]}}]}
                        """;
                case 2 -> """
                        {"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{
                          "id":"find-1","type":"function","function":{
                            "name":"minecraft_find_block",
                            "arguments":"{\\"block\\":\\"minecraft:iron_ore\\",\\"radius\\":16}"
                          }}]}}]}
                        """;
                default -> """
                        {"choices":[{"message":{"role":"assistant","content":"完成"}}]}
                        """;
            };
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            AtomicInteger executions = new AtomicInteger();
            DefaultSkillRegistry registry = new DefaultSkillRegistry();
            registry.register(findBlockSkill(executions));
            AgentStatusStore status = new AgentStatusStore(() -> {}, () -> {});
            NaturalLanguageAgent agent = new NaturalLanguageAgent(
                    new OpenAiCompatibleClient(
                            URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                            "",
                            HttpClient.newHttpClient()
                    ),
                    new AgentRuntime(
                            registry,
                            PermissionPolicy.allowThrough(PermissionLevel.READ_ONLY),
                            normalSafety(),
                            ignored -> new EmptyContext()
                    ),
                    "test-model",
                    status
            );

            assertEquals("完成", agent.submit("找铁矿", ignored -> {}).toCompletableFuture().join());
            assertEquals(1, executions.get());
            assertTrue(bodies.get(0).getAsJsonArray("tools").toString().contains("agent_set_plan"));
            assertEquals(1, status.snapshotStatus().plan().size());
            assertEquals("completed", status.snapshotStatus().plan().get(0).state());
            assertEquals(-1, status.snapshotStatus().currentPlanStep());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void loopsFromNaturalLanguageThroughToolResultToFinalAnswer() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            int request = requests.incrementAndGet();
            String response = request == 1
                    ? """
                      {"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{
                        "id":"call-1","type":"function","function":{
                          "name":"minecraft_find_block",
                          "arguments":"{\\"block\\":\\"minecraft:iron_ore\\",\\"radius\\":32}"
                        }}]}}]}
                      """
                    : """
                      {"choices":[{"message":{"role":"assistant","content":"找到铁矿了。"}}]}
                      """;
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            AtomicInteger executions = new AtomicInteger();
            DefaultSkillRegistry registry = new DefaultSkillRegistry();
            registry.register(findBlockSkill(executions));
            AgentRuntime runtime = new AgentRuntime(
                    registry,
                    PermissionPolicy.allowThrough(PermissionLevel.READ_ONLY),
                    normalSafety(),
                    ignored -> new EmptyContext()
            );
            OpenAiCompatibleClient api = new OpenAiCompatibleClient(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "test-key",
                    HttpClient.newHttpClient()
            );
            NaturalLanguageAgent agent = new NaturalLanguageAgent(api, runtime, "test-model");

            String answer = agent.submit("寻找铁矿", ignored -> {}).toCompletableFuture().join();

            assertEquals("找到铁矿了。", answer);
            assertEquals(1, executions.get());
            assertEquals(2, requests.get());
            assertTrue(!agent.active());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void hasNoPlanningStepLimitAndCarriesToolTraceIntoTheNextInstruction() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        List<JsonObject> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            bodies.add(JsonParser.parseString(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8
            )).getAsJsonObject());
            int request = requests.incrementAndGet();
            String response = request <= 13
                    ? """
                      {"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{
                        "id":"call-%1$d","type":"function","function":{
                          "name":"minecraft_find_block",
                          "arguments":"{\\"block\\":\\"minecraft:iron_ore\\",\\"radius\\":%2$d}"
                        }}]}}]}
                      """.formatted(request, request)
                    : """
                      {"choices":[{"message":{"role":"assistant","content":"done"}}]}
                      """;
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            AtomicInteger executions = new AtomicInteger();
            DefaultSkillRegistry registry = new DefaultSkillRegistry();
            registry.register(findBlockSkill(executions));
            AgentRuntime runtime = new AgentRuntime(
                    registry,
                    PermissionPolicy.allowThrough(PermissionLevel.READ_ONLY),
                    normalSafety(),
                    ignored -> new EmptyContext()
            );
            NaturalLanguageAgent agent = new NaturalLanguageAgent(
                    new OpenAiCompatibleClient(
                            URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                            "",
                            HttpClient.newHttpClient()
                    ),
                    runtime,
                    "test-model"
            );

            assertEquals("done", agent.submit("long task", ignored -> {})
                    .toCompletableFuture().join());
            assertEquals(13, executions.get());

            assertEquals("done", agent.submit("what did you do before?", ignored -> {})
                    .toCompletableFuture().join());
            String carriedMessages = bodies.get(14).getAsJsonArray("messages").toString();
            assertTrue(carriedMessages.contains("long task"));
            assertTrue(carriedMessages.contains("minecraft.find_block"));
            assertTrue(carriedMessages.contains("\\\"found\\\":true"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void skillDocumentIsOnlyLoadedWhenTheModelCallsTheDocumentTool() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        List<JsonObject> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            bodies.add(JsonParser.parseString(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8
            )).getAsJsonObject());
            int request = requests.incrementAndGet();
            String response = request == 1
                    ? """
                      {"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{
                        "id":"doc-1","type":"function","function":{
                          "name":"agent_read_document",
                          "arguments":"{\\"path\\":\\"/minecraft-agent/SKILL.md\\"}"
                        }}]}}]}
                      """
                    : """
                      {"choices":[{"message":{"role":"assistant","content":"document loaded"}}]}
                      """;
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            NaturalLanguageAgent agent = new NaturalLanguageAgent(
                    new OpenAiCompatibleClient(
                            URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                            "",
                            HttpClient.newHttpClient()
                    ),
                    new AgentRuntime(
                            new DefaultSkillRegistry(),
                            PermissionPolicy.allowThrough(PermissionLevel.READ_ONLY),
                            normalSafety(),
                            ignored -> new EmptyContext()
                    ),
                    "test-model"
            );

            assertEquals("document loaded", agent.submit("read the instructions", ignored -> {})
                    .toCompletableFuture().join());

            JsonObject initial = bodies.get(0);
            String initialMessages = initial.getAsJsonArray("messages").toString();
            assertTrue(initialMessages.contains("/minecraft-agent/SKILL.md"));
            assertFalse(initialMessages.contains("# Minecraft Agent Tools"));
            assertTrue(initial.getAsJsonArray("tools").toString().contains("agent_read_document"));

            String afterRead = bodies.get(1).getAsJsonArray("messages").toString();
            assertTrue(afterRead.contains("# Minecraft Agent Tools"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void injectsLowFoodWarningBeforeModelDecision() throws Exception {
        List<JsonObject> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            bodies.add(JsonParser.parseString(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8
            )).getAsJsonObject());
            byte[] bytes = """
                    {"choices":[{"message":{"role":"assistant","content":"eat first"}}]}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            AgentStatusStore status = new AgentStatusStore(() -> {}, () -> {});
            NaturalLanguageAgent agent = new NaturalLanguageAgent(
                    new OpenAiCompatibleClient(
                            URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                            "",
                            HttpClient.newHttpClient()
                    ),
                    new AgentRuntime(
                            new DefaultSkillRegistry(),
                            PermissionPolicy.allowThrough(PermissionLevel.READ_ONLY),
                            normalSafety(),
                            ignored -> new EmptyContext()
                    ),
                    "test-model",
                    status,
                    null,
                    () -> 6
            );

            assertEquals("eat first", agent.submit("travel", ignored -> {})
                    .toCompletableFuture().join());
            String messages = bodies.get(0).getAsJsonArray("messages").toString();
            assertTrue(messages.contains("food level is 6/20"));
            assertTrue(messages.contains("cannot sprint"));
        } finally {
            server.stop(0);
        }
    }

    private static Skill findBlockSkill(AtomicInteger executions) {
        return new Skill() {
            @Override public String name() { return "minecraft.find_block"; }
            @Override public String description() { return "Find blocks"; }
            @Override public SkillSchema schema() {
                return new SkillSchema(Map.of(
                        "block", SkillSchema.Property.required(SkillSchema.Type.STRING),
                        "radius", SkillSchema.Property.required(SkillSchema.Type.INTEGER).range(1, 128)
                ), false);
            }
            @Override public PermissionLevel permissionLevel() { return PermissionLevel.READ_ONLY; }
            @Override public java.util.concurrent.CompletionStage<SkillResult> execute(
                    SkillContext context, JsonObject arguments
            ) {
                executions.incrementAndGet();
                JsonObject data = new JsonObject();
                data.addProperty("found", true);
                return CompletableFuture.completedFuture(SkillResult.success("completed", data));
            }
        };
    }

    private static SafetyController normalSafety() {
        return new SafetyController() {
            @Override public SafetyStatus evaluate(io.github.mcagent.context.GameContext context) {
                return SafetyStatus.normal();
            }
            @Override public void interruptCurrentTask(SafetyReason reason) {}
            @Override public void enterManualControl() {}
            @Override public SafetyStatus currentStatus() { return SafetyStatus.normal(); }
        };
    }

    private static final class EmptyContext implements SkillContext {
        @Override public String taskId() { return "task"; }
        @Override public io.github.mcagent.context.GameContext game() { return null; }
        @Override public java.util.concurrent.Executor workerExecutor() { return Runnable::run; }
        @Override public java.util.concurrent.Executor gameThreadExecutor() { return Runnable::run; }
        @Override public java.time.Clock clock() { return java.time.Clock.systemUTC(); }
        @Override public <T> T service(Class<T> type) {
            throw new IllegalArgumentException("No service: " + type.getName());
        }
    }
}
