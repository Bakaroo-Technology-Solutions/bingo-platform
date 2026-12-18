package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class NotificationTemplateService {
    private static final String[] LANGUAGES = {"en", "am", "ti"};
    private final JdbcTemplate jdbc;
    private final NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();

    public NotificationTemplateService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Map<String, NotificationTemplateRenderer.Rendered> renderAll(String eventType,
            NotificationCategory category, Map<String, ?> variables) {
        var definition = NotificationTemplateCatalog.get(eventType);
        if (definition == null || definition.category() != category) {
            throw new BadRequestException("INVALID_NOTIFICATION_EVENT_TYPE", "Notification event type and category do not match");
        }
        java.util.LinkedHashMap<String, NotificationTemplateRenderer.Rendered> rendered = new java.util.LinkedHashMap<>();
        for (String language : LANGUAGES) {
            var template = find(eventType, language);
            if (template == null && !language.equals("en")) template = find(eventType, "en");
            if (template == null) throw new BadRequestException("NOTIFICATION_TEMPLATE_MISSING", "No active English notification template exists");
            if (!language.equals("en") && !template.locale().equals(language)) {
                // English fallback is rendered with English formatting and retained as an explicit fallback snapshot.
                rendered.put(language, renderer.render(eventType, "en", template.title(), template.body(), template.action(),
                        template.pushTitle(), template.pushBody(), variables));
            } else {
                rendered.put(language, renderer.render(eventType, language, template.title(), template.body(), template.action(),
                        template.pushTitle(), template.pushBody(), variables));
            }
        }
        return Map.copyOf(rendered);
    }

    private TemplateRow find(String eventType, String locale) {
        return jdbc.query("""
                select locale, title_template, body_template, action_label_template, push_title_template, push_body_template
                from notification_templates where event_type = ? and locale = ? and active = true
                order by version desc limit 1
                """, (rs, row) -> new TemplateRow(rs.getString("locale"), rs.getString("title_template"),
                        rs.getString("body_template"), rs.getString("action_label_template"),
                        rs.getString("push_title_template"), rs.getString("push_body_template")), eventType, locale)
                .stream().findFirst().orElse(null);
    }

    private record TemplateRow(String locale, String title, String body, String action, String pushTitle, String pushBody) { }
}
