import { useMemo, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControl,
  FormControlLabel,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TablePagination,
  TableRow,
  TableSortLabel,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useLocation, useSearchParams } from "react-router-dom";
import { useTranslation } from "react-i18next";
import {
  depositAutomationControl,
  depositReceivingAccounts,
  deposits,
  paymentGatewayDevices,
  paymentGatewayEvents,
  paymentGatewayExceptions,
  paymentGatewayOperationalAlerts,
  paymentGatewayOverview,
  paymentGatewayDailyReconciliation,
  paymentGatewayProviders,
  paymentGatewayProviderSettings,
  paymentGatewayHealthSettings,
  scheduledProcesses,
  resolvePaymentGatewayException,
  retryPaymentGatewayMatching,
  runPaymentGatewayDailyReconciliation,
  updateDepositAutomationControl,
  updatePaymentGatewayProviderSettings,
  updatePaymentGatewayHealthSettings,
} from "../../api/admin";
import type {
  DepositClaimResponse,
  PaymentGatewayExceptionResponse,
} from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { hasPermission, useSession } from "../../api/session";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { EthiopianDatePicker } from "../../components/EthiopianDatePicker";
import { usePrivateListSearch } from "../../components/usePrivateListSearch";
import {
  currentCalendarPreference,
  ethiopianDateInputToGregorianDate,
  formatDeviceDateTime,
  formatEthiopianDateInput,
} from "../../utils/ethiopianDateTime";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";
import { paymentGatewaySections, type GatewaySection } from "./paymentGatewaySections";

function useGatewaySection(): GatewaySection {
  const { pathname } = useLocation();
  const section = pathname.split("/").filter(Boolean).at(-1);
  return paymentGatewaySections.find((item) => item.value === section)?.value ?? "overview";
}

function QueryNotice({
  pending,
  error,
  retry,
}: {
  pending: boolean;
  error: unknown;
  retry: () => void;
}) {
  const { t } = useTranslation();
  if (pending) {
    return (
      <Stack direction="row" spacing={1} alignItems="center" role="status">
        <CircularProgress size={18} />
        <Typography>{t("Loading payment gateway data")}</Typography>
      </Stack>
    );
  }
  if (error) {
    return (
      <Alert severity="error" action={<Button onClick={retry}>{t("Retry")}</Button>}>
        {getUserFacingErrorMessage(error) ?? t("Unable to load payment gateway data.")}
      </Alert>
    );
  }
  return null;
}

function useGatewaySearch() {
  const [params, setParams] = useSearchParams();
  const update = (key: string, value: string) => {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value);
    else next.delete(key);
    if (key !== "page") next.set("page", "0");
    setParams(next, { replace: true });
  };
  const updatePageSize = (value: string) => {
    const next = new URLSearchParams(params);
    next.set("size", value);
    next.set("page", "0");
    setParams(next, { replace: true });
  };
  const updateSort = (sort: string, direction: "asc" | "desc") => {
    const next = new URLSearchParams(params);
    next.set("sort", sort);
    next.set("direction", direction);
    next.set("page", "0");
    setParams(next, { replace: true });
  };
  const clear = (keys: string[]) => {
    const next = new URLSearchParams(params);
    keys.forEach((key) => next.delete(key));
    next.set("page", "0");
    setParams(next, { replace: true });
  };
  return { params, update, updatePageSize, updateSort, clear };
}

function OverviewPanel() {
  const { t } = useTranslation();
  const session = useSession();
  const canViewDevices = hasPermission(session?.user, "GATEWAY_DEVICE_VIEW");
  const canViewExceptions = hasPermission(
    session?.user,
    "GATEWAY_EXCEPTION_REVIEW",
  );
  const canViewReconciliation = hasPermission(
    session?.user,
    "GATEWAY_RECONCILIATION_VIEW",
  );
  const overview = useQuery({
    queryKey: ["payment-gateway-overview"],
    queryFn: paymentGatewayOverview,
    refetchInterval: 30_000,
  });
  const data = overview.data;
  const generatedAt = data ? Date.parse(data.generatedAt) : Number.NaN;
  const stale = data && (!Number.isFinite(generatedAt) || Date.now() - generatedAt > 5 * 60_000);
  const metrics = data
    ? [
        ["Registered devices", data.registeredDevices, "devices"],
        ["Online devices", data.onlineDevices, "devices?healthStatus=ONLINE"],
        ["Offline devices", data.offlineDevices, "devices?healthStatus=OFFLINE"],
        ["Stale devices", data.staleDevices, "devices?healthStatus=STALE"],
        ["Suspended devices", data.suspendedDevices, "devices"],
        ["Revoked devices", data.revokedDevices, "devices"],
        ["Payments received today", data.paymentsReceivedToday, "payments"],
        ["Payments matched today", data.paymentsMatchedToday, "payments"],
        ["Payments verified today", data.paymentsVerifiedToday, "payments"],
        ["Automatically approved and posted deposits today", data.automaticallyApprovedAndPostedDepositsToday, "payments"],
        ["Matched payments (all time)", data.matchedPayments, "payments"],
        ["Verified payments (all time)", data.verifiedPayments, "payments"],
        ["Automatically approved deposits (all time)", data.automaticallyApprovedDeposits, "payments"],
        ["Pending verification", data.pendingVerification, "payments?verificationStatus=UNVERIFIED"],
        ["Processing deposits", data.processingDeposits, "/deposits?status=PENDING"],
        ["Unmatched payments", data.unmatchedPayments, "unmatched"],
        ["Equivalent duplicate deliveries (all time)", data.duplicatePaymentDeliveries, "payments?duplicateOnly=true"],
        ["Conflicting payment deliveries (all time)", data.conflictingPaymentDeliveries, "payments?conflictingOnly=true"],
        ["Verification exceptions", data.verificationExceptions, "exceptions"],
        ["Processing backlog", data.processingBacklog, "payments?processingState=PENDING"],
        ["Scheduled processing retries", data.scheduledProcessingRetries, "payments?processingState=SCHEDULED"],
        ["Due processing backlog", data.dueProcessingBacklog, "payments?processingState=DUE"],
        ["Overdue processing backlog", data.overdueProcessingBacklog, "payments?processingState=OVERDUE"],
        ["Failed payment processing", data.failedProcessingEvents, "payments?processingState=FAILED"],
      ]
    : [];
  const visibleMetrics = metrics.filter(([, , target]) => {
      if (String(target).startsWith("devices") && !canViewDevices) return false;
      if (target === "exceptions" && !canViewExceptions) return false;
      if (target === "reconciliation" && !canViewReconciliation) return false;
      return true;
  });
  return (
    <Stack spacing={2.5}>
      <Stack direction="row" justifyContent="flex-end">
        <Button onClick={() => void overview.refetch()} disabled={overview.isFetching}>
          {overview.isFetching ? t("Refreshing") : t("Refresh")}
        </Button>
      </Stack>
      <QueryNotice pending={overview.isPending} error={overview.error} retry={() => void overview.refetch()} />
      {data ? (
        <>
          {overview.isError ? <Alert severity="warning">{t("Showing the last available gateway metrics; this overview could not be refreshed.")}</Alert>
            : stale ? <Alert severity="warning">{t("Gateway overview data is stale. Treat all metrics below as unverified until refreshed.")}</Alert> : null}
          <Box display="grid" gridTemplateColumns="repeat(auto-fit, minmax(190px, 1fr))" gap={1.5}>
            {visibleMetrics.map(([label, value, target]) => (
              <Card key={String(label)} variant="outlined" component={RouterLink}
                to={String(target).startsWith("/") ? String(target) : `/payment-gateways/${target}`}
                sx={{ color: "inherit", textDecoration: "none" }}>
                <CardContent>
                  <Typography color="text.secondary" variant="body2">{t(String(label))}</Typography>
                  <Typography variant="h4" fontWeight={700}>
                    {value == null ? t("Unavailable") : Number(value).toLocaleString()}
                  </Typography>
                </CardContent>
              </Card>
            ))}
          </Box>
          <Alert severity="info">
            {t("SMS parsing and matching are operational evidence only. Verification and deposit posting are separate steps.")}
          </Alert>
          <Typography variant="body2" color="text.secondary">
            {t("Last accepted payment event received")}:{" "}
            {data.lastAcceptedPaymentEventReceivedAt
              ? formatDeviceDateTime(data.lastAcceptedPaymentEventReceivedAt)
              : t("No accepted payment event recorded")}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t("Last device heartbeat")}:{" "}
            {data.lastDeviceHeartbeatAt
              ? formatDeviceDateTime(data.lastDeviceHeartbeatAt)
              : t("No device heartbeat recorded")}
          </Typography>
        </>
      ) : null}
    </Stack>
  );
}

function DevicePanel() {
  const { t } = useTranslation();
  const session = useSession();
  const canEnrollDevices = hasPermission(session?.user, "GATEWAY_DEVICE_ENROLL");
  const canViewAccounts = hasPermission(
    session?.user,
    "GATEWAY_RECEIVING_ACCOUNT_VIEW",
  );
  const { params, update, clear } = useGatewaySearch();
  const healthStatus = params.get("healthStatus") ?? "";
  const smsPermission = params.get("smsPermission") ?? "";
  const deliveryStatus = params.get("delivery") ?? "";
  const accounts = useQuery({
    queryKey: ["deposit-receiving-accounts"],
    queryFn: depositReceivingAccounts,
    enabled: canViewAccounts,
  });
  const devices = useQuery({
    queryKey: ["payment-gateway-devices"],
    queryFn: paymentGatewayDevices,
  });
  const accountById = new Map((accounts.data ?? []).map((account) => [account.id, account]));
  const filteredDevices = useMemo(() => (devices.data ?? []).filter((device) => (
    (!healthStatus || device.healthStatus === healthStatus)
    && (!smsPermission
      || (smsPermission === "UNAVAILABLE" && device.smsPermissionAvailable === false)
      || (smsPermission === "UNKNOWN" && device.smsPermissionAvailable == null)
      || (smsPermission === "AVAILABLE" && device.smsPermissionAvailable === true))
    && (!deliveryStatus
      || (deliveryStatus === "STALLED" && device.paymentUploadStalled)
      || (deliveryStatus === "UNKNOWN" && !device.lastSuccessfulEventDeliveryAt)
      || (deliveryStatus === "OBSERVED" && Boolean(device.lastSuccessfulEventDeliveryAt)))
  )), [devices.data, healthStatus, smsPermission, deliveryStatus]);

  return (
    <Stack spacing={2}>
      <Stack direction="row" justifyContent="space-between" alignItems="center">
        <Typography color="text.secondary">{t("Gateway device registration and authorization status.")}</Typography>
        {canEnrollDevices ? (
          <Button component={RouterLink} to="/payment-gateways/devices/new" variant="contained">
            {t("Register gateway device")}
          </Button>
        ) : null}
      </Stack>
      <Stack direction={{ xs: "column", md: "row" }} spacing={1.5}>
        <FormControl sx={{ minWidth: 180 }}>
          <InputLabel>{t("Connectivity")}</InputLabel>
          <Select value={healthStatus} label={t("Connectivity")} onChange={(event) => update("healthStatus", event.target.value)}>
            <MenuItem value="">{t("All connectivity states")}</MenuItem>
            {["ONLINE", "OFFLINE", "STALE", "UNKNOWN"].map((state) => (
              <MenuItem value={state} key={state}>{t(state)}</MenuItem>
            ))}
          </Select>
        </FormControl>
        <FormControl sx={{ minWidth: 190 }}>
          <InputLabel>{t("SMS permission")}</InputLabel>
          <Select value={smsPermission} label={t("SMS permission")} onChange={(event) => update("smsPermission", event.target.value)}>
            <MenuItem value="">{t("All SMS permission states")}</MenuItem>
            <MenuItem value="UNAVAILABLE">{t("Unavailable")}</MenuItem>
            <MenuItem value="UNKNOWN">{t("Unknown")}</MenuItem>
            <MenuItem value="AVAILABLE">{t("Available")}</MenuItem>
          </Select>
        </FormControl>
        <FormControl sx={{ minWidth: 190 }}>
          <InputLabel>{t("Delivery health")}</InputLabel>
          <Select value={deliveryStatus} label={t("Delivery health")} onChange={(event) => update("delivery", event.target.value)}>
            <MenuItem value="">{t("All delivery states")}</MenuItem>
            <MenuItem value="STALLED">{t("Stalled")}</MenuItem>
            <MenuItem value="UNKNOWN">{t("Unknown")}</MenuItem>
            <MenuItem value="OBSERVED">{t("Delivery observed")}</MenuItem>
          </Select>
        </FormControl>
        {healthStatus || smsPermission || deliveryStatus ? (
          <Button onClick={() => clear(["healthStatus", "smsPermission", "delivery"])}>{t("Clear filters")}</Button>
        ) : null}
      </Stack>
      <QueryNotice pending={devices.isPending} error={devices.error} retry={() => void devices.refetch()} />
      {devices.data ? (
        <Box sx={{ overflowX: "auto" }}>
          <Table size="small" aria-label={t("Gateway devices")}>
            <TableHead><TableRow>
              <TableCell>{t("Device name")}</TableCell><TableCell>{t("Provider / account")}</TableCell>
              <TableCell>{t("Registration status")}</TableCell><TableCell>{t("Credential status")}</TableCell>
              <TableCell>{t("Connectivity")}</TableCell>
              <TableCell>{t("Last heartbeat")}</TableCell><TableCell>{t("App version")}</TableCell>
              <TableCell>{t("Pending events")}</TableCell><TableCell>{t("Last successful event")}</TableCell><TableCell>{t("Delivery health")}</TableCell>
              <TableCell>{t("Actions")}</TableCell>
            </TableRow></TableHead>
            <TableBody>
              {filteredDevices.map((device) => (
                <TableRow key={device.deviceIdentifier} hover>
                  <TableCell>
                    <Button component={RouterLink} to={`/payment-gateways/devices/${encodeURIComponent(device.deviceIdentifier)}`}
                      sx={{ p: 0, minWidth: 0, fontWeight: 600, textTransform: "none", justifyContent: "flex-start" }}>
                      {device.displayName}
                    </Button>
                    <Typography variant="caption" color="text.secondary">{device.deviceIdentifier}</Typography>
                  </TableCell>
                  <TableCell>
                    {device.paymentProvider}
                    <Typography display="block" variant="caption">
                      {device.receivingBankAccountId == null
                        ? t("No receiving account")
                        : accountById.get(device.receivingBankAccountId)?.maskedAccountNumber
                          ?? `#${device.receivingBankAccountId} · ${t("Account details unavailable")}`}
                    </Typography>
                    {device.receivingBankAccountId != null && accountById.get(device.receivingBankAccountId)?.accountHolderName
                      ? <Typography display="block" variant="caption" color="text.secondary">
                          {accountById.get(device.receivingBankAccountId)?.accountHolderName}
                        </Typography>
                      : null}
                  </TableCell>
                  <TableCell><Chip size="small" label={t(device.deviceStatus)} /></TableCell>
                  <TableCell><Chip size="small" label={t(device.credentialStatus)} /></TableCell>
                  <TableCell><Chip size="small" color={device.healthStatus === "ONLINE" ? "success" : device.healthStatus === "OFFLINE" || device.healthStatus === "REVOKED" ? "error" : "warning"} label={t(device.healthStatus)} /></TableCell>
                  <TableCell>{device.lastHeartbeatAt ? formatDeviceDateTime(device.lastHeartbeatAt) : "—"}</TableCell>
                  <TableCell>{device.applicationVersion ?? "—"}
                    <Typography variant="caption" display="block" color="text.secondary">
                      {device.reportedParserVersion ?? t("Parser version unknown")}
                    </Typography>
                  </TableCell>
                  <TableCell>{device.pendingEventCount}</TableCell>
                  <TableCell>{device.lastSuccessfulEventDeliveryAt ? formatDeviceDateTime(device.lastSuccessfulEventDeliveryAt) : "—"}</TableCell>
                  <TableCell>
                    {device.smsPermissionAvailable === false
                      ? <Chip size="small" color="warning" label={t("SMS permission unavailable")} />
                      : device.smsPermissionAvailable == null
                        ? <Chip size="small" label={t("SMS permission unknown")} />
                        : <Chip size="small" color="success" label={t("SMS permission available")} />}
                    {device.paymentUploadStalled
                      ? <Chip size="small" color="error" label={t("Payment upload stalled")} />
                      : !device.lastSuccessfulEventDeliveryAt
                        ? <Chip size="small" label={t("Delivery health unknown")} />
                        : device.pendingEventCount === 0
                          ? <Chip size="small" color="success" label={t("No pending events")} />
                          : <Chip size="small" label={t("Delivery observed; events pending")} />}
                  </TableCell>
                  <TableCell>
                    <Button component={RouterLink} size="small"
                      to={`/payment-gateways/devices/${encodeURIComponent(device.deviceIdentifier)}`}>
                      {t("View details")}
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
              {filteredDevices.length === 0 ? <TableRow><TableCell colSpan={11} align="center">
                {devices.data.length === 0 ? t("No gateway devices registered.") : t("No gateway devices match these filters.")}
              </TableCell></TableRow> : null}
            </TableBody>
          </Table>
        </Box>
      ) : null}
      {canViewAccounts && accounts.isError ? <Alert severity="warning">{t("Receiving account details could not be loaded.")}</Alert> : null}
      <Alert severity="info">
        {t("Credential rotation is initiated by the enrolled device. Admins cannot retrieve device secrets.")}
      </Alert>
    </Stack>
  );
}

function PaymentEventsPanel({ unmatchedOnly = false }: { unmatchedOnly?: boolean }) {
  const { t } = useTranslation();
  const session = useSession();
  const canViewProviders = hasPermission(session?.user, "GATEWAY_PROVIDER_VIEW");
  const canRetryMatching = hasPermission(
    session?.user,
    "GATEWAY_EXCEPTION_REVIEW",
  );
  const canViewDeposits = hasPermission(
    session?.user,
    "FINANCE_DEPOSIT_VIEW",
  );
  const formatCurrency = useAdminCurrencyFormatter();
  const client = useQueryClient();
  const providers = useQuery({
    queryKey: ["payment-gateway-providers"],
    queryFn: paymentGatewayProviders,
    enabled: canViewProviders,
  });
  const { params, update, updatePageSize, updateSort } = useGatewaySearch();
  const page = Math.max(0, Number(params.get("page") ?? 0));
  const size = Math.min(100, Math.max(10, Number(params.get("size") ?? 20)));
  const query = params.get("query") ?? "";
  const receivingAccountIdValue = params.get("receivingAccountId") ?? "";
  const receivingAccountId = /^\d+$/.test(receivingAccountIdValue) ? Number(receivingAccountIdValue) : undefined;
  const deviceIdentifier = params.get("deviceIdentifier") ?? "";
  const matchingStatus = unmatchedOnly ? "UNMATCHED" : params.get("matchingStatus") ?? "";
  const verificationStatus = params.get("verificationStatus") ?? "";
  const parsingStatus = params.get("parsingStatus") ?? "";
  const processingStateValue = params.get("processingState") ?? "";
  const processingStates = ["PENDING", "SCHEDULED", "DUE", "OVERDUE", "FAILED", "COMPLETED"] as const;
  const processingState = processingStates.includes(processingStateValue as typeof processingStates[number])
    ? processingStateValue as typeof processingStates[number] : "";
  const duplicateOnly = params.get("duplicateOnly") === "true";
  const conflictingOnly = params.get("conflictingOnly") === "true";
  const provider = params.get("provider") ?? "";
  const from = params.get("from") ?? "";
  const to = params.get("to") ?? "";
  const sort = (params.get("sort") ?? "receivedAt") as "receivedAt" | "amount" | "provider" | "reference";
  const direction = params.get("direction") === "asc" ? "asc" : "desc";
  const calendarPreference = currentCalendarPreference();
  const events = useQuery({
    queryKey: [
      "payment-gateway-events", query, provider, receivingAccountId, deviceIdentifier, matchingStatus, verificationStatus,
      parsingStatus, processingState, duplicateOnly, conflictingOnly, from, to, page, size, sort, direction,
    ],
    queryFn: () => paymentGatewayEvents({
      query: query || undefined,
      provider: provider || undefined,
      receivingAccountId,
      deviceIdentifier: deviceIdentifier || undefined,
      matchingStatus: matchingStatus || undefined,
      verificationStatus: verificationStatus || undefined,
      parsingStatus: parsingStatus || undefined,
      processingState: processingState || undefined,
      duplicateOnly,
      conflictingOnly,
      from: from || undefined,
      to: to || undefined,
      page,
      size,
      sort,
      direction,
    }),
    placeholderData: (previous) => previous,
  });
  const retryMatching = useMutation({
    mutationFn: retryPaymentGatewayMatching,
    onSuccess: async () => {
      await Promise.all([
        client.invalidateQueries({ queryKey: ["payment-gateway-events"] }),
        client.invalidateQueries({ queryKey: ["payment-gateway-overview"] }),
      ]);
    },
  });
  const eventRows = events.data?.content ?? [];
  return (
    <Stack spacing={2}>
      {receivingAccountId ? <Alert severity="info" action={
        <Button color="inherit" onClick={() => update("receivingAccountId", "")}>{t("Clear")}</Button>
      }>{t("Receiving account #{{id}}", { id: receivingAccountId })}</Alert> : null}
      <Stack direction={{ xs: "column", md: "row" }} spacing={1.5} alignItems={{ md: "center" }}>
        <TextField label={t("Search reference, event or deposit")} value={query} onChange={(event) => update("query", event.target.value)} fullWidth />
        {canViewProviders ? <FormControl sx={{ minWidth: 150 }}>
          <InputLabel>{t("Provider")}</InputLabel>
          <Select value={provider} label={t("Provider")} onChange={(event) => update("provider", event.target.value)}>
            <MenuItem value="">{t("All providers")}</MenuItem>
            {(providers.data ?? []).map((item) => (
              <MenuItem key={item.providerCode} value={item.providerCode}>{item.displayName}</MenuItem>
            ))}
          </Select>
        </FormControl> : null}
        {!unmatchedOnly ? <FormControl sx={{ minWidth: 180 }}>
          <InputLabel>{t("Matching status")}</InputLabel>
          <Select value={matchingStatus} label={t("Matching status")} onChange={(event) => update("matchingStatus", event.target.value)}>
            <MenuItem value="">{t("All matching states")}</MenuItem>
            {["UNMATCHED", "MATCHED", "EXCEPTION"].map((item) => <MenuItem key={item} value={item}>{t(item)}</MenuItem>)}
          </Select>
        </FormControl> : null}
        <FormControl sx={{ minWidth: 180 }}>
          <InputLabel>{t("Verification status")}</InputLabel>
          <Select value={verificationStatus} label={t("Verification status")} onChange={(event) => update("verificationStatus", event.target.value)}>
            <MenuItem value="">{t("All verification states")}</MenuItem>
            <MenuItem value="UNVERIFIED">{t("UNVERIFIED")}</MenuItem>
          </Select>
        </FormControl>
        <FormControl sx={{ minWidth: 170 }}>
          <InputLabel>{t("Parser status")}</InputLabel>
          <Select value={parsingStatus} label={t("Parser status")} onChange={(event) => update("parsingStatus", event.target.value)}>
            <MenuItem value="">{t("All parser states")}</MenuItem>
            {["RECEIVED", "PARSED", "FAILED", "UNKNOWN"].map((item) => <MenuItem key={item} value={item}>{t(item)}</MenuItem>)}
          </Select>
        </FormControl>
        <FormControl sx={{ minWidth: 190 }}>
          <InputLabel>{t("Matching processing")}</InputLabel>
          <Select value={processingState} label={t("Matching processing")} onChange={(event) => update("processingState", event.target.value)}>
            <MenuItem value="">{t("All processing states")}</MenuItem>
            {processingStates.map((state) => <MenuItem value={state} key={state}>{t(state)}</MenuItem>)}
          </Select>
        </FormControl>
        <FormControlLabel
          control={<Checkbox checked={duplicateOnly} onChange={(event) => update("duplicateOnly", event.target.checked ? "true" : "")} />}
          label={t("Equivalent duplicate deliveries")}
        />
        <FormControlLabel
          control={<Checkbox checked={conflictingOnly} onChange={(event) => update("conflictingOnly", event.target.checked ? "true" : "")} />}
          label={t("Conflicting deliveries")}
        />
        {calendarPreference === "ETHIOPIAN" ? (
          <>
            <EthiopianDatePicker
              label={t("From date")}
              value={from ? formatEthiopianDateInput(`${from}T12:00:00Z`) : ""}
              onChange={(value) => update("from", ethiopianDateInputToGregorianDate(value) ?? "")}
              clearable
            />
            <EthiopianDatePicker
              label={t("To date")}
              value={to ? formatEthiopianDateInput(`${to}T12:00:00Z`) : ""}
              onChange={(value) => update("to", ethiopianDateInputToGregorianDate(value) ?? "")}
              clearable
            />
          </>
        ) : (
          <>
            <TextField label={t("From date")} type="date" value={from} onChange={(event) => update("from", event.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
            <TextField label={t("To date")} type="date" value={to} onChange={(event) => update("to", event.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
          </>
        )}
        <Button onClick={() => void events.refetch()} disabled={events.isFetching}>{events.isFetching ? t("Refreshing") : t("Refresh")}</Button>
      </Stack>
      {deviceIdentifier ? (
        <Alert severity="info" action={<Button onClick={() => update("deviceIdentifier", "")}>{t("Clear device filter")}</Button>}>
          {t("Showing payment events for device {{deviceIdentifier}}.", { deviceIdentifier })}
        </Alert>
      ) : null}
      <Typography variant="caption" color="text.secondary">
        {t(calendarPreference === "ETHIOPIAN"
          ? "Date filters use Ethiopian calendar days and convert to Gregorian UTC for search."
          : "Date filters use UTC calendar days. Leave them blank to search all available history.")}
      </Typography>
      {retryMatching.error ? <Alert severity="error">{getUserFacingErrorMessage(retryMatching.error) ?? t("Unable to queue matching retry.")}</Alert> : null}
      <QueryNotice pending={events.isPending} error={events.error} retry={() => void events.refetch()} />
      {events.data ? <>
        <Box sx={{ overflowX: "auto" }}>
          <Table size="small" aria-label={t("Received payment events")}>
            <TableHead><TableRow>
              <TableCell sortDirection={sort === "provider" ? direction : false}>
                <TableSortLabel active={sort === "provider"} direction={sort === "provider" ? direction : "asc"}
                  onClick={() => updateSort("provider", sort === "provider" && direction === "asc" ? "desc" : "asc")}>{t("Provider")}</TableSortLabel>
              </TableCell><TableCell sortDirection={sort === "reference" ? direction : false}>
                <TableSortLabel active={sort === "reference"} direction={sort === "reference" ? direction : "asc"}
                  onClick={() => updateSort("reference", sort === "reference" && direction === "asc" ? "desc" : "asc")}>{t("Transaction reference")}</TableSortLabel>
              </TableCell>
              <TableCell>{t("Payer phone")}</TableCell><TableCell>{t("Receiving account")}</TableCell>
              <TableCell>{t("Parser status")}</TableCell>
              <TableCell align="right" sortDirection={sort === "amount" ? direction : false}>
                <TableSortLabel active={sort === "amount"} direction={sort === "amount" ? direction : "asc"}
                  onClick={() => updateSort("amount", sort === "amount" && direction === "asc" ? "desc" : "asc")}>{t("Amount")}</TableSortLabel>
              </TableCell><TableCell sortDirection={sort === "receivedAt" ? direction : false}>
                <TableSortLabel active={sort === "receivedAt"} direction={sort === "receivedAt" ? direction : "asc"}
                  onClick={() => updateSort("receivedAt", sort === "receivedAt" && direction === "asc" ? "desc" : "asc")}>{t("Payment time")}</TableSortLabel>
              </TableCell>
              <TableCell>{t("Gateway device")}</TableCell><TableCell>{t("Matching")}</TableCell>
              <TableCell>{t("Verification")}</TableCell><TableCell>{t("Deposit / posting")}</TableCell>
              <TableCell>{t("Processing / delivery evidence")}</TableCell>
              {unmatchedOnly && canRetryMatching ? <TableCell>{t("Actions")}</TableCell> : null}
            </TableRow></TableHead>
            <TableBody>
              {eventRows.map((item) => <TableRow key={item.id} hover>
                <TableCell>{item.provider}</TableCell>
                <TableCell>{item.transactionReference ?? t("Not available")}</TableCell>
                <TableCell>{item.payerPhoneMasked ?? t("Not retained")}</TableCell>
                <TableCell>{item.receivingAccountName ?? `#${item.receivingAccountId ?? "—"}`}</TableCell>
                <TableCell align="right">{item.amount == null || !item.currency ? "—" : formatCurrency(item.amount, item.currency)}</TableCell>
                <TableCell>
                  {item.paymentAt ? formatDeviceDateTime(item.paymentAt) : "—"}
                  <Typography variant="caption" display="block" color="text.secondary">
                    {t("SMS received")}: {item.smsReceivedAt ? formatDeviceDateTime(item.smsReceivedAt) : t("Not available")}
                  </Typography>
                  <Typography variant="caption" display="block" color="text.secondary">
                    {t("Backend received")}: {formatDeviceDateTime(item.receivedAt)}
                  </Typography>
                </TableCell>
                <TableCell>
                  <Chip size="small" label={t(item.parserStatus)} color={item.parserStatus === "PARSED" ? "success" : item.parserStatus === "FAILED" ? "error" : "default"} />
                  <Typography variant="caption" display="block" color="text.secondary">
                    {item.parserVersion} · config {item.providerConfigurationVersion} · assignment {item.assignmentVersion}
                  </Typography>
                </TableCell>
                <TableCell>{item.deviceIdentifier}</TableCell>
                <TableCell><Chip size="small" label={t(item.matchingStatus)} color={item.matchingStatus === "MATCHED" ? "success" : item.matchingStatus === "EXCEPTION" ? "error" : "warning"} /></TableCell>
                <TableCell><Chip size="small" label={t(item.verificationStatus)} /></TableCell>
                <TableCell>
                  {item.depositId != null
                    ? canViewDeposits
                      ? <Button size="small" component={RouterLink} to={`/deposits/${item.depositId}`}>{item.depositOperationId ?? `#${item.depositId}`}</Button>
                      : item.depositOperationId ?? `#${item.depositId}`
                    : t("No deposit linked")}
                  <Typography variant="caption" display="block" color="text.secondary">
                    {item.depositStatus ? `${t("Posting")}: ${t(item.depositStatus)}` : `${t("Settlement")}: ${t(item.settlementStatus)}`}
                  </Typography>
                </TableCell>
                <TableCell>
                  {item.matchingProcessingStatus
                    ? <Chip size="small" label={t(item.matchingProcessingStatus)} />
                    : <Typography variant="caption" color="text.secondary">{t("No matching work item")}</Typography>}
                  {item.duplicateDeliveryCount > 0 ? (
                    <Chip size="small" color="info" label={t("Equivalent duplicates: {{count}}", { count: item.duplicateDeliveryCount })} />
                  ) : null}
                  {item.conflictingDeliveryCount > 0 ? (
                    <Chip size="small" color="warning" label={t("Conflicts: {{count}}", { count: item.conflictingDeliveryCount })} />
                  ) : null}
                </TableCell>
                {unmatchedOnly && canRetryMatching ? <TableCell><Button size="small" onClick={() => retryMatching.mutate(item.id)} disabled={retryMatching.isPending}>{t("Retry matching")}</Button></TableCell> : null}
              </TableRow>)}
              {eventRows.length === 0 ? <TableRow><TableCell colSpan={unmatchedOnly && canRetryMatching ? 13 : 12} align="center">{t("No payment events match these filters.")}</TableCell></TableRow> : null}
            </TableBody>
          </Table>
        </Box>
        <TablePagination component="div" count={events.data.totalElements} page={page} rowsPerPage={size}
          rowsPerPageOptions={[10, 20, 50]} onPageChange={(_, nextPage) => update("page", String(nextPage))}
          onRowsPerPageChange={(event) => updatePageSize(event.target.value)}
          labelRowsPerPage={t("Rows per page")} />
      </> : null}
      <Alert severity="info">
        {t("A successful SMS match is not payment verification. SMS records do not authorize a wallet credit.")}
      </Alert>
    </Stack>
  );
}

function ExceptionsPanel() {
  const { t } = useTranslation();
  const session = useSession();
  const canViewOperationalAlerts = hasPermission(
    session?.user,
    "GATEWAY_RECONCILIATION_VIEW",
  );
  const canViewDeposits = hasPermission(
    session?.user,
    "FINANCE_DEPOSIT_VIEW",
  );
  const client = useQueryClient();
  const { params, update } = useGatewaySearch();
  const reasonFilter = params.get("reason") ?? "";
  const cases = useQuery({
    queryKey: ["payment-gateway-exceptions"],
    queryFn: paymentGatewayExceptions,
    refetchInterval: 30_000,
  });
  const operationalAlerts = useQuery({
    queryKey: ["payment-gateway-operational-alerts"],
    queryFn: paymentGatewayOperationalAlerts,
    refetchInterval: 30_000,
    enabled: canViewOperationalAlerts,
  });
  const [selected, setSelected] = useState<PaymentGatewayExceptionResponse | null>(null);
  const [action, setAction] = useState<"RESOLVED" | "IGNORED">("RESOLVED");
  const [reason, setReason] = useState("");
  const resolve = useMutation({
    mutationFn: () => resolvePaymentGatewayException(selected!.caseType, selected!.caseId, action, reason.trim()),
    onSuccess: async () => {
      setSelected(null);
      setReason("");
      await Promise.all([
        client.invalidateQueries({ queryKey: ["payment-gateway-exceptions"] }),
        client.invalidateQueries({ queryKey: ["payment-gateway-overview"] }),
      ]);
    },
  });
  const retry = useMutation({
    mutationFn: retryPaymentGatewayMatching,
    onSuccess: async () => {
      await client.invalidateQueries({ queryKey: ["payment-gateway-events"] });
    },
  });
  const filtered = (cases.data ?? []).filter((item) => !reasonFilter || item.reasonCode === reasonFilter);
  const reasonCodes = useMemo(() => [...new Set((cases.data ?? []).map((item) => item.reasonCode))], [cases.data]);
  return (
    <Stack spacing={2}>
      <Stack direction={{ xs: "column", sm: "row" }} spacing={1.5}>
        <FormControl sx={{ minWidth: 260 }}>
          <InputLabel>{t("Exception type")}</InputLabel>
          <Select value={reasonFilter} label={t("Exception type")} onChange={(event) => update("reason", event.target.value)}>
            <MenuItem value="">{t("All exception types")}</MenuItem>
            {reasonCodes.map((code) => <MenuItem key={code} value={code}>{t(code)}</MenuItem>)}
          </Select>
        </FormControl>
        <Button onClick={() => void cases.refetch()} disabled={cases.isFetching}>{t("Refresh")}</Button>
      </Stack>
      <QueryNotice pending={cases.isPending} error={cases.error} retry={() => void cases.refetch()} />
      {canViewOperationalAlerts ? operationalAlerts.data?.filter((item) => item.alertType === "UNSUPPORTED_REVERSAL_MESSAGES").map((alert) => (
        <Alert severity="warning" key={alert.id}>
          {t("Unsupported suspected reversal SMS detected on gateway {{device}}; review the device diagnostics and obtain a sanitized provider example.", {
            device: alert.deviceIdentifier ?? t("unknown device"),
          })} {t("Occurrences: {{count}}", { count: alert.occurrenceCount })}
        </Alert>
      )) : null}
      {retry.error ? <Alert severity="error">{getUserFacingErrorMessage(retry.error) ?? t("Unable to queue matching retry.")}</Alert> : null}
      {cases.data ? <Box sx={{ overflowX: "auto" }}>
        <Table size="small" aria-label={t("Payment verification exceptions")}>
          <TableHead><TableRow>
            <TableCell>{t("Type")}</TableCell><TableCell>{t("Reason")}</TableCell><TableCell>{t("Reference")}</TableCell>
            <TableCell>{t("Amount")}</TableCell><TableCell>{t("Account")}</TableCell><TableCell>{t("Opened")}</TableCell><TableCell>{t("Actions")}</TableCell>
          </TableRow></TableHead>
          <TableBody>
            {filtered.map((item) => <TableRow key={`${item.caseType}-${item.caseId}`}>
              <TableCell>{t(item.caseType)}</TableCell><TableCell>{t(item.reasonCode)}</TableCell>
              <TableCell>{item.normalizedReference ?? "—"}</TableCell>
              <TableCell>{item.eventAmount ?? item.contestedAmount ?? "—"} {item.currency ?? ""}</TableCell>
              <TableCell>{item.receivingBankAccountId == null ? "—" : `#${item.receivingBankAccountId}`}</TableCell>
              <TableCell>{formatDeviceDateTime(item.openedAt)}</TableCell>
              <TableCell>
                <Stack direction="row" flexWrap="wrap">
                  {item.paymentEventId != null ? <Button size="small" onClick={() => retry.mutate(item.paymentEventId!)} disabled={retry.isPending}>{t("Retry matching")}</Button> : null}
                  {item.depositClaimId != null && canViewDeposits ? <Button size="small" component={RouterLink} to={`/deposits/${item.depositClaimId}`}>{t("Open deposit")}</Button> : null}
                  <Button size="small" onClick={() => { setSelected(item); setAction("RESOLVED"); }}>{t("Resolve")}</Button>
                  <Button size="small" color="warning" onClick={() => { setSelected(item); setAction("IGNORED"); }}>{t("Ignore")}</Button>
                </Stack>
              </TableCell>
            </TableRow>)}
            {filtered.length === 0 ? <TableRow><TableCell colSpan={7} align="center">{t("No open exceptions match these filters.")}</TableCell></TableRow> : null}
          </TableBody>
        </Table>
      </Box> : null}
      {resolve.error ? <Alert severity="error">{getUserFacingErrorMessage(resolve.error) ?? t("Unable to update exception.")}</Alert> : null}
      <Dialog open={selected !== null} onClose={() => setSelected(null)} fullWidth maxWidth="sm">
        <DialogTitle>{action === "IGNORED" ? t("Ignore exception?") : t("Resolve exception?")}</DialogTitle>
        <DialogContent>
          <Typography sx={{ mb: 2 }}>{t("This records an audited exception disposition only; it does not verify a payment or credit a wallet.")}</Typography>
          <TextField label={t("Resolution reason (required)")} value={reason} onChange={(event) => setReason(event.target.value)} fullWidth multiline minRows={2} inputProps={{ maxLength: 500 }} />
          {resolve.error ? <Alert severity="error" sx={{ mt: 2 }}>{getUserFacingErrorMessage(resolve.error) ?? t("Unable to update exception.")}</Alert> : null}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setSelected(null)}>{t("Cancel")}</Button>
          <Button variant="contained" color={action === "IGNORED" ? "warning" : "primary"} disabled={!reason.trim() || resolve.isPending} onClick={() => resolve.mutate()}>
            {resolve.isPending ? t("Saving...") : t("Confirm")}
          </Button>
        </DialogActions>
      </Dialog>
    </Stack>
  );
}

function OperationalAlertsPanel() {
  const { t } = useTranslation();
  const session = useSession();
  const canViewOperationalAlerts = hasPermission(
    session?.user,
    "GATEWAY_RECONCILIATION_VIEW",
  );
  const alerts = useQuery({
    queryKey: ["payment-gateway-operational-alerts"],
    queryFn: paymentGatewayOperationalAlerts,
    refetchInterval: 30_000,
    enabled: canViewOperationalAlerts,
  });
  if (!canViewOperationalAlerts) {
    return (
      <Alert severity="info">
        {t("You don’t have permission to view gateway operational alerts.")}
      </Alert>
    );
  }
  return (
    <Stack spacing={2}>
      <Stack direction="row" justifyContent="space-between" alignItems="center">
        <Typography color="text.secondary">{t("Open operational alerts generated by gateway monitoring.")}</Typography>
        <Button component={RouterLink} to="/payment-gateways/exceptions">{t("View verification exceptions")}</Button>
      </Stack>
      <QueryNotice pending={alerts.isPending} error={alerts.error} retry={() => void alerts.refetch()} />
      {alerts.data ? (
        <Box sx={{ overflowX: "auto" }}>
          <Table size="small" aria-label={t("Gateway operational alerts")}>
            <TableHead><TableRow>
              <TableCell>{t("Alert")}</TableCell><TableCell>{t("Device")}</TableCell>
              <TableCell>{t("Status")}</TableCell><TableCell>{t("Occurrences")}</TableCell>
              <TableCell>{t("First observed")}</TableCell><TableCell>{t("Last observed")}</TableCell>
            </TableRow></TableHead>
            <TableBody>
              {alerts.data.map((alert) => (
                <TableRow key={alert.id}>
                  <TableCell>{t(alert.alertType)}</TableCell>
                  <TableCell>{alert.deviceIdentifier
                    ? <Button component={RouterLink} size="small"
                        to={`/payment-gateways/devices/${encodeURIComponent(alert.deviceIdentifier)}`}>
                        {alert.deviceIdentifier}
                      </Button>
                    : t("Not device-specific")}</TableCell>
                  <TableCell><Chip size="small" color={alert.status === "OPEN" ? "warning" : "default"} label={t(alert.status)} /></TableCell>
                  <TableCell>{alert.occurrenceCount.toLocaleString()}</TableCell>
                  <TableCell>{formatDeviceDateTime(alert.firstSeenAt)}</TableCell>
                  <TableCell>{formatDeviceDateTime(alert.lastSeenAt)}</TableCell>
                </TableRow>
              ))}
              {alerts.data.length === 0 ? (
                <TableRow><TableCell colSpan={6} align="center">{t("No open gateway operational alerts.")}</TableCell></TableRow>
              ) : null}
            </TableBody>
          </Table>
        </Box>
      ) : null}
    </Stack>
  );
}

function DepositReviewPanel() {
  const { t } = useTranslation();
  const { params, update, updatePageSize } = useGatewaySearch();
  const page = Math.max(0, Number(params.get("page") ?? 0));
  const size = Math.min(100, Math.max(10, Number(params.get("size") ?? 20)));
  const [query, setQuery] = usePrivateListSearch("payment-gateway-reconciliation");
  const status = params.get("status") ?? "PENDING";
  const items = useQuery({
    queryKey: ["payment-gateway-reconciliation", query, status, page, size],
    queryFn: () => deposits(page, size, query || undefined, status),
    placeholderData: (previous) => previous,
  });
  return (
    <Stack spacing={2}>
      <Alert severity="info">
        {t("Reconciliation uses the existing deposit review and approval workflow. This page does not create a separate settlement path.")}
      </Alert>
      <Stack direction={{ xs: "column", md: "row" }} spacing={1.5}>
        <TextField label={t("Search deposit, player, payment reference, or operation")} value={query} onChange={(event) => { setQuery(event.target.value); update("page", "0"); }} fullWidth />
        <FormControl sx={{ minWidth: 220 }}>
          <InputLabel>{t("Deposit status")}</InputLabel>
          <Select value={status} label={t("Deposit status")} onChange={(event) => update("status", event.target.value)}>
            {["PENDING", "COMPLETION_PENDING", "APPROVED", "REJECTED"].map((value) => <MenuItem value={value} key={value}>{t(value)}</MenuItem>)}
          </Select>
        </FormControl>
        <Button onClick={() => void items.refetch()} disabled={items.isFetching}>{t("Refresh")}</Button>
      </Stack>
      <QueryNotice pending={items.isPending} error={items.error} retry={() => void items.refetch()} />
      {items.data ? <>
        <Box sx={{ overflowX: "auto" }}>
          <Table size="small" aria-label={t("Deposit reconciliation queue")}>
            <TableHead><TableRow>
              <TableCell>{t("Deposit")}</TableCell><TableCell>{t("Player")}</TableCell><TableCell>{t("Verification mode")}</TableCell><TableCell>{t("Payment evidence")}</TableCell>
              <TableCell>{t("Amount")}</TableCell><TableCell>{t("Status")}</TableCell><TableCell>{t("Submitted")}</TableCell><TableCell>{t("Review")}</TableCell>
            </TableRow></TableHead>
            <TableBody>
              {items.data.content.map((deposit: DepositClaimResponse) => <TableRow key={deposit.id} hover>
                <TableCell>{deposit.operationId}</TableCell><TableCell>{deposit.playerDisplayName || t("Player details unavailable")}</TableCell>
                <TableCell>{t(deposit.verificationMode ?? "MANUAL")}</TableCell>
                <TableCell><Chip size="small" color={deposit.sufficientVerificationEvidence ? "success" : "warning"}
                  label={deposit.sufficientVerificationEvidence ? t("Verified statement evidence") : t("Verification required")} /></TableCell>
                <TableCell>{deposit.submittedCashAmount} {deposit.currency}</TableCell><TableCell><Chip size="small" label={t(deposit.status)} /></TableCell>
                <TableCell>{formatDeviceDateTime(deposit.submittedAt)}</TableCell>
                <TableCell><Button size="small" component={RouterLink} to={`/deposits/${deposit.id}`}>{t("Open deposit")}</Button></TableCell>
              </TableRow>)}
              {items.data.content.length === 0 ? <TableRow><TableCell colSpan={8} align="center">{t("No deposits match this queue.")}</TableCell></TableRow> : null}
            </TableBody>
          </Table>
        </Box>
        <TablePagination component="div" count={items.data.totalElements} page={page} rowsPerPage={size}
          rowsPerPageOptions={[10, 20, 50]} onPageChange={(_, nextPage) => update("page", String(nextPage))}
          onRowsPerPageChange={(event) => updatePageSize(event.target.value)}
          labelRowsPerPage={t("Rows per page")} />
      </> : null}
    </Stack>
  );
}

function DailyGatewayReconciliationPanel() {
  const { t } = useTranslation();
  const session = useSession();
  const canManageReconciliation = hasPermission(
    session?.user,
    "GATEWAY_RECONCILIATION_MANAGE",
  );
  const client = useQueryClient();
  const { params, update } = useGatewaySearch();
  const businessDate = params.get("date") ?? "";
  const calendarPreference = currentCalendarPreference();
  const report = useQuery({
    queryKey: ["payment-gateway-daily-reconciliation", businessDate],
    queryFn: () => paymentGatewayDailyReconciliation(businessDate || undefined, "Africa/Addis_Ababa"),
  });
  const run = useMutation({
    mutationFn: () => runPaymentGatewayDailyReconciliation(businessDate || undefined),
    onSuccess: async () => {
      await client.invalidateQueries({ queryKey: ["payment-gateway-daily-reconciliation", businessDate] });
    },
  });
  const data = report.data;
  const formatAmount = useAdminCurrencyFormatter();
  const statusColor = data?.status === "RECONCILED" ? "success"
    : data?.status === "DISCREPANCIES" ? "error" : "warning";
  const datePicker = calendarPreference === "ETHIOPIAN" ? (
    <EthiopianDatePicker
      label={t("Business date")}
      value={businessDate ? formatEthiopianDateInput(`${businessDate}T12:00:00Z`) : ""}
      onChange={(value) => update("date", ethiopianDateInputToGregorianDate(value) ?? "")}
      clearable
    />
  ) : (
    <TextField
      label={t("Business date")}
      type="date"
      value={businessDate}
      onChange={(event) => update("date", event.target.value)}
      slotProps={{ inputLabel: { shrink: true } }}
    />
  );
  return (
    <Stack spacing={2}>
      <Alert severity="info">
        {t("This report uses Africa/Addis_Ababa business-day boundaries. Provider statement coverage retains its source intervals; insufficient coverage is not treated as reconciliation.")}
      </Alert>
      <Stack direction={{ xs: "column", sm: "row" }} spacing={1.5} alignItems={{ sm: "center" }}>
        {datePicker}
        <Button onClick={() => void report.refetch()} disabled={report.isFetching}>{t("Refresh report")}</Button>
        {canManageReconciliation ? (
          <Button variant="contained" onClick={() => run.mutate()} disabled={run.isPending}>
            {run.isPending ? t("Running...") : t("Run daily reconciliation")}
          </Button>
        ) : null}
      </Stack>
      <QueryNotice pending={report.isPending} error={report.error} retry={() => void report.refetch()} />
      {run.error ? <Alert severity="error">{getUserFacingErrorMessage(run.error) ?? t("Unable to run daily reconciliation.")}</Alert> : null}
      {data ? (
        <>
          <Alert severity={statusColor}>
            {data.status === "RECONCILED"
              ? t("The selected business date reconciled with the available required evidence.")
              : data.status === "DISCREPANCIES"
                ? t("Financial discrepancies were detected. This report does not authorize or change a deposit credit.")
                : t("Provider statement coverage is insufficient for a complete reconciliation.")}
          </Alert>
          <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
            <Chip color={statusColor} label={t(data.status)} />
            <Typography variant="body2" color="text.secondary">
              {t("Business date")}: {data.businessDate} · {data.businessTimezone}
            </Typography>
            {data.generatedAt ? (
              <Typography variant="body2" color="text.secondary">
                {t("Generated")}: {formatDeviceDateTime(data.generatedAt)}
              </Typography>
            ) : null}
          </Stack>
          <Box display="grid" gridTemplateColumns="repeat(auto-fit, minmax(170px, 1fr))" gap={1.5}>
            {[
              ["Provider evidence", data.providerEvidenceCount],
              ["Gateway events", data.gatewayEventCount],
              ["Matched deposits", data.matchedDepositCount],
              ["Verified deposits", data.verifiedDepositCount],
              ["Wallet credits", data.walletCreditCount],
              ["Ledger entries", data.ledgerEntryCount],
              ["Open exceptions", data.openExceptionCount],
            ].map(([label, count]) => (
              <Card key={String(label)} variant="outlined"><CardContent>
                <Typography variant="body2" color="text.secondary">{t(String(label))}</Typography>
                <Typography variant="h5" fontWeight={700}>{Number(count).toLocaleString()}</Typography>
              </CardContent></Card>
            ))}
          </Box>
          <Box sx={{ overflowX: "auto" }}>
            <Table size="small" aria-label={t("Daily reconciliation amounts")}>
              <TableHead><TableRow>
                <TableCell>{t("Evidence stage")}</TableCell><TableCell align="right">{t("Amount")}</TableCell>
              </TableRow></TableHead>
              <TableBody>
                {[
                  [t("Provider evidence"), data.providerAmount],
                  [t("Gateway events"), data.gatewayAmount],
                  [t("Verified deposits"), data.verifiedAmount],
                  [t("Wallet credits"), data.walletCreditAmount],
                  [t("Financial ledger"), data.ledgerAmount],
                ].map(([label, amount]) => (
                  <TableRow key={String(label)}>
                    <TableCell>{label}</TableCell>
                    <TableCell align="right">{formatAmount(amount, "ETB")}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </Box>
          {data.findings.length > 0 ? (
            <Box sx={{ overflowX: "auto" }}>
              <Table size="small" aria-label={t("Reconciliation findings")}>
                <TableHead><TableRow>
                  <TableCell>{t("Finding")}</TableCell><TableCell align="right">{t("Records")}</TableCell>
                  <TableCell align="right">{t("Amount")}</TableCell>
                </TableRow></TableHead>
                <TableBody>{data.findings.map((finding) => (
                  <TableRow key={finding.code}>
                    <TableCell>{t(finding.code)}</TableCell>
                    <TableCell align="right">{finding.recordCount.toLocaleString()}</TableCell>
                    <TableCell align="right">{formatAmount(finding.amount, "ETB")}</TableCell>
                  </TableRow>
                ))}</TableBody>
              </Table>
            </Box>
          ) : <Alert severity="success">{t("No reconciliation findings were recorded for this report.")}</Alert>}
        </>
      ) : null}
    </Stack>
  );
}

function ReconciliationPanel() {
  const { params, update } = useGatewaySearch();
  const { t } = useTranslation();
  const session = useSession();
  const canViewDepositQueue = hasPermission(
    session?.user,
    "FINANCE_DEPOSIT_VIEW",
  );
  const reportView =
    params.get("view") === "daily-report" || !canViewDepositQueue;
  return (
    <Stack spacing={2}>
      <Stack direction="row" spacing={1} flexWrap="wrap">
        {canViewDepositQueue ? (
          <Button variant={reportView ? "outlined" : "contained"}
            onClick={() => update("view", "deposit-review")}>{t("Deposit review queue")}</Button>
        ) : null}
        <Button variant={reportView ? "contained" : "outlined"}
          onClick={() => update("view", "daily-report")}>{t("Gateway daily reconciliation")}</Button>
      </Stack>
      {reportView ? <DailyGatewayReconciliationPanel /> : canViewDepositQueue ? <DepositReviewPanel /> : null}
    </Stack>
  );
}

function SettingsPanel() {
  const { t } = useTranslation();
  const session = useSession();
  const canManageDepositPolicy = hasPermission(
    session?.user,
    "FINANCE_DEPOSIT_POLICY_MANAGE",
  );
  const canViewProvider = hasPermission(
    session?.user,
    "GATEWAY_PROVIDER_VIEW",
  );
  const canManageProvider = hasPermission(
    session?.user,
    "GATEWAY_PROVIDER_MANAGE",
  );
  const canManageDevice = hasPermission(
    session?.user,
    "GATEWAY_DEVICE_MANAGE",
  );
  const canViewSchedules = hasPermission(
    session?.user,
    "ADMIN_SCHEDULER_MANAGE",
  );
  const client = useQueryClient();
  const [reason, setReason] = useState("");
  const [nextPaused, setNextPaused] = useState<boolean | null>(null);
  const [senderIdentifiers, setSenderIdentifiers] = useState<string | null>(null);
  const [providerTimezone, setProviderTimezone] = useState<string | null>(null);
  const [providerEnabled, setProviderEnabled] = useState<boolean | null>(null);
  const [providerParserVersion, setProviderParserVersion] = useState<string | null>(null);
  const [providerReason, setProviderReason] = useState("");
  const [providerConfirmOpen, setProviderConfirmOpen] = useState(false);
  const [healthConfirmOpen, setHealthConfirmOpen] = useState(false);
  const [matchingEnabled, setMatchingEnabled] = useState<boolean | null>(null);
  const control = useQuery({
    queryKey: ["deposit-automation-control"],
    queryFn: depositAutomationControl,
    enabled: canManageDepositPolicy,
  });
  const provider = useQuery({
    queryKey: ["payment-gateway-provider-settings"],
    queryFn: paymentGatewayProviderSettings,
    enabled: canViewProvider,
  });
  const catalog = useQuery({
    queryKey: ["payment-gateway-providers"],
    queryFn: paymentGatewayProviders,
    enabled: canViewProvider,
  });
  const health = useQuery({
    queryKey: ["payment-gateway-health-settings"],
    queryFn: paymentGatewayHealthSettings,
    enabled: canManageDevice,
  });
  const schedules = useQuery({
    queryKey: ["scheduled-processes"],
    queryFn: scheduledProcesses,
    enabled: canViewSchedules,
  });
  const [healthValues, setHealthValues] = useState<Record<string, string>>({});
  const [healthReason, setHealthReason] = useState("");
  const senderInput = senderIdentifiers ?? provider.data?.authorizedSmsSenderIdentifiers.join(", ") ?? "";
  const normalizedSenderIds = useMemo(
    () => senderInput.split(",").map((sender) => sender.trim()).filter(Boolean),
    [senderInput],
  );
  const senderIdsValid = normalizedSenderIds.length > 0
    && normalizedSenderIds.every((sender) => /^[A-Za-z0-9]{1,32}$/.test(sender))
    && new Set(normalizedSenderIds.map((sender) => sender.toUpperCase())).size === normalizedSenderIds.length;
  const update = useMutation({
    mutationFn: () => updateDepositAutomationControl(nextPaused!, reason.trim()),
    onSuccess: async () => {
      setNextPaused(null);
      setReason("");
      await client.invalidateQueries({ queryKey: ["deposit-automation-control"] });
    },
  });
  const updateProvider = useMutation({
    mutationFn: () => updatePaymentGatewayProviderSettings({
      expectedConfigurationVersion: provider.data!.configurationVersion,
      enabled: providerEnabled ?? provider.data!.enabled,
      authorizedSmsSenderIdentifiers: normalizedSenderIds,
      currency: provider.data!.currency,
      providerTimezone: (providerTimezone ?? provider.data!.providerTimezone).trim(),
      supportedParserVersion: providerParserVersion ?? provider.data!.supportedParserVersion,
      reason: providerReason.trim(),
    }),
    onSuccess: async () => {
      setSenderIdentifiers(null);
      setProviderTimezone(null);
      setProviderEnabled(null);
      setProviderParserVersion(null);
      setProviderReason("");
      setProviderConfirmOpen(false);
      await client.invalidateQueries({ queryKey: ["payment-gateway-provider-settings"] });
    },
  });
  const updateHealth = useMutation({
    mutationFn: () => updatePaymentGatewayHealthSettings({
      staleAfterMinutes: Number(healthValues.stale ?? health.data!.staleAfterMinutes),
      offlineAfterMinutes: Number(healthValues.offline ?? health.data!.offlineAfterMinutes),
      extendedOfflineAfterMinutes: Number(healthValues.extended ?? health.data!.extendedOfflineAfterMinutes),
      uploadStalledAfterMinutes: Number(healthValues.upload ?? health.data!.uploadStalledAfterMinutes),
      automaticMatchingEnabled: matchingEnabled ?? health.data!.automaticMatchingEnabled,
      matchingRetryBaseSeconds: Number(healthValues.retryBase ?? health.data!.matchingRetryBaseSeconds),
      matchingMaxAttempts: Number(healthValues.retryLimit ?? health.data!.matchingMaxAttempts),
      processingBacklogThreshold: Number(healthValues.backlog ?? health.data!.processingBacklogThreshold),
      processingBacklogAgeSeconds: Number(healthValues.backlogAge ?? health.data!.processingBacklogAgeSeconds),
      queuedEventAlertThreshold: Number(healthValues.queue ?? health.data!.queuedEventAlertThreshold),
      expectedConfigurationVersion: health.data!.configurationVersion,
      reason: healthReason.trim(),
    }),
    onSuccess: async () => {
      setHealthValues({}); setHealthReason("");
      setMatchingEnabled(null);
      setHealthConfirmOpen(false);
      await client.invalidateQueries({ queryKey: ["payment-gateway-health-settings"] });
      await client.invalidateQueries({ queryKey: ["payment-gateway-devices"] });
      await client.invalidateQueries({ queryKey: ["payment-gateway-overview"] });
    },
  });
  return (
    <Stack spacing={2}>
      {canManageDepositPolicy || canViewProvider || canManageDevice || canViewSchedules ? (
        <Stack direction="row" justifyContent="flex-end">
          <Button
            onClick={() => {
              if (canViewProvider) {
                void provider.refetch();
                void catalog.refetch();
              }
              if (canManageDevice) void health.refetch();
              if (canManageDepositPolicy) void control.refetch();
              if (canViewSchedules) void schedules.refetch();
            }}
            disabled={
              provider.isFetching ||
              health.isFetching ||
              control.isFetching ||
              schedules.isFetching
            }
          >
            {t("Refresh effective settings")}
          </Button>
        </Stack>
      ) : null}
      {canManageDepositPolicy ? (
        <QueryNotice pending={control.isPending} error={control.error} retry={() => void control.refetch()} />
      ) : null}
      {canViewProvider ? (
        <QueryNotice pending={provider.isPending} error={provider.error} retry={() => void provider.refetch()} />
      ) : null}
      {canManageDevice ? (
        <QueryNotice pending={health.isPending} error={health.error} retry={() => void health.refetch()} />
      ) : null}
      {canViewSchedules ? (
        <QueryNotice pending={schedules.isPending} error={schedules.error} retry={() => void schedules.refetch()} />
      ) : null}
      {provider.data ? <Card variant="outlined"><CardContent>
        <Stack spacing={1.5}>
          <Typography variant="h6">{t("Telebirr provider settings")}</Typography>
          <Typography variant="caption" color="text.secondary">
            {t("Configuration version {{version}}", { version: provider.data.configurationVersion })}
            {provider.data.updatedAt ? ` · ${formatDeviceDateTime(provider.data.updatedAt)}` : ""}
          </Typography>
          <Alert severity="info">
            {t("Effective backend ingestion")}: {provider.data.enabled ? t("Enabled") : t("Disabled")}; {t("Currency")}: {provider.data.currency}; {t("Authorized SMS sender identifiers")}: {provider.data.authorizedSmsSenderIdentifiers.join(", ")}
          </Alert>
          <FormControlLabel
            control={<Checkbox disabled={!canManageProvider} checked={providerEnabled ?? provider.data.enabled}
              onChange={(event) => setProviderEnabled(event.target.checked)} />}
            label={t("Enable incoming Telebirr SMS processing")}
          />
          <TextField
            label={t("Authorized SMS sender identifiers")}
            value={senderInput}
            disabled={!canManageProvider}
            onChange={(event) => setSenderIdentifiers(event.target.value)}
            helperText={t("Comma-separated exact sender identifiers. The initial confirmed sender is 127.")}
            error={!senderIdsValid}
            inputProps={{ maxLength: 200 }}
          />
          <TextField label={t("Currency")} value={provider.data.currency} disabled />
          <TextField
            label={t("Provider timezone")}
            value={providerTimezone ?? provider.data.providerTimezone}
            disabled
            helperText={t("Telebirr timestamps are interpreted in Africa/Addis_Ababa by both gateway and player parsers. A timezone change requires a coordinated parser release.")}
          />
          <TextField select label={t("Default parser for devices without a reported parser version")}
            value={providerParserVersion ?? provider.data.supportedParserVersion}
            disabled={!canManageProvider}
            onChange={(event) => setProviderParserVersion(event.target.value)}>
            {provider.data.supportedParserVersions.map((version) =>
              <MenuItem key={version} value={version}>{version}</MenuItem>)}
          </TextField>
          <Typography variant="caption" color="text.secondary">
            {t("Keep the current default while older devices drain their queues. New devices report their parser version independently; upgrade the default only after the compatibility view confirms rollout readiness.")}
          </Typography>
          <Typography variant="body2">
            {t("Compatible gateway parsers")}: {provider.data.supportedParserVersions.join(", ")}
          </Typography>
          <Typography variant="caption" color="warning.main">
            {t("Deprecated parsers remain accepted for queued event recovery")}: {provider.data.deprecatedParserVersions.join(", ") || t("None")}
          </Typography>
          {canManageProvider ? (
            <>
              <TextField label={t("Configuration change reason (required)")} value={providerReason}
                onChange={(event) => setProviderReason(event.target.value)} inputProps={{ maxLength: 500 }} />
              {updateProvider.error ? <Alert severity="error">
                {getUserFacingErrorMessage(updateProvider.error) ?? t("Unable to update Telebirr provider settings.")}
              </Alert> : null}
              <Button sx={{ alignSelf: "flex-start" }} variant="contained"
                disabled={!senderIdsValid || !(providerTimezone ?? provider.data.providerTimezone).trim()
                  || !providerReason.trim() || updateProvider.isPending}
                onClick={() => setProviderConfirmOpen(true)}>
                {updateProvider.isPending ? t("Saving...") : t("Save provider settings")}
              </Button>
            </>
          ) : null}
          <Typography variant="body2" color="text.secondary">
            {t("Sender identifiers filter messages only; they do not prove that a payment occurred.")}
          </Typography>
        </Stack>
      </CardContent></Card> : null}
      {health.data ? <Card variant="outlined"><CardContent><Stack spacing={1.5}>
        <Typography variant="h6">{t("Gateway health timing policy")}</Typography>
        <Typography variant="caption" color="text.secondary">{t("Policy version {{version}}", { version: health.data.configurationVersion })} · {formatDeviceDateTime(health.data.updatedAt)}</Typography>
        <Alert severity="info">
          {t("Effective backend heartbeat monitor")}: {t("stale after {{minutes}} min; offline after {{offline}} min; extended offline after {{extended}} min", {
            minutes: health.data.staleAfterMinutes, offline: health.data.offlineAfterMinutes,
            extended: health.data.extendedOfflineAfterMinutes,
          })}. {t("Android WorkManager heartbeat interval")}: {health.data.heartbeatIntervalMinutes} {t("minutes, best effort")}
        </Alert>
        <FormControlLabel control={<Checkbox checked={matchingEnabled ?? health.data.automaticMatchingEnabled}
          onChange={(event) => setMatchingEnabled(event.target.checked)} />}
          label={t("Enable automatic deposit matching (no automatic wallet credit)")} />
        {([
          ["stale", "Stale after (minutes)", 45, 240, health.data.staleAfterMinutes],
          ["offline", "Offline after (minutes)", 16, 1440, health.data.offlineAfterMinutes],
          ["extended", "Extended offline after (minutes)", 17, 10080, health.data.extendedOfflineAfterMinutes],
          ["upload", "Payment upload stalled after (minutes)", 15, 1440, health.data.uploadStalledAfterMinutes],
          ["retryBase", "Matching retry base interval (seconds)", 1, 3600, health.data.matchingRetryBaseSeconds],
          ["retryLimit", "Matching retry limit", 1, 20, health.data.matchingMaxAttempts],
          ["backlog", "Processing backlog alert threshold", 1, 100000, health.data.processingBacklogThreshold],
          ["backlogAge", "Processing backlog age alert threshold (seconds)", 1, 604800, health.data.processingBacklogAgeSeconds],
          ["queue", "Gateway queued event alert threshold", 1, 100000, health.data.queuedEventAlertThreshold],
        ] as const).map(([key, label, min, max, fallback]) => <TextField key={key} type="number" label={t(label)}
          value={healthValues[key] ?? String(fallback)} onChange={(event) => setHealthValues((old) => ({ ...old, [key]: event.target.value }))}
          inputProps={{ min, max }} />)}
        <Typography variant="caption" color="text.secondary">{t("Stale, offline and extended offline thresholds must increase in that order. Retry delay uses bounded exponential backoff. Changes apply at runtime and are audit logged.")}</Typography>
        <TextField label={t("Health policy change reason (required)")} value={healthReason} onChange={(event) => setHealthReason(event.target.value)} inputProps={{ maxLength: 500 }} />
        {updateHealth.error ? <Alert severity="error">{getUserFacingErrorMessage(updateHealth.error) ?? t("Unable to update health policy.")}</Alert> : null}
        <Button variant="contained" sx={{ alignSelf: "flex-start" }} disabled={!healthReason.trim() || updateHealth.isPending}
          onClick={() => setHealthConfirmOpen(true)}>{t("Save health policy")}</Button>
      </Stack></CardContent></Card> : null}
      {control.data ? <>
        {canViewProvider ? <Card variant="outlined"><CardContent>
          <Stack spacing={1.5}>
            <Typography variant="h6">{t("Payment provider catalog")}</Typography>
            {catalog.isPending ? <QueryNotice pending error={null} retry={() => void catalog.refetch()} /> : null}
            {catalog.isError ? <QueryNotice pending={false} error={catalog.error} retry={() => void catalog.refetch()} /> : null}
            {catalog.data?.map((entry) => (
              <Box key={entry.providerCode} sx={{ border: 1, borderColor: "divider", borderRadius: 1, p: 1.5 }}>
                <Typography variant="subtitle1">{entry.displayName} · {entry.providerCode}</Typography>
                <Typography variant="body2">{t("Currency")}: {entry.currency}</Typography>
                <Typography variant="body2">{t("Gateway enrollment")}: {entry.gatewayEnrollmentSupported ? t("Implemented") : t("Unavailable")}</Typography>
                <Typography variant="body2">{t("Event ingestion")}: {entry.eventIngestionSupported ? t("Implemented") : t("Unavailable")}</Typography>
                <Typography variant="body2">{t("Player deposits")}: {entry.playerDepositSupported ? t("Implemented") : t("Unavailable")}</Typography>
                <Typography variant="body2">{t("Provider configuration")}: {entry.settingsEnabled ? t("Enabled") : t("Disabled")}</Typography>
                <Typography variant="body2">{t("Eligible receiving accounts")}: {entry.eligibleReceivingAccountCount}</Typography>
                <Typography variant="body2">{t("Selectable for gateway enrollment")}: {entry.selectableForGatewayEnrollment ? t("Yes") : t("No")}</Typography>
              </Box>
            ))}
          </Stack>
        </CardContent></Card> : null}
        <Card variant="outlined"><CardContent>
          <Stack spacing={1.5}>
            <Typography variant="h6">{t("Emergency automatic approval pause")}</Typography>
            <Alert severity={control.data.paused ? "warning" : "success"}>
              {control.data.paused ? t("Automatic approval is paused.") : t("Automatic approval is not paused.")}
            </Alert>
            <Typography variant="body2">
              {control.data.automaticApprovalAvailable
                ? t("The backend currently supports the configured trusted verification flow.")
                : t("Automatic verified approval is unavailable. SMS-assisted matching remains review-only.")}
            </Typography>
            <Typography variant="caption" color="text.secondary">
              {t("Control version {{version}}", { version: control.data.version })}
              {control.data.updatedAt ? ` · ${formatDeviceDateTime(control.data.updatedAt)}` : ""}
              {control.data.updateReason ? ` · ${t("Reason")}: ${control.data.updateReason}` : ""}
            </Typography>
            <TextField label={t("Change reason (required)")} value={reason} onChange={(event) => setReason(event.target.value)} inputProps={{ maxLength: 500 }} />
            <Button sx={{ alignSelf: "flex-start" }} variant="contained" color={control.data.paused ? "primary" : "warning"}
              disabled={!reason.trim()} onClick={() => setNextPaused(!control.data!.paused)}>
              {control.data.paused ? t("Resume automatic approval") : t("Pause automatic approval")}
            </Button>
          </Stack>
        </CardContent></Card>
        <Card variant="outlined"><CardContent>
          <Stack spacing={1}>
            <Typography variant="h6">{t("Supported verification modes")}</Typography>
            {provider.data?.supportedVerificationModes.map((mode) => <Typography key={mode}><strong>{t(mode)}</strong> — {t(mode === "MANUAL"
              ? "Existing authorized manual deposit verification."
              : "Automatic SMS ingestion and matching; verification or authorized manual review is still required.")}</Typography>)}
            <Typography color="text.secondary"><strong>{t("AUTOMATIC_VERIFIED")}</strong> — {provider.data?.automaticVerifiedAvailable && control.data.automaticApprovalAvailable
              ? t("Available under the configured trusted verification policy.")
              : t("Unavailable: trusted provider integration and approved automatic financial policy are not established.")}</Typography>
          </Stack>
        </CardContent></Card>
        <Card variant="outlined"><CardContent>
          <Stack spacing={1}>
            <Typography variant="h6">{t("Gateway processing configuration")}</Typography>
            <Typography>{t("SMS processing enablement")}: {
              provider.data ? (provider.data.enabled ? t("Enabled") : t("Disabled")) : t("Provider configuration unavailable")
            }</Typography>
            <Typography>{t("Automatic matching")}: {health.data?.automaticMatchingEnabled ? t("Enabled") : t("Disabled; accepted events remain queued for later recovery.")}</Typography>
            <Typography>{t("Verification available")}: {provider.data?.supportedVerificationModes.includes("MANUAL") ? t("Existing authorized manual deposit verification.") : t("Unavailable")}</Typography>
            <Typography>{t("Automatic approval available")}: {control.data?.automaticApprovalAvailable ? t("Yes") : t("No")}</Typography>
            <Typography>{t("Automatic approval paused")}: {control.data?.paused ? t("Yes") : t("No")}</Typography>
            <Typography>{t("Heartbeat policy")}: {t("Configurable backend policy shown below; mobile periodic work is inexact.")}</Typography>
            <Typography>{t("Matching retry policy")}: {health.data?.matchingRetryBaseSeconds} {t("seconds base interval")}, {health.data?.matchingMaxAttempts} {t("attempts maximum; bounded exponential backoff")}</Typography>
            {canViewSchedules ? <Typography>{t("Reconciliation schedule")}: {t("Existing Spring Boot schedule; interval is backend-managed.")}</Typography> : null}
            {canViewSchedules ? schedules.data?.processes.filter((process) => process.id === "payment-gateway-daily-reconciliation").map((process) =>
              <Typography key={process.id} variant="body2" color="text.secondary">
                {t("Effective interval")}: {Math.round(process.intervalMillis / 3_600_000)} {t("hours")}; {t("Process status")}: {t(process.status)}
                {process.lastSucceededAt ? ` · ${t("Last successful run")}: ${formatDeviceDateTime(process.lastSucceededAt)}` : ""}
              </Typography>) : null}
            <Typography>{t("Processing backlog alert threshold")}: {health.data?.processingBacklogThreshold} {t("items or older than")}: {health.data?.processingBacklogAgeSeconds} {t("seconds")}</Typography>
            <Typography>{t("Gateway queued event alert threshold")}: {health.data?.queuedEventAlertThreshold}</Typography>
            {canViewSchedules ? <Typography>{t("Admin scheduler controls")}: <Button size="small" component={RouterLink} to="/scheduled-processes">{t("Open scheduled processes")}</Button></Typography> : null}
          </Stack>
        </CardContent></Card>
      </> : null}
      {update.error ? <Alert severity="error">{getUserFacingErrorMessage(update.error) ?? t("Unable to update automatic approval control.")}</Alert> : null}
      <Dialog open={nextPaused !== null} onClose={() => setNextPaused(null)}>
        <DialogTitle>{nextPaused ? t("Pause automatic approval?") : t("Resume automatic approval?")}</DialogTitle>
        <DialogContent>
          <Typography>{nextPaused ? t("Pausing does not stop gateway ingestion or matching.") : t("Resuming does not automatically approve historical deposits.")}</Typography>
          {update.error ? <Alert severity="error" sx={{ mt: 2 }}>{getUserFacingErrorMessage(update.error) ?? t("Unable to update automatic approval control.")}</Alert> : null}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setNextPaused(null)}>{t("Cancel")}</Button>
          <Button variant="contained" onClick={() => update.mutate()} disabled={update.isPending || !reason.trim()}>
            {update.isPending ? t("Saving...") : t("Confirm")}
          </Button>
        </DialogActions>
      </Dialog>
      <Dialog open={providerConfirmOpen} onClose={() => setProviderConfirmOpen(false)}>
        <DialogTitle>{t("Confirm provider configuration change")}</DialogTitle>
        <DialogContent>
          <Typography>{t("This changes effective Telebirr ingestion settings for gateways after configuration refresh. Already captured payment events remain recoverable.")}</Typography>
          {updateProvider.error ? <Alert severity="error" sx={{ mt: 2 }}>{getUserFacingErrorMessage(updateProvider.error) ?? t("Unable to update Telebirr provider settings.")}</Alert> : null}
        </DialogContent>
        <DialogActions><Button onClick={() => setProviderConfirmOpen(false)}>{t("Cancel")}</Button>
          <Button variant="contained" onClick={() => updateProvider.mutate()} disabled={updateProvider.isPending || !providerReason.trim()}>
            {updateProvider.isPending ? t("Saving...") : t("Confirm")}</Button></DialogActions>
      </Dialog>
      <Dialog open={healthConfirmOpen} onClose={() => setHealthConfirmOpen(false)}>
        <DialogTitle>{t("Confirm gateway operational settings")}</DialogTitle>
        <DialogContent>
          <Typography>{t("These runtime values affect automatic matching, retry behavior and operational alerts. This does not enable automatic financial approval or wallet credits.")}</Typography>
          {updateHealth.error ? <Alert severity="error" sx={{ mt: 2 }}>{getUserFacingErrorMessage(updateHealth.error) ?? t("Unable to update health policy.")}</Alert> : null}
        </DialogContent>
        <DialogActions><Button onClick={() => setHealthConfirmOpen(false)}>{t("Cancel")}</Button>
          <Button variant="contained" onClick={() => updateHealth.mutate()} disabled={updateHealth.isPending || !healthReason.trim()}>
            {updateHealth.isPending ? t("Saving...") : t("Confirm")}</Button></DialogActions>
      </Dialog>
    </Stack>
  );
}

export function PaymentGatewayManagementPage() {
  const { t } = useTranslation();
  const section = useGatewaySection();
  const { search } = useLocation();
  const alertView = section === "exceptions" && new URLSearchParams(search).get("view") === "alerts";
  const pageTitle = alertView ? "Gateway Operational Alerts"
    : paymentGatewaySections.find((item) => item.value === section)?.label ?? "Overview";
  const panel = section === "overview" ? <OverviewPanel />
    : section === "devices" ? <DevicePanel />
      : section === "payments" ? <PaymentEventsPanel />
        : section === "unmatched" ? <PaymentEventsPanel unmatchedOnly />
          : section === "exceptions" ? alertView ? <OperationalAlertsPanel /> : <ExceptionsPanel />
            : section === "reconciliation" ? <ReconciliationPanel />
              : <SettingsPanel />;
  return (
    <AdminTablePage>
      <Stack spacing={2.5}>
        <AdminPageHeader title={t(pageTitle)} />
        {panel}
      </Stack>
    </AdminTablePage>
  );
}
