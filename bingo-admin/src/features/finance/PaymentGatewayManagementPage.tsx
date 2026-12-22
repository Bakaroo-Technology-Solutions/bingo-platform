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
  Tab,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TablePagination,
  TableRow,
  TableSortLabel,
  Tabs,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useLocation, useSearchParams } from "react-router-dom";
import { useTranslation } from "react-i18next";
import {
  createPaymentGatewayInvitation,
  depositAutomationControl,
  depositReceivingAccounts,
  deposits,
  paymentGatewayDeviceAudit,
  paymentGatewayDevices,
  paymentGatewayEvents,
  paymentGatewayExceptions,
  paymentGatewayOperationalAlerts,
  paymentGatewayOverview,
  paymentGatewayProviderSettings,
  paymentGatewayHealthSettings,
  scheduledProcesses,
  resolvePaymentGatewayException,
  retryPaymentGatewayMatching,
  updateDepositAutomationControl,
  updatePaymentGatewayDevice,
  updatePaymentGatewayAssignment,
  updatePaymentGatewayProviderSettings,
  updatePaymentGatewayHealthSettings,
} from "../../api/admin";
import type {
  DepositClaimResponse,
  PaymentGatewayDeviceResponse,
  PaymentGatewayExceptionResponse,
} from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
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

type GatewaySection =
  | "overview"
  | "devices"
  | "payments"
  | "unmatched"
  | "exceptions"
  | "reconciliation"
  | "settings";

const sections: { value: GatewaySection; label: string }[] = [
  { value: "overview", label: "Overview" },
  { value: "devices", label: "Gateway Devices" },
  { value: "payments", label: "Received Payments" },
  { value: "unmatched", label: "Unmatched Payments" },
  { value: "exceptions", label: "Verification Exceptions" },
  { value: "reconciliation", label: "Reconciliation" },
  { value: "settings", label: "Settings" },
];

function useGatewaySection(): GatewaySection {
  const { pathname } = useLocation();
  const section = pathname.split("/").filter(Boolean).at(-1);
  return sections.find((item) => item.value === section)?.value ?? "overview";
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
  return { params, update, updatePageSize, updateSort };
}

function OverviewPanel() {
  const { t } = useTranslation();
  const overview = useQuery({
    queryKey: ["payment-gateway-overview"],
    queryFn: paymentGatewayOverview,
    refetchInterval: 30_000,
  });
  const data = overview.data;
  const metrics = data
    ? [
        ["Registered devices", data.registeredDevices, "devices"],
        ["Online devices", data.onlineDevices, "devices"],
        ["Offline devices", data.offlineDevices, "devices"],
        ["Stale devices", data.staleDevices, "devices"],
        ["Suspended devices", data.suspendedDevices, "devices"],
        ["Revoked devices", data.revokedDevices, "devices"],
        ["Payments received today", data.paymentsReceivedToday, "payments"],
        ["Matched payments", data.matchedPayments, "payments"],
        ["Verified payments", data.verifiedPayments, "payments"],
        ["Automatically approved deposits", data.automaticallyApprovedDeposits, "payments"],
        ["Pending verification", data.pendingVerification, "payments"],
        ["Unmatched payments", data.unmatchedPayments, "unmatched"],
        ["Equivalent duplicate deliveries", data.duplicatePaymentDeliveries, "payments"],
        ["Conflicting payment deliveries", data.conflictingPaymentDeliveries, "exceptions"],
        ["Verification exceptions", data.verificationExceptions, "exceptions"],
        ["Processing backlog", data.processingBacklog, "payments"],
      ]
    : [];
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
          <Box display="grid" gridTemplateColumns="repeat(auto-fit, minmax(190px, 1fr))" gap={1.5}>
            {metrics.map(([label, value, target]) => (
              <Card key={String(label)} variant="outlined" component={RouterLink}
                to={`/payment-gateways/${target}`} sx={{ color: "inherit", textDecoration: "none" }}>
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
            {t("Last successful gateway synchronization")}:{" "}
            {data.lastSuccessfulSynchronizationAt
              ? formatDeviceDateTime(data.lastSuccessfulSynchronizationAt)
              : t("No successful synchronization recorded")}
          </Typography>
        </>
      ) : null}
    </Stack>
  );
}

function DevicePanel() {
  const { t } = useTranslation();
  const client = useQueryClient();
  const [inviteOpen, setInviteOpen] = useState(false);
  const [selectedAccount, setSelectedAccount] = useState("");
  const [deviceName, setDeviceName] = useState("");
  const [subscriptionIdText, setSubscriptionIdText] = useState("");
  const [singleSimAuthorized, setSingleSimAuthorized] = useState(true);
  const [invitation, setInvitation] = useState<Awaited<ReturnType<typeof createPaymentGatewayInvitation>> | null>(null);
  const [actionDevice, setActionDevice] = useState<PaymentGatewayDeviceResponse | null>(null);
  const [assignmentDevice, setAssignmentDevice] = useState<PaymentGatewayDeviceResponse | null>(null);
  const [assignmentReason, setAssignmentReason] = useState("");
  const [deviceAction, setDeviceAction] = useState<"suspend" | "activate" | "revoke" | null>(null);
  const [auditDevice, setAuditDevice] = useState<string | null>(null);
  const accounts = useQuery({
    queryKey: ["deposit-receiving-accounts"],
    queryFn: depositReceivingAccounts,
  });
  const devices = useQuery({
    queryKey: ["payment-gateway-devices"],
    queryFn: paymentGatewayDevices,
  });
  const audit = useQuery({
    queryKey: ["payment-gateway-device-audit", auditDevice],
    queryFn: () => paymentGatewayDeviceAudit(auditDevice ?? ""),
    enabled: auditDevice !== null,
  });
  const createInvitation = useMutation({
    mutationFn: () => createPaymentGatewayInvitation(
      deviceName.trim(),
      Number(selectedAccount),
      subscriptionIdText.trim() ? Number(subscriptionIdText) : null,
      singleSimAuthorized,
    ),
    onSuccess: (response) => setInvitation(response),
  });
  const updateAssignment = useMutation({
    mutationFn: () => updatePaymentGatewayAssignment(
      assignmentDevice!.deviceIdentifier,
      Number(selectedAccount),
      subscriptionIdText.trim() ? Number(subscriptionIdText) : null,
      singleSimAuthorized,
      assignmentReason.trim(),
    ),
    onSuccess: async () => {
      setAssignmentDevice(null);
      setAssignmentReason("");
      await client.invalidateQueries({ queryKey: ["payment-gateway-devices"] });
    },
  });
  const updateDevice = useMutation({
    mutationFn: () => updatePaymentGatewayDevice(actionDevice!.deviceIdentifier, deviceAction!),
    onSuccess: async () => {
      setActionDevice(null);
      setDeviceAction(null);
      await client.invalidateQueries({ queryKey: ["payment-gateway-devices"] });
    },
  });
  const openAction = (device: PaymentGatewayDeviceResponse, action: "suspend" | "activate" | "revoke") => {
    setActionDevice(device);
    setDeviceAction(action);
  };
  const closeInvitation = () => {
    setInviteOpen(false);
    setInvitation(null);
    setSelectedAccount("");
    setDeviceName("");
    setSubscriptionIdText("");
    setSingleSimAuthorized(true);
    createInvitation.reset();
  };
  const subscriptionId = subscriptionIdText.trim() ? Number(subscriptionIdText) : null;
  const validSimAssignment = subscriptionId === null
    ? singleSimAuthorized
    : Number.isSafeInteger(subscriptionId) && subscriptionId >= 0 && !singleSimAuthorized;

  return (
    <Stack spacing={2}>
      <Stack direction="row" justifyContent="space-between" alignItems="center">
        <Typography color="text.secondary">{t("Gateway device registration and authorization status.")}</Typography>
        <Button variant="contained" onClick={() => setInviteOpen(true)}>{t("Generate enrollment invitation")}</Button>
      </Stack>
      <QueryNotice pending={devices.isPending} error={devices.error} retry={() => void devices.refetch()} />
      {createInvitation.error ? <Alert severity="error">{getUserFacingErrorMessage(createInvitation.error) ?? t("Unable to create enrollment invitation.")}</Alert> : null}
      {updateDevice.error ? <Alert severity="error">{getUserFacingErrorMessage(updateDevice.error) ?? t("Unable to update device status.")}</Alert> : null}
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
              {devices.data.map((device) => (
                <TableRow key={device.deviceIdentifier} hover>
                  <TableCell>
                    <Typography fontWeight={600}>{device.displayName}</Typography>
                    <Typography variant="caption" color="text.secondary">{device.deviceIdentifier}</Typography>
                  </TableCell>
                  <TableCell>{device.paymentProvider}<Typography display="block" variant="caption">
                    #{device.receivingBankAccountId} · {t("Assignment")} {device.assignmentVersion}
                    {device.receivingSubscriptionId == null
                      ? device.singleSimAuthorized ? ` · ${t("Authorized single-SIM")}` : ""
                      : ` · ${t("SIM")} ${device.receivingSubscriptionId}`}
                  </Typography></TableCell>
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
                  <TableCell>{device.smsPermissionAvailable === false ? <Chip size="small" color="warning" label={t("SMS permission unavailable")} /> : null}
                    {device.paymentUploadStalled ? <Chip size="small" color="error" label={t("Payment upload stalled")} /> : null}</TableCell>
                  <TableCell>
                    <Stack direction="row" flexWrap="wrap">
                      <Button size="small" onClick={() => setAuditDevice(device.deviceIdentifier)}>{t("Audit history")}</Button>
                      {device.deviceStatus !== "REVOKED" ? (
                        <Button size="small" onClick={() => {
                          setAssignmentDevice(device);
                          setSelectedAccount(String(device.receivingBankAccountId ?? ""));
                          setSubscriptionIdText(device.receivingSubscriptionId == null ? "" : String(device.receivingSubscriptionId));
                          setSingleSimAuthorized(device.singleSimAuthorized);
                          setAssignmentReason("");
                          updateAssignment.reset();
                        }}>{t("Change assignment")}</Button>
                      ) : null}
                      {device.deviceStatus === "ACTIVE"
                        ? <Button size="small" color="warning" onClick={() => openAction(device, "suspend")}>{t("Suspend")}</Button>
                        : device.deviceStatus === "DISABLED"
                          ? <Button size="small" onClick={() => openAction(device, "activate")}>{t("Activate")}</Button>
                          : null}
                      {device.deviceStatus !== "REVOKED"
                        ? <Button size="small" color="error" onClick={() => openAction(device, "revoke")}>{t("Revoke")}</Button>
                        : null}
                    </Stack>
                  </TableCell>
                </TableRow>
              ))}
              {devices.data.length === 0 ? <TableRow><TableCell colSpan={10} align="center">{t("No gateway devices registered.")}</TableCell></TableRow> : null}
            </TableBody>
          </Table>
        </Box>
      ) : null}
      <Alert severity="info">
        {t("Credential rotation is initiated by the enrolled device. Admins cannot retrieve device secrets.")}
      </Alert>
      <Dialog open={inviteOpen} onClose={closeInvitation} fullWidth maxWidth="sm">
        <DialogTitle>{invitation ? t("One-time enrollment invitation") : t("Register a gateway device")}</DialogTitle>
        <DialogContent>
          {invitation ? (
            <Stack spacing={1.5} sx={{ pt: 1 }}>
              <Alert severity="warning">{t("Copy this enrollment token now. It is shown only once and expires at {{time}}.", { time: formatDeviceDateTime(invitation.expiresAt) })}</Alert>
              <Typography>{t("Device name")}: {invitation.displayName}</Typography>
              <TextField label={t("Enrollment token")} value={invitation.enrollmentToken} multiline minRows={2} fullWidth InputProps={{ readOnly: true }} />
              <Button onClick={() => void navigator.clipboard?.writeText(invitation.enrollmentToken)}>{t("Copy token")}</Button>
            </Stack>
          ) : (
            <Stack spacing={2} sx={{ pt: 1 }}>
              <Typography>{t("Provider")}: Telebirr</Typography>
              <TextField label={t("Device name")} value={deviceName} onChange={(event) => setDeviceName(event.target.value)} required inputProps={{ maxLength: 120 }} />
              <FormControl fullWidth>
                <InputLabel>{t("Receiving account")}</InputLabel>
                <Select value={selectedAccount} label={t("Receiving account")} onChange={(event) => setSelectedAccount(event.target.value)}>
                  {(accounts.data ?? []).filter((account) => account.active && account.playerDepositsEnabled).map((account) => (
                    <MenuItem key={account.id} value={String(account.id)}>
                      {account.bankName} · {account.accountHolderName} · {account.maskedAccountNumber}
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>
              <TextField
                label={t("Receiving SIM subscription ID")}
                type="number"
                value={subscriptionIdText}
                onChange={(event) => {
                  setSubscriptionIdText(event.target.value);
                  if (event.target.value.trim()) setSingleSimAuthorized(false);
                }}
                inputProps={{ min: 0, step: 1 }}
                helperText={t("Leave blank only when the authorized device has one SIM.")}
              />
              <FormControlLabel
                control={<Checkbox checked={singleSimAuthorized} onChange={(event) => setSingleSimAuthorized(event.target.checked)} />}
                label={t("Explicitly authorize single-SIM routing")}
              />
              {accounts.isError ? <Alert severity="error">{getUserFacingErrorMessage(accounts.error) ?? t("Unable to load receiving accounts.")}</Alert> : null}
              {accounts.data?.length === 0 ? <Alert severity="info">{t("No receiving accounts are available for gateway assignment.")}</Alert> : null}
            </Stack>
          )}
        </DialogContent>
        <DialogActions>
          <Button onClick={closeInvitation}>{invitation ? t("Close") : t("Cancel")}</Button>
          {!invitation ? <Button variant="contained" disabled={!selectedAccount || !deviceName.trim() || !validSimAssignment || createInvitation.isPending} onClick={() => createInvitation.mutate()}>
            {createInvitation.isPending ? t("Creating...") : t("Generate invitation")}
          </Button> : null}
        </DialogActions>
      </Dialog>
      <Dialog open={assignmentDevice !== null} onClose={() => setAssignmentDevice(null)} fullWidth maxWidth="sm">
        <DialogTitle>{t("Change receiving assignment")}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 1 }}>
            <Typography>{assignmentDevice?.displayName}</Typography>
            <FormControl fullWidth>
              <InputLabel>{t("Receiving account")}</InputLabel>
              <Select value={selectedAccount} label={t("Receiving account")} onChange={(event) => setSelectedAccount(event.target.value)}>
                {(accounts.data ?? []).filter((account) => account.active && account.playerDepositsEnabled).map((account) => (
                  <MenuItem key={account.id} value={String(account.id)}>
                    {account.bankName} · {account.accountHolderName} · {account.maskedAccountNumber}
                  </MenuItem>
                ))}
              </Select>
            </FormControl>
            <TextField
              label={t("Receiving SIM subscription ID")}
              type="number"
              value={subscriptionIdText}
              onChange={(event) => {
                setSubscriptionIdText(event.target.value);
                if (event.target.value.trim()) setSingleSimAuthorized(false);
              }}
              inputProps={{ min: 0, step: 1 }}
              helperText={t("Leave blank only when the authorized device has one SIM.")}
            />
            <FormControlLabel
              control={<Checkbox checked={singleSimAuthorized} onChange={(event) => setSingleSimAuthorized(event.target.checked)} />}
              label={t("Explicitly authorize single-SIM routing")}
            />
            <TextField label={t("Reason for assignment change")} value={assignmentReason}
              onChange={(event) => setAssignmentReason(event.target.value)} required multiline inputProps={{ maxLength: 500 }} />
            {updateAssignment.error ? <Alert severity="error">
              {getUserFacingErrorMessage(updateAssignment.error) ?? t("Unable to update receiving assignment.")}
            </Alert> : null}
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setAssignmentDevice(null)}>{t("Cancel")}</Button>
          <Button variant="contained" disabled={!selectedAccount || !validSimAssignment || !assignmentReason.trim() || updateAssignment.isPending}
            onClick={() => updateAssignment.mutate()}>
            {updateAssignment.isPending ? t("Saving...") : t("Save assignment")}
          </Button>
        </DialogActions>
      </Dialog>
      <Dialog open={actionDevice !== null} onClose={() => { setActionDevice(null); setDeviceAction(null); }}>
        <DialogTitle>{deviceAction ? t(`${deviceAction[0].toUpperCase()}${deviceAction.slice(1)} device?`) : ""}</DialogTitle>
        <DialogContent>
          <Typography>{t("This changes gateway authorization for {{device}}.", { device: actionDevice?.displayName ?? "" })}</Typography>
          {deviceAction === "revoke" ? <Alert severity="warning" sx={{ mt: 2 }}>{t("Revocation permanently disables this credential. A new enrollment is required to reconnect.")}</Alert> : null}
          {updateDevice.error ? <Alert severity="error" sx={{ mt: 2 }}>{getUserFacingErrorMessage(updateDevice.error) ?? t("Unable to update device status.")}</Alert> : null}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => { setActionDevice(null); setDeviceAction(null); }}>{t("Cancel")}</Button>
          <Button color={deviceAction === "revoke" ? "error" : "primary"} onClick={() => updateDevice.mutate()} disabled={updateDevice.isPending}>
            {updateDevice.isPending ? t("Saving...") : t("Confirm")}
          </Button>
        </DialogActions>
      </Dialog>
      <Dialog open={auditDevice !== null} onClose={() => setAuditDevice(null)} fullWidth maxWidth="md">
        <DialogTitle>{t("Device audit history")}</DialogTitle>
        <DialogContent>
          <QueryNotice pending={audit.isPending} error={audit.error} retry={() => void audit.refetch()} />
          {audit.data ? <Table size="small"><TableHead><TableRow>
            <TableCell>{t("Action")}</TableCell><TableCell>{t("Actor")}</TableCell><TableCell>{t("Time")}</TableCell>
          </TableRow></TableHead><TableBody>
            {audit.data.map((item) => <TableRow key={item.id}>
              <TableCell>{t(item.action)}</TableCell><TableCell>{item.actorUserId == null ? t("System") : `Admin #${item.actorUserId}`}</TableCell>
              <TableCell>{formatDeviceDateTime(item.occurredAt)}</TableCell>
            </TableRow>)}
            {audit.data.length === 0 ? <TableRow><TableCell colSpan={3}>{t("No device audit events recorded.")}</TableCell></TableRow> : null}
          </TableBody></Table> : null}
        </DialogContent>
        <DialogActions><Button onClick={() => setAuditDevice(null)}>{t("Close")}</Button></DialogActions>
      </Dialog>
    </Stack>
  );
}

function PaymentEventsPanel({ unmatchedOnly = false }: { unmatchedOnly?: boolean }) {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const client = useQueryClient();
  const { params, update, updatePageSize, updateSort } = useGatewaySearch();
  const page = Math.max(0, Number(params.get("page") ?? 0));
  const size = Math.min(100, Math.max(10, Number(params.get("size") ?? 20)));
  const query = params.get("query") ?? "";
  const matchingStatus = unmatchedOnly ? "UNMATCHED" : params.get("matchingStatus") ?? "";
  const verificationStatus = params.get("verificationStatus") ?? "";
  const parsingStatus = params.get("parsingStatus") ?? "";
  const provider = params.get("provider") ?? "";
  const from = params.get("from") ?? "";
  const to = params.get("to") ?? "";
  const sort = (params.get("sort") ?? "receivedAt") as "receivedAt" | "amount" | "provider" | "reference";
  const direction = params.get("direction") === "asc" ? "asc" : "desc";
  const calendarPreference = currentCalendarPreference();
  const events = useQuery({
    queryKey: [
      "payment-gateway-events", query, provider, matchingStatus, verificationStatus,
      parsingStatus, from, to, page, size, sort, direction,
    ],
    queryFn: () => paymentGatewayEvents({
      query: query || undefined,
      provider: provider || undefined,
      matchingStatus: matchingStatus || undefined,
      verificationStatus: verificationStatus || undefined,
      parsingStatus: parsingStatus || undefined,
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
      <Stack direction={{ xs: "column", md: "row" }} spacing={1.5} alignItems={{ md: "center" }}>
        <TextField label={t("Search reference, event or deposit")} value={query} onChange={(event) => update("query", event.target.value)} fullWidth />
        <FormControl sx={{ minWidth: 150 }}>
          <InputLabel>{t("Provider")}</InputLabel>
          <Select value={provider} label={t("Provider")} onChange={(event) => update("provider", event.target.value)}>
            <MenuItem value="">{t("All providers")}</MenuItem>
            <MenuItem value="TELEBIRR">Telebirr</MenuItem>
          </Select>
        </FormControl>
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
              {unmatchedOnly ? <TableCell>{t("Actions")}</TableCell> : null}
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
                    ? <Button size="small" component={RouterLink} to={`/deposits/${item.depositId}`}>{item.depositOperationId ?? `#${item.depositId}`}</Button>
                    : t("No deposit linked")}
                  <Typography variant="caption" display="block" color="text.secondary">
                    {item.depositStatus ? `${t("Posting")}: ${t(item.depositStatus)}` : `${t("Settlement")}: ${t(item.settlementStatus)}`}
                  </Typography>
                </TableCell>
                {unmatchedOnly ? <TableCell><Button size="small" onClick={() => retryMatching.mutate(item.id)} disabled={retryMatching.isPending}>{t("Retry matching")}</Button></TableCell> : null}
              </TableRow>)}
              {eventRows.length === 0 ? <TableRow><TableCell colSpan={unmatchedOnly ? 12 : 11} align="center">{t("No payment events match these filters.")}</TableCell></TableRow> : null}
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
      {operationalAlerts.data?.filter((item) => item.alertType === "UNSUPPORTED_REVERSAL_MESSAGES").map((alert) => (
        <Alert severity="warning" key={alert.id}>
          {t("Unsupported suspected reversal SMS detected on gateway {{device}}; review the device diagnostics and obtain a sanitized provider example.", {
            device: alert.deviceIdentifier ?? t("unknown device"),
          })} {t("Occurrences: {{count}}", { count: alert.occurrenceCount })}
        </Alert>
      ))}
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
                  {item.depositClaimId != null ? <Button size="small" component={RouterLink} to={`/deposits/${item.depositClaimId}`}>{t("Open deposit")}</Button> : null}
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

function ReconciliationPanel() {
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

function SettingsPanel() {
  const { t } = useTranslation();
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
  });
  const provider = useQuery({
    queryKey: ["payment-gateway-provider-settings"],
    queryFn: paymentGatewayProviderSettings,
  });
  const health = useQuery({ queryKey: ["payment-gateway-health-settings"], queryFn: paymentGatewayHealthSettings });
  const schedules = useQuery({ queryKey: ["scheduled-processes"], queryFn: scheduledProcesses });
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
      <Stack direction="row" justifyContent="flex-end">
        <Button onClick={() => { void provider.refetch(); void health.refetch(); void control.refetch(); void schedules.refetch(); }}
          disabled={provider.isFetching || health.isFetching || control.isFetching || schedules.isFetching}>{t("Refresh effective settings")}</Button>
      </Stack>
      <QueryNotice pending={control.isPending} error={control.error} retry={() => void control.refetch()} />
      <QueryNotice pending={provider.isPending} error={provider.error} retry={() => void provider.refetch()} />
      <QueryNotice pending={health.isPending} error={health.error} retry={() => void health.refetch()} />
      <QueryNotice pending={schedules.isPending} error={schedules.error} retry={() => void schedules.refetch()} />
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
            control={<Checkbox checked={providerEnabled ?? provider.data.enabled}
              onChange={(event) => setProviderEnabled(event.target.checked)} />}
            label={t("Enable incoming Telebirr SMS processing")}
          />
          <TextField
            label={t("Authorized SMS sender identifiers")}
            value={senderInput}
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
            <Typography>{t("Reconciliation schedule")}: {t("Existing Spring Boot schedule; interval is backend-managed.")}</Typography>
            {schedules.data?.processes.filter((process) => process.id === "payment-gateway-daily-reconciliation").map((process) =>
              <Typography key={process.id} variant="body2" color="text.secondary">
                {t("Effective interval")}: {Math.round(process.intervalMillis / 3_600_000)} {t("hours")}; {t("Process status")}: {t(process.status)}
                {process.lastSucceededAt ? ` · ${t("Last successful run")}: ${formatDeviceDateTime(process.lastSucceededAt)}` : ""}
              </Typography>)}
            <Typography>{t("Processing backlog alert threshold")}: {health.data?.processingBacklogThreshold} {t("items or older than")}: {health.data?.processingBacklogAgeSeconds} {t("seconds")}</Typography>
            <Typography>{t("Gateway queued event alert threshold")}: {health.data?.queuedEventAlertThreshold}</Typography>
            <Typography>{t("Admin scheduler controls")}: <Button size="small" component={RouterLink} to="/scheduled-processes">{t("Open scheduled processes")}</Button></Typography>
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
  const panel = section === "overview" ? <OverviewPanel />
    : section === "devices" ? <DevicePanel />
      : section === "payments" ? <PaymentEventsPanel />
        : section === "unmatched" ? <PaymentEventsPanel unmatchedOnly />
          : section === "exceptions" ? <ExceptionsPanel />
            : section === "reconciliation" ? <ReconciliationPanel />
              : <SettingsPanel />;
  return (
    <AdminTablePage>
      <Stack spacing={2.5}>
        <AdminPageHeader
          title={t("nav.paymentGateways")}
          description={t("Manage gateway devices and review payment evidence without bypassing deposit approval controls.")}
        />
        <Tabs value={section} variant="scrollable" scrollButtons="auto" aria-label={t("Payment gateway sections")}>
          {sections.map((item) => (
            <Tab key={item.value} value={item.value} label={t(item.label)} component={RouterLink}
              to={`/payment-gateways/${item.value}`} />
          ))}
        </Tabs>
        {panel}
      </Stack>
    </AdminTablePage>
  );
}
