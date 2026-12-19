package com.bakaroo.bingo.backend.feature.notification.service;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import java.util.concurrent.Executor;

/** Uses Application Default Credentials (workload identity or a protected mounted credential file). */
@Configuration
@ConditionalOnProperty(prefix = "app.notifications.fcm", name = "enabled", havingValue = "true")
public class FirebasePushConfiguration {
    @Bean(name = "fcmExecutor")
    Executor fcmExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2); executor.setMaxPoolSize(4); executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("fcm-delivery-"); executor.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());
        executor.initialize(); return executor;
    }

    @Bean
    FirebaseMessaging firebaseMessaging(@Value("${app.notifications.fcm.project-id}") String projectId,
            @Value("${app.notifications.fcm.http-timeout-ms:5000}") int configuredTimeout) throws IOException {
        FirebaseApp app = FirebaseApp.getApps().stream().filter(existing -> existing.getName().equals("sunset-bingo-fcm"))
                .findFirst().orElseGet(() -> {
                    try {
                        int timeout = Math.max(1000, configuredTimeout);
                        FirebaseOptions options = FirebaseOptions.builder()
                                .setCredentials(GoogleCredentials.getApplicationDefault())
                                .setProjectId(projectId)
                                .setConnectTimeout(timeout).setReadTimeout(timeout).setWriteTimeout(timeout).build();
                        return FirebaseApp.initializeApp(options, "sunset-bingo-fcm");
                    } catch (IOException failure) { throw new IllegalStateException("FCM_CREDENTIALS_UNAVAILABLE", failure); }
                });
        return FirebaseMessaging.getInstance(app);
    }
}
