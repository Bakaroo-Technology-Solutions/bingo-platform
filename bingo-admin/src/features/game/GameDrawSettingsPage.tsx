import { useEffect, useMemo, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  CircularProgress,
  FormControlLabel,
  Stack,
  Switch,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import {
  activateGameDrawPolicy,
  createGameDrawPolicy,
  gameDrawPolicy,
  gameDrawPolicyHistory,
  validateGameDrawPolicy,
} from "../../api/admin";
import type {
  GameDrawPolicyRequest,
  GameDrawPolicyVersionResponse,
} from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { hasPermission, useSession } from "../../api/session";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

function toLocalDateTimeInput(date: Date) {
  const localDate = new Date(date.getTime() - date.getTimezoneOffset() * 60_000);
  return localDate.toISOString().slice(0, 16);
}

function estimateDurationSeconds(policy: Pick<
  GameDrawPolicyVersionResponse,
  "standardIntervalSeconds" | "periodicPauseEnabled" | "callsBetweenPauses" | "periodicPauseIntervalSeconds"
>) {
  const pauses = policy.periodicPauseEnabled
    ? Math.floor(74 / policy.callsBetweenPauses)
    : 0;
  return 74 * policy.standardIntervalSeconds
    + pauses * (policy.periodicPauseIntervalSeconds - policy.standardIntervalSeconds);
}

function durationLabel(seconds: number, t: (key: string, options?: Record<string, unknown>) => string) {
  const minutes = Math.floor(seconds / 60);
  const remainingSeconds = seconds % 60;
  return t("{{minutes}} min {{seconds}} sec", { minutes, seconds: remainingSeconds });
}

function policySettings(policy: GameDrawPolicyVersionResponse, t: (key: string) => string) {
  return [
    `${t("Standard interval")}: ${policy.standardIntervalSeconds}s`,
    `${t("Periodic pause")}: ${policy.periodicPauseEnabled ? t("Enabled") : t("Disabled")}`,
    `${t("Calls between pauses")}: ${policy.callsBetweenPauses}`,
    `${t("Pause interval")}: ${policy.periodicPauseIntervalSeconds}s`,
    `${t("Final BINGO claim window")}: ${policy.claimWindowSeconds}s`,
  ];
}

function ActivatePolicyButton({
  version,
  userId,
  disabled,
  onStarted,
  onFinished,
  onActivated,
}: {
  version: number;
  userId: number | string;
  disabled: boolean;
  onStarted: (version: number) => void;
  onFinished: (version: number) => void;
  onActivated: () => void;
}) {
  const { t } = useTranslation();
  const idempotencyKey = useIdempotencyKey(`game-draw-policy-activate-${userId}-${version}`);
  const activation = useMutation({
    mutationFn: () => activateGameDrawPolicy(version, idempotencyKey.getKey()),
    onSuccess: () => {
      idempotencyKey.resetKey();
      onFinished(version);
      onActivated();
    },
    onError: error => {
      const failure = parseApiError(error);
      if (!failure.outcomeUnknown && !failure.cancelled
          && failure.status >= 400 && failure.status < 500 && failure.status !== 408) {
        idempotencyKey.resetKey();
        onFinished(version);
      }
    },
  });

  return (
    <Stack spacing={0.5}>
      <Button
        size="small"
        disabled={disabled || activation.isPending}
        onClick={() => {
          onStarted(version);
          activation.mutate();
        }}
      >
        {activation.isPending ? t("Activating...") : t("Activate")}
      </Button>
      {activation.error && (
        <Alert severity="error">
          {getUserFacingErrorMessage(activation.error) ?? t("Unable to activate game draw policy.")}
        </Alert>
      )}
    </Stack>
  );
}

export function GameDrawSettingsPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const canManagePolicy = hasPermission(session?.user, "GAME_POLICY_MANAGE");
  const draftKey = useIdempotencyKey(`game-draw-policy-create-${session?.user.id ?? "unknown"}`);
  const policyQuery = useQuery({
    queryKey: ["game-policies", "draw"],
    queryFn: gameDrawPolicy,
  });
  const historyQuery = useQuery({
    queryKey: ["game-policies", "draw", "history"],
    queryFn: gameDrawPolicyHistory,
  });
  const [standardIntervalSeconds, setStandardIntervalSeconds] = useState("10");
  const [periodicPauseEnabled, setPeriodicPauseEnabled] = useState(true);
  const [callsBetweenPauses, setCallsBetweenPauses] = useState("10");
  const [periodicPauseIntervalSeconds, setPeriodicPauseIntervalSeconds] = useState("20");
  const [claimWindowSeconds, setClaimWindowSeconds] = useState("30");
  const [effectiveAt, setEffectiveAt] = useState(() =>
    toLocalDateTimeInput(new Date(Date.now() + 5 * 60_000)),
  );
  const [reason, setReason] = useState("");
  const [validatedFingerprint, setValidatedFingerprint] = useState<string | null>(null);
  const [activationVersion, setActivationVersion] = useState<number | null>(null);

  const request = useMemo<GameDrawPolicyRequest>(() => {
    const effectiveDate = new Date(effectiveAt);
    return {
      standardIntervalSeconds: Number(standardIntervalSeconds),
      periodicPauseEnabled,
      callsBetweenPauses: Number(callsBetweenPauses),
      periodicPauseIntervalSeconds: Number(periodicPauseIntervalSeconds),
      claimWindowSeconds: Number(claimWindowSeconds),
      effectiveAt: Number.isNaN(effectiveDate.getTime()) ? "" : effectiveDate.toISOString(),
      reason: reason.trim(),
    };
  }, [
    standardIntervalSeconds,
    periodicPauseEnabled,
    callsBetweenPauses,
    periodicPauseIntervalSeconds,
    claimWindowSeconds,
    effectiveAt,
    reason,
  ]);
  const requestFingerprint = JSON.stringify(request);
  const canValidate = Number.isInteger(request.standardIntervalSeconds)
    && request.standardIntervalSeconds > 0
    && Number.isInteger(request.callsBetweenPauses)
    && request.callsBetweenPauses > 0
    && Number.isInteger(request.periodicPauseIntervalSeconds)
    && request.periodicPauseIntervalSeconds > 0
    && Number.isInteger(request.claimWindowSeconds)
    && request.claimWindowSeconds > 0
    && request.claimWindowSeconds <= 86400
    && !Number.isNaN(new Date(effectiveAt).getTime())
    && reason.trim().length > 0;

  const validation = useMutation({
    mutationFn: (draft: GameDrawPolicyRequest) => validateGameDrawPolicy(draft),
    onSuccess: (_result, validatedRequest) => {
      setValidatedFingerprint(JSON.stringify(validatedRequest));
    },
  });
  const create = useMutation({
    mutationFn: (draft: GameDrawPolicyRequest) => createGameDrawPolicy(draft, draftKey.getKey()),
    onSuccess: () => {
      draftKey.resetKey();
      setReason("");
      setValidatedFingerprint(null);
      void client.invalidateQueries({ queryKey: ["game-policies", "draw"] });
      void client.invalidateQueries({ queryKey: ["game-policies", "draw", "history"] });
    },
    onError: error => {
      const failure = parseApiError(error);
      if (!failure.outcomeUnknown && !failure.cancelled
          && failure.status >= 400 && failure.status < 500 && failure.status !== 408) {
        draftKey.resetKey();
      }
    },
  });
  const policy = policyQuery.data?.current;
  const scheduled = policyQuery.data?.scheduled;
  const history = historyQuery.data ?? [];
  const validationMatches = validatedFingerprint === requestFingerprint;

  useEffect(() => {
    if (policy) setClaimWindowSeconds(String(policy.claimWindowSeconds));
  }, [policy]);

  const submitValidation = () => {
    if (canValidate) validation.mutate(request);
  };

  return (
    <Stack spacing={3}>
      <AdminPageHeader
        title={t("Game draw settings")}
        description={t("Configure server-managed number-call timing for games that start after a policy takes effect.")}
      />
      {policyQuery.error && (
        <Alert severity="error">
          {getUserFacingErrorMessage(policyQuery.error) ?? t("Unable to load game draw settings.")}
        </Alert>
      )}
      {policyQuery.isLoading ? (
        <CircularProgress size={28} aria-label={t("Loading game draw settings")} />
      ) : null}
      {policy && (
        <Box sx={{
          display: "grid",
          gridTemplateColumns: { xs: "minmax(0, 1fr)", lg: "minmax(0, 1.2fr) minmax(320px, 0.8fr)" },
          gap: 3,
          alignItems: "start",
        }}>
          <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
            <CardContent>
              <Stack spacing={1.5}>
                <Typography variant="h6">{t("Current active policy · v{{version}}", { version: policy.version })}</Typography>
                {policySettings(policy, t).map(setting => <Typography key={setting}>{setting}</Typography>)}
                <Typography>
                  {t("Effective time")}: {formatEthiopianDateTime(policy.effectiveAt)}
                </Typography>
                <Typography>
                  {t("Estimated complete game duration")}: {durationLabel(estimateDurationSeconds(policy), t)}
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  {t("Activated by")}: {policy.activatedByDisplayName ?? t("System default")}
                </Typography>
                {scheduled && (
                  <Alert severity="info">
                    {t("Policy v{{version}} is scheduled to take effect at {{time}}.", {
                      version: scheduled.version,
                      time: formatEthiopianDateTime(scheduled.effectiveAt),
                    })}
                  </Alert>
                )}
              </Stack>
            </CardContent>
          </Card>

          <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
            <CardContent>
              <Stack spacing={2}>
                <Typography variant="h6">{t("Create draw policy version")}</Typography>
                <TextField
                  type="number"
                  label={t("Standard interval (seconds)")}
                  value={standardIntervalSeconds}
                  onChange={event => setStandardIntervalSeconds(event.target.value)}
                  inputProps={{ min: 1, step: 1 }}
                />
                <FormControlLabel
                  control={
                    <Switch
                      checked={periodicPauseEnabled}
                      onChange={event => setPeriodicPauseEnabled(event.target.checked)}
                    />
                  }
                  label={t("Enable periodic pauses")}
                />
                <TextField
                  type="number"
                  label={t("Calls between pauses")}
                  value={callsBetweenPauses}
                  onChange={event => setCallsBetweenPauses(event.target.value)}
                  inputProps={{ min: 1, step: 1 }}
                  disabled={!periodicPauseEnabled}
                />
                <TextField
                  type="number"
                  label={t("Pause interval (seconds)")}
                  value={periodicPauseIntervalSeconds}
                  onChange={event => setPeriodicPauseIntervalSeconds(event.target.value)}
                  inputProps={{ min: 1, step: 1 }}
                  disabled={!periodicPauseEnabled}
                />
                <TextField
                  type="number"
                  label={t("Final BINGO claim window (seconds)")}
                  value={claimWindowSeconds}
                  onChange={event => setClaimWindowSeconds(event.target.value)}
                  inputProps={{ min: 1, max: 86400, step: 1 }}
                  helperText={t("How long players can call BINGO after the 75th ball. Applies to games starting after this policy takes effect.")}
                />
                <TextField
                  type="datetime-local"
                  label={t("Effective time")}
                  value={effectiveAt}
                  onChange={event => setEffectiveAt(event.target.value)}
                  InputLabelProps={{ shrink: true }}
                  helperText={t("Choose the local time; the server stores this instant in UTC.")}
                />
                <TextField
                  label={t("Change reason (required)")}
                  value={reason}
                  onChange={event => setReason(event.target.value)}
                  inputProps={{ maxLength: 500 }}
                  multiline
                  minRows={2}
                />
                <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
                  <Button
                    variant="outlined"
                    disabled={!canManagePolicy || !canValidate || validation.isPending}
                    onClick={submitValidation}
                  >
                    {validation.isPending ? t("Validating...") : t("Validate policy")}
                  </Button>
                  <Button
                    variant="contained"
                    disabled={!canManagePolicy || !validationMatches || !validation.data?.valid || create.isPending}
                    onClick={() => create.mutate(request)}
                  >
                    {create.isPending ? t("Creating...") : t("Create draft")}
                  </Button>
                </Stack>
                {validationMatches && validation.data && (
                  <Alert severity={validation.data.valid ? "success" : "error"}>
                    {validation.data.valid
                      ? t("Estimated complete game duration: {{duration}}", {
                        duration: durationLabel(validation.data.estimatedDurationSeconds, t),
                      })
                      : validation.data.errors.join(" ")}
                  </Alert>
                )}
                {validation.error && (
                  <Alert severity="error">
                    {getUserFacingErrorMessage(validation.error) ?? t("Unable to validate game draw policy.")}
                  </Alert>
                )}
                {create.error && (
                  <Alert severity="error">
                    {getUserFacingErrorMessage(create.error) ?? t("Unable to create game draw policy.")}
                  </Alert>
                )}
              </Stack>
            </CardContent>
          </Card>
        </Box>
      )}

      <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
        <CardContent>
          <Stack spacing={1.5}>
            <Box>
              <Typography variant="h6">{t("Policy history")}</Typography>
              <Typography variant="body2" color="text.secondary">
                {t("Times are displayed in your configured timezone and are stored by the server in UTC.")}
              </Typography>
            </Box>
            {historyQuery.error && (
              <Alert severity="error">
                {getUserFacingErrorMessage(historyQuery.error) ?? t("Unable to load policy history.")}
              </Alert>
            )}
            {historyQuery.isLoading ? <CircularProgress size={24} aria-label={t("Loading policy history")} /> : null}
            <TableContainer>
              <Table size="small" aria-label={t("Game draw policy history")}>
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Version")}</TableCell>
                    <TableCell>{t("Status")}</TableCell>
                    <TableCell>{t("Settings")}</TableCell>
                    <TableCell>{t("Effective time")}</TableCell>
                    <TableCell>{t("Created by")}</TableCell>
                    <TableCell>{t("Activated by")}</TableCell>
                    <TableCell>{t("Reason")}</TableCell>
                    <TableCell>{t("Action")}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {history.map(version => (
                    <TableRow key={version.version}>
                      <TableCell>v{version.version}</TableCell>
                      <TableCell>{t(version.status)}</TableCell>
                      <TableCell>{policySettings(version, t).join(" · ")}</TableCell>
                      <TableCell>{formatEthiopianDateTime(version.effectiveAt)}</TableCell>
                      <TableCell>{version.createdByDisplayName ?? t("System default")}</TableCell>
                      <TableCell>{version.activatedByDisplayName ?? t("Not activated")}</TableCell>
                      <TableCell>{version.reason}</TableCell>
                      <TableCell>
                        {version.status === "DRAFT" && (
                          <ActivatePolicyButton
                            version={version.version}
                            userId={session?.user.id ?? "unknown"}
                            disabled={!canManagePolicy
                              || (activationVersion !== null && activationVersion !== version.version)}
                            onStarted={setActivationVersion}
                            onFinished={versionToFinish => {
                              setActivationVersion(current => current === versionToFinish ? null : current);
                            }}
                            onActivated={() => {
                              void client.invalidateQueries({ queryKey: ["game-policies", "draw"] });
                              void client.invalidateQueries({ queryKey: ["game-policies", "draw", "history"] });
                            }}
                          />
                        )}
                      </TableCell>
                    </TableRow>
                  ))}
                  {history.length === 0 && !historyQuery.isLoading && (
                    <TableRow><TableCell colSpan={8}>{t("No policy history available.")}</TableCell></TableRow>
                  )}
                </TableBody>
              </Table>
            </TableContainer>
          </Stack>
        </CardContent>
      </Card>
    </Stack>
  );
}
