package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayOperationalAlertResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayHealthMonitor {
    private final JdbcTemplate jdbc;
    private final Duration heartbeatTimeout;
    private final Duration extendedOfflineTimeout;
    private final long growingQueueThreshold;
    private final long processingBacklogThreshold;
    private final Duration processingBacklogAge;

    public PaymentGatewayHealthMonitor(JdbcTemplate jdbc,
            @Value("${app.payment-gateway.heartbeat-timeout-seconds:300}") long heartbeatTimeoutSeconds,
            @Value("${app.payment-gateway.extended-offline-timeout-seconds:3600}") long extendedOfflineSeconds,
            @Value("${app.payment-gateway.growing-queue-threshold:100}") long growingQueueThreshold,
            @Value("${app.payment-gateway.processing-backlog-threshold:50}") long processingBacklogThreshold,
            @Value("${app.payment-gateway.processing-backlog-age-seconds:300}") long processingBacklogAgeSeconds) {
        if (heartbeatTimeoutSeconds < 30 || extendedOfflineSeconds < heartbeatTimeoutSeconds
                || growingQueueThreshold < 1 || processingBacklogThreshold < 1 || processingBacklogAgeSeconds < 1) {
            throw new IllegalStateException("Payment gateway health thresholds are invalid");
        }
        this.jdbc = jdbc;
        this.heartbeatTimeout = Duration.ofSeconds(heartbeatTimeoutSeconds);
        this.extendedOfflineTimeout = Duration.ofSeconds(extendedOfflineSeconds);
        this.growingQueueThreshold = growingQueueThreshold;
        this.processingBacklogThreshold = processingBacklogThreshold;
        this.processingBacklogAge = Duration.ofSeconds(processingBacklogAgeSeconds);
    }

    @Transactional
    public int refresh() {
        Instant now = Instant.now();
        Set<String> activeAlerts = new HashSet<>();
        List<DeviceHealth> devices = jdbc.query("""
                select d.id, d.last_heartbeat_at, d.last_successful_event_delivery_at,
                       d.pending_event_count as reported_pending_count,
                       (select count(*) from payment_gateway_matching_outbox o
                        join payment_gateway_events e on e.id=o.payment_event_id
                        where e.gateway_device_id=d.id and o.status in ('PENDING','RETRY')) as pending_count
                from payment_gateway_devices d
                where d.status='ACTIVE'
                order by d.id
                """, (row, index) -> new DeviceHealth(row.getLong("id"),
                row.getTimestamp("last_heartbeat_at") == null ? null
                        : row.getTimestamp("last_heartbeat_at").toInstant(),
                row.getTimestamp("last_successful_event_delivery_at") == null ? null
                        : row.getTimestamp("last_successful_event_delivery_at").toInstant(),
                row.getLong("reported_pending_count"), row.getLong("pending_count")));
        int observed = 0;
        for (DeviceHealth device : devices) {
            Duration offline = device.lastHeartbeat() == null
                    ? null : Duration.between(device.lastHeartbeat(), now);
            if (offline == null || offline.compareTo(heartbeatTimeout) > 0) {
                upsert("HEARTBEAT_MISSING", device.id());
                activeAlerts.add(subject("HEARTBEAT_MISSING", device.id()));
                observed++;
            }
            if (offline == null || offline.compareTo(extendedOfflineTimeout) > 0) {
                upsert("EXTENDED_OFFLINE", device.id());
                activeAlerts.add(subject("EXTENDED_OFFLINE", device.id()));
                observed++;
            }
            if (Math.max(device.reportedPendingCount(), device.pendingCount()) >= growingQueueThreshold) {
                upsert("DEVICE_QUEUE_GROWING", device.id());
                activeAlerts.add(subject("DEVICE_QUEUE_GROWING", device.id()));
                observed++;
            }
            if (device.reportedPendingCount() > 0 && (device.lastSuccessfulDelivery() == null
                    || Duration.between(device.lastSuccessfulDelivery(), now).compareTo(extendedOfflineTimeout) > 0)) {
                upsert("MESSAGE_DELIVERY_STALLED", device.id());
                activeAlerts.add(subject("MESSAGE_DELIVERY_STALLED", device.id()));
                observed++;
            }
        }
        addGlobalAlert("PARSER_FAILURES", "PARSER_FAILURES", """
                select count(*) from payment_gateway_events
                where parsing_status='FAILED' and created_at>=timestampadd(HOUR,-1,utc_timestamp(6))
                """, 1, activeAlerts);
        addGlobalAlert("PROCESSING_BACKLOG", "PROCESSING_BACKLOG", """
                select count(*) from payment_gateway_matching_outbox
                where status in ('PENDING','RETRY') and available_at<=utc_timestamp(6)
                """, processingBacklogThreshold, activeAlerts);
        addGlobalAlert("PROCESSING_BACKLOG", "PROCESSING_BACKLOG_AGE", """
                select count(*) from payment_gateway_matching_outbox
                where status in ('PENDING','RETRY')
                  and available_at<=timestampadd(SECOND, ?, utc_timestamp(6))
                """, 1, activeAlerts, processingBacklogAge.negated().toSeconds());
        addGlobalAlert("MATCHING_FAILURES", "MATCHING_FAILURES", """
                select count(*) from payment_gateway_matching_outbox where status='FAILED'
                """, 1, activeAlerts);
        List<OpenAlert> openAlerts = jdbc.query("""
                select id, alert_type, subject_key
                from payment_gateway_operational_alerts
                where status='OPEN'
                """, (row, index) -> new OpenAlert(row.getLong("id"),
                row.getString("alert_type"), row.getString("subject_key")));
        for (OpenAlert alert : openAlerts) {
            if (!activeAlerts.contains(alert.subjectKey())) {
                jdbc.update("""
                        update payment_gateway_operational_alerts
                        set status='RESOLVED', resolved_at=utc_timestamp(6)
                        where id=? and status='OPEN'
                        """, alert.id());
            }
        }
        return observed;
    }

    @Transactional(readOnly = true)
    public List<PaymentGatewayOperationalAlertResponse> alerts(String status, int requestedLimit) {
        int limit = Math.max(1, Math.min(200, requestedLimit));
        String normalized = "RESOLVED".equalsIgnoreCase(status) ? "RESOLVED" : "OPEN";
        return jdbc.query("""
                select a.id, a.alert_type, d.device_identifier, a.status, a.first_seen_at,
                       a.last_seen_at, a.occurrence_count, a.resolved_at
                from payment_gateway_operational_alerts a
                left join payment_gateway_devices d on d.id=a.gateway_device_id
                where a.status=?
                order by a.last_seen_at desc, a.id desc
                limit ?
                """, (row, index) -> new PaymentGatewayOperationalAlertResponse(
                row.getLong("id"), row.getString("alert_type"), row.getString("device_identifier"),
                row.getString("status"), row.getTimestamp("first_seen_at").toInstant(),
                row.getTimestamp("last_seen_at").toInstant(), row.getLong("occurrence_count"),
                row.getTimestamp("resolved_at") == null ? null : row.getTimestamp("resolved_at").toInstant()),
                normalized, limit);
    }

    private void upsert(String alertType, long deviceId) {
        upsert(alertType, subject(alertType, deviceId), deviceId);
    }

    private void addGlobalAlert(String alertType, String key, String sql, long threshold,
            Set<String> activeAlerts, Object... args) {
        Long count = jdbc.queryForObject(sql, Long.class, args);
        String alertSubject = alertType + ":" + key;
        if (count != null && count >= threshold) {
            upsert(alertType, alertSubject, null);
            activeAlerts.add(alertSubject);
        }
    }

    private void upsert(String alertType, String alertSubject, Long deviceId) {
        jdbc.update("""
                insert into payment_gateway_operational_alerts
                    (alert_type, subject_key, gateway_device_id, status,
                     first_seen_at, last_seen_at, occurrence_count)
                values (?, ?, ?, 'OPEN', utc_timestamp(6), utc_timestamp(6), 1)
                on duplicate key update status='OPEN', last_seen_at=utc_timestamp(6),
                    occurrence_count=occurrence_count + 1, resolved_at=null
                """, alertType, alertSubject, deviceId);
    }

    private static String subject(String alertType, long deviceId) {
        return alertType + ":DEVICE:" + deviceId;
    }

    private record DeviceHealth(long id, Instant lastHeartbeat, Instant lastSuccessfulDelivery,
            long reportedPendingCount, long pendingCount) {
    }

    private record OpenAlert(long id, String type, String subjectKey) {
    }
}
