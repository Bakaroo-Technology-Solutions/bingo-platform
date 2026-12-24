import { useCallback, useEffect, useRef, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  FormControl,
  FormControlLabel,
  FormLabel,
  MenuItem,
  Radio,
  RadioGroup,
  Select,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink, useNavigate } from "react-router-dom";
import { useTranslation } from "react-i18next";
import {
  createPaymentGatewayInvitation,
  depositReceivingAccounts,
  paymentGatewayProviders,
  recoverPaymentGatewayInvitation,
  replacePaymentGatewayInvitation,
} from "../../api/admin";
import type {
  PaymentGatewayProviderCatalogEntry,
  PaymentGatewayInvitationRecoveryResponse,
  PaymentGatewayInvitationResponse,
} from "../../api/admin";
import { ApiError, getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { formatDeviceDateTime } from "../../utils/ethiopianDateTime";

const INVITATION_RECOVERY_STORAGE_KEY = "bingo-admin:gateway-invitation-request-key";

function readInvitationRecoveryKey() {
  try {
    return { key: window.sessionStorage.getItem(INVITATION_RECOVERY_STORAGE_KEY), available: true };
  } catch {
    return { key: null, available: false };
  }
}

function invitationResultIsAmbiguous(error: unknown) {
  if (!(error instanceof ApiError)) return true;
  return error.outcomeUnknown || error.status === 0 || error.status === 408 || error.status >= 500;
}

function isEligibleReceivingAccount(account: {
  active: boolean;
  playerDepositsEnabled: boolean;
  gatewayAssignmentEnabled?: boolean;
  paymentProviderCode?: string | null;
  currency: string;
}, providerCode: string) {
  return account.active
    && account.playerDepositsEnabled
    && account.gatewayAssignmentEnabled === true
    && account.paymentProviderCode?.toUpperCase() === providerCode
    && account.currency.toUpperCase() === "ETB";
}

function formatRemainingValidity(seconds: number) {
  const minutes = Math.floor(seconds / 60);
  const remainingSeconds = seconds % 60;
  return `${minutes}:${String(remainingSeconds).padStart(2, "0")}`;
}

export function GatewayDeviceRegistrationPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [deviceName, setDeviceName] = useState("");
  const [providerCode, setProviderCode] = useState("TELEBIRR");
  const [accountId, setAccountId] = useState("");
  const [simConfiguration, setSimConfiguration] = useState<"single" | "dual">("single");
  const [subscriptionIdText, setSubscriptionIdText] = useState("");
  const [invitation, setInvitation] = useState<PaymentGatewayInvitationResponse | null>(null);
  const [remainingSeconds, setRemainingSeconds] = useState(0);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [generationOutcomeUnknown, setGenerationOutcomeUnknown] = useState(false);
  const [initialRecovery] = useState(readInvitationRecoveryKey);
  const [recoveryKey, setRecoveryKey] = useState<string | null>(initialRecovery.key);
  const [recoveryStorageAvailable, setRecoveryStorageAvailable] = useState(initialRecovery.available);
  const [recovery, setRecovery] = useState<PaymentGatewayInvitationRecoveryResponse | null>(null);
  const [isCheckingRecovery, setIsCheckingRecovery] = useState(false);
  const [generationError, setGenerationError] = useState<unknown>(null);
  const [copyError, setCopyError] = useState(false);
  const submitting = useRef(false);
  const initialRecoveryKey = useRef(initialRecovery.key);
  const accounts = useQuery({
    queryKey: ["deposit-receiving-accounts"],
    queryFn: depositReceivingAccounts,
    refetchOnWindowFocus: true,
  });
  const providers = useQuery({
    queryKey: ["payment-gateway-providers"],
    queryFn: paymentGatewayProviders,
    refetchOnWindowFocus: true,
  });
  const availableProviders = (providers.data ?? []).filter((provider) =>
    provider.gatewayEnrollmentSupported && provider.selectableForGatewayEnrollment);
  const selectedProvider = availableProviders.find((provider) => provider.providerCode === providerCode);
  const eligibleAccounts = selectedProvider
    ? (accounts.data ?? []).filter((account) => isEligibleReceivingAccount(account, selectedProvider.providerCode))
    : [];
  const selectedAccount = eligibleAccounts.find((account) => String(account.id) === accountId);
  const refetchAccounts = accounts.refetch;
  const subscriptionId = subscriptionIdText.trim() ? Number(subscriptionIdText) : null;
  const validSubscriptionId = simConfiguration === "single"
    || (subscriptionId !== null && Number.isSafeInteger(subscriptionId) && subscriptionId >= 0);
  const canSubmit = Boolean(
    deviceName.trim()
    && selectedProvider
    && selectedAccount
    && validSubscriptionId
    && !accounts.isPending
    && !accounts.isError
    && !providers.isPending
    && !providers.isError
    && !isSubmitting
    && (!generationOutcomeUnknown || recovery?.status === "NOT_FOUND")
    && !invitation,
  );

  const storeRecoveryKey = useCallback((key: string) => {
    try {
      window.sessionStorage.setItem(INVITATION_RECOVERY_STORAGE_KEY, key);
      setRecoveryStorageAvailable(true);
      return true;
    } catch {
      setRecoveryStorageAvailable(false);
      return false;
    }
  }, []);
  const clearStoredRecoveryKey = useCallback(() => {
    try {
      window.sessionStorage.removeItem(INVITATION_RECOVERY_STORAGE_KEY);
      setRecoveryStorageAvailable(true);
    } catch {
      setRecoveryStorageAvailable(false);
    }
    setRecoveryKey(null);
  }, []);
  const checkInvitationRecovery = useCallback(async (key: string) => {
    setIsCheckingRecovery(true);
    try {
      const result = await recoverPaymentGatewayInvitation(key);
      setRecovery(result);
      setGenerationError(null);
      if (result.status === "EXPIRED") {
        clearStoredRecoveryKey();
        setGenerationOutcomeUnknown(false);
      } else {
        setGenerationOutcomeUnknown(result.status !== "NOT_FOUND");
      }
    } catch (error) {
      setGenerationError(error);
      setGenerationOutcomeUnknown(true);
    } finally {
      setIsCheckingRecovery(false);
    }
  }, [clearStoredRecoveryKey]);

  useEffect(() => {
    const key = initialRecoveryKey.current;
    if (!key) return;
    setGenerationOutcomeUnknown(true);
    void checkInvitationRecovery(key);
  }, [checkInvitationRecovery]);

  useEffect(() => {
    const refreshOnReturn = () => {
      if (document.visibilityState === "visible") void refetchAccounts();
    };
    document.addEventListener("visibilitychange", refreshOnReturn);
    return () => document.removeEventListener("visibilitychange", refreshOnReturn);
  }, [refetchAccounts]);

  const invitationExpiry = invitation?.expiresAt;
  useEffect(() => {
    if (!invitationExpiry) return undefined;
    const expiresAt = Date.parse(invitationExpiry);
    const updateRemaining = () => {
      const next = Number.isFinite(expiresAt)
        ? Math.max(0, Math.ceil((expiresAt - Date.now()) / 1000))
        : 0;
      setRemainingSeconds(next);
      if (next === 0) {
        setInvitation((current) => current?.enrollmentToken
          ? { ...current, enrollmentToken: "" }
          : current);
      }
    };
    updateRemaining();
    const intervalId = window.setInterval(updateRemaining, 1000);
    return () => window.clearInterval(intervalId);
  }, [invitationExpiry]);

  const handleGenerateInvitation = async () => {
    if (!canSubmit || !selectedProvider || !selectedAccount || submitting.current) return;
    const idempotencyKey = recoveryKey ?? crypto.randomUUID();
    if (!recoveryKey && !storeRecoveryKey(idempotencyKey)) {
      setGenerationError(new Error("The browser could not save the invitation recovery reference. Enable session storage and try again."));
      return;
    }
    setRecoveryKey(idempotencyKey);
    submitting.current = true;
    setIsSubmitting(true);
    setGenerationError(null);
    try {
      const response = await createPaymentGatewayInvitation(
        deviceName.trim(),
        selectedAccount.id,
        simConfiguration === "dual" ? subscriptionId : null,
        simConfiguration === "single",
        idempotencyKey,
        selectedProvider.providerCode,
      );
      clearStoredRecoveryKey();
      setRecovery(null);
      setGenerationOutcomeUnknown(false);
      setInvitation(response);
    } catch (error) {
      setGenerationError(error);
      if (error instanceof ApiError && error.code === "GATEWAY_INVITATION_ALREADY_CREATED"
        || invitationResultIsAmbiguous(error)) {
        setGenerationOutcomeUnknown(true);
        await checkInvitationRecovery(idempotencyKey);
      } else {
        clearStoredRecoveryKey();
        setRecovery(null);
        setGenerationOutcomeUnknown(false);
      }
    } finally {
      submitting.current = false;
      setIsSubmitting(false);
    }
  };

  const handleReplaceInvitation = async () => {
    if (!recovery?.invitationIdentifier || recovery.status !== "PENDING" || submitting.current) return;
    const previousKey = recoveryKey;
    const replacementKey = crypto.randomUUID();
    if (!storeRecoveryKey(replacementKey)) {
      setGenerationError(new Error("The browser could not save the invitation recovery reference. Enable session storage and try again."));
      return;
    }
    setRecoveryKey(replacementKey);
    setRecovery(null);
    submitting.current = true;
    setIsSubmitting(true);
    setGenerationError(null);
    try {
      const response = await replacePaymentGatewayInvitation(recovery.invitationIdentifier, replacementKey);
      clearStoredRecoveryKey();
      setGenerationOutcomeUnknown(false);
      setInvitation(response);
    } catch (error) {
      setGenerationError(error);
      if (error instanceof ApiError && error.code === "GATEWAY_INVITATION_ALREADY_CREATED"
        || invitationResultIsAmbiguous(error)) {
        setGenerationOutcomeUnknown(true);
        await checkInvitationRecovery(replacementKey);
      } else {
        clearStoredRecoveryKey();
        if (previousKey) {
          storeRecoveryKey(previousKey);
          setRecoveryKey(previousKey);
          await checkInvitationRecovery(previousKey);
        } else {
          setRecoveryKey(null);
          setGenerationOutcomeUnknown(false);
        }
      }
    } finally {
      submitting.current = false;
      setIsSubmitting(false);
    }
  };

  const handleCopyToken = async () => {
    if (!invitation?.enrollmentToken) return;
    try {
      await navigator.clipboard.writeText(invitation.enrollmentToken);
      setCopyError(false);
    } catch {
      setCopyError(true);
    }
  };

  const registrationForm = (
    <Stack spacing={2.5}>
      <Box
        sx={{
          display: "grid",
          gridTemplateColumns: { xs: "minmax(0, 1fr)", lg: "repeat(2, minmax(0, 1fr))" },
          gap: 2,
          alignItems: "stretch",
        }}
      >
        <Card variant="outlined" sx={{ height: "100%" }}>
          <CardContent sx={{ height: "100%" }}>
            <Stack spacing={2}>
              <Typography variant="h6">{t("Device information")}</Typography>
              <Box sx={{ display: "grid", gridTemplateColumns: { xs: "minmax(0, 1fr)", md: "repeat(2, minmax(0, 1fr))" }, gap: 2 }}>
                <TextField
                  label={t("Device name")}
                  value={deviceName}
                  onChange={(event) => setDeviceName(event.target.value)}
                  disabled={Boolean(recoveryKey) || isSubmitting}
                  required
                  fullWidth
                  inputProps={{ maxLength: 120 }}
                />
                {providers.isPending ? (
                  <TextField label={t("Payment provider")} value={t("Loading providers")} fullWidth disabled />
                ) : providers.isError ? (
                  <Alert severity="error" action={<Button onClick={() => void providers.refetch()}>{t("Retry")}</Button>}>
                    {getUserFacingErrorMessage(providers.error) ?? t("Unable to load payment providers.")}
                  </Alert>
                ) : availableProviders.length > 1 ? (
                  <FormControl fullWidth required>
                    <FormLabel id="gateway-provider-label">{t("Payment provider")}</FormLabel>
                    <Select
                      labelId="gateway-provider-label"
                      value={selectedProvider?.providerCode ?? ""}
                      onChange={(event) => {
                        setProviderCode(event.target.value);
                        setAccountId("");
                      }}
                      disabled={Boolean(recoveryKey) || isSubmitting}
                    >
                      {availableProviders.map((provider: PaymentGatewayProviderCatalogEntry) => (
                        <MenuItem key={provider.providerCode} value={provider.providerCode}>
                          {provider.displayName}
                        </MenuItem>
                      ))}
                    </Select>
                  </FormControl>
                ) : (
                  <TextField
                    label={t("Payment provider")}
                    value={availableProviders[0]?.displayName ?? t("No supported provider available")}
                    fullWidth
                    InputProps={{ readOnly: true }}
                  />
                )}
              </Box>
            </Stack>
          </CardContent>
        </Card>

        <Card variant="outlined" sx={{ height: "100%" }}>
          <CardContent sx={{ height: "100%" }}>
            <Stack spacing={2}>
              <Typography variant="h6">{t("Receiving account")}</Typography>
              {accounts.isPending ? (
                <Stack direction="row" spacing={1} alignItems="center" role="status">
                  <CircularProgress size={18} />
                  <Typography>{t("Loading receiving accounts")}</Typography>
                </Stack>
              ) : null}
              {accounts.isError ? (
                <Alert severity="error" action={<Button onClick={() => void accounts.refetch()}>{t("Retry")}</Button>}>
                  {getUserFacingErrorMessage(accounts.error) ?? t("Unable to load receiving accounts.")}
                </Alert>
              ) : null}
              {accounts.isSuccess && accounts.data.length === 0 ? (
                <Alert severity="warning">
                  <Stack spacing={1}>
                    <Typography>{t("No receiving accounts are configured for gateway assignment.")}</Typography>
                    <ConfigureAccountsLink />
                  </Stack>
                </Alert>
              ) : null}
              {accounts.isSuccess && accounts.data.length > 0 && eligibleAccounts.length === 0
                && !providers.isError && !providers.isPending ? (
                <Alert severity="warning">
                  <Stack spacing={1}>
                    <Typography>{t("No active eligible Telebirr receiving accounts are available for gateway assignment.")}</Typography>
                    <ConfigureAccountsLink />
                  </Stack>
                </Alert>
              ) : null}
              {eligibleAccounts.length > 0 ? (
                <>
                  <FormControl fullWidth required>
                    <FormLabel id="gateway-receiving-account-label">{t("Company receiving account")}</FormLabel>
                    <Select
                      labelId="gateway-receiving-account-label"
                      value={accountId}
                      onChange={(event) => setAccountId(event.target.value)}
                      disabled={Boolean(recoveryKey) || isSubmitting}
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
                  {selectedAccount ? (
                    <Box>
                      <Typography variant="body2">{t("Account holder")}: {selectedAccount.accountHolderName}</Typography>
                      <Typography variant="body2" color="text.secondary">
                        {t("Masked account number")}: {selectedAccount.maskedAccountNumber}
                      </Typography>
                    </Box>
                  ) : null}
                </>
              ) : null}
            </Stack>
          </CardContent>
        </Card>

        <Card variant="outlined" sx={{ height: "100%" }}>
          <CardContent sx={{ height: "100%" }}>
            <Stack spacing={2}>
              <Typography variant="h6">{t("SIM configuration")}</Typography>
              <FormControl disabled={Boolean(recoveryKey) || isSubmitting}>
                <FormLabel id="gateway-sim-configuration-label">{t("Device SIM configuration")}</FormLabel>
                <RadioGroup
                  aria-labelledby="gateway-sim-configuration-label"
                  value={simConfiguration}
                  onChange={(event) => {
                    const value = event.target.value as "single" | "dual";
                    setSimConfiguration(value);
                    if (value === "single") setSubscriptionIdText("");
                  }}
                >
                  <FormControlLabel value="single" control={<Radio />} label={t("Single-SIM device")} />
                  <FormControlLabel value="dual" control={<Radio />} label={t("Dual-SIM device")} />
                </RadioGroup>
              </FormControl>
              {simConfiguration === "dual" ? (
                <TextField
                  label={t("Receiving SIM subscription ID")}
                  type="number"
                  value={subscriptionIdText}
                  onChange={(event) => setSubscriptionIdText(event.target.value)}
                  disabled={Boolean(recoveryKey) || isSubmitting}
                  required
                  inputProps={{ min: 0, step: 1 }}
                  helperText={t("Enter the Android subscription ID for the receiving SIM. This is not a phone number or SMS sender ID.")}
                />
              ) : (
                <Alert severity="info">
                  {t("Single-SIM routing must be explicitly authorized. Telebirr phone numbers and sender ID 127 are not SIM subscription IDs.")}
                </Alert>
              )}
            </Stack>
          </CardContent>
        </Card>

        <Card variant="outlined" sx={{ height: "100%" }}>
          <CardContent sx={{ height: "100%" }}>
            <Stack spacing={1}>
              <Typography variant="h6">{t("Enrollment security")}</Typography>
              <Typography>{t("The enrollment invitation is single-use and expires at the time shown after it is created.")}</Typography>
              <Typography color="text.secondary">{t("Enrollment must be completed on the gateway device using the invitation token.")}</Typography>
            </Stack>
          </CardContent>
        </Card>
      </Box>

      {generationError ? (
        <Alert severity="error">
          <Stack spacing={1}>
            <Typography>
              {getUserFacingErrorMessage(generationError) ?? (generationOutcomeUnknown
                ? t("Unable to confirm whether the invitation was created.")
                : t("The invitation could not be created."))}
            </Typography>
            {generationOutcomeUnknown ? (
              <Typography>{t("Check the recovery status before retrying. Any retry uses the same request key and cannot create a duplicate invitation.")}</Typography>
            ) : null}
            {recoveryKey ? (
              <Button size="small" disabled={isCheckingRecovery}
                onClick={() => void checkInvitationRecovery(recoveryKey)}>
                {isCheckingRecovery ? t("Checking...") : t("Check invitation status")}
              </Button>
            ) : null}
          </Stack>
        </Alert>
      ) : null}
      {!recoveryStorageAvailable ? (
        <Alert severity="error">
          {t("Session storage is unavailable. The invitation recovery reference cannot be saved, so no invitation request was sent. Enable session storage and reload this page.")}
        </Alert>
      ) : null}
      {recovery?.status === "NOT_FOUND" ? (
        <Alert severity="info">
          {t("No invitation was created for this request key. You can safely retry the same request.")}
        </Alert>
      ) : null}
      {recovery?.status === "EXPIRED" ? (
        <Alert severity="warning">
          {t("The earlier invitation has expired. You can create a new invitation.")}
        </Alert>
      ) : null}

      <Stack direction={{ xs: "column", sm: "row" }} justifyContent="flex-end" spacing={1}>
        <Button variant="contained" disabled={!canSubmit} onClick={() => void handleGenerateInvitation()}>
          {isSubmitting ? t("Creating...")
            : recovery?.status === "NOT_FOUND" ? t("Retry invitation request safely")
              : t("Generate enrollment invitation")}
        </Button>
      </Stack>
    </Stack>
  );

  return (
    <AdminTablePage>
      <Stack spacing={2.5}>
        <AdminPageHeader
          title={t("Register Gateway Device")}
          description={t("Configure the receiving account and enrollment authorization for a new gateway device.")}
          actions={(
            <Button variant="outlined" onClick={() => navigate("/payment-gateways/devices")} disabled={isSubmitting}>
              ← {t("Back to Gateway Devices")}
            </Button>
          )}
        />
        {recovery && (recovery.status === "PENDING" || recovery.status === "ENROLLED") && !invitation ? (
          <Stack spacing={2.5}>
            <Alert severity={recovery.status === "PENDING" ? "warning" : "success"}>
              {recovery.status === "PENDING"
                ? t("An invitation was created, but its one-time token is no longer available in this page. Replace the invitation to issue a fresh token.")
                : t("This invitation has been successfully enrolled.")}
            </Alert>
            <Card variant="outlined">
              <CardContent>
                <Stack spacing={1.5}>
                  <Typography variant="h6">{t("Invitation recovery status")}</Typography>
                  {recovery.displayName ? <Typography>{t("Device name")}: {recovery.displayName}</Typography> : null}
                  {recovery.receivingBankAccountId != null
                    ? <Typography>{t("Receiving account ID")}: {recovery.receivingBankAccountId}</Typography> : null}
                  {recovery.expiresAt
                    ? <Typography>{t("Invitation expires")}: {formatDeviceDateTime(recovery.expiresAt)}</Typography> : null}
                  {recovery.deviceIdentifier
                    ? <Typography>{t("Enrolled device")}: {recovery.deviceIdentifier}</Typography> : null}
                  {recovery.status === "PENDING" ? (
                    <Button variant="contained" onClick={() => void handleReplaceInvitation()} disabled={isSubmitting}>
                      {isSubmitting ? t("Creating...") : t("Expire and replace invitation")}
                    </Button>
                  ) : null}
                  {recoveryKey ? (
                    <Button onClick={() => void checkInvitationRecovery(recoveryKey)} disabled={isCheckingRecovery}>
                      {isCheckingRecovery ? t("Checking...") : t("Refresh recovery status")}
                    </Button>
                  ) : null}
                </Stack>
              </CardContent>
            </Card>
          </Stack>
        ) : invitation ? (
          <Stack spacing={2.5}>
            <Alert severity={remainingSeconds > 0 ? "success" : "warning"}>
              {remainingSeconds > 0
                ? t("Invitation created. The device is awaiting enrollment.")
                : t("This invitation has expired. Its token has been cleared.")}
            </Alert>
            <Card variant="outlined">
              <CardContent>
                <Stack spacing={1.5}>
                  <Typography variant="h6">{t("Enrollment invitation")}</Typography>
                  <Stack direction="row" spacing={1} flexWrap="wrap">
                    <Chip label={t("Awaiting enrollment")} color="warning" />
                    <Chip label={invitation.paymentProvider} />
                    {remainingSeconds > 0
                      ? <Chip label={t("Remaining validity: {{time}}", { time: formatRemainingValidity(remainingSeconds) })} />
                      : null}
                  </Stack>
                  <Typography>{t("Device name")}: {invitation.displayName}</Typography>
                  <Typography>{t("Receiving account")}: {selectedAccount?.accountHolderName ?? t("Unavailable")} · {selectedAccount?.maskedAccountNumber ?? t("Unavailable")}</Typography>
                  <Typography>{t("Invitation expires")}: {formatDeviceDateTime(invitation.expiresAt)}</Typography>
                  <Typography color="text.secondary">{t("Complete enrollment on the gateway device before the invitation expires.")}</Typography>
                  {invitation.enrollmentToken ? (
                    <>
                      <TextField
                        label={t("Enrollment token")}
                        value={invitation.enrollmentToken}
                        multiline
                        minRows={2}
                        fullWidth
                        InputProps={{ readOnly: true }}
                      />
                      <Stack direction="row" spacing={1} alignItems="center">
                        <Button onClick={() => void handleCopyToken()}>{t("Copy enrollment token")}</Button>
                        {copyError ? <Typography color="error" variant="body2">{t("The token could not be copied. Select and copy it manually.")}</Typography> : null}
                      </Stack>
                    </>
                  ) : null}
                </Stack>
              </CardContent>
            </Card>
          </Stack>
        ) : registrationForm}
      </Stack>
    </AdminTablePage>
  );
}

function ConfigureAccountsLink() {
  const { t } = useTranslation();
  return (
    <Stack spacing={0.5} alignItems="flex-start">
      <Button
        component={RouterLink}
        to="/payment-gateways/receiving-accounts"
        target="_blank"
        rel="noopener noreferrer"
        size="small"
        variant="outlined"
      >
        {t("Configure receiving accounts")}
      </Button>
      <Typography variant="caption" color="text.secondary">
        {t("Opens receiving account configuration in a new tab; return here to continue.")}
      </Typography>
    </Stack>
  );
}
