import { useEffect, useMemo, useRef, useState } from "react";
import {
  Alert,
  Box,
  Breadcrumbs,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  FormControl,
  FormControlLabel,
  FormLabel,
  Link,
  MenuItem,
  Radio,
  RadioGroup,
  Select,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import { useTranslation } from "react-i18next";
import {
  depositReceivingAccounts,
  paymentGatewayDeviceAudit,
  paymentGatewayDeviceDetails,
  updatePaymentGatewayAssignment,
  updatePaymentGatewayDevice,
} from "../../api/admin";
import { ApiError, getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { UnsavedChangesGuard } from "../../hooks/useUnsavedChangesGuard";
import { formatDeviceDateTime } from "../../utils/ethiopianDateTime";

type LifecycleAction = "suspend" | "activate" | "revoke";

const lifecycleReasons: Record<LifecycleAction, readonly string[]> = {
  suspend: [
    "Security concern",
    "Device reported lost or stolen",
    "Maintenance or investigation",
    "Authorization temporarily paused",
    "Other",
  ],
  activate: [
    "Device recovered",
    "Maintenance completed",
    "Security review cleared",
    "Suspension no longer required",
    "Other",
  ],
  revoke: [
    "Device replaced",
    "Device reported lost or stolen",
    "Security compromise",
    "Device permanently decommissioned",
    "Duplicate registration",
    "Other",
  ],
};

const deviceSectionLinks = [
  { id: "gateway-device-overview", label: "Overview" },
  { id: "gateway-device-payment-activity", label: "Payment activity" },
  { id: "gateway-device-alerts", label: "Operational alerts" },
  { id: "gateway-device-assignment", label: "Receiving account and SIM assignment" },
  { id: "gateway-device-lifecycle", label: "Device lifecycle" },
  { id: "gateway-device-audit", label: "Audit history" },
] as const;

function isEligibleReceivingAccount(account: {
  active: boolean;
  playerDepositsEnabled: boolean;
  gatewayAssignmentEnabled?: boolean;
  paymentProviderCode?: string | null;
  currency: string;
}, providerCode: string | null | undefined) {
  return account.active
    && account.playerDepositsEnabled
    && account.gatewayAssignmentEnabled === true
    && Boolean(providerCode)
    && account.paymentProviderCode?.toUpperCase() === providerCode?.toUpperCase()
    && account.currency.toUpperCase() === "ETB";
}

function MetricCard({ label, value, color }: { label: string; value: string; color?: "default" | "success" | "warning" | "error" }) {
  return (
    <Card variant="outlined">
      <CardContent>
        <Typography color="text.secondary" variant="body2">{label}</Typography>
        <Chip sx={{ mt: 1 }} label={value} color={color} />
      </CardContent>
    </Card>
  );
}

function InformationRow({ label, value }: { label: string; value: string }) {
  return (
    <Stack direction={{ xs: "column", sm: "row" }} spacing={{ xs: 0.25, sm: 2 }} sx={{ py: 1 }}>
      <Typography variant="body2" color="text.secondary" sx={{ minWidth: { sm: 220 } }}>{label}</Typography>
      <Typography variant="body2" sx={{ overflowWrap: "anywhere" }}>{value}</Typography>
    </Stack>
  );
}

function queryErrorMessage(error: unknown, t: (key: string) => string) {
  return error instanceof ApiError && error.status === 404
    ? t("Gateway device not found.")
    : getUserFacingErrorMessage(error) ?? t("Unable to load gateway device details.");
}

export function GatewayDeviceDetailsPage() {
  const { t } = useTranslation();
  const { deviceIdentifier = "" } = useParams();
  const client = useQueryClient();
  const [editingAssignment, setEditingAssignment] = useState(false);
  const [accountId, setAccountId] = useState("");
  const [subscriptionIdText, setSubscriptionIdText] = useState("");
  const [singleSimAuthorized, setSingleSimAuthorized] = useState(true);
  const [assignmentReason, setAssignmentReason] = useState("");
  const [expectedAssignmentVersion, setExpectedAssignmentVersion] = useState<number | null>(null);
  const [assignmentConflict, setAssignmentConflict] = useState(false);
  const [discardOpen, setDiscardOpen] = useState(false);
  const [lifecycleAction, setLifecycleAction] = useState<LifecycleAction | null>(null);
  const [lifecycleReason, setLifecycleReason] = useState("");
  const [lifecycleCustomReason, setLifecycleCustomReason] = useState("");

  const details = useQuery({
    queryKey: ["payment-gateway-device-details", deviceIdentifier],
    queryFn: () => paymentGatewayDeviceDetails(deviceIdentifier),
    enabled: Boolean(deviceIdentifier),
    refetchInterval: 30_000,
  });
  const audit = useQuery({
    queryKey: ["payment-gateway-device-audit", deviceIdentifier],
    queryFn: () => paymentGatewayDeviceAudit(deviceIdentifier),
    enabled: Boolean(deviceIdentifier),
  });
  const accounts = useQuery({
    queryKey: ["deposit-receiving-accounts"],
    queryFn: depositReceivingAccounts,
  });
  const device = details.data?.device;
  const eligibleAccounts = (accounts.data ?? []).filter((account) =>
    isEligibleReceivingAccount(account, device?.paymentProvider));
  const currentAccount = accounts.data?.find((account) => account.id === device?.receivingBankAccountId);
  const selectedAccount = eligibleAccounts.find((account) => String(account.id) === accountId);
  const originalAssignment = useMemo(() => device ? {
    accountId: String(device.receivingBankAccountId ?? ""),
    subscriptionId: device.receivingSubscriptionId == null ? "" : String(device.receivingSubscriptionId),
    singleSimAuthorized: device.singleSimAuthorized,
  } : null, [device]);
  const assignmentChanged = Boolean(originalAssignment && (
    accountId !== originalAssignment.accountId
    || subscriptionIdText.trim() !== originalAssignment.subscriptionId
    || singleSimAuthorized !== originalAssignment.singleSimAuthorized
  ));
  const assignmentDirty = editingAssignment && (assignmentChanged || Boolean(assignmentReason.trim()));
  const subscriptionId = subscriptionIdText.trim() ? Number(subscriptionIdText) : null;
  const validSimAssignment = subscriptionId === null
    ? singleSimAuthorized
    : Number.isSafeInteger(subscriptionId) && subscriptionId >= 0 && !singleSimAuthorized;

  useEffect(() => {
    if (!device || editingAssignment) return;
    setAccountId(String(device.receivingBankAccountId ?? ""));
    setSubscriptionIdText(device.receivingSubscriptionId == null ? "" : String(device.receivingSubscriptionId));
    setSingleSimAuthorized(device.singleSimAuthorized);
    setAssignmentReason("");
  }, [device, editingAssignment]);

  const invalidateDeviceData = async () => {
    await Promise.all([
      client.invalidateQueries({ queryKey: ["payment-gateway-device-details", deviceIdentifier] }),
      client.invalidateQueries({ queryKey: ["payment-gateway-device-audit", deviceIdentifier] }),
      client.invalidateQueries({ queryKey: ["payment-gateway-devices"] }),
      client.invalidateQueries({ queryKey: ["payment-gateway-overview"] }),
    ]);
  };
  const assignment = useMutation({
    mutationFn: () => {
      if (expectedAssignmentVersion === null) {
        throw new Error("Assignment version is unavailable; reopen the assignment editor.");
      }
      return updatePaymentGatewayAssignment(
        deviceIdentifier,
        expectedAssignmentVersion,
        Number(accountId),
        singleSimAuthorized ? null : subscriptionId,
        singleSimAuthorized,
        assignmentReason.trim(),
      );
    },
    onSuccess: async () => {
      setEditingAssignment(false);
      setAssignmentReason("");
      setExpectedAssignmentVersion(null);
      setAssignmentConflict(false);
      await invalidateDeviceData();
    },
    onError: async (error) => {
      if (error instanceof ApiError && error.status === 409
        && error.code === "GATEWAY_ASSIGNMENT_VERSION_CONFLICT") {
        setAssignmentConflict(true);
        await details.refetch();
      }
    },
  });
  const lifecycle = useMutation({
    mutationFn: (action: LifecycleAction) => updatePaymentGatewayDevice(
      deviceIdentifier,
      action,
      lifecycleReason === "Other"
        ? `Other: ${lifecycleCustomReason.trim()}`
        : lifecycleReason,
    ),
    onSuccess: async () => {
      setLifecycleAction(null);
      setLifecycleReason("");
      setLifecycleCustomReason("");
      await invalidateDeviceData();
    },
  });
  const assignmentCanSave = Boolean(
    assignmentChanged
    && expectedAssignmentVersion != null
    && !assignmentConflict
    && selectedAccount
    && validSimAssignment
    && assignmentReason.trim()
    && !accounts.isPending
    && !accounts.isError
    && !assignment.isPending,
  );

  const refresh = async () => {
    await Promise.all([details.refetch(), audit.refetch(), accounts.refetch()]);
  };
  const previousDeviceIdentifier = useRef(deviceIdentifier);
  const resetAssignmentMutation = assignment.reset;
  useEffect(() => {
    if (previousDeviceIdentifier.current === deviceIdentifier) return;
    previousDeviceIdentifier.current = deviceIdentifier;
    setEditingAssignment(false);
    setAssignmentConflict(false);
    setExpectedAssignmentVersion(null);
    setAssignmentReason("");
    resetAssignmentMutation();
  }, [deviceIdentifier, resetAssignmentMutation]);
  const startAssignmentEdit = () => {
    if (!device) return;
    setAccountId(String(device.receivingBankAccountId ?? ""));
    setSubscriptionIdText(device.receivingSubscriptionId == null ? "" : String(device.receivingSubscriptionId));
    setSingleSimAuthorized(device.singleSimAuthorized);
    setAssignmentReason("");
    setExpectedAssignmentVersion(device.assignmentVersion);
    setAssignmentConflict(false);
    assignment.reset();
    setEditingAssignment(true);
  };
  const cancelAssignmentEdit = () => {
    if (assignmentDirty) {
      setDiscardOpen(true);
      return;
    }
    setEditingAssignment(false);
    setExpectedAssignmentVersion(null);
  };
  const discardAssignmentChanges = () => {
    setDiscardOpen(false);
    setEditingAssignment(false);
    if (device) {
      setAccountId(String(device.receivingBankAccountId ?? ""));
      setSubscriptionIdText(device.receivingSubscriptionId == null ? "" : String(device.receivingSubscriptionId));
      setSingleSimAuthorized(device.singleSimAuthorized);
    }
    setAssignmentReason("");
    setExpectedAssignmentVersion(null);
    setAssignmentConflict(false);
    assignment.reset();
  };
  const reviewCurrentAssignment = () => {
    if (!device) return;
    setAccountId(String(device.receivingBankAccountId ?? ""));
    setSubscriptionIdText(device.receivingSubscriptionId == null ? "" : String(device.receivingSubscriptionId));
    setSingleSimAuthorized(device.singleSimAuthorized);
    setExpectedAssignmentVersion(device.assignmentVersion);
    setAssignmentReason("");
    setAssignmentConflict(false);
    assignment.reset();
  };
  const activityItems = details.data ? [
    ["Received payment events", details.data.activity.receivedPaymentEvents],
    ["Matched payments", details.data.activity.matchedPayments],
    ["Unmatched payments", details.data.activity.unmatchedPayments],
    ["Pending verification", details.data.activity.pendingVerification],
    ["Verification exceptions", details.data.activity.verificationExceptions],
    ["Failed payment processing", details.data.activity.failedPaymentProcessing],
  ] as const : [];

  const alertSeverity = device?.healthStatus === "ONLINE" ? "success"
    : device?.healthStatus === "OFFLINE" || device?.healthStatus === "REVOKED" ? "error"
      : device?.healthStatus === "STALE" ? "warning" : "default";
  const smsPermission = device?.smsPermissionAvailable === true ? t("Available")
    : device?.smsPermissionAvailable === false ? t("Unavailable") : t("Unknown");
  const deliveryHealth = device?.paymentUploadStalled ? t("Stalled")
    : !device?.lastSuccessfulEventDeliveryAt ? t("Unknown")
      : device.pendingEventCount === 0 ? t("No pending events")
        : t("No delivery stall detected");

  if (details.isPending) {
    return (
      <AdminTablePage enabled={false}>
        <Stack spacing={2.5}>
          <AdminPageHeader title={t("Gateway Device Details")} />
          <Stack direction="row" spacing={1} alignItems="center" role="status">
            <CircularProgress size={18} />
            <Typography>{t("Loading gateway device details")}</Typography>
          </Stack>
        </Stack>
      </AdminTablePage>
    );
  }

  if (!device) {
    const notFound = details.error instanceof ApiError && details.error.status === 404;
    return (
      <AdminTablePage enabled={false}>
        <Stack spacing={2.5}>
          <AdminPageHeader title={t("Gateway Device Details")} />
          {details.error ? (
            <Alert severity={notFound ? "warning" : "error"}
              action={!notFound ? <Button onClick={() => void details.refetch()}>{t("Retry")}</Button> : undefined}>
              {queryErrorMessage(details.error, t)}
            </Alert>
          ) : null}
          <Button component={RouterLink} to="/payment-gateways/devices" sx={{ alignSelf: "flex-start" }}>
            {t("Back to Gateway Devices")}
          </Button>
        </Stack>
      </AdminTablePage>
    );
  }

  return (
    <AdminTablePage enabled={false}>
      <Stack spacing={2.5}>
        <Breadcrumbs aria-label={t("Breadcrumb")}>
          <Link component={RouterLink} to="/payment-gateways/overview">{t("Payment Gateways")}</Link>
          <Link component={RouterLink} to="/payment-gateways/devices">{t("Gateway Devices")}</Link>
          <Typography color="text.primary">{device.displayName}</Typography>
        </Breadcrumbs>
        <AdminPageHeader
          title={device.displayName}
          description={device.deviceIdentifier}
          actions={<Button component={RouterLink} to="/payment-gateways/devices">{t("Back to Gateway Devices")}</Button>}
          refresh={{ isFetching: details.isFetching, onRefresh: refresh, error: details.error, failed: details.isRefetchError }}
        />
        {details.isRefetchError ? (
          <Alert severity="warning">{t("Showing the last loaded device information because the refresh failed.")}</Alert>
        ) : null}
        {assignmentConflict ? (
          <Alert
            severity="warning"
            action={(
              <Button onClick={reviewCurrentAssignment}
                disabled={details.isFetching || details.isRefetchError}>
                {t("Review latest assignment")}
              </Button>
            )}
          >
            {t("Another administrator changed this assignment. The latest device information has been refreshed. Review it before making another change.")}
          </Alert>
        ) : null}

        <Box display="grid" gridTemplateColumns="repeat(auto-fit, minmax(170px, 1fr))" gap={1.5}>
          <MetricCard label={t("Connectivity")} value={t(device.healthStatus)} color={alertSeverity} />
          <MetricCard label={t("Registration status")} value={t(device.deviceStatus)} />
          <MetricCard label={t("SMS permission")} value={smsPermission}
            color={device.smsPermissionAvailable === false ? "warning" : "default"} />
          <MetricCard label={t("Application version")} value={device.applicationVersion ?? t("Unknown")} />
          <MetricCard label={t("Pending payment events")} value={String(device.pendingEventCount)}
            color={device.pendingEventCount > 0 ? "warning" : "default"} />
          <MetricCard label={t("Delivery health")} value={deliveryHealth}
            color={device.paymentUploadStalled ? "error" : "default"} />
        </Box>

        <Box component="nav" aria-label={t("Gateway device sections")}>
          <Stack direction="row" flexWrap="wrap" gap={1}>
            {deviceSectionLinks.map((section) => (
              <Button key={section.id} href={`#${section.id}`} size="small" variant="outlined">
                {t(section.label)}
              </Button>
            ))}
          </Stack>
        </Box>

        <Box sx={{
          display: "grid",
          gridTemplateColumns: { xs: "minmax(0, 1fr)", xl: "repeat(2, minmax(0, 1fr))" },
          gap: 2,
          alignItems: "start",
        }}>
        <Card id="gateway-device-overview" variant="outlined" sx={{ gridColumn: "1 / -1", scrollMarginTop: 2 }}>
          <CardContent>
            <Stack spacing={1.5}>
              <Typography variant="h6">{t("Overview")}</Typography>
              <Box sx={{
                display: "grid",
                gridTemplateColumns: { xs: "minmax(0, 1fr)", md: "repeat(2, minmax(0, 1fr))" },
                columnGap: 2,
              }}>
                <InformationRow label={t("Device identifier")} value={device.deviceIdentifier} />
                <InformationRow label={t("Device name")} value={device.displayName} />
                <InformationRow label={t("Payment provider")} value={device.paymentProvider} />
                <InformationRow
                  label={t("Receiving account")}
                  value={currentAccount
                    ? `${currentAccount.accountHolderName} · ${currentAccount.maskedAccountNumber}`
                    : device.receivingBankAccountId == null
                      ? t("No receiving account")
                      : `#${device.receivingBankAccountId} · ${t("Account details unavailable")}`}
                />
                <InformationRow label={t("SIM configuration")} value={device.receivingSubscriptionId == null
                  ? device.singleSimAuthorized ? t("Authorized single-SIM device") : t("SIM assignment unavailable")
                  : t("SIM subscription ID {{subscriptionId}}", { subscriptionId: device.receivingSubscriptionId })} />
                <InformationRow label={t("Credential status")} value={t(device.credentialStatus)} />
                <InformationRow label={t("Enrollment timestamp")} value={formatDeviceDateTime(device.registeredAt)} />
                <InformationRow label={t("Last device heartbeat")} value={device.lastHeartbeatAt
                  ? formatDeviceDateTime(device.lastHeartbeatAt) : t("No heartbeat recorded")} />
                <InformationRow label={t("Last successful payment event delivery")} value={device.lastSuccessfulEventDeliveryAt
                  ? formatDeviceDateTime(device.lastSuccessfulEventDeliveryAt) : t("No successful event delivery recorded")} />
                <InformationRow label={t("Last successful synchronization")} value={t("Not tracked by the gateway")} />
                <InformationRow label={t("Application version")} value={device.applicationVersion ?? t("Unknown")} />
                <InformationRow label={t("Parser version")} value={device.reportedParserVersion ?? t("Unknown")} />
              </Box>
            </Stack>
          </CardContent>
        </Card>

        <Card id="gateway-device-assignment" variant="outlined" sx={{ gridColumn: "1 / -1", scrollMarginTop: 2 }}>
          <CardContent>
            <Stack spacing={2}>
              <Stack direction={{ xs: "column", sm: "row" }} justifyContent="space-between" gap={1}>
                <Box>
                  <Typography variant="h6">{t("Receiving account and SIM assignment")}</Typography>
                  <Typography variant="body2" color="text.secondary">
                    {t("Assignment changes are validated by the backend and recorded in the device audit history.")}
                  </Typography>
                </Box>
                {!editingAssignment && device.deviceStatus !== "REVOKED" ? (
                  <Button variant="outlined" onClick={startAssignmentEdit}>{t("Edit assignment")}</Button>
                ) : null}
              </Stack>
              {currentAccount ? (
                <InformationRow label={t("Current receiving account")}
                  value={`${currentAccount.accountHolderName} · ${currentAccount.maskedAccountNumber}`} />
              ) : (
                <InformationRow label={t("Current receiving account")}
                  value={device.receivingBankAccountId == null ? t("No receiving account") : t("Account details unavailable")} />
              )}
              {editingAssignment ? (
                <Stack spacing={2}>
                  {accounts.isError ? (
                    <Alert severity="error">{getUserFacingErrorMessage(accounts.error) ?? t("Unable to load receiving accounts.")}</Alert>
                  ) : null}
                  {!eligibleAccounts.length && accounts.isSuccess ? (
                    <Alert severity="warning">
                      {t("No active eligible Telebirr receiving accounts are available for reassignment.")}
                    </Alert>
                  ) : null}
                  <FormControl fullWidth required>
                    <FormLabel id="device-assignment-account-label">{t("Company receiving account")}</FormLabel>
                    <Select
                      labelId="device-assignment-account-label"
                      value={accountId}
                      onChange={(event) => setAccountId(event.target.value)}
                      disabled={accounts.isPending || accounts.isError || assignmentConflict}
                      displayEmpty
                    >
                      <MenuItem value="" disabled>{t("Select an eligible receiving account")}</MenuItem>
                      {eligibleAccounts.map((account) => (
                        <MenuItem key={account.id} value={String(account.id)}>
                          {account.accountHolderName} · {account.maskedAccountNumber}
                        </MenuItem>
                      ))}
                    </Select>
                  </FormControl>
                  <FormControl disabled={assignmentConflict}>
                    <FormLabel id="device-assignment-sim-label">{t("Device SIM configuration")}</FormLabel>
                    <RadioGroup
                      aria-labelledby="device-assignment-sim-label"
                      value={singleSimAuthorized ? "single" : "dual"}
                      onChange={(event) => {
                        const single = event.target.value === "single";
                        setSingleSimAuthorized(single);
                        if (single) setSubscriptionIdText("");
                      }}
                    >
                      <FormControlLabel value="single" control={<Radio />} label={t("Single-SIM device")} />
                      <FormControlLabel value="dual" control={<Radio />} label={t("Dual-SIM device")} />
                    </RadioGroup>
                  </FormControl>
                  {!singleSimAuthorized ? (
                    <TextField
                      label={t("Receiving SIM subscription ID")}
                      type="number"
                      value={subscriptionIdText}
                      onChange={(event) => setSubscriptionIdText(event.target.value)}
                      disabled={assignmentConflict}
                      required
                      inputProps={{ min: 0, step: 1 }}
                    />
                  ) : null}
                  <TextField
                    label={t("Reason for assignment change")}
                    value={assignmentReason}
                    onChange={(event) => setAssignmentReason(event.target.value)}
                    disabled={assignmentConflict}
                    required
                    multiline
                    inputProps={{ maxLength: 500 }}
                  />
                  {assignmentDirty ? <Alert severity="warning">{t("You have unsaved changes.")}</Alert> : null}
                  {assignment.error ? (
                    <Alert severity="error">{assignmentConflict
                      ? t("Your assignment was not saved because another administrator changed it.")
                      : getUserFacingErrorMessage(assignment.error) ?? t("Unable to update receiving assignment.")}</Alert>
                  ) : null}
                  <Stack direction="row" spacing={1} justifyContent="flex-end">
                    <Button onClick={cancelAssignmentEdit} disabled={assignment.isPending}>{t("Cancel")}</Button>
                    <Button variant="contained" onClick={() => assignment.mutate()} disabled={!assignmentCanSave}>
                      {assignment.isPending ? t("Saving...") : t("Save assignment")}
                    </Button>
                  </Stack>
                </Stack>
              ) : null}
            </Stack>
          </CardContent>
        </Card>

        <Card id="gateway-device-payment-activity" variant="outlined" sx={{ gridColumn: "1 / -1", scrollMarginTop: 2 }}>
          <CardContent>
            <Stack spacing={2}>
              <Stack direction={{ xs: "column", sm: "row" }} justifyContent="space-between" gap={1}>
                <Box>
                  <Typography variant="h6">{t("Payment activity")}</Typography>
                  <Typography variant="body2" color="text.secondary">
                    {t("Counts are summarized by the backend; full payment history is not loaded here.")}
                  </Typography>
                </Box>
                <Button component={RouterLink}
                  to={`/payment-gateways/payments?deviceIdentifier=${encodeURIComponent(device.deviceIdentifier)}`}>
                  {t("View received payments")}
                </Button>
              </Stack>
              {details.data ? (
                <Box display="grid" gridTemplateColumns="repeat(auto-fit, minmax(170px, 1fr))" gap={1.5}>
                  {activityItems.map(([label, count]) => (
                    <Card key={label} variant="outlined">
                      <CardContent>
                        <Typography variant="body2" color="text.secondary">{t(label)}</Typography>
                        <Typography variant="h5" fontWeight={700}>{count.toLocaleString()}</Typography>
                      </CardContent>
                    </Card>
                  ))}
                </Box>
              ) : null}
            </Stack>
          </CardContent>
        </Card>

        <Card id="gateway-device-alerts" variant="outlined" sx={{ scrollMarginTop: 2 }}>
          <CardContent>
            <Stack spacing={1.5}>
              <Typography variant="h6">{t("Operational alerts")}</Typography>
              {details.data?.alerts.length ? details.data.alerts.map((alert) => (
                <Alert key={alert.id} severity={alert.alertType === "EXTENDED_OFFLINE" ? "error" : "warning"}>
                  <Stack>
                    <Typography>{t(alert.alertType)}</Typography>
                    <Typography variant="caption">
                      {t("First observed")}: {formatDeviceDateTime(alert.firstSeenAt)} · {t("Last observed")}: {formatDeviceDateTime(alert.lastSeenAt)}
                    </Typography>
                  </Stack>
                </Alert>
              )) : <Alert severity="info">{t("No active operational alerts are recorded for this device.")}</Alert>}
              {device.smsPermissionAvailable === false ? (
                <Alert severity="warning">{t("SMS permission is unavailable. The device must grant SMS access before payment messages can be observed.")}</Alert>
              ) : null}
              {device.paymentUploadStalled ? (
                <Alert severity="error">{t("Payment event delivery is stalled while events remain queued.")}</Alert>
              ) : null}
            </Stack>
          </CardContent>
        </Card>

        <Card id="gateway-device-lifecycle" variant="outlined" sx={{ scrollMarginTop: 2 }}>
          <CardContent>
            <Stack spacing={1.5}>
              <Typography variant="h6">{t("Device lifecycle")}</Typography>
              {device.deviceStatus === "ACTIVE" ? (
                <Button color="warning" variant="outlined" sx={{ alignSelf: "flex-start" }}
                  disabled={editingAssignment}
                  onClick={() => {
                    setLifecycleReason("");
                    setLifecycleCustomReason("");
                    setLifecycleAction("suspend");
                  }}>{t("Suspend")}</Button>
              ) : device.deviceStatus === "DISABLED" ? (
                <Button variant="outlined" sx={{ alignSelf: "flex-start" }}
                  disabled={editingAssignment}
                  onClick={() => {
                    setLifecycleReason("");
                    setLifecycleCustomReason("");
                    setLifecycleAction("activate");
                  }}>{t("Activate")}</Button>
              ) : null}
              {device.deviceStatus !== "REVOKED" ? (
                <Button color="error" variant="outlined" sx={{ alignSelf: "flex-start" }}
                  disabled={editingAssignment}
                  onClick={() => {
                    setLifecycleReason("");
                    setLifecycleCustomReason("");
                    setLifecycleAction("revoke");
                  }}>{t("Revoke")}</Button>
              ) : <Alert severity="error">{t("This device has been revoked and cannot be reactivated.")}</Alert>}
              <Typography variant="body2" color="text.secondary">
                {t("Suspension is temporary and can be reversed. Revocation permanently disables the credential and requires a new enrollment.")}
              </Typography>
              {editingAssignment ? (
                <Alert severity="info">{t("Finish or cancel the assignment edit before changing device status.")}</Alert>
              ) : null}
              {lifecycle.error ? (
                <Alert severity="error">{getUserFacingErrorMessage(lifecycle.error) ?? t("Unable to update device status.")}</Alert>
              ) : null}
            </Stack>
          </CardContent>
        </Card>

        <Card id="gateway-device-audit" variant="outlined" sx={{ gridColumn: "1 / -1", scrollMarginTop: 2 }}>
          <CardContent>
            <Stack spacing={1.5}>
              <Typography variant="h6">{t("Audit history")}</Typography>
              {audit.isPending ? (
                <Stack direction="row" spacing={1} alignItems="center" role="status">
                  <CircularProgress size={18} /><Typography>{t("Loading audit history")}</Typography>
                </Stack>
              ) : null}
              {audit.error ? (
                <Alert severity="error" action={<Button onClick={() => void audit.refetch()}>{t("Retry")}</Button>}>
                  {getUserFacingErrorMessage(audit.error) ?? t("Unable to load device audit history.")}
                </Alert>
              ) : null}
              {audit.data ? (
                <Box sx={{ overflowX: "auto" }}>
                  <Table size="small" aria-label={t("Device audit history")}>
                    <TableHead><TableRow>
                      <TableCell>{t("Action")}</TableCell>
                      <TableCell>{t("Actor")}</TableCell>
                      <TableCell>{t("Reason")}</TableCell>
                      <TableCell>{t("Time")}</TableCell>
                    </TableRow></TableHead>
                    <TableBody>
                      {audit.data.map((item) => (
                        <TableRow key={item.id}>
                          <TableCell>{t(item.action)}</TableCell>
                          <TableCell>{item.actorUserId == null ? t("System") : `Admin #${item.actorUserId}`}</TableCell>
                          <TableCell>{item.reason ?? "—"}</TableCell>
                          <TableCell>{formatDeviceDateTime(item.occurredAt)}</TableCell>
                        </TableRow>
                      ))}
                      {audit.data.length === 0 ? (
                        <TableRow><TableCell colSpan={4}>{t("No device audit events recorded.")}</TableCell></TableRow>
                      ) : null}
                    </TableBody>
                  </Table>
                </Box>
              ) : null}
            </Stack>
          </CardContent>
        </Card>
        </Box>
      </Stack>

      <ConfirmDialog
        open={discardOpen}
        title={t("Discard unsaved changes?")}
        description={t("Your changes have not been saved. Discard them?")}
        confirmLabel={t("Discard")}
        cancelLabel={t("Keep editing")}
        destructive
        onCancel={() => setDiscardOpen(false)}
        onConfirm={discardAssignmentChanges}
      />
      <UnsavedChangesGuard when={assignmentDirty} />
      <ConfirmDialog
        open={lifecycleAction !== null}
        title={t(lifecycleAction === "suspend" ? "Suspend device?" : lifecycleAction === "activate" ? "Activate device?" : "Revoke device?")}
        description={t(lifecycleAction === "suspend"
          ? "This temporarily suspends the device. It can be activated again."
          : lifecycleAction === "activate"
            ? "This reactivates the suspended gateway device."
            : "Revocation permanently disables this credential. A new enrollment is required to reconnect.")}
        confirmLabel={t("Confirm")}
        cancelLabel={t("Cancel")}
        destructive={lifecycleAction === "revoke"}
        confirming={lifecycle.isPending}
        disableConfirm={
          !lifecycleReason
          || (lifecycleReason === "Other" && !lifecycleCustomReason.trim())
        }
        error={lifecycle.error ? getUserFacingErrorMessage(lifecycle.error) ?? t("Unable to update device status.") : undefined}
        content={(
          <Stack spacing={2}>
            <TextField
              select
              label={t("Reason for status change")}
              value={lifecycleReason}
              onChange={(event) => {
                setLifecycleReason(event.target.value);
                setLifecycleCustomReason("");
              }}
              required
            >
              <MenuItem value="" disabled>{t("Select a reason")}</MenuItem>
              {(lifecycleAction ? lifecycleReasons[lifecycleAction] : []).map((reason) => (
                <MenuItem key={reason} value={reason}>{t(reason)}</MenuItem>
              ))}
            </TextField>
            {lifecycleReason === "Other" ? (
              <TextField
                label={t("Other reason (required)")}
                value={lifecycleCustomReason}
                onChange={(event) => setLifecycleCustomReason(event.target.value)}
                required
                multiline
                inputProps={{ maxLength: 493 }}
              />
            ) : null}
          </Stack>
        )}
        onCancel={() => {
          setLifecycleAction(null);
          setLifecycleReason("");
          setLifecycleCustomReason("");
        }}
        onConfirm={() => {
          if (lifecycleAction) lifecycle.mutate(lifecycleAction);
        }}
      />
    </AdminTablePage>
  );
}
