import { useEffect, useMemo, useState } from "react";
import type { ReactNode } from "react";
import { Alert, Box, Button, Card, CardContent, Chip, CircularProgress, Dialog, DialogContent, DialogTitle, Divider, FormControlLabel, Grid, IconButton, MenuItem, Paper, Stack, Switch, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Tooltip, Typography } from "@mui/material";
import { Link as RouterLink, useLocation, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { http } from "../../api/http";
import { createNotificationTemplateVersion, failedNotificationDeliveries, notificationDetail, notificationEventDefaults, notificationHistory, notificationOverview, notificationRules, notificationTemplates, retryNotificationDelivery, setNotificationTemplateActive, updateNotificationEventDefault, updateNotificationRule, type NotificationHistoryRow } from "../../api/notifications";
import { hasPermission, useSession } from "../../api/session";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { getUserFacingErrorMessage } from "../../api/types";

const pages = [
  ["/notifications", "Overview"], ["/notifications/history", "Notification History"],
  ["/notifications/templates", "Templates"], ["/notifications/rules", "Notification Rules"],
  ["/notifications/reminders", "Game Reminders"], ["/notifications/broadcasts", "Broadcasts"],
  ["/notifications/failed", "Failed Deliveries"], ["/notifications/settings", "Settings"],
] as const;
const categories = ["DEPOSIT","WITHDRAWAL","WIN_CLAIM","PRIZE","WALLET","TICKET","GAME","PRIVATE_GAME","REWARD","ACCOUNT","SECURITY","SUPPORT","ANNOUNCEMENT","SYSTEM"];
const channels = ["IN_APP","PUSH","EMAIL"];
const pageTitles = new Map<string, string>(pages);
function fmt(value: unknown) { return value == null ? "—" : new Date(String(value)).toLocaleString(); }
function deliveryStatusLabel(status: unknown) {
  switch (String(status ?? "")) {
    case "DEFERRED": return "Deferred";
    case "RETRYING": return "Retrying";
    case "FAILED": return "Permanently failed";
    case "SKIPPED": return "Skipped";
    case "EXPIRED": return "Expired";
    case "PROCESSING": return "Processing";
    case "PENDING": return "Pending";
    case "SENT": return "Sent";
    default: return String(status ?? "—");
  }
}
function localDateTimeInput(value: string | null) {
  if (!value) return "";
  const date = new Date(value);
  const pad = (part: number) => String(part).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth()+1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function NotificationsPage() {
  const { t } = useTranslation(); const location = useLocation();
  const authSession = useSession();
  const canView = hasPermission(authSession?.user, "NOTIFICATION_VIEW");
  const canManageTemplates = hasPermission(authSession?.user, "NOTIFICATION_TEMPLATE_MANAGE");
  const canManageRules = hasPermission(authSession?.user, "NOTIFICATION_RULE_MANAGE");
  const canRetry = hasPermission(authSession?.user, "NOTIFICATION_RETRY");
  const canManagePlayerApp = hasPermission(authSession?.user, "ADMIN_PLAYER_APP_MANAGE");
  const path = location.pathname.replace(/\/$/, "") || "/notifications";
  const pagePath = pages.some(([p]) => p === path) ? path : "/notifications";
  const [params, setParams] = useSearchParams(); const [searchDraft, setSearchDraft] = useState(params.get("playerId") ?? "");
  const [detail, setDetail] = useState<NotificationHistoryRow | null>(null); const [retryId, setRetryId] = useState<number | null>(null);
  const [retryReason,setRetryReason]=useState("");
  const [configChange,setConfigChange]=useState<{kind:"rule"|"event";category?:string;eventType?:string;channel:string;enabled:boolean}|null>(null);
  const [templateEdit, setTemplateEdit] = useState<Record<string, unknown> | null>(null);
  const client = useQueryClient(); const page = Number(params.get("page") ?? 0); const size = Number(params.get("size") ?? 25);
  const filterParams = useMemo(() => Object.fromEntries(params.entries()), [params]);
  const overview = useQuery({ queryKey: ["admin-notifications","overview"], queryFn: notificationOverview, enabled: canView && (pagePath === "/notifications" || pagePath === "/notifications/settings" || pagePath === "/notifications/rules") });
  const history = useQuery({ queryKey: ["admin-notifications","history",filterParams], queryFn: () => notificationHistory(filterParams), enabled: canView && pagePath === "/notifications/history" });
  const detailQuery = useQuery({ queryKey: ["admin-notifications","detail",detail?.notificationId,detail?.playerId], queryFn: () => notificationDetail(detail!.notificationId,detail!.playerId), enabled: canView && Boolean(detail) });
  const templates = useQuery({ queryKey: ["admin-notifications","templates"], queryFn: () => notificationTemplates(), enabled: canManageTemplates && pagePath === "/notifications/templates" });
  const rules = useQuery({ queryKey: ["admin-notifications","rules"], queryFn: notificationRules, enabled: canManageRules && pagePath === "/notifications/rules" });
  const eventDefaults=useQuery({queryKey:["admin-notifications","event-defaults"],queryFn:notificationEventDefaults,enabled:canManageRules && pagePath==="/notifications/rules"});
  const failedFilters=useMemo(()=>Object.fromEntries(params.entries()),[params]);
  const failed = useQuery({ queryKey: ["admin-notifications","failed",failedFilters], queryFn: () => failedNotificationDeliveries(failedFilters), enabled: canView && pagePath === "/notifications/failed" });
  const retry = useMutation({ mutationFn: ({id,reason}:{id:number;reason:string})=>retryNotificationDelivery(id,reason), onSuccess: () => { void client.invalidateQueries({ queryKey: ["admin-notifications"] }); setRetryId(null);setRetryReason(""); } });
  const toggleTemplate = useMutation({ mutationFn: ({ id, active }: {id:number;active:boolean}) => setNotificationTemplateActive(id,active), onSuccess: () => void client.invalidateQueries({queryKey:["admin-notifications","templates"]}) });
  const saveTemplate = useMutation({ mutationFn: ({ row, value }: {row:Record<string,unknown>;value:Record<string,unknown>}) => createNotificationTemplateVersion(String(row.event_type),String(row.locale),value), onSuccess: () => { void client.invalidateQueries({queryKey:["admin-notifications","templates"]}); setTemplateEdit(null); } });
  const toggleRule = useMutation({ mutationFn: ({category,channel,enabled}:{category:string;channel:string;enabled:boolean}) => updateNotificationRule(category,channel,enabled), onSuccess: () => void client.invalidateQueries({queryKey:["admin-notifications","rules"]}) });
  const toggleEventDefault=useMutation({mutationFn:({eventType,channel,enabled}:{eventType:string;channel:string;enabled:boolean})=>updateNotificationEventDefault(eventType,channel,enabled),onSuccess:()=>void client.invalidateQueries({queryKey:["admin-notifications","event-defaults"]})});
  const changeParam = (key:string,value:string) => { const next=new URLSearchParams(params); if(value) next.set(key,value); else next.delete(key); next.set("page","0"); setParams(next); };
  const refresh = () => void client.invalidateQueries({ queryKey: ["admin-notifications"] });
  return <Stack spacing={2.5}>
    <AdminPageHeader title={t(pageTitles.get(pagePath) ?? "Notifications")} description={t("Manage notification delivery, content, rules and game reminders.")} actions={<Tooltip title={t("Refresh data")}><IconButton aria-label={t("Refresh data")} onClick={refresh}><Box component="span" aria-hidden="true">↻</Box></IconButton></Tooltip>} />
    {pagePath==="/notifications" && <Overview data={overview.data} loading={overview.isLoading} error={overview.error} />}
    {pagePath==="/notifications/history" && <Stack spacing={2}>
      <Grid container spacing={1.5}>
        <Grid item xs={12} sm={4}><TextField fullWidth size="small" label={t("Player ID")} value={searchDraft} onChange={e=>{setSearchDraft(e.target.value); window.clearTimeout((window as unknown as {notificationFilterTimer?:number}).notificationFilterTimer); (window as unknown as {notificationFilterTimer?:number}).notificationFilterTimer=window.setTimeout(()=>changeParam("playerId",e.target.value),350);}} /></Grid>
        {[["eventType","Event type"],["category","Category"],["channel","Channel"],["priority","Priority"],["deliveryStatus","Delivery status"],["readStatus","Read status"]].map(([key,label])=><Grid item xs={6} sm={4} md={2} key={key}>{key==="eventType"?<TextField fullWidth size="small" label={t(label)} value={params.get(key)??""} onChange={e=>changeParam(key,e.target.value)} />:<TextField select fullWidth size="small" label={t(label)} value={params.get(key)??""} onChange={e=>changeParam(key,e.target.value)}><MenuItem value="">{t("All")}</MenuItem>{(key==="category"?categories:key==="channel"?channels:key==="priority"?["LOW","NORMAL","HIGH","CRITICAL"]:key==="deliveryStatus"?["PENDING","PROCESSING","DEFERRED","RETRYING","SENT","FAILED","SKIPPED","EXPIRED"]:["READ","UNREAD"]).map(v=><MenuItem key={v} value={v}>{v}</MenuItem>)}</TextField>}</Grid>)}
        <Grid item xs={6} sm={3}><TextField fullWidth size="small" type="datetime-local" label={t("From")} InputLabelProps={{shrink:true}} value={localDateTimeInput(params.get("from"))} onChange={e=>changeParam("from",e.target.value?new Date(e.target.value).toISOString():"")} /></Grid>
        <Grid item xs={6} sm={3}><TextField fullWidth size="small" type="datetime-local" label={t("To")} InputLabelProps={{shrink:true}} value={localDateTimeInput(params.get("to"))} onChange={e=>changeParam("to",e.target.value?new Date(e.target.value).toISOString():"")} /></Grid>
      </Grid>
      {history.error && <Alert severity="error">{getUserFacingErrorMessage(history.error) ?? t("Unable to load notifications.")}</Alert>}
      <NotificationTable rows={history.data?.content??[]} loading={history.isLoading} onSelect={setDetail} />
      {history.data && <AdminTablePagination page={page} rowsPerPage={size} count={history.data.totalElements} onPageChange={(_,next)=>changeParam("page",String(next))} onRowsPerPageChange={e=>changeParam("size",e.target.value)} />}
    </Stack>}
    {pagePath === "/notifications/templates" && (
      <Stack spacing={2}>
        {templates.error && <Alert severity="error">{getUserFacingErrorMessage(templates.error) ?? t("Unable to load templates.")}</Alert>}
        <Typography color="text.secondary">{t("Templates are versioned by event and language. Historical notifications retain their rendered content.")}</Typography>
        <DataTable
          loading={templates.isLoading}
          rows={templates.data ?? []}
          columns={["event_type", "category", "locale", "title_template", "body_template", "push_body_template", "supported_variables", "version", "active", "edit"]}
          render={(row, key) => {
            if (key === "edit") return <Button size="small" onClick={() => setTemplateEdit(row)}>{t("Edit version")}</Button>;
            if (key === "active") return <Switch checked={Boolean(row.active)} aria-label={`${t("Active template")} ${String(row.event_type)} ${String(row.locale)}`} onChange={e => toggleTemplate.mutate({ id: Number(row.id), active: e.target.checked })} />;
            if (key === "body_template" || key === "push_body_template") return <Typography variant="body2" sx={{ maxWidth: 300, whiteSpace: "normal" }}>{String(row[key] ?? "—")}</Typography>;
            return String(row[key] ?? "—");
          }}
        />
      </Stack>
    )}
    {pagePath === "/notifications/rules" && (
      <Stack spacing={2}>
        <Alert severity="info">{t("Financial, ticket, claim, prize, wallet, account and security records stay in Player history. In-app rules affect optional messages only; external delivery requires both admin approval and player opt-in. Existing records are retained.")}</Alert>
        <Alert severity="info">{t("Global external delivery")}: {t(overview.data?.globalDeliveryEnabled ? "Enabled" : "Disabled by backend configuration")}. {t("Event channel defaults are applied before category and Player preferences.")}</Alert>
        {rules.error && <Alert severity="error">{getUserFacingErrorMessage(rules.error) ?? t("Unable to load notification rules.")}</Alert>}
        {eventDefaults.error&&<Alert severity="error">{getUserFacingErrorMessage(eventDefaults.error)??t("Unable to load event channel settings.")}</Alert>}
        {toggleRule.error&&<Alert severity="error">{getUserFacingErrorMessage(toggleRule.error)??t("Unable to save notification category settings.")}</Alert>}
        {toggleEventDefault.error&&<Alert severity="error">{getUserFacingErrorMessage(toggleEventDefault.error)??t("Unable to save event channel settings.")}</Alert>}
        <Typography variant="h6">{t("Category channel rules")}</Typography>
        <DataTable loading={rules.isLoading} rows={rules.data ?? []} columns={["category", "channel", "enabled", "updatedAt"]} render={(row, key) => {
          if (key !== "enabled") return String(row[key] ?? "—");
          const mandatory = row.channel === "IN_APP" && ["DEPOSIT","WITHDRAWAL","WIN_CLAIM","PRIZE","WALLET","TICKET","ACCOUNT","SECURITY"].includes(String(row.category));
          return <Switch checked={mandatory || Boolean(row.enabled)} disabled={mandatory} aria-label={`${t(String(row.category))} ${t(String(row.channel))}`} onChange={e => setConfigChange({kind:"rule",category:String(row.category),channel:String(row.channel),enabled:e.target.checked})} />;
        }} />
        <Typography variant="h6">{t("Event channel defaults")}</Typography>
        <DataTable loading={eventDefaults.isLoading} rows={eventDefaults.data??[]} columns={["eventType","channel","enabled","updatedAt"]} render={(row,key)=>key!=="enabled"?String(row[key]??"—"):<Switch checked={Boolean(row.enabled)} aria-label={`${String(row.eventType)} ${String(row.channel)}`} onChange={e=>setConfigChange({kind:"event",eventType:String(row.eventType),channel:String(row.channel),enabled:e.target.checked})}/>}/>
      </Stack>
    )}
    {pagePath==="/notifications/reminders" && canManageRules && <ReminderSettings />}
    {pagePath==="/notifications/broadcasts" && canManagePlayerApp && <Card variant="outlined"><CardContent><Stack spacing={2}><Typography variant="h6">{t("Player App announcements")}</Typography><Typography color="text.secondary">{t("Broadcasts use the existing Player App announcement records so current banners and read history remain intact.")}</Typography><Button component={RouterLink} to="/player-app" variant="contained">{t("Open announcement management")}</Button></Stack></CardContent></Card>}
    {pagePath==="/notifications/failed" && <Stack spacing={2}>
      <Grid container spacing={1.5}>
        <Grid item xs={12} sm={6}><TextField fullWidth size="small" label={t("Search ID, player, event or channel")} value={params.get("search")??""} onChange={e=>changeParam("search",e.target.value)}/></Grid>
        {[ ["status","Delivery status",["FAILED","SKIPPED","EXPIRED"]], ["channel","Delivery channel",channels], ["errorCode","Error type",["MAX_ATTEMPTS","PROVIDER_ERROR","INVALID_DEVICE_TOKEN","UNREGISTERED","EXECUTOR_REJECTED","PLAYER_QUIET_HOURS","FREQUENCY_LIMIT"]] ].map(([key,label,values])=><Grid item xs={12} sm={3} key={String(key)}><TextField select fullWidth size="small" label={t(String(label))} value={params.get(String(key))??""} onChange={e=>changeParam(String(key),e.target.value)}><MenuItem value="">{t("All")}</MenuItem>{(values as string[]).map(value=><MenuItem key={value} value={value}>{t(value)}</MenuItem>)}</TextField></Grid>)}
      </Grid>
      {failed.error&&<Alert severity="error">{getUserFacingErrorMessage(failed.error)??t("Unable to load failed deliveries.")}</Alert>}
      <DataTable loading={failed.isLoading} rows={failed.data?.content??[]} columns={canRetry?["deliveryId","notificationId","playerName","eventType","channel","status","errorCode","attempts","providerFailures","deferrals","lastAttempt","nextRetry","retry"]:["deliveryId","notificationId","playerName","eventType","channel","status","errorCode","attempts","providerFailures","deferrals","lastAttempt","nextRetry"]} render={(row,key)=>key==="retry"?<Button size="small" disabled={retry.isPending||row.status!=="FAILED"||String(row.errorCode??"").startsWith("FCM_")||["INVALID_DEVICE_TOKEN","UNREGISTERED","RECIPIENT_UNAVAILABLE"].includes(String(row.errorCode))} onClick={()=>{setRetryReason("");setRetryId(Number(row.deliveryId))}}>{t("Retry")}</Button>:key==="status"?<Chip size="small" label={t(deliveryStatusLabel(row.status))} color={row.status==="FAILED"?"error":row.status==="EXPIRED"?"default":"warning"} aria-label={`${t("Delivery status")}: ${t(deliveryStatusLabel(row.status))}`}/>:key==="lastAttempt"||key==="nextRetry"?fmt(row[key]):String(row[key]??"—")}/>
      {failed.data&&<AdminTablePagination page={page} rowsPerPage={size} count={failed.data.totalElements} onPageChange={(_,next)=>changeParam("page",String(next))} onRowsPerPageChange={e=>changeParam("size",e.target.value)}/>}</Stack>}
    {pagePath==="/notifications/settings" && <Stack spacing={2}>{canView ? <Overview data={overview.data} loading={overview.isLoading} error={overview.error}/> : null}{canManageRules ? <><Card variant="outlined"><CardContent><Stack spacing={1}><Typography variant="h6">{t("General notification settings")}</Typography><Typography color="text.secondary">{t("Review global external delivery and manage category rules and event channel defaults. Player preferences remain in force for optional channels.")}</Typography><Button component={RouterLink} to="/notifications/rules" variant="outlined" sx={{alignSelf:"flex-start"}}>{t("Manage category and event settings")}</Button></Stack></CardContent></Card><ReminderSettings compact/><Alert severity="info">{t("Provider credentials and secret values are never displayed in this console. Health is shown only when supplied by backend telemetry.")}</Alert></> : null}</Stack>}
    <Dialog open={Boolean(detail)} onClose={()=>setDetail(null)} fullWidth maxWidth="sm"><DialogTitle>{t("Notification detail")}</DialogTitle><DialogContent>{detailQuery.isLoading?<CircularProgress/>:detailQuery.error?<Alert severity="error">{getUserFacingErrorMessage(detailQuery.error)??t("Notification details are unavailable.")}</Alert>:<Stack spacing={1.2} sx={{pb:2}}>{Object.entries(detailQuery.data??{}).map(([key,value])=><Box key={key}><Typography variant="caption" color="text.secondary">{t(key)}</Typography><Typography sx={{overflowWrap:"anywhere"}}>{value==null?"—":key.toLowerCase().includes("at")?fmt(value):String(value)}</Typography><Divider sx={{mt:1}}/></Box>)}</Stack>}</DialogContent></Dialog>
    <Dialog open={Boolean(templateEdit)} onClose={()=>!saveTemplate.isPending&&setTemplateEdit(null)} fullWidth maxWidth="md"><DialogTitle>{t("Create a new template version")}</DialogTitle><DialogContent><Stack spacing={2} sx={{pt:1}}>{templateEdit&&<><Alert severity="info">{t("Supported variables")}: {String(templateEdit.supported_variables??"—")}</Alert>{saveTemplate.error&&<Alert severity="error">{getUserFacingErrorMessage(saveTemplate.error)??t("Template validation failed.")}</Alert>}{[["titleTemplate","Title","title_template"],["bodyTemplate","Message body","body_template"],["actionLabelTemplate","Action label","action_label_template"],["pushTitleTemplate","Safe push title","push_title_template"],["pushBodyTemplate","Safe push message","push_body_template"]].map(([field,label,key])=><TextField key={field} label={t(label)} multiline={key.includes("body")||key.includes("Body")} minRows={key.includes("body")||key.includes("Body")?2:1} value={String(templateEdit[key]??"")} onChange={e=>setTemplateEdit({...templateEdit,[key]:e.target.value})} />)}<Paper variant="outlined" sx={{p:2}}><Typography variant="subtitle2">{t("Sample preview")}</Typography><Typography>{String(templateEdit.title_template??"").replace(/\{([A-Za-z]+)\}/g,"Sample $1")}</Typography><Typography color="text.secondary">{String(templateEdit.body_template??"").replace(/\{([A-Za-z]+)\}/g,"Sample $1")}</Typography></Paper><Stack direction="row" justifyContent="flex-end" spacing={1}><Button onClick={()=>setTemplateEdit(null)} disabled={saveTemplate.isPending}>{t("Cancel")}</Button><Button variant="contained" onClick={()=>saveTemplate.mutate({row:templateEdit,value:{titleTemplate:templateEdit.title_template,bodyTemplate:templateEdit.body_template,actionLabelTemplate:templateEdit.action_label_template,pushTitleTemplate:templateEdit.push_title_template,pushBodyTemplate:templateEdit.push_body_template}})} disabled={saveTemplate.isPending}>{t("Validate and save version")}</Button></Stack></>}</Stack></DialogContent></Dialog>
    <Dialog open={retryId!=null} onClose={()=>!retry.isPending&&setRetryId(null)} fullWidth maxWidth="sm"><DialogTitle>{t("Retry delivery?")}</DialogTitle><DialogContent><Stack spacing={2} sx={{pt:1}}><Alert severity="warning">{t("This queues another delivery attempt for the existing notification. Current Admin and Player preferences are checked again. The action is recorded in the audit log.")}</Alert><TextField autoFocus required fullWidth multiline minRows={2} label={t("Administrative retry reason")} value={retryReason} onChange={e=>setRetryReason(e.target.value)} inputProps={{maxLength:500}} helperText={`${retryReason.length}/500`}/>{retry.error&&<Alert severity="error">{getUserFacingErrorMessage(retry.error)??t("Unable to queue retry.")}</Alert>}<Stack direction="row" justifyContent="flex-end" spacing={1}><Button onClick={()=>setRetryId(null)}>{t("Cancel")}</Button><Button variant="contained" disabled={retry.isPending||!retryReason.trim()} onClick={()=>retryId!=null&&retry.mutate({id:retryId,reason:retryReason.trim()})}>{retry.isPending?t("Queuing retry…"):t("Queue retry")}</Button></Stack></Stack></DialogContent></Dialog>
    <ConfirmDialog open={configChange!==null} title={t("Update notification configuration?")} description={t("This setting affects new and pending optional notification deliveries. Current Player preferences continue to apply.")} confirmLabel={t("Confirm change")} cancelLabel={t("Cancel")} onCancel={()=>setConfigChange(null)} onConfirm={()=>{if(configChange?.kind==="rule"&&configChange.category)toggleRule.mutate({category:configChange.category,channel:configChange.channel,enabled:configChange.enabled});if(configChange?.kind==="event"&&configChange.eventType)toggleEventDefault.mutate({eventType:configChange.eventType,channel:configChange.channel,enabled:configChange.enabled});setConfigChange(null)}} confirming={toggleRule.isPending||toggleEventDefault.isPending}/>
  </Stack>;
}

function Overview({data,loading,error}:{data?:Awaited<ReturnType<typeof notificationOverview>>;loading:boolean;error:unknown}) {
  const {t}=useTranslation(); if(loading)return <Box sx={{display:"grid",placeItems:"center",p:6}}><CircularProgress/></Box>;
  if(error)return <Alert severity="error">{getUserFacingErrorMessage(error)??t("Unable to load notification overview.")}</Alert>;
  if(!data)return <Alert severity="info">{t("No notification statistics are available.")}</Alert>;
  const labels:[string,string][]=[["pendingEvents","Pending outbox events"],["queuedDeliveries","Queued deliveries"],["createdToday","Notifications created today"],["providerAcceptedTotal","Provider-accepted deliveries"],["providerAcceptedToday","Provider-accepted deliveries today"],["pending","Pending or processing deliveries"],["deferred","Deferred deliveries"],["retrying","Retrying deliveries"],["permanentlyFailed","Failed deliveries"],["skipped","Skipped deliveries"],["expired","Expired deliveries"],["oldestPendingAgeSeconds","Oldest pending delivery age (seconds)"],["unread","Unread notifications"],["activeRules","Active rules"]];
  const sent=Number(data.totals.sentTotal??0), terminal=Number(data.totals.terminalTotal??0);
  return <Stack spacing={2}><Alert severity="info">{t(data.deliverySemantics.providerAccepted)} {t(data.deliverySemantics.readStatus)}</Alert><Grid container spacing={1.5}>{labels.map(([key,label])=><Grid item xs={6} sm={4} md={3} key={key}><Card variant="outlined"><CardContent><Typography variant="body2" color="text.secondary">{t(label)}</Typography><Typography variant="h4">{Number(data.totals[key]??0).toLocaleString()}</Typography></CardContent></Card></Grid>)}<Grid item xs={6} sm={4} md={3}><Card variant="outlined"><CardContent><Typography variant="body2" color="text.secondary">{t("Provider acceptance rate on terminal external deliveries")}</Typography><Typography variant="h4">{terminal?`${Math.round(sent/terminal*100)}%`:"—"}</Typography></CardContent></Card></Grid></Grid><Grid container spacing={2}><Grid item xs={12} md={6}><Counts title={t("Notifications by category")} rows={data.byCategory}/></Grid><Grid item xs={12} md={6}><Counts title={t("Delivery attempts by channel")} rows={data.byChannel}/></Grid></Grid><Stack direction="row" spacing={1}><Chip label={`${t("Scheduler")}: ${t(data.health.scheduler)}`} color="default"/><Chip label={`${t("Push provider")}: ${t(data.health.pushProvider)}`} color="default"/></Stack></Stack>;
}
function Counts({title,rows}:{title:string;rows:Array<{name:string;value:number}>}){const{t}=useTranslation();return <Card variant="outlined"><CardContent><Typography variant="h6" sx={{mb:1.5}}>{title}</Typography>{rows.length?rows.map(row=><Stack key={row.name} direction="row" justifyContent="space-between" sx={{py:.65}}><Typography>{t(row.name)}</Typography><Typography fontWeight={700}>{Number(row.value).toLocaleString()}</Typography></Stack>):<Typography color="text.secondary">{t("No recorded activity.")}</Typography>}</CardContent></Card>}
function DataTable({rows,columns,loading,render}:{rows:Record<string,unknown>[];columns:string[];loading:boolean;render?:(row:Record<string,unknown>,key:string)=>ReactNode}){const{t}=useTranslation();return <TableContainer component={Paper} variant="outlined" sx={{maxHeight:"68vh"}}><Table stickyHeader size="small"><TableHead><TableRow>{columns.map(key=><TableCell key={key}>{t(key)}</TableCell>)}</TableRow></TableHead><TableBody>{loading?<TableRow><TableCell colSpan={columns.length} align="center"><CircularProgress size={24}/></TableCell></TableRow>:rows.map((row,index)=><TableRow key={String(row.id??row.deliveryId??`${index}`)} hover>{columns.map(key=><TableCell key={key}>{render?render(row,key):String(row[key]??"—")}</TableCell>)}</TableRow>)}{!loading&&!rows.length&&<TableRow><TableCell colSpan={columns.length} align="center">{t("No records found.")}</TableCell></TableRow>}</TableBody></Table></TableContainer>}
function NotificationTable({rows,loading,onSelect}:{rows:NotificationHistoryRow[];loading:boolean;onSelect:(row:NotificationHistoryRow)=>void}){const{t}=useTranslation();return <TableContainer component={Paper} variant="outlined" sx={{maxHeight:"68vh"}}><Table stickyHeader size="small"><TableHead><TableRow>{["Notification ID","Player","Event type","Category","Channel","Priority","Created time","Delivery status","Read status","Provider attempts","Last attempt"].map(c=><TableCell key={c}>{t(c)}</TableCell>)}</TableRow></TableHead><TableBody>{loading?<TableRow><TableCell colSpan={11} align="center"><CircularProgress size={24}/></TableCell></TableRow>:rows.map((r,i)=><TableRow key={`${r.notificationId}-${r.playerId}-${r.channel??"na"}-${i}`} hover onClick={()=>onSelect(r)} sx={{cursor:"pointer"}}><TableCell>{r.notificationId}</TableCell><TableCell>{r.playerName} · {r.playerId}</TableCell><TableCell>{r.eventType??"—"}</TableCell><TableCell>{r.category}</TableCell><TableCell>{r.channel??"—"}</TableCell><TableCell>{r.priority}</TableCell><TableCell>{fmt(r.createdAt)}</TableCell><TableCell>{r.deliveryStatus?t(deliveryStatusLabel(r.deliveryStatus)):"—"}</TableCell><TableCell>{r.readAt?t("Read"):t("Unread")}</TableCell><TableCell>{r.attempts??0}</TableCell><TableCell>{fmt(r.lastAttempt)}</TableCell></TableRow>)}{!loading&&!rows.length&&<TableRow><TableCell colSpan={11} align="center">{t("No notifications found.")}</TableCell></TableRow>}</TableBody></Table></TableContainer>}
function ReminderSettings({compact=false}:{compact?:boolean}) {
  const {t}=useTranslation(); const client=useQueryClient();
  const query=useQuery({queryKey:["admin-game-reminders"],queryFn:async()=> (await http.get("/api/v1/admin/game-reminders")).data});
  const [value,setValue]=useState<Record<string,unknown>|null>(null); const [confirm,setConfirm]=useState(false);
  useEffect(()=>{if(query.data)setValue(query.data as Record<string,unknown>)},[query.data]);
  const dirty=Boolean(query.data&&value&&JSON.stringify(query.data)!==JSON.stringify(value));
  let timezoneValid=true;try{if(value?.quietTimezone)Intl.DateTimeFormat("en",{timeZone:String(value.quietTimezone)}).format()}catch{timezoneValid=false}
  const intervalsValid=Array.isArray(value?.intervals)&&value.intervals.length>0&&value.intervals.every((n)=>Number.isInteger(n)&&Number(n)>0);
  useEffect(()=>{if(!dirty)return;const warn=(event:BeforeUnloadEvent)=>{event.preventDefault();event.returnValue=""};window.addEventListener("beforeunload",warn);return()=>window.removeEventListener("beforeunload",warn)},[dirty]);
  const save=useMutation({mutationFn:async()=>{if(!value)throw new Error("Reminder configuration was not loaded");return (await http.put("/api/v1/admin/game-reminders",value)).data},onSuccess:()=>{void client.invalidateQueries({queryKey:["admin-game-reminders"]});setConfirm(false);}});
  const patchValue=(key:string,next:unknown)=>setValue(current=>current?{...current,[key]:next}:current);
  return <Card variant="outlined"><CardContent><Stack spacing={2}>
    <Typography variant="h6">{t("Game reminder configuration")}</Typography>
    {dirty&&<Alert severity="warning">{t("You have unsaved changes.")}</Alert>}
    {query.error&&<Alert severity="error">{getUserFacingErrorMessage(query.error)??t("Unable to load reminder settings.")}</Alert>}
    {save.error&&<Alert severity="error">{getUserFacingErrorMessage(save.error)??t("Unable to save reminder settings.")}</Alert>}
    {query.isLoading?<CircularProgress/>:value&&<>
      <FormControlLabel control={<Switch checked={Boolean(value.enabled)} onChange={e=>patchValue("enabled",e.target.checked)}/>} label={t("Enable reminder scheduling")}/>
      <TextField select label={t("Recipient mode")} value={String(value.recipientMode??"REGISTERED_ONLY")} onChange={e=>patchValue("recipientMode",e.target.value)}>{["REGISTERED_ONLY","REGISTERED_AND_OPTED_IN_PUBLIC"].map(x=><MenuItem value={x} key={x}>{t(x)}</MenuItem>)}</TextField>
      <TextField label={t("Intervals in minutes before start")} value={Array.isArray(value.intervals)?value.intervals.join(", "):""} onChange={e=>patchValue("intervals",e.target.value.split(",").map(s=>Number(s.trim())).filter(Number.isFinite))} helperText={t("Use comma-separated supported reminder intervals.")}/>
      {(!intervalsValid||!timezoneValid)&&<Alert severity="error">{t("Enter positive reminder intervals and a valid IANA timezone before saving.")}</Alert>}
      {!compact&&<>
        <Stack direction="row" spacing={2}><FormControlLabel control={<Switch checked={Boolean(value.inAppEnabled)} onChange={e=>patchValue("inAppEnabled",e.target.checked)}/>} label={t("In-app")}/><FormControlLabel control={<Switch checked={Boolean(value.pushEnabled)} onChange={e=>patchValue("pushEnabled",e.target.checked)}/>} label={t("Push")}/></Stack>
        <FormControlLabel control={<Switch checked={Boolean(value.quietHoursEnabled)} onChange={e=>patchValue("quietHoursEnabled",e.target.checked)}/>} label={t("Quiet hours")}/>
        {Boolean(value.quietHoursEnabled)&&<Grid container spacing={1}><Grid item xs={6}><TextField fullWidth type="time" label={t("Quiet hours start")} InputLabelProps={{shrink:true}} value={String(value.quietStart??"")} onChange={e=>patchValue("quietStart",e.target.value)}/></Grid><Grid item xs={6}><TextField fullWidth type="time" label={t("Quiet hours end")} InputLabelProps={{shrink:true}} value={String(value.quietEnd??"")} onChange={e=>patchValue("quietEnd",e.target.value)}/></Grid><Grid item xs={12}><TextField fullWidth label={t("Quiet-hours timezone")} value={String(value.quietTimezone??"UTC")} onChange={e=>patchValue("quietTimezone",e.target.value)}/></Grid></Grid>}
        <Grid container spacing={1}><Grid item xs={4}><TextField fullWidth type="number" label={t("Frequency limit hours")} value={String(value.frequencyLimitHours??0)} onChange={e=>patchValue("frequencyLimitHours",Number(e.target.value))}/></Grid><Grid item xs={4}><TextField fullWidth type="number" label={t("Reminder expiration minutes")} value={String(value.expirationMinutes??0)} onChange={e=>patchValue("expirationMinutes",Number(e.target.value))}/></Grid><Grid item xs={4}><TextField fullWidth type="number" label={t("Maximum range days")} value={String(value.schedulingRangeDays??0)} onChange={e=>patchValue("schedulingRangeDays",Number(e.target.value))}/></Grid></Grid>
      </>}
      <Button variant="contained" onClick={()=>setConfirm(true)} disabled={save.isPending||!dirty||!intervalsValid||!timezoneValid}>{t("Save reminder settings")}</Button>
    </>}
  </Stack></CardContent><ConfirmDialog open={confirm} title={t("Save reminder configuration?")} description={t("The new configuration will apply to pending reminders according to backend validation.")} confirmLabel={t("Save")} cancelLabel={t("Cancel")} onCancel={()=>setConfirm(false)} onConfirm={()=>save.mutate()} confirming={save.isPending}/></Card>
}
