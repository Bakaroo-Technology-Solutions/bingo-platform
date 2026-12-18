import { useEffect, useState } from "react";
import {
  Alert,
  Button,
  Card,
  CardContent,
  Chip,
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
import { useTranslation } from "react-i18next";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { activatePrivateGamePolicy, createPrivateGamePolicy, privateGamePolicyHistory } from "../../api/admin";
import type { PrivateGamePolicyItemResponse } from "../../api/admin";
import { useSession } from "../../api/session";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

const minimumFeePattern = /^(?:0|[1-9]\d{0,16})(?:\.\d{1,2})?$/;

interface DraftInput {
  winnerPayoutPercentage: number;
  minimumPlatformFee: number;
  reason: string;
}

interface PolicyActivation {
  id: number;
  version: number;
}

export function PrivateGamePolicyPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const createKey = useIdempotencyKey(`private-game-policy-create-${session?.user.id ?? "unknown"}`);
  const activationKey = useIdempotencyKey(`private-game-policy-activate-${session?.user.id ?? "unknown"}`);
  const history = useQuery({
    queryKey: ["game-policies", "private-games", "history"],
    queryFn: () => privateGamePolicyHistory(),
  });
  const [winnerPercentage, setWinnerPercentage] = useState("");
  const [minimumFee, setMinimumFee] = useState("");
  const [reason, setReason] = useState("");
  const [initializedFromActive, setInitializedFromActive] = useState(false);
  const [uncertainCreate, setUncertainCreate] = useState(false);
  const [uncertainActivationId, setUncertainActivationId] = useState<number | null>(null);
  const policies = history.data?.content ?? [];
  const activePolicy = policies.find(policy => policy.status === "ACTIVE");
  const isAdmin = session?.user.roles.includes("ADMIN") === true;

  useEffect(() => {
    if (!initializedFromActive && activePolicy) {
      setWinnerPercentage(String(activePolicy.winnerPayoutPercentage));
      setMinimumFee(String(activePolicy.minimumPlatformFee));
      setInitializedFromActive(true);
    }
  }, [activePolicy, initializedFromActive]);

  const createDraft = useMutation({
    mutationFn: (input: DraftInput) =>
      createPrivateGamePolicy(
        input.winnerPayoutPercentage,
        input.minimumPlatformFee,
        input.reason,
        createKey.getKey(),
      ),
    onSuccess: () => {
      createKey.resetKey();
      setUncertainCreate(false);
      void client.invalidateQueries({ queryKey: ["game-policies", "private-games"] });
      setReason("");
    },
    onError: (error) => {
      const failure = parseApiError(error);
      if (!failure.outcomeUnknown && !failure.cancelled
          && failure.status >= 400 && failure.status < 500 && failure.status !== 408) {
        createKey.resetKey();
        setUncertainCreate(false);
      } else {
        setUncertainCreate(true);
      }
    },
  });

  const activate = useMutation({
    mutationFn: (input: PolicyActivation) =>
      activatePrivateGamePolicy(input.id, input.version, activationKey.getKey()),
    onSuccess: () => {
      activationKey.resetKey();
      setUncertainActivationId(null);
      void client.invalidateQueries({ queryKey: ["game-policies", "private-games"] });
    },
    onError: (error, input) => {
      const failure = parseApiError(error);
      if (!failure.outcomeUnknown && !failure.cancelled
          && failure.status >= 400 && failure.status < 500 && failure.status !== 408) {
        activationKey.resetKey();
        setUncertainActivationId(null);
        void client.invalidateQueries({ queryKey: ["game-policies", "private-games"] });
      } else {
        setUncertainActivationId(input.id);
      }
    },
  });

  const percentage = Number(winnerPercentage);
  const fee = Number(minimumFee);
  const validMoney = minimumFeePattern.test(minimumFee);
  const canSave = Number.isFinite(percentage)
    && percentage >= 0.01 && percentage <= 100
    && validMoney && Number.isFinite(fee) && fee >= 0
    && reason.trim().length > 0;
  const createInput: DraftInput = {
    winnerPayoutPercentage: percentage,
    minimumPlatformFee: fee,
    reason: reason.trim(),
  };
  const formLocked = createDraft.isPending || uncertainCreate;

  const activatePolicy = (policy: PrivateGamePolicyItemResponse) => {
    activate.mutate({ id: policy.id, version: policy.version });
  };

  return <Stack spacing={3}>
    <AdminPageHeader
      title={t("Private game policy")}
      description={t("Set the default winner share and minimum platform fee for newly created private games.")}
    />
    <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
      <CardContent><Stack spacing={2}>
        {history.error && <Alert severity="error">
          {getUserFacingErrorMessage(history.error) ?? t("Unable to load private game policy.")}
        </Alert>}
        {createDraft.error && <Alert severity="error">
          {getUserFacingErrorMessage(createDraft.error) ?? t("Unable to create a draft policy.")}
        </Alert>}
        {activate.error && <Alert severity="error">
          {getUserFacingErrorMessage(activate.error) ?? t("Unable to activate private game policy.")}
        </Alert>}
        {activePolicy && <Alert severity="info">
          {t("Current policy")}: {activePolicy.winnerPayoutPercentage}% {t("winner payout")} ·
          {" "}{activePolicy.minimumPlatformFee} ETB {t("minimum platform fee")}
        </Alert>}
        <Typography variant="h6">{t("Create draft")}</Typography>
        <Stack direction={{ xs: "column", md: "row" }} spacing={2}>
          <TextField
            type="number"
            label={t("Winner payout (%)")}
            value={winnerPercentage}
            onChange={event => setWinnerPercentage(event.target.value)}
            inputProps={{ min: 0.01, max: 100, step: 0.01 }}
            disabled={formLocked}
            fullWidth
          />
          <TextField
            type="number"
            label={t("Minimum platform fee (ETB)")}
            value={minimumFee}
            onChange={event => setMinimumFee(event.target.value)}
            inputProps={{ min: 0, step: 0.01 }}
            disabled={formLocked}
            fullWidth
          />
          <TextField
            label={t("Change reason (required)")}
            value={reason}
            onChange={event => setReason(event.target.value)}
            inputProps={{ maxLength: 500 }}
            disabled={formLocked}
            fullWidth
          />
          <Button
            variant="contained"
            sx={{ minWidth: 140, flexShrink: 0, whiteSpace: "nowrap" }}
            disabled={!isAdmin || createDraft.isPending || (!uncertainCreate && !canSave)}
            onClick={() => createDraft.mutate(uncertainCreate && createDraft.variables
              ? createDraft.variables
              : createInput)}
          >
            {createDraft.isPending
              ? t("Creating...")
              : uncertainCreate ? t("Retry create") : t("Create draft")}
          </Button>
        </Stack>
      </Stack></CardContent>
    </Card>
    <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
      <CardContent>
        <Typography variant="h6" sx={{ mb: 2 }}>{t("Policy history")}</Typography>
        <Table size="small">
          <TableHead><TableRow>
            {["Winner payout", "Minimum platform fee", "Status", "Created", "Reason", "Action"].map(label => (
              <TableCell key={label}>{t(label)}</TableCell>
            ))}
          </TableRow></TableHead>
          <TableBody>
            {policies.map(policy => {
              const isRetry = uncertainActivationId === policy.id;
              const actionBlocked = uncertainActivationId !== null && !isRetry;
              return <TableRow key={policy.id}>
                <TableCell>{policy.winnerPayoutPercentage}%</TableCell>
                <TableCell>{policy.minimumPlatformFee} ETB</TableCell>
                <TableCell>
                  <Chip
                    size="small"
                    label={t(policy.status)}
                    color={policy.status === "ACTIVE" ? "success" : policy.status === "DRAFT" ? "warning" : "default"}
                  />
                </TableCell>
                <TableCell>{formatEthiopianDateTime(policy.createdAt)}</TableCell>
                <TableCell>{policy.reason}</TableCell>
                <TableCell>
                  {policy.status === "DRAFT" && <Button
                    size="small"
                    disabled={!isAdmin || activate.isPending || actionBlocked}
                    onClick={() => activatePolicy(policy)}
                  >
                    {activate.isPending && activate.variables?.id === policy.id
                      ? t("Activating...")
                      : isRetry ? t("Retry activation") : t("Activate")}
                  </Button>}
                </TableCell>
              </TableRow>;
            })}
            {history.isSuccess && policies.length === 0 && (
              <TableRow><TableCell colSpan={6}>{t("No policy history yet.")}</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
      </CardContent>
    </Card>
  </Stack>;
}
