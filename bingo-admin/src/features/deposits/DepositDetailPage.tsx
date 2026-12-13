import { useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { Alert, Box, Button, Divider, MenuItem, Paper, Stack, TextField, Typography } from "@mui/material";
import { approveDeposit, deposit, depositReceivingAccounts, depositStatementEntries, reconcileDepositStatementEntry, rejectDeposit, remediateDepositReceivingAccount, verifyDeposit } from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { useSession } from "../../api/session";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { AdminTablePage } from "../../components/AdminTablePage";
import { StatusState } from "../../components/StatusState";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import { formatDualCalendarDateTime } from "../../utils/ethiopianDateTime";
import { translateAdminStatus } from "../../i18n";
import { maskPaymentReference } from "./depositReference";
import { SupportDepositVerification } from "./SupportDepositVerification";

const rejectionReasons = ["PAYMENT_REFERENCE_NOT_FOUND", "PAYMENT_REFERENCE_MISMATCH", "SENDER_PHONE_MISMATCH", "AMOUNT_MISMATCH", "PAYMENT_NOT_SETTLED", "DUPLICATE_OR_ALREADY_USED", "OTHER"];

export function DepositDetailPage() {
  const { t } = useTranslation();
  const { depositId = "" } = useParams();
  const id = Number(depositId);
  const navigate = useNavigate();
  const session = useSession();
  const queryClient = useQueryClient();
  const idempotency = useIdempotencyKey(`deposit-statement-${id}-${session?.user.id ?? "unknown"}`);
  const isAdmin = session?.user.roles.includes("ADMIN") ?? false;
  const isSupport = session?.user.roles.includes("SUPPORT") ?? false;
  const detail = useQuery({ queryKey: ["deposit", id], queryFn: () => deposit(id), enabled: Number.isInteger(id) && id > 0 });
  const bankAccounts = useQuery({ queryKey: ["deposit-receiving-accounts"], queryFn: depositReceivingAccounts });
  const [statementSearch, setStatementSearch] = useState("");
  const [statementPage, setStatementPage] = useState(0);
  const [selectedStatementEntryId, setSelectedStatementEntryId] = useState<number | "">("");
  const [selectedStatementRecorderId, setSelectedStatementRecorderId] = useState<number | null>(null);
  const statementEntries = useQuery({
    queryKey: ["deposit-statement-entries", id, statementSearch.trim(), statementPage],
    queryFn: () => depositStatementEntries(id, statementSearch.trim(), statementPage),
    enabled: detail.data != null && statementSearch.trim().length >= 4,
  });
  const [reference, setReference] = useState("");
  const [statementAmount, setStatementAmount] = useState("");
  const [statementDate, setStatementDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [statementAccountId, setStatementAccountId] = useState<number | "">("");
  const [remediationAccountId, setRemediationAccountId] = useState<number | "">("");
  const [remediationEvidence, setRemediationEvidence] = useState("");
  const [settlementState, setSettlementState] = useState("SETTLED");
  const [reason, setReason] = useState("");
  const [reviewNote, setReviewNote] = useState("");
  const [outcome, setOutcome] = useState<string | null>(null);
  const refresh = async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["deposit", id] }),
      queryClient.invalidateQueries({ queryKey: ["deposits"] }),
      queryClient.invalidateQueries({ queryKey: ["dashboard"] }),
    ]);
  };
  const reconcileMutation = useMutation({
    mutationFn: async () => {
      const key = idempotency.getKey();
      const eligible = (bankAccounts.data ?? []).filter((account) =>
        account.active && account.playerDepositsEnabled && account.currency === detail.data?.currency);
      const accountId = eligible.find((account) => account.id === statementAccountId)?.id
        ?? eligible.find((account) => account.id === detail.data?.receivingBankAccountId)?.id
        ?? eligible[0]?.id;
      if (!accountId) throw new Error("No eligible receiving account is available.");
      return reconcileDepositStatementEntry({
        receivingBankAccountId: accountId,
        transactionReference: reference.trim(),
        amount: statementAmount.trim(),
        currency: detail.data?.currency ?? "ETB",
        transactionDate: statementDate,
        settlementState,
      }, `${key}-statement`);
    },
    onSuccess: async (entry) => {
      idempotency.resetKey();
      setSelectedStatementEntryId(entry.id);
      setSelectedStatementRecorderId(entry.recordedByUserId);
      setStatementSearch(reference.trim());
      setStatementPage(0);
      await queryClient.invalidateQueries({ queryKey: ["deposit-statement-entries", id] });
    },
    onError: (error) => { if (!parseApiError(error).outcomeUnknown) idempotency.resetKey(); },
  });
  const verifyMutation = useMutation({
    mutationFn: () => {
      if (selectedStatementEntryId === "") throw new Error("Select a reconciled statement entry.");
      return verifyDeposit(id, selectedStatementEntryId, `${idempotency.getKey()}-verify`);
    },
    onSuccess: async (result) => { idempotency.resetKey(); setOutcome(result.outcome); await refresh(); },
    onError: (error) => { if (!parseApiError(error).outcomeUnknown) idempotency.resetKey(); },
  });
  const approveMutation = useMutation({
    mutationFn: () => approveDeposit(id, {
      reviewNote: reviewNote.trim(),
      idempotencyKey: idempotency.getKey(),
    }),
    onSuccess: async () => { idempotency.resetKey(); await refresh(); },
    onError: (error) => { if (!parseApiError(error).outcomeUnknown) idempotency.resetKey(); },
  });
  const rejectMutation = useMutation({
    mutationFn: () => rejectDeposit(id, { reviewNote: reason, idempotencyKey: idempotency.getKey() }),
    onSuccess: async () => { idempotency.resetKey(); await refresh(); },
    onError: (error) => { if (!parseApiError(error).outcomeUnknown) idempotency.resetKey(); },
  });
  const remediationMutation = useMutation({
    mutationFn: () => {
      if (remediationAccountId === "") throw new Error("Select a receiving account.");
      return remediateDepositReceivingAccount(id, remediationAccountId, remediationEvidence.trim(), idempotency.getKey());
    },
    onSuccess: async () => { idempotency.resetKey(); setRemediationEvidence(""); await refresh(); },
    onError: (error) => { if (!parseApiError(error).outcomeUnknown) idempotency.resetKey(); },
  });

  if (detail.isLoading) return <StatusState title={t("Loading deposits")} loading message={t("Fetching deposit queue")} />;
  if (detail.error || !detail.data) return <StatusState title={t("Unable to load deposits")} message={t(getUserFacingErrorMessage(detail.error) ?? "Something went wrong. Please try again.")} actionLabel={t("Retry")} onAction={() => detail.refetch()} />;
  const d = detail.data;
  const eligibleBankAccounts = (bankAccounts.data ?? []).filter((account) =>
    account.active && account.playerDepositsEnabled && account.currency === d.currency
      && (d.receivingBankAccountId == null || account.id === d.receivingBankAccountId));
  const selectedBankAccountId = eligibleBankAccounts.some((account) => account.id === statementAccountId)
    ? statementAccountId
    : eligibleBankAccounts.some((account) => account.id === d.receivingBankAccountId)
      ? d.receivingBankAccountId
      : eligibleBankAccounts[0]?.id ?? "";
  const open = d.status === "PENDING";
  const canAdminVerify = d.receivingBankAccountId != null && isAdmin && d.status === "REJECTED" && d.verifiedBy == null;
  const canSupportVerify = isSupport && !isAdmin && open && d.verifiedBy == null;
  const canVerify = canAdminVerify;
  const canApprove = isAdmin
    && d.verifiedBy != null
    && d.verifiedBy !== session?.user.id
    && (d.receivingBankAccountId != null || d.statementRecordedByUserId == null)
    && (d.statementRecordedByUserId == null || d.statementRecordedByUserId !== session?.user.id)
    && (open || (isAdmin && d.status === "REJECTED"));
  const verifiedByCurrentUser = d.verifiedBy != null && d.verifiedBy === session?.user.id;
  const canSupportReject = isSupport && !isAdmin && open;
  const canRemediate = isAdmin && d.receivingBankAccountId == null && d.verifiedBy == null && (open || d.status === "REJECTED");
  const anyError = remediationMutation.error ?? reconcileMutation.error ?? verifyMutation.error ?? approveMutation.error ?? rejectMutation.error;
  const lockEvidence = reconcileMutation.isPending || (reconcileMutation.isError && parseApiError(reconcileMutation.error).outcomeUnknown);
  const selectedEntryIsSearchResult = statementEntries.data?.content.some((entry) => entry.id === selectedStatementEntryId) ?? false;

  const details: Array<[string, string]> = [
    [t("Player"), `${d.playerDisplayName || `${t("Player")} #${d.playerId}`} (#${d.playerId})`],
    [t("Phone number"), d.playerPhoneNumber ?? t("n/a")],
    [t("Payment reference"), isSupport && !isAdmin ? maskPaymentReference(d.normalizedTelebirrReference) : d.normalizedTelebirrReference],
    [t("Submitted cash"), `${d.submittedCashAmount} ${d.currency}`],
    [t("Credit"), `${d.calculatedCreditAmount} ${d.currency}`],
    [t("Conversion rate"), d.conversionRateSnapshot],
    [t("Submitted"), formatDualCalendarDateTime(d.submittedAt)],
    [t("Operation ID"), d.operationId],
    [t("Verified by user #"), d.verifiedBy == null ? t("n/a") : String(d.verifiedBy)],
    [t("Verified at"), d.verifiedAt ? formatDualCalendarDateTime(d.verifiedAt) : t("n/a")],
    [t("Reviewed by"), d.reviewedBy == null ? t("n/a") : String(d.reviewedBy)],
    [t("Reviewed at"), d.reviewedAt ? formatDualCalendarDateTime(d.reviewedAt) : t("n/a")],
    [t("Review note"), d.reviewNote ?? t("n/a")],
  ];

  return <AdminTablePage><Stack spacing={2}>
    <AdminPageHeader title={`${t("Deposit details")} #${d.id}`} description={t("Review player deposit requests.")} />
    <Button onClick={() => navigate("/deposits")} sx={{ alignSelf: "flex-start", py: 0.25 }}>← {t("Back to deposits")}</Button>
    {anyError ? <Alert severity="error">{t(getUserFacingErrorMessage(anyError) ?? "Something went wrong. Please try again.")}</Alert> : null}
    {outcome && outcome !== "MATCHED" ? <Alert severity="warning">{t(outcome)}</Alert> : null}
    {verifyMutation.isSuccess && verifyMutation.data.outcome === "MATCHED" ? <Alert severity="info">{t("Payment reference matched. A different authorized staff member must approve this deposit.")}</Alert> : null}
    {reconcileMutation.isSuccess ? <Alert severity="info">{t("Statement evidence recorded. A different staff member must verify it.")}</Alert> : null}
    {approveMutation.isSuccess ? <Alert severity="success">{t("Deposit approved")}</Alert> : null}

    <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", md: "minmax(0, 1fr) 360px" }, alignItems: "start", gap: 2 }}>
      <Paper variant="outlined" sx={{ p: { xs: 2, sm: 2.5 }, minWidth: 0 }}>
        <Stack direction="row" alignItems="center" justifyContent="space-between" spacing={2} sx={{ mb: 2 }}>
          <Typography variant="h6">{t("Deposit details")}</Typography>
          <AdminStatusChip status={d.status} label={translateAdminStatus(d.status, t)} size="small" />
        </Stack>
        <Divider sx={{ mb: 2 }} />
        <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", sm: "repeat(2, minmax(0, 1fr))" }, columnGap: 3, rowGap: 1.75 }}>
          {details.map(([label, value]) => <Box key={label} sx={{ minWidth: 0 }}>
            <Typography variant="caption" color="text.secondary">{label}</Typography>
            <Typography variant="body2" sx={{ overflowWrap: "anywhere", fontWeight: 500 }}>{value}</Typography>
          </Box>)}
          {d.paymentInstructions?.paymentInstructions ? <Box sx={{ gridColumn: { sm: "1 / -1" } }}>
            <Typography variant="caption" color="text.secondary">{t("Payment instructions")}</Typography>
            <Typography variant="body2">{d.paymentInstructions.paymentInstructions}</Typography>
          </Box> : null}
        </Box>
      </Paper>

      {(canSupportVerify || canVerify || canApprove || canRemediate || (verifiedByCurrentUser && isAdmin) || canSupportReject) ? <Paper variant="outlined" sx={{ p: 2.5, position: { md: "sticky" }, top: 96 }}>
        <Stack spacing={2}>
          <Box>
            <Typography variant="h6">{t("Deposit actions")}</Typography>
            <Typography variant="body2" color="text.secondary">
              {canSupportVerify
                ? t("Enter the bank payment reference. If it matches the player's submitted reference, the deposit is credited automatically.")
                : canAdminVerify
                  ? t("Review the rejected payment reference. Another authorized administrator must approve a match.")
                  : t("Verify the payment reference first. A different authorized staff member must approve a match before the wallet is credited.")}
            </Typography>
          </Box>
          {canSupportVerify ? <SupportDepositVerification depositId={id} /> : null}
          {canRemediate ? <>
            <Alert severity="warning">{t("This claim has no linked company Telebirr account. Link one after reviewing supporting evidence.")}</Alert>
            <TextField select label={t("Receiving account")} value={remediationAccountId} onChange={(e) => setRemediationAccountId(Number(e.target.value))} required fullWidth>
              {(bankAccounts.data ?? []).filter((account) => account.currency === d.currency).map((account) =>
                <MenuItem key={account.id} value={account.id}>{account.bankName} · {account.maskedAccountNumber} · {account.active ? t("Active") : t("Inactive")}</MenuItem>)}
            </TextField>
            <TextField label={t("Supporting evidence record reference")} value={remediationEvidence} onChange={(e) => setRemediationEvidence(e.target.value)} required fullWidth inputProps={{ maxLength: 120, autoComplete: "off" }} />
            <Button variant="outlined" disabled={remediationMutation.isPending || remediationAccountId === "" || !remediationEvidence.trim()} onClick={() => { idempotency.resetKey(); remediationMutation.reset(); remediationMutation.mutate(); }} fullWidth>
              {t("Bind receiving account with evidence")}
            </Button>
          </> : null}
          {canVerify ? <>
            <Alert severity="info">{t("Record the settled transaction from the bank statement. A player receipt or typed reference alone is not payment evidence.")}</Alert>
            {eligibleBankAccounts.length === 0 ? <Alert severity="warning">{t("No active receiving bank accounts are enabled for deposits.")}</Alert> : null}
            <TextField select label={t("Receiving account")} value={selectedBankAccountId} onChange={(e) => setStatementAccountId(Number(e.target.value))} required fullWidth disabled={lockEvidence}>
              {eligibleBankAccounts.map((account) =>
                <MenuItem key={account.id} value={account.id}>{account.bankName} · {account.maskedAccountNumber}</MenuItem>)}
            </TextField>
            <TextField label={t("Bank statement transaction reference")} value={reference} onChange={(e) => setReference(e.target.value)} autoComplete="off" required fullWidth disabled={lockEvidence} inputProps={{ maxLength: 120 }} />
            <Button size="small" onClick={() => { setSelectedStatementEntryId(""); setSelectedStatementRecorderId(null); setStatementSearch(reference.trim()); setStatementPage(0); }} disabled={reference.trim().length < 4}>{t("Search reconciled statement entries")}</Button>
            {statementSearch.trim().length >= 4 ? <>
              <TextField select label={t("Reconciled statement entry")} value={selectedEntryIsSearchResult ? selectedStatementEntryId : ""} onChange={(e) => { const entryId = Number(e.target.value); setSelectedStatementEntryId(entryId); setSelectedStatementRecorderId(statementEntries.data?.content.find((entry) => entry.id === entryId)?.recordedByUserId ?? null); }} fullWidth>
                {(statementEntries.data?.content ?? []).map((entry) => (
                  <MenuItem key={entry.id} value={entry.id}>
                    #{entry.id} · {entry.transactionReference} · {entry.amount} {entry.currency} · {entry.transactionDate} · {t("Recorded by user #")}{entry.recordedByUserId}
                  </MenuItem>
                ))}
              </TextField>
              {statementEntries.data?.totalPages && statementEntries.data.totalPages > 1 ? <Stack direction="row" justifyContent="space-between">
                <Button disabled={statementPage === 0} onClick={() => setStatementPage((page) => page - 1)}>{t("Previous")}</Button>
                <Typography variant="caption">{statementPage + 1} / {statementEntries.data.totalPages}</Typography>
                <Button disabled={statementPage + 1 >= statementEntries.data.totalPages} onClick={() => setStatementPage((page) => page + 1)}>{t("Next")}</Button>
              </Stack> : null}
            </> : null}
            <TextField label={t("Statement amount")} type="number" value={statementAmount} onChange={(e) => setStatementAmount(e.target.value)} required fullWidth disabled={lockEvidence} inputProps={{ min: "0.01", step: "0.01" }} />
            <TextField label={t("Transaction date")} type="date" value={statementDate} onChange={(e) => setStatementDate(e.target.value)} required fullWidth disabled={lockEvidence} InputLabelProps={{ shrink: true }} />
            <TextField select label={t("Settlement status")} value={settlementState} onChange={(e) => setSettlementState(e.target.value)} fullWidth disabled={lockEvidence}>
              {["SETTLED", "PENDING", "REVERSED"].map((status) => <MenuItem key={status} value={status}>{t(status)}</MenuItem>)}
            </TextField>
            <Button variant="contained" disabled={!reference.trim() || !statementAmount || !eligibleBankAccounts.length || !statementDate || reconcileMutation.isPending || bankAccounts.isLoading || bankAccounts.isError} onClick={() => { if (!reconcileMutation.isError || !parseApiError(reconcileMutation.error).outcomeUnknown) idempotency.resetKey(); reconcileMutation.reset(); reconcileMutation.mutate(); }} fullWidth>
              {reconcileMutation.isPending ? t("Recording statement evidence…") : reconcileMutation.isError && parseApiError(reconcileMutation.error).outcomeUnknown ? t("Retry recording with the same key") : t("Record statement evidence")}
            </Button>
            {selectedStatementEntryId !== "" ? <>
              {selectedStatementRecorderId === session?.user.id ? <Alert severity="info">{t("You recorded this statement entry. A different staff member must verify the claim.")}</Alert> : null}
              <Button variant="outlined" disabled={verifyMutation.isPending || selectedStatementRecorderId === session?.user.id} onClick={() => { if (!verifyMutation.isError || !parseApiError(verifyMutation.error).outcomeUnknown) idempotency.resetKey(); verifyMutation.reset(); verifyMutation.mutate(); }} fullWidth>
                {verifyMutation.isPending ? t("Verifying…") : t("Verify selected statement entry")}
              </Button>
            </> : null}
          </> : null}
          {canApprove ? <>
            <TextField label={t("Review note")} value={reviewNote} onChange={(e) => setReviewNote(e.target.value)} required fullWidth multiline minRows={3} inputProps={{ maxLength: 500 }} />
            <Button variant="contained" disabled={approveMutation.isPending || !reviewNote.trim()} onClick={() => { idempotency.resetKey(); approveMutation.reset(); verifyMutation.reset(); setOutcome(null); approveMutation.mutate(); }} fullWidth>
              {approveMutation.isPending ? t("Approving…") : t("Approve and credit deposit")}
            </Button>
          </> : null}
          {verifiedByCurrentUser && isAdmin ? <Alert severity="info">{t("You verified this deposit. A different authorized staff member must approve it.")}</Alert> : null}
          {canSupportReject ? <>
            <Divider />
            <Typography variant="subtitle2">{t("Reject deposit")}</Typography>
            <TextField select label={t("Rejection reason")} value={reason} onChange={(e) => setReason(e.target.value)} required fullWidth>
              {rejectionReasons.map((item) => <MenuItem key={item} value={item}>{t(item)}</MenuItem>)}
            </TextField>
            <Button color="error" variant="outlined" disabled={!reason || rejectMutation.isPending} onClick={() => { idempotency.resetKey(); rejectMutation.mutate(); }} fullWidth>{t("Reject")}</Button>
          </> : null}
        </Stack>
      </Paper> : null}
    </Box>
  </Stack></AdminTablePage>;
}
