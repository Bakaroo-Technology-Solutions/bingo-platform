package com.bakaroo.bingo.backend.feature.batch.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class BatchJobsProxyService {

    private static final String BATCH_TOKEN_HEADER = "X-Bingo-Batch-Token";

    private final RestClient restClient;
    private final String serviceToken;

    public BatchJobsProxyService(
            RestClient.Builder restClientBuilder,
            @Value("${app.batch.management.base-url:http://127.0.0.1:8092}") String batchBaseUrl,
            @Value("${app.batch.service-token:}") String serviceToken) {
        this.restClient = restClientBuilder.baseUrl(batchBaseUrl).build();
        this.serviceToken = serviceToken;
    }

    public JsonNode jobs() {
        return get("/internal/management/jobs");
    }

    public JsonNode job(String jobName) {
        return get("/internal/management/jobs/{jobName}", jobName);
    }

    public JsonNode executions(String jobName, int page, int size) {
        String uri = UriComponentsBuilder.fromPath("/internal/management/jobs/{jobName}/executions")
                .queryParam("page", page)
                .queryParam("size", size)
                .buildAndExpand(jobName)
                .toUriString();
        return get(uri);
    }

    public JsonNode execution(String jobName, long executionId) {
        return get("/internal/management/jobs/{jobName}/executions/{executionId}", jobName, executionId);
    }

    public JsonNode previewSchedule(String jobName, JsonNode request) {
        return post("/internal/management/jobs/{jobName}/schedule-preview", jobName, request);
    }

    public JsonNode updateSchedule(String jobName, JsonNode request) {
        return put("/internal/management/jobs/{jobName}/schedule", jobName, request);
    }

    public JsonNode updateEnabled(String jobName, JsonNode request) {
        return put("/internal/management/jobs/{jobName}/enabled", jobName, request);
    }

    public JsonNode startJob(String jobName, JsonNode request) {
        return post("/internal/management/jobs/{jobName}/run", jobName, request);
    }

    public JsonNode restartJob(long executionId, JsonNode request) {
        return post("/internal/management/executions/{executionId}/restart", executionId, request);
    }

    private JsonNode get(String uri, Object... variables) {
        return exchange(() -> restClient.get()
                .uri(uri, variables)
                .header(BATCH_TOKEN_HEADER, requireServiceToken())
                .retrieve()
                .body(JsonNode.class));
    }

    private JsonNode post(String uri, Object pathVariable, JsonNode request) {
        return exchange(() -> restClient.post()
                .uri(uri, pathVariable)
                .header(BATCH_TOKEN_HEADER, requireServiceToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(JsonNode.class));
    }

    private JsonNode put(String uri, Object pathVariable, JsonNode request) {
        return exchange(() -> restClient.put()
                .uri(uri, pathVariable)
                .header(BATCH_TOKEN_HEADER, requireServiceToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(JsonNode.class));
    }

    private JsonNode exchange(java.util.function.Supplier<JsonNode> operation) {
        try {
            JsonNode response = operation.get();
            if (response == null) {
                throw new IllegalStateException("Batch service returned an empty response");
            }
            return response;
        } catch (RestClientException exception) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Batch service is unavailable",
                    exception);
        }
    }

    private String requireServiceToken() {
        if (!StringUtils.hasText(serviceToken)) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Batch management service token is not configured");
        }
        return Objects.requireNonNull(serviceToken);
    }
}
