package com.bakaroo.bingo.backend.feature.reporting.registry;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportCategory;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class ReportRegistry {
    private final Map<String, ReportDefinition> definitions;

    public ReportRegistry(ReportingDefinitionsConfiguration configuration) {
        this.definitions = configuration.reportDefinitions().stream().collect(Collectors.toUnmodifiableMap(
                ReportDefinition::id,
                Function.identity(),
                (first, duplicate) -> {
                    throw new IllegalStateException("Duplicate report identifier: " + first.id());
                }));
    }

    public List<ReportDefinition> visibleTo(Authentication authentication) {
        return definitions.values().stream()
                .filter(definition -> isAuthorized(definition, authentication))
                .sorted(Comparator.comparing(ReportDefinition::category).thenComparing(ReportDefinition::name))
                .toList();
    }

    public List<ReportCategory> categoriesVisibleTo(Authentication authentication) {
        return visibleTo(authentication).stream().map(ReportDefinition::category).distinct().toList();
    }

    public ReportDefinition getVisible(String reportId, Authentication authentication) {
        ReportDefinition definition = definitions.get(reportId);
        if (definition == null || !isAuthorized(definition, authentication)) {
            throw new NotFoundException("REPORT_NOT_FOUND", "Report was not found");
        }
        return definition;
    }

    public static boolean isAuthorized(ReportDefinition definition, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        Set<String> authorities = authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .collect(Collectors.toSet());
        return definition.requiredRoles().stream().anyMatch(role ->
                authorities.contains(role.startsWith("ROLE_") ? role : "ROLE_" + role));
    }
}
