package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import com.bakaroo.bingo.backend.feature.notification.dto.GameReminderSettingsRequest;
import com.bakaroo.bingo.backend.feature.notification.dto.GameReminderRoomOverrideRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

/** Durable reminder materializer and sender. It runs on the notification pool, isolated from game drawing. */
@Service
public class GameReminderScheduler {
    public static final String HEALTH_KEY = "game-reminder-dispatch";
    private static final int BATCH = 200;
    private static final int RECIPIENT_BATCH = 500;
    private static final int RECIPIENT_PAGE_BUDGET = 10;
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z");
    private final JdbcTemplate jdbc;
    private final NotificationEventService events;
    private final ScheduledProcessHealthRegistry health;

    public GameReminderScheduler(JdbcTemplate jdbc, NotificationEventService events, ScheduledProcessHealthRegistry health) {
        this.jdbc = jdbc;
        this.events = events;
        this.health = health;
    }

    @Transactional
    public void materialize() {
        var settings = settings();
        if (!settings.enabled()) return;
        Instant now = Instant.now();
        Instant horizon = now.plusSeconds(settings.rangeDays() * 86400L);
        jdbc.update("delete from game_reminder_audience_cursors where complete=1 and scheduled_start_at<? order by updated_at limit 500",
                Timestamp.from(now.minusSeconds(90L*86400L)));
        var sessions = jdbc.query("""
                select s.id, s.version, s.scheduled_start_at, s.session_name, s.room_id, r.name room_name,
                       r.private_room, r.active room_active,r.timezone room_timezone,
                       coalesce(o.enabled, 1) room_enabled,
                       coalesce(o.recipient_mode, ?) recipient_mode
                from bingo_sessions s join bingo_rooms r on r.id=s.room_id
                left join game_reminder_room_overrides o on o.room_id=r.id
                where s.id>? and s.state='OPEN' and r.active=1 and coalesce(o.enabled,1)=1
                  and s.scheduled_start_at > ? and s.scheduled_start_at <= ?
                order by s.id limit ?
                """, (rs, n) -> new Session(rs.getLong("id"), rs.getLong("version"), rs.getTimestamp("scheduled_start_at").toInstant(),
                rs.getString("session_name"), rs.getLong("room_id"), rs.getString("room_name"), rs.getBoolean("private_room"),
                rs.getBoolean("room_active"), rs.getString("recipient_mode"),rs.getString("room_timezone")), settings.mode(),settings.cursor(),Timestamp.from(now), Timestamp.from(horizon), BATCH);
        int[] pageBudget={RECIPIENT_PAGE_BUDGET};
        long resumeCursor = settings.cursor();
        boolean partialSession = false;
        for (Session session : sessions) {
            List<Integer> intervals = jdbc.query("select minutes_before from game_reminder_intervals where enabled=1 order by minutes_before",
                    (rs, n) -> rs.getInt(1));
            for (int minutes : intervals) {
                Instant reminderAt = session.startsAt().minusSeconds(minutes * 60L);
                if (GameReminderPolicy.isExpired(reminderAt,now,settings.expirationMinutes())) continue;
                materializeRecipientPage(session,minutes,reminderAt,"REGISTERED",pageBudget);
                if(!session.privateRoom() && "REGISTERED_AND_OPTED_IN_PUBLIC".equals(session.recipientMode()))
                    materializeRecipientPage(session,minutes,reminderAt,"PUBLIC",pageBudget);
                if(pageBudget[0]==0) { partialSession=true; resumeCursor=session.id()-1; break; }
            }
            if(pageBudget[0]==0) { partialSession=true; resumeCursor=session.id()-1; break; }
            resumeCursor=session.id();
        }
        long nextCursor=partialSession?resumeCursor:(sessions.size()<BATCH?0:resumeCursor);
        jdbc.update("update game_reminder_settings set materialize_cursor_session_id=? where id=1",nextCursor);
    }

    /** Enqueues a newly registered player after the ticket purchase commits, without joining financial work. */
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void scheduleParticipant(long sessionId,long userId) {
        Settings config=settings();
        if(!config.enabled()) return;
        Instant now=Instant.now();
        Instant horizon=now.plusSeconds(config.rangeDays()*86400L);
        var sessions=jdbc.query("""
                select s.version,s.scheduled_start_at from bingo_sessions s join bingo_rooms r on r.id=s.room_id
                left join game_reminder_room_overrides o on o.room_id=r.id
                where s.id=? and s.state='OPEN' and r.active=1 and coalesce(o.enabled,1)=1
                    and s.scheduled_start_at>? and s.scheduled_start_at<=?
                    and exists(select 1 from users u join user_roles ur on ur.user_id=u.id
                        where u.id=? and u.status='ACTIVE' and ur.role='PLAYER')
                """,(rs,n)->new Object[]{rs.getLong(1),rs.getTimestamp(2).toInstant()},sessionId,Timestamp.from(now),Timestamp.from(horizon),userId);
        if(sessions.isEmpty()) return;
        long version=(long)sessions.getFirst()[0];
        Instant startsAt=(Instant)sessions.getFirst()[1];
        for(Integer minutes:jdbc.query("select minutes_before from game_reminder_intervals where enabled=1",(rs,n)->rs.getInt(1))) {
            Instant reminderAt=startsAt.minusSeconds(minutes*60L);
            if(GameReminderPolicy.isExpired(reminderAt,now,config.expirationMinutes())) continue;
            jdbc.update("""
                    insert ignore into game_notification_schedules(game_session_id,user_id,reminder_offset_seconds,scheduled_at,
                        status,created_at,scheduled_start_at_snapshot,session_version,notification_type,next_attempt_at,updated_at)
                    values (?,?,?,?,'PENDING',?,?,?,'GAME_UPCOMING_REMINDER',?,?)
                    """,sessionId,userId,minutes*60,Timestamp.from(reminderAt),Timestamp.from(now),Timestamp.from(startsAt),
                    version,Timestamp.from(reminderAt),Timestamp.from(now));
        }
    }

    private void materializeRecipientPage(Session s,int minutes,Instant reminderAt,String audience,int[] pageBudget) {
        if(pageBudget[0]<=0) return;
        Timestamp now=Timestamp.from(Instant.now());
        int offset=minutes*60;
        jdbc.update("""
                insert ignore into game_reminder_audience_cursors(game_session_id,session_version,scheduled_start_at,
                    reminder_offset_seconds,audience,last_user_id,complete,updated_at) values (?,?,?,?,?,0,0,?)
                """,s.id(),s.version(),Timestamp.from(s.startsAt()),offset,audience,now);
        var cursors=jdbc.query("""
                select last_user_id,complete from game_reminder_audience_cursors
                where game_session_id=? and session_version=? and scheduled_start_at=? and reminder_offset_seconds=? and audience=?
                for update
                """,(rs,n)->new long[]{rs.getLong(1),rs.getBoolean(2)?1:0},s.id(),s.version(),Timestamp.from(s.startsAt()),offset,audience);
        if(cursors.isEmpty() || cursors.getFirst()[1]==1) return;
        long afterUserId=cursors.getFirst()[0];
        String query="REGISTERED".equals(audience)?"""
                select u.id from users u join user_roles ur on ur.user_id=u.id and ur.role='PLAYER'
                where u.status='ACTIVE' and u.id>? and (
                    exists(select 1 from bingo_tickets t where t.session_id=? and t.owner_id=u.id)
                    or exists(select 1 from private_game_members gm join bingo_sessions ps on ps.room_id=gm.room_id
                        where ps.id=? and gm.player_id=u.id))
                order by u.id limit ?
                """:"""
                select distinct p.user_id from player_game_reminder_preferences p
                join users u on u.id=p.user_id and u.status='ACTIVE'
                join user_roles ur on ur.user_id=u.id and ur.role='PLAYER'
                left join player_game_room_subscriptions sub on sub.user_id=p.user_id and sub.room_id=?
                where p.enabled=1 and (sub.enabled=1 or not exists
                    (select 1 from player_game_room_subscriptions anysub where anysub.user_id=p.user_id))
                  and p.user_id>? and not exists (select 1 from bingo_tickets t where t.session_id=? and t.owner_id=p.user_id)
                order by p.user_id limit ?
                """;
        List<Long> args="REGISTERED".equals(audience)
                ?jdbc.query(query,(rs,n)->rs.getLong(1),afterUserId,s.id(),s.id(),RECIPIENT_BATCH)
                :jdbc.query(query,(rs,n)->rs.getLong(1),s.roomId(),afterUserId,s.id(),RECIPIENT_BATCH);
        if(args.isEmpty()) {
            jdbc.update("update game_reminder_audience_cursors set complete=1,updated_at=? where game_session_id=? and session_version=? "
                    + "and scheduled_start_at=? and reminder_offset_seconds=? and audience=?",now,s.id(),s.version(),Timestamp.from(s.startsAt()),offset,audience);
            return;
        }
        List<Object[]> inserts=args.stream().map(userId->new Object[]{s.id(),userId,offset,Timestamp.from(reminderAt),now,
                Timestamp.from(s.startsAt()),s.version(),Timestamp.from(reminderAt),now}).toList();
        jdbc.batchUpdate("""
                insert ignore into game_notification_schedules(game_session_id,user_id,reminder_offset_seconds,scheduled_at,
                    status,created_at,scheduled_start_at_snapshot,session_version,notification_type,next_attempt_at,updated_at)
                values (?,?,?,?,'PENDING',?,?,?,'GAME_UPCOMING_REMINDER',?,?)
                """,inserts);
        long last=args.getLast();
        jdbc.update("update game_reminder_audience_cursors set last_user_id=?,updated_at=? where game_session_id=? and session_version=? "
                + "and scheduled_start_at=? and reminder_offset_seconds=? and audience=?",last,now,s.id(),s.version(),Timestamp.from(s.startsAt()),offset,audience);
        pageBudget[0]--;
    }

    @Transactional
    public int dispatchDue() {
        Instant now = Instant.now();
        Settings config = settings();
        if (!config.enabled()) return 0;
        jdbc.update("""
                update game_notification_schedules set status='EXPIRED', updated_at=?
                where status='PENDING' and date_add(scheduled_at, interval ? minute) < ?
                """, Timestamp.from(now), config.expirationMinutes(), Timestamp.from(now));
        jdbc.update("update game_notification_schedules set status='FAILED',lease_owner=null,lease_until=null,updated_at=? "
                + "where status='PROCESSING' and lease_until<? and attempt_count>=3",Timestamp.from(now),Timestamp.from(now));
        String owner = UUID.randomUUID().toString();
        jdbc.update("""
                update game_notification_schedules set status='PROCESSING', lease_owner=?, lease_until=?,
                    attempt_count=attempt_count+1, updated_at=?
                where ((status='PENDING' and next_attempt_at<=?) or (status='PROCESSING' and lease_until<?))
                  and scheduled_at<=? and attempt_count<3
                order by scheduled_at,id limit ?
                """, owner, Timestamp.from(now.plusSeconds(60)), Timestamp.from(now), Timestamp.from(now),
                Timestamp.from(now), Timestamp.from(now), BATCH);
        var rows = jdbc.query("""
                select n.id,n.game_session_id,n.user_id,n.reminder_offset_seconds,n.scheduled_start_at_snapshot,
                       n.attempt_count,n.session_version,s.version current_version,s.session_name,s.state,s.scheduled_start_at,r.name room_name,r.active room_active,r.timezone room_timezone,
                       r.private_room,coalesce(o.enabled,1) room_enabled,
                       (exists(select 1 from bingo_tickets t where t.session_id=s.id and t.owner_id=n.user_id)
                        or exists(select 1 from private_game_members gm where gm.room_id=s.room_id and gm.player_id=n.user_id)) registered,
                       exists(select 1 from game_reminder_intervals i where i.enabled=1
                           and i.minutes_before*60=n.reminder_offset_seconds) interval_enabled,
                       coalesce(p.enabled,0) public_opt_in,u.status user_status,
                       coalesce(o.recipient_mode,?) room_recipient_mode,
                       (exists(select 1 from player_game_room_subscriptions sub where sub.user_id=n.user_id and sub.room_id=s.room_id and sub.enabled=1)
                        or not exists(select 1 from player_game_room_subscriptions anysub where anysub.user_id=n.user_id)) room_subscribed,
                       exists(select 1 from user_roles ur where ur.user_id=u.id and ur.role='PLAYER') is_player
                from game_notification_schedules n join bingo_sessions s on s.id=n.game_session_id
                join bingo_rooms r on r.id=s.room_id join users u on u.id=n.user_id
                left join game_reminder_room_overrides o on o.room_id=r.id
                left join player_game_reminder_preferences p on p.user_id=u.id
                where n.status='PROCESSING' and n.lease_owner=? order by n.id
                """, (rs, i) -> new Due(rs.getLong("id"),rs.getLong("game_session_id"),rs.getLong("user_id"),rs.getInt("reminder_offset_seconds"),
                rs.getTimestamp("scheduled_start_at_snapshot").toInstant(),rs.getLong("session_version"),rs.getLong("current_version"),
                rs.getInt("attempt_count"),rs.getString("session_name"),rs.getString("state"),
                rs.getTimestamp("scheduled_start_at").toInstant(),rs.getString("room_name"),rs.getBoolean("room_active"),rs.getString("room_timezone"),rs.getBoolean("private_room"),
                rs.getBoolean("room_enabled"),rs.getBoolean("registered"),rs.getBoolean("interval_enabled"),rs.getBoolean("public_opt_in"),rs.getString("user_status"),
                rs.getBoolean("is_player"),rs.getString("room_recipient_mode"),rs.getBoolean("room_subscribed")), config.mode(), owner);
        java.util.Set<Long> frequencyLimitedUsers = java.util.Set.of();
        if (config.frequencyHours()>0 && !rows.isEmpty()) {
            List<Long> userIds=rows.stream().map(Due::userId).distinct().toList();
            Timestamp lockNow=Timestamp.from(now);
            jdbc.batchUpdate("insert ignore into game_reminder_player_locks(user_id,updated_at) values (?,?)",
                    userIds.stream().map(userId->new Object[]{userId,lockNow}).toList());
            String userParams=java.util.stream.IntStream.range(0,userIds.size()).mapToObj(i->"?")
                    .collect(java.util.stream.Collectors.joining(","));
            List<Object> lockArgs=new java.util.ArrayList<>(userIds);
            jdbc.query("select user_id from game_reminder_player_locks where user_id in ("+userParams+") order by user_id for update",
                    (rs,n)->rs.getLong(1),lockArgs.toArray());
            String frequencySql=("""
                    select distinct nr.user_id from notification_recipients nr join notifications no on no.id=nr.notification_id
                    join notification_events ne on ne.id=no.event_id
                    where nr.user_id in (%s) and no.category='GAME' and no.created_at>=?
                        and ne.event_type='GAME_UPCOMING_REMINDER'
                    """).formatted(userParams);
            List<Object> frequencyArgs=new java.util.ArrayList<>(userIds);
            frequencyArgs.add(Timestamp.from(now.minusSeconds(config.frequencyHours()*3600L)));
            frequencyLimitedUsers=java.util.Set.copyOf(jdbc.query(frequencySql,(rs,n)->rs.getLong(1),frequencyArgs.toArray()));
        }
        int processed=0;
        for (Due d : rows) {
            boolean allowed = GameReminderPolicy.isEligible(d.state(),d.roomActive(),d.roomEnabled(),d.startsAt(),d.snapshot(),
                    d.currentVersion(),d.sessionVersion(),d.userStatus(),d.player(),d.registered(),d.privateRoom(),
                    "REGISTERED_AND_OPTED_IN_PUBLIC".equals(d.recipientMode()),d.publicOptIn(),d.roomSubscribed());
            allowed = allowed && d.intervalEnabled();
            if (!allowed || GameReminderPolicy.isQuietNow(config.quietEnabled(),config.quietStart(),config.quietEnd(),config.timezone(),now)) {
                finish(d.id(), "SKIPPED", null);
                processed++;
                continue;
            }
            if (config.frequencyHours()>0 && frequencyLimitedUsers.contains(d.userId())) {
                finish(d.id(), "SKIPPED", "FREQUENCY_LIMIT"); processed++; continue;
            }
            String eventKey = "game-reminder:"+d.sessionId()+":"+d.sessionVersion()+":"+d.snapshot().toEpochMilli()+":"+d.offset()+":"+d.userId();
            try {
                long notificationId=events.enqueueTemplatedIsolated(new TemplatedNotificationEventRequest(eventKey,"GAME_UPCOMING_REMINDER",NotificationCategory.GAME,
                        NotificationPriority.NORMAL,List.of(d.userId()),"/games/"+d.sessionId(),d.startsAt(),Map.of(
                        "gameName",d.sessionName(),"roomName",d.roomName(),"scheduledStartTime",DISPLAY_TIME.withZone(ZoneId.of(d.roomTimezone())).format(d.startsAt()),
                        "minutesRemaining",Integer.toString(d.offset()/60))));
                jdbc.update("update notifications set group_key=? where id=?","game-reminder:"+d.sessionId(),notificationId);
                finish(d.id(),"SENT",null);
            } catch (RuntimeException failure) {
                jdbc.update("update game_notification_schedules set status=?,last_error_code='REMINDER_ENQUEUE_FAILED',next_attempt_at=?,"
                        + "lease_owner=null,lease_until=null,updated_at=? where id=?",d.attempts()>=3?"FAILED":"PENDING",
                        Timestamp.from(Instant.now().plusSeconds(Math.min(300,15L << Math.min(4,d.attempts()-1)))),Timestamp.from(Instant.now()),d.id());
            }
            processed++;
        }
        return processed;
    }

    private void finish(long id,String status,String error) {
        jdbc.update("update game_notification_schedules set status=?,last_error_code=?,lease_owner=null,lease_until=null,updated_at=? where id=?",
                status,error,Timestamp.from(Instant.now()),id);
    }

    @Transactional(readOnly=true)
    public GameReminderSettingsRequest getSettings() {
        Settings s=settings();
        var intervals=jdbc.query("select minutes_before from game_reminder_intervals where enabled=1 order by minutes_before",(rs,n)->rs.getInt(1));
        return new GameReminderSettingsRequest(s.enabled(),GameReminderSettingsRequest.RecipientMode.valueOf(s.mode()),s.inApp(),s.push(),
                s.quietEnabled(),s.quietStart(),s.quietEnd(),s.timezone(),s.frequencyHours(),s.expirationMinutes(),s.rangeDays(),intervals);
    }

    @Transactional
    public GameReminderSettingsRequest updateSettings(GameReminderSettingsRequest request,long adminId) {
        if (request.intervals().stream().distinct().count()!=request.intervals().size()) throw new BadRequestException("INVALID_REMINDER_INTERVALS","Reminder intervals must be unique");
        if (request.quietHoursEnabled() && (request.quietStart()==null || request.quietEnd()==null)) throw new BadRequestException("INVALID_QUIET_HOURS","Quiet hours require start and end times");
        try { ZoneId.of(request.quietTimezone()==null?"UTC":request.quietTimezone()); } catch (Exception e) { throw new BadRequestException("INVALID_REMINDER_TIMEZONE","Reminder timezone is invalid"); }
        var now=Timestamp.from(Instant.now());
        jdbc.update("""
                update game_reminder_settings set enabled=?,recipient_mode=?,in_app_enabled=?,push_enabled=?,quiet_hours_enabled=?,
                    quiet_start=?,quiet_end=?,quiet_timezone=?,frequency_limit_hours=?,expiration_minutes=?,scheduling_range_days=?,
                    updated_at=?,updated_by_user_id=? where id=1
                """,request.enabled(),request.recipientMode().name(),request.inAppEnabled(),request.pushEnabled(),request.quietHoursEnabled(),
                request.quietStart(),request.quietEnd(),request.quietTimezone()==null?"UTC":request.quietTimezone(),request.frequencyLimitHours(),
                request.expirationMinutes(),request.schedulingRangeDays(),now,adminId);
        jdbc.update("delete from game_reminder_intervals");
        for(int interval:request.intervals()) jdbc.update("insert into game_reminder_intervals(minutes_before,enabled,updated_at) values (?,1,?)",interval,now);
        jdbc.update("""
                update game_notification_schedules n set n.status='SKIPPED',n.updated_at=?
                where n.status='PENDING' and not exists (select 1 from game_reminder_intervals i
                    where i.enabled=1 and i.minutes_before*60=n.reminder_offset_seconds)
                """,now);
        jdbc.update("update notification_event_channel_defaults set enabled=? where event_type='GAME_UPCOMING_REMINDER' and channel='PUSH'",
                request.pushEnabled());
        jdbc.update("update notification_event_channel_defaults set enabled=? where event_type='GAME_UPCOMING_REMINDER' and channel='IN_APP'",
                request.inAppEnabled());
        return getSettings();
    }

    @Transactional
    public void setPublicOptIn(long userId, boolean enabled) {
        jdbc.update("""
                insert into player_game_reminder_preferences(user_id,enabled,updated_at) values (?,?,?)
                on duplicate key update enabled=values(enabled),updated_at=values(updated_at)
                """,userId,enabled,Timestamp.from(Instant.now()));
        if(enabled) resetPublicCursors();
    }

    @Transactional(readOnly=true)
    public boolean getPublicOptIn(long userId) {
        var values=jdbc.query("select enabled from player_game_reminder_preferences where user_id=?",
                (rs,n)->rs.getBoolean(1),userId);
        return !values.isEmpty() && values.getFirst();
    }

    @Transactional
    public void setRoomSubscription(long userId,long roomId,boolean enabled) {
        Integer publicRoom=jdbc.query("select private_room from bingo_rooms where id=?",rs->rs.next()?rs.getInt(1):null,roomId);
        if(publicRoom==null || publicRoom!=0) throw new BadRequestException("INVALID_GAME_ROOM","Only existing public rooms can be subscribed to");
        jdbc.update("""
                insert into player_game_room_subscriptions(user_id,room_id,enabled,updated_at) values (?,?,?,?)
                on duplicate key update enabled=values(enabled),updated_at=values(updated_at)
                """,userId,roomId,enabled,Timestamp.from(Instant.now()));
        if(enabled) resetPublicCursors();
    }

    private void resetPublicCursors() {
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
                update game_reminder_audience_cursors c join bingo_sessions s on s.id=c.game_session_id
                set c.last_user_id=0,c.complete=0,c.updated_at=?
                where c.audience='PUBLIC' and s.state='OPEN' and s.scheduled_start_at>?
                    and c.session_version=s.version and c.scheduled_start_at=s.scheduled_start_at
                """,now,now);
    }

    @Transactional
    public void updateRoomOverride(long roomId,GameReminderRoomOverrideRequest request,long adminId) {
        if(jdbc.queryForList("select id from bingo_rooms where id=?",Long.class,roomId).isEmpty())
            throw new BadRequestException("INVALID_GAME_ROOM","Game room does not exist");
        jdbc.update("""
                insert into game_reminder_room_overrides(room_id,enabled,recipient_mode,updated_at,updated_by_user_id)
                values (?,?,?,?,?) on duplicate key update enabled=values(enabled),recipient_mode=values(recipient_mode),
                    updated_at=values(updated_at),updated_by_user_id=values(updated_by_user_id)
                """,roomId,request.enabled(),request.recipientMode()==null?null:request.recipientMode().name(),Timestamp.from(Instant.now()),adminId);
    }

    @Transactional(readOnly=true)
    public GameReminderRoomOverrideRequest.Response getRoomOverride(long roomId) {
        if(jdbc.queryForList("select id from bingo_rooms where id=?",Long.class,roomId).isEmpty())
            throw new BadRequestException("INVALID_GAME_ROOM","Game room does not exist");
        var rows=jdbc.query("select enabled,recipient_mode from game_reminder_room_overrides where room_id=?",
                (rs,n)->new GameReminderRoomOverrideRequest.Response(rs.getBoolean(1),rs.getString(2)==null?null:
                        GameReminderSettingsRequest.RecipientMode.valueOf(rs.getString(2))),roomId);
        return rows.isEmpty()?new GameReminderRoomOverrideRequest.Response(true,null):rows.getFirst();
    }

    private Settings settings() {
        return jdbc.queryForObject("""
                select enabled,recipient_mode,in_app_enabled,push_enabled,quiet_hours_enabled,quiet_start,quiet_end,
                    quiet_timezone,frequency_limit_hours,expiration_minutes,scheduling_range_days,materialize_cursor_session_id
                from game_reminder_settings where id=1
                """,
                (rs,n)->new Settings(rs.getBoolean(1),rs.getString(2),rs.getBoolean(3),rs.getBoolean(4),rs.getBoolean(5),
                rs.getTime(6)==null?null:rs.getTime(6).toLocalTime(),rs.getTime(7)==null?null:rs.getTime(7).toLocalTime(),
                rs.getString(8),rs.getInt(9),rs.getInt(10),rs.getInt(11),rs.getLong(12)));
    }

    private record Settings(boolean enabled,String mode,boolean inApp,boolean push,boolean quietEnabled,java.time.LocalTime quietStart,
            java.time.LocalTime quietEnd,String timezone,int frequencyHours,int expirationMinutes,int rangeDays,long cursor) { }
    private record Session(long id,long version,Instant startsAt,String sessionName,long roomId,String roomName,boolean privateRoom,
            boolean roomActive,String recipientMode,String roomTimezone) { }
    private record Due(long id,long sessionId,long userId,int offset,Instant snapshot,long sessionVersion,long currentVersion,int attempts,String sessionName,String state,
            Instant startsAt,String roomName,boolean roomActive,String roomTimezone,boolean privateRoom,boolean roomEnabled,boolean registered,
            boolean intervalEnabled,boolean publicOptIn,String userStatus,boolean player,String recipientMode,boolean roomSubscribed) { }
}
