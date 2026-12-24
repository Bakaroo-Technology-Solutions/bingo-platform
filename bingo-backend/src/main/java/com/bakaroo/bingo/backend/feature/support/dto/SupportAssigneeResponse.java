package com.bakaroo.bingo.backend.feature.support.dto;

import java.util.Set;

public record SupportAssigneeResponse(Long userId, String displayName, Set<String> staffRoles) {
}
