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
  TablePagination,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { activatePrivateGamePolicy, createPrivateGamePolicy, deactivatePrivateGamePolicy, privateGamePolicyHistory } from "../../api/admin";
import type { PrivateGamePolicyItemResponse } from "../../api/admin";
import { hasPermission, useSession } from "../../api/session";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import {
  compareDecimalAmounts,
  isValidMoneyInput,
} from "../../utils/moneyFormatting";

const minimumFeePattern = /^(?:0|[1-9]\d{0,16})(?:\.\d{1,2})?$/;

interface DraftInput {
  winnerPayoutPercentage: string;
  minimumPlatformFee: string;
  reason: string;
}

interface PolicyActivation {
  id: number;
  version: number;
  action: "activate" | "deactivate";
}

export function PrivateGamePolicyPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const createKey = useIdempotencyKey(`private-game-policy-create-${session?.user.id ?? "unknown"}`);
  const transitionKey = useIdempotencyKey(`private-game-policy-transition-${session?.user.id ?? "unknown"}`);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(20);
  const history = useQuery({
    queryKey: ["game-policies", "private-games", "history", page, pageSize],
    queryFn: () => privateGamePolicyHistory(page, pageSize),
  });
  const [winnerPercentage, setWinnerPercentage] = useState("");
  const [minimumFee, setMinimumFee] = useState("");
  const [reason, setReason] = useState("");
  const [initializedFromActive, setInitializedFromActive] = useState(false);
  const [uncertainCreate, setUncertainCreate] = useState(false);
  const [uncertainTransition, setUncertainTransition] = useState<PolicyActivation | null>(null);
  const policies = history.data?.content ?? [];
  const activePolicy = policies.find(policy => policy.status === "ACTIVE");
  const isAdmin = hasPermission(session?.user, "GAME_POLICY_MANAGE");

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
      setPage(0);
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

  const transition = useMutation({
    mutationFn: (input: PolicyActivation) => input.action === "activate"
      ? activatePrivateGamePolicy(input.id, input.version, transitionKey.getKey())
      : deactivatePrivateGamePolicy(input.id, input.version, transitionKey.getKey()),
    onSuccess: () => {
      transitionKey.resetKey();
      setUncertainTransition(null);
      void client.invalidateQueries({ queryKey: ["game-policies", "private-games"] });
    },
    onError: (error, input) => {
      const failure = parseApiError(error);
      if (!failure.outcomeUnknown && !failure.cancelled
          && failure.status >= 400 && failure.status < 500 && failure.status !== 408) {
        transitionKey.resetKey();
        setUncertainTransition(null);
        void client.invalidateQueries({ queryKey: ["game-policies", "private-games"] });
      } else {
        setUncertainTransition(input);
      }
    },
  });

  const percentageMinimum = compareDecimalAmounts(winnerPercentage, "0.01");
  const percentageMaximum = compareDecimalAmounts(winnerPercentage, "100");
  const feeMinimum = compareDecimalAmounts(minimumFee, "0");
  const validMoney = minimumFeePattern.test(minimumFee) && isValidMoneyInput(minimumFee);
  const canSave = isValidMoneyInput(winnerPercentage)
    && percentageMinimum !== null && percentageMinimum >= 0
    && percentageMaximum !== null && percentageMaximum <= 0
    && validMoney && feeMinimum !== null && feeMinimum >= 0
    && reason.trim().length > 0;
  const createInput: DraftInput = {
    winnerPayoutPercentage: winnerPercentage,
    minimumPlatformFee: minimumFee,
    reason: reason.trim(),
  };
  const formLocked = createDraft.isPending || uncertainCreate;

  const transitionPolicy = (policy: PrivateGamePolicyItemResponse) => {
    transition.mutate({
      id: policy.id,
      version: policy.version,
      action: policy.status === "ACTIVE" ? "deactivate" : "activate",
    });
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
        {transition.error && <Alert severity="error">
          {getUserFacingErrorMessage(transition.error) ?? t("Unable to update private game policy status.")}
        </Alert>}
        {activePolicy && <Alert severity="info">
          {t("Current policy")}: {activePolicy.winnerPayoutPercentage}% {t("winner payout")} ·
          {" "}{activePolicy.minimumPlatformFee} ETB {t("minimum platform fee")}
        </Alert>}
        <Typography variant="h6">{t("Create draft")}</Typography>
        <Stack direction={{ xs: "column", md: "row" }} spacing={2}>
          <TextField
            type="text"
            label={t("Winner payout (%)")}
            value={winnerPercentage}
            onChange={event => setWinnerPercentage(event.target.value)}
            inputProps={{ inputMode: "decimal" }}
            disabled={formLocked}
            fullWidth
          />
          <TextField
            type="text"
            label={t("Minimum platform fee (ETB)")}
            value={minimumFee}
            onChange={event => setMinimumFee(event.target.value)}
            inputProps={{ inputMode: "decimal" }}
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
        <Typography variant="h6" sx={{ mb: 2 }}>{t("Policies")}</Typography>
        <Table size="small">
          <TableHead><TableRow>
            {["Winner payout", "Minimum platform fee", "Status", "Created", "Reason", "Action"].map(label => (
              <TableCell key={label}>{t(label)}</TableCell>
            ))}
          </TableRow></TableHead>
          <TableBody>
            {policies.map(policy => {
              const isRetry = uncertainTransition?.id === policy.id
                && uncertainTransition.action === (policy.status === "ACTIVE" ? "deactivate" : "activate");
              const actionBlocked = uncertainTransition !== null && !isRetry;
              const action = policy.status === "ACTIVE" ? "deactivate" : "activate";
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
                  <Button
                    size="small"
                    disabled={!isAdmin || transition.isPending || actionBlocked}
                    onClick={() => transitionPolicy(policy)}
                  >
                    {transition.isPending && transition.variables?.id === policy.id
                      ? action === "activate" ? t("Activating...") : t("Deactivating...")
                      : isRetry
                        ? action === "activate" ? t("Retry activation") : t("Retry deactivation")
                        : action === "activate" ? t("Activate") : t("Deactivate")}
                  </Button>
                </TableCell>
              </TableRow>;
            })}
            {history.isSuccess && policies.length === 0 && (
              <TableRow><TableCell colSpan={6}>{t("No policy history yet.")}</TableCell></TableRow>
            )}
          </TableBody>
        </Table>
        <TablePagination
          component="div"
          count={history.data?.totalElements ?? 0}
          page={page}
          onPageChange={(_, nextPage) => setPage(nextPage)}
          rowsPerPage={pageSize}
          onRowsPerPageChange={event => {
            setPageSize(Number(event.target.value));
            setPage(0);
          }}
          rowsPerPageOptions={[10, 20, 50, 100]}
        />
      </CardContent>
    </Card>
  </Stack>;
}
