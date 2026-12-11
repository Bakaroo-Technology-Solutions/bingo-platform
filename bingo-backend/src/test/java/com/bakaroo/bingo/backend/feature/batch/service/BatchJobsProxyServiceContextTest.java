package com.bakaroo.bingo.backend.feature.batch.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;

class BatchJobsProxyServiceContextTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(BatchJobsProxyServiceConfiguration.class)
            .withPropertyValues("app.batch.management.base-url=http://127.0.0.1:8092");

    @Test
    void createsProxyWithoutRestClientBuilderBean() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(BatchJobsProxyService.class);
            assertThat(context).doesNotHaveBean(RestClient.Builder.class);
        });
    }

    @Test
    void forwardsAndDecodesBatchPayloads() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/management/jobs", exchange -> {
            if (!"test-token".equals(exchange.getRequestHeaders().getFirst("X-Bingo-Batch-Token"))) {
                exchange.sendResponseHeaders(401, -1);
                exchange.close();
                return;
            }
            byte[] body = "[{\"name\":\"liveDrawSweepJob\"}]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var responseBody = exchange.getResponseBody()) {
                responseBody.write(body);
            }
        });
        server.createContext("/internal/management/jobs/liveDrawSweepJob/schedule-preview", exchange -> {
            String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (!"test-token".equals(exchange.getRequestHeaders().getFirst("X-Bingo-Batch-Token"))
                    || !requestBody.contains("\"intervalSeconds\":60")) {
                exchange.sendResponseHeaders(400, -1);
                exchange.close();
                return;
            }
            byte[] body = "{\"schedule\":\"PT1M\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var responseBody = exchange.getResponseBody()) {
                responseBody.write(body);
            }
        });
        server.start();
        try {
            BatchJobsProxyService proxy = new BatchJobsProxyService(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "test-token");

            List<Map<String, Object>> jobList = proxy.jobs();
            assertThat(jobList).hasSize(1);
            assertThat(jobList.get(0).get("name")).isEqualTo("liveDrawSweepJob");

            Map<String, Object> preview = proxy.previewSchedule(
                    "liveDrawSweepJob",
                    Map.of("intervalSeconds", 60, "timeZone", "UTC", "requestId", "preview-test"));

            assertThat(preview.get("schedule")).isEqualTo("PT1M");
        } finally {
            server.stop(0);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Import(BatchJobsProxyService.class)
    static class BatchJobsProxyServiceConfiguration {
    }
}
