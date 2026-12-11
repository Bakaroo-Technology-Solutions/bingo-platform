package com.bakaroo.bingo.batch.jobs;

import com.bakaroo.bingo.batch.api.BatchApiDtos.LiveDrawSweepResult;
import com.bakaroo.bingo.batch.api.BatchApiDtos.UnclaimedWinReportResult;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Component
public class BackendGameOperationsClient {

    private final RestClient restClient;
    private final String serviceToken;

    public BackendGameOperationsClient(
            @Value("${app.batch.backend.base-url}") String backendBaseUrl,
            @Value("${app.batch.backend.service-token:}") String serviceToken) {
        this.restClient = RestClient.builder().baseUrl(backendBaseUrl).build();
        this.serviceToken = serviceToken;
    }

    public LiveDrawSweepResult runLiveDrawSweep(Instant executionAt) {
        requireServiceToken();
        LiveDrawSweepResult result = restClient.post()
                .uri("/internal/batch/game/live-draw-sweep")
                .header("X-Bingo-Batch-Token", serviceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LiveDrawSweepRequest(executionAt))
                .retrieve()
                .body(LiveDrawSweepResult.class);
        if (result == null) {
            throw new IllegalStateException("Backend returned no live draw sweep result");
        }
        return result;
    }

    public UnclaimedWinReportResult runUnclaimedWinReport() {
        requireServiceToken();
        UnclaimedWinReportResult result = restClient.post()
                .uri("/internal/batch/game/unclaimed-win-report")
                .header("X-Bingo-Batch-Token", serviceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new UnclaimedWinReportRequest())
                .retrieve()
                .body(UnclaimedWinReportResult.class);
        if (result == null) {
            throw new IllegalStateException("Backend returned no unclaimed win report result");
        }
        return result;
    }

    private void requireServiceToken() {
        if (!StringUtils.hasText(serviceToken)) {
            throw new IllegalStateException("BINGO_BATCH_BACKEND_TOKEN is required to call backend operations");
        }
    }

    private record LiveDrawSweepRequest(Instant executionAt) {
    }

    private record UnclaimedWinReportRequest() {
    }
}
