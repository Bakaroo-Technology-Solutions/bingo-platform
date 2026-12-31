package com.bakaroo.bingo.backend.config;

import org.springframework.core.env.Environment;

public final class QaExternalDeliverySafety {
    private QaExternalDeliverySafety() {}

    public static void validate(Environment environment) {
        if (environment.getProperty("app.notifications.external-delivery-enabled", Boolean.class, true)
                || environment.getProperty("app.notifications.fcm.enabled", Boolean.class, true)
                || !"smtp".equals(environment.getProperty("app.email.provider"))
                || !"127.0.0.1".equals(environment.getProperty("spring.mail.host"))
                || environment.getProperty("spring.mail.port", Integer.class, 0) != 1025
                || environment.getProperty("spring.mail.properties.mail.smtp.auth", Boolean.class, true)
                || environment.getProperty("spring.mail.properties.mail.smtp.starttls.enable", Boolean.class, true)
                || environment.getProperty("spring.mail.properties.mail.smtp.starttls.required", Boolean.class, true)) {
            throw new IllegalStateException("QA requires disabled external notifications and a local SMTP sink.");
        }
    }
}
