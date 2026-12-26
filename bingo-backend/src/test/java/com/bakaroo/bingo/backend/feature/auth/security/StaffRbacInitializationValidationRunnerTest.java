package com.bakaroo.bingo.backend.feature.auth.security;

import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;

class StaffRbacInitializationValidationRunnerTest {
    @Test
    void startupValidationUsesDurableBootstrapEvidenceInsteadOfDeploymentEmails() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        StaffRbacMigrationSafetyCallback validator = mock(StaffRbacMigrationSafetyCallback.class);
        when(dataSource.getConnection()).thenReturn(connection);
        var runner = new StaffRbacInitializationValidationRunner(dataSource, validator);

        runner.run(mock(ApplicationArguments.class));

        verify(validator).validateProductionStartup(eq(connection));
        verify(connection).close();
    }
}
