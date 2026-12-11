package com.bakaroo.bingo.batch.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class BackendGameOperationsClientTest {

    @Test
    void postsLiveDrawSweepWithServiceTokenAndStableExecutionTime() throws Exception {
        var path = new AtomicReference<String>();
        var token = new AtomicReference<String>();
        var requestBody = new AtomicReference<String>();
        var server = server(
                "{\"sessionsStarted\":2,\"drawsAdvanced\":5}",
                path,
                token,
                requestBody);
        try {
            var client = new BackendGameOperationsClient(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "batch-token");

            var result = client.runLiveDrawSweep(Instant.parse("2026-01-01T00:00:00Z"));

            assertEquals(2, result.sessionsStarted());
            assertEquals(5, result.drawsAdvanced());
            assertEquals("/internal/batch/game/live-draw-sweep", path.get());
            assertEquals("batch-token", token.get());
            org.junit.jupiter.api.Assertions.assertTrue(requestBody.get().contains("2026-01-01T00:00:00Z"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void postsUnclaimedWinReportAndRejectsEmptyResponsesOrMissingTokens() throws Exception {
        var path = new AtomicReference<String>();
        var token = new AtomicReference<String>();
        var body = new AtomicReference<String>();
        var server = server("{\"overdueWins\":3,\"stuckSessions\":1}", path, token, body);
        try {
            var client = new BackendGameOperationsClient(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "batch-token");

            var result = client.runUnclaimedWinReport();

            assertEquals(3, result.overdueWins());
            assertEquals(1, result.stuckSessions());
            assertEquals("/internal/batch/game/unclaimed-win-report", path.get());
            assertEquals("batch-token", token.get());
            assertEquals("{}", body.get());

            var emptyServer = server("", new AtomicReference<>(), new AtomicReference<>(), new AtomicReference<>());
            try {
                var emptyClient = new BackendGameOperationsClient(
                        "http://127.0.0.1:" + emptyServer.getAddress().getPort(),
                        "batch-token");
                assertThrows(IllegalStateException.class, emptyClient::runUnclaimedWinReport);
            } finally {
                emptyServer.stop(0);
            }
        } finally {
            server.stop(0);
        }

        var noTokenClient = new BackendGameOperationsClient("http://127.0.0.1:1", " ");
        assertThrows(IllegalStateException.class, noTokenClient::runUnclaimedWinReport);
        assertThrows(
                IllegalStateException.class,
                () -> noTokenClient.runLiveDrawSweep(Instant.parse("2026-01-01T00:00:00Z")));
    }

    private static HttpServer server(
            String response,
            AtomicReference<String> path,
            AtomicReference<String> token,
            AtomicReference<String> requestBody)
            throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            token.set(exchange.getRequestHeaders().getFirst("X-Bingo-Batch-Token"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        return server;
    }
}
