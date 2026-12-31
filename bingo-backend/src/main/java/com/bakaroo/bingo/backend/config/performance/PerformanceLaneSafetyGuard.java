package com.bakaroo.bingo.backend.config.performance;

import com.bakaroo.bingo.backend.config.QaExternalDeliverySafety;
import java.net.URI;
import java.util.Arrays;
import java.util.Locale;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.qa", name = "lane", havingValue = "performance")
public class PerformanceLaneSafetyGuard implements BeanFactoryPostProcessor, EnvironmentAware {
    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        if (!Arrays.equals(environment.getActiveProfiles(), new String[] {"qa"})) {
            throw new IllegalStateException("The performance lane requires the qa profile alone.");
        }
        String catalog = environment.getProperty("app.performance.expected-catalog", "");
        PerformanceDatabaseGuard.validateExpectedCatalog(catalog);
        String url = environment.getProperty("spring.datasource.url", "");
        URI uri;
        try {
            if (!url.startsWith("jdbc:mysql://")) {
                throw new IllegalArgumentException("Expected a MySQL JDBC URL");
            }
            uri = URI.create(url.substring("jdbc:".length()));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("The performance datasource URL is invalid.", exception);
        }
        int port = environment.getProperty("app.performance.expected-mysql-port", Integer.class, 3306);
        boolean unsafeCreationOption = uri.getRawQuery() != null
                && Arrays.stream(uri.getRawQuery().split("&"))
                        .map(option -> option.toLowerCase(Locale.ROOT))
                        .anyMatch(option -> option.startsWith("createdatabaseifnotexist=")
                                && !option.equals("createdatabaseifnotexist=false"));
        if (!"127.0.0.1".equals(uri.getHost()) || uri.getPort() != port
                || !("/" + catalog).equals(uri.getPath()) || uri.getUserInfo() != null
                || uri.getFragment() != null || unsafeCreationOption
                || !"bingo_perf_runner".equals(environment.getProperty("spring.datasource.username"))) {
            throw new IllegalStateException("The performance datasource must use the approved local disposable schema and account.");
        }
        if (environment.getProperty("spring.flyway.enabled", Boolean.class, true)
                || !"never".equals(environment.getProperty("spring.sql.init.mode"))
                || !"validate".equals(environment.getProperty("spring.jpa.hibernate.ddl-auto"))
                || environment.getProperty("app.jobs.enabled", Boolean.class, true)
                || environment.getProperty("spring.task.scheduling.enabled", Boolean.class, true)
                || environment.getProperty("app.qa.bootstrap.enabled", Boolean.class, false)) {
            throw new IllegalStateException("The QA performance lane requires disabled migrations and scheduling, "
                    + "disabled SQL initialization, and Hibernate validation.");
        }
        QaExternalDeliverySafety.validate(environment);
    }
}
