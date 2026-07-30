package io.github.mcagent.cloud.api;

import com.google.gson.JsonObject;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.regex.Pattern;

/**
 * Small search-page client used as an optional local AI tool. It returns a
 * bounded, plain-text view of the results page and never exposes browser state.
 */
public final class WebSearchClient {
    private static final Pattern SCRIPT_STYLE =
            Pattern.compile("(?is)<(script|style|noscript)[^>]*>.*?</\\1>");
    private static final Pattern TAG = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final int MAX_CONTENT = 8_000;

    private final String engine;
    private final HttpClient client;

    public WebSearchClient(String engine, HttpClient client) {
        String normalized = engine == null ? "BI" : engine.trim().toUpperCase(Locale.ROOT);
        if (!java.util.Set.of("GL", "BD", "BI").contains(normalized)) normalized = "BI";
        this.engine = normalized;
        this.client = Objects.requireNonNull(client, "client");
    }

    public CompletionStage<JsonObject> search(String query) {
        if (query == null || query.isBlank()) {
            return java.util.concurrent.CompletableFuture.failedFuture(
                    new IllegalArgumentException("query_required"));
        }
        URI uri = URI.create(searchUrl(engine, query));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "Mozilla/5.0 MinecraftAIAgent/1.0")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.7")
                .GET()
                .build();
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException("search_http_" + response.statusCode());
                    }
                    String content = plainText(response.body());
                    JsonObject result = new JsonObject();
                    result.addProperty("engine", engine);
                    result.addProperty("query", query);
                    result.addProperty("search_url", uri.toString());
                    result.addProperty("content", content);
                    result.addProperty("truncated", content.length() >= MAX_CONTENT);
                    return result;
                });
    }

    private static String searchUrl(String engine, String query) {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
        return switch (engine) {
            case "GL" -> "https://www.google.com/search?q=" + encoded;
            case "BD" -> "https://www.baidu.com/s?wd=" + encoded;
            default -> "https://www.bing.com/search?q=" + encoded;
        };
    }

    private static String plainText(String html) {
        String value = SCRIPT_STYLE.matcher(html).replaceAll(" ");
        value = TAG.matcher(value).replaceAll(" ");
        value = value.replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">");
        value = SPACE.matcher(value).replaceAll(" ").trim();
        return value.length() <= MAX_CONTENT ? value : value.substring(0, MAX_CONTENT);
    }
}
