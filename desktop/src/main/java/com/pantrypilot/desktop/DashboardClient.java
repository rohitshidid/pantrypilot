package com.pantrypilot.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

final class DashboardClient {
    record Data(JsonNode analytics, JsonNode shopping, JsonNode expiry, JsonNode history, JsonNode recipes,
                JsonNode notifications, JsonNode predictions, JsonNode thresholds, JsonNode settings) {}
    /** Who signed in; every later request carries the token. */
    record Session(long userId, String name, String token) {}
    private final URI base;
    private volatile String token;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    DashboardClient(URI base) { this.base = base; }

    Session login(String email, String password) throws IOException, InterruptedException {
        token = null;
        JsonNode body = send("POST", "/api/auth/login", Map.of("email", email, "password", password));
        token = body.path("token").asText();
        return new Session(body.at("/user/id").asLong(), body.at("/user/displayName").asText(), token);
    }

    /** The households the signed-in user belongs to. */
    JsonNode households(long user) throws IOException, InterruptedException {
        return read("/api/core/users/" + user + "/households");
    }

    Data load(long household, long user) throws IOException, InterruptedException {
        String insights = insights(household);
        String actor = "?userId=" + user;
        return new Data(read(insights + "/analytics" + actor), read(insights + "/shopping-list" + actor),
                read("/api/core/households/" + household + "/expiring" + actor + "&days=7"),
                read(insights + "/history" + actor), read(insights + "/cook-now" + actor),
                read(insights + "/notifications" + actor), read(insights + "/predictions" + actor),
                read(insights + "/thresholds" + actor), read(insights + "/settings" + actor));
    }

    JsonNode saveSettings(long household, long user, Map<String, Object> settings) throws Exception {
        return send("PUT", insights(household) + "/settings?userId=" + user, settings);
    }

    /**
     * Listens to the household's live stream on a background thread and calls {@code onChange} for every
     * change. Reconnects with a growing pause if the server goes away; close the result to stop.
     */
    AutoCloseable live(long household, long user, Runnable onChange) {
        var running = new AtomicBoolean(true);
        var open = new AtomicReference<Stream<String>>();
        var uri = base.resolve(insights(household) + "/live?userId=" + user);
        Thread.startVirtualThread(() -> {
            long pause = 1_000;
            boolean reconnect = false;
            while (running.get()) {
                try {
                    var req = HttpRequest.newBuilder(uri).header("Accept", "text/event-stream");
                    String signedIn = token;
                    if (signedIn != null) req.header("Authorization", "Bearer " + signedIn);
                    var response = http.send(req.GET().build(), HttpResponse.BodyHandlers.ofLines());
                    if (response.statusCode() != 200) throw new IOException("live " + response.statusCode());
                    pause = 1_000;
                    // Anything may have changed while disconnected.
                    if (reconnect) onChange.run();
                    reconnect = true;
                    try (var lines = response.body()) {
                        open.set(lines);
                        // The server's 20-second ping wakes this loop, so a closed listener ends soon after.
                        var it = lines.iterator();
                        while (running.get() && it.hasNext()) {
                            String line = it.next();
                            if (line.startsWith("data:") && !line.startsWith("data:ready")) onChange.run();
                        }
                    }
                } catch (IOException | RuntimeException dropped) {
                    // fall through to the pause and retry
                } catch (InterruptedException stop) {
                    return;
                }
                try {
                    Thread.sleep(pause);
                } catch (InterruptedException stop) {
                    return;
                }
                pause = Math.min(pause * 2, 30_000);
            }
        });
        return () -> {
            running.set(false);
            var lines = open.get();
            if (lines != null) lines.close();
        };
    }

    void threshold(long household, long user, String ingredient, String unit, BigDecimal minimum) throws Exception {
        send("PUT", insights(household) + "/thresholds?userId=" + user,
                Map.of("ingredient", ingredient, "unit", unit, "minimum", minimum));
    }

    String subscribe(long household, long user, boolean google) throws Exception {
        var response = send("PUT", insights(household) + "/calendar?userId=" + user + "&google=" + google, null);
        return base.resolve(response.get("path").asText()).toString();
    }

    void removeThreshold(long household, long user, String ingredient) throws Exception {
        send("DELETE", insights(household) + "/thresholds?userId=" + user + "&ingredient="
                + URLEncoder.encode(ingredient, StandardCharsets.UTF_8), null);
    }

    void unsubscribe(long household, long user) throws Exception {
        send("DELETE", insights(household) + "/calendar?userId=" + user, null);
    }

    JsonNode recipe(long household, long user, String url) throws Exception {
        return read(insights(household) + "/cook-now?userId=" + user + "&url=" + URLEncoder.encode(url, StandardCharsets.UTF_8));
    }

    /** The server answers errors as {"error": "..."}; that text says what to fix. */
    private String serverReason(String body) {
        try {
            JsonNode error = mapper.readTree(body).path("error");
            return error.isTextual() && !error.asText().isBlank() ? error.asText() : null;
        } catch (IOException notJson) {
            return null;
        }
    }

    private static String insights(long household) { return "/api/insights/households/" + household; }

    private JsonNode read(String path) throws IOException, InterruptedException {
        return send("GET", path, null);
    }

    private JsonNode send(String method, String path, Object body) throws IOException, InterruptedException {
        var req = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofMinutes(2))
                .header("Accept", "application/json");
        String signedIn = token;
        if (signedIn != null) req.header("Authorization", "Bearer " + signedIn);
        if (body == null) req.method(method, HttpRequest.BodyPublishers.noBody());
        else req.header("Content-Type", "application/json").method(method,
                HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
        var response = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            String reason = serverReason(response.body());
            if (reason != null) throw new IOException(reason);
            String message = switch (response.statusCode()) {
                case 401 -> "Sign in again: your session has ended";
                case 403 -> "This user is not a member of the household";
                case 400 -> "Check the submitted values";
                case 503 -> "Service unavailable. For direct Google sync, check the member's calendar credentials.";
                default -> "Request failed (" + response.statusCode() + ")";
            };
            throw new IOException(message);
        }
        return response.body().isBlank() ? mapper.nullNode() : mapper.readTree(response.body());
    }
}
