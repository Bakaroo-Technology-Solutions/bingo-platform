package com.bakaroo.bingo.backend.feature.community;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.auth.service.*;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.community.service.*;
import com.bakaroo.bingo.backend.feature.game.dto.*;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import com.bakaroo.bingo.backend.feature.game.service.*;
import com.bakaroo.bingo.backend.feature.user.entity.*;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CommunityIntegrationTest extends MySqlIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired UserRepository users;
  @Autowired StaffRoleRepository staffRoleRepository;
  @Autowired BingoGameService games;
  @Autowired PrivateGameService privateGames;
  @Autowired PrivateGamePolicyService privateGamePolicy;
  @Autowired PlayerProgressService progress;
  @Autowired GameAccessService access;
  @Autowired CommunityClock time;
  @Autowired JwtService jwt;
  @Autowired JdbcTemplate jdbc;
  private final List<Long> actors = new ArrayList<>();
  private User host, member, outsider, admin;
  private Long template;

  @BeforeEach
  void setup() {
    host = user(UserRole.PLAYER);
    member = user(UserRole.PLAYER);
    outsider = user(UserRole.PLAYER);
    admin = staffUser(StaffRoleTemplate.SYSTEM_ADMIN);
    template =
        games
            .createRoom(
                new BingoRoomRequest(
                    "Community template " + UUID.randomUUID(),
                    "Approved rules",
                    new BigDecimal("10.00"),
                    "ETB",
                    "Africa/Addis_Ababa",
                    "MANUAL",
                    2,
                    1,
                    true,
                    false,
                    true,
                    List.of(BingoPatternType.LINE),
                    List.of(
                        new BingoPrizeConfigRequest(
                            BingoPatternType.LINE,
                            new BigDecimal("20.00"),
                            PrizeSettlementPath.PLAYER_WALLET)),
                    null))
            .id();
  }

  @AfterEach
  void clearCommunityReferences() {
    // Only remove community rows belonging to this test's actors. Other test fixtures remain
    // untouched.
    for (Long actor : actors) {
      jdbc.update(
          "delete m from private_game_members m join private_games p on p.room_id=m.room_id where"
              + " p.host_id=?",
          actor);
      jdbc.update(
          "delete i from private_game_invited_players i join private_games p on p.room_id=i.room_id"
              + " where p.host_id=?",
          actor);
      jdbc.update(
          "delete gm from private_game_invite_group_members gm join private_game_invite_groups g"
              + " on g.id=gm.group_id where g.owner_id=?",
          actor);
      jdbc.update("delete from private_game_invite_groups where owner_id=?", actor);
      jdbc.update("delete from private_game_invite_group_members where player_id=?", actor);
      jdbc.update("delete from private_game_members where player_id=?", actor);
      jdbc.update("delete from private_games where host_id=?", actor);
      jdbc.update("delete from player_challenge_claims where player_id=?", actor);
      jdbc.update("delete from leaderboard_profiles where player_id=?", actor);
    }
  }

  private User user(UserRole role) {
    return saveUser(
        User.create(
                "2519"
                    + String.format(
                        "%08d", ThreadLocalRandom.current().nextInt(10000000, 99999999)),
                "Test private name",
                "hash",
                AccountStatus.ACTIVE,
                UserIdentityType.PLAYER,
                Set.of(role),
                Instant.now()));
  }

  private User staffUser(StaffRoleTemplate role) {
    User user =
        User.create(
            "2519" + String.format("%08d", ThreadLocalRandom.current().nextInt(10000000, 99999999)),
            "Test private name",
            "hash",
            AccountStatus.ACTIVE,
            UserIdentityType.STAFF,
            Set.of(),
            Instant.now());
    user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(
        role == StaffRoleTemplate.SYSTEM_ADMIN
            ? Set.of("SYSTEM_ADMIN", "GAME_OPERATOR")
            : Set.of(role.name()))));
    return saveUser(user);
  }

  private User saveUser(User user) {
    user = users.save(user);
    actors.add(user.getId());
    return user;
  }

  private String bearer(User user) {
    if (user.isPlayerIdentity()) {
      String sessionId = user.getActivePlayerSessionId();
      if (sessionId == null) {
        sessionId = jwt.newPlayerSessionId();
        user.startPlayerSession(sessionId, jwt.tokenExpiresAt());
        user = users.save(user);
      }
      return "Bearer " + jwt.generateToken(user, sessionId);
    }
    return "Bearer " + jwt.generateToken(user);
  }

  private JsonNode postJson(String url, User user, Object body, int expected) throws Exception {
    return json.readTree(
        mvc.perform(
                post(url)
                    .header("Authorization", bearer(user))
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(body)))
            .andExpect(status().is(expected))
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  private Long createPrivate() {
    return createPrivate(
        new CreatePrivateGame(
            "Friends",
            new BigDecimal("10.00"),
            2,
            1,
            BingoPatternType.LINE,
            PrivateGameStartMode.SCHEDULED,
            time.now().plusSeconds(600),
            PrivateGameAccessMode.INVITE_CODE,
            List.of()));
  }

  private Long createPrivate(CreatePrivateGame request) {
    return privateGames
        .create(
            new BingoUserPrincipal(host),
            request,
            UUID.randomUUID().toString())
        .body()
        .game()
        .roomId();
  }

  @Test
  @Transactional
  void privateGamePolicyMovesFromDraftToActiveToInactiveAndCanReactivate() {
    var principal = new BingoUserPrincipal(admin);
    var current = privateGamePolicy.history(PageRequest.of(0, 100)).getContent().stream()
        .filter(policy -> policy.status().equals("ACTIVE"))
        .findFirst()
        .orElseThrow();
    var draft =
        privateGamePolicy
            .createDraft(
                principal,
                new PrivateGamePolicyDraftRequest(
                    new BigDecimal("72.50"), new BigDecimal("4.25"), "Exercise policy lifecycle"),
                UUID.randomUUID().toString())
            .body();
    assertThat(draft.status()).isEqualTo("DRAFT");
    assertThat(draft.version()).isZero();

    var active =
        privateGamePolicy
            .activate(
                principal,
                draft.id(),
                new PrivateGamePolicyTransitionRequest(draft.version()),
                UUID.randomUUID().toString())
            .body();
    assertThat(active.status()).isEqualTo("ACTIVE");
    assertThat(active.version()).isEqualTo(1);
    assertThat(privateGamePolicy.current().winnerPayoutPercentage())
        .isEqualByComparingTo("72.50");

    var policies = privateGamePolicy.history(PageRequest.of(0, 100)).getContent();
    var retired = policies.stream().filter(policy -> policy.id() == current.id()).findFirst().orElseThrow();
    assertThat(retired.status()).isEqualTo("INACTIVE");
    assertThat(retired.version()).isEqualTo(current.version() + 1);

    var reactivated =
        privateGamePolicy
            .activate(
                principal,
                retired.id(),
                new PrivateGamePolicyTransitionRequest(retired.version()),
                UUID.randomUUID().toString())
            .body();
    assertThat(reactivated.status()).isEqualTo("ACTIVE");
    assertThat(reactivated.version()).isEqualTo(retired.version() + 1);
    assertThat(privateGamePolicy.current().winnerPayoutPercentage())
        .isEqualByComparingTo(retired.winnerPayoutPercentage());
  }

  @Test
  void privateGamesUseHostSettingsInsteadOfPublicRoomTemplate() {
    Long room =
        createPrivate(
            new CreatePrivateGame(
                "Independent",
                new BigDecimal("7.25"),
                3,
                4,
                BingoPatternType.FULL_HOUSE,
                PrivateGameStartMode.MANUAL,
                null,
                PrivateGameAccessMode.INVITE_CODE,
                List.of()));
    Long session = privateSession(room);

    assertThat(
            jdbc.queryForObject(
                "select ticket_price from bingo_rooms where id=?", BigDecimal.class, room))
        .isEqualByComparingTo("7.25");
    assertThat(
            jdbc.queryForObject(
                "select session_capacity from bingo_rooms where id=?", Integer.class, room))
        .isEqualTo(3);
    assertThat(
            jdbc.queryForObject(
                "select max_tickets_per_player from bingo_rooms where id=?",
                Integer.class,
                room))
        .isEqualTo(4);
    assertThat(
            jdbc.queryForObject(
                "select patterns_snapshot_json from bingo_sessions where id=?",
                String.class,
                session))
        .contains("FULL_HOUSE")
        .doesNotContain("LINE\"");
    assertThat(
            jdbc.queryForObject(
                "select prize_percentage_snapshot from bingo_sessions where id=?",
                BigDecimal.class,
                session))
        .isEqualByComparingTo(privateGamePolicy.current().winnerPayoutPercentage());
    assertThat(
            jdbc.queryForObject(
                "select minimum_platform_fee_snapshot from bingo_sessions where id=?",
                BigDecimal.class,
                session))
        .isEqualByComparingTo(privateGamePolicy.current().minimumPlatformFee());
    assertThat(
            jdbc.queryForObject(
                "select host_manual_start from bingo_sessions where id=?",
                Boolean.class,
                session))
        .isTrue();
    assertThat(
            jdbc.queryForObject(
                "select scheduled_start_at from bingo_sessions where id=?",
                Timestamp.class,
                session))
        .isAfter(Timestamp.from(time.now()));
  }

  @Test
  void selectedPlayerAccessRejectsAnUnlistedPlayer() throws Exception {
    Long room =
        createPrivate(
            new CreatePrivateGame(
                "Selected",
                new BigDecimal("10.00"),
                3,
                2,
                BingoPatternType.LINE,
                PrivateGameStartMode.MANUAL,
                null,
                PrivateGameAccessMode.SELECTED_PLAYERS,
                List.of(member.getNormalizedPhone())));
    var code = privateGames.rotate(room, new BingoUserPrincipal(host));

    postJson("/api/v1/private-games/join", host, new JoinPrivateGame(code.code()), 200);
    assertThat(
            postJson(
                    "/api/v1/private-games/join",
                    outsider,
                    new JoinPrivateGame(code.code()),
                    409)
                .path("code")
                .asText())
        .isEqualTo("PRIVATE_GAME_INVITATION_REQUIRED");
    postJson("/api/v1/private-games/join", member, new JoinPrivateGame(code.code()), 200);
  }

  @Test
  void selectedPlayerGamesRequireAtLeastOneInviteeAtCreation() throws Exception {
    JsonNode error =
        postJson(
            "/api/v1/private-games",
            host,
            new CreatePrivateGame(
                "Invite-only",
                new BigDecimal("10.00"),
                3,
                2,
                BingoPatternType.LINE,
                PrivateGameStartMode.MANUAL,
                null,
                PrivateGameAccessMode.SELECTED_PLAYERS,
                List.of()),
            400);

    assertThat(error.path("code").asText()).isEqualTo("PRIVATE_GAME_INVITEES_REQUIRED");
  }

  @Test
  void selectedPlayerInvitationsSupportAcceptanceDeclineAndStayOutOfPublicFeeds()
      throws Exception {
    Long room =
        createPrivate(
            new CreatePrivateGame(
                "Invite-only",
                new BigDecimal("10.00"),
                4,
                2,
                BingoPatternType.LINE,
                PrivateGameStartMode.MANUAL,
                null,
                PrivateGameAccessMode.SELECTED_PLAYERS,
                List.of(member.getNormalizedPhone())));
    Long session = privateSession(room);
    JsonNode invited =
        postJson(
            "/api/v1/private-games/" + room + "/invitees",
            host,
            Map.of("playerIds", List.of(member.getId(), outsider.getId())),
            200);
    assertThat(invited.get("pendingCount").asInt()).isEqualTo(2);

    String memberGames =
        mvc.perform(get("/api/v1/private-games").header("Authorization", bearer(member)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(json.readTree(memberGames).get(0).get("invitationPending").asBoolean()).isTrue();

    mvc.perform(
            get("/api/v1/private-games/" + room + "/invitation")
                .header("Authorization", bearer(member)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.game.roomId").value(room))
        .andExpect(jsonPath("$.hostDisplayName").isNotEmpty())
        .andExpect(jsonPath("$.ticketPrice").value(10.0));

    postJson("/api/v1/private-games/" + room + "/accept", member, Map.of(), 200);
    mvc.perform(
            get("/api/v1/private-games/" + room)
                .header("Authorization", bearer(member)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.game.invitationPending").value(false));

    JsonNode statuses =
        json.readTree(
            mvc.perform(
                    get("/api/v1/private-games/" + room + "/invitees")
                        .header("Authorization", bearer(host)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    assertThat(statuses.get("acceptedCount").asInt()).isEqualTo(1);
    assertThat(statuses.get("pendingCount").asInt()).isEqualTo(1);

    mvc.perform(
            post("/api/v1/private-games/" + room + "/decline")
                .header("Authorization", bearer(outsider)))
        .andExpect(status().isNoContent());
    mvc.perform(
            get("/api/v1/private-games/" + room + "/invitation")
                .header("Authorization", bearer(outsider)))
        .andExpect(status().isNotFound());

    for (String path : List.of("/api/v1/rooms", "/api/v1/sessions", "/api/v1/sessions/active")) {
      String body =
          mvc.perform(get(path).header("Authorization", bearer(outsider)))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsString();
      assertThat(json.readTree(body).findValues("id").stream().map(JsonNode::asLong))
          .doesNotContain(path.equals("/api/v1/rooms") ? room : session);
    }
  }

  @Test
  void selectedPlayerInvitationCapacityIncludesExistingMembersAndPendingInvites()
      throws Exception {
    Long room =
        createPrivate(
            new CreatePrivateGame(
                "Capacity",
                new BigDecimal("10.00"),
                2,
                1,
                BingoPatternType.LINE,
                PrivateGameStartMode.MANUAL,
                null,
                PrivateGameAccessMode.SELECTED_PLAYERS,
                List.of(member.getNormalizedPhone())));
    postJson(
        "/api/v1/private-games/" + room + "/invitees",
        host,
        Map.of("playerIds", List.of(member.getId(), outsider.getId())),
        409);
    mvc.perform(
            post("/api/v1/private-games/" + room + "/invitees")
                .header("Authorization", bearer(outsider))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("playerIds", List.of(member.getId())))))
        .andExpect(status().isForbidden());
  }

  @Test
  void phoneSearchFindsRegisteredPlayersAndInviteGroupsStayOwnerScoped() throws Exception {
    String searchResponse =
        mvc.perform(
                post("/api/v1/private-games/invitees/search")
                    .header("Authorization", bearer(host))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsBytes(
                            Map.of(
                                "phoneNumbers",
                                List.of(
                                    member.getNormalizedPhone(),
                                    host.getNormalizedPhone(),
                                    "not-a-phone")))))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode search = json.readTree(searchResponse);
    assertThat(search.get("found").get(0).get("playerId").asLong()).isEqualTo(member.getId());
    List<String> notFound = new ArrayList<>();
    search.get("notFound").forEach(value -> notFound.add(value.asText()));
    assertThat(notFound).containsExactly("not-a-phone");
    List<String> cannotInvite = new ArrayList<>();
    search.get("cannotInvite").forEach(value -> cannotInvite.add(value.asText()));
    assertThat(cannotInvite).containsExactly(host.getNormalizedPhone());

    JsonNode saved =
        postJson(
            "/api/v1/private-games/invite-groups",
            host,
            Map.of("name", "Family", "playerIds", List.of(member.getId())),
            200);
    assertThat(saved.get("name").asText()).isEqualTo("Family");
    assertThat(saved.get("members").get(0).get("playerId").asLong()).isEqualTo(member.getId());

    String hostGroups =
        mvc.perform(
                get("/api/v1/private-games/invite-groups")
                    .header("Authorization", bearer(host)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String outsiderGroups =
        mvc.perform(
                get("/api/v1/private-games/invite-groups")
                    .header("Authorization", bearer(outsider)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(json.readTree(hostGroups)).hasSize(1);
    assertThat(json.readTree(outsiderGroups)).isEmpty();
  }

  @Test
  void invalidPrivateInviteCodesUseTheSameNonEnumeratingResponse() throws Exception {
    assertThat(postJson("/api/v1/private-games/join", member, new JoinPrivateGame("12345"), 404)
            .path("code").asText())
        .isEqualTo("PRIVATE_GAME_INVITE_INVALID");
    assertThat(postJson("/api/v1/private-games/join", member, new JoinPrivateGame("ABCDEF"), 404)
            .path("code").asText())
        .isEqualTo("PRIVATE_GAME_INVITE_INVALID");
    assertThat(postJson("/api/v1/private-games/join", member, new JoinPrivateGame("424235325"), 404)
            .path("code").asText())
        .isEqualTo("PRIVATE_GAME_INVITE_INVALID");
    assertThat(postJson("/api/v1/private-games/join", member, new JoinPrivateGame("123456"), 404)
            .path("code").asText())
        .isEqualTo("PRIVATE_GAME_INVITE_INVALID");
    assertThat(postJson(
        "/api/v1/private-games/join",
        member,
        new JoinPrivateGame("ABCDEFGH234567"),
        404).path("code").asText())
        .isEqualTo("PRIVATE_GAME_INVITE_INVALID");
  }

  @Test
  void acceptsExistingNumericInviteCodesAfterRemovingVisualSeparators() throws Exception {
    Long room = createPrivate();
    String normalizedCode = "424235325";
    jdbc.update(
        "update private_games set invite_hash=? where room_id=?",
        HexFormat.of()
            .formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest(normalizedCode.getBytes(StandardCharsets.UTF_8))),
        room);

    postJson(
        "/api/v1/private-games/join",
        member,
        new JoinPrivateGame("424-235-325"),
        200);
  }

  private Long privateSession(Long room) {
    return jdbc.queryForObject(
        "select session_id from private_games where room_id=?", Long.class, room);
  }

  private void ticket(Long session, User player) {
    jdbc.update(
        "insert into"
            + " bingo_tickets(session_id,owner_id,public_ticket_code,operation_id,grid_json,purchased_at)"
            + " values(?,?,?,?,?,?)",
        session,
        player.getId(),
        UUID.randomUUID().toString().replace("-", "").substring(0, 20),
        UUID.randomUUID().toString(),
        "[]",
        Timestamp.from(time.now().minusSeconds(300)));
  }

  private Long completedPublic(User player, Long room) {
    var session =
        games.createSession(
            room,
            new GameSessionRequest(
                UUID.randomUUID().toString(),
                time.now().plusSeconds(3600),
                GameSessionState.OPEN,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null));
    ticket(session.id(), player);
    jdbc.update(
        "update bingo_sessions set state='CLOSED',scheduled_start_at=?,started_at=?,ended_at=? where id=?",
        Timestamp.from(time.now().minusSeconds(ThreadLocalRandom.current().nextInt(1000, 10000))),
        Timestamp.from(time.now().minusSeconds(200)),
        Timestamp.from(time.now().minusSeconds(30)),
        session.id());
    return session.id();
  }

  @Test
  void privateInvitesAreHashedRotatableBoundedAndPrivateAcrossAllReadPaths() throws Exception {
    Long room = createPrivate();
    Long session = privateSession(room);
    var first = privateGames.rotate(room, new BingoUserPrincipal(host));
    assertThat(first.code()).matches("[1-9]\\d{5}");
    assertThat(
            jdbc.queryForObject(
                "select invite_hash from private_games where room_id=?", String.class, room))
        .hasSize(64)
        .isNotEqualTo(first.code());
    assertThat(
            jdbc.queryForObject(
                "select response_body from idempotency_records where actor_id=? limit 1",
                String.class,
                host.getId()))
        .doesNotContain(first.code());
    var second = privateGames.rotate(room, new BingoUserPrincipal(host));
    assertThat(second.code()).matches("[1-9]\\d{5}");
    postJson("/api/v1/private-games/join", member, new JoinPrivateGame(first.code()), 404);
    postJson("/api/v1/private-games/join", member, new JoinPrivateGame(second.code()), 200);
    postJson("/api/v1/private-games/join", outsider, new JoinPrivateGame(second.code()), 409);
    for (String path :
        List.of(
            "/api/v1/rooms/" + room,
            "/api/v1/rooms/" + room + "/sessions",
            "/api/v1/sessions/" + session,
            "/api/v1/sessions/" + session + "/draws")) {
      mvc.perform(get(path).header("Authorization", bearer(outsider)))
          .andExpect(status().isNotFound());
      mvc.perform(get(path).header("Authorization", bearer(member))).andExpect(status().isOk());
    }
    assertThatThrownBy(() -> access.requireSessionAccess(session, new BingoUserPrincipal(outsider)))
        .hasMessageContaining("Room not found");
    assertThatCode(() -> access.requireSessionAccess(session, new BingoUserPrincipal(member)))
        .doesNotThrowAnyException();
    mvc.perform(
            post("/api/v1/private-games/" + room + "/invite")
                .header("Authorization", bearer(member)))
        .andExpect(status().isForbidden());
    String rooms =
        mvc.perform(get("/api/v1/rooms").header("Authorization", bearer(host)))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(json.readTree(rooms).findValues("id").stream().map(JsonNode::asLong))
        .doesNotContain(room);
    String sessions =
        mvc.perform(get("/api/v1/sessions").header("Authorization", bearer(host)))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(json.readTree(sessions).findValues("id").stream().map(JsonNode::asLong))
        .doesNotContain(session);
    String activeSessions =
        mvc.perform(get("/api/v1/sessions/active").header("Authorization", bearer(host)))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(json.readTree(activeSessions).findValues("id").stream().map(JsonNode::asLong))
        .doesNotContain(session);
  }

  @Test
  void hostCannotCancelFundedGamesOrStartWithoutTwoTicketedMembers() throws Exception {
    Long room = createPrivate();
    Long session = privateSession(room);
    postJson("/api/v1/private-games/" + room + "/start", host, Map.of(), 409);
    ticket(session, host);
    postJson("/api/v1/private-games/" + room + "/cancel", host, Map.of(), 409);
    assertThatThrownBy(
            () -> games.purchaseTicket(session, new BingoUserPrincipal(outsider), UUID.randomUUID().toString()))
        .hasMessageContaining("Room not found");
    var code = privateGames.rotate(room, new BingoUserPrincipal(host));
    privateGames.join(
        new BingoUserPrincipal(member),
        new JoinPrivateGame(code.code()),
        UUID.randomUUID().toString());
    ticket(session, member);
    // Two ticketed members may start even when their tickets were not cash-backed.
    postJson("/api/v1/private-games/" + room + "/start", host, Map.of(), 200);
    assertThat(
            jdbc.queryForObject(
                "select state from bingo_sessions where id=?", String.class, session))
        .isEqualTo("STARTED");
    assertThat(
            jdbc.queryForObject(
                "select ticket_price_snapshot from bingo_sessions where id=?",
                BigDecimal.class,
                session))
        .isEqualByComparingTo("10.00");
    mvc.perform(
            put("/api/v1/admin/sessions/" + session + "/state")
                .header("Authorization", bearer(host))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"state\":\"CLOSED\",\"version\":0}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void expiredInvitesAndRolesAreRejected() throws Exception {
    Long room = createPrivate();
    var invite = privateGames.rotate(room, new BingoUserPrincipal(host));
    jdbc.update(
        "update private_games set invite_expires_at=? where room_id=?",
        Timestamp.from(time.now().minusSeconds(1)),
        room);
    assertThat(
            postJson(
                    "/api/v1/private-games/join",
                    member,
                    new JoinPrivateGame(invite.code()),
                    409)
                .path("code")
                .asText())
        .isEqualTo("PRIVATE_GAME_INVITE_EXPIRED");
    mvc.perform(get("/api/v1/challenges/daily")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/v1/challenges/daily").header("Authorization", bearer(admin)))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/admin/community/summary").header("Authorization", bearer(host)))
        .andExpect(status().isForbidden());
  }

  @Test
  void challengeProgressExcludesPrivateAndCancelledGamesAndNeverMultipliesTickets() {
    Long room = createPrivate();
    Long privateSession = privateSession(room);
    ticket(privateSession, host);
    jdbc.update(
        "update bingo_sessions set state='CLOSED',started_at=?,ended_at=? where id=?",
        Timestamp.from(time.now().minusSeconds(100)),
        Timestamp.from(time.now().minusSeconds(10)),
        privateSession);
    assertThat(progress.daily(new BingoUserPrincipal(host)).challenges().get(0).progress())
        .isZero();
    Long publicSession = completedPublic(host, template);
    ticket(publicSession, host);
    var daily = progress.daily(new BingoUserPrincipal(host));
    assertThat(daily.challenges().get(0).progress()).isEqualTo(1);
    assertThat(daily.challenges().get(1).progress()).isEqualTo(1);
    jdbc.update("update bingo_sessions set state='CANCELLED' where id=?", publicSession);
    assertThat(progress.daily(new BingoUserPrincipal(host)).challenges().get(0).progress())
        .isZero();
  }

  @Test
  void concurrentChallengeClaimsAwardExactlyOnceWithoutAnyWalletWrites() throws Exception {
    completedPublic(host, template);
    long transactions = jdbc.queryForObject("select count(*) from wallet_transactions", Long.class);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch ready = new CountDownLatch(2), go = new CountDownLatch(1);
    try {
      List<Future<Integer>> results = new ArrayList<>();
      for (int n = 0; n < 2; n++)
        results.add(
            pool.submit(
                () -> {
                  ready.countDown();
                  go.await();
                  return progress
                      .claim(
                          "FINISH_GAME",
                          new ChallengeClaimRequest(time.today()),
                          new BingoUserPrincipal(host),
                          UUID.randomUUID().toString())
                      .body()
                      .points();
                }));
      assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
      go.countDown();
      for (var result : results) assertThat(result.get(20, TimeUnit.SECONDS)).isEqualTo(20);
    } finally {
      pool.shutdownNow();
    }
    assertThat(
            jdbc.queryForObject(
                "select count(*) from player_challenge_claims where player_id=?",
                Long.class,
                host.getId()))
        .isEqualTo(1);
    assertThat(progress.daily(new BingoUserPrincipal(host)).totalPoints()).isEqualTo(20);
    assertThat(jdbc.queryForObject("select count(*) from wallet_transactions", Long.class))
        .isEqualTo(transactions);
  }

  @Test
  void incompleteAndExpiredClaimsCannotAwardPoints() throws Exception {
    postJson(
        "/api/v1/challenges/FINISH_GAME/claim", host, new ChallengeClaimRequest(time.today()), 409);
    postJson(
        "/api/v1/challenges/FINISH_GAME/claim",
        host,
        new ChallengeClaimRequest(time.today().minusDays(1)),
        409);
    assertThat(progress.daily(new BingoUserPrincipal(host)).totalPoints()).isZero();
  }

  @Test
  void communityEndpointsArePresentInTheGeneratedContract() throws Exception {
    String spec =
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode parsed = json.readTree(spec);
    assertThat(parsed.path("paths").has("/api/v1/private-games")).isTrue();
    assertThat(parsed.path("paths").has("/api/v1/challenges/daily")).isTrue();
    assertThat(parsed.path("paths").has("/api/v1/leaderboard")).isTrue();
    if (Boolean.getBoolean("bingo.exportOpenApi")) {
      java.nio.file.Files.writeString(
          java.nio.file.Path.of("openapi.json"),
          json.writerWithDefaultPrettyPrinter().writeValueAsString(parsed) + "\n");
    }
  }

  @Test
  void rankingsAreOptInTieAwareAndDoNotRevealPlayerIdentifiers() {
    for (User actor : List.of(host, member, outsider)) {
      jdbc.update(
          "insert into"
              + " player_challenge_claims(player_id,business_date,challenge_code,rule_version,points,claimed_at)"
              + " values(?,?,?,1,20,?)",
          actor.getId(),
          time.today(),
          "FINISH_GAME",
          Timestamp.from(time.now()));
    }
    String randomSuffix = UUID.randomUUID().toString().substring(0, 6);
    String suffix = randomSuffix.substring(0, 3) + "a" + randomSuffix.substring(3);
    progress.profile(new BingoUserPrincipal(host), new LeaderboardProfile("Alpha-" + suffix, true));
    progress.profile(
        new BingoUserPrincipal(member), new LeaderboardProfile("Beta-" + suffix, true));
    var board = progress.leaderboard(new BingoUserPrincipal(host), LeaderboardPeriod.WEEKLY, 0, 25);
    assertThat(board.entries().stream().filter(e -> e.alias().endsWith(suffix)).toList())
        .hasSize(2);
    assertThat(
            board.entries().stream()
                .filter(e -> e.alias().endsWith(suffix))
                .map(LeaderboardEntry::rank)
                .distinct()
                .count())
        .isEqualTo(1);
    assertThatThrownBy(
            () ->
                progress.profile(
                    new BingoUserPrincipal(outsider),
                    new LeaderboardProfile("Alpha-" + suffix, true)))
        .hasMessageContaining("another public alias");
    progress.profile(
        new BingoUserPrincipal(host), new LeaderboardProfile("Alpha-" + suffix, false));
    assertThat(
            progress
                .leaderboard(new BingoUserPrincipal(host), LeaderboardPeriod.WEEKLY, 0, 25)
                .myRank())
        .isNull();
    assertThat(progress.daily(new BingoUserPrincipal(host)).totalPoints()).isEqualTo(20);
  }
}
