import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Alert, Box, Button, Card, CardContent, Chip, Divider, MenuItem, Stack, Step, StepLabel, Stepper, TextField, Typography } from "@mui/material";
import { useTranslation } from "react-i18next";
import { useNavigate, useParams } from "react-router-dom";
import { hasPermission, useSession } from "../../api/session";
import { getUserFacingErrorMessage } from "../../api/types";
import { reviewWithdrawal, submitWithdrawalCompletion, withdrawalDetail } from "../../api/admin";
import type { WithdrawalApprovalReason, WithdrawalRejectionReason, WithdrawalResponse } from "../../api/admin";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { StatusState } from "../../components/StatusState";
import { translateAdminStatus } from "../../i18n";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";

type WithdrawalAction = "submitCompletion" | "complete" | "reject";

const rejectionReasonOptions: Array<{ value: WithdrawalRejectionReason; label: string }> = [
  { value: "INVALID_RECIPIENT_DETAILS", label: "Incorrect recipient details" },
  { value: "RECIPIENT_NAME_MISMATCH", label: "Recipient name does not match" },
  { value: "TRANSFER_NOT_RECEIVED", label: "Transfer failed or was not received" },
  { value: "DUPLICATE_REQUEST", label: "Duplicate withdrawal request" },
  { value: "PLAYER_REQUESTED_CANCELLATION", label: "Player requested cancellation" },
  { value: "OTHER", label: "Other" },
];

function approvalReasonOptionsFor(destinationType: string): Array<{ value: WithdrawalApprovalReason; label: string }> {
  const transferOption: { value: WithdrawalApprovalReason; label: string } = destinationType === "BANK"
    ? { value: "BANK_TRANSFER_COMPLETED", label: "Bank transfer completed" }
    : { value: "TELEBIRR_TRANSFER_COMPLETED", label: "Telebirr transfer completed" };
  return [
    transferOption,
    { value: "RECIPIENT_DETAILS_VERIFIED", label: "Recipient details verified" },
    { value: "PAYMENT_CONFIRMED", label: "Payment confirmed" },
    { value: "OTHER", label: "Other" },
  ];
}

function destinationDetails(withdrawal: WithdrawalResponse) {
  return withdrawal.destinationType === "BANK"
    ? `${withdrawal.bankName ?? ""} · ${withdrawal.accountNumber ?? ""}`
    : withdrawal.phoneNumber ?? "—";
}

function DetailSection({
  title,
  items,
  emptyMessage,
}: {
  title: string;
  items: Array<[string, string]>;
  emptyMessage?: string;
}) {
  return (
    <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2, minWidth: 0 }}>
      <CardContent>
        <Typography variant="h6" sx={{ mb: 1.5 }}>{title}</Typography>
        <Divider sx={{ mb: 2 }} />
        {items.length === 0 ? (
          <Typography variant="body2" color="text.secondary">{emptyMessage}</Typography>
        ) : (
          <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", sm: "repeat(2, minmax(0, 1fr))" }, columnGap: 3, rowGap: 2 }}>
            {items.map(([label, value]) => (
              <Box key={label} sx={{ minWidth: 0 }}>
                <Typography variant="caption" color="text.secondary">{label}</Typography>
                <Typography variant="body2" sx={{ overflowWrap: "anywhere", fontWeight: 500 }}>{value}</Typography>
              </Box>
            ))}
          </Box>
        )}
      </CardContent>
    </Card>
  );
}

export function WalletWithdrawalDetailPage() {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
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
  const [decision, setDecision] = useState<"APPROVE" | "REJECT">("APPROVE");
  const [reference, setReference] = useState("");
  const [note, setNote] = useState("");
  const [rejectionReason, setRejectionReason] = useState<WithdrawalRejectionReason | "">("");
  const [approvalReason, setApprovalReason] = useState<WithdrawalApprovalReason | "">("");
  const mainAction: WithdrawalAction = detail.data?.status === "COMPLETION_PENDING"
    ? "complete"
    : "submitCompletion";
  const action = decision === "REJECT" ? "reject" : mainAction;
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
        reviewNote: action === "reject" && rejectionReason === "OTHER" ? note.trim() : undefined,
        rejectionReason: action === "reject" ? rejectionReason || undefined : undefined,
        approvalReason: action === "submitCompletion" ? approvalReason || undefined : undefined,
        idempotencyKey: idempotency.getKey(),
      };
      if (action === "submitCompletion") {
        return submitWithdrawalCompletion(id, body);
      }
      return reviewWithdrawal(id, action, body);
    },
    onSuccess: async () => {
      idempotency.resetKey();
      setDecision("APPROVE");
      setReference("");
      setNote("");
      setRejectionReason("");
      setApprovalReason("");
      await refresh();
    },
    onError: async () => {
      await queryClient.invalidateQueries({ queryKey: ["wallet-withdrawal", id] });
    },
  });

  if (!validId) {
    return (
      <AdminTablePage enabled={false}>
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
      <AdminTablePage enabled={false}>
        <StatusState title={t("Loading withdrawals")} loading />
      </AdminTablePage>
    );
  }
  if (detail.error || !detail.data) {
    return (
      <AdminTablePage enabled={false}>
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
  const approvalReasonOptions = approvalReasonOptionsFor(withdrawal.destinationType);
  const pending = withdrawal.status === "PENDING" || withdrawal.status === "COMPLETION_PENDING";
  const isCurrentMaker = withdrawal.status === "COMPLETION_PENDING"
    && withdrawal.completionMakerUserId === session?.user.id;
  const actionPermission = action === "submitCompletion"
    ? "FINANCE_WITHDRAWAL_PREPARE"
    : action === "complete"
      ? "FINANCE_WITHDRAWAL_CONFIRM"
      : "FINANCE_WITHDRAWAL_REJECT";
  const canAct = pending && !isCurrentMaker && hasPermission(session?.user, actionPermission);
  const needsPaymentEvidence = action === "submitCompletion";
  const actionIncomplete = action === "reject"
    ? !rejectionReason || (rejectionReason === "OTHER" && !note.trim())
    : needsPaymentEvidence && (!reference.trim() || !approvalReason);
  const requestDetails: Array<[string, string]> = [
    [t("Operation"), withdrawal.operationId],
    [t("Amount"), formatCurrency(withdrawal.amount, withdrawal.currency)],
    [t("Destination"), `${withdrawal.destinationType} · ${withdrawal.accountName}`],
    [t("Account details"), destinationDetails(withdrawal)],
    [t("Submitted"), formatEthiopianDateTime(withdrawal.createdAt)],
  ];
  const paymentDetailValues: Array<[string, string]> = [
    [t(withdrawal.destinationType === "TELEBIRR" ? "Telebirr transaction reference" : "Transfer reference"), withdrawal.transferReference ?? t("n/a")],
    [t("Approval reason"), withdrawal.approvalReason
      ? t(approvalReasonOptions.find((option) => option.value === withdrawal.approvalReason)?.label ?? withdrawal.approvalReason)
      : t("n/a")],
    [t("Rejection reason"), withdrawal.rejectionReason
      ? t(rejectionReasonOptions.find((option) => option.value === withdrawal.rejectionReason)?.label ?? withdrawal.rejectionReason)
      : t("n/a")],
    [t("Maker"), withdrawal.completionMakerUserId == null ? t("n/a") : `#${withdrawal.completionMakerUserId}`],
    [t("Completion submitted"), withdrawal.completionSubmittedAt
      ? formatEthiopianDateTime(withdrawal.completionSubmittedAt)
      : t("n/a")],
    [t("Checker"), withdrawal.reviewedBy == null ? t("n/a") : `#${withdrawal.reviewedBy}`],
    [t("Reviewed at"), withdrawal.reviewedAt ? formatEthiopianDateTime(withdrawal.reviewedAt) : t("n/a")],
    [t("Decision"), withdrawal.completionDecision ? translateAdminStatus(withdrawal.completionDecision, t) : t("n/a")],
  ];
  const paymentDetails = paymentDetailValues.filter(([, value]) => value !== t("n/a") && Boolean(value.trim()));
  const workflowSteps = [t("Request received"), t("Payment submitted"), t("Decision recorded")];
  const workflowStep = withdrawal.status === "PENDING" ? 0
    : withdrawal.status === "COMPLETION_PENDING" ? 1
      : 2;
  const actionTitle = !canAct
    ? "Action"
    : action === "submitCompletion"
      ? "Record payout for independent approval"
      : action === "complete"
        ? "Approve recorded payout"
        : "Reject withdrawal";

  return (
    <AdminTablePage enabled={false}>
      <Stack spacing={2}>
        <AdminPageHeader
          title={`${t("Withdrawal details")} #${withdrawal.id}`}
          description={t("Review the withdrawal, confirm payout details, and record an independent decision.")}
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
        <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
          <CardContent>
            <Stack direction={{ xs: "column", sm: "row" }} justifyContent="space-between" alignItems={{ xs: "flex-start", sm: "center" }} spacing={1}>
              <Box>
                <Typography variant="overline" color="text.secondary">{t("Withdrawal amount")}</Typography>
                <Typography variant="h4" fontWeight={700}>{formatCurrency(withdrawal.amount, withdrawal.currency)}</Typography>
                <Typography variant="body2" color="text.secondary">
                  {withdrawal.playerDisplayName} · {withdrawal.playerPhoneNumber ?? `#${withdrawal.playerId}`}
                </Typography>
              </Box>
              <Chip
                label={translateAdminStatus(withdrawal.status, t)}
                color={withdrawal.status === "COMPLETED" ? "success" : withdrawal.status === "REJECTED" ? "error" : "warning"}
              />
            </Stack>
            <Stepper activeStep={workflowStep} alternativeLabel sx={{ pt: 2 }}>
              {workflowSteps.map((step) => <Step key={step}><StepLabel>{step}</StepLabel></Step>)}
            </Stepper>
          </CardContent>
        </Card>
        <Box sx={{
          display: "grid",
          gridTemplateColumns: { xs: "1fr", md: "minmax(0, 1fr) minmax(380px, 430px)" },
          gridTemplateAreas: { xs: '"action" "details"', md: '"details action"' },
          alignItems: "start",
          gap: 2,
        }}>
          <Stack spacing={2} sx={{ gridArea: "details", minWidth: 0 }}>
            <DetailSection title={t("Request details")} items={requestDetails} />
            <DetailSection
              title={t("Payment and review")}
              items={paymentDetails}
              emptyMessage={t("No payout has been recorded yet.")}
            />
          </Stack>
          <Card elevation={0} sx={{ gridArea: "action", border: 1, borderColor: "divider", borderRadius: 2, position: { md: "sticky" }, top: { md: 16 } }}>
            <CardContent>
              <Typography variant="h6" sx={{ mb: 1.5 }}>
                {t(actionTitle)}
              </Typography>
              <Divider sx={{ mb: 2 }} />
              {isCurrentMaker ? (
                <Alert severity="warning">
                  {t("The staff member who recorded this payout cannot approve or reject it. A different staff member must review it.")}
                </Alert>
              ) : canAct ? (
                <Stack spacing={2}>
                  <TextField
                    select
                    label={t("Decision")}
                    value={decision}
                    onChange={(event) => {
                      const nextDecision = event.target.value === "REJECT" ? "REJECT" : "APPROVE";
                      setDecision(nextDecision);
                      setNote("");
                      setRejectionReason("");
                      setApprovalReason("");
                      mutation.reset();
                    }}
                  >
                    <MenuItem value="APPROVE">{t("Approve")}</MenuItem>
                    <MenuItem value="REJECT">{t("Reject")}</MenuItem>
                  </TextField>
                  {needsPaymentEvidence ? (
                    <>
                      <Alert severity="warning">
                        {t("Complete the manual transfer outside this system, then record its reference and approval reason. A different staff member must independently verify it before completion.")}
                      </Alert>
                      <Typography variant="subtitle2">{t("Payment details")}</Typography>
                      <TextField
                        required
                        label={t(withdrawal.destinationType === "TELEBIRR" ? "Telebirr transaction reference" : "External transfer reference")}
                        value={reference}
                        onChange={(event) => setReference(event.target.value)}
                        inputProps={{ maxLength: 120 }}
                      />
                      <TextField
                        select
                        required
                        label={t("Approval reason")}
                        value={approvalReason}
                        onChange={(event) => {
                          const option = approvalReasonOptions.find((item) => item.value === event.target.value);
                          setApprovalReason(option?.value ?? "");
                        }}
                      >
                        <MenuItem value="" disabled>{t("Select a reason")}</MenuItem>
                        {approvalReasonOptions.map((option) => (
                          <MenuItem key={option.value} value={option.value}>{t(option.label)}</MenuItem>
                        ))}
                      </TextField>
                    </>
                  ) : null}
                  {action === "complete" ? (
                    <Alert severity="info">
                      {t("Independently verify the saved payment reference and approval reason before completing this withdrawal.")}
                    </Alert>
                  ) : null}
                  {action === "reject" ? (
                    <>
                      <Typography variant="subtitle2">{t("Rejection details")}</Typography>
                      <TextField
                        select
                        required
                        label={t("Rejection reason")}
                        value={rejectionReason}
                        onChange={(event) => {
                          const option = rejectionReasonOptions.find((item) => item.value === event.target.value);
                          setRejectionReason(option?.value ?? "");
                        }}
                      >
                        <MenuItem value="" disabled>{t("Select a reason")}</MenuItem>
                        {rejectionReasonOptions.map((option) => (
                          <MenuItem key={option.value} value={option.value}>{t(option.label)}</MenuItem>
                        ))}
                      </TextField>
                      {rejectionReason === "OTHER" ? (
                        <TextField
                          required
                          multiline
                          minRows={2}
                          label={t("Additional details")}
                          value={note}
                          onChange={(event) => setNote(event.target.value)}
                          inputProps={{ maxLength: 500 }}
                        />
                      ) : null}
                    </>
                  ) : null}
                  <Stack direction="row" spacing={1} flexWrap="wrap">
                    <Button
                      fullWidth
                      color={action === "reject" ? "error" : "primary"}
                      variant="contained"
                      disabled={mutation.isPending || actionIncomplete}
                      onClick={() => mutation.mutate()}
                    >
                      {mutation.isPending
                        ? t("Saving…")
                        : mutation.isError
                          ? t("Retry same request")
                          : action === "submitCompletion"
                            ? t("Submit for independent review")
                            : action === "complete"
                              ? t("Approve and complete")
                              : t("Reject and refund")}
                    </Button>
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
