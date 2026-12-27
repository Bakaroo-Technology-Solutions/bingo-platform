package com.bakaroo.bingo.backend.feature.community.dto;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerGameSessionResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerRoomResponse;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class CommunityDtos {
  private CommunityDtos() {}

  public record CreatePrivateGame(
      @NotBlank @Size(max = 80) String name,
      @NotNull @DecimalMin(value = "0.01") @Digits(integer = 17, fraction = 2)
          BigDecimal ticketPrice,
      @Min(2) @Max(50) int sessionCapacity,
      @Min(1) @Max(50) int maxTicketsPerPlayer,
      @NotNull BingoPatternType winningPattern,
      @NotNull PrivateGameStartMode startMode,
      @Future Instant scheduledStartAt,
      @NotNull PrivateGameAccessMode accessMode,
      @Size(max = 49) List<@NotBlank @Size(max = 32) String> invitedPlayerPhoneNumbers) {}

  public record SearchPrivateInviteesRequest(
      @NotEmpty @Size(max = 49) List<@NotBlank @Size(max = 32) String> phoneNumbers) {}

  public record CreatePrivateInviteGroupRequest(
      @NotBlank @Size(max = 80) String name,
      @NotEmpty @Size(max = 49) List<@NotNull Long> playerIds) {}

  public record PrivateInvitee(Long playerId, String displayName, String normalizedPhone) {}

  public record PrivateGameInviteeStatus(
      Long playerId, String displayName, String normalizedPhone, String status, Instant invitedAt) {}

  public record PrivateGameInvitees(
      List<PrivateGameInviteeStatus> players,
      int acceptedCount,
      int pendingCount,
      int declinedCount) {}

  public record PrivateGameInvitationDetails(
      PrivateGame game,
      String hostDisplayName,
      BigDecimal ticketPrice,
      String currency,
      int maxTicketsPerPlayer,
      List<BingoPatternType> winningPatterns) {}

  public record InvitePrivateGamePlayersRequest(
      @NotEmpty @Size(max = 49) List<@NotNull Long> playerIds) {}

  public record PrivateInviteeSearchResponse(
      List<PrivateInvitee> found, List<String> notFound, List<String> cannotInvite) {}

  public record PrivateInviteGroup(Long id, String name, List<PrivateInvitee> members) {}

  public enum PrivateGameStartMode {
    MANUAL,
    SCHEDULED
  }

  public enum PrivateGameAccessMode {
    INVITE_CODE,
    SELECTED_PLAYERS
  }

  public record PrivateGamePolicyDraftRequest(
      @NotNull @DecimalMin(value = "0.01") @DecimalMax(value = "100.00")
          @Digits(integer = 3, fraction = 2) BigDecimal winnerPayoutPercentage,
      @NotNull @DecimalMin(value = "0.00") @Digits(integer = 17, fraction = 2)
          BigDecimal minimumPlatformFee,
      @NotBlank @Size(max = 500) String reason) {}

  public record PrivateGamePolicyTransitionRequest(@Min(0) long version) {}

  public record PrivateGamePolicyResponse(
      BigDecimal winnerPayoutPercentage,
      BigDecimal minimumPlatformFee,
      BigDecimal minimumTicketPrice,
      long version,
      String reason,
      Long changedByUserId,
      Instant changedAt) {}

  public record PrivateGamePolicyItemResponse(
      long id,
      BigDecimal winnerPayoutPercentage,
      BigDecimal minimumPlatformFee,
      String status,
      long version,
      String reason,
      Instant createdAt,
      Instant activatedAt) {}

  public record JoinPrivateGame(
      @NotBlank
          @Pattern(regexp = "(?:[1-9][0-9]{5}|[A-Za-z2-9\\s-]{12,24})")
          String code) {}

  public record PrivateGame(
      Long roomId,
      Long sessionId,
      String name,
      String state,
      boolean host,
      boolean active,
      int memberCount,
      int capacity,
      Instant inviteExpiresAt,
      PrivateGameStartMode startMode,
      PrivateGameAccessMode accessMode,
      Instant scheduledStartAt,
      boolean invitationPending) {}

  public record PrivateGameCreated(PrivateGame game) {}

  public record Invite(String code, Instant expiresAt) {}

  public record PrivateGameDetails(
      PrivateGame game,
      PlayerRoomResponse room,
      PlayerGameSessionResponse session,
      List<PrivateGameInviteeStatus> invitees,
      int ticketedPlayerCount,
      long myTicketCount) {}

  public record Challenge(
      String code,
      String metric,
      int target,
      int progress,
      int points,
      boolean completed,
      boolean claimed,
      int ruleVersion) {}

  public record DailyChallenges(
      LocalDate businessDate,
      String timezone,
      Instant resetsAt,
      int totalPoints,
      List<Challenge> challenges) {}

  public record ChallengeClaimRequest(@NotNull LocalDate businessDate) {}

  public record ChallengeClaim(String code, LocalDate businessDate, int points, boolean claimed) {}

  public enum LeaderboardPeriod {
    DAILY,
    WEEKLY,
    ALL_TIME
  }

  public record LeaderboardProfile(
      @Size(min = 3, max = 24) @Pattern(regexp = "[\\p{L}\\p{N} _-]+") String alias,
      boolean visible) {}

  public record LeaderboardEntry(long rank, String alias, long points, boolean me) {}

  public record Leaderboard(
      LeaderboardPeriod period,
      String timezone,
      LocalDate startsOn,
      LocalDate endsBefore,
      long totalPlayers,
      int page,
      int size,
      List<LeaderboardEntry> entries,
      Long myRank,
      long myPoints,
      LeaderboardProfile profile) {}

  public record Moderation(@NotBlank @Size(max = 300) String reason) {}

  public record CommunitySummary(
      long privateGames,
      long dailyClaims,
      long dailyPoints,
      long visiblePlayers,
      String timezone) {}
}
