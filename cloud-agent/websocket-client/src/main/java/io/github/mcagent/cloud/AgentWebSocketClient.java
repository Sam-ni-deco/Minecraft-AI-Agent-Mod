package io.github.mcagent.cloud;

import io.github.mcagent.core.AgentRuntime;
import io.github.mcagent.protocol.ProtocolCodec;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class AgentWebSocketClient implements WebSocket.Listener, AutoCloseable {
    private static final int MAX_BACKOFF_SECONDS = 30;

    private final URI endpoint;
    private final String bearerToken;
    private final AgentRuntime runtime;
    private final ProtocolCodec codec;
    private final HttpClient httpClient;
    private final ScheduledExecutorService scheduler;
    private final Consumer<ConnectionState> stateListener;
    private final AtomicReference<WebSocket> socket = new AtomicReference<>();
    private final AtomicReference<ConnectionState> state = new AtomicReference<>(ConnectionState.DISCONNECTED);
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicInteger reconnectAttempts = new AtomicInteger();
    private final StringBuilder messageBuffer = new StringBuilder();

    public AgentWebSocketClient(
            URI endpoint,
            String bearerToken,
            AgentRuntime runtime,
            ProtocolCodec codec,
            HttpClient httpClient,
            ScheduledExecutorService scheduler
    ) {
        this(endpoint, bearerToken, runtime, codec, httpClient, scheduler, ignored -> {
        });
    }

    public AgentWebSocketClient(
            URI endpoint,
            String bearerToken,
            AgentRuntime runtime,
            ProtocolCodec codec,
            HttpClient httpClient,
            ScheduledExecutorService scheduler,
            Consumer<ConnectionState> stateListener
    ) {
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        this.bearerToken = bearerToken;
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.stateListener = Objects.requireNonNull(stateListener, "stateListener");
    }

    public CompletionStage<Void> start() {
        if (closed.get()) return CompletableFuture.failedFuture(new IllegalStateException("Client is closed"));
        setState(reconnectAttempts.get() == 0 ? ConnectionState.CONNECTING : ConnectionState.RECONNECTING);
        WebSocket.Builder builder = httpClient.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(10));
        if (bearerToken != null && !bearerToken.isBlank()) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        return builder.buildAsync(endpoint, this)
                .thenAccept(socket::set)
                .exceptionally(throwable -> {
                    scheduleReconnect();
                    return null;
                });
    }

    public ConnectionState state() {
        return state.get();
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        socket.set(webSocket);
        reconnectAttempts.set(0);
        setState(ConnectionState.CONNECTED);
        webSocket.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        synchronized (messageBuffer) {
            messageBuffer.append(data);
            if (last) {
                String payload = messageBuffer.toString();
                messageBuffer.setLength(0);
                dispatch(webSocket, payload);
            }
        }
        webSocket.request(1);
        return null;
    }

    private void dispatch(WebSocket webSocket, String payload) {
        try {
            var call = codec.decodeSkillCall(payload);
            runtime.handle(call).thenAccept(response ->
                    webSocket.sendText(codec.encodeSkillResponse(response), true)
            );
        } catch (RuntimeException exception) {
            webSocket.sendText("{\"type\":\"protocol_error\",\"error\":\"invalid_request\"}", true);
        }
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        socket.compareAndSet(webSocket, null);
        if (!closed.get()) scheduleReconnect();
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        socket.compareAndSet(webSocket, null);
        if (!closed.get()) scheduleReconnect();
    }

    private void scheduleReconnect() {
        if (closed.get()) return;
        setState(ConnectionState.RECONNECTING);
        int attempt = reconnectAttempts.incrementAndGet();
        long delay = Math.min(1L << Math.min(attempt - 1, 5), MAX_BACKOFF_SECONDS);
        scheduler.schedule(this::start, delay, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        setState(ConnectionState.CLOSED);
        WebSocket active = socket.getAndSet(null);
        if (active != null) active.sendClose(WebSocket.NORMAL_CLOSURE, "client shutdown");
    }

    private void setState(ConnectionState next) {
        state.set(next);
        stateListener.accept(next);
    }
}
