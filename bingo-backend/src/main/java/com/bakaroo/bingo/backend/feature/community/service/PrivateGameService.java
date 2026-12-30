package com.bakaroo.bingo.backend.feature.community.service;

import static com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.*;

import com.bakaroo.bingo.backend.common.exception.*;
import com.bakaroo.bingo.backend.common.idempotency.*;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.*;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.community.repository.CommunityRepository;
import com.bakaroo.bingo.backend.feature.game.dto.*;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;
import com.bakaroo.bingo.backend.feature.game.service.GameSnapshotMapper;
import com.bakaroo.bingo.backend.feature.user.entity.*;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrivateGameService {
  private static final java.util.regex.Pattern PRIVATE_INVITE_CODE =
      java.util.regex.Pattern.compile("(?:[0-9]{6,24}|[A-Za-z2-9]{12,24})");
  private final SecureRandom random = new SecureRandom();
  private final CommunityRepository repo;
  private final BingoRoomRepository rooms;
  private final GameSessionRepository sessions;
  private final BingoGameService games;
  private final GameSnapshotMapper snapshots;
  private final PrivateGamePolicyService payoutPolicy;
  private final EthiopianPhoneNormalizer phoneNormalizer;
  private final UserRepository users;
  private final CommunityClock time;
  private final IdempotencyService idempotency;
  private final RequestHashService hashes;
  private final AuthenticationAttemptThrottleService throttle;
  private final AuditLogService audit;

  public PrivateGameService(
      CommunityRepository repo,
      BingoRoomRepository rooms,
      GameSessionRepository sessions,
      BingoGameService games,
      GameSnapshotMapper snapshots,
      PrivateGamePolicyService payoutPolicy,
      EthiopianPhoneNormalizer phoneNormalizer,
      UserRepository users,
      CommunityClock time,
      IdempotencyService idempotency,
      RequestHashService hashes,
      AuthenticationAttemptThrottleService throttle,
      AuditLogService audit) {
    this.repo = repo;
    this.rooms = rooms;
    this.sessions = sessions;
    this.games = games;
    this.snapshots = snapshots;
    this.payoutPolicy = payoutPolicy;
    this.phoneNormalizer = phoneNormalizer;
    this.users = users;
    this.time = time;
    this.idempotency = idempotency;
    this.hashes = hashes;
    this.throttle = throttle;
    this.audit = audit;
  }

  static User player(BingoUserPrincipal p) {
    if (p == null || !p.isEnabled() || !p.getUser().isPlayerIdentity())
      throw new AccessDeniedException("An active player account is required");
    return p.getUser();
  }

  @Transactional
  public IdempotentResult<PrivateGameCreated> create(
      BingoUserPrincipal principal, CreatePrivateGame request, String key) {
    User actor = player(principal);
    return idempotency.execute(
        actor.getId(),
        key,
        hashes.hash("POST", "/api/v1/private-games", request),
        UUID.randomUUID().toString(),
        201,
        PrivateGameCreated.class,
        () -> {
          repo.lockPlayer(actor.getId());
          if (repo.openPrivateCount(actor.getId()) >= 5)
            throw new ConflictException(
                "PRIVATE_GAME_LIMIT", "You can host up to five unfinished private games");
          Instant now = time.now();
          Instant scheduledStartAt = scheduledStartAt(request, now);
          PrivateGamePolicyResponse policy = payoutPolicy.current();
          validatePayoutFeasibility(request, policy);
          List<Long> invitedPlayerIds = resolveInvitees(actor, request);

          BingoRoom room = new BingoRoom();
          room.setPrivateRoom(true);
          room.setName(request.name().trim());
          room.setDescription("Private Bingo game");
          room.setTicketPrice(request.ticketPrice());
          room.setPrizePercentage(policy.winnerPayoutPercentage());
          room.setCurrency("ETB");
          room.setTimezone("Africa/Addis_Ababa");
          room.setScheduleRule("PRIVATE_HOST_START");
          room.setSessionCapacity(request.sessionCapacity());
          room.setMaxTicketsPerPlayer(request.maxTicketsPerPlayer());
          room.setTicketSalesCloseOnSessionStart(true);
          room.setAllowMultipleWinnersPerPrize(true);
          room.setConfiguredPatternsJson(
              snapshots.writePatterns(List.of(request.winningPattern())));
          BigDecimal placeholderPrize =
              BigDecimal.valueOf(request.sessionCapacity(), 2);
          room.setConfiguredPrizesJson(
              snapshots.writePrizes(
                  List.of(
                      new BingoPrizeConfig(
                          request.winningPattern(),
                          placeholderPrize,
                          PrizeSettlementPath.PLAYER_WALLET,
                          1))));
          room.setActive(true);
          room = rooms.saveAndFlush(room);

          List<BingoPrizeConfigRequest> prizeRequests =
              List.of(
                  new BingoPrizeConfigRequest(
                      request.winningPattern(),
                      placeholderPrize,
                      PrizeSettlementPath.PLAYER_WALLET));
          var session =
              games.createSession(
                  room.getId(),
                  new GameSessionRequest(
                      request.name().trim(),
                      scheduledStartAt,
                      GameSessionState.OPEN,
                      request.ticketPrice(),
                      "ETB",
                      request.sessionCapacity(),
                      request.maxTicketsPerPlayer(),
                      true,
                      true,
                      List.of(request.winningPattern()),
                      prizeRequests,
                      policy.winnerPayoutPercentage()));
          GameSession sessionSnapshot =
              sessions.findByIdForUpdate(session.id()).orElseThrow(PrivateGameService::missing);
          sessionSnapshot.setMinimumPlatformFeeSnapshot(policy.minimumPlatformFee());
          sessionSnapshot.setHostManualStart(
              request.startMode() == PrivateGameStartMode.MANUAL);
          sessions.saveAndFlush(sessionSnapshot);
          String code = code();
          Instant expiry = now.plus(Duration.ofHours(24));
          repo.createPrivate(
              room.getId(),
              session.id(),
              actor.getId(),
              hash(code),
              expiry,
              now,
              request.startMode(),
              request.accessMode());
          if (!invitedPlayerIds.isEmpty()) {
            repo.addInvitedPlayers(room.getId(), invitedPlayerIds, now);
          }
          games.notifyPrivateSessionInvitations(session.id(), invitedPlayerIds);
          audit.record(
              actor,
              "PRIVATE_GAME_CREATED",
              "BINGO_ROOM",
              room.getId(),
              null,
              null,
              Map.of(
                  "accessMode", request.accessMode().name(),
                  "startMode", request.startMode().name(),
                  "ticketPrice", request.ticketPrice(),
                  "sessionCapacity", request.sessionCapacity(),
                  "maxTicketsPerPlayer", request.maxTicketsPerPlayer(),
                  "winningPattern", request.winningPattern().name()));
          return new PrivateGameCreated(view(room.getId(), actor.getId()));
        });
  }

  @Transactional(readOnly = true)
  public List<PrivateGame> mine(BingoUserPrincipal p) {
    Long id = player(p).getId();
    return repo.myRooms(id).stream().map(r -> view(r, id)).toList();
  }

  @Transactional(readOnly = true)
  public PrivateInviteeSearchResponse searchInvitees(
      BingoUserPrincipal p, SearchPrivateInviteesRequest request) {
    User actor = player(p);
    throttle.requireAllowed(
        "private-invite-search:" + actor.getId(),
        30,
        Duration.ofMinutes(10),
        "INVITE_SEARCH_RATE_LIMITED",
        "Too many invite searches; try again later");

    Map<String, String> normalizedPhones = new LinkedHashMap<>();
    List<String> notFound = new ArrayList<>();
    List<String> cannotInvite = new ArrayList<>();
    for (String rawPhone : request.phoneNumbers()) {
      try {
        normalizedPhones.putIfAbsent(phoneNormalizer.normalize(rawPhone), rawPhone.trim());
      } catch (BadRequestException invalidPhone) {
        notFound.add(rawPhone.trim());
      }
    }

    List<PrivateInvitee> found = new ArrayList<>();
    for (Map.Entry<String, String> phone : normalizedPhones.entrySet()) {
      User invitee =
          users
              .findByNormalizedPhoneAndIdentityType(phone.getKey(), UserIdentityType.PLAYER)
              .filter(User::isActive)
              .orElse(null);
      if (invitee == null) {
        notFound.add(phone.getValue());
      } else if (invitee.getId().equals(actor.getId())) {
        cannotInvite.add(phone.getValue());
      } else {
        found.add(
            new PrivateInvitee(
                invitee.getId(), invitee.getDisplayName(), invitee.getNormalizedPhone()));
      }
    }
    return new PrivateInviteeSearchResponse(
        List.copyOf(found), List.copyOf(notFound), List.copyOf(cannotInvite));
  }

  @Transactional(readOnly = true)
  public List<PrivateInviteGroup> inviteGroups(BingoUserPrincipal p) {
    return repo.inviteGroups(player(p).getId());
  }

  @Transactional
  public PrivateInviteGroup createInviteGroup(
      BingoUserPrincipal p, CreatePrivateInviteGroupRequest request) {
    User owner = player(p);
    String name = request.name().trim();
    if (repo.inviteGroupNameExists(owner.getId(), name)) {
      throw new ConflictException(
          "PRIVATE_INVITE_GROUP_NAME_EXISTS", "An invite group with this name already exists");
    }
    LinkedHashSet<Long> uniqueIds = new LinkedHashSet<>(request.playerIds());
    if (uniqueIds.size() != request.playerIds().size()) {
      throw new BadRequestException(
          "DUPLICATE_PRIVATE_INVITE_GROUP_MEMBER",
          "Each player can only be added to the group once");
    }
    if (uniqueIds.contains(owner.getId())) {
      throw new BadRequestException(
          "HOST_CANNOT_BE_INVITEE", "The host is already included in the game");
    }
    for (Long playerId : uniqueIds) {
      users
          .findById(playerId)
          .filter(User::isActive)
          .filter(User::isPlayerIdentity)
          .orElseThrow(
              () ->
                  new BadRequestException(
                      "PRIVATE_GAME_INVITEE_NOT_FOUND",
                      "One or more invited players could not be verified"));
    }
    return repo.createInviteGroup(
        owner.getId(), name, List.copyOf(uniqueIds), time.now());
  }

  @Transactional(readOnly = true)
  public PrivateGameDetails details(Long room, BingoUserPrincipal p) {
    Long id = player(p).getId();
    if (!repo.member(room, id)) throw missing();
    var row = repo.privateGame(room, false).orElseThrow(PrivateGameService::missing);
    List<PrivateGameInviteeStatus> invitees =
        row.hostId().equals(id) ? repo.invitees(room) : List.of();
    return new PrivateGameDetails(
        view(room, id),
        games.getPlayerRoom(room),
        games.getPlayerSession(row.sessionId(), p),
        invitees,
        repo.ticketedPlayers(row.sessionId()),
        repo.playerTicketCount(row.sessionId(), id));
  }

  @Transactional(readOnly = true)
  public PrivateGameInvitationDetails invitationDetails(Long room, BingoUserPrincipal p) {
    User actor = player(p);
    var row = repo.privateGame(room, false).orElseThrow(PrivateGameService::missing);
    if (!repo.pendingInvitation(room, actor.getId())) throw missing();
    var session = sessions.findById(row.sessionId()).orElseThrow(PrivateGameService::missing);
    var roomEntity = session.getRoom();
    String hostName =
        users.findById(row.hostId()).map(User::getDisplayName).orElse("Bingo host");
    return new PrivateGameInvitationDetails(
        view(room, actor.getId()),
        hostName,
        roomEntity.getTicketPrice(),
        roomEntity.getCurrency(),
        roomEntity.getMaxTicketsPerPlayer(),
        snapshots.readPatterns(session.getPatternsSnapshotJson()));
  }

  @Transactional
  public PrivateGame acceptInvitation(Long room, BingoUserPrincipal p) {
    User actor = player(p);
    var row = repo.privateGame(room, true).orElseThrow(PrivateGameService::missing);
    if (!repo.pendingInvitation(room, actor.getId())) throw missing();
    var session =
        sessions.findByIdForUpdate(row.sessionId()).orElseThrow(PrivateGameService::missing);
    if (!session.getRoom().isActive() || session.getState() != GameSessionState.OPEN) {
      throw new ConflictException(
          "PRIVATE_GAME_NOT_OPEN", "This invitation is no longer available");
    }
    if (repo.members(room) >= session.getSessionCapacitySnapshot()) {
      throw new ConflictException("PRIVATE_GAME_FULL", "This private game is full");
    }
    if (repo.updateInvitationStatus(room, actor.getId(), "ACCEPTED", time.now()) != 1) {
      throw new ConflictException(
          "PRIVATE_INVITATION_ALREADY_RESPONDED", "This invitation has already been answered");
    }
    repo.addMember(room, actor.getId(), time.now());
    audit.record(actor, "PRIVATE_GAME_INVITATION_ACCEPTED", "BINGO_ROOM", room, null, null, Map.of());
    return view(room, actor.getId());
  }

  @Transactional
  public void declineInvitation(Long room, BingoUserPrincipal p) {
    User actor = player(p);
    repo.privateGame(room, true).orElseThrow(PrivateGameService::missing);
    if (repo.updateInvitationStatus(room, actor.getId(), "DECLINED", time.now()) != 1) {
      throw missing();
    }
    audit.record(actor, "PRIVATE_GAME_INVITATION_DECLINED", "BINGO_ROOM", room, null, null, Map.of());
  }

  @Transactional(readOnly = true)
  public PrivateGameInvitees invitees(Long room, BingoUserPrincipal p) {
    User actor = player(p);
    var row = repo.privateGame(room, false).orElseThrow(PrivateGameService::missing);
    if (!row.hostId().equals(actor.getId())) throw missing();
    return inviteeSummary(room);
  }

  @Transactional
  public PrivateGameInvitees invitees(
      Long room, BingoUserPrincipal p, InvitePrivateGamePlayersRequest request) {
    User actor = player(p);
    var row = host(room, actor);
    var session =
        sessions.findByIdForUpdate(row.sessionId()).orElseThrow(PrivateGameService::missing);
    if (!session.getRoom().isActive() || session.getState() != GameSessionState.OPEN) {
      throw new ConflictException(
          "PRIVATE_GAME_NOT_OPEN", "Players can only be invited before the game starts");
    }
    LinkedHashSet<Long> requestedIds = new LinkedHashSet<>(request.playerIds());
    if (requestedIds.size() != request.playerIds().size()) {
      throw new BadRequestException(
          "DUPLICATE_PRIVATE_GAME_INVITEE", "Each player can only be invited once");
    }
    if (requestedIds.contains(actor.getId())) {
      throw new BadRequestException(
          "HOST_CANNOT_BE_INVITEE", "The host is already included in the game");
    }
    List<Long> playersToInvite = new ArrayList<>();
    for (Long playerId : requestedIds) {
      User invitee =
          users
              .findById(playerId)
              .filter(User::isActive)
              .filter(User::isPlayerIdentity)
              .orElseThrow(
                  () ->
                      new BadRequestException(
                          "PRIVATE_GAME_INVITEE_NOT_FOUND",
                          "One or more invited players could not be verified"));
      if (!repo.member(room, invitee.getId())
          && !repo.invitationStatus(room, invitee.getId()).filter("INVITED"::equals).isPresent()) {
        playersToInvite.add(invitee.getId());
      }
    }
    if (repo.members(room) + repo.pendingInviteeCount(room) + playersToInvite.size()
        > session.getSessionCapacitySnapshot()) {
      throw new ConflictException(
          "PRIVATE_GAME_CAPACITY_EXCEEDED", "Invitations cannot exceed the game capacity");
    }
    if (!playersToInvite.isEmpty()) {
      repo.addInvitedPlayers(room, playersToInvite, time.now());
      games.notifyPrivateSessionInvitations(row.sessionId(), playersToInvite);
      audit.record(
          actor,
          "PRIVATE_GAME_PLAYERS_INVITED",
          "BINGO_ROOM",
          room,
          null,
          null,
          Map.of("invitedCount", playersToInvite.size()));
    }
    return inviteeSummary(room);
  }

  @Transactional
  public IdempotentResult<PrivateGame> join(
      BingoUserPrincipal p, JoinPrivateGame request, String key) {
    User actor = player(p);
    // Persist throttling before idempotency acquires the actor row lock.
    throttle.requireAllowed(
        "private-invite:" + actor.getId(),
        20,
        Duration.ofMinutes(10),
        "INVITE_RATE_LIMITED",
        "Too many invite attempts; try again later");
    return idempotency.execute(
        actor.getId(),
        key,
        hashes.hash("POST", "/api/v1/private-games/join", request),
        UUID.randomUUID().toString(),
        200,
        PrivateGame.class,
        () -> {
          String submittedCode = request.code();
          String normalizedCode = normalize(submittedCode);
          if (!PRIVATE_INVITE_CODE.matcher(normalizedCode).matches()) {
            throw invalidInviteCode();
          }
          String digest = hash(normalizedCode);
          Long roomId = repo.invitedRoom(digest).orElseThrow(PrivateGameService::invalidInviteCode);
          var row = repo.privateGame(roomId, true).orElseThrow(PrivateGameService::invalidInviteCode);
          // Recheck after locking so rotation and join serialize on the invite row.
          if (!MessageDigest.isEqual(
              digest.getBytes(StandardCharsets.US_ASCII),
              repo.inviteHash(roomId).getBytes(StandardCharsets.US_ASCII))) throw invalidInviteCode();
          if (row.accessMode() == PrivateGameAccessMode.SELECTED_PLAYERS
              && !repo.member(roomId, actor.getId())
              && !repo.invited(roomId, actor.getId())) {
            throw invitationRequired();
          }
          var session =
              sessions.findByIdForUpdate(row.sessionId()).orElseThrow(PrivateGameService::unavailableGame);
          if (!row.expiresAt().isAfter(time.now())) throw inviteExpired();
          if (!session.getRoom().isActive() || session.getState() != GameSessionState.OPEN) {
            throw unavailableGame();
          }
          if (!repo.member(roomId, actor.getId())) {
            if (repo.members(roomId) >= session.getSessionCapacitySnapshot())
              throw new ConflictException("PRIVATE_GAME_FULL", "This private game is full");
            boolean wasInvited = repo.pendingInvitation(roomId, actor.getId());
            if (wasInvited) {
              repo.updateInvitationStatus(roomId, actor.getId(), "ACCEPTED", time.now());
              games.notifyPrivateInvitationAccepted(row.sessionId(), row.hostId(), actor.getId());
            }
            repo.addMember(roomId, actor.getId(), time.now());
            audit.record(actor, "PRIVATE_GAME_JOINED", "BINGO_ROOM", roomId, null, null, Map.of());
          }
          return view(roomId, actor.getId());
        });
  }

  @Transactional
  public Invite rotate(Long room, BingoUserPrincipal p) {
    User actor = player(p);
    var row = host(room, actor);
    var session =
        sessions.findByIdForUpdate(row.sessionId()).orElseThrow(PrivateGameService::missing);
    if (!session.getRoom().isActive() || session.getState() != GameSessionState.OPEN)
      throw new ConflictException(
          "PRIVATE_GAME_NOT_OPEN", "Invites are only available before a game starts");
    String code = code();
    Instant expiry = time.now().plus(Duration.ofHours(24));
    repo.rotate(room, hash(code), expiry);
    audit.record(actor, "PRIVATE_INVITE_ROTATED", "BINGO_ROOM", room, null, null, Map.of());
    return new Invite(code, expiry);
  }

  @Transactional
  public PrivateGame start(Long room, BingoUserPrincipal p) {
    User actor = player(p);
    var row = host(room, actor);
    var session =
        sessions.findByIdForUpdate(row.sessionId()).orElseThrow(PrivateGameService::missing);
    if (session.getState() == GameSessionState.STARTED
        || session.getState() == GameSessionState.DRAWING) return view(room, actor.getId());
    if (!session.getRoom().isActive())
      throw new ConflictException("ROOM_INACTIVE", "This private game is disabled");
    if (repo.ticketedPlayers(row.sessionId()) < 2)
      throw new ConflictException(
          "PRIVATE_GAME_NEEDS_PLAYERS", "At least two members must have tickets before starting");
    games.updateSessionState(
        row.sessionId(), new GameSessionStateUpdateRequest(GameSessionState.STARTED));
    games.notifyPrivateGameStarted(row.sessionId());
    audit.record(
        actor,
        "PRIVATE_GAME_STARTED",
        "BINGO_ROOM",
        room,
        null,
        null,
        Map.of("sessionId", row.sessionId()));
    return view(room, actor.getId());
  }

  @Transactional
  public PrivateGame cancel(Long room, BingoUserPrincipal p) {
    User actor = player(p);
    var row = host(room, actor);
    var session =
        sessions.findByIdForUpdate(row.sessionId()).orElseThrow(PrivateGameService::missing);
    if (session.getState() == GameSessionState.CANCELLED) return view(room, actor.getId());
    if (session.getState() != GameSessionState.OPEN || repo.ticketCount(row.sessionId()) > 0)
      throw new ConflictException(
          "PRIVATE_GAME_CANNOT_CANCEL",
          "Only unstarted games without tickets can be cancelled; contact support for funded"
              + " games");
    games.updateSessionState(
        row.sessionId(), new GameSessionStateUpdateRequest(GameSessionState.CANCELLED));
    games.notifyPrivateGameClosed(row.sessionId(), affectedPlayers(row.roomId(), row.hostId()), "PRIVATE_GAME_CANCELLED");
    audit.record(actor, "PRIVATE_GAME_CANCELLED", "BINGO_ROOM", room, null, null, Map.of());
    return view(room, actor.getId());
  }

  private CommunityRepository.PrivateRow host(Long room, User actor) {
    var row = repo.privateGame(room, true).orElseThrow(PrivateGameService::missing);
    if (!row.hostId().equals(actor.getId()))
      throw new AccessDeniedException("Only the host can manage this private game");
    return row;
  }

  private List<Long> affectedPlayers(Long roomId, Long hostId) {
    LinkedHashSet<Long> players = new LinkedHashSet<>();
    players.add(hostId);
    repo.invitees(roomId).stream()
        .filter(invitee -> "INVITED".equals(invitee.status()) || "ACCEPTED".equals(invitee.status()))
        .map(PrivateGameInviteeStatus::playerId)
        .forEach(players::add);
    return List.copyOf(players);
  }

  private PrivateGame view(Long roomId, Long viewer) {
    var row = repo.privateGame(roomId, false).orElseThrow(PrivateGameService::missing);
    var s = sessions.findById(row.sessionId()).orElseThrow(PrivateGameService::missing);
    return new PrivateGame(
        roomId,
        s.getId(),
        s.getRoom().getName(),
        s.getState().name(),
        row.hostId().equals(viewer),
        s.getRoom().isActive(),
        repo.members(roomId),
        s.getSessionCapacitySnapshot(),
        row.expiresAt(),
        row.startMode(),
        row.accessMode(),
        row.startMode() == PrivateGameStartMode.SCHEDULED
            ? s.getScheduledStartAt()
            : null,
        repo.pendingInvitation(roomId, viewer));
  }

  private PrivateGameInvitees inviteeSummary(Long room) {
    List<PrivateGameInviteeStatus> players = repo.invitees(room);
    return new PrivateGameInvitees(
        players,
        (int) players.stream().filter(player -> player.status().equals("ACCEPTED")).count(),
        (int) players.stream().filter(player -> player.status().equals("INVITED")).count(),
        (int) players.stream().filter(player -> player.status().equals("DECLINED")).count());
  }

  private Instant scheduledStartAt(CreatePrivateGame request, Instant now) {
    if (request.startMode() == PrivateGameStartMode.MANUAL) {
      if (request.scheduledStartAt() != null) {
        throw new BadRequestException(
            "INVALID_PRIVATE_SCHEDULE", "Manual-start games cannot include a scheduled time");
      }
      return now.plus(Duration.ofDays(7));
    }
    Instant scheduled = request.scheduledStartAt();
    if (scheduled == null
        || !scheduled.isAfter(now)
        || scheduled.isAfter(now.plus(Duration.ofDays(7)))) {
      throw new BadRequestException(
          "INVALID_PRIVATE_SCHEDULE", "Choose a start time within the next seven days");
    }
    return scheduled;
  }

  private List<Long> resolveInvitees(User host, CreatePrivateGame request) {
    List<String> supplied = request.invitedPlayerPhoneNumbers();
    if (request.accessMode() == PrivateGameAccessMode.INVITE_CODE) {
      if (supplied != null && !supplied.isEmpty()) {
        throw new BadRequestException(
            "UNEXPECTED_PRIVATE_GAME_INVITEES",
            "Choose selected-player access to add invited players");
      }
      return List.of();
    }
    if (supplied == null || supplied.isEmpty()) {
      throw new BadRequestException(
          "PRIVATE_GAME_INVITEES_REQUIRED", "Select at least one invited player");
    }
    LinkedHashSet<String> phones = new LinkedHashSet<>();
    for (String phone : supplied) {
      phones.add(phoneNormalizer.normalize(phone));
    }
    if (phones.size() != supplied.size()) {
      throw new BadRequestException(
          "DUPLICATE_PRIVATE_GAME_INVITEE", "Each invited player can only be listed once");
    }
    if (phones.size() > request.sessionCapacity() - 1) {
      throw new BadRequestException(
          "TOO_MANY_PRIVATE_GAME_INVITEES",
          "Invited players cannot exceed the game capacity");
    }
    List<Long> ids = new ArrayList<>();
    for (String phone : phones) {
      User player =
          users
              .findByNormalizedPhoneAndIdentityType(phone, UserIdentityType.PLAYER)
              .filter(User::isActive)
              .orElseThrow(
                  () ->
                      new BadRequestException(
                          "PRIVATE_GAME_INVITEE_NOT_FOUND",
                          "One or more invited players could not be verified"));
      if (player.getId().equals(host.getId())) {
        throw new BadRequestException(
            "HOST_CANNOT_BE_INVITEE", "The host is already included in the game");
      }
      ids.add(player.getId());
    }
    return List.copyOf(ids);
  }

  private void validatePayoutFeasibility(
      CreatePrivateGame request, PrivateGamePolicyResponse policy) {
    if (request.ticketPrice().compareTo(policy.minimumTicketPrice()) < 0) {
      throw new BadRequestException(
          "PRIVATE_GAME_TICKET_PRICE_TOO_LOW",
          "Set the ticket price to at least "
              + policy.minimumTicketPrice().toPlainString()
              + " ETB");
    }
  }

  @Transactional(readOnly = true)
  public List<PrivateGame> adminGames() {
    return repo.adminRooms().stream().map(id -> view(id, -1L)).toList();
  }

  @Transactional
  public void disable(Long id, BingoUserPrincipal principal, Moderation request) {
    if (principal == null
    || !principal.getUser().hasStaffPermission(StaffPermission.PLAYER_COMMUNITY_MODERATE))
      throw new AccessDeniedException("Administrator required");
    repo.privateGame(id, true).orElseThrow(PrivateGameService::missing);
    var room = rooms.findById(id).orElseThrow(PrivateGameService::missing);
    room.setActive(false);
    var privateGame = repo.privateGame(id, false).orElseThrow(PrivateGameService::missing);
    games.notifyPrivateGameClosed(privateGame.sessionId(), affectedPlayers(id, privateGame.hostId()), "PRIVATE_GAME_DISABLED");
    audit.record(
        principal.getUser(),
        "PRIVATE_GAME_DISABLED",
        "BINGO_ROOM",
        id,
        request.reason(),
        null,
        Map.of());
  }

  static NotFoundException missing() {
    return new NotFoundException("PRIVATE_GAME_NOT_FOUND", "Private game or invitation not found");
  }

  private static NotFoundException invalidInviteCode() {
    return new NotFoundException("PRIVATE_GAME_INVITE_INVALID", "Invalid private game invitation code");
  }

  private static ConflictException unavailableGame() {
    return new ConflictException(
        "PRIVATE_GAME_UNAVAILABLE", "This private game is no longer available to join");
  }

  private static ConflictException invitationRequired() {
    return new ConflictException(
        "PRIVATE_GAME_INVITATION_REQUIRED", "This private game is limited to invited players");
  }

  private static ConflictException inviteExpired() {
    return new ConflictException("PRIVATE_GAME_INVITE_EXPIRED", "This invitation code has expired");
  }

  static String normalize(String code) {
    return code == null ? "" : code.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
  }

  static String hash(String code) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private String code() {
    for (int attempt = 0; attempt < 10; attempt++) {
      String candidate = Integer.toString(100_000 + random.nextInt(900_000));
      if (repo.invitedRoom(hash(candidate)).isEmpty()) return candidate;
    }
    throw new IllegalStateException("Unable to generate a unique private game invite code");
  }
}
