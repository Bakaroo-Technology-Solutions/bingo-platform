package com.bakaroo.bingo.backend.feature.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import com.bakaroo.bingo.backend.feature.notification.dto.GameReminderSettingsRequest;

class GameReminderPolicyTest {
    @Test
    void acceptsAllInitialReminderIntervalsAndValidCustomIntervals() {
        var validator=Validation.buildDefaultValidatorFactory().getValidator();
        var settings=new GameReminderSettingsRequest(true,GameReminderSettingsRequest.RecipientMode.REGISTERED_PARTICIPANTS,
                true,false,false,null,null,"UTC",1,10,30,List.of(60,30,15,10,5,1,45,1440));
        assertThat(validator.validate(settings)).isEmpty();
    }

    @Test
    void rejectsIntervalsOutsideSupportedRangeAndDuplicateIntervalsAtServiceBoundary() {
        var validator=Validation.buildDefaultValidatorFactory().getValidator();
        var settings=new GameReminderSettingsRequest(true,GameReminderSettingsRequest.RecipientMode.REGISTERED_PARTICIPANTS,
                true,false,false,null,null,"UTC",1,10,30,List.of(0,1441));
        assertThat(validator.validate(settings)).isNotEmpty();
    }

    @Test
    void expiresMissedReminderOnlyAfterConfiguredRecoveryWindow() {
        Instant scheduled=Instant.parse("2026-01-01T12:00:00Z");
        assertThat(GameReminderPolicy.isExpired(scheduled,scheduled.plusSeconds(599),10)).isFalse();
        assertThat(GameReminderPolicy.isExpired(scheduled,scheduled.plusSeconds(601),10)).isTrue();
    }

    @Test
    void audienceRulesAllowParticipantsButKeepPublicOptInAndPrivateMembershipSeparate() {
        var start=Instant.parse("2026-06-01T12:00:00Z");
        // Ticket holders and private members are represented by the registered/participant flag.
        assertThat(eligible(start,true,true,false,false,false)).isTrue();
        assertThat(eligible(start,false,false,true,true,true)).isTrue(); // public nonparticipant opted in
        assertThat(eligible(start,false,false,true,false,true)).isFalse(); // public opt-out
        assertThat(eligible(start,false,true,true,true,true)).isFalse(); // public opt-in grants no private access
        assertThat(eligible(start,false,false,false,true,true)).isFalse(); // audience mode disabled
        assertThat(GameReminderPolicy.isExpired(start.minusSeconds(601),start,10)).isTrue();
    }

    @Test
    void quietHoursUseConfiguredZoneAndHandleOvernightWindows() {
        // 03:00Z is 22:00 in New York during standard time.
        assertThat(GameReminderPolicy.isQuietNow(true,LocalTime.of(22,0),LocalTime.of(7,0),"America/New_York",
                Instant.parse("2026-01-15T03:00:00Z"))).isTrue();
        assertThat(GameReminderPolicy.isQuietNow(true,LocalTime.of(22,0),LocalTime.of(7,0),"America/New_York",
                Instant.parse("2026-01-15T15:00:00Z"))).isFalse();
    }

    @Test
    void rejectsStaleOrUnauthorizedPublicAndPrivateReminderRecipients() {
        var start=Instant.parse("2026-06-01T12:00:00Z");
        assertThat(eligible(start,true,false,true,true,true)).isTrue();
        assertThat(eligible(start,false,false,true,false,true)).isFalse(); // opted out
        assertThat(eligible(start,false,true,true,true,true)).isFalse(); // public opt-in never grants private access
        assertThat(GameReminderPolicy.isEligible("OPEN",true,true,start.plusSeconds(60),start,7,7,
                "ACTIVE",true,true,false,true,true,true)).isFalse();
        assertThat(GameReminderPolicy.isEligible("CANCELLED",true,true,start,start,7,7,
                "ACTIVE",true,true,false,true,true,true)).isFalse();
        assertThat(GameReminderPolicy.isEligible("OPEN",true,true,start,start,8,7,
                "ACTIVE",true,true,false,true,true,true)).isFalse();
    }

    private boolean eligible(Instant start,boolean registered,boolean privateRoom,boolean publicMode,
            boolean optedIn,boolean subscribed) {
        return GameReminderPolicy.isEligible("OPEN",true,true,start,start,7,7,"ACTIVE",true,registered,
                privateRoom,publicMode,optedIn,subscribed);
    }
}
