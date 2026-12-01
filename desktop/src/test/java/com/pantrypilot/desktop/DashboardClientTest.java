package com.pantrypilot.desktop;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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
            byte[] body = (exchange.getRequestURI().getPath().endsWith("analytics") ? "{}" : "[]")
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
                    "/api/insights/households/8/history", "/api/insights/households/8/cook-now")));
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
                    : path.endsWith("analytics") ? "{}" : "[]";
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
}
