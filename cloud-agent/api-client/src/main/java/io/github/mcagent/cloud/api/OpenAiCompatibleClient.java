package io.github.mcagent.cloud.api;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletionStage;

public final class OpenAiCompatibleClient {
    private final URI chatCompletionsEndpoint;
    private final String apiKey;
    private final HttpClient client;
    private final Gson gson = new Gson();

    public OpenAiCompatibleClient(URI baseUri, String apiKey, HttpClient client) {
        String base = baseUri.toString().replaceAll("/+$", "");
        this.chatCompletionsEndpoint = URI.create(
                base.endsWith("/v1") ? base + "/chat/completions" : base + "/v1/chat/completions"
        );
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
        this.client = Objects.requireNonNull(client, "client");
    }

    public CompletionStage<JsonObject> complete(String model, JsonArray messages, JsonArray tools) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.add("messages", messages.deepCopy());
        body.add("tools", tools.deepCopy());
        HttpRequest.Builder builder = HttpRequest.newBuilder(chatCompletionsEndpoint)
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body)));
        if (!apiKey.isBlank()) builder.header("Authorization", "Bearer " + apiKey);
        HttpRequest request = builder.build();
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() / 100 != 2) {
                        String detail = response.body();
                        if (detail.length() > 500) detail = detail.substring(0, 500);
                        throw new OpenAiApiException(
                                response.statusCode(),
                                "OpenAI-compatible request failed: " + detail
                        );
                    }
                    return gson.fromJson(response.body(), JsonObject.class);
                });
    }
}
