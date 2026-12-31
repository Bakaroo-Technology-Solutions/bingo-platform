package com.bakaroo.bingo.backend.config;

import java.net.URI;
import java.util.Arrays;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class DevDatabaseSafetyGuard implements BeanFactoryPostProcessor, EnvironmentAware {
    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        if (!environment.matchesProfiles("dev")) {
            return;
        }
        String url = environment.getProperty("spring.datasource.url", "");
        URI target;
        try {
            if (!url.startsWith("jdbc:mysql://")) {
                throw new IllegalArgumentException("Expected a MySQL JDBC URL");
            }
            target = URI.create(url.substring("jdbc:".length()));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("DEV requires the local bingo datasource.", exception);
        }
        var creationOptions = target.getRawQuery() == null ? java.util.List.<String>of()
                : Arrays.stream(target.getRawQuery().split("&"))
                        .filter(part -> part.toLowerCase(java.util.Locale.ROOT).startsWith("createdatabaseifnotexist="))
                        .toList();
        if (!"localhost".equalsIgnoreCase(target.getHost()) || target.getPort() != 3306
                || !"/bingo".equals(target.getPath()) || target.getUserInfo() != null
                || target.getFragment() != null || creationOptions.size() != 1
                || !"createdatabaseifnotexist=false".equalsIgnoreCase(creationOptions.getFirst())
                || !url.equals(environment.getProperty("spring.flyway.url", url))
                || !"bingo".equals(environment.getProperty("spring.flyway.schemas", "bingo"))
                || !"bingo".equals(environment.getProperty("spring.flyway.default-schema", "bingo"))) {
            throw new IllegalStateException("DEV requires localhost:3306/bingo with database creation disabled "
                    + "and the same Flyway datasource and schema.");
        }
    }
}
