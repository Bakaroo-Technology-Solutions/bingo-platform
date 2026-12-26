package com.bakaroo.bingo.backend.feature.community.repository;

import static com.bakaroo.bingo.backend.feature.community.dto.CommunityDtos.*;

import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class CommunityRepository {
  private final JdbcTemplate jdbc;

  public CommunityRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public void lockPlayer(Long id) {
    jdbc.queryForObject("select id from users where id=? for update", Long.class, id);
  }

  public record PrivateRow(
      Long roomId,
      Long sessionId,
      Long hostId,
      Instant expiresAt,
      PrivateGameStartMode startMode,
      PrivateGameAccessMode accessMode) {}

  private PrivateRow privateRow(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new PrivateRow(
        rs.getLong("room_id"),
        rs.getLong("session_id"),
        rs.getLong("host_id"),
        rs.getTimestamp("invite_expires_at").toInstant(),
        PrivateGameStartMode.valueOf(rs.getString("start_mode")),
        PrivateGameAccessMode.valueOf(rs.getString("access_mode")));
  }

  public Optional<PrivateRow> privateGame(Long roomId, boolean lock) {
    return jdbc
        .query(
            "select * from private_games where room_id=?" + (lock ? " for update" : ""),
            (rs, n) -> privateRow(rs),
            roomId)
        .stream()
        .findFirst();
  }

  public Optional<Long> invitedRoom(String hash) {
    return jdbc
        .query(
            "select room_id from private_games where invite_hash=?", (rs, n) -> rs.getLong(1), hash)
        .stream()
        .findFirst();
  }

  public String inviteHash(Long roomId) {
    return jdbc.queryForObject(
        "select invite_hash from private_games where room_id=?", String.class, roomId);
  }

  public void createPrivate(
      Long room,
      Long session,
      Long host,
      String hash,
      Instant expires,
      Instant now,
      PrivateGameStartMode startMode,
      PrivateGameAccessMode accessMode) {
    jdbc.update(
        "insert into"
            + " private_games(room_id,session_id,host_id,invite_hash,invite_expires_at,created_at,"
            + "start_mode,access_mode)"
            + " values(?,?,?,?,?,?,?,?)",
        room,
        session,
        host,
        hash,
        Timestamp.from(expires),
        Timestamp.from(now),
        startMode.name(),
        accessMode.name());
    addMember(room, host, now);
  }

  public void addInvitedPlayers(Long room, List<Long> players, Instant now) {
    for (Long player : players) {
      jdbc.update(
          "insert into private_game_invited_players(room_id,player_id,invited_at,status)"
              + " values(?,?,?,'INVITED') on duplicate key update status='INVITED',"
              + "invited_at=values(invited_at),responded_at=null",
          room,
          player,
          Timestamp.from(now));
    }
  }

  public Optional<String> invitationStatus(Long room, Long player) {
    return jdbc
        .query(
            "select status from private_game_invited_players where room_id=? and player_id=?",
            (rs, n) -> rs.getString(1),
            room,
            player)
        .stream()
        .findFirst();
  }

  public boolean pendingInvitation(Long room, Long player) {
    return invitationStatus(room, player).filter("INVITED"::equals).isPresent();
  }

  public int updateInvitationStatus(Long room, Long player, String status, Instant now) {
    return jdbc.update(
        "update private_game_invited_players set status=?,responded_at=?"
            + " where room_id=? and player_id=? and status='INVITED'",
        status,
        Timestamp.from(now),
        room,
        player);
  }

  public int pendingInviteeCount(Long room) {
    return jdbc.queryForObject(
        "select count(*) from private_game_invited_players where room_id=? and status='INVITED'",
        Integer.class,
        room);
  }

  public List<PrivateGameInviteeStatus> invitees(Long room) {
    return jdbc.query(
        """
        select u.id,u.display_name,u.normalized_phone,i.status,i.invited_at
        from private_game_invited_players i
        join users u on u.id=i.player_id
        where i.room_id=?
        order by case i.status when 'ACCEPTED' then 0 when 'INVITED' then 1 else 2 end,
          i.invited_at,u.display_name,u.id
        """,
        (rs, n) ->
            new PrivateGameInviteeStatus(
                rs.getLong("id"),
                rs.getString("display_name"),
                rs.getString("normalized_phone"),
                rs.getString("status"),
                rs.getTimestamp("invited_at").toInstant()),
        room);
  }

  public boolean inviteGroupNameExists(Long owner, String name) {
    return jdbc.queryForObject(
            "select count(*) from private_game_invite_groups where owner_id=? and name=?",
            Integer.class,
            owner,
            name)
        > 0;
  }

  public PrivateInviteGroup createInviteGroup(
      Long owner, String name, List<Long> players, Instant now) {
    KeyHolder keyHolder = new GeneratedKeyHolder();
    jdbc.update(
        connection -> {
          var statement =
              connection.prepareStatement(
                  "insert into private_game_invite_groups(owner_id,name,created_at)"
                      + " values(?,?,?)",
                  Statement.RETURN_GENERATED_KEYS);
          statement.setLong(1, owner);
          statement.setString(2, name);
          statement.setTimestamp(3, Timestamp.from(now));
          return statement;
        },
        keyHolder);
    Number generatedKey = keyHolder.getKey();
    if (generatedKey == null) {
      throw new IllegalStateException("Private invite group insert returned no ID");
    }
    long groupId = generatedKey.longValue();
    for (Long player : players) {
      jdbc.update(
          "insert into private_game_invite_group_members(group_id,player_id,added_at)"
              + " values(?,?,?)",
          groupId,
          player,
          Timestamp.from(now));
    }
    return inviteGroup(owner, groupId).orElseThrow();
  }

  public List<PrivateInviteGroup> inviteGroups(Long owner) {
    List<PrivateInviteGroup> groups =
        jdbc.query(
            "select id,name from private_game_invite_groups where owner_id=?"
                + " order by created_at desc,id desc",
            (rs, n) ->
                new PrivateInviteGroup(rs.getLong("id"), rs.getString("name"), new ArrayList<>()),
            owner);
    if (groups.isEmpty()) return groups;
    Map<Long, PrivateInviteGroup> byId = new LinkedHashMap<>();
    for (PrivateInviteGroup group : groups) byId.put(group.id(), group);
    jdbc.query(
        """
        select m.group_id,u.id,u.display_name,u.normalized_phone
        from private_game_invite_group_members m
        join private_game_invite_groups g on g.id=m.group_id
        join users u on u.id=m.player_id
        where g.owner_id=?
        order by m.group_id,m.player_id
        """,
        rs -> {
          PrivateInviteGroup group = byId.get(rs.getLong("group_id"));
          if (group != null) {
            group.members()
                .add(
                    new PrivateInvitee(
                        rs.getLong("id"),
                        rs.getString("display_name"),
                        rs.getString("normalized_phone")));
          }
        },
        owner);
    return groups.stream()
        .map(group -> new PrivateInviteGroup(group.id(), group.name(), List.copyOf(group.members())))
        .toList();
  }

  public Optional<PrivateInviteGroup> inviteGroup(Long owner, Long groupId) {
    return inviteGroups(owner).stream().filter(group -> group.id().equals(groupId)).findFirst();
  }

  public boolean invited(Long room, Long player) {
    return jdbc.queryForObject(
            "select count(*) from private_game_invited_players where room_id=? and player_id=?"
                + " and status in ('INVITED','ACCEPTED')",
            Integer.class,
            room,
            player)
        > 0;
  }

  public boolean member(Long room, Long user) {
    return jdbc.queryForObject(
            "select count(*) from private_game_members where room_id=? and player_id=?",
            Long.class,
            room,
            user)
        > 0;
  }

  public void addMember(Long room, Long user, Instant now) {
    jdbc.update(
        "insert into private_game_members(room_id,player_id,joined_at) values(?,?,?)",
        room,
        user,
        Timestamp.from(now));
  }

  public int members(Long room) {
    return jdbc.queryForObject(
        "select count(*) from private_game_members where room_id=?", Integer.class, room);
  }

  public long openPrivateCount(Long host) {
    return jdbc.queryForObject(
        "select count(*) from private_games p join bingo_sessions s on s.id=p.session_id join"
            + " bingo_rooms r on r.id=p.room_id where p.host_id=? and s.state in"
            + " ('OPEN','DRAFT','STARTED','DRAWING') and r.active=true",
        Long.class,
        host);
  }

  public List<Long> myRooms(Long user) {
    return jdbc.query(
        """
        select room_id from (
          select p.room_id,p.created_at
          from private_games p join private_game_members m on m.room_id=p.room_id
          where m.player_id=?
          union
          select p.room_id,p.created_at
          from private_games p
          join private_game_invited_players i on i.room_id=p.room_id
          join bingo_sessions s on s.id=p.session_id
          where i.player_id=? and i.status='INVITED' and s.state='OPEN'
        ) visible_games
        order by created_at desc limit 100
        """,
        (rs, n) -> rs.getLong(1),
        user,
        user);
  }

  public List<Long> adminRooms() {
    return jdbc.query(
        "select room_id from private_games order by created_at desc limit 100",
        (rs, n) -> rs.getLong(1));
  }

  public void rotate(Long room, String hash, Instant expires) {
    jdbc.update(
        "update private_games set invite_hash=?,invite_expires_at=? where room_id=?",
        hash,
        Timestamp.from(expires),
        room);
  }

  public int ticketedPlayers(Long session) {
    return jdbc.queryForObject(
        "select count(distinct owner_id) from bingo_tickets where session_id=?",
        Integer.class,
        session);
  }

  public long ticketCount(Long session) {
    return jdbc.queryForObject(
        "select count(*) from bingo_tickets where session_id=?", Long.class, session);
  }

  public long playerTicketCount(Long session, Long player) {
    return jdbc.queryForObject(
        "select count(*) from bingo_tickets where session_id=? and owner_id=?",
        Long.class,
        session,
        player);
  }

  public record Progress(int sessions, int rooms, int wins) {}

  public Progress progress(Long player, Instant from, Instant until) {
    Map<String, Object> counts =
        jdbc.queryForMap(
            """
            select count(distinct s.id) as games, count(distinct s.room_id) as rooms
            from bingo_tickets t join bingo_sessions s on s.id=t.session_id
            join bingo_rooms r on r.id=s.room_id
            where t.owner_id=? and r.private_room=false and s.state in ('CLOSED','SETTLED')
              and s.started_at is not null and s.ended_at>=? and s.ended_at<?
            """,
            player,
            Timestamp.from(from),
            Timestamp.from(until));
    int wins =
        jdbc.queryForObject(
            """
            select count(distinct w.session_id) from bingo_win_claims w
            join bingo_sessions s on s.id=w.session_id join bingo_rooms r on r.id=s.room_id
            where w.claimant_id=? and r.private_room=false and w.status='APPROVED'
              and w.server_validation_passed=true and s.state in ('CLOSED','SETTLED')
              and s.ended_at>=? and s.ended_at<?
            """,
            Integer.class,
            player,
            Timestamp.from(from),
            Timestamp.from(until));
    return new Progress(
        ((Number) counts.get("games")).intValue(), ((Number) counts.get("rooms")).intValue(), wins);
  }

  public Map<String, Integer> claimed(Long player, LocalDate day) {
    Map<String, Integer> result = new HashMap<>();
    jdbc.query(
        "select challenge_code,points from player_challenge_claims where player_id=? and"
            + " business_date=?",
        rs -> {
          result.put(rs.getString(1), rs.getInt(2));
        },
        player,
        day);
    return result;
  }

  public void claim(Long player, LocalDate day, String code, int points, Instant now) {
    jdbc.update(
        "insert into"
            + " player_challenge_claims(player_id,business_date,challenge_code,rule_version,points,claimed_at)"
            + " values(?,?,?,1,?,?)",
        player,
        day,
        code,
        points,
        Timestamp.from(now));
  }

  public long totalPoints(Long player) {
    return jdbc.queryForObject(
        "select coalesce(sum(points),0) from player_challenge_claims where player_id=?",
        Long.class,
        player);
  }

  public LeaderboardProfile profile(Long player) {
    return jdbc
        .query(
            "select public_alias,visible from leaderboard_profiles where player_id=?",
            (rs, n) -> new LeaderboardProfile(rs.getString(1), rs.getBoolean(2)),
            player)
        .stream()
        .findFirst()
        .orElse(new LeaderboardProfile(null, false));
  }

  public void saveProfile(Long player, LeaderboardProfile profile, Instant now) {
    if (jdbc.queryForObject(
            "select count(*) from leaderboard_profiles where player_id=?", Integer.class, player)
        > 0) {
      jdbc.update(
          "update leaderboard_profiles set public_alias=?,visible=?,updated_at=? where player_id=?",
          profile.alias(),
          profile.visible(),
          Timestamp.from(now),
          player);
    } else {
      jdbc.update(
          "insert into leaderboard_profiles(player_id,public_alias,visible,updated_at)"
              + " values(?,?,?,?)",
          player,
          profile.alias(),
          profile.visible(),
          Timestamp.from(now));
    }
  }

  // RANK gives shared ranks for equal points; alias/player ID make page ordering deterministic.
  private static final String RANKED =
      """
      with scores as (
        select p.player_id,p.public_alias,sum(c.points) as points
        from leaderboard_profiles p join users u on u.id=p.player_id
        join player_challenge_claims c on c.player_id=p.player_id
        where p.visible=true and u.status='ACTIVE' and c.business_date>=? and c.business_date<?
        group by p.player_id,p.public_alias
      ), ranked as (select *,rank() over(order by points desc) as position from scores)
      """;

  public List<LeaderboardEntry> ranks(
      LocalDate from, LocalDate until, Long player, int page, int size) {
    return jdbc.query(
        RANKED
            + "select * from ranked order by points desc,public_alias asc,player_id asc limit ?"
            + " offset ?",
        (rs, n) ->
            new LeaderboardEntry(
                rs.getLong("position"),
                rs.getString("public_alias"),
                rs.getLong("points"),
                rs.getLong("player_id") == player.longValue()),
        from,
        until,
        size,
        page * size);
  }

  public Long rank(LocalDate from, LocalDate until, Long player) {
    return jdbc
        .query(
            RANKED + "select position from ranked where player_id=?",
            (rs, n) -> rs.getLong(1),
            from,
            until,
            player)
        .stream()
        .findFirst()
        .orElse(null);
  }

  public long rankedCount(LocalDate from, LocalDate until) {
    return jdbc.queryForObject(RANKED + "select count(*) from ranked", Long.class, from, until);
  }

  public long periodPoints(Long player, LocalDate from, LocalDate until) {
    return jdbc.queryForObject(
        "select coalesce(sum(points),0) from player_challenge_claims where player_id=? and"
            + " business_date>=? and business_date<?",
        Long.class,
        player,
        from,
        until);
  }

  public CommunitySummary summary(LocalDate day, String zone) {
    return new CommunitySummary(
        jdbc.queryForObject("select count(*) from private_games", Long.class),
        jdbc.queryForObject(
            "select count(*) from player_challenge_claims where business_date=?", Long.class, day),
        jdbc.queryForObject(
            "select coalesce(sum(points),0) from player_challenge_claims where business_date=?",
            Long.class,
            day),
        jdbc.queryForObject(
            "select count(*) from leaderboard_profiles where visible=true", Long.class),
        zone);
  }
}
