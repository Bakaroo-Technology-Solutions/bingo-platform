package com.bakaroo.bingo.backend.config;

import java.util.Arrays;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.qa", name = "lane", havingValue = "maven-integration")
public class MavenIntegrationLaneSafetyGuard implements BeanFactoryPostProcessor, EnvironmentAware {
    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        if (!Arrays.equals(environment.getActiveProfiles(), new String[] {"qa"})) {
            throw new IllegalStateException("The Maven integration lane requires the qa profile alone.");
        }
        String url = environment.getProperty("spring.datasource.url");
        String user = environment.getProperty("spring.datasource.username");
        MavenTestDatabasePolicy.validate(url, user);
        String flywayUrl = environment.getProperty("spring.flyway.url", url);
        String flywayUser = environment.getProperty("spring.flyway.user", user);
        if (!url.equals(flywayUrl) || !user.equals(flywayUser)
                || environment.getProperty("app.jobs.enabled", Boolean.class, true)
                || environment.getProperty("app.qa.bootstrap.enabled", Boolean.class, false)
                || !"validate".equals(environment.getProperty("spring.jpa.hibernate.ddl-auto"))) {
            throw new IllegalStateException("The Maven integration lane requires the same isolated Flyway target, "
                    + "disabled background jobs and QA bootstrap, and Hibernate validation.");
        }
        QaExternalDeliverySafety.validate(environment);
    }
}
