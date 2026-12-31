package com.bakaroo.bingo.backend.config;

import java.util.Arrays;
import java.util.Set;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class EnvironmentProfileGuard implements BeanFactoryPostProcessor, EnvironmentAware {
    private static final Set<String> SUPPORTED = Set.of("dev", "qa", "prod");
    private static final Set<String> QA_LANES = Set.of("local-functional", "maven-integration", "performance");
    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        String[] activeProfiles = environment.getActiveProfiles();
        if (activeProfiles.length == 0
                && Arrays.asList(environment.getDefaultProfiles()).contains("prod")) {
            throw new IllegalStateException("The prod profile must be explicitly activated, not selected by default.");
        }
        String[] selectedProfiles = activeProfiles.length == 0 ? environment.getDefaultProfiles() : activeProfiles;
        if (selectedProfiles.length != 1) {
            throw new IllegalStateException("Exactly one backend environment profile must be selected.");
        }
        String selected = selectedProfiles[0];
        if (!SUPPORTED.contains(selected)) {
            throw new IllegalStateException("Unsupported backend environment profile: " + selected);
        }
        if ("qa".equals(selected) && !QA_LANES.contains(environment.getProperty("app.qa.lane", ""))) {
            throw new IllegalStateException("The qa profile requires a supported, guarded app.qa.lane.");
        }
    }
}
