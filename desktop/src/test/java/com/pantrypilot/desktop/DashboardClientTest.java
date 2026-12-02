package com.pantrypilot.desktop;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DashboardClientTest {
    @Test
    void dashboardReadsEveryViewForSelectedMemberAndPropagatesDeniedAccess() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var paths = new ArrayList<String>();
        server.createContext("/", exchange -> {
            synchronized (paths) { paths.add(exchange.getRequestURI().getPath()); }
            boolean permitted = exchange.getRequestURI().getQuery().contains("userId=17");
            String path = exchange.getRequestURI().getPath();
            byte[] body = (path.endsWith("analytics") || path.endsWith("settings") ? "{}" : "[]")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(permitted ? 200 : 403, body.length);
            try (var os = exchange.getResponseBody()) { os.write(body); }
        });
        server.start();
        try {
            var api = new DashboardClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
            var data = api.load(8, 17);
            assertTrue(data.analytics().isObject());
            assertTrue(data.shopping().isArray());
            assertTrue(paths.containsAll(List.of("/api/insights/households/8/analytics",
                    "/api/insights/households/8/shopping-list", "/api/core/households/8/expiring",
                    "/api/insights/households/8/history", "/api/insights/households/8/cook-now",
                    "/api/insights/households/8/predictions", "/api/insights/households/8/thresholds",
                    "/api/insights/households/8/settings")));
            assertThrows(java.io.IOException.class, () -> api.load(8, 19));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void theServersReasonIsShownInsteadOfAGenericMessage() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = "{\"error\":\"\\\"xyzzy\\\" is not in the catalog\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, body.length);
            try (var os = exchange.getResponseBody()) { os.write(body); }
        });
        server.start();
        try {
            var api = new DashboardClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
            var failure = assertThrows(java.io.IOException.class,
                    () -> api.threshold(8, 17, "xyzzy", "COUNT", java.math.BigDecimal.ONE));
            assertEquals("\"xyzzy\" is not in the catalog", failure.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void signingInSendsTheTokenOnEveryLaterRequest() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var headers = new ArrayList<String>();
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            synchronized (headers) { headers.add(path + " " + exchange.getRequestHeaders().getFirst("Authorization")); }
            String reply = path.equals("/api/auth/login")
                    ? "{\"token\":\"abc.def.ghi\",\"user\":{\"id\":17,\"displayName\":\"Pat\"}}"
                    : path.endsWith("analytics") || path.endsWith("settings") ? "{}" : "[]";
            byte[] body = reply.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var os = exchange.getResponseBody()) { os.write(body); }
        });
        server.start();
        try {
            var api = new DashboardClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
            var session = api.login("pat@example.org", "correct horse");
            assertEquals(17, session.userId());
            assertEquals("Pat", session.name());
            api.load(8, 17);
            assertEquals("/api/auth/login null", headers.get(0));
            assertTrue(headers.subList(1, headers.size()).stream().allMatch(h -> h.endsWith(" Bearer abc.def.ghi")));
            assertTrue(headers.stream().anyMatch(h -> h.startsWith("/api/insights/households/8/notifications")));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void savingSettingsSendsThemAsJson() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var seen = new ArrayList<String>();
        server.createContext("/", exchange -> {
            seen.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"leadDays\":2}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var os = exchange.getResponseBody()) { os.write(body); }
        });
        server.start();
        try {
            var api = new DashboardClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
            var saved = api.saveSettings(8, 17, Map.of("leadDays", 2));
            assertEquals(2, saved.path("leadDays").asInt());
            assertEquals("PUT /api/insights/households/8/settings?userId=17 {\"leadDays\":2}", seen.get(0));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void theLiveStreamReportsChangesButNotTheGreetingAndReconnects() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var connections = new AtomicInteger();
        server.createContext("/", exchange -> {
            int n = connections.incrementAndGet();
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (var os = exchange.getResponseBody()) {
                String events = n == 1
                        ? "event:changed\ndata:ready\n\nevent:changed\ndata:inventory\n\n:ping\n\nevent:changed\ndata:settings\n\n"
                        : "event:changed\ndata:ready\n\n";
                os.write(events.getBytes(StandardCharsets.UTF_8));
                os.flush();
                if (n > 1) Thread.sleep(5_000);
            } catch (InterruptedException ignored) { }
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        var changes = new AtomicInteger();
        var threeCalls = new CountDownLatch(3);
        AutoCloseable live = null;
        try {
            var api = new DashboardClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
            live = api.live(8, 17, () -> { changes.incrementAndGet(); threeCalls.countDown(); });
            // inventory + settings on the first connection, one catch-up reload after reconnecting
            assertTrue(threeCalls.await(10, TimeUnit.SECONDS));
            assertTrue(connections.get() >= 2);
        } finally {
            if (live != null) live.close();
            server.stop(0);
        }
        assertEquals(3, changes.get());
    }
}
