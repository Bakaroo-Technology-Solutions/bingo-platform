import { useEffect, useRef, useState } from "react";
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
  TextField,
  Typography,
} from "@mui/material";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink, useNavigate } from "react-router-dom";
import { useTranslation } from "react-i18next";
import { createPaymentGatewayInvitation, depositReceivingAccounts } from "../../api/admin";
import type { PaymentGatewayInvitationResponse } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { formatDeviceDateTime } from "../../utils/ethiopianDateTime";

function isEligibleReceivingAccount(account: {
  active: boolean;
  playerDepositsEnabled: boolean;
  bankName: string;
  currency: string;
}) {
  return account.active
    && account.playerDepositsEnabled
    && account.bankName.toUpperCase() === "TELEBIRR"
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
  const [accountId, setAccountId] = useState("");
  const [simConfiguration, setSimConfiguration] = useState<"single" | "dual">("single");
  const [subscriptionIdText, setSubscriptionIdText] = useState("");
  const [invitation, setInvitation] = useState<PaymentGatewayInvitationResponse | null>(null);
  const [remainingSeconds, setRemainingSeconds] = useState(0);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [generationOutcomeUnknown, setGenerationOutcomeUnknown] = useState(false);
  const [generationError, setGenerationError] = useState<unknown>(null);
  const [copyError, setCopyError] = useState(false);
  const submitting = useRef(false);
  const accounts = useQuery({
    queryKey: ["deposit-receiving-accounts"],
    queryFn: depositReceivingAccounts,
    refetchOnWindowFocus: true,
  });
  const eligibleAccounts = (accounts.data ?? []).filter(isEligibleReceivingAccount);
  const selectedAccount = eligibleAccounts.find((account) => String(account.id) === accountId);
  const refetchAccounts = accounts.refetch;
  const subscriptionId = subscriptionIdText.trim() ? Number(subscriptionIdText) : null;
  const validSubscriptionId = simConfiguration === "single"
    || (subscriptionId !== null && Number.isSafeInteger(subscriptionId) && subscriptionId >= 0);
  const canSubmit = Boolean(
    deviceName.trim()
    && selectedAccount
    && validSubscriptionId
    && !accounts.isPending
    && !accounts.isError
    && !isSubmitting
    && !generationOutcomeUnknown
    && !invitation,
  );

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
    if (!canSubmit || !selectedAccount || submitting.current) return;
    submitting.current = true;
    setIsSubmitting(true);
    setGenerationError(null);
    try {
      const response = await createPaymentGatewayInvitation(
        deviceName.trim(),
        selectedAccount.id,
        simConfiguration === "dual" ? subscriptionId : null,
        simConfiguration === "single",
      );
      setInvitation(response);
    } catch (error) {
      setGenerationError(error);
      setGenerationOutcomeUnknown(true);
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
      <Card variant="outlined">
        <CardContent>
          <Stack spacing={2}>
            <Typography variant="h6">{t("Device information")}</Typography>
            <TextField
              label={t("Device name")}
              value={deviceName}
              onChange={(event) => setDeviceName(event.target.value)}
              required
              fullWidth
              inputProps={{ maxLength: 120 }}
            />
            <TextField label={t("Payment provider")} value="Telebirr" fullWidth InputProps={{ readOnly: true }} />
          </Stack>
        </CardContent>
      </Card>

      <Card variant="outlined">
        <CardContent>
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
            {accounts.isSuccess && accounts.data.length > 0 && eligibleAccounts.length === 0 ? (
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

      <Card variant="outlined">
        <CardContent>
          <Stack spacing={2}>
            <Typography variant="h6">{t("SIM configuration")}</Typography>
            <FormControl>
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

      <Card variant="outlined">
        <CardContent>
          <Stack spacing={1}>
            <Typography variant="h6">{t("Enrollment security")}</Typography>
            <Typography>{t("The enrollment invitation is single-use and expires at the time shown after it is created.")}</Typography>
            <Typography color="text.secondary">{t("Enrollment must be completed on the gateway device using the invitation token.")}</Typography>
          </Stack>
        </CardContent>
      </Card>

      {generationError ? (
        <Alert severity="error">
          <Stack spacing={1}>
            <Typography>
              {getUserFacingErrorMessage(generationError) ?? t("Unable to confirm whether the invitation was created.")}
            </Typography>
            <Typography>{t("To avoid issuing multiple active invitations, generation is disabled after an uncertain result. Verify the device state or contact an administrator before trying again.")}</Typography>
          </Stack>
        </Alert>
      ) : null}

      <Stack direction={{ xs: "column", sm: "row" }} justifyContent="flex-end" spacing={1}>
        <Button onClick={() => navigate("/payment-gateways/devices")}>{t("Cancel")}</Button>
        <Button variant="contained" disabled={!canSubmit} onClick={() => void handleGenerateInvitation()}>
          {isSubmitting ? t("Creating...") : t("Generate enrollment invitation")}
        </Button>
      </Stack>
    </Stack>
  );

  return (
    <AdminTablePage>
      <Stack spacing={2.5}>
        <Breadcrumbs aria-label={t("Breadcrumb")}>
          <Link component={RouterLink} to="/payment-gateways/overview">{t("Payment Gateways")}</Link>
          <Link component={RouterLink} to="/payment-gateways/devices">{t("Gateway Devices")}</Link>
          <Typography color="text.primary">{t("Register Device")}</Typography>
        </Breadcrumbs>
        <AdminPageHeader
          title={t("Register Gateway Device")}
          description={t("Configure the receiving account and enrollment authorization for a new gateway device.")}
        />
        {invitation ? (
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
            <Button component={RouterLink} to="/payment-gateways/devices" variant="contained" sx={{ alignSelf: "flex-start" }}>
              {t("Return to Gateway Devices")}
            </Button>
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
        to="/player-app?tab=telebirr"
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
