import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  FormControlLabel,
  MenuItem,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useMemo, useState } from "react";
import { Link as RouterLink, useNavigate, useParams } from "react-router-dom";
import { useTranslation } from "react-i18next";
import {
  createReceivingAccount,
  managedReceivingAccount,
  managedReceivingAccounts,
  paymentGatewayDevices,
  paymentGatewayEvents,
  paymentGatewayProviders,
  updateReceivingAccount,
} from "../../api/admin";
import type { ReceivingAccountCreateRequest, ReceivingAccountManagementResponse } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { hasPermission, useSession } from "../../api/session";
import { AdminPageHeader } from "../../components/AdminPageHeader";

const accountsPath = "/payment-gateways/receiving-accounts";
const accountTypeOptions = ["Merchant", "Business", "Personal"] as const;
const otherAuditReason = "OTHER";
const createAuditReasonOptions = [
  "Initial account setup",
  "Add backup receiving account",
  "Replace existing receiving account",
  "Compliance or security requirement",
] as const;
const updateAuditReasonOptions = [
  "Routine account maintenance",
  "Operational change",
  "Correct account information",
  "Compliance or security requirement",
] as const;

function formatDate(value: string | null, unavailable: string): string {
  if (!value) return unavailable;
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? value : date.toLocaleString();
}

function AccountStatus({ account }: { account: ReceivingAccountManagementResponse }) {
  const { t } = useTranslation();
  const status = !account.active ? t("Inactive") : account.playerDepositsEnabled
    ? t("Available to players") : t("Not available to players");
  return <Chip size="small" color={account.active && account.playerDepositsEnabled ? "success" : "default"} label={status} />;
}

function AccountSummary({ account }: { account: ReceivingAccountManagementResponse }) {
  const { t } = useTranslation();
  const metrics = [
    [t("Assigned gateway devices"), account.assignedDeviceCount],
    [t("Payment events"), account.paymentEventCount],
    [t("Unmatched events"), account.unmatchedPaymentEventCount],
    [t("Related deposit claims"), account.depositClaimCount],
  ] as const;
  return (
    <Box sx={{ display: "grid", gridTemplateColumns: { xs: "repeat(2, minmax(0, 1fr))", lg: "repeat(4, minmax(0, 1fr))" }, gap: 1.5 }}>
      {metrics.map(([label, value]) => (
        <Card variant="outlined" key={label}>
          <CardContent>
            <Typography variant="body2" color="text.secondary">{label}</Typography>
            <Typography variant="h5">{value}</Typography>
          </CardContent>
        </Card>
      ))}
    </Box>
  );
}

export function ReceivingAccountsPage() {
  const { t } = useTranslation();
  const session = useSession();
  const canManageAccounts = hasPermission(session?.user, "GATEWAY_RECEIVING_ACCOUNT_MANAGE");
  const accounts = useQuery({ queryKey: ["managed-receiving-accounts"], queryFn: managedReceivingAccounts });

  return (
    <Stack spacing={2}>
      <AdminPageHeader
        title={t("Receiving Accounts")}
        description={t("Manage provider accounts used for player deposits and authorized gateway devices. Account identifiers are encrypted and shown masked.")}
        actions={canManageAccounts
          ? <Button component={RouterLink} to={`${accountsPath}/new`} variant="contained">{t("Add receiving account")}</Button>
          : undefined}
        refresh={{ isFetching: accounts.isFetching, onRefresh: () => accounts.refetch(), error: accounts.error, failed: accounts.isError }}
      />
      {accounts.isPending ? <Stack direction="row" spacing={1} alignItems="center" role="status">
        <CircularProgress size={18} /><Typography>{t("Loading receiving accounts...")}</Typography>
      </Stack> : null}
      {accounts.isError ? <Alert severity="error">{getUserFacingErrorMessage(accounts.error) ?? t("Unable to load receiving accounts.")}</Alert> : null}
      {accounts.data?.length === 0 ? <Alert severity="info">{t("No receiving accounts are configured.")}</Alert> : null}
      {accounts.data?.length ? (
        <Card variant="outlined">
          <Table aria-label={t("Receiving accounts")}>
            <TableHead>
              <TableRow>
                <TableCell>{t("Provider / account")}</TableCell>
                <TableCell>{t("Status")}</TableCell>
                <TableCell>{t("Gateway assignment")}</TableCell>
                <TableCell align="right">{t("Devices")}</TableCell>
                <TableCell align="right">{t("Payments / unmatched")}</TableCell>
                <TableCell>{t("Last payment event")}</TableCell>
                <TableCell align="right">{t("Details")}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {accounts.data.map((account) => (
                <TableRow key={account.id} hover>
                  <TableCell>
                    <Stack>
                      <Typography fontWeight={600}>{account.providerName}</Typography>
                      <Typography variant="body2">{account.accountHolderName} · {account.maskedAccountNumber} · {account.currency}</Typography>
                    </Stack>
                  </TableCell>
                  <TableCell><AccountStatus account={account} /></TableCell>
                  <TableCell>{account.gatewayAssignmentEnabled ? t("Enabled") : t("Disabled")}</TableCell>
                  <TableCell align="right">{account.assignedDeviceCount}</TableCell>
                  <TableCell align="right">{account.paymentEventCount} / {account.unmatchedPaymentEventCount}</TableCell>
                  <TableCell>{formatDate(account.lastPaymentEventAt, t("No activity"))}</TableCell>
                  <TableCell align="right">
                    <Button component={RouterLink} to={`${accountsPath}/${account.id}`}>{t("View details")}</Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Card>
      ) : null}
    </Stack>
  );
}

export function ReceivingAccountCreatePage() {
  const { t } = useTranslation();
  const session = useSession();
  const canActivateAccount = hasPermission(session?.user, "GATEWAY_RECEIVING_ACCOUNT_ACTIVATE");
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const providers = useQuery({ queryKey: ["payment-gateway-providers"], queryFn: paymentGatewayProviders });
  const operationalProviders = (providers.data ?? []).filter((provider) =>
    provider.integrationStatus === "READY" && provider.depositsAvailable,
  );
  const [providerCode, setProviderCode] = useState("");
  const selectedProvider = operationalProviders.find((provider) => provider.providerCode === providerCode);
  const [accountTypeOption, setAccountTypeOption] = useState("");
  const [customAccountType, setCustomAccountType] = useState("");
  const accountType = accountTypeOption === "OTHER" ? customAccountType : accountTypeOption;
  const [accountHolderName, setAccountHolderName] = useState("");
  const [accountIdentifier, setAccountIdentifier] = useState("");
  const [currency, setCurrency] = useState("");
  const [internalDescription, setInternalDescription] = useState("");
  const [playerDepositsEnabled, setPlayerDepositsEnabled] = useState(canActivateAccount);
  const [gatewayAssignmentEnabled, setGatewayAssignmentEnabled] = useState(false);
  const [reasonOption, setReasonOption] = useState("");
  const [customReason, setCustomReason] = useState("");
  const reason = reasonOption === otherAuditReason ? customReason : reasonOption;
  const normalizedIdentifier = accountIdentifier.trim().replace(/[ -]/g, "");
  const accountIdentifierIsValid = providerCode === "TELEBIRR"
    ? /^\+?\d{9,15}$/.test(normalizedIdentifier)
    : /^[A-Za-z0-9+()./]{4,120}$/.test(normalizedIdentifier);
  const accountTypeIsValid = accountTypeOption !== "OTHER"
    || /^[A-Za-z0-9_-]{1,32}$/.test(customAccountType.trim());
  const reasonIsValid = reason.trim().length >= 3;
  const create = useMutation({
    mutationFn: createReceivingAccount,
    onSuccess: async (account) => {
      await queryClient.invalidateQueries({ queryKey: ["managed-receiving-accounts"] });
      navigate(`${accountsPath}/${account.id}`);
    },
  });

  const handleProviderChange = (value: string) => {
    setProviderCode(value);
    const provider = operationalProviders.find((entry) => entry.providerCode === value);
    setCurrency(provider?.supportedCurrencies[0] ?? "");
    setGatewayAssignmentEnabled(canActivateAccount && Boolean(provider?.gatewayEnrollmentSupported));
  };

  const submit = () => {
    if (!selectedProvider || !accountHolderName.trim() || accountHolderName.trim().length > 120
      || !accountIdentifierIsValid || !accountTypeIsValid || !currency || !reasonIsValid) return;
    const request: ReceivingAccountCreateRequest = {
      paymentProviderCode: providerCode,
      ...(accountType.trim() ? { accountType: accountType.trim() } : {}),
      accountHolderName: accountHolderName.trim(),
      accountIdentifier: accountIdentifier.trim(),
      currency,
      ...(internalDescription.trim() ? { internalDescription: internalDescription.trim() } : {}),
      active: canActivateAccount,
      playerDepositsEnabled: canActivateAccount && playerDepositsEnabled,
      gatewayAssignmentEnabled: canActivateAccount && gatewayAssignmentEnabled,
      reason: reason.trim(),
    };
    create.mutate(request);
  };

  return (
    <Stack spacing={2}>
      <AdminPageHeader
        title={t("Add Receiving Account")}
        description={t("Register an account only for a provider with a verified, operational deposit integration.")}
        actions={<Button component={RouterLink} to={accountsPath} variant="outlined">{t("Back to receiving accounts")}</Button>}
      />
      {providers.isError ? <Alert severity="error">{getUserFacingErrorMessage(providers.error) ?? t("Unable to load payment providers.")}</Alert> : null}
      {!canActivateAccount ? <Alert severity="info">
        {t("This account will be created inactive. A separately authorized staff member must enable deposits or gateway assignment.")}
      </Alert> : null}
      {providers.data && operationalProviders.length === 0 ? <Alert severity="warning">
        {t("No provider currently has an operational deposit integration. Accounts for unverified providers cannot be created or enabled.")}
      </Alert> : null}
      {create.isError ? <Alert severity="error">{getUserFacingErrorMessage(create.error) ?? t("Unable to create receiving account.")}</Alert> : null}
      <Card variant="outlined">
        <CardContent>
          <Stack spacing={2} maxWidth={720}>
            <TextField select required label={t("Payment provider")} value={providerCode}
              onChange={(event) => handleProviderChange(event.target.value)} disabled={providers.isPending}>
              {operationalProviders.map((provider) => <MenuItem key={provider.providerCode} value={provider.providerCode}>
                {provider.displayName} · {provider.providerCode}
              </MenuItem>)}
            </TextField>
            {selectedProvider ? <Alert severity="info">
              {t("Enabled capabilities")}: {selectedProvider.supportedCurrencies.join(", ")}
            </Alert> : null}
            <TextField select label={t("Account type")} value={accountTypeOption}
              onChange={(event) => {
                setAccountTypeOption(event.target.value);
                if (event.target.value !== "OTHER") setCustomAccountType("");
              }}>
              <MenuItem value="">{t("Select an account type (optional)")}</MenuItem>
              {accountTypeOptions.map((option) => <MenuItem key={option} value={option}>{t(option)}</MenuItem>)}
              <MenuItem value="OTHER">{t("Other (enter manually)")}</MenuItem>
            </TextField>
            {accountTypeOption === "OTHER" ? <TextField required label={t("Custom account type")}
              value={customAccountType} onChange={(event) => setCustomAccountType(event.target.value)}
              inputProps={{ maxLength: 32, pattern: "[A-Za-z0-9_-]+" }}
              error={!accountTypeIsValid}
              helperText={!accountTypeIsValid
                ? t("Use up to 32 letters, numbers, underscores or hyphens.")
                : undefined} /> : null}
            <TextField required label={t("Account holder name")} value={accountHolderName}
              onChange={(event) => setAccountHolderName(event.target.value)} inputProps={{ maxLength: 120 }} />
            <TextField required label={t("Account identifier")} value={accountIdentifier}
              onChange={(event) => setAccountIdentifier(event.target.value)} inputProps={{ maxLength: 120 }}
              error={Boolean(accountIdentifier) && !accountIdentifierIsValid}
              helperText={!accountIdentifierIsValid && accountIdentifier
                ? t("Enter a valid provider account identifier.")
                : t("Encrypted at rest; only a masked value is returned to the interface.")} />
            <TextField select required label={t("Currency")} value={currency}
              onChange={(event) => setCurrency(event.target.value)} disabled={!selectedProvider}>
              {(selectedProvider?.supportedCurrencies ?? []).map((value) => <MenuItem key={value} value={value}>{value}</MenuItem>)}
            </TextField>
            <TextField label={t("Internal description")} value={internalDescription}
              onChange={(event) => setInternalDescription(event.target.value)} multiline minRows={2} inputProps={{ maxLength: 500 }} />
            <FormControlLabel control={<Switch checked={playerDepositsEnabled}
              onChange={(event) => setPlayerDepositsEnabled(event.target.checked)}
              disabled={!canActivateAccount} />} label={t("Enable player deposits")} />
            <FormControlLabel control={<Switch checked={gatewayAssignmentEnabled}
              onChange={(event) => setGatewayAssignmentEnabled(event.target.checked)}
              disabled={!canActivateAccount || !selectedProvider?.gatewayEnrollmentSupported} />} label={t("Allow gateway assignment")} />
            <TextField select required label={t("Audit reason")} value={reasonOption}
              onChange={(event) => {
                setReasonOption(event.target.value);
                if (event.target.value !== otherAuditReason) setCustomReason("");
              }}>
              <MenuItem value="">{t("Select an audit reason")}</MenuItem>
              {createAuditReasonOptions.map((option) => <MenuItem key={option} value={option}>{t(option)}</MenuItem>)}
              <MenuItem value={otherAuditReason}>{t("Other (enter manually)")}</MenuItem>
            </TextField>
            {reasonOption === otherAuditReason ? <TextField required label={t("Custom audit reason")} value={customReason}
              onChange={(event) => setCustomReason(event.target.value)} multiline minRows={2}
              inputProps={{ maxLength: 500 }} error={!reasonIsValid}
              helperText={!reasonIsValid ? t("Please enter at least 3 characters.") : undefined} /> : null}
            <Stack direction="row" spacing={1}>
              <Button variant="contained" onClick={submit} disabled={!selectedProvider || !accountHolderName.trim()
                || accountHolderName.trim().length > 120 || !accountIdentifierIsValid || !accountTypeIsValid
                || !currency || !reasonIsValid || create.isPending}>
                {create.isPending ? t("Creating...") : t("Create receiving account")}
              </Button>
              <Button component={RouterLink} to={accountsPath}>{t("Cancel")}</Button>
            </Stack>
          </Stack>
        </CardContent>
      </Card>
    </Stack>
  );
}

export function ReceivingAccountDetailsPage() {
  const { t } = useTranslation();
  const session = useSession();
  const canManageAccount = hasPermission(session?.user, "GATEWAY_RECEIVING_ACCOUNT_MANAGE");
  const canActivateAccount = hasPermission(session?.user, "GATEWAY_RECEIVING_ACCOUNT_ACTIVATE");
  const { accountId: accountIdParam } = useParams();
  const accountId = Number(accountIdParam);
  const queryClient = useQueryClient();
  const account = useQuery({
    queryKey: ["managed-receiving-account", accountId],
    queryFn: () => managedReceivingAccount(accountId),
    enabled: Number.isInteger(accountId) && accountId > 0,
  });
  const devices = useQuery({ queryKey: ["payment-gateway-devices"], queryFn: paymentGatewayDevices });
  const events = useQuery({
    queryKey: ["receiving-account-payment-events", accountId],
    queryFn: () => paymentGatewayEvents({ receivingAccountId: accountId, page: 0, size: 25, sort: "receivedAt", direction: "desc" }),
    enabled: Number.isInteger(accountId) && accountId > 0,
  });
  const [internalDescription, setInternalDescription] = useState<string | null>(null);
  const [active, setActive] = useState<boolean | null>(null);
  const [playerDepositsEnabled, setPlayerDepositsEnabled] = useState<boolean | null>(null);
  const [gatewayAssignmentEnabled, setGatewayAssignmentEnabled] = useState<boolean | null>(null);
  const [reasonOption, setReasonOption] = useState("");
  const [customReason, setCustomReason] = useState("");
  const reason = reasonOption === otherAuditReason ? customReason : reasonOption;
  const update = useMutation({
    mutationFn: () => {
      if (!account.data) throw new Error("Receiving account has not loaded.");
      return updateReceivingAccount(accountId, {
        expectedConfigurationVersion: account.data.configurationVersion,
        internalDescription: internalDescription ?? account.data.internalDescription ?? "",
        active: active ?? account.data.active,
        playerDepositsEnabled: playerDepositsEnabled ?? account.data.playerDepositsEnabled,
        gatewayAssignmentEnabled: gatewayAssignmentEnabled ?? account.data.gatewayAssignmentEnabled,
        reason: reason.trim(),
      });
    },
    onSuccess: async (updatedAccount) => {
      setInternalDescription(updatedAccount.internalDescription);
      setActive(updatedAccount.active);
      setPlayerDepositsEnabled(updatedAccount.playerDepositsEnabled);
      setGatewayAssignmentEnabled(updatedAccount.gatewayAssignmentEnabled);
      setReasonOption("");
      setCustomReason("");
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["managed-receiving-accounts"] }),
        queryClient.invalidateQueries({ queryKey: ["managed-receiving-account", accountId] }),
      ]);
    },
  });
  const assignedDevices = useMemo(() => (devices.data ?? []).filter((device) =>
    device.receivingBankAccountId === accountId && device.deviceStatus !== "REVOKED",
  ), [devices.data, accountId]);

  if (!Number.isInteger(accountId) || accountId < 1) {
    return <Alert severity="error">{t("Invalid receiving account identifier.")}</Alert>;
  }
  if (account.isPending) return <Stack direction="row" spacing={1} alignItems="center" role="status">
    <CircularProgress size={18} /><Typography>{t("Loading receiving account...")}</Typography>
  </Stack>;
  if (account.isError) return <Stack spacing={2}>
    <AdminPageHeader title={t("Receiving Account Details")} />
    <Alert severity="error">{getUserFacingErrorMessage(account.error) ?? t("Unable to load receiving account.")}</Alert>
    <Button component={RouterLink} to={accountsPath} variant="outlined">{t("Back to receiving accounts")}</Button>
  </Stack>;

  const current = account.data;
  const dirty = internalDescription !== null || active !== null || playerDepositsEnabled !== null || gatewayAssignmentEnabled !== null;
  const reasonIsValid = reason.trim().length >= 3;
  const save = () => {
    if (!reasonIsValid) return;
    update.mutate();
  };

  return (
    <Stack spacing={2}>
      <AdminPageHeader
        title={t("Receiving Account Details")}
        description={`${current.providerName} · ${current.accountHolderName} · ${current.maskedAccountNumber}`}
        actions={<Button component={RouterLink} to={accountsPath} variant="outlined">{t("Back to receiving accounts")}</Button>}
      />
      <Stack direction="row" gap={1} flexWrap="wrap">
        <Chip label={current.paymentProviderCode ?? t("Unknown provider")} />
        <Chip label={t(current.integrationStatus)} color={current.providerDepositsAvailable ? "success" : "warning"} />
        <AccountStatus account={current} />
        <Chip label={current.currency} />
        <Chip label={`${t("Configuration version")}: ${current.configurationVersion}`} />
      </Stack>
      {current.integrationStatus !== "READY" || !current.providerDepositsAvailable
        ? <Alert severity="warning">{t("This account's provider is not operational for player deposits; this account cannot be used to accept new deposits.")}</Alert>
        : null}
      <AccountSummary account={current} />
      <Card variant="outlined">
        <CardContent>
          <Stack spacing={1.5}>
            <Typography variant="h6">{t("Account configuration")}</Typography>
            <TextField label={t("Internal description")} value={internalDescription ?? current.internalDescription ?? ""}
              onChange={(event) => setInternalDescription(event.target.value)} multiline minRows={2}
              disabled={!canManageAccount} inputProps={{ maxLength: 500 }} />
            <FormControlLabel control={<Switch checked={active ?? current.active}
              onChange={(event) => {
                setActive(event.target.checked);
                if (!event.target.checked) {
                  setPlayerDepositsEnabled(false);
                  setGatewayAssignmentEnabled(false);
                }
              }} disabled={!canManageAccount || (!canActivateAccount && !(active ?? current.active))} />}
              label={t("Account active")} />
            <FormControlLabel control={<Switch checked={playerDepositsEnabled ?? current.playerDepositsEnabled}
              onChange={(event) => setPlayerDepositsEnabled(event.target.checked)}
              disabled={!canManageAccount || (!canActivateAccount && !(playerDepositsEnabled ?? current.playerDepositsEnabled))} />}
              label={t("Enable player deposits")} />
            <FormControlLabel control={<Switch checked={gatewayAssignmentEnabled ?? current.gatewayAssignmentEnabled}
              onChange={(event) => setGatewayAssignmentEnabled(event.target.checked)
              } disabled={!canManageAccount || !current.providerGatewayEnrollmentSupported
                || (!canActivateAccount && !(gatewayAssignmentEnabled ?? current.gatewayAssignmentEnabled))} />}
              label={t("Allow gateway assignment")} />
            <TextField select required label={t("Audit reason")} value={reasonOption}
              onChange={(event) => {
                setReasonOption(event.target.value);
                if (event.target.value !== otherAuditReason) setCustomReason("");
              }}>
              <MenuItem value="">{t("Select an audit reason")}</MenuItem>
              {updateAuditReasonOptions.map((option) => <MenuItem key={option} value={option}>{t(option)}</MenuItem>)}
              <MenuItem value={otherAuditReason}>{t("Other (enter manually)")}</MenuItem>
            </TextField>
            {reasonOption === otherAuditReason ? <TextField required label={t("Custom audit reason")} value={customReason}
              onChange={(event) => setCustomReason(event.target.value)} multiline minRows={2}
              inputProps={{ maxLength: 500 }} error={!reasonIsValid}
              helperText={!reasonIsValid ? t("Please enter at least 3 characters.") : undefined} /> : null}
            {update.isError ? <Alert severity="error">{getUserFacingErrorMessage(update.error) ?? t("Unable to update receiving account.")}</Alert> : null}
            <Button variant="contained" onClick={save}
              disabled={!canManageAccount || !dirty || !reasonIsValid || update.isPending} sx={{ alignSelf: "flex-start" }}>
              {update.isPending ? t("Saving...") : t("Save changes")}
            </Button>
          </Stack>
        </CardContent>
      </Card>
      <Card variant="outlined">
        <CardContent>
          <Stack spacing={1.5}>
            <Typography variant="h6">{t("Assigned gateway devices")}</Typography>
            {devices.isError ? <Alert severity="error">{getUserFacingErrorMessage(devices.error) ?? t("Unable to load gateway devices.")}</Alert> : null}
            {devices.isPending ? <CircularProgress size={18} /> : assignedDevices.length === 0
              ? <Typography color="text.secondary">{t("No gateway devices are assigned to this account.")}</Typography>
              : <Table size="small" aria-label={t("Assigned gateway devices")}>
                <TableHead><TableRow>
                  <TableCell>{t("Device")}</TableCell><TableCell>{t("Status")}</TableCell>
                  <TableCell>{t("Last heartbeat")}</TableCell><TableCell align="right">{t("Details")}</TableCell>
                </TableRow></TableHead>
                <TableBody>{assignedDevices.map((device) => <TableRow key={device.deviceIdentifier}>
                  <TableCell>{device.displayName || device.deviceIdentifier}</TableCell>
                  <TableCell>{t(device.deviceStatus)}</TableCell>
                  <TableCell>{formatDate(device.lastHeartbeatAt, t("Never"))}</TableCell>
                  <TableCell align="right"><Button component={RouterLink}
                    to={`/payment-gateways/devices/${encodeURIComponent(device.deviceIdentifier)}`}>{t("View device")}</Button></TableCell>
                </TableRow>)}</TableBody>
              </Table>}
          </Stack>
        </CardContent>
      </Card>
      <Card variant="outlined">
        <CardContent>
          <Stack spacing={1.5}>
            <Typography variant="h6">{t("Payment activity and reconciliation")}</Typography>
            <Typography color="text.secondary">
              {t("Payment event totals include all account events. Unmatched events and related deposit claims are shown above.")}
              {" "}{t("Last event")}: {formatDate(current.lastPaymentEventAt, t("No activity"))}
            </Typography>
            {events.isError ? <Alert severity="error">{getUserFacingErrorMessage(events.error) ?? t("Unable to load payment activity.")}</Alert> : null}
            {events.isPending ? <CircularProgress size={18} /> : events.data?.content.length === 0
              ? <Typography color="text.secondary">{t("No payment activity is recorded for this account.")}</Typography>
              : <Table size="small" aria-label={t("Recent payment activity")}>
                <TableHead><TableRow>
                  <TableCell>{t("Received")}</TableCell><TableCell>{t("Reference")}</TableCell>
                  <TableCell>{t("Amount")}</TableCell><TableCell>{t("Device")}</TableCell>
                  <TableCell>{t("Matching")}</TableCell><TableCell>{t("Verification")}</TableCell>
                </TableRow></TableHead>
                <TableBody>{events.data?.content.map((event) => <TableRow key={event.id}>
                  <TableCell>{formatDate(event.receivedAt, t("Unknown"))}</TableCell>
                  <TableCell>{event.transactionReference ?? t("Not available")}</TableCell>
                  <TableCell>{event.amount ?? "—"} {event.currency ?? ""}</TableCell>
                  <TableCell>{event.deviceIdentifier}</TableCell>
                  <TableCell>{t(event.matchingStatus)}</TableCell>
                  <TableCell>{t(event.verificationStatus)}</TableCell>
                </TableRow>)}</TableBody>
              </Table>}
            {events.data && events.data.totalElements > events.data.content.length
              ? <Button component={RouterLink} to={`/payment-gateways/payments?receivingAccountId=${accountId}`} sx={{ alignSelf: "flex-start" }}>{t("View all payment events")}</Button>
              : null}
          </Stack>
        </CardContent>
      </Card>
      <Card variant="outlined">
        <CardContent>
          <Stack spacing={1.5}>
            <Typography variant="h6">{t("Audit history")}</Typography>
            {current.auditHistory.length === 0 ? <Typography color="text.secondary">{t("No account changes have been recorded.")}</Typography>
              : <Table size="small" aria-label={t("Receiving account audit history")}>
                <TableHead><TableRow>
                  <TableCell>{t("Date")}</TableCell><TableCell>{t("Action")}</TableCell>
                  <TableCell>{t("Changed by")}</TableCell><TableCell>{t("Reason")}</TableCell>
                </TableRow></TableHead>
                <TableBody>{current.auditHistory.map((entry) => <TableRow key={entry.id}>
                  <TableCell>{formatDate(entry.createdAt, t("Unknown"))}</TableCell>
                  <TableCell>{t(entry.action)}</TableCell><TableCell>{entry.actorDisplayName ?? t("Unknown")}</TableCell>
                  <TableCell>{entry.reason ?? "—"}</TableCell>
                </TableRow>)}</TableBody>
              </Table>}
          </Stack>
        </CardContent>
      </Card>
    </Stack>
  );
}
