package com.bakaroo.bingo.backend.feature.notification.controller;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationTemplateCatalog;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationTemplateRenderer;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEligibilityPolicy;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Admin read and control surface for the centralized notification store. */
@RestController
@RequestMapping("/api/v1/admin/notifications")
@PreAuthorize("denyAll()")
public class AdminNotificationController {
    private final JdbcTemplate jdbc;
    private final AuditLogService audit;
    @org.springframework.beans.factory.annotation.Value("${app.notifications.external-delivery-enabled:false}")
    private boolean externalDeliveryEnabled;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry processHealth;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private List<com.bakaroo.bingo.backend.feature.notification.service.NotificationDeliverySender> deliverySenders;
    public AdminNotificationController(JdbcTemplate jdbc, AuditLogService audit) {
        this.jdbc = jdbc; this.audit = audit;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('NOTIFICATION_VIEW')")
    public Map<String,Object> overview() {
        Map<String,Object> totals = jdbc.queryForMap("""
            select (select count(*) from notifications where created_at >= current_date()) createdToday,
            (select count(*) from notification_deliveries where status='SENT' and channel in ('PUSH','EMAIL') and sent_at >= current_date()) providerAcceptedToday,
            (select count(*) from notification_events where status in ('PENDING','PROCESSING')) pendingEvents,
            (select count(*) from notification_deliveries where status in ('PENDING','PROCESSING','RETRYING')) queuedDeliveries,
            (select timestampdiff(second,min(created_at),current_timestamp(6)) from notification_deliveries where status in ('PENDING','PROCESSING','RETRYING','DEFERRED')) oldestPendingAgeSeconds,
            (select count(*) from notification_deliveries where status in ('PENDING','PROCESSING')) pending,
            (select count(*) from notification_deliveries where status='DEFERRED') deferred,
            (select count(*) from notification_deliveries where status='RETRYING') retrying,
            (select count(*) from notification_deliveries where status='FAILED') permanentlyFailed,
            (select count(*) from notification_deliveries where status='SKIPPED') skipped,
            (select count(*) from notification_deliveries where status='EXPIRED') expired,
            (select count(*) from notification_recipients nr join notifications n on n.id=nr.notification_id
                where nr.read_at is null and (n.expires_at is null or n.expires_at>current_timestamp(6))
                    and %s) unread,
            (select count(*) from notification_rules where enabled=1) activeRules,
            (select count(*) from notification_deliveries where status='SENT' and channel in ('PUSH','EMAIL')) sentTotal,
            (select count(*) from notification_deliveries where status='SENT' and channel in ('PUSH','EMAIL')) providerAcceptedTotal,
            (select count(*) from notification_deliveries where channel in ('PUSH','EMAIL') and status in ('SENT','FAILED','SKIPPED','EXPIRED')) terminalTotal
            """.formatted(NotificationEligibilityPolicy.IN_APP_VISIBILITY_SQL));
        List<Map<String,Object>> categories = jdbc.queryForList("select n.category name,count(*) value from notifications n group by n.category order by n.category");
        List<Map<String,Object>> channels = jdbc.queryForList("select d.channel name,count(*) value from notification_deliveries d group by d.channel order by d.channel");
        String schedulerHealth=notificationSchedulerHealth();
        return Map.of("totals",totals,"byCategory",categories,"byChannel",channels,
                "health",Map.of("scheduler",schedulerHealth,"pushProvider",pushProviderHealth()),
                "globalDeliveryEnabled",externalDeliveryEnabled,
                "deliverySemantics",Map.of("providerAccepted","A SENT status means provider accepted the request; recipient delivery is not confirmed unless provider receipts are available.","readStatus","Player read state is tracked independently."));
    }

    private String pushProviderHealth() {
        if (!externalDeliveryEnabled) return "DISABLED";
        if (deliverySenders == null) return "UNKNOWN";
        return deliverySenders.stream()
                .anyMatch(sender -> sender.channel() == NotificationChannel.PUSH && sender.isAvailable())
                ? "CONFIGURED" : "UNAVAILABLE";
    }

    @GetMapping("/history")
    @PreAuthorize("hasAuthority('NOTIFICATION_VIEW')")
    public Map<String,Object> history(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size,
            @RequestParam(required=false) Long playerId,@RequestParam(required=false) String eventType,
            @RequestParam(required=false) String category,@RequestParam(required=false) String channel,
            @RequestParam(required=false) String priority,@RequestParam(required=false) String deliveryStatus,
            @RequestParam(required=false) String readStatus,@RequestParam(required=false) String from,
            @RequestParam(required=false) String to) {
        int p=Math.max(0,page), limit=Math.min(100,Math.max(1,size)); StringBuilder where=new StringBuilder(" where 1=1 ");
        java.util.ArrayList<Object> args=new java.util.ArrayList<>();
        if(playerId!=null){where.append(" and nr.user_id=?");args.add(playerId);} if(eventType!=null&&!eventType.isBlank()){where.append(" and e.event_type=?");args.add(eventType);}
        if(category!=null&&!category.isBlank()){where.append(" and n.category=?");args.add(category);} if(channel!=null&&!channel.isBlank()){where.append(" and d.channel=?");args.add(channel);}
        if(priority!=null&&!priority.isBlank()){where.append(" and n.priority=?");args.add(priority);} if(deliveryStatus!=null&&!deliveryStatus.isBlank()){where.append(" and d.status=?");args.add(deliveryStatus);}
        if("READ".equals(readStatus))where.append(" and nr.read_at is not null"); if("UNREAD".equals(readStatus))where.append(" and nr.read_at is null");
        if(from!=null&&!from.isBlank()){where.append(" and n.created_at>=?");args.add(Timestamp.from(Instant.parse(from)));} if(to!=null&&!to.isBlank()){where.append(" and n.created_at<?");args.add(Timestamp.from(Instant.parse(to)));}
        String joins=" from notifications n join notification_recipients nr on nr.notification_id=n.id join users u on u.id=nr.user_id and u.identity_type='PLAYER' left join notification_events e on e.id=n.event_id left join notification_deliveries d on d.recipient_id=nr.id ";
        Long total=jdbc.queryForObject("select count(distinct concat(n.id,':',nr.id,':',coalesce(d.id,0)))"+joins+where,args.toArray(),Long.class);
        args.add(limit); args.add(p*limit);
        var rows=jdbc.queryForList("select n.id notificationId,nr.user_id playerId,u.display_name playerName,e.event_type eventType,n.category,n.priority,d.channel,d.status deliveryStatus,nr.read_at readAt,d.provider_attempt_count attempts,d.processing_claim_count processingClaims,d.provider_failure_count providerFailures,d.deferral_count deferrals,d.last_error_code lastError,d.last_error_at lastAttempt,n.created_at createdAt"+joins+where+" order by n.created_at desc,n.id desc,nr.id desc limit ? offset ?",args.toArray());
        return Map.of("content",rows,"page",p,"size",limit,"totalElements",total==null?0:total,"totalPages",total==null?0:(int)Math.ceil(total/(double)limit));
    }

    @GetMapping("/templates")
    @PreAuthorize("hasAuthority('NOTIFICATION_TEMPLATE_MANAGE')")
    public List<Map<String,Object>> templates(@RequestParam(required=false) String eventType) {
        return eventType==null?jdbc.queryForList("select * from notification_templates order by event_type,locale,version desc"):
            jdbc.queryForList("select * from notification_templates where event_type=? order by locale,version desc",eventType);
    }

    public record TemplateRequest(String titleTemplate,String bodyTemplate,String actionLabelTemplate,
            String pushTitleTemplate,String pushBodyTemplate) { }

    @PostMapping("/templates/{eventType}/{locale}")
    @PreAuthorize("hasAuthority('NOTIFICATION_TEMPLATE_MANAGE')")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Map<String,Object> createTemplateVersion(@PathVariable String eventType,@PathVariable String locale,
            @RequestBody TemplateRequest request,@AuthenticationPrincipal BingoUserPrincipal actor) {
        var definition=NotificationTemplateCatalog.get(eventType);
        if(definition==null || !List.of("en","am","ti").contains(locale))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Unsupported event or language");
        if(blank(request.titleTemplate())||blank(request.bodyTemplate())||blank(request.pushTitleTemplate())||blank(request.pushBodyTemplate()))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Title, body and safe push content are required");
        Map<String,Object> samples=sampleVariables(definition.variables());
        new NotificationTemplateRenderer().render(eventType,locale,request.titleTemplate(),request.bodyTemplate(),request.actionLabelTemplate(),
                request.pushTitleTemplate(),request.pushBodyTemplate(),samples);
        int version=jdbc.queryForObject("select coalesce(max(version),0)+1 from notification_templates where event_type=? and locale=?",Integer.class,eventType,locale);
        Timestamp now=Timestamp.from(Instant.now());
        jdbc.update("""
            insert into notification_templates(template_key,event_type,category,locale,title_template,body_template,
              action_label_template,push_title_template,push_body_template,supported_variables,active,version,created_at,updated_at,created_by_user_id,updated_by_user_id)
            values (?,?,?,?,?,?,?,?,?,cast(? as json),1,?,?,?,?,?)
            """,eventType+":"+locale, eventType,definition.category().name(),locale,request.titleTemplate(),request.bodyTemplate(),
                request.actionLabelTemplate(),request.pushTitleTemplate(),request.pushBodyTemplate(),
                toJson(definition.variables()),version,now,now,actor.getUser().getId(),actor.getUser().getId());
        long id=jdbc.queryForObject("select id from notification_templates where event_type=? and locale=? and version=?",Long.class,eventType,locale,version);
        audit.record(actor.getUser(),"NOTIFICATION_TEMPLATE_VERSION_CREATED","NOTIFICATION_TEMPLATE",id,null,null,
                Map.of("eventType",eventType,"locale",locale,"version",version));
        return Map.of("id",id,"eventType",eventType,"category",definition.category().name(),"locale",locale,"version",version,"active",true);
    }

    private static boolean blank(String value){return value==null||value.isBlank();}
    private String notificationSchedulerHealth(){
        if(processHealth==null)return "UNKNOWN";
        var keys=List.of("notification-outbox-dispatch","notification-delivery-dispatch","game-reminder-dispatch");
        var heartbeats=keys.stream().map(processHealth::heartbeat).toList();
        if(heartbeats.stream().anyMatch(h->h.startedAt()!=null&&(h.completedAt()==null||h.startedAt().isAfter(h.completedAt()))))return "RUNNING";
        if(heartbeats.stream().anyMatch(h->h.consecutiveFailures()>0))return "FAILED";
        return heartbeats.stream().anyMatch(h->h.lastSucceededAt()!=null)?"HEALTHY":"UNKNOWN";
    }
    private static Map<String,Object> sampleVariables(java.util.Set<String> names){
        java.util.Map<String,Object> values=new java.util.HashMap<>();
        for(String name:names) values.put(name,switch(name){case "amount","rewardAmount"->"500";case "minutesRemaining"->"10";case "scheduledStartTime"->"2026-12-18T12:00:00Z";case "currency"->"ETB";case "rejectionReason"->"INVALID_DETAILS";case "safeTransactionReference"->"TX-12345";default->"Sample "+name;});
        return values;
    }
    private String toJson(Object value){try{return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(value);}catch(Exception ex){throw new IllegalStateException(ex);}}

    @GetMapping("/history/{notificationId}")
    @PreAuthorize("hasAuthority('NOTIFICATION_VIEW')")
    public Map<String,Object> notificationDetail(@PathVariable long notificationId,@RequestParam long playerId) {
        var rows=jdbc.queryForList("""
            select n.id notificationId,n.category,n.priority,n.created_at createdAt,n.expires_at expiresAt,e.event_type eventType,
              nr.user_id playerId,nr.read_at readAt,d.channel,d.status deliveryStatus,d.provider_attempt_count attempts,
              d.processing_claim_count processingClaims,d.provider_failure_count providerFailures,d.deferral_count deferrals,
              d.last_error_code lastError,d.last_error_at lastAttempt
            from notifications n join notification_recipients nr on nr.notification_id=n.id
            join users u on u.id=nr.user_id and u.identity_type='PLAYER'
            left join notification_events e on e.id=n.event_id left join notification_deliveries d on d.recipient_id=nr.id
            where n.id=? and nr.user_id=? order by d.channel limit 1
            """,notificationId,playerId);
        if(rows.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }

    @PutMapping("/templates/{id}/active")
    @PreAuthorize("hasAuthority('NOTIFICATION_TEMPLATE_MANAGE')")
    public Map<String,Object> activateTemplate(@PathVariable long id,@RequestBody Map<String,Boolean> body,@AuthenticationPrincipal BingoUserPrincipal actor) {
        boolean active=Boolean.TRUE.equals(body.get("active")); int updated=jdbc.update("update notification_templates set active=?,updated_at=?,updated_by_user_id=? where id=?",active,Timestamp.from(Instant.now()),actor.getUser().getId(),id);
        if(updated==0) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        audit.record(actor.getUser(),"NOTIFICATION_TEMPLATE_STATUS_CHANGED","NOTIFICATION_TEMPLATE",id,null,null,Map.of("active",active));
        return Map.of("id",id,"active",active);
    }

    @GetMapping("/rules") @PreAuthorize("hasAuthority('NOTIFICATION_RULE_MANAGE')")
    public List<Map<String,Object>> rules(){return jdbc.queryForList("select category,channel,enabled,updated_at updatedAt from notification_rules order by category,channel");}
    @GetMapping("/event-defaults") @PreAuthorize("hasAuthority('NOTIFICATION_RULE_MANAGE')")
    public List<Map<String,Object>> eventDefaults(){return jdbc.queryForList("select event_type eventType,channel,enabled,updated_at updatedAt from notification_event_channel_defaults order by event_type,channel");}
    @PutMapping("/event-defaults/{eventType}/{channel}")
    @PreAuthorize("hasAuthority('NOTIFICATION_RULE_MANAGE')")
    public Map<String,Object> updateEventDefault(@PathVariable String eventType,@PathVariable String channel,@RequestBody Map<String,Boolean> body,@AuthenticationPrincipal BingoUserPrincipal actor){
        if(!List.of("IN_APP","PUSH","EMAIL").contains(channel)||NotificationTemplateCatalog.get(eventType)==null)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Unsupported notification event or channel");
        boolean enabled=Boolean.TRUE.equals(body.get("enabled"));
        int changed=jdbc.update("update notification_event_channel_defaults set enabled=?,updated_at=? where event_type=? and channel=?",enabled,Timestamp.from(Instant.now()),eventType,channel);
        if(changed==0) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        audit.record(actor.getUser(),"NOTIFICATION_EVENT_CHANNEL_CHANGED","NOTIFICATION_EVENT_CHANNEL",null,null,null,Map.of("eventType",eventType,"channel",channel,"enabled",enabled));
        return Map.of("eventType",eventType,"channel",channel,"enabled",enabled);
    }
    @PutMapping("/rules/{category}/{channel}")
    @PreAuthorize("hasAuthority('NOTIFICATION_RULE_MANAGE')")
    public Map<String,Object> updateRule(@PathVariable String category,@PathVariable String channel,@RequestBody Map<String,Boolean> body,@AuthenticationPrincipal BingoUserPrincipal actor){
        boolean enabled=Boolean.TRUE.equals(body.get("enabled"));
        if(!List.of("DEPOSIT","WITHDRAWAL","WIN_CLAIM","PRIZE","WALLET","TICKET","GAME","PRIVATE_GAME","REWARD","ACCOUNT","SECURITY","SUPPORT","ANNOUNCEMENT","SYSTEM").contains(category)
                || !List.of("IN_APP","PUSH","EMAIL").contains(channel))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Unsupported notification category or channel");
        if("IN_APP".equals(channel)&&NotificationEligibilityPolicy.mandatoryHistory(NotificationCategory.valueOf(category))&&!enabled)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Essential in-app records cannot be disabled");
        int changed=jdbc.update("update notification_rules set enabled=?,updated_at=? where category=? and channel=?",enabled,Timestamp.from(Instant.now()),category,channel);
        if(changed==0) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        audit.record(actor.getUser(),"NOTIFICATION_RULE_CHANGED","NOTIFICATION_RULE",null,null,null,Map.of("category",category,"channel",channel,"enabled",enabled));
        return Map.of("category",category,"channel",channel,"enabled",enabled);
    }

    @GetMapping("/failed-deliveries")
    @PreAuthorize("hasAuthority('NOTIFICATION_VIEW')")
    public Map<String,Object> failed(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size,
            @RequestParam(required=false) String search,@RequestParam(required=false) String errorCode,
            @RequestParam(required=false) String status,@RequestParam(required=false) String channel){
        int limit=Math.min(100,Math.max(1,size)),p=Math.max(0,page);
        StringBuilder where=new StringBuilder(" where d.status in ('FAILED','SKIPPED','EXPIRED') ");
        java.util.ArrayList<Object> args=new java.util.ArrayList<>();
        if(status!=null&&!status.isBlank()){where.append(" and d.status=?");args.add(status);}
        if(channel!=null&&!channel.isBlank()){where.append(" and d.channel=?");args.add(channel);}
        if(errorCode!=null&&!errorCode.isBlank()){where.append(" and d.last_error_code=?");args.add(errorCode);}
        if(search!=null&&!search.isBlank()){String term="%"+search.trim()+"%";where.append(" and (cast(n.id as char) like ? or cast(nr.user_id as char) like ? or u.display_name like ? or e.event_type like ? or d.channel like ?)");args.add(term);args.add(term);args.add(term);args.add(term);args.add(term);}
        String joins=" from notification_deliveries d join notification_recipients nr on nr.id=d.recipient_id join notifications n on n.id=nr.notification_id join users u on u.id=nr.user_id left join notification_events e on e.id=n.event_id";
        Long total=jdbc.queryForObject("select count(*)"+joins+where,args.toArray(),Long.class);
        args.add(limit);args.add((long)p*limit);
        var rows=jdbc.queryForList("select d.id deliveryId,n.id notificationId,nr.user_id playerId,u.display_name playerName,e.event_type eventType,d.channel,d.status,d.provider_attempt_count attempts,d.processing_claim_count processingClaims,d.provider_failure_count providerFailures,d.deferral_count deferrals,d.last_error_code errorCode,d.last_error_at lastAttempt,d.available_at nextRetry,n.expires_at expiresAt"+joins+where+" order by d.last_error_at desc,d.id desc limit ? offset ?",args.toArray());
        return Map.of("content",rows,"page",p,"size",limit,"totalElements",total==null?0:total,"totalPages",total==null?0:(int)Math.ceil(total/(double)limit));
    }

    public record RetryRequest(String reason) { }
    @PostMapping("/deliveries/{id}/retry")
    @PreAuthorize("hasAuthority('NOTIFICATION_RETRY')")
    @org.springframework.transaction.annotation.Transactional
    public Map<String,Object> retry(@PathVariable long id,@RequestBody RetryRequest request,@AuthenticationPrincipal BingoUserPrincipal actor){
        String reason=request==null?null:request.reason();
        if(reason==null||reason.isBlank()||reason.length()>500) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"A retry reason of at most 500 characters is required");
        var candidates=jdbc.queryForList("select d.status,d.last_error_code,n.expires_at,d.channel,n.category,e.event_type,nr.user_id from notification_deliveries d join notification_recipients nr on nr.id=d.recipient_id join notifications n on n.id=nr.notification_id left join notification_events e on e.id=n.event_id where d.id=?",id);
        if(candidates.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        Map<String,Object> candidate=candidates.getFirst();
        String status=String.valueOf(candidate.get("status")),code=String.valueOf(candidate.get("last_error_code"));
        if(!"FAILED".equals(status)||"INVALID_DEVICE_TOKEN".equals(code)||"RECIPIENT_UNAVAILABLE".equals(code)||code.startsWith("FCM_")||"UNREGISTERED".equals(code))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Delivery is not recoverable");
        if(candidate.get("expires_at")!=null && ((java.sql.Timestamp)candidate.get("expires_at")).toInstant().isBefore(Instant.now()))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Notification has expired");
        if(!"IN_APP".equals(candidate.get("channel"))){
            if(!externalDeliveryEnabled) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"External delivery is disabled");
            String requestedChannel=String.valueOf(candidate.get("channel"));
            if(deliverySenders==null||deliverySenders.stream().noneMatch(sender->sender.channel().name().equals(requestedChannel)&&sender.isAvailable()))
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Delivery provider is unavailable");
            try {
                if(!new com.bakaroo.bingo.backend.feature.notification.service.NotificationEligibilityPolicy(jdbc).external(
                        ((Number)candidate.get("user_id")).longValue(),NotificationCategory.valueOf(String.valueOf(candidate.get("category"))),
                        (String)candidate.get("event_type"),com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel.valueOf(requestedChannel),externalDeliveryEnabled))
                    throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Current notification preferences do not allow delivery");
            } catch (IllegalArgumentException invalid) { throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Delivery configuration is invalid"); }
        }
        int changed=jdbc.update("update notification_deliveries d join notification_recipients nr on nr.id=d.recipient_id join notifications n on n.id=nr.notification_id set d.status='RETRYING',d.available_at=?,d.retry_attempt_baseline=d.provider_attempt_count,d.locked_by=null,d.locked_until=null,d.claim_token=null,d.last_error_code=null,d.last_error_at=null where d.id=? and d.status='FAILED' and (n.expires_at is null or n.expires_at>current_timestamp(6))",Timestamp.from(Instant.now()),id);
        if(changed==0) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Delivery is not eligible for retry");
        audit.record(actor.getUser(),"NOTIFICATION_DELIVERY_RETRY_QUEUED","NOTIFICATION_DELIVERY",id,null,null,Map.of("reason",reason.trim(),"requestedAt",Instant.now().toString()));
        return Map.of("deliveryId",id,"status","RETRYING");
    }
}
