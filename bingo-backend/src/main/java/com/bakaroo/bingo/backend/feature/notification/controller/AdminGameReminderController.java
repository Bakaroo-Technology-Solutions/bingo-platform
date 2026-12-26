package com.bakaroo.bingo.backend.feature.notification.controller;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.notification.dto.GameReminderSettingsRequest;
import com.bakaroo.bingo.backend.feature.notification.dto.GameReminderRoomOverrideRequest;
import com.bakaroo.bingo.backend.feature.notification.service.GameReminderScheduler;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/game-reminders")
@PreAuthorize("denyAll()")
public class AdminGameReminderController {
    private final GameReminderScheduler scheduler;
    private final AuditLogService audit;
    public AdminGameReminderController(GameReminderScheduler scheduler, AuditLogService audit) { this.scheduler=scheduler; this.audit=audit; }
    @GetMapping @PreAuthorize("hasAuthority('NOTIFICATION_RULE_MANAGE')")
    public GameReminderSettingsRequest get() { return scheduler.getSettings(); }
    @PutMapping @PreAuthorize("hasAuthority('NOTIFICATION_RULE_MANAGE')")
    public GameReminderSettingsRequest update(@Valid @RequestBody GameReminderSettingsRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        var saved=scheduler.updateSettings(request,principal.getUser().getId());
        audit.record(principal.getUser(),"GAME_REMINDER_SETTINGS_CHANGED","GAME_REMINDER_SETTINGS",1L,null,null,
                Map.of("enabled",request.enabled(),"intervals",request.intervals(),"recipientMode",request.recipientMode().name(),
                        "inAppEnabled",request.inAppEnabled(),"pushEnabled",request.pushEnabled()));
        return saved;
    }
    @PutMapping("/rooms/{roomId}") @PreAuthorize("hasAuthority('NOTIFICATION_RULE_MANAGE')")
    public void updateRoom(@PathVariable long roomId,@Valid @RequestBody GameReminderRoomOverrideRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        scheduler.updateRoomOverride(roomId,request,principal.getUser().getId());
        audit.record(principal.getUser(),"GAME_REMINDER_ROOM_OVERRIDE_CHANGED","GAME_ROOM",roomId,null,null,
                Map.of("enabled",request.enabled(),"recipientMode",request.recipientMode()==null?"INHERIT":request.recipientMode().name()));
    }
    @GetMapping("/rooms/{roomId}") @PreAuthorize("hasAuthority('NOTIFICATION_RULE_MANAGE')")
    public GameReminderRoomOverrideRequest.Response getRoom(@PathVariable long roomId) {
        return scheduler.getRoomOverride(roomId);
    }
}
