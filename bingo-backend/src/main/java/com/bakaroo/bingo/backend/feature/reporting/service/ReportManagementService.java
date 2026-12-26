package com.bakaroo.bingo.backend.feature.reporting.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionResponse;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportScheduleResponse;
import com.bakaroo.bingo.backend.feature.reporting.api.SavedReportRequest;
import com.bakaroo.bingo.backend.feature.reporting.api.SavedReportResponse;
import com.bakaroo.bingo.backend.feature.reporting.api.ScheduledReportRequest;
import com.bakaroo.bingo.backend.feature.reporting.export.ReportCsvExporter;
import com.bakaroo.bingo.backend.feature.reporting.export.ReportDocumentExporter;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import com.bakaroo.bingo.backend.feature.reporting.registry.ReportRegistry;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.DateTimeException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;

/** Owner-scoped saved reports and schedules; scheduled report access remains private to its owner. */
@Service
public class ReportManagementService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final ReportRegistry registry;
    private final ReportExecutionService execution;
    private final ReportCsvExporter csv;
    private final ReportDocumentExporter documentExporter;
    @Value("${app.reporting.max-artifact-bytes:26214400}") private int maxArtifactBytes;
    @Value("${app.reporting.artifact-retention-days:30}") private int artifactRetentionDays;

    public ReportManagementService(JdbcTemplate jdbc, ObjectMapper mapper, ReportRegistry registry,
            ReportExecutionService execution, ReportCsvExporter csv,ReportDocumentExporter documentExporter) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.registry = registry;
        this.execution = execution;
        this.csv = csv;
        this.documentExporter=documentExporter;
    }

    @jakarta.annotation.PostConstruct
    void validateArtifactLimits() {
        if(maxArtifactBytes<1024 || artifactRetentionDays<1 || artifactRetentionDays>365)
            throw new IllegalArgumentException("Reporting artifact size and retention settings are outside safe bounds");
    }

    public List<SavedReportResponse> savedReports(Authentication auth) {
        long owner = ownerId(auth);
        return jdbc.query("select id,name,report_id,preferred_format,favorite,configuration_json,visible_columns_json,created_at,updated_at " +
                "from saved_report_configurations where owner_user_id=? order by favorite desc,updated_at desc",
                (rs, n) -> saved(rs), owner);
    }

    @Transactional
    public SavedReportResponse save(String id, SavedReportRequest request, Authentication auth) {
        long owner = ownerId(auth);
        ReportDefinition def = registry.getVisible(request.reportId(), auth);
        validateFormat(def, request.preferredFormat());
        validateConfiguration(def,request.configuration());
        List<String> columns=validatedColumns(def,request.visibleColumns());
        Instant now = Instant.now();
        String config = json(request.configuration());
        String visibleColumns=json(columns);
        if (id == null) {
            id = UUID.randomUUID().toString();
            jdbc.update("insert into saved_report_configurations(id,owner_user_id,name,report_id,configuration_json," +
                    "preferred_format,favorite,visible_columns_json,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?)", id, owner,
                    request.name().trim(), request.reportId(), config, request.preferredFormat().toUpperCase(),
                    request.favorite(),visibleColumns, now, now);
        } else {
            requireSaved(id, owner);
            jdbc.update("update saved_report_configurations set name=?,report_id=?,configuration_json=?," +
                    "preferred_format=?,favorite=?,visible_columns_json=?,updated_at=? where id=? and owner_user_id=?",
                    request.name().trim(), request.reportId(), config, request.preferredFormat().toUpperCase(),
                    request.favorite(),visibleColumns, now, id, owner);
        }
        return savedById(id, owner);
    }

    @Transactional
    public void deleteSaved(String id, Authentication auth) {
        int changed = jdbc.update("delete from saved_report_configurations where id=? and owner_user_id=?",
                id, ownerId(auth));
        if (changed == 0) throw notFound();
    }

    @Transactional(readOnly = true)
    public ReportExecutionResponse executeSaved(String id, Authentication auth) {
        SavedReportResponse saved = savedById(id, ownerId(auth));
        registry.getVisible(saved.reportId(), auth);
        return execution.execute(saved.reportId(), saved.configuration(), auth);
    }

    public SavedReportResponse savedConfiguration(String id, Authentication auth) {
        return savedById(id, ownerId(auth));
    }

    public SavedReportResponse duplicateSaved(String id, Authentication auth) {
        SavedReportResponse original = savedById(id, ownerId(auth));
        return save(null, new SavedReportRequest(original.name() + " copy", original.reportId(),
                original.configuration(), original.preferredFormat(), false,original.visibleColumns()), auth);
    }

    public List<ReportScheduleResponse> schedules(Authentication auth) {
        long owner = ownerId(auth);
        return jdbc.query("select id,name,report_id,preferred_format,frequency,local_execution_time,timezone," +
                "day_of_week,day_of_month,relative_period,enabled,next_execution_at,last_execution_at,configuration_json,visible_columns_json " +
                "from scheduled_report_configurations where owner_user_id=? and deleted=false order by created_at desc",
                (rs, n) -> schedule(rs), owner);
    }

    @Transactional
    public ReportScheduleResponse saveSchedule(String id, ScheduledReportRequest request, Authentication auth) {
        long owner = ownerId(auth);
        validateSchedule(request, auth);
        Instant now = Instant.now();
        Instant next = request.enabled() ? next(request, now) : null;
        String config = json(request.configuration());
        String visibleColumns=json(validatedColumns(registry.getVisible(request.reportId(),auth),request.visibleColumns()));
        if (id == null) {
            id = UUID.randomUUID().toString();
            jdbc.update("insert into scheduled_report_configurations(id,owner_user_id,name,report_id,configuration_json,"+
                    "preferred_format,frequency,local_execution_time,timezone,day_of_week,day_of_month,relative_period,"+
                    "enabled,next_execution_at,visible_columns_json,created_at,updated_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    id, owner, request.name().trim(), request.reportId(), config, request.preferredFormat().toUpperCase(),
                    request.frequency().toUpperCase(), request.localExecutionTime(), request.timezone(), request.dayOfWeek(),
                    request.dayOfMonth(), request.relativePeriod().toUpperCase(), request.enabled(), next,visibleColumns, now, now);
        } else {
            requireSchedule(id, owner);
            jdbc.update("update scheduled_report_configurations set name=?,report_id=?,configuration_json=?,"+
                    "preferred_format=?,frequency=?,local_execution_time=?,timezone=?,day_of_week=?,day_of_month=?,"+
                    "relative_period=?,enabled=?,next_execution_at=?,visible_columns_json=?,updated_at=? where id=? and owner_user_id=?",
                    request.name().trim(), request.reportId(), config, request.preferredFormat().toUpperCase(),
                    request.frequency().toUpperCase(), request.localExecutionTime(), request.timezone(),
                    request.dayOfWeek(), request.dayOfMonth(), request.relativePeriod().toUpperCase(),
                    request.enabled(), next,visibleColumns, now, id, owner);
        }
        return scheduleById(id, owner);
    }

    @Transactional
    public void deleteSchedule(String id, Authentication auth) {
        requireScheduleOwned(id, ownerId(auth));
        jdbc.update("update scheduled_report_configurations set enabled=false,deleted=true,next_execution_at=null,updated_at=? where id=?",Instant.now(),id);
    }

    @Transactional
    public ReportScheduleResponse setEnabled(String id, boolean enabled, Authentication auth) {
        long owner = ownerId(auth);
        ReportScheduleResponse existing = scheduleById(id, owner);
        Instant nextAt = enabled ? nextFromStored(id, Instant.now()) : null;
        jdbc.update("update scheduled_report_configurations set enabled=?,next_execution_at=?,updated_at=? " +
                "where id=? and owner_user_id=? and deleted=false", enabled, nextAt, Instant.now(), id, owner);
        return scheduleById(existing.id(), owner);
    }

    @Transactional
    public String queueManual(String id, Authentication auth) {
        long owner = ownerId(auth);
        ReportScheduleResponse schedule = scheduleById(id, owner);
        registry.getVisible(schedule.reportId(), auth);
        jdbc.queryForObject("select id from scheduled_report_configurations where id=? and owner_user_id=? and deleted=false for update",String.class,id,owner);
        if (!jdbc.queryForList("select id from scheduled_report_executions where schedule_id=? and status in ('PENDING','RUNNING') for update",String.class,id).isEmpty())
            throw new ConflictException("REPORT_EXECUTION_ALREADY_ACTIVE","This report schedule already has an active execution");
        Instant requestedAt=Instant.now();
        String run=insertRun(id, schedule.reportId(), owner, "MANUAL", requestedAt, schedule.timezone());
        jdbc.update("update scheduled_report_configurations set last_execution_at=? where id=?",Instant.now(),id);
        return run;
    }

    /** Atomic claim across backend instances: SKIP LOCKED prevents two pollers claiming the same schedule. */
    @Transactional
    public List<String> claimDue(Instant now, int maximum) {
        List<DueSchedule> due = jdbc.query("select id,name,report_id,configuration_json,preferred_format,visible_columns_json,relative_period,owner_user_id,timezone,frequency,local_execution_time,"+
                "day_of_week,day_of_month from scheduled_report_configurations s where enabled=true and deleted=false and next_execution_at<=? "+
                "and not exists (select 1 from scheduled_report_executions e where e.schedule_id=s.id and e.status in ('PENDING','RUNNING')) "+
                "order by next_execution_at limit ? for update skip locked", (rs,n) -> new DueSchedule(
                        rs.getString("id"),rs.getString("name"),rs.getString("report_id"),rs.getString("configuration_json"),
                        rs.getString("preferred_format"),rs.getString("visible_columns_json"),rs.getString("relative_period"),
                        rs.getLong("owner_user_id"),rs.getString("timezone"),
                        rs.getString("frequency"),rs.getTime("local_execution_time").toLocalTime(),
                        (Integer)rs.getObject("day_of_week"),(Integer)rs.getObject("day_of_month")), now, maximum);
        java.util.ArrayList<String> runIds = new java.util.ArrayList<>();
        for (DueSchedule item : due) {
            ReportExecutionRequest snapshot = resolveRelativeRange(readConfig(item.configurationJson()),
                    item.relativePeriod(), now, item.timezone());
            String run = insertRun(item, snapshot, now);
            Instant next = ReportScheduleCalculator.next(now, item.frequency(), item.time(), ZoneId.of(item.timezone()),
                    item.dayOfWeek(), item.dayOfMonth());
            jdbc.update("update scheduled_report_configurations set next_execution_at=?,last_execution_at=? where id=?",
                    next, now, item.id());
            runIds.add(run);
        }
        return runIds;
    }

    @Transactional
    public List<String> claimPendingRuns(Instant now, int maximum) {
        List<String> ids = jdbc.query("select id from scheduled_report_executions where status='PENDING' " +
                "and (retry_at is null or retry_at<=?) order by created_at limit ? for update skip locked",
                (rs,n) -> rs.getString(1), now, maximum);
        java.util.ArrayList<String> claimed = new java.util.ArrayList<>();
        for (String id : ids) {
            if (jdbc.update("update scheduled_report_executions set status='RUNNING',started_at=?,attempt_count=attempt_count+1,retry_at=null where id=? and status='PENDING'",now,id)==1) claimed.add(id);
        }
        return claimed;
    }

    private String insertRun(DueSchedule schedule, ReportExecutionRequest snapshot, Instant scheduledAt) {
        String id=UUID.randomUUID().toString();
        jdbc.update("insert into scheduled_report_executions(id,schedule_id,report_id,requested_by_user_id,execution_source,status,scheduled_for,reporting_timezone,configuration_snapshot_json,format_snapshot,visible_columns_snapshot_json,created_at) values(?,?,?,?,?,'PENDING',?,?,?,?,?,?)",
                id,schedule.id(),schedule.reportId(),schedule.owner(),"SCHEDULED",scheduledAt,schedule.timezone(),
                json(snapshot),schedule.format(),schedule.visibleColumnsJson(),Instant.now());
        return id;
    }

    public void executeRun(String runId) {
        long start = System.nanoTime();
        try {
            RunData run = jdbc.queryForObject("select e.id,e.schedule_id,e.requested_by_user_id,e.reporting_timezone,"+
                    "e.report_id,e.configuration_snapshot_json,e.format_snapshot,e.visible_columns_snapshot_json from scheduled_report_executions e where e.id=?", (rs,n) ->
                    new RunData(rs.getString("id"),rs.getString("schedule_id"),rs.getLong("requested_by_user_id"),
                            rs.getString("reporting_timezone"),rs.getString("report_id"),
                            readConfig(rs.getString("configuration_snapshot_json")),rs.getString("format_snapshot"),readColumns(rs.getString("visible_columns_snapshot_json"))), runId);
            Authentication auth = currentOwnerAuthentication(run.owner());
            ReportDefinition definition = registry.getVisible(run.reportId(), auth);
            execution.validateRequest(definition, run.configuration());
            ReportExecutionResponse result = execution.executeAll(run.reportId(), run.configuration(), auth);
            ReportDefinition selectedDefinition=withColumns(definition,run.visibleColumns());
            ReportDocumentExporter.Exported generated=documentExporter.export(run.format(),selectedDefinition,result,run.configuration(),csv);
            byte[] file=generated.bytes();
            if (file.length > maxArtifactBytes) throw new IllegalStateException("Report export exceeds the configured artifact limit");
            Instant completed = Instant.now();
            jdbc.update("update scheduled_report_executions set status='COMPLETED',completed_at=?,duration_millis=?,"+
                    "row_count=?,reporting_from=?,reporting_to=?,generated_file_name=?,generated_file_format=?,generated_file_content=?,file_expires_at=? " +
                    "where id=? and status='RUNNING'", completed, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                    System.nanoTime()-start), result.totalRows(), run.configuration().from(), run.configuration().to(), run.reportId()+"-"+runId+"."+generated.extension(),run.format().toUpperCase(),file,
                    completed.plusSeconds((long)artifactRetentionDays*24*60*60), runId);
        } catch (AccessDeniedException revoked) {
            Instant failedAt = Instant.now();
            jdbc.update("update scheduled_report_executions set status='FAILED',completed_at=?,duration_millis=?," +
                            "failure_code='REPORT_ACCESS_REVOKED',failure_detail=? where id=? and status='RUNNING'",
                    failedAt, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
                    "Report owner is no longer authorized to execute this schedule.", runId);
        } catch (Exception failure) {
            String detail = "Report execution failed (" + failure.getClass().getSimpleName() + ")";
            Instant failedAt=Instant.now();
            jdbc.update("update scheduled_report_executions set status=case when attempt_count<3 then 'PENDING' else 'FAILED' end,"+
                    "retry_at=case when attempt_count<3 then ? else null end,completed_at=?,duration_millis=?,"+
                    "failure_code='REPORT_EXECUTION_FAILED',failure_detail=? where id=? and status='RUNNING'",
                    failedAt.plusSeconds(30), failedAt, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start),
                    detail.substring(0, Math.min(detail.length(), 500)), runId);
        }
    }

    @Transactional
    public void recoverRuns(Instant staleBefore) {
        Instant now=Instant.now();
        jdbc.update("update scheduled_report_executions set status=case when attempt_count<3 then 'PENDING' else 'FAILED' end,"+
                "retry_at=case when attempt_count<3 then ? else null end,completed_at=?,failure_code='INTERRUPTED',"+
                "failure_detail='Backend restarted while execution was running' where status='RUNNING' and started_at<?",
                now.plusSeconds(30), now, staleBefore);
    }

    @Transactional
    public void releaseRun(String runId) {
        jdbc.update("update scheduled_report_executions set status='PENDING',started_at=null,attempt_count=greatest(0,attempt_count-1) where id=? and status='RUNNING'",runId);
    }

    public List<Map<String,Object>> history(String id, Authentication auth) {
        requireScheduleOwned(id, ownerId(auth));
        return jdbc.query("select id executionId,execution_source source,requested_by_user_id requestedByUserId,report_id reportId,status,scheduled_for scheduledFor,"+
                "started_at startedAt,completed_at completedAt,duration_millis durationMillis,row_count rowCount,"+
                "reporting_from reportingFrom,reporting_to reportingTo,reporting_timezone reportingTimezone,"+
                "generated_file_name fileName,generated_file_format format,file_expires_at fileExpiresAt,"+
                "failure_code failureCode,failure_detail failureDetail,attempt_count attemptCount " +
                "from scheduled_report_executions where schedule_id=? order by created_at desc limit 100",
                (rs,n) -> rowMap(rs), id);
    }

    public byte[] download(String runId, Authentication auth) {
        Long owner = ownerId(auth);
        List<byte[]> files = jdbc.query("select generated_file_content from scheduled_report_executions e " +
                "join scheduled_report_configurations s on s.id=e.schedule_id where e.id=? and s.owner_user_id=? " +
                "and e.status='COMPLETED' and e.file_expires_at>?", (rs,n) -> rs.getBytes(1), runId, owner, Instant.now());
        if (files.isEmpty()) throw notFound();
        return files.getFirst();
    }

    public String downloadName(String runId, Authentication auth) {
        Long owner = ownerId(auth);
        List<String> names = jdbc.query("select generated_file_name from scheduled_report_executions e " +
                "join scheduled_report_configurations s on s.id=e.schedule_id where e.id=? and s.owner_user_id=? " +
                "and e.status='COMPLETED' and e.file_expires_at>?", (rs,n) -> rs.getString(1), runId, owner, Instant.now());
        if (names.isEmpty()) throw notFound();
        return names.getFirst();
    }

    public String downloadContentType(String runId,Authentication auth) {
        Long owner=ownerId(auth);
        List<String> formats=jdbc.query("select e.generated_file_format from scheduled_report_executions e join scheduled_report_configurations s on s.id=e.schedule_id where e.id=? and s.owner_user_id=? and e.status='COMPLETED' and e.file_expires_at>?",(rs,n)->rs.getString(1),runId,owner,Instant.now());
        if(formats.isEmpty())throw notFound();
        return switch(formats.getFirst()){case "XLSX"->"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";case "PDF"->"application/pdf";case "PRINT"->"text/html;charset=UTF-8";default->"text/csv;charset=UTF-8";};
    }

    @Transactional
    public int expireFiles(Instant now) {
        return jdbc.update("update scheduled_report_executions set status='EXPIRED',generated_file_content=null " +
                "where status='COMPLETED' and file_expires_at<=?", now);
    }

    private ReportExecutionRequest resolveRelativeRange(ReportExecutionRequest config, String period, Instant scheduledAt, String zoneName) {
        ZoneId zone = ZoneId.of(zoneName);
        if ("FIXED_RANGE".equals(period)) return new ReportExecutionRequest(config.from(),config.to(),config.dateField(),
                zoneName,config.filters(),config.page(),config.pageSize(),config.sortBy(),config.sortDirection(),config.groupBy());
        LocalDate today = scheduledAt.atZone(zone).toLocalDate();
        LocalDate from;
        LocalDate to = today.plusDays(1);
        switch (period) {
            case "PREVIOUS_DAY" -> { from=today.minusDays(1); to=today; }
            case "PREVIOUS_WEEK" -> { from=today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).minusWeeks(1); to=from.plusWeeks(1); }
            case "PREVIOUS_MONTH" -> { from=today.minusMonths(1).withDayOfMonth(1); to=today.withDayOfMonth(1); }
            case "MONTH_TO_DATE" -> from=today.withDayOfMonth(1);
            case "YEAR_TO_DATE" -> from=today.withDayOfYear(1);
            case "LAST_7_DAYS" -> from=today.minusDays(6);
            case "LAST_30_DAYS" -> from=today.minusDays(29);
            default -> throw new IllegalArgumentException("Unsupported report period");
        }
        return new ReportExecutionRequest(from.atStartOfDay(zone).toInstant(), to.atStartOfDay(zone).toInstant(),
                config.dateField(), zoneName, config.filters(), config.page(), config.pageSize(), config.sortBy(),
                config.sortDirection(), config.groupBy());
    }

    Authentication currentOwnerAuthentication(long owner) {
        List<String> permissions = jdbc.queryForList("""
                select distinct permission.permission_key
                from users userAccount
                join user_staff_roles assignedRole on assignedRole.user_id = userAccount.id
                join staff_roles staffRole on staffRole.role_key = assignedRole.role_key and staffRole.active = true
                join staff_role_permissions permission on permission.role_key = staffRole.role_key
                where userAccount.id = ? and userAccount.status = 'ACTIVE'
                    and userAccount.identity_type = 'STAFF' and userAccount.must_change_password = false
                """, String.class, owner);
        if (!permissions.contains("REPORT_SCHEDULE_MANAGE")) {
            throw new AccessDeniedException("Scheduled report owner no longer has schedule-management permission.");
        }
        var authorities = new java.util.ArrayList<SimpleGrantedAuthority>();
        authorities.add(new SimpleGrantedAuthority("STAFF_IDENTITY"));
        permissions.stream().map(SimpleGrantedAuthority::new).forEach(authorities::add);
        return new UsernamePasswordAuthenticationToken("scheduled-report-owner", "N/A", authorities);
    }

    private void validateSchedule(ScheduledReportRequest r, Authentication auth) {
        ReportDefinition definition=registry.getVisible(r.reportId(), auth);
        validateFormat(definition, r.preferredFormat());
        validateConfiguration(definition,r.configuration());
        validatedColumns(definition,r.visibleColumns());
        try { ZoneId.of(r.timezone()); } catch (DateTimeException e) { throw new BadRequestException("INVALID_REPORT_TIMEZONE", "Unsupported reporting timezone"); }
        String frequency = r.frequency().toUpperCase();
        if (!List.of("DAILY","WEEKLY","MONTHLY").contains(frequency)) throw new BadRequestException("INVALID_REPORT_SCHEDULE", "Unsupported schedule frequency");
        if (frequency.equals("WEEKLY") && (r.dayOfWeek()==null || r.dayOfWeek()<1 || r.dayOfWeek()>7)) throw new BadRequestException("INVALID_REPORT_SCHEDULE", "Weekly schedules require dayOfWeek from 1 through 7");
        if (frequency.equals("MONTHLY") && (r.dayOfMonth()==null || r.dayOfMonth()<1 || r.dayOfMonth()>28)) throw new BadRequestException("INVALID_REPORT_SCHEDULE", "Monthly schedules require dayOfMonth from 1 through 28");
        if (!List.of("PREVIOUS_DAY","PREVIOUS_WEEK","PREVIOUS_MONTH","MONTH_TO_DATE","YEAR_TO_DATE","LAST_7_DAYS","LAST_30_DAYS","FIXED_RANGE").contains(r.relativePeriod().toUpperCase())) throw new BadRequestException("INVALID_REPORT_PERIOD", "Unsupported relative reporting period");
    }

    private Instant next(ScheduledReportRequest r, Instant now) { return ReportScheduleCalculator.next(now,
            r.frequency().toUpperCase(), r.localExecutionTime(), ZoneId.of(r.timezone()), r.dayOfWeek(), r.dayOfMonth()); }
    private Instant nextFromStored(String id, Instant now) {
        DueSchedule item=jdbc.queryForObject("select id,name,report_id,configuration_json,preferred_format,visible_columns_json,relative_period,owner_user_id,timezone,frequency,local_execution_time,day_of_week,day_of_month from scheduled_report_configurations where id=?",
                (rs,n)->new DueSchedule(rs.getString("id"),rs.getString("name"),rs.getString("report_id"),rs.getString("configuration_json"),rs.getString("preferred_format"),rs.getString("visible_columns_json"),rs.getString("relative_period"),rs.getLong("owner_user_id"),rs.getString("timezone"),rs.getString("frequency"),rs.getTime("local_execution_time").toLocalTime(),(Integer)rs.getObject("day_of_week"),(Integer)rs.getObject("day_of_month")),id);
        return ReportScheduleCalculator.next(now,item.frequency(),item.time(),ZoneId.of(item.timezone()),item.dayOfWeek(),item.dayOfMonth());
    }
    private String insertRun(String scheduleId,String reportId,long owner,String source,Instant scheduled,String timezone) {
        ReportScheduleResponse schedule=scheduleById(scheduleId,owner);
        Instant executionAt=scheduled==null?Instant.now():scheduled;
        ReportExecutionRequest snapshot=resolveRelativeRange(schedule.configuration(),schedule.relativePeriod(),
                executionAt,timezone);
        String id=UUID.randomUUID().toString();
        jdbc.update("insert into scheduled_report_executions(id,schedule_id,report_id,requested_by_user_id,execution_source,status,scheduled_for,reporting_timezone,configuration_snapshot_json,format_snapshot,visible_columns_snapshot_json,created_at) values(?,?,?,?,?,'PENDING',?,?,?,?,?,?)",
                id,scheduleId,reportId,owner,source,scheduled,timezone,json(snapshot),schedule.preferredFormat(),
                json(schedule.visibleColumns()),Instant.now()); return id;
    }
    private void validateFormat(ReportDefinition d,String format) { if (format==null || !d.exportFormats().contains(format.toUpperCase())) throw new BadRequestException("INVALID_REPORT_FORMAT","Export format is not supported for this report"); }
    private void validateConfiguration(ReportDefinition d,ReportExecutionRequest c) { execution.validateRequest(d,c); }
    private long ownerId(Authentication a) { if(a==null || !(a.getPrincipal() instanceof com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal p) || p.getUser().getId()==null) throw notFound(); return p.getUser().getId(); }
    private void requireSaved(String id,long owner) { if(jdbc.queryForList("select id from saved_report_configurations where id=? and owner_user_id=?",String.class,id,owner).isEmpty()) throw notFound(); }
    private void requireSchedule(String id,long owner) { if(jdbc.queryForList("select id from scheduled_report_configurations where id=? and owner_user_id=? and deleted=false",String.class,id,owner).isEmpty()) throw notFound(); }
    private void requireScheduleOwned(String id,long owner) { if(jdbc.queryForList("select id from scheduled_report_configurations where id=? and owner_user_id=?",String.class,id,owner).isEmpty()) throw notFound(); }
    private SavedReportResponse savedById(String id,long owner) { return jdbc.query("select id,name,report_id,preferred_format,favorite,configuration_json,visible_columns_json,created_at,updated_at from saved_report_configurations where id=? and owner_user_id=?",(rs,n)->saved(rs),id,owner).stream().findFirst().orElseThrow(ReportManagementService::notFound); }
    private ReportScheduleResponse scheduleById(String id,long owner) { return jdbc.query("select id,name,report_id,preferred_format,frequency,local_execution_time,timezone,day_of_week,day_of_month,relative_period,enabled,next_execution_at,last_execution_at,configuration_json,visible_columns_json from scheduled_report_configurations where id=? and owner_user_id=?",(rs,n)->schedule(rs),id,owner).stream().findFirst().orElseThrow(ReportManagementService::notFound); }
    private SavedReportResponse saved(ResultSet rs) throws SQLException { return new SavedReportResponse(rs.getString("id"),rs.getString("name"),rs.getString("report_id"),rs.getString("preferred_format"),rs.getBoolean("favorite"),readConfig(rs.getString("configuration_json")),rs.getTimestamp("created_at").toInstant(),rs.getTimestamp("updated_at").toInstant(),readColumns(rs.getString("visible_columns_json"))); }
    private ReportScheduleResponse schedule(ResultSet rs) throws SQLException { return new ReportScheduleResponse(rs.getString("id"),rs.getString("name"),rs.getString("report_id"),rs.getString("preferred_format"),rs.getString("frequency"),rs.getTime("local_execution_time").toLocalTime().toString(),rs.getString("timezone"),(Integer)rs.getObject("day_of_week"),(Integer)rs.getObject("day_of_month"),rs.getString("relative_period"),rs.getBoolean("enabled"),rs.getTimestamp("next_execution_at")==null?null:rs.getTimestamp("next_execution_at").toInstant(),rs.getTimestamp("last_execution_at")==null?null:rs.getTimestamp("last_execution_at").toInstant(),readConfig(rs.getString("configuration_json")),readColumns(rs.getString("visible_columns_json"))); }
    private String json(Object o) { try { return mapper.writeValueAsString(o); } catch(JsonProcessingException e) { throw new IllegalStateException(e); } }
    private ReportExecutionRequest readConfig(String json) { try { return mapper.readValue(json,ReportExecutionRequest.class); } catch(Exception e) { throw new IllegalStateException("Stored report configuration is invalid",e); } }
    private List<String> readColumns(String json) { try { return mapper.readValue(json,mapper.getTypeFactory().constructCollectionType(List.class,String.class)); } catch(Exception e) { throw new IllegalStateException("Stored report columns are invalid",e); } }
    private List<String> validatedColumns(ReportDefinition definition,List<String> requested) {
        List<String> columns=requested==null||requested.isEmpty()?definition.columns().stream().map(c->c.key()).toList():List.copyOf(requested);
        java.util.Set<String> allowed=definition.columns().stream().map(c->c.key()).collect(java.util.stream.Collectors.toSet());
        if(columns.size()>100||columns.stream().distinct().count()!=columns.size()||!allowed.containsAll(columns))
            throw new BadRequestException("INVALID_REPORT_COLUMNS","One or more selected report columns are not available");
        return columns;
    }
    private ReportDefinition withColumns(ReportDefinition d,List<String> selected) {
        java.util.Set<String> keys=java.util.Set.copyOf(selected);
        return new ReportDefinition(d.id(),d.name(),d.description(),d.category(),d.columns().stream().filter(c->keys.contains(c.key())).toList(),d.filters(),d.supportedDateFields(),d.summaryMetrics(),d.visualizations(),d.sortableColumns(),d.groupableColumns(),d.exportFormats(),d.requiredPermissions(),d.sensitiveFields(),d.drillDownTemplate(),d.legacyEndpoint(),d.executable(),d.maximumPeriodDays(),d.maximumPageSize(),d.timeout());
    }
    private static NotFoundException notFound() { return new NotFoundException("REPORT_CONFIGURATION_NOT_FOUND","Report configuration was not found"); }
    private Map<String,Object> rowMap(ResultSet rs) throws SQLException { java.util.LinkedHashMap<String,Object> m=new java.util.LinkedHashMap<>(); for(int i=1;i<=rs.getMetaData().getColumnCount();i++)m.put(rs.getMetaData().getColumnLabel(i),rs.getObject(i)); return m; }
    private record DueSchedule(String id,String name,String reportId,String configurationJson,String format,
            String visibleColumnsJson,String relativePeriod,long owner,String timezone,String frequency,
            LocalTime time,Integer dayOfWeek,Integer dayOfMonth) {}
    private record RunData(String id,String scheduleId,long owner,String timezone,String reportId,ReportExecutionRequest configuration,String format,List<String> visibleColumns) {}
}
