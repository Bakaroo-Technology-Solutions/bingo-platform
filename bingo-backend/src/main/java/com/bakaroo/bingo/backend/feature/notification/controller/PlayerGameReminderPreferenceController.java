package com.bakaroo.bingo.backend.feature.notification.controller;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.notification.service.GameReminderScheduler;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/game-reminders")
@PreAuthorize("hasRole('PLAYER')")
public class PlayerGameReminderPreferenceController {
    private final GameReminderScheduler scheduler;
    public PlayerGameReminderPreferenceController(GameReminderScheduler scheduler) { this.scheduler=scheduler; }
    @GetMapping("/public-opt-in")
    public OptInRequest get(@AuthenticationPrincipal BingoUserPrincipal principal) {
        return new OptInRequest(scheduler.getPublicOptIn(principal.getUser().getId()));
    }
    @PutMapping("/public-opt-in")
    public void update(@Valid @RequestBody OptInRequest request,@AuthenticationPrincipal BingoUserPrincipal principal) {
        scheduler.setPublicOptIn(principal.getUser().getId(),request.enabled());
    }
    @PutMapping("/rooms/{roomId}")
    public void updateRoom(@PathVariable long roomId,@Valid @RequestBody OptInRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        scheduler.setRoomSubscription(principal.getUser().getId(),roomId,request.enabled());
    }
    public record OptInRequest(@NotNull Boolean enabled) { }
}
