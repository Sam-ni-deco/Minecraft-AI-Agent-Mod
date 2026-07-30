package io.github.mcagent.fabric.v12111;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.mcagent.cloud.AgentConnectionConfig;
import io.github.mcagent.cloud.AgentWebSocketClient;
import io.github.mcagent.cloud.ConnectionState;
import io.github.mcagent.cloud.api.NaturalLanguageAgent;
import io.github.mcagent.cloud.api.OpenAiCompatibleClient;
import io.github.mcagent.cloud.api.WebSearchClient;
import io.github.mcagent.context.BasicSkillContext;
import io.github.mcagent.core.AgentRuntime;
import io.github.mcagent.core.AgentStatusSnapshot;
import io.github.mcagent.core.AgentStatusStore;
import io.github.mcagent.core.PermissionPolicy;
import io.github.mcagent.fabric.v12111.adapter.FabricGameContext;
import io.github.mcagent.fabric.v12111.adapter.FabricMinecraftService;
import io.github.mcagent.fabric.v12111.adapter.BaritoneNavigationService;
import io.github.mcagent.fabric.v12111.adapter.WaterClutchController;
import io.github.mcagent.fabric.v12111.skills.VersionSkillBundle;
import io.github.mcagent.memory.JsonCheckpointManager;
import io.github.mcagent.minecraft.MinecraftService;
import io.github.mcagent.navigation.NavigationService;
import io.github.mcagent.protocol.ProtocolCodec;
import io.github.mcagent.protocol.SkillCall;
import io.github.mcagent.safety.DefaultSafetyController;
import io.github.mcagent.safety.EmergencyActions;
import io.github.mcagent.safety.SafetyReason;
import io.github.mcagent.safety.SafetyLevel;
import io.github.mcagent.skill.PermissionLevel;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.http.HttpClient;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public final class McAgentClient implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("minecraft-ai-agent");
    private static final Identifier HUD_ID = Identifier.of("minecraft_ai_agent", "status");
    private static final KeyBinding.Category CATEGORY =
            KeyBinding.Category.create(Identifier.of("minecraft_ai_agent", "controls"));

    private final AtomicBoolean hudVisible = new AtomicBoolean(true);
    private MinecraftClient client;
    private FabricMinecraftService minecraft;
    private BaritoneNavigationService navigation;
    private WaterClutchController waterClutch;
    private FabricGameContext gameContext;
    private JsonCheckpointManager checkpoints;
    private AgentStatusStore status;
    private DefaultSafetyController safety;
    private ExecutorService workers;
    private ScheduledExecutorService scheduler;
    private AgentWebSocketClient socket;
    private NaturalLanguageAgent ai;
    private AgentRuntime runtime;
    private KeyBinding panelKey;
    private KeyBinding pauseKey;
    private KeyBinding resumeKey;
    private KeyBinding emergencyKey;
    private int safetyTicker;
    private boolean resumeNavigationAfterClutch;
    private long aiRequestSequence;

    @Override
    public void onInitializeClient() {
        client = MinecraftClient.getInstance();
        AgentConnectionConfig config = AgentConnectionConfig.loadOrCreate(
                FabricLoader.getInstance().getConfigDir().resolve("minecraft-ai-agent.json")
        );
        workers = Executors.newFixedThreadPool(config.workerThreads(), runnable -> {
            Thread thread = new Thread(runnable, "mc-agent-worker");
            thread.setDaemon(true);
            return thread;
        });
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "mc-agent-websocket");
            thread.setDaemon(true);
            return thread;
        });
        minecraft = new FabricMinecraftService(client);
        navigation = new BaritoneNavigationService(client);
        waterClutch = new WaterClutchController(client);
        gameContext = new FabricGameContext(client);
        Path checkpointPath = FabricLoader.getInstance().getConfigDir().resolve("minecraft-ai-agent-checkpoints");
        checkpoints = new JsonCheckpointManager(checkpointPath);
        status = new AgentStatusStore(
                () -> {
                    navigation.pause();
                    minecraft.cancelPending("task_paused");
                },
                () -> {
                    navigation.cancel();
                    minecraft.cancelPending("task_cancelled");
                }
        );
        safety = new DefaultSafetyController(checkpoints, status, emergencyActions(), Clock.systemUTC());

        runtime = new AgentRuntime(
                VersionSkillBundle.registry(),
                PermissionPolicy.allowThrough(config.maximumPermission()),
                safety,
                taskId -> new BasicSkillContext(
                        taskId,
                        gameContext,
                        workers,
                        client::execute,
                        Clock.systemUTC(),
                        Map.of(MinecraftService.class, minecraft, NavigationService.class, navigation)
                ),
                status
        );
        if (config.aiEnabled()) {
            ai = new NaturalLanguageAgent(
                    new OpenAiCompatibleClient(
                            URI.create(config.apiBaseUrl()),
                            config.apiKey(),
                            HttpClient.newHttpClient()
                    ),
                    runtime,
                    config.model(),
                    status,
                    config.webSearchEnabled()
                            ? new WebSearchClient(config.webSearchEngine(), HttpClient.newHttpClient())
                            : null,
                    gameContext::food
            );
            status.setConnected(true);
        }
        registerControls();
        registerCommands();
        registerHud();
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(ignored -> close());

        if (checkpoints.latest().isPresent()) status.setStatus("checkpoint_available", "press R to resume");
        if (config.enabled()) {
            socket = new AgentWebSocketClient(
                    config.endpoint(),
                    config.bearerToken(),
                    runtime,
                    new ProtocolCodec(),
                    HttpClient.newHttpClient(),
                    scheduler,
                    this::connectionChanged
            );
            socket.start();
        } else {
            status.setStatus("disabled", "enable config/minecraft-ai-agent.json");
        }
        LOGGER.info("Minecraft AI Agent runtime initialized for Fabric 1.21.11");
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(literal("ai")
                        .executes(context -> {
                            feedback("用法：/ai <自然语言指令>；停止：/ai stop；新对话：/ai new");
                            return 1;
                        })
                        .then(literal("stop").executes(context -> {
                            stopAiTask();
                            return 1;
                        }))
                        .then(literal("new").executes(context -> {
                            newAiConversation();
                            return 1;
                        }))
                        .then(argument("instruction", StringArgumentType.greedyString()).executes(context -> {
                            submitInstruction(StringArgumentType.getString(context, "instruction"));
                            return 1;
                        })))
        );
    }

    private void submitInstruction(String instruction) {
        if (!gameContext.inWorld()) {
            feedback("请先进入一个世界。");
            return;
        }
        if (ai == null) {
            feedback("AI API 尚未配置。请设置 config/minecraft-ai-agent.json 中的 aiEnabled、apiKey 和 model。");
            return;
        }
        if (ai.active()) {
            ai.cancel();
            navigation.cancel();
            minecraft.cancelPending("replaced_by_new_instruction");
        }
        safety.clearInterlock();
        status.setStatus("thinking", instruction.length() > 40 ? instruction.substring(0, 40) : instruction);
        long request = ++aiRequestSequence;
        ai.submit(instruction, this::feedback).whenComplete((answer, error) ->
                client.execute(() -> {
                    if (aiRequestSequence == request) {
                        status.setStatus(error == null ? "completed" : "failed",
                                error == null ? answer : "AI request failed");
                    }
                })
        );
    }

    private void stopAiTask() {
        aiRequestSequence++;
        if (ai != null) ai.cancel();
        navigation.cancel();
        minecraft.cancelPending("player_stop");
        status.cancel();
        feedback("任务已停止。");
    }

    private void newAiConversation() {
        aiRequestSequence++;
        if (ai != null) ai.newConversation();
        navigation.cancel();
        minecraft.cancelPending("new_conversation");
        safety.clearInterlock();
        status.setStatus("idle", "new conversation");
        feedback("已新建对话并删除之前的上下文。");
    }

    private void feedback(String message) {
        client.execute(() -> {
            if (client.inGameHud != null) {
                client.inGameHud.getChatHud().addMessage(Text.literal("[Minecraft AI] " + message));
            }
        });
    }

    private void registerControls() {
        panelKey = key("key.minecraft_ai_agent.panel", GLFW.GLFW_KEY_O);
        pauseKey = key("key.minecraft_ai_agent.pause", GLFW.GLFW_KEY_P);
        resumeKey = key("key.minecraft_ai_agent.resume", GLFW.GLFW_KEY_R);
        emergencyKey = key("key.minecraft_ai_agent.emergency", GLFW.GLFW_KEY_K);
    }

    private static KeyBinding key(String translation, int keyCode) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding(translation, InputUtil.Type.KEYSYM, keyCode, CATEGORY)
        );
    }

    private void registerHud() {
        HudElementRegistry.addLast(
                HUD_ID,
                (graphics, tickCounter) -> {
                    if (!hudVisible.get()) return;
                    AgentStatusSnapshot snapshot = status.snapshotStatus();
                    List<String> lines = new ArrayList<>(16);
                    lines.add(hudText("hud.minecraft_ai_agent.title"));
                    lines.add(hudText("hud.minecraft_ai_agent.connected",
                            hudText(snapshot.connected()
                                    ? "hud.minecraft_ai_agent.value.yes"
                                    : "hud.minecraft_ai_agent.value.no")));
                    String skill = "none".equals(snapshot.currentSkill())
                            ? hudText("hud.minecraft_ai_agent.value.none")
                            : snapshot.currentSkill();
                    lines.add(hudText("hud.minecraft_ai_agent.skill", compactHudValue(skill)));
                    lines.add(hudText("hud.minecraft_ai_agent.status",
                            localizedHudState("status", snapshot.status())));
                    int currentPlanLine = -1;
                    if (!snapshot.plan().isEmpty()) {
                        int currentNumber = snapshot.currentPlanStep() >= 0
                                ? snapshot.currentPlanStep() + 1
                                : (snapshot.plan().stream()
                                .filter(step -> "completed".equals(step.state())).count() == snapshot.plan().size()
                                ? snapshot.plan().size() : 0);
                        lines.add(hudText(
                                "hud.minecraft_ai_agent.plan",
                                currentNumber,
                                snapshot.plan().size()
                        ));
                        int first = Math.max(0, snapshot.currentPlanStep() - 3);
                        int last = Math.min(snapshot.plan().size(), first + 8);
                        first = Math.max(0, last - 8);
                        for (int stepIndex = first; stepIndex < last; stepIndex++) {
                            var step = snapshot.plan().get(stepIndex);
                            String marker = stepIndex == snapshot.currentPlanStep() ? ">"
                                    : "completed".equals(step.state()) ? "✓"
                                    : "failed".equals(step.state()) ? "!"
                                    : "cancelled".equals(step.state()) ? "×" : "·";
                            if (stepIndex == snapshot.currentPlanStep()) currentPlanLine = lines.size();
                            lines.add(marker + " " + step.number() + ". "
                                    + compactHudValue(step.description()));
                        }
                    }
                    int safetyLine = lines.size();
                    lines.add(hudText("hud.minecraft_ai_agent.safety",
                            localizedHudState("safety", snapshot.safety().level().name())));
                    int clutchLine = -1;
                    if (waterClutch.isActive()) {
                        clutchLine = lines.size();
                        lines.add(hudText("hud.minecraft_ai_agent.water_clutch",
                                localizedHudState("clutch", waterClutch.phase())));
                    }
                    int contentWidth = 0;
                    for (String line : lines) {
                        contentWidth = Math.max(contentWidth, client.textRenderer.getWidth(line));
                    }
                    int panelWidth = contentWidth + 12;
                    int panelHeight = lines.size() * 12 + 8;
                    int x = Math.max(4, graphics.getScaledWindowWidth() - panelWidth - 8);
                    int y = 8;
                    graphics.fill(x - 6, y - 5, x + panelWidth - 6, y + panelHeight - 5, 0xB0000000);
                    graphics.fill(x - 6, y - 5, x + panelWidth - 6, y - 3, 0xFF55FFAA);
                    for (int index = 0; index < lines.size(); index++) {
                        int color = index == 0 ? 0xFF55FFAA
                                : index == 1 ? (snapshot.connected() ? 0xFF55FF55 : 0xFFFF5555)
                                : index == currentPlanLine ? 0xFFFFFF55
                                : index == safetyLine ? (snapshot.safety().blocksSkills() ? 0xFFFF5555 : 0xFF55FF55)
                                : index == clutchLine ? 0xFF55AAFF
                                : 0xFFFFFFFF;
                        graphics.drawTextWithShadow(client.textRenderer, lines.get(index), x, y + index * 12, color);
                    }
                }
        );
    }

    private static String compactHudValue(String value) {
        if (value == null || value.isBlank()) return "none";
        return value.length() <= 24 ? value : value.substring(0, 21) + "...";
    }

    private static String localizedHudState(String group, String value) {
        String normalized = value == null ? "none"
                : value.toLowerCase().replaceAll("[^a-z0-9_]+", "_");
        return hudText("hud.minecraft_ai_agent." + group + "." + normalized);
    }

    private static String hudText(String key, Object... arguments) {
        return Text.translatable(key, arguments).getString();
    }

    private void tick(MinecraftClient ignored) {
        consumeControls();
        detectManualInput();
        boolean wasActive = waterClutch.isActive();
        boolean aiControlled = wasActive
                || navigation.isActive()
                || minecraft.hasActiveBlockAction()
                || "running".equals(status.snapshotStatus().status());
        boolean manualControl = safety.currentStatus().level() == SafetyLevel.MANUAL_CONTROL;
        waterClutch.tick(aiControlled, manualControl);
        if (!wasActive && waterClutch.isActive()) {
            resumeNavigationAfterClutch = navigation.isActive();
            navigation.pause();
            status.setStatus("water_clutch", "placing emergency water");
        }
        boolean clutchCompleted = waterClutch.consumeCompleted();
        boolean clutchFailed = waterClutch.consumeFailed();
        if (clutchCompleted) {
            if (resumeNavigationAfterClutch && !safety.currentStatus().blocksSkills()) {
                navigation.resume();
            }
            resumeNavigationAfterClutch = false;
            if (!safety.currentStatus().blocksSkills()) {
                status.setStatus("running", "water clutch completed and water recovered");
            }
        } else if (clutchFailed) {
            resumeNavigationAfterClutch = false;
            navigation.pause();
            status.setStatus("survival_mode", "water clutch failed; safety fallback active");
            if (gameContext.inWorld()) {
                status.setSafety(safety.evaluate(gameContext, false));
            }
        }
        if (!waterClutch.isActive() && !clutchFailed) {
            minecraft.tick();
            navigation.tick();
        }
        if (++safetyTicker >= 5) {
            safetyTicker = 0;
            if (gameContext.inWorld()) {
                status.setSafety(safety.evaluate(gameContext, waterClutch.isActive()));
            }
        }
    }

    private void consumeControls() {
        while (panelKey.wasPressed()) hudVisible.set(!hudVisible.get());
        while (pauseKey.wasPressed()) safety.enterManualControl();
        while (resumeKey.wasPressed()) resumeCheckpointOrTask();
        while (emergencyKey.wasPressed()) emergencyStop();
    }

    private void resumeCheckpointOrTask() {
        safety.clearInterlock();
        var checkpoint = checkpoints.latest();
        if (checkpoint.isPresent() && !"none".equals(checkpoint.get().skill())) {
            var saved = checkpoint.get();
            runtime.handle(new SkillCall(
                    UUID.randomUUID().toString(),
                    saved.taskId(),
                    saved.skill(),
                    saved.progress()
            )).whenComplete((response, error) -> feedback(error == null
                    ? "断点任务结果：" + response.result().toJson()
                    : "断点恢复失败：" + error.getMessage()));
            status.setStatus("running", "resumed checkpoint");
            return;
        }
        navigation.resume();
        status.setStatus("running", "resumed");
    }

    private void emergencyStop() {
        if (ai != null) ai.cancel();
        safety.interruptCurrentTask(SafetyReason.CRITICAL_HEALTH);
        navigation.cancel();
        minecraft.cancelPending("emergency_stop");
        status.cancel();
        client.disconnectWithSavingScreen();
    }

    private void detectManualInput() {
        if ((!navigation.isActive() && !minecraft.hasActiveBlockAction())
                || safety.currentStatus().blocksSkills()) return;
        var window = client.getWindow();
        boolean keyboard = InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_W)
                || InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_A)
                || InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_S)
                || InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_D)
                || InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_E)
                || InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_SPACE);
        boolean mouse = GLFW.glfwGetMouseButton(window.getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS
                || GLFW.glfwGetMouseButton(window.getHandle(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        if (keyboard || mouse) safety.enterManualControl();
    }

    private EmergencyActions emergencyActions() {
        return new EmergencyActions() {
            @Override
            public void seekSafety() {
                navigation.pause();
                status.setStatus("survival_mode", "navigation paused for safety");
            }

            @Override
            public void exitWorld() {
                navigation.cancel();
                minecraft.cancelPending("emergency_exit");
                client.execute(client::disconnectWithSavingScreen);
            }
        };
    }

    private void connectionChanged(ConnectionState next) {
        status.setConnected(ai != null || next == ConnectionState.CONNECTED);
        if (next != ConnectionState.CONNECTED) status.setStatus(next.name().toLowerCase(), "websocket " + next.name().toLowerCase());
    }

    private void close() {
        if (ai != null) ai.cancel();
        if (socket != null) socket.close();
        navigation.cancel();
        minecraft.cancelPending("client_stopping");
        if (workers != null) workers.shutdownNow();
        if (scheduler != null) scheduler.shutdownNow();
    }
}
