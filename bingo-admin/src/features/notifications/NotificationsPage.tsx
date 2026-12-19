import { useEffect, useMemo, useState } from "react";
import type { ReactNode } from "react";
import { Alert, Box, Button, Card, CardContent, Chip, CircularProgress, Dialog, DialogContent, DialogTitle, Divider, FormControlLabel, Grid, IconButton, MenuItem, Paper, Stack, Switch, Table, TableBody, TableCell, TableContainer, TableHead, TableRow, TextField, Tooltip, Typography } from "@mui/material";
import { Link as RouterLink, useLocation, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { http } from "../../api/http";
import { createNotificationTemplateVersion, failedNotificationDeliveries, notificationDetail, notificationHistory, notificationOverview, notificationRules, notificationTemplates, retryNotificationDelivery, setNotificationTemplateActive, updateNotificationRule, type NotificationHistoryRow } from "../../api/notifications";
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
function localDateTimeInput(value: string | null) {
  if (!value) return "";
  const date = new Date(value);
  const pad = (part: number) => String(part).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth()+1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function NotificationsPage() {
  const { t } = useTranslation(); const location = useLocation();
  const path = location.pathname.replace(/\/$/, "") || "/notifications";
  const pagePath = pages.some(([p]) => p === path) ? path : "/notifications";
  const [params, setParams] = useSearchParams(); const [searchDraft, setSearchDraft] = useState(params.get("playerId") ?? "");
  const [detail, setDetail] = useState<NotificationHistoryRow | null>(null); const [retryId, setRetryId] = useState<number | null>(null);
  const [templateEdit, setTemplateEdit] = useState<Record<string, unknown> | null>(null);
  const client = useQueryClient(); const page = Number(params.get("page") ?? 0); const size = Number(params.get("size") ?? 25);
  const filterParams = useMemo(() => Object.fromEntries(params.entries()), [params]);
  const overview = useQuery({ queryKey: ["admin-notifications","overview"], queryFn: notificationOverview, enabled: pagePath === "/notifications" || pagePath === "/notifications/settings" });
  const history = useQuery({ queryKey: ["admin-notifications","history",filterParams], queryFn: () => notificationHistory(filterParams), enabled: pagePath === "/notifications/history" });
  const detailQuery = useQuery({ queryKey: ["admin-notifications","detail",detail?.notificationId,detail?.playerId], queryFn: () => notificationDetail(detail!.notificationId,detail!.playerId), enabled: Boolean(detail) });
  const templates = useQuery({ queryKey: ["admin-notifications","templates"], queryFn: () => notificationTemplates(), enabled: pagePath === "/notifications/templates" });
  const rules = useQuery({ queryKey: ["admin-notifications","rules"], queryFn: notificationRules, enabled: pagePath === "/notifications/rules" });
  const failed = useQuery({ queryKey: ["admin-notifications","failed",page,size], queryFn: () => failedNotificationDeliveries(page,size), enabled: pagePath === "/notifications/failed" });
  const retry = useMutation({ mutationFn: retryNotificationDelivery, onSuccess: () => { void client.invalidateQueries({ queryKey: ["admin-notifications"] }); setRetryId(null); } });
  const toggleTemplate = useMutation({ mutationFn: ({ id, active }: {id:number;active:boolean}) => setNotificationTemplateActive(id,active), onSuccess: () => void client.invalidateQueries({queryKey:["admin-notifications","templates"]}) });
  const saveTemplate = useMutation({ mutationFn: ({ row, value }: {row:Record<string,unknown>;value:Record<string,unknown>}) => createNotificationTemplateVersion(String(row.event_type),String(row.locale),value), onSuccess: () => { void client.invalidateQueries({queryKey:["admin-notifications","templates"]}); setTemplateEdit(null); } });
  const toggleRule = useMutation({ mutationFn: ({category,channel,enabled}:{category:string;channel:string;enabled:boolean}) => updateNotificationRule(category,channel,enabled), onSuccess: () => void client.invalidateQueries({queryKey:["admin-notifications","rules"]}) });
  const changeParam = (key:string,value:string) => { const next=new URLSearchParams(params); if(value) next.set(key,value); else next.delete(key); next.set("page","0"); setParams(next); };
  const refresh = () => void client.invalidateQueries({ queryKey: ["admin-notifications"] });
  return <Stack spacing={2.5}>
    <AdminPageHeader title={t(pageTitles.get(pagePath) ?? "Notifications")} description={t("Manage notification delivery, content, rules and game reminders.")} actions={<Tooltip title={t("Refresh data")}><IconButton aria-label={t("Refresh data")} onClick={refresh}><Box component="span" aria-hidden="true">↻</Box></IconButton></Tooltip>} />
    {pagePath==="/notifications" && <Overview data={overview.data} loading={overview.isLoading} error={overview.error} />}
    {pagePath==="/notifications/history" && <Stack spacing={2}>
      <Grid container spacing={1.5}>
        <Grid item xs={12} sm={4}><TextField fullWidth size="small" label={t("Player ID")} value={searchDraft} onChange={e=>{setSearchDraft(e.target.value); window.clearTimeout((window as unknown as {notificationFilterTimer?:number}).notificationFilterTimer); (window as unknown as {notificationFilterTimer?:number}).notificationFilterTimer=window.setTimeout(()=>changeParam("playerId",e.target.value),350);}} /></Grid>
        {[["eventType","Event type"],["category","Category"],["channel","Channel"],["priority","Priority"],["deliveryStatus","Delivery status"],["readStatus","Read status"]].map(([key,label])=><Grid item xs={6} sm={4} md={2} key={key}>{key==="eventType"?<TextField fullWidth size="small" label={t(label)} value={params.get(key)??""} onChange={e=>changeParam(key,e.target.value)} />:<TextField select fullWidth size="small" label={t(label)} value={params.get(key)??""} onChange={e=>changeParam(key,e.target.value)}><MenuItem value="">{t("All")}</MenuItem>{(key==="category"?categories:key==="channel"?channels:key==="priority"?["LOW","NORMAL","HIGH","CRITICAL"]:key==="deliveryStatus"?["PENDING","PROCESSING","SENT","FAILED","SKIPPED","EXPIRED"]:["READ","UNREAD"]).map(v=><MenuItem key={v} value={v}>{v}</MenuItem>)}</TextField>}</Grid>)}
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
        <Alert severity="info">{t("In-app financial, wallet, account and security records are essential and cannot be disabled here.")}</Alert>
        {rules.error && <Alert severity="error">{getUserFacingErrorMessage(rules.error) ?? t("Unable to load notification rules.")}</Alert>}
        <DataTable loading={rules.isLoading} rows={rules.data ?? []} columns={["category", "channel", "enabled", "updatedAt"]} render={(row, key) => {
          if (key !== "enabled") return String(row[key] ?? "—");
          return <Switch checked={Boolean(row.enabled)} aria-label={`${t(String(row.category))} ${t(String(row.channel))}`} onChange={e => toggleRule.mutate({ category: String(row.category), channel: String(row.channel), enabled: e.target.checked })} />;
        }} />
      </Stack>
    )}
    {pagePath==="/notifications/reminders" && <ReminderSettings />}
    {pagePath==="/notifications/broadcasts" && <Card variant="outlined"><CardContent><Stack spacing={2}><Typography variant="h6">{t("Player App announcements")}</Typography><Typography color="text.secondary">{t("Broadcasts use the existing Player App announcement records so current banners and read history remain intact.")}</Typography><Button component={RouterLink} to="/player-app" variant="contained">{t("Open announcement management")}</Button></Stack></CardContent></Card>}
    {pagePath==="/notifications/failed" && <Stack spacing={2}>{failed.error&&<Alert severity="error">{getUserFacingErrorMessage(failed.error)??t("Unable to load failed deliveries.")}</Alert>}<DataTable loading={failed.isLoading} rows={failed.data?.content??[]} columns={["deliveryId","notificationId","playerName","channel","errorCode","attempts","lastAttempt","nextRetry","retry"]} render={(row,key)=>key==="retry"?<Button size="small" disabled={Number(row.attempts)>=6||retry.isPending} onClick={()=>setRetryId(Number(row.deliveryId))}>{t("Retry")}</Button>:key==="lastAttempt"||key==="nextRetry"?fmt(row[key]):String(row[key]??"—")}/>{failed.data&&<AdminTablePagination page={page} rowsPerPage={size} count={failed.data.totalElements} onPageChange={(_,next)=>changeParam("page",String(next))} onRowsPerPageChange={e=>changeParam("size",e.target.value)}/>}</Stack>}
    {pagePath==="/notifications/settings" && <Stack spacing={2}><Overview data={overview.data} loading={overview.isLoading} error={overview.error}/><ReminderSettings compact/><Alert severity="info">{t("Provider credentials and secret values are never displayed in this console. Health is shown only when supplied by backend telemetry.")}</Alert></Stack>}
    <Dialog open={Boolean(detail)} onClose={()=>setDetail(null)} fullWidth maxWidth="sm"><DialogTitle>{t("Notification detail")}</DialogTitle><DialogContent>{detailQuery.isLoading?<CircularProgress/>:detailQuery.error?<Alert severity="error">{getUserFacingErrorMessage(detailQuery.error)??t("Notification details are unavailable.")}</Alert>:<Stack spacing={1.2} sx={{pb:2}}>{Object.entries(detailQuery.data??{}).map(([key,value])=><Box key={key}><Typography variant="caption" color="text.secondary">{t(key)}</Typography><Typography sx={{overflowWrap:"anywhere"}}>{value==null?"—":key.toLowerCase().includes("at")?fmt(value):String(value)}</Typography><Divider sx={{mt:1}}/></Box>)}</Stack>}</DialogContent></Dialog>
    <Dialog open={Boolean(templateEdit)} onClose={()=>!saveTemplate.isPending&&setTemplateEdit(null)} fullWidth maxWidth="md"><DialogTitle>{t("Create a new template version")}</DialogTitle><DialogContent><Stack spacing={2} sx={{pt:1}}>{templateEdit&&<><Alert severity="info">{t("Supported variables")}: {String(templateEdit.supported_variables??"—")}</Alert>{saveTemplate.error&&<Alert severity="error">{getUserFacingErrorMessage(saveTemplate.error)??t("Template validation failed.")}</Alert>}{[["titleTemplate","Title","title_template"],["bodyTemplate","Message body","body_template"],["actionLabelTemplate","Action label","action_label_template"],["pushTitleTemplate","Safe push title","push_title_template"],["pushBodyTemplate","Safe push message","push_body_template"]].map(([field,label,key])=><TextField key={field} label={t(label)} multiline={key.includes("body")||key.includes("Body")} minRows={key.includes("body")||key.includes("Body")?2:1} value={String(templateEdit[key]??"")} onChange={e=>setTemplateEdit({...templateEdit,[key]:e.target.value})} />)}<Paper variant="outlined" sx={{p:2}}><Typography variant="subtitle2">{t("Sample preview")}</Typography><Typography>{String(templateEdit.title_template??"").replace(/\{([A-Za-z]+)\}/g,"Sample $1")}</Typography><Typography color="text.secondary">{String(templateEdit.body_template??"").replace(/\{([A-Za-z]+)\}/g,"Sample $1")}</Typography></Paper><Stack direction="row" justifyContent="flex-end" spacing={1}><Button onClick={()=>setTemplateEdit(null)} disabled={saveTemplate.isPending}>{t("Cancel")}</Button><Button variant="contained" onClick={()=>saveTemplate.mutate({row:templateEdit,value:{titleTemplate:templateEdit.title_template,bodyTemplate:templateEdit.body_template,actionLabelTemplate:templateEdit.action_label_template,pushTitleTemplate:templateEdit.push_title_template,pushBodyTemplate:templateEdit.push_body_template}})} disabled={saveTemplate.isPending}>{t("Validate and save version")}</Button></Stack></>}</Stack></DialogContent></Dialog>
    <ConfirmDialog open={retryId!=null} title={t("Retry delivery?")} description={t("This queues another delivery attempt for the existing notification. It does not recreate the business event.")} confirmLabel={t("Queue retry")} cancelLabel={t("Cancel")} onCancel={()=>setRetryId(null)} onConfirm={()=>retryId!=null&&retry.mutate(retryId)} confirming={retry.isPending}/>
  </Stack>;
}

function Overview({data,loading,error}:{data?:Awaited<ReturnType<typeof notificationOverview>>;loading:boolean;error:unknown}) {
  const {t}=useTranslation(); if(loading)return <Box sx={{display:"grid",placeItems:"center",p:6}}><CircularProgress/></Box>;
  if(error)return <Alert severity="error">{getUserFacingErrorMessage(error)??t("Unable to load notification overview.")}</Alert>;
  if(!data)return <Alert severity="info">{t("No notification statistics are available.")}</Alert>;
  const labels:[string,string][]=[["createdToday","Notifications created today"],["providerAcceptedToday","Successful provider submissions today"],["pending","Pending deliveries"],["failed","Failed deliveries"],["expired","Expired deliveries"],["unread","Unread notifications"],["activeRules","Active rules"]];
  const sent=Number(data.totals.sentTotal??0), terminal=Number(data.totals.terminalTotal??0);
  return <Stack spacing={2}><Alert severity="info">{t(data.deliverySemantics.providerAccepted)} {t(data.deliverySemantics.readStatus)}</Alert><Grid container spacing={1.5}>{labels.map(([key,label])=><Grid item xs={6} sm={4} md={3} key={key}><Card variant="outlined"><CardContent><Typography variant="body2" color="text.secondary">{t(label)}</Typography><Typography variant="h4">{Number(data.totals[key]??0).toLocaleString()}</Typography></CardContent></Card></Grid>)}<Grid item xs={6} sm={4} md={3}><Card variant="outlined"><CardContent><Typography variant="body2" color="text.secondary">{t("Provider acceptance rate on terminal external deliveries")}</Typography><Typography variant="h4">{terminal?`${Math.round(sent/terminal*100)}%`:"—"}</Typography></CardContent></Card></Grid></Grid><Grid container spacing={2}><Grid item xs={12} md={6}><Counts title={t("Notifications by category")} rows={data.byCategory}/></Grid><Grid item xs={12} md={6}><Counts title={t("Delivery attempts by channel")} rows={data.byChannel}/></Grid></Grid><Stack direction="row" spacing={1}><Chip label={`${t("Scheduler")}: ${t(data.health.scheduler)}`} color="default"/><Chip label={`${t("Push provider")}: ${t(data.health.pushProvider)}`} color="default"/></Stack></Stack>;
}
function Counts({title,rows}:{title:string;rows:Array<{name:string;value:number}>}){const{t}=useTranslation();return <Card variant="outlined"><CardContent><Typography variant="h6" sx={{mb:1.5}}>{title}</Typography>{rows.length?rows.map(row=><Stack key={row.name} direction="row" justifyContent="space-between" sx={{py:.65}}><Typography>{t(row.name)}</Typography><Typography fontWeight={700}>{Number(row.value).toLocaleString()}</Typography></Stack>):<Typography color="text.secondary">{t("No recorded activity.")}</Typography>}</CardContent></Card>}
function DataTable({rows,columns,loading,render}:{rows:Record<string,unknown>[];columns:string[];loading:boolean;render?:(row:Record<string,unknown>,key:string)=>ReactNode}){const{t}=useTranslation();return <TableContainer component={Paper} variant="outlined" sx={{maxHeight:"68vh"}}><Table stickyHeader size="small"><TableHead><TableRow>{columns.map(key=><TableCell key={key}>{t(key)}</TableCell>)}</TableRow></TableHead><TableBody>{loading?<TableRow><TableCell colSpan={columns.length} align="center"><CircularProgress size={24}/></TableCell></TableRow>:rows.map((row,index)=><TableRow key={String(row.id??row.deliveryId??`${index}`)} hover>{columns.map(key=><TableCell key={key}>{render?render(row,key):String(row[key]??"—")}</TableCell>)}</TableRow>)}{!loading&&!rows.length&&<TableRow><TableCell colSpan={columns.length} align="center">{t("No records found.")}</TableCell></TableRow>}</TableBody></Table></TableContainer>}
function NotificationTable({rows,loading,onSelect}:{rows:NotificationHistoryRow[];loading:boolean;onSelect:(row:NotificationHistoryRow)=>void}){const{t}=useTranslation();return <TableContainer component={Paper} variant="outlined" sx={{maxHeight:"68vh"}}><Table stickyHeader size="small"><TableHead><TableRow>{["Notification ID","Player","Event type","Category","Channel","Priority","Created time","Delivery status","Read status","Attempts","Last attempt"].map(c=><TableCell key={c}>{t(c)}</TableCell>)}</TableRow></TableHead><TableBody>{loading?<TableRow><TableCell colSpan={11} align="center"><CircularProgress size={24}/></TableCell></TableRow>:rows.map((r,i)=><TableRow key={`${r.notificationId}-${r.playerId}-${r.channel??"na"}-${i}`} hover onClick={()=>onSelect(r)} sx={{cursor:"pointer"}}><TableCell>{r.notificationId}</TableCell><TableCell>{r.playerName} · {r.playerId}</TableCell><TableCell>{r.eventType??"—"}</TableCell><TableCell>{r.category}</TableCell><TableCell>{r.channel??"—"}</TableCell><TableCell>{r.priority}</TableCell><TableCell>{fmt(r.createdAt)}</TableCell><TableCell>{r.deliveryStatus??"—"}</TableCell><TableCell>{r.readAt?t("Read"):t("Unread")}</TableCell><TableCell>{r.attempts??0}</TableCell><TableCell>{fmt(r.lastAttempt)}</TableCell></TableRow>)}{!loading&&!rows.length&&<TableRow><TableCell colSpan={11} align="center">{t("No notifications found.")}</TableCell></TableRow>}</TableBody></Table></TableContainer>}
function ReminderSettings({compact=false}:{compact?:boolean}) {
  const {t}=useTranslation(); const client=useQueryClient();
  const query=useQuery({queryKey:["admin-game-reminders"],queryFn:async()=> (await http.get("/api/v1/admin/game-reminders")).data});
  const [value,setValue]=useState<Record<string,unknown>|null>(null); const [confirm,setConfirm]=useState(false);
  useEffect(()=>{if(query.data)setValue(query.data as Record<string,unknown>)},[query.data]);
  const save=useMutation({mutationFn:async()=>{if(!value)throw new Error("Reminder configuration was not loaded");return (await http.put("/api/v1/admin/game-reminders",value)).data},onSuccess:()=>{void client.invalidateQueries({queryKey:["admin-game-reminders"]});setConfirm(false);}});
  const patchValue=(key:string,next:unknown)=>setValue(current=>current?{...current,[key]:next}:current);
  return <Card variant="outlined"><CardContent><Stack spacing={2}>
    <Typography variant="h6">{t("Game reminder configuration")}</Typography>
    {query.error&&<Alert severity="error">{getUserFacingErrorMessage(query.error)??t("Unable to load reminder settings.")}</Alert>}
    {save.error&&<Alert severity="error">{getUserFacingErrorMessage(save.error)??t("Unable to save reminder settings.")}</Alert>}
    {query.isLoading?<CircularProgress/>:value&&<>
      <FormControlLabel control={<Switch checked={Boolean(value.enabled)} onChange={e=>patchValue("enabled",e.target.checked)}/>} label={t("Enable reminder scheduling")}/>
      <TextField select label={t("Recipient mode")} value={String(value.recipientMode??"REGISTERED_ONLY")} onChange={e=>patchValue("recipientMode",e.target.value)}>{["REGISTERED_ONLY","REGISTERED_AND_OPTED_IN_PUBLIC"].map(x=><MenuItem value={x} key={x}>{t(x)}</MenuItem>)}</TextField>
      <TextField label={t("Intervals in minutes before start")} value={Array.isArray(value.intervals)?value.intervals.join(", "):""} onChange={e=>patchValue("intervals",e.target.value.split(",").map(s=>Number(s.trim())).filter(Number.isFinite))} helperText={t("Use comma-separated supported reminder intervals.")}/>
      {!compact&&<>
        <Stack direction="row" spacing={2}><FormControlLabel control={<Switch checked={Boolean(value.inAppEnabled)} onChange={e=>patchValue("inAppEnabled",e.target.checked)}/>} label={t("In-app")}/><FormControlLabel control={<Switch checked={Boolean(value.pushEnabled)} onChange={e=>patchValue("pushEnabled",e.target.checked)}/>} label={t("Push")}/></Stack>
        <FormControlLabel control={<Switch checked={Boolean(value.quietHoursEnabled)} onChange={e=>patchValue("quietHoursEnabled",e.target.checked)}/>} label={t("Quiet hours")}/>
        {Boolean(value.quietHoursEnabled)&&<Grid container spacing={1}><Grid item xs={6}><TextField fullWidth type="time" label={t("Quiet hours start")} InputLabelProps={{shrink:true}} value={String(value.quietStart??"")} onChange={e=>patchValue("quietStart",e.target.value)}/></Grid><Grid item xs={6}><TextField fullWidth type="time" label={t("Quiet hours end")} InputLabelProps={{shrink:true}} value={String(value.quietEnd??"")} onChange={e=>patchValue("quietEnd",e.target.value)}/></Grid><Grid item xs={12}><TextField fullWidth label={t("Quiet-hours timezone")} value={String(value.quietTimezone??"UTC")} onChange={e=>patchValue("quietTimezone",e.target.value)}/></Grid></Grid>}
        <Grid container spacing={1}><Grid item xs={4}><TextField fullWidth type="number" label={t("Frequency limit hours")} value={String(value.frequencyLimitHours??0)} onChange={e=>patchValue("frequencyLimitHours",Number(e.target.value))}/></Grid><Grid item xs={4}><TextField fullWidth type="number" label={t("Reminder expiration minutes")} value={String(value.expirationMinutes??0)} onChange={e=>patchValue("expirationMinutes",Number(e.target.value))}/></Grid><Grid item xs={4}><TextField fullWidth type="number" label={t("Maximum range days")} value={String(value.schedulingRangeDays??0)} onChange={e=>patchValue("schedulingRangeDays",Number(e.target.value))}/></Grid></Grid>
      </>}
      <Button variant="contained" onClick={()=>setConfirm(true)} disabled={save.isPending}>{t("Save reminder settings")}</Button>
    </>}
  </Stack></CardContent><ConfirmDialog open={confirm} title={t("Save reminder configuration?")} description={t("The new configuration will apply to pending reminders according to backend validation.")} confirmLabel={t("Save")} cancelLabel={t("Cancel")} onCancel={()=>setConfirm(false)} onConfirm={()=>save.mutate()} confirming={save.isPending}/></Card>
}
