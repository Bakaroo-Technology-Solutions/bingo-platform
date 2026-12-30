import { useMutation, useQuery } from "@tanstack/react-query";
import {
  Alert, Box, Button, Card, CardContent, Checkbox, Chip, CircularProgress, FormControl,
  FormControlLabel, InputLabel, MenuItem, Pagination, Select, Stack, Table, TableBody,
  TableCell, TableContainer, TableHead, TableRow, TextField, Typography,
} from "@mui/material";
import { useEffect, useMemo, useState } from "react";
import { useLocation, useNavigate, useNavigationType, useSearchParams } from "react-router-dom";
import { useTranslation } from "react-i18next";
import { executeReport, exportReport, reportingCatalog, type ReportDefinition, type ReportExecutionRequest, type ReportExecutionResponse } from "../../api/admin";
import { hasPermission, useSession } from "../../api/session";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { ListRefreshButton } from "../../components/ListRefreshButton";
import { EthiopianDatePicker } from "../../components/EthiopianDatePicker";
import { ReportManagementPanel } from "./ReportManagementPanel";
import { currentCalendarPreference, ethiopianDateInputToGregorianDate, formatEthiopianDateInput } from "../../utils/ethiopianDateTime";

const favoritesKey = "bingo-admin-report-favorites";
const recentKey = "bingo-admin-report-recent";

function localDate(date: Date) {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;
}

function safeDateValue(value: string | null, fallback: string) {
  return value && /^\d{4}-\d{2}-\d{2}$/.test(value) && !Number.isNaN(Date.parse(`${value}T00:00:00Z`)) ? value : fallback;
}

function safeTimezone(value: string | null, fallback: string) {
  try { if (value) new Intl.DateTimeFormat("en", { timeZone: value }); return value || fallback; } catch { return fallback; }
}

function dateInZone(value: string, timezone: string, end = false) {
  const [year, month, day] = value.split("-").map(Number);
  if (!year || !month || !day || month < 1 || month > 12 || day < 1 || day > 31) return "";
  const target = Date.UTC(year, month - 1, day, end ? 23 : 0, end ? 59 : 0, end ? 59 : 0, end ? 999 : 0);
  let instant = target;
  for (let i = 0; i < 3; i += 1) {
    const parts = new Intl.DateTimeFormat("en-CA", { timeZone: timezone, year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit", hourCycle: "h23" }).formatToParts(new Date(instant));
    const part = (name: string) => Number(parts.find((entry) => entry.type === name)?.value ?? 0);
    const represented = Date.UTC(part("year"), part("month") - 1, part("day"), part("hour"), part("minute"), part("second"), end ? 999 : 0);
    instant += target - represented;
  }
  return Number.isFinite(instant) ? new Date(instant).toISOString() : "";
}

function initialFavorites() {
  try { return JSON.parse(localStorage.getItem(favoritesKey) ?? "[]") as string[]; } catch { return []; }
}
function initialRecent() {
  try { return JSON.parse(localStorage.getItem(recentKey) ?? "[]") as string[]; } catch { return []; }
}
function categoryLabel(category: string, t: (value: string) => string) {
  const title = category.toLowerCase().split("_").join(" ").replace(/\b\w/g, (letter: string) => letter.toUpperCase());
  return t(title === "Finance" ? "Financial" : title);
}
function metadataLabel(value: string, t: (value: string) => string) {
  const label = value.replace(/([a-z])([A-Z])/g, "$1 $2").replace(/^./, (letter) => letter.toUpperCase());
  return t(label);
}
function formatCell(value: unknown, dataType: string, timezone: string, calendar: string, currency?: unknown) {
  if (value == null || value === "") return "—";
  if (dataType === "DATE_TIME") {
    const date = new Date(String(value));
    if (calendar === "ETHIOPIAN") return new Intl.DateTimeFormat("en-US-u-ca-ethiopic", { dateStyle: "medium", timeStyle: "short", timeZone: timezone }).format(date);
    return new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short", timeZone: timezone, hour12: true }).format(date);
  }
  if (dataType === "CURRENCY") return String(value);
  if (dataType === "DECIMAL" && currency) return `${String(value)} ${String(currency)}`;
  if (typeof value === "object") return JSON.stringify(value);
  return String(value);
}

export function ReportsPage() {
  const { t } = useTranslation();
  const authSession = useSession();
  const canViewReports = hasPermission(authSession?.user, "REPORT_VIEW");
  const canManageReports = hasPermission(authSession?.user, "REPORT_SCHEDULE_MANAGE");
  const canExport = hasPermission(authSession?.user, "REPORT_EXPORT");
  const location = useLocation();
  const navigate = useNavigate();
  const navigationType = useNavigationType();
  const [searchParams, setSearchParams] = useSearchParams();
  const catalogQuery = useQuery({
    queryKey: ["reporting-catalog"],
    queryFn: reportingCatalog,
    staleTime: 60_000,
    enabled: canViewReports || canManageReports,
  });
  const reports = useMemo(() => catalogQuery.data ?? [], [catalogQuery.data]);
  const requestedId = searchParams.get("report") ?? "";
  const [selectedId, setSelectedId] = useState(requestedId);
  const [search, setSearch] = useState(searchParams.get("q") ?? "");
  const [category, setCategory] = useState(searchParams.get("category") ?? "ALL");
  const [from, setFrom] = useState(safeDateValue(searchParams.get("from"), localDate(new Date(Date.now() - 6 * 86400000))));
  const [to, setTo] = useState(safeDateValue(searchParams.get("to"), localDate(new Date())));
  const detectedTimezone = Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
  const [timezone, setTimezone] = useState(safeTimezone(searchParams.get("timezone"), detectedTimezone));
  const [dateField, setDateField] = useState(searchParams.get("dateField") ?? "");
  const [filters, setFilters] = useState<Record<string, string>>(() => Object.fromEntries(
    Array.from(searchParams.entries()).filter(([key]) => key.startsWith("f_")).map(([key, value]) => [key.slice(2), value]),
  ));
  const [page, setPage] = useState(() => { const requested = Number(searchParams.get("page") ?? 0); return Number.isInteger(requested) && requested >= 0 ? requested : 0; });
  const [pageSize, setPageSize] = useState(() => {
    const requested = Number(searchParams.get("pageSize") ?? 25);
    return Number.isInteger(requested) && requested > 0 && requested <= 100 ? requested : 25;
  });
  const [sortBy, setSortBy] = useState(searchParams.get("sort") ?? "");
  const [sortDirection, setSortDirection] = useState<"ASC" | "DESC">((searchParams.get("direction")?.toUpperCase() === "DESC" ? "DESC" : "ASC"));
  const [favorites, setFavorites] = useState(initialFavorites);
  const [recent, setRecent] = useState(initialRecent);
  const [hiddenColumns, setHiddenColumns] = useState<string[]>([]);
  const [exportFormat, setExportFormat] = useState("CSV");
  const calendar = currentCalendarPreference();
  const selected = reports.find((report) => report.id === selectedId);
  const missingRequiredFilter = selected?.filters.some((filter) => filter.required && !filters[filter.key]?.trim()) ?? false;
  const availableCategories = useMemo(() => Array.from(new Set(reports.map((report) => report.category))), [reports]);
  const visibleReports = useMemo(() => reports.filter((report) =>
    (category === "ALL" || report.category === category)
    && `${report.name} ${report.description} ${report.category}`.toLowerCase().includes(search.toLowerCase())), [reports, category, search]);

  useEffect(() => {
    if (!selectedId && reports.length) setSelectedId(reports[0].id);
  }, [selectedId, reports]);

  useEffect(() => {
    if (navigationType === "POP" && requestedId && reports.some((report) => report.id === requestedId)
      && requestedId !== selectedId) setSelectedId(requestedId);
  }, [navigationType, requestedId, reports, selectedId]);

  useEffect(() => {
    const next = new URLSearchParams(searchParams);
    const entries: Record<string, string> = { report: selectedId, q: search, category, from, to, timezone, dateField, page: String(page), pageSize: String(pageSize), sort: sortBy, direction: sortDirection };
    Object.entries(entries).forEach(([key, value]) => value ? next.set(key, value) : next.delete(key));
    Array.from(next.keys()).filter((key) => key.startsWith("f_")).forEach((key) => next.delete(key));
    Object.entries(filters).forEach(([key, value]) => value ? next.set(`f_${key}`, value) : undefined);
    if (next.toString() !== searchParams.toString()) setSearchParams(next, { replace: true });
  }, [selectedId, search, category, from, to, timezone, dateField, page, pageSize, sortBy, sortDirection, filters, searchParams, setSearchParams]);

  const request = useMemo<ReportExecutionRequest | null>(() => {
    if (!selected) return null;
    if (!/^\d{4}-\d{2}-\d{2}$/.test(from) || !/^\d{4}-\d{2}-\d{2}$/.test(to)
      || Number.isNaN(Date.parse(`${from}T00:00:00Z`)) || Number.isNaN(Date.parse(`${to}T00:00:00Z`))) return null;
    const applicable: Record<string, string> = {};
    selected.filters.forEach(({ key }) => { if (filters[key]?.trim()) applicable[key] = filters[key].trim(); });
    const zonedFrom=dateInZone(from,timezone);
    const zonedTo=dateInZone(to,timezone,true);
    if(!zonedFrom||!zonedTo)return null;
    return {
      from: zonedFrom, to: new Date(new Date(zonedTo).getTime() + 1).toISOString(),
      dateField: selected.supportedDateFields.includes(dateField) ? dateField : selected.supportedDateFields[0], timezone, filters: applicable,
      page, pageSize: Math.min(pageSize, selected.maximumPageSize),
      sortBy: selected.sortableColumns.includes(sortBy) ? sortBy : undefined, sortDirection,
    };
  }, [selected, from, to, timezone, dateField, filters, page, pageSize, sortBy, sortDirection]);
  const reportQuery = useQuery({
    queryKey: ["report-execution", selectedId, request],
    queryFn: ({ signal }) => request ? executeReport(selectedId, request, signal) : Promise.reject(new Error("Choose a report.")),
    enabled: canViewReports && Boolean(selected?.executable && request && searchParams.get("run") === "1"),
    retry: 1,
  });
  const availableExportFormats = selected?.exportFormats ?? [];
  const activeExportFormat = availableExportFormats.includes(exportFormat) ? exportFormat : availableExportFormats[0] ?? "CSV";
  const exportMutation = useMutation({ mutationFn: () => request ? exportReport(selectedId, request, activeExportFormat) : Promise.reject(new Error("Choose a report.")), onSuccess: (blob) => {
    const url = URL.createObjectURL(blob); const link = document.createElement("a"); link.href = url; link.download = `${selectedId}.${activeExportFormat.toLowerCase() === "print" ? "html" : activeExportFormat.toLowerCase()}`; link.click(); URL.revokeObjectURL(url);
  } });
  const result: ReportExecutionResponse | undefined = searchParams.get("run") === "1" ? reportQuery.data : undefined;
  const invalidRange = !request || Boolean(request && (new Date(request.from) >= new Date(request.to)
    || new Date(request.to).getTime() - new Date(request.from).getTime() > (selected?.maximumPeriodDays ?? 366) * 86400000));
  const visibleColumns = selected?.columns.filter((column) => !hiddenColumns.includes(column.key)) ?? [];
  const managementView = location.pathname === "/reports/saved" ? "saved"
    : location.pathname === "/reports/scheduled" ? "scheduled"
      : location.pathname === "/reports/history" ? "history" : "all";
  const isCatalogView = managementView === "all";
  const pageTitle = managementView === "saved" ? t("nav.savedReports")
    : managementView === "scheduled" ? t("nav.scheduledReports")
      : managementView === "history" ? t("nav.executionHistory") : t("nav.reports");
  function chooseReport(report: ReportDefinition) {
    setSelectedId(report.id);
    setPage(0); setSortBy(""); setFilters({}); setHiddenColumns([]); setDateField(report.supportedDateFields[0] ?? "");
    const params = new URLSearchParams(searchParams); params.set("report", report.id); params.delete("run");
    Array.from(params.keys()).filter((key) => key.startsWith("f_")).forEach((key) => params.delete(key));
    setSearchParams(params, { replace: true });
    const nextRecent = [report.id, ...recent.filter((id) => id !== report.id)].slice(0, 6);
    setRecent(nextRecent); localStorage.setItem(recentKey, JSON.stringify(nextRecent));
  }
  function toggleFavorite(id: string) {
    const next = favorites.includes(id) ? favorites.filter((item) => item !== id) : [...favorites, id];
    setFavorites(next); localStorage.setItem(favoritesKey, JSON.stringify(next));
  }
  function runReport() {
    if (!canViewReports || !selected || !selected.executable || !request || invalidRange) return;
    const next = new URLSearchParams(searchParams); next.set("run", "1"); next.set("page", "0"); setSearchParams(next, { replace: true }); setPage(0);
    const nextRecent = [selected.id, ...recent.filter((id) => id !== selected.id)].slice(0, 6); setRecent(nextRecent); localStorage.setItem(recentKey, JSON.stringify(nextRecent));
  }
  function setPreset(preset: string) {
    const now = new Date(); const monday = new Date(now); monday.setDate(now.getDate() - ((now.getDay() + 6) % 7));
    const previousMonday = new Date(monday); previousMonday.setDate(monday.getDate() - 7);
    const firstMonth = new Date(now.getFullYear(), now.getMonth(), 1);
    const previousMonthStart = new Date(now.getFullYear(), now.getMonth() - 1, 1);
    const previousMonthEnd = new Date(firstMonth); previousMonthEnd.setDate(0);
    const quarter = Math.floor(now.getMonth() / 3) * 3;
    const quarterStart = new Date(now.getFullYear(), quarter, 1);
    const previousQuarterStart = new Date(now.getFullYear(), quarter - 3, 1);
    const previousQuarterEnd = new Date(quarterStart); previousQuarterEnd.setDate(0);
    if (preset === "TODAY") { setFrom(localDate(now)); setTo(localDate(now)); }
    if (preset === "YESTERDAY") { const yesterday = new Date(now); yesterday.setDate(now.getDate() - 1); setFrom(localDate(yesterday)); setTo(localDate(yesterday)); }
    if (preset === "LAST_7") { const d = new Date(now); d.setDate(now.getDate() - 6); setFrom(localDate(d)); setTo(localDate(now)); }
    if (preset === "LAST_30") { const d = new Date(now); d.setDate(now.getDate() - 29); setFrom(localDate(d)); setTo(localDate(now)); }
    if (preset === "THIS_WEEK") { setFrom(localDate(monday)); setTo(localDate(now)); }
    if (preset === "THIS_MONTH") { setFrom(localDate(firstMonth)); setTo(localDate(now)); }
    if (preset === "PREVIOUS_WEEK") { const end = new Date(monday); end.setDate(end.getDate() - 1); setFrom(localDate(previousMonday)); setTo(localDate(end)); }
    if (preset === "PREVIOUS_MONTH") { setFrom(localDate(previousMonthStart)); setTo(localDate(previousMonthEnd)); }
    if (preset === "THIS_QUARTER") { setFrom(localDate(quarterStart)); setTo(localDate(now)); }
    if (preset === "PREVIOUS_QUARTER") { setFrom(localDate(previousQuarterStart)); setTo(localDate(previousQuarterEnd)); }
    if (preset === "THIS_YEAR") { setFrom(`${now.getFullYear()}-01-01`); setTo(localDate(now)); }
    if (preset === "PREVIOUS_YEAR") { setFrom(`${now.getFullYear() - 1}-01-01`); setTo(`${now.getFullYear() - 1}-12-31`); }
    setPage(0);
  }

  return <AdminTablePage><Stack spacing={2.5}>
    <AdminPageHeader title={pageTitle} description={isCatalogView ? t("Explore authorized reports using verified operational records and financial definitions.") : undefined} />
    {catalogQuery.isLoading ? <Box sx={{ display: "flex", justifyContent: "center", p: 5 }}><CircularProgress /></Box> : null}
    {catalogQuery.isError ? <Alert severity="error" action={<Button color="inherit" onClick={() => void catalogQuery.refetch()}>{t("Retry")}</Button>}>{getUserFacingErrorMessage(catalogQuery.error) ?? t("Reports could not be loaded.")}</Alert> : null}
    {catalogQuery.isSuccess && isCatalogView ? <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", lg: "minmax(260px, 320px) minmax(0, 1fr)" }, gap: 2, minWidth: 0 }}>
      <Card variant="outlined" sx={{ minWidth: 0 }}><CardContent><Stack spacing={2}>
        <Typography variant="h6" fontWeight={700}>{t("Report catalog")}</Typography>
        <TextField size="small" label={t("Search reports")} value={search} onChange={(event) => setSearch(event.target.value)} />
        <FormControl size="small"><InputLabel id="report-category-label">{t("Category")}</InputLabel><Select labelId="report-category-label" label={t("Category")} value={category} onChange={(event) => setCategory(event.target.value)}><MenuItem value="ALL">{t("All categories")}</MenuItem>{availableCategories.map((item) => <MenuItem key={item} value={item}>{categoryLabel(item, t)}</MenuItem>)}</Select></FormControl>
        {favorites.length ? <Box><Typography variant="caption" color="text.secondary">{t("Favorites")}</Typography><Stack direction="row" flexWrap="wrap" gap={0.5}>{favorites.map((id) => { const report = reports.find((item) => item.id === id); return report ? <Chip key={id} size="small" label={t(report.name)} onClick={() => chooseReport(report)} /> : null; })}</Stack></Box> : null}
        {recent.length ? <Box><Typography variant="caption" color="text.secondary">{t("Recently viewed")}</Typography><Stack direction="row" flexWrap="wrap" gap={0.5}>{recent.map((id) => { const report = reports.find((item) => item.id === id); return report ? <Chip key={id} size="small" variant="outlined" label={t(report.name)} onClick={() => chooseReport(report)} /> : null; })}</Stack></Box> : null}
        <Box sx={{ maxHeight: { lg: "calc(100vh - 440px)" }, overflowY: "auto" }}>
          {visibleReports.map((report) => <Box key={report.id} sx={{ borderRadius: 1, mb: 0.5, color: "text.primary", bgcolor: selectedId === report.id ? "action.selected" : "transparent", "&:hover": { bgcolor: "action.hover" } }}>
            <Stack direction="row" justifyContent="space-between" alignItems="flex-start" gap={0.5}>
              <Button color="inherit" aria-pressed={selectedId === report.id} onClick={() => chooseReport(report)} sx={{ flex: 1, minWidth: 0, p: 1.25, textAlign: "left", alignItems: "flex-start", justifyContent: "flex-start", textTransform: "none", whiteSpace: "normal" }}>
                <Box><Typography variant="subtitle2" fontWeight={700}>{t(report.name)}</Typography><Typography variant="caption" color="text.secondary" display="block">{categoryLabel(report.category, t)}</Typography><Typography variant="body2" color="text.secondary">{t(report.description)}</Typography></Box>
              </Button>
              <Button size="small" aria-label={t(favorites.includes(report.id) ? "Remove favorite" : "Add favorite")} onClick={() => toggleFavorite(report.id)}>{favorites.includes(report.id) ? "★" : "☆"}</Button>
            </Stack>
            {!report.executable ? <Chip size="small" sx={{ mt: 0.75 }} label={t("Catalog only · runner unavailable")} /> : null}
          </Box>)}
          {!visibleReports.length ? <Typography color="text.secondary" p={1}>{t("No reports match your search.")}</Typography> : null}
        </Box>
      </Stack></CardContent></Card>

      <Stack spacing={2} minWidth={0}>
        {selected ? <>
          <Card variant="outlined"><CardContent><Stack spacing={1.5}>
            <Stack direction={{ xs: "column", sm: "row" }} justifyContent="space-between" gap={1}><Box><Typography variant="h5" fontWeight={700}>{t(selected.name)}</Typography><Typography color="text.secondary">{t(selected.description)}</Typography></Box><Chip label={categoryLabel(selected.category, t)} color="primary" variant="outlined" /></Stack>
            {!selected.executable ? <Alert severity="info">{t("This report is listed in the catalog but is not available in the shared report runner yet.")}</Alert> : null}
            {selected.executable ? <>
              <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", sm: "repeat(2, minmax(0, 1fr))", xl: "repeat(4, minmax(0, 1fr))" }, gap: 1.5 }}>
                {calendar === "ETHIOPIAN" ? <><EthiopianDatePicker label={t("From")} value={formatEthiopianDateInput(`${from}T12:00:00Z`)} onChange={(value) => { const date = ethiopianDateInputToGregorianDate(value); if (date) setFrom(date); }} /><EthiopianDatePicker label={t("To")} value={formatEthiopianDateInput(`${to}T12:00:00Z`)} onChange={(value) => { const date = ethiopianDateInputToGregorianDate(value); if (date) setTo(date); }} /></> : <><TextField type="date" label={t("From")} value={from} onChange={(event) => setFrom(event.target.value)} InputLabelProps={{ shrink: true }} /><TextField type="date" label={t("To")} value={to} onChange={(event) => setTo(event.target.value)} InputLabelProps={{ shrink: true }} /></>}
                <FormControl><InputLabel id="report-timezone-label">{t("Reporting timezone")}</InputLabel><Select labelId="report-timezone-label" label={t("Reporting timezone")} value={timezone} onChange={(event) => setTimezone(event.target.value)}>{Array.from(new Set([detectedTimezone, "UTC", "Africa/Addis_Ababa", "Europe/London", "America/New_York"])).map((zone) => <MenuItem key={zone} value={zone}>{zone}</MenuItem>)}</Select></FormControl>
                <FormControl><InputLabel id="date-preset-label">{t("Quick date range")}</InputLabel><Select labelId="date-preset-label" label={t("Quick date range")} value="" onChange={(event) => setPreset(event.target.value)}><MenuItem value="TODAY">{t("Today")}</MenuItem><MenuItem value="YESTERDAY">{t("Yesterday")}</MenuItem><MenuItem value="LAST_7">{t("Last 7 days")}</MenuItem><MenuItem value="LAST_30">{t("Last 30 days")}</MenuItem><MenuItem value="THIS_WEEK">{t("This week")}</MenuItem><MenuItem value="PREVIOUS_WEEK">{t("Previous week")}</MenuItem><MenuItem value="THIS_MONTH">{t("This month")}</MenuItem><MenuItem value="PREVIOUS_MONTH">{t("Previous month")}</MenuItem><MenuItem value="THIS_QUARTER">{t("This quarter")}</MenuItem><MenuItem value="PREVIOUS_QUARTER">{t("Previous quarter")}</MenuItem><MenuItem value="THIS_YEAR">{t("This year")}</MenuItem><MenuItem value="PREVIOUS_YEAR">{t("Previous year")}</MenuItem></Select></FormControl>
                {selected.filters.map((filter) => filter.allowedValues.length ? <FormControl key={filter.key} required={filter.required}><InputLabel id={`filter-${filter.key}`}>{metadataLabel(filter.label, t)}</InputLabel><Select labelId={`filter-${filter.key}`} label={metadataLabel(filter.label, t)} value={filters[filter.key] ?? ""} onChange={(event) => { setFilters((current) => ({ ...current, [filter.key]: event.target.value })); setPage(0); }}><MenuItem value="">{t("All")}</MenuItem>{filter.allowedValues.map((value) => <MenuItem key={value} value={value}>{t(value)}</MenuItem>)}</Select></FormControl> : <TextField key={filter.key} label={metadataLabel(filter.label, t)} required={filter.required} value={filters[filter.key] ?? ""} onChange={(event) => { setFilters((current) => ({ ...current, [filter.key]: event.target.value })); setPage(0); }} />)}
              </Box>
              {selected.supportedDateFields.length ? <Stack direction="row" flexWrap="wrap" gap={1} alignItems="center"><Typography variant="caption" color="text.secondary">{t("Date basis")}</Typography>{selected.supportedDateFields.length > 1 ? <FormControl size="small"><InputLabel id="report-date-field-label">{t("Date field")}</InputLabel><Select labelId="report-date-field-label" label={t("Date field")} value={dateField || selected.supportedDateFields[0]} onChange={(event) => setDateField(event.target.value)}>{selected.supportedDateFields.map((field) => <MenuItem key={field} value={field}>{metadataLabel(field, t)}</MenuItem>)}</Select></FormControl> : <Typography variant="caption">{metadataLabel(dateField || selected.supportedDateFields[0], t)}</Typography>}<Typography variant="caption" color="text.secondary">· {t("Calendar")}: {calendar === "ETHIOPIAN" ? t("Ethiopian") : t("Gregorian")} · {timezone}</Typography></Stack> : null}
              {invalidRange ? <Alert severity="warning">{t("Choose a valid date range within {{days}} days.", { days: selected.maximumPeriodDays })}</Alert> : null}
              <Stack direction="row" flexWrap="wrap" gap={1} alignItems="center">{canViewReports ? <Button variant="contained" onClick={runReport} disabled={reportQuery.isFetching || invalidRange || missingRequiredFilter}>{reportQuery.isFetching ? t("Generating…") : t("Run report")}</Button> : null}<Button variant="outlined" onClick={() => { setFilters({}); setPage(0); setFrom(localDate(new Date(Date.now() - 6 * 86400000))); setTo(localDate(new Date())); setSortBy(""); }}>{t("Reset filters")}</Button>{result ? <><ListRefreshButton refreshing={reportQuery.isFetching} label="Refresh results" onRefresh={() => void reportQuery.refetch()} />{canExport && availableExportFormats.length>1?<FormControl size="small"><InputLabel id="report-export-format-label">{t("Export format")}</InputLabel><Select labelId="report-export-format-label" label={t("Export format")} value={activeExportFormat} onChange={event=>setExportFormat(event.target.value)}>{availableExportFormats.map(format=><MenuItem key={format} value={format}>{format}</MenuItem>)}</Select></FormControl>:null}{canExport ? <Button variant="outlined" onClick={() => exportMutation.mutate()} disabled={exportMutation.isPending}>{exportMutation.isPending ? t("Preparing export…") : t("Export {{format}}",{format:activeExportFormat})}</Button> : null}</> : null}</Stack>
            </> : null}
          </Stack></CardContent></Card>

          {reportQuery.isError ? <Alert severity="error" action={<Button color="inherit" onClick={() => void reportQuery.refetch()}>{t("Retry")}</Button>}>{getUserFacingErrorMessage(reportQuery.error) ?? t("Report execution failed.")}</Alert> : null}
          {result ? <>
            <Box sx={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(170px, 1fr))", gap: 1.5 }}>
              <Card variant="outlined"><CardContent><Typography variant="caption" color="text.secondary">{t("Total records")}</Typography><Typography variant="h5">{result.totalRows.toLocaleString()}</Typography></CardContent></Card>
              {Object.entries(result.summary).filter(([key, value]) => key !== "rowCount" && (typeof value === "string" || typeof value === "number")).map(([key, value]) => <Card variant="outlined" key={key}><CardContent><Typography variant="caption" color="text.secondary">{metadataLabel(key, t)}</Typography><Typography variant="h6">{String(value)}</Typography></CardContent></Card>)}
              {Array.isArray(result.summary.currencyTotals) ? (result.summary.currencyTotals as Record<string, unknown>[]).flatMap((total) => Object.entries(total).filter(([key, value]) => key !== "currency" && (typeof value === "string" || typeof value === "number")).map(([key, value]) => <Card variant="outlined" key={`${String(total.currency)}-${key}`}><CardContent><Typography variant="caption" color="text.secondary">{metadataLabel(key, t)} · {String(total.currency ?? "")}</Typography><Typography variant="h6">{String(value)}</Typography></CardContent></Card>)) : null}
            </Box>
            <Card variant="outlined"><CardContent><Stack spacing={1.5}>
              <Stack direction={{ xs: "column", md: "row" }} justifyContent="space-between" alignItems={{ md: "center" }} gap={1}>
                <Box><Typography variant="h6" fontWeight={700}>{t("Results")}</Typography><Typography variant="caption" color="text.secondary">{t("Generated")}: {new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short", timeZone: timezone }).format(new Date(result.generatedAt))} · {t("Showing {{count}} of {{total}} records", { count: result.rows.length, total: result.totalRows })}</Typography></Box>
                <Stack direction="row" flexWrap="wrap" gap={0.5}>{selected.columns.map((column) => <FormControlLabel key={column.key} control={<Checkbox size="small" checked={!hiddenColumns.includes(column.key)} onChange={() => setHiddenColumns((current) => current.includes(column.key) ? current.filter((key) => key !== column.key) : [...current, column.key])} />} label={t(column.label)} />)}</Stack>
              </Stack>
              {canExport && exportMutation.isError ? <Alert severity="error" action={<Button color="inherit" onClick={() => exportMutation.mutate()}>{t("Retry export")}</Button>}>{getUserFacingErrorMessage(exportMutation.error) ?? t("Export failed.")}</Alert> : null}
              {result.rows.length ? <TableContainer sx={{ maxHeight: "65vh", overflowX: "auto" }}><Table stickyHeader size="small" aria-label={t("Report results")}><TableHead><TableRow>{visibleColumns.map((column) => <TableCell key={column.key} sortDirection={sortBy === column.key ? sortDirection.toLowerCase() as "asc" | "desc" : false}><Button color="inherit" onClick={() => { setSortBy(column.key); setSortDirection(sortBy === column.key && sortDirection === "ASC" ? "DESC" : "ASC"); setPage(0); }} disabled={!selected.sortableColumns.includes(column.key)}>{t(column.label)}{sortBy === column.key ? sortDirection === "ASC" ? " ↑" : " ↓" : ""}</Button></TableCell>)}</TableRow></TableHead><TableBody>{result.rows.map((row, index) => <TableRow hover key={String(row.id ?? row.sessionId ?? index)}>{visibleColumns.map((column) => <TableCell key={column.key}>{column.key === "id" || column.key === "sessionId" || column.key === "playerId" || column.key === "claimantId" || column.key === "winClaimId" ? <Button size="small" onClick={() => { const id = String(row[column.key]); const path = selected.id === "support-ticket-activity" ? `/support/tickets/${id}` : selected.id === "game-session-activity" || selected.id === "game-financial-performance" ? `/sessions/${id}` : selected.id === "deposit-review-activity" ? `/deposits/${id}` : selected.id === "player-verification-activity" ? `/players/${id}` : selected.id === "prize-credit-activity" ? `/claims/${String(row.winClaimId ?? id)}` : selected.id === "admin-audit-activity" ? "/audit-logs" : null; if (path) navigate(path); }}>{formatCell(row[column.key], column.dataType, timezone, calendar, column.currencyField ? row[column.currencyField] : undefined)}</Button> : formatCell(row[column.key], column.dataType, timezone, calendar, column.currencyField ? row[column.currencyField] : undefined)}</TableCell>)}</TableRow>)}</TableBody></Table></TableContainer> : <Alert severity="info">{t("No records found for this period and filter selection.")}</Alert>}
              <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}><FormControl size="small" sx={{ minWidth: 110 }}><InputLabel id="page-size-label">{t("Rows")}</InputLabel><Select labelId="page-size-label" label={t("Rows")} value={pageSize} onChange={(event) => { setPageSize(Number(event.target.value)); setPage(0); }}><MenuItem value={10}>10</MenuItem><MenuItem value={25}>25</MenuItem><MenuItem value={50}>50</MenuItem><MenuItem value={100}>100</MenuItem></Select></FormControl><Pagination count={Math.max(1, Math.ceil(result.totalRows / result.pageSize))} page={page + 1} onChange={(_, next) => setPage(next - 1)} color="primary" /></Stack>
            </Stack></CardContent></Card>
          </> : selected.executable && !reportQuery.isFetching ? <Alert severity="info">{t("Choose filters and run the report to view its results.")}</Alert> : null}
        </> : null}
      </Stack>
    </Box> : null}
    {catalogQuery.isSuccess ? <ReportManagementPanel reports={reports} selected={selected} request={request} visibleColumns={visibleColumns.map((column) => column.key)} view={managementView} /> : null}
  </Stack></AdminTablePage>;
}
