package com.bakaroo.bingo.backend.config;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.qa", name = "lane", havingValue = "local-functional")
public class FunctionalQaLaneSafetyGuard implements BeanFactoryPostProcessor, EnvironmentAware {
    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        if (!Arrays.equals(environment.getActiveProfiles(), new String[] {"qa"})) {
            throw new IllegalStateException("The functional lane requires the qa profile alone.");
        }
        String database = environment.getProperty("app.qa.test-runtime-expected-database", "bingo_qa_test");
        if (!"bingo_qa_test".equals(database)
                && !database.matches("(?:bingo_qa_v22_v40|bingo_qa_maven_v26_v40)_[0-9a-f]{32}")) {
            throw new IllegalStateException("The functional lane requires an approved isolated QA schema.");
        }
        String url = environment.getProperty("spring.datasource.url", "");
        String user = environment.getProperty("spring.datasource.username", "");
        URI uri;
        try {
            if (!url.startsWith("jdbc:mysql://")) {
                throw new IllegalArgumentException("Expected a MySQL JDBC URL");
            }
            uri = URI.create(url.substring("jdbc:".length()));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("The functional QA datasource URL is invalid.", exception);
        }
        List<String> creationOptions = uri.getRawQuery() == null ? List.of()
                : Arrays.stream(uri.getRawQuery().split("&"))
                        .filter(part -> part.toLowerCase(java.util.Locale.ROOT).startsWith("createdatabaseifnotexist="))
                        .toList();
        if (!"127.0.0.1".equals(uri.getHost()) || uri.getPort() != 3306
                || !("/" + database).equals(uri.getPath()) || uri.getUserInfo() != null
                || uri.getFragment() != null || creationOptions.size() != 1
                || !"createdatabaseifnotexist=false".equalsIgnoreCase(creationOptions.getFirst())
                || user.isBlank() || "root".equalsIgnoreCase(user)
                || !url.equals(environment.getProperty("spring.flyway.url", url))
                || !user.equals(environment.getProperty("spring.flyway.user", user))
                || !database.equals(environment.getProperty("spring.flyway.schemas"))
                || !database.equals(environment.getProperty("spring.flyway.default-schema"))
                || !"classpath:db/migration/common,classpath:db/migration/test,classpath:db/migration/history-release"
                        .equals(environment.getProperty("spring.flyway.locations"))) {
            throw new IllegalStateException("The functional QA datasource and Flyway must target the same approved "
                    + "local schema with database creation disabled.");
        }
        if (!environment.getProperty("spring.flyway.enabled", Boolean.class, false)
                || environment.getProperty("spring.flyway.create-schemas", Boolean.class, true)
                || !environment.getProperty("spring.flyway.clean-disabled", Boolean.class, false)
                || !environment.getProperty("spring.flyway.validate-on-migrate", Boolean.class, false)
                || !"validate".equals(environment.getProperty("spring.jpa.hibernate.ddl-auto"))
                || environment.getProperty("app.qa.bootstrap.enabled", Boolean.class, false)
                || environment.getProperty("app.wallet.deposit-simulation-enabled", Boolean.class, true)
                || environment.getProperty("app.wallet.adjustment-simulation-enabled", Boolean.class, true)
                || environment.getProperty("app.qa.synthetic-financial-tests-enabled", Boolean.class, true)) {
            throw new IllegalStateException("The functional QA lane requires safe migration, financial, "
                    + "bootstrap and external delivery settings.");
        }
        QaExternalDeliverySafety.validate(environment);
    }
}
