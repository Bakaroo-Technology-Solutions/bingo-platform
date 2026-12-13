import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Alert, Box, Button, Card, CardContent, Chip, Divider, Stack, TextField, Typography } from "@mui/material";
import { useTranslation } from "react-i18next";
import { useNavigate, useParams } from "react-router-dom";
import { useSession } from "../../api/session";
import { getUserFacingErrorMessage } from "../../api/types";
import { reviewWithdrawal, submitWithdrawalCompletion, withdrawalDetail } from "../../api/admin";
import type { WithdrawalResponse } from "../../api/admin";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { StatusState } from "../../components/StatusState";
import { translateAdminStatus } from "../../i18n";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

type WithdrawalAction = "submitCompletion" | "complete" | "reject";

function destinationDetails(withdrawal: WithdrawalResponse) {
  return withdrawal.destinationType === "BANK"
    ? `${withdrawal.bankName ?? ""} · ${withdrawal.accountNumber ?? ""}`
    : withdrawal.phoneNumber ?? "—";
}

export function WalletWithdrawalDetailPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const { withdrawalId = "" } = useParams();
  const id = Number(withdrawalId);
  const validId = Number.isInteger(id) && id > 0;
  const session = useSession();
  const queryClient = useQueryClient();
  const detail = useQuery({
    queryKey: ["wallet-withdrawal", id],
    queryFn: () => withdrawalDetail(id),
    enabled: validId,
  });
  const [actionOverride, setActionOverride] = useState<"reject" | null>(null);
  const [reference, setReference] = useState("");
  const [evidence, setEvidence] = useState("");
  const [note, setNote] = useState("");
  const mainAction: WithdrawalAction = detail.data?.status === "COMPLETION_PENDING"
    ? "complete"
    : "submitCompletion";
  const action = actionOverride ?? mainAction;
  const idempotency = useIdempotencyKey(validId ? `withdrawal-review:${id}:${action}` : undefined);

  const refresh = async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["wallet-withdrawal", id] }),
      queryClient.invalidateQueries({ queryKey: ["wallet-withdrawals"] }),
      queryClient.invalidateQueries({ queryKey: ["dashboard"] }),
    ]);
  };
  const mutation = useMutation({
    mutationFn: () => {
      if (!detail.data) throw new Error("Withdrawal details are unavailable.");
      const body = {
        transferReference: reference.trim() || undefined,
        paymentEvidence: evidence.trim() || undefined,
        reviewNote: note.trim(),
        idempotencyKey: idempotency.getKey(),
      };
      if (action === "submitCompletion") {
        return submitWithdrawalCompletion(id, body);
      }
      return reviewWithdrawal(id, action, body);
    },
    onSuccess: async () => {
      idempotency.resetKey();
      setActionOverride(null);
      setReference("");
      setEvidence("");
      setNote("");
      await refresh();
    },
    onError: async () => {
      await queryClient.invalidateQueries({ queryKey: ["wallet-withdrawal", id] });
    },
  });

  if (!validId) {
    return (
      <AdminTablePage>
        <StatusState
          title={t("Unable to load withdrawals")}
          message={t("Something went wrong. Please try again.")}
          actionLabel={t("Back to withdrawals")}
          onAction={() => navigate("/wallet/withdrawals")}
        />
      </AdminTablePage>
    );
  }
  if (detail.isLoading) {
    return (
      <AdminTablePage>
        <StatusState title={t("Loading withdrawals")} loading />
      </AdminTablePage>
    );
  }
  if (detail.error || !detail.data) {
    return (
      <AdminTablePage>
        <StatusState
          title={t("Unable to load withdrawals")}
          message={t(getUserFacingErrorMessage(detail.error) ?? "Something went wrong. Please try again.")}
          actionLabel={t("Retry")}
          onAction={() => detail.refetch()}
        />
      </AdminTablePage>
    );
  }

  const withdrawal = detail.data;
  const pending = withdrawal.status === "PENDING" || withdrawal.status === "COMPLETION_PENDING";
  const isCurrentMaker = withdrawal.status === "COMPLETION_PENDING"
    && withdrawal.completionMakerUserId === session?.user.id;
  const canAct = pending && !isCurrentMaker;
  const needsPaymentEvidence = action === "submitCompletion";
  const details: Array<[string, string]> = [
    [t("Operation"), withdrawal.operationId],
    [t("Player"), `${withdrawal.playerDisplayName} · ${withdrawal.playerPhoneNumber ?? `#${withdrawal.playerId}`}`],
    [t("Amount"), `${withdrawal.amount} ${withdrawal.currency}`],
    [t("Destination"), `${withdrawal.destinationType} · ${withdrawal.accountName}`],
    [t("Account details"), destinationDetails(withdrawal)],
    [t("Submitted"), formatEthiopianDateTime(withdrawal.createdAt)],
    [t("Transfer reference"), withdrawal.transferReference ?? t("n/a")],
    [t("Staff review note"), withdrawal.reviewNote ?? t("n/a")],
    [t("Evidence of payment verified"), withdrawal.paymentEvidence ?? t("n/a")],
    [t("Maker"), withdrawal.completionMakerUserId == null ? t("n/a") : `#${withdrawal.completionMakerUserId}`],
    [t("Completion submitted"), withdrawal.completionSubmittedAt
      ? formatEthiopianDateTime(withdrawal.completionSubmittedAt)
      : t("n/a")],
    [t("Checker"), withdrawal.reviewedBy == null ? t("n/a") : `#${withdrawal.reviewedBy}`],
    [t("Reviewed at"), withdrawal.reviewedAt ? formatEthiopianDateTime(withdrawal.reviewedAt) : t("n/a")],
    [t("Decision"), withdrawal.completionDecision ? translateAdminStatus(withdrawal.completionDecision, t) : t("n/a")],
  ];

  return (
    <AdminTablePage>
      <Stack spacing={2}>
        <AdminPageHeader
          title={`${t("Withdrawal details")} #${withdrawal.id}`}
          description={t("Review player requests for manual Telebirr or bank payouts. Submitted funds are already reserved. A second staff member must approve each recorded payment before completion.")}
          actions={(
            <Button onClick={() => navigate("/wallet/withdrawals")}>
              ← {t("Back to withdrawals")}
            </Button>
          )}
          refresh={{ isFetching: detail.isFetching, failed: detail.isRefetchError, error: detail.error, onRefresh: () => detail.refetch() }}
        />
        {mutation.error ? (
          <Alert severity="error">
            {t(getUserFacingErrorMessage(mutation.error) ?? "Something went wrong. Please try again.")}
          </Alert>
        ) : null}
        <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", md: "minmax(0, 1fr) 360px" }, alignItems: "start", gap: 2 }}>
          <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2, minWidth: 0 }}>
            <CardContent>
              <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 2 }}>
                <Typography variant="h6">{t("Withdrawal details")}</Typography>
                <Chip
                  label={translateAdminStatus(withdrawal.status, t)}
                  size="small"
                  color={withdrawal.status === "COMPLETED" ? "success" : pending ? "warning" : "default"}
                />
              </Stack>
              <Divider sx={{ mb: 2 }} />
              <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", sm: "repeat(2, minmax(0, 1fr))" }, columnGap: 3, rowGap: 2 }}>
                {details.map(([label, value]) => (
                  <Box key={label} sx={{ minWidth: 0 }}>
                    <Typography variant="caption" color="text.secondary">{label}</Typography>
                    <Typography variant="body2" sx={{ overflowWrap: "anywhere", fontWeight: 500 }}>{value}</Typography>
                  </Box>
                ))}
              </Box>
            </CardContent>
          </Card>
          <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
            <CardContent>
              <Typography variant="h6" sx={{ mb: 1.5 }}>
                {t(canAct ? action === "submitCompletion" ? "Record payout for independent approval" : action === "complete" ? "Approve recorded payout" : "Reject withdrawal" : "Action")}
              </Typography>
              <Divider sx={{ mb: 2 }} />
              {isCurrentMaker ? (
                <Alert severity="warning">
                  {t("The staff member who recorded this payout cannot approve or reject it. A different staff member must review it.")}
                </Alert>
              ) : canAct ? (
                <Stack spacing={2}>
                  {needsPaymentEvidence ? (
                    <>
                      <Alert severity="warning">
                        {t("No payment provider verification is connected. Verify the transfer outside this system and record its reference and evidence. Another staff member must approve it before the withdrawal is completed.")}
                      </Alert>
                      <TextField
                        required
                        label={t("External transfer reference")}
                        value={reference}
                        onChange={(event) => setReference(event.target.value)}
                        inputProps={{ maxLength: 120 }}
                      />
                      <TextField
                        required
                        multiline
                        minRows={2}
                        label={t("Evidence of payment verified")}
                        value={evidence}
                        onChange={(event) => setEvidence(event.target.value)}
                        inputProps={{ maxLength: 1000 }}
                      />
                    </>
                  ) : null}
                  <TextField
                    required
                    multiline
                    minRows={2}
                    label={t(action === "reject" ? "Rejection reason" : "Staff review note")}
                    value={note}
                    onChange={(event) => setNote(event.target.value)}
                    inputProps={{ maxLength: 500 }}
                  />
                  <Stack direction="row" spacing={1} flexWrap="wrap">
                    <Button
                      color={action === "reject" ? "error" : "primary"}
                      variant="contained"
                      disabled={mutation.isPending || !note.trim() || (needsPaymentEvidence && (!reference.trim() || !evidence.trim()))}
                      onClick={() => mutation.mutate()}
                    >
                      {mutation.isPending
                        ? t("Saving…")
                        : mutation.isError
                          ? t("Retry same request")
                          : action === "submitCompletion"
                            ? t("Submit for checker approval")
                            : action === "complete"
                              ? t("Approve and complete")
                              : t("Reject and refund")}
                    </Button>
                    {action === "reject" ? (
                      <Button disabled={mutation.isPending} onClick={() => { setActionOverride(null); setNote(""); mutation.reset(); }}>
                        {t("Cancel")}
                      </Button>
                    ) : (
                      <Button color="error" disabled={mutation.isPending} onClick={() => { setActionOverride("reject"); setNote(""); mutation.reset(); }}>
                        {t("Reject")}
                      </Button>
                    )}
                  </Stack>
                </Stack>
              ) : (
                <Typography color="text.secondary">{t("No actions available")}</Typography>
              )}
            </CardContent>
          </Card>
        </Box>
      </Stack>
    </AdminTablePage>
  );
}
