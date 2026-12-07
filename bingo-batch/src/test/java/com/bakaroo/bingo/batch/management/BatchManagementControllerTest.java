package com.bakaroo.bingo.batch.management;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.bakaroo.bingo.batch.api.BatchApiDtos.EnabledStateRequest;
import com.bakaroo.bingo.batch.api.BatchApiDtos.LaunchRequest;
import com.bakaroo.bingo.batch.api.BatchApiDtos.ScheduleUpdateRequest;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BatchManagementControllerTest {

    @Test
    void forwardsManagementEndpointsToService() {
        BatchJobManagementService service = mock(BatchJobManagementService.class);
        BatchManagementController controller = new BatchManagementController(service);
        String jobName = BatchJobDefinition.UNCLAIMED_WIN_REPORT;
        String requestId = UUID.randomUUID().toString();
        var schedule = new ScheduleUpdateRequest(600, "UTC", requestId);

        controller.jobs();
        controller.job(jobName);
        controller.executions(jobName, 2, 10);
        controller.execution(jobName, 5L);
        controller.previewSchedule(jobName, schedule);
        controller.updateSchedule(jobName, schedule);
        controller.updateEnabled(jobName, new EnabledStateRequest(false, requestId));
        controller.run(jobName, new LaunchRequest(requestId));
        controller.restart(5L, new LaunchRequest(requestId));

        verify(service).listJobs();
        verify(service).job(jobName);
        verify(service).executions(jobName, 2, 10);
        verify(service).execution(jobName, 5L);
        verify(service).previewSchedule(jobName, schedule);
        verify(service).updateSchedule(jobName, schedule);
        verify(service).updateEnabled(jobName, false, requestId);
        verify(service).startJob(jobName, requestId);
        verify(service).restartExecution(5L, requestId);
    }
}
