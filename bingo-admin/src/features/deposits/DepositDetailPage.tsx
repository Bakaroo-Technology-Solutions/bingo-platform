import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Divider,
  MenuItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { useTranslation } from "react-i18next";
import { useNavigate, useParams } from "react-router-dom";
import { hasPermission, useSession } from "../../api/session";
import { approveDeposit, confirmDeposit, deposit, depositPaymentEvidence, rejectDeposit } from "../../api/admin";
import type {
  DepositApprovalReason,
  DepositClaimResponse,
  DepositPaymentEvidenceResponse,
  DepositRejectionReason,
} from "../../api/admin";
import { getFieldError, getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { AdminTablePage } from "../../components/AdminTablePage";
import { StatusState } from "../../components/StatusState";
import { translateAdminStatus } from "../../i18n";
import { formatDualCalendarDateTime } from "../../utils/ethiopianDateTime";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

type Decision = "APPROVE" | "REJECT";

const approvalReasons: Array<{ value: DepositApprovalReason; label: string }> = [
  { value: "PAYMENT_REFERENCE_CONFIRMED", label: "Payment reference confirmed" },
  { value: "PAYMENT_RECEIVED", label: "Payment received" },
  { value: "BANK_TRANSFER_CONFIRMED", label: "Bank transfer confirmed" },
  { value: "OTHER", label: "Other" },
];

const rejectionReasons: Array<{ value: DepositRejectionReason; label: string }> = [
  { value: "PAYMENT_REFERENCE_NOT_FOUND", label: "Payment reference not found" },
  { value: "PAYMENT_REFERENCE_MISMATCH", label: "Payment reference mismatch" },
  { value: "SENDER_PHONE_MISMATCH", label: "Sender phone mismatch" },
  { value: "AMOUNT_MISMATCH", label: "Amount mismatch" },
  { value: "PAYMENT_NOT_SETTLED", label: "Payment not settled" },
  { value: "DUPLICATE_OR_ALREADY_USED", label: "Duplicate or already used" },
  { value: "OTHER", label: "Other" },
];

function DetailSection({ title, items }: { title: string; items: Array<[string, string]> }) {
  return (
    <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2, minWidth: 0 }}>
      <CardContent>
        <Typography variant="h6" sx={{ mb: 1.5 }}>{title}</Typography>
        <Divider sx={{ mb: 2 }} />
        <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", sm: "repeat(2, minmax(0, 1fr))" }, gap: 2 }}>
          {items.map(([label, value]) => (
            <Box key={label} sx={{ minWidth: 0 }}>
              <Typography variant="caption" color="text.secondary">{label}</Typography>
              <Typography variant="body2" sx={{ overflowWrap: "anywhere", fontWeight: 500 }}>{value}</Typography>
            </Box>
          ))}
        </Box>
      </CardContent>
    </Card>
  );
}

function PaymentEvidenceComparison({
  claim,
  evidence,
  formatCurrency,
}: {
  claim: DepositClaimResponse;
  evidence: DepositPaymentEvidenceResponse;
  formatCurrency: (amount: number | string, currency: string) => string;
}) {
  const { t } = useTranslation();
  const maskPhone = (value: string | null) => value
    ? `***${value.replace(/\D/g, "").slice(-4)}`
    : t("Not available");
  const playerAmount = formatCurrency(claim.submittedCashAmount, claim.currency);
  const eventAmount = formatCurrency(evidence.amount, evidence.currency);
  const rows: Array<[string, string, string, string]> = [
    [t("Transaction reference"), claim.normalizedTelebirrReference, evidence.transactionReference ?? t("Not available"), t(evidence.matchingResult)],
    [t("Transfer amount"), playerAmount, eventAmount, t(evidence.matchingFailureReason === "AMOUNT_MISMATCH" ? "MISMATCH" : evidence.matchingResult === "EXACT" ? "MATCHED" : "NOT_CONFIRMED")],
    [t("Currency"), claim.currency, evidence.currency, t(evidence.matchingFailureReason === "CURRENCY_MISMATCH" ? "MISMATCH" : evidence.matchingResult === "EXACT" ? "MATCHED" : "NOT_CONFIRMED")],
    [t("Payer phone (masked)"), maskPhone(claim.playerPhoneNumber), evidence.payerPhoneMasked ?? t("Not available"), t(evidence.payerValidationStatus)],
    [
      t("Receiving account"),
      claim.receivingBankAccountId == null ? t("Not assigned") : `#${claim.receivingBankAccountId}`,
      `#${evidence.receivingAccountId}`,
      t(evidence.receivingAccountValidationStatus),
    ],
    [
      t("Transaction time"),
      claim.playerTransactionAt ? formatDualCalendarDateTime(claim.playerTransactionAt) : t("Not provided"),
      evidence.providerTransactionAt ? formatDualCalendarDateTime(evidence.providerTransactionAt) : t("Not available"),
      t(evidence.timestampValidationStatus === "NOT_PROVIDED"
        ? "Cannot compare"
        : evidence.timestampValidationStatus),
    ],
  ];

  return (
    <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2, minWidth: 0 }}>
      <CardContent>
        <Typography variant="h6" sx={{ mb: 1.5 }}>{t("Payment comparison")}</Typography>
        <Divider sx={{ mb: 2 }} />
        <Box sx={{ overflowX: "auto" }}>
          <Table size="small" aria-label={t("Player and gateway payment comparison")}>
            <TableHead><TableRow>
              <TableCell>{t("Field")}</TableCell>
              <TableCell>{t("Player submitted")}</TableCell>
              <TableCell>{t("Company received")}</TableCell>
              <TableCell>{t("Validation result")}</TableCell>
            </TableRow></TableHead>
            <TableBody>{rows.map(([field, playerValue, eventValue, result]) => (
              <TableRow key={field}>
                <TableCell>{field}</TableCell>
                <TableCell sx={{ overflowWrap: "anywhere" }}>{playerValue}</TableCell>
                <TableCell sx={{ overflowWrap: "anywhere" }}>{eventValue}</TableCell>
                <TableCell>{result}</TableCell>
              </TableRow>
            ))}</TableBody>
          </Table>
        </Box>
      </CardContent>
    </Card>
  );
}

export function DepositDetailPage() {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const navigate = useNavigate();
  const { depositId = "" } = useParams();
  const id = Number(depositId);
  const validId = Number.isInteger(id) && id > 0;
  const session = useSession();
  const queryClient = useQueryClient();
  const [decision, setDecision] = useState<Decision>("APPROVE");
  const [paymentReference, setPaymentReference] = useState("");
  const [approvalReason, setApprovalReason] = useState<DepositApprovalReason | "">("");
  const [rejectionReason, setRejectionReason] = useState<DepositRejectionReason | "">("");
  const detail = useQuery({
    queryKey: ["deposit", id],
    queryFn: () => deposit(id),
    enabled: validId,
  });
  const paymentEvidence = useQuery({
    queryKey: ["deposit-payment-evidence", id],
    queryFn: () => depositPaymentEvidence(id),
    enabled: validId,
  });
  const status = detail.data?.status;
  const requestApproval = status === "PENDING" || status === "REJECTED";
  const actionType = decision === "REJECT" ? "reject" : status === "COMPLETION_PENDING" ? "confirm" : "submit";
  const idempotency = useIdempotencyKey(validId ? `deposit-review:${id}:${actionType}` : undefined);
  const isApprovalMaker = detail.data?.approvalMakerUserId === session?.user.id;
  const isOpen = status === "PENDING" || status === "COMPLETION_PENDING";
  const canSubmitApproval = requestApproval &&
    hasPermission(session?.user, "FINANCE_DEPOSIT_APPROVAL_PREPARE");
  const canConfirmApproval = status === "COMPLETION_PENDING" &&
    hasPermission(session?.user, "FINANCE_DEPOSIT_CONFIRM") && !isApprovalMaker
    && detail.data?.sufficientVerificationEvidence === true;
  const canReject = isOpen && hasPermission(session?.user, "FINANCE_DEPOSIT_REJECT");
  const canAct = canSubmitApproval || canConfirmApproval || canReject;
  const refresh = async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["deposit", id] }),
      queryClient.invalidateQueries({ queryKey: ["deposits"] }),
      queryClient.invalidateQueries({ queryKey: ["dashboard"] }),
    ]);
  };
  const reviewMutation = useMutation({
    mutationFn: () => {
      if (!detail.data) throw new Error("Deposit details are unavailable.");
      const key = idempotency.getKey();
      if (decision === "REJECT") {
        if (!rejectionReason) throw new Error("Choose a reason for rejecting the deposit.");
        return rejectDeposit(id, { rejectionReason, idempotencyKey: key });
      }
      if (detail.data.status === "COMPLETION_PENDING") {
        if (!canConfirmApproval) throw new Error("An authorized finance approver must confirm this deposit.");
        return confirmDeposit(id, key);
      }
      if (!paymentReference.trim() || !approvalReason) {
        throw new Error("Enter the payment reference and approval reason.");
      }
      return approveDeposit(id, {
        paymentReference: paymentReference.trim(),
        approvalReason,
        idempotencyKey: key,
      });
    },
    onSuccess: async () => {
      idempotency.resetKey();
      setPaymentReference("");
      setApprovalReason("");
      setRejectionReason("");
      setDecision("APPROVE");
      await refresh();
    },
    onError: (error) => {
      if (!parseApiError(error).outcomeUnknown) idempotency.resetKey();
    },
  });

  if (!validId) {
    return (
      <AdminTablePage enabled={false}>
        <StatusState
          title={t("Unable to load deposits")}
          message={t("Something went wrong. Please try again.")}
          actionLabel={t("Back to deposits")}
          onAction={() => navigate("/deposits")}
        />
      </AdminTablePage>
    );
  }
  if (detail.isLoading) {
    return <AdminTablePage enabled={false}><StatusState title={t("Loading deposits")} loading /></AdminTablePage>;
  }
  if (detail.error || !detail.data) {
    return (
      <AdminTablePage enabled={false}>
        <StatusState
          title={t("Unable to load deposits")}
          message={t(getUserFacingErrorMessage(detail.error) ?? "Something went wrong. Please try again.")}
          actionLabel={t("Retry")}
          onAction={() => detail.refetch()}
        />
      </AdminTablePage>
    );
  }

  const depositClaim = detail.data;
  const paymentReferenceError = reviewMutation.error
    ? getFieldError(reviewMutation.error, "paymentReference")
    : undefined;
  const reviewErrorMessage = reviewMutation.error && !paymentReferenceError
    ? getUserFacingErrorMessage(reviewMutation.error)
    : undefined;
  const details: Array<[string, string]> = [
    [t("Player"), `${depositClaim.playerDisplayName || `${t("Player")} #${depositClaim.playerId}`} (#${depositClaim.playerId})`],
    [t("Phone number"), depositClaim.playerPhoneNumber ?? t("n/a")],
    [t("Submitted payment reference"), depositClaim.normalizedTelebirrReference],
    [t("Submission method"), t(depositClaim.submissionMethod ?? "MANUAL")],
    [t("Verification mode"), t(depositClaim.verificationMode ?? "MANUAL")],
    [t("Independent payment verification"), depositClaim.sufficientVerificationEvidence
      ? t("Verified statement evidence")
      : t("Verification required")],
    ...(depositClaim.verifiedBy != null
      ? [[t("Verified by"), `#${depositClaim.verifiedBy}`] as [string, string]]
      : []),
    ...(depositClaim.statementRecordedByUserId != null
      ? [[t("Statement recorded by"), `#${depositClaim.statementRecordedByUserId}`] as [string, string]]
      : []),
    [t("Submitted cash"), formatCurrency(depositClaim.submittedCashAmount, depositClaim.currency)],
    [t("Credit"), formatCurrency(depositClaim.calculatedCreditAmount, depositClaim.currency)],
    [t("Conversion rate"), String(depositClaim.conversionRateSnapshot)],
    [t("Submitted"), formatDualCalendarDateTime(depositClaim.submittedAt)],
    [t("Operation ID"), depositClaim.operationId],
    ...(depositClaim.approvalPaymentReference
      ? [[t("Payment reference"), depositClaim.approvalPaymentReference] as [string, string]]
      : []),
    ...(depositClaim.approvalReason
      ? [[t("Approval reason"), t(approvalReasons.find((reason) => reason.value === depositClaim.approvalReason)?.label ?? depositClaim.approvalReason)] as [string, string]]
      : []),
    ...(depositClaim.approvalMakerUserId != null
      ? [[t("Approval submitted by"), `#${depositClaim.approvalMakerUserId}`] as [string, string]]
      : []),
    ...(depositClaim.approvalSubmittedAt
      ? [[t("Approval submitted at"), formatDualCalendarDateTime(depositClaim.approvalSubmittedAt)] as [string, string]]
      : []),
    ...(depositClaim.reviewNote
      ? [[t("Rejection reason"), t(depositClaim.reviewNote)] as [string, string]]
      : []),
    ...(depositClaim.reviewedBy != null
      ? [[t("Reviewed by"), `#${depositClaim.reviewedBy}`] as [string, string]]
      : []),
    ...(depositClaim.reviewedAt
      ? [[t("Reviewed at"), formatDualCalendarDateTime(depositClaim.reviewedAt)] as [string, string]]
      : []),
    ...(depositClaim.paymentInstructions?.paymentInstructions
      ? [[t("Payment instructions"), depositClaim.paymentInstructions.paymentInstructions] as [string, string]]
      : []),
  ];
  const paymentEvidenceDetails = (evidence: DepositPaymentEvidenceResponse): Array<[string, string]> => [
    [t("Payment event"), evidence.eventIdentifier],
    [t("Payment provider"), evidence.paymentProvider],
    [t("Event type"), t(evidence.eventKind)],
    [t("Transaction direction"), t(evidence.transactionDirection)],
    [t("Match result"), t(evidence.matchingResult)],
    ...(evidence.matchingFailureReason
      ? [[t("Matching exception"), t(evidence.matchingFailureReason)] as [string, string]]
      : []),
    [t("Payment amount"), formatCurrency(evidence.amount, evidence.currency)],
    [t("Company transaction reference"), evidence.transactionReference ?? t("Not available")],
    [t("Payer phone (masked)"), evidence.payerPhoneMasked ?? t("Not available")],
    [t("Payer validation"), t(evidence.payerValidationStatus)],
    [t("Receiving account validation"), t(evidence.receivingAccountValidationStatus)],
    [t("Timestamp validation"), t(evidence.timestampValidationStatus === "NOT_PROVIDED"
      ? "Cannot compare"
      : evidence.timestampValidationStatus)],
    [t("Provider transaction time"), evidence.providerTransactionAt
      ? formatDualCalendarDateTime(evidence.providerTransactionAt)
      : t("n/a")],
    [t("SMS received"), evidence.smsReceivedAt ? formatDualCalendarDateTime(evidence.smsReceivedAt) : t("n/a")],
    [t("Backend received"), formatDualCalendarDateTime(evidence.backendReceivedAt)],
    [t("Payment verification"), t(evidence.verificationStatus)],
    [t("Settlement status"), t(evidence.settlementStatus)],
  ];
  const actionIncomplete = decision === "REJECT"
    ? !canReject || !rejectionReason || reviewMutation.isPending
    : depositClaim.status === "COMPLETION_PENDING"
      ? !canConfirmApproval || reviewMutation.isPending
      : !canSubmitApproval || !paymentReference.trim() || !approvalReason || reviewMutation.isPending;
  const actionLabel = decision === "REJECT"
    ? t("Reject deposit")
    : depositClaim.status === "COMPLETION_PENDING"
      ? t("Confirm approval and credit wallet")
      : t("Submit for independent confirmation");

  return (
    <AdminTablePage enabled={false}>
      <Stack spacing={2}>
        <AdminPageHeader
          title={`${t("Deposit details")} #${depositClaim.id}`}
          description={t("Review the payment reference and deposit decision before the wallet is credited.")}
          actions={<Button onClick={() => navigate("/deposits")}>← {t("Back to deposits")}</Button>}
          refresh={{ isFetching: detail.isFetching, failed: detail.isRefetchError, error: detail.error, onRefresh: () => detail.refetch() }}
        />
        {reviewErrorMessage ? (
          <Alert severity="error">
            {t(reviewErrorMessage)}
          </Alert>
        ) : null}
        {reviewMutation.isSuccess && decision === "APPROVE" && depositClaim.status === "PENDING" ? (
          <Alert severity="success">{t("Approval submitted. A different administrator must confirm before the player's wallet is credited.")}</Alert>
        ) : null}
        <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
          <CardContent>
            <Stack direction={{ xs: "column", sm: "row" }} justifyContent="space-between" alignItems={{ xs: "flex-start", sm: "center" }} spacing={1}>
              <Box>
                <Typography variant="overline" color="text.secondary">{t("Deposit credit")}</Typography>
                <Typography variant="h4" fontWeight={700}>{formatCurrency(depositClaim.calculatedCreditAmount, depositClaim.currency)}</Typography>
                <Typography variant="body2" color="text.secondary">
                  {depositClaim.playerDisplayName} · {depositClaim.playerPhoneNumber ?? `#${depositClaim.playerId}`}
                </Typography>
              </Box>
              <AdminStatusChip status={depositClaim.status} label={translateAdminStatus(depositClaim.status, t)} />
            </Stack>
          </CardContent>
        </Card>
        {depositClaim.verificationMode === "SMS_ASSISTED" ? (
          <Alert severity="warning">
            {t("SMS matching is supporting evidence only. Continue through the authorized deposit review; SMS does not verify payment or authorize wallet credit.")}
          </Alert>
        ) : null}
        {paymentEvidence.isError ? (
          <Alert severity="error" action={<Button color="inherit" size="small" onClick={() => paymentEvidence.refetch()}>{t("Retry")}</Button>}>
            {t("Payment matching evidence could not be loaded.")}
          </Alert>
        ) : null}
        {paymentEvidence.data?.map((evidence) => (
          <Stack key={evidence.paymentEventId} spacing={2}>
            <PaymentEvidenceComparison claim={depositClaim} evidence={evidence} formatCurrency={formatCurrency} />
            <DetailSection
              title={`${t("Gateway payment evidence")} #${evidence.paymentEventId}`}
              items={paymentEvidenceDetails(evidence)}
            />
          </Stack>
        ))}
        <Box sx={{
          display: "grid",
          gridTemplateColumns: { xs: "1fr", md: "minmax(0, 1fr) minmax(360px, 430px)" },
          gridTemplateAreas: { xs: '"action" "details"', md: '"details action"' },
          alignItems: "start",
          gap: 2,
        }}>
          <Stack spacing={2} sx={{ gridArea: "details", minWidth: 0 }}>
            <DetailSection title={t("Deposit details")} items={details} />
          </Stack>
          <Card elevation={0} sx={{ gridArea: "action", border: 1, borderColor: "divider", borderRadius: 2, position: { md: "sticky" }, top: { md: 16 } }}>
            <CardContent>
              <Typography variant="h6" sx={{ mb: 1.5 }}>{t("Review decision")}</Typography>
              <Divider sx={{ mb: 2 }} />
              {canAct ? (
                <Stack spacing={2}>
                  <TextField
                    select
                    label={t("Decision")}
                    value={decision}
                    onChange={(event) => {
                      setDecision(event.target.value === "REJECT" ? "REJECT" : "APPROVE");
                      reviewMutation.reset();
                    }}
                  >
                    <MenuItem value="APPROVE" disabled={depositClaim.status === "COMPLETION_PENDING" && !canConfirmApproval}>
                      {depositClaim.status === "COMPLETION_PENDING" ? t("Confirm approval") : t("Approve")}
                    </MenuItem>
                    <MenuItem value="REJECT" disabled={!canReject}>{t("Reject")}</MenuItem>
                  </TextField>
                  {decision === "APPROVE" && depositClaim.status === "COMPLETION_PENDING" ? (
                    <Alert severity="info">
                      {isApprovalMaker
                        ? t("You submitted this approval. A different administrator must confirm it.")
                        : t("Confirming will credit the player's wallet. Verify the recorded payment reference before continuing.")}
                    </Alert>
                  ) : null}
                  {decision === "APPROVE" && depositClaim.status !== "COMPLETION_PENDING" ? (
                    <>
                      <TextField
                        required
                        label={t("Payment reference")}
                        value={paymentReference}
                        error={Boolean(paymentReferenceError)}
                        helperText={paymentReferenceError ? t(paymentReferenceError) : undefined}
                        onChange={(event) => {
                          setPaymentReference(event.target.value);
                          if (reviewMutation.error) reviewMutation.reset();
                        }}
                        inputProps={{ maxLength: 120, autoComplete: "off" }}
                      />
                      <TextField
                        select
                        required
                        label={t("Approval reason")}
                        value={approvalReason}
                        onChange={(event) => setApprovalReason(event.target.value as DepositApprovalReason)}
                      >
                        <MenuItem value="" disabled>{t("Select a reason")}</MenuItem>
                        {approvalReasons.map((reason) => (
                          <MenuItem key={reason.value} value={reason.value}>{t(reason.label)}</MenuItem>
                        ))}
                      </TextField>
                    </>
                  ) : null}
                  {decision === "REJECT" ? (
                    <TextField
                      select
                      required
                      label={t("Rejection reason")}
                      value={rejectionReason}
                      onChange={(event) => setRejectionReason(event.target.value as DepositRejectionReason)}
                    >
                      <MenuItem value="" disabled>{t("Select a reason")}</MenuItem>
                      {rejectionReasons.map((reason) => (
                        <MenuItem key={reason.value} value={reason.value}>{t(reason.label)}</MenuItem>
                      ))}
                    </TextField>
                  ) : null}
                  <Button
                    variant="contained"
                    color={decision === "REJECT" ? "error" : "primary"}
                    disabled={actionIncomplete}
                    onClick={() => reviewMutation.mutate()}
                    fullWidth
                  >
                    {reviewMutation.isPending ? t("Saving…") : actionLabel}
                  </Button>
                </Stack>
              ) : (
                <Typography color="text.secondary">
                  {depositClaim.status === "COMPLETION_PENDING"
                    ? isApprovalMaker
                      ? t("You submitted this approval. A different administrator must confirm it.")
                      : t("Only an administrator can confirm this approval.")
                    : t("No actions available")}
                </Typography>
              )}
            </CardContent>
          </Card>
        </Box>
      </Stack>
    </AdminTablePage>
  );
}
