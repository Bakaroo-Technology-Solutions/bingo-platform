package com.bakaroo.bingo.backend.feature.batch.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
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
    private static final ParameterizedTypeReference<List<Map<String, Object>>> JOBS_RESPONSE_TYPE =
            new ParameterizedTypeReference<>() { };
    private static final ParameterizedTypeReference<Map<String, Object>> OBJECT_RESPONSE_TYPE =
            new ParameterizedTypeReference<>() { };

    private final RestClient restClient;
    private final String serviceToken;

    public BatchJobsProxyService(
            @Value("${app.batch.management.base-url:http://127.0.0.1:8092}") String batchBaseUrl,
            @Value("${app.batch.service-token:}") String serviceToken) {
        this.restClient = RestClient.builder().baseUrl(batchBaseUrl).build();
        this.serviceToken = serviceToken;
    }

    public List<Map<String, Object>> jobs() {
        return get("/internal/management/jobs", JOBS_RESPONSE_TYPE);
    }

    public Map<String, Object> job(String jobName) {
        return get("/internal/management/jobs/{jobName}", OBJECT_RESPONSE_TYPE, jobName);
    }

    public Map<String, Object> executions(String jobName, int page, int size) {
        String uri = UriComponentsBuilder.fromPath("/internal/management/jobs/{jobName}/executions")
                .queryParam("page", page)
                .queryParam("size", size)
                .buildAndExpand(jobName)
                .toUriString();
        return get(uri, OBJECT_RESPONSE_TYPE);
    }

    public Map<String, Object> execution(String jobName, long executionId) {
        return get(
                "/internal/management/jobs/{jobName}/executions/{executionId}",
                OBJECT_RESPONSE_TYPE,
                jobName,
                executionId);
    }

    public Map<String, Object> previewSchedule(String jobName, Map<String, Object> request) {
        return post("/internal/management/jobs/{jobName}/schedule-preview", jobName, request);
    }

    public Map<String, Object> updateSchedule(String jobName, Map<String, Object> request) {
        return put("/internal/management/jobs/{jobName}/schedule", jobName, request);
    }

    public Map<String, Object> updateEnabled(String jobName, Map<String, Object> request) {
        return put("/internal/management/jobs/{jobName}/enabled", jobName, request);
    }

    public Map<String, Object> startJob(String jobName, Map<String, Object> request) {
        return post("/internal/management/jobs/{jobName}/run", jobName, request);
    }

    public Map<String, Object> restartJob(long executionId, Map<String, Object> request) {
        return post("/internal/management/executions/{executionId}/restart", executionId, request);
    }

    private <T> T get(String uri, ParameterizedTypeReference<T> responseType, Object... variables) {
        return exchange(() -> restClient.get()
                .uri(uri, variables)
                .header(BATCH_TOKEN_HEADER, requireServiceToken())
                .retrieve()
                .body(responseType));
    }

    private Map<String, Object> post(String uri, Object pathVariable, Map<String, Object> request) {
        return exchange(() -> restClient.post()
                .uri(uri, pathVariable)
                .header(BATCH_TOKEN_HEADER, requireServiceToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(OBJECT_RESPONSE_TYPE));
    }

    private Map<String, Object> put(String uri, Object pathVariable, Map<String, Object> request) {
        return exchange(() -> restClient.put()
                .uri(uri, pathVariable)
                .header(BATCH_TOKEN_HEADER, requireServiceToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(OBJECT_RESPONSE_TYPE));
    }

    private <T> T exchange(java.util.function.Supplier<T> operation) {
        try {
            T response = operation.get();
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
