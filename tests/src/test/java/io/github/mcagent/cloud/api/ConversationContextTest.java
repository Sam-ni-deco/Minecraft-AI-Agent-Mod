package io.github.mcagent.cloud.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import io.github.mcagent.context.SkillContext;
import io.github.mcagent.core.AgentRuntime;
import io.github.mcagent.core.PermissionPolicy;
import io.github.mcagent.registry.DefaultSkillRegistry;
import io.github.mcagent.safety.SafetyController;
import io.github.mcagent.safety.SafetyReason;
import io.github.mcagent.safety.SafetyStatus;
import io.github.mcagent.skill.PermissionLevel;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConversationContextTest {
    @Test
    void automaticallyCompressesOldTurnsAndCanBeCleared() {
        ConversationContext context = new ConversationContext(2, 10_000, 2_000);
        context.append("first instruction", "first answer");
        context.append("second instruction", "second answer");
        context.append("third instruction", "third answer");

        JsonArray messages = new JsonArray();
        context.appendTo(messages);

        assertTrue(context.compressed());
        assertEquals(2, context.recentTurnCount());
        assertTrue(messages.get(0).getAsJsonObject().get("content").getAsString()
                .contains("first instruction"));

        context.clear();
        JsonArray cleared = new JsonArray();
        context.appendTo(cleared);
        assertFalse(context.compressed());
        assertEquals(0, context.recentTurnCount());
        assertTrue(cleared.isEmpty());
    }

    @Test
    void agentCarriesContextAcrossInstructionsUntilNewConversation() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        List<JsonObject> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            bodies.add(JsonParser.parseString(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8
            )).getAsJsonObject());
            int request = requests.incrementAndGet();
            byte[] response = ("""
                    {"choices":[{"message":{"role":"assistant","content":"answer-%d"}}]}
                    """.formatted(request)).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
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
                    runtime(),
                    "test-model"
            );

            agent.submit("first instruction", ignored -> {}).toCompletableFuture().join();
            agent.submit("second instruction", ignored -> {}).toCompletableFuture().join();
            agent.newConversation();
            agent.submit("third instruction", ignored -> {}).toCompletableFuture().join();

            assertEquals(3, bodies.size());
            String systemPrompt = bodies.get(0).getAsJsonArray("messages")
                    .get(0).getAsJsonObject().get("content").getAsString();
            assertTrue(systemPrompt.contains("/minecraft-agent/SKILL.md"));
            assertTrue(systemPrompt.contains("agent_read_document"));
            assertFalse(systemPrompt.contains("# Minecraft Agent Tools"));
            assertTrue(bodies.get(0).getAsJsonArray("tools").toString()
                    .contains("agent_read_document"));

            String continued = bodies.get(1).getAsJsonArray("messages").toString();
            assertTrue(continued.contains("first instruction"));
            assertTrue(continued.contains("answer-1"));

            String reset = bodies.get(2).getAsJsonArray("messages").toString();
            assertTrue(reset.contains("third instruction"));
            assertFalse(reset.contains("first instruction"));
            assertFalse(reset.contains("second instruction"));
        } finally {
            server.stop(0);
        }
    }

    private static AgentRuntime runtime() {
        return new AgentRuntime(
                new DefaultSkillRegistry(),
                PermissionPolicy.allowThrough(PermissionLevel.READ_ONLY),
                new SafetyController() {
                    @Override public SafetyStatus evaluate(io.github.mcagent.context.GameContext context) {
                        return SafetyStatus.normal();
                    }
                    @Override public void interruptCurrentTask(SafetyReason reason) {}
                    @Override public void enterManualControl() {}
                    @Override public SafetyStatus currentStatus() { return SafetyStatus.normal(); }
                },
                ignored -> new EmptyContext()
        );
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
