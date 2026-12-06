package com.bakaroo.bingo.backend.feature.batch.service;

import static org.assertj.core.api.Assertions.assertThat;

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

    @Configuration(proxyBeanMethods = false)
    @Import(BatchJobsProxyService.class)
    static class BatchJobsProxyServiceConfiguration {
    }
}
