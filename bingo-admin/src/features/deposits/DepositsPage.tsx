import { AdminActionButton } from "../../components/AdminActionButton";
import { formatDualCalendarDateTime, formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useTranslation } from "react-i18next";
import {
  keepPreviousData,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import {
  Alert,
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  MenuItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Tooltip,
  Typography,
} from "@mui/material";
import type { DepositClaimResponse } from "../../api/admin";
import {
  approveDeposit,
  deposits,
  rejectDeposit,
} from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { StatusState } from "../../components/StatusState";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { AdminTablePage } from "../../components/AdminTablePage";
import { ListRefreshButton, ListRefreshError } from "../../components/ListRefreshButton";
import { usePrivateListSearch } from "../../components/usePrivateListSearch";
import { useListSessionState } from "../../components/useListSessionState";
import { useSession } from "../../api/session";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import { translateAdminStatus } from "../../i18n";
import { maskPaymentReference } from "./depositReference";
import { SupportDepositVerification } from "./SupportDepositVerification";

const statusOptions = [
  "PENDING",
  "APPROVED",
  "REJECTED",
] as const;
const finalDepositStatuses = new Set(["APPROVED", "REJECTED"]);
const rejectionReasons = ["PAYMENT_REFERENCE_NOT_FOUND", "PAYMENT_REFERENCE_MISMATCH", "SENDER_PHONE_MISMATCH", "AMOUNT_MISMATCH", "PAYMENT_NOT_SETTLED", "DUPLICATE_OR_ALREADY_USED", "OTHER"];

function displayedDepositStatus(status: string, t: (key: string) => string): string {
  return translateAdminStatus(status, t);
}

function canVerifyDeposit(
  deposit: DepositClaimResponse,
  currentUserId: number | undefined,
  isAdmin: boolean,
  isSupport: boolean,
): boolean {
  const supportReferenceMatch = isSupport && !isAdmin && deposit.status === "PENDING";
  const adminRecheck = isAdmin && deposit.receivingBankAccountId != null && deposit.status === "REJECTED";
  return (deposit.verifiedBy == null && (supportReferenceMatch || adminRecheck))
    || (supportReferenceMatch && deposit.verifiedBy === currentUserId);
}

function canApproveDeposit(
  deposit: DepositClaimResponse,
  currentUserId: number | undefined,
  isAdmin: boolean,
): boolean {
  const statusCanBeApproved = deposit.status === "PENDING" || (isAdmin && deposit.status === "REJECTED");
  return isAdmin
    && statusCanBeApproved
    && deposit.verifiedBy != null
    && deposit.verifiedBy !== currentUserId
    && (deposit.receivingBankAccountId != null || deposit.statementRecordedByUserId == null)
    && (deposit.statementRecordedByUserId == null || deposit.statementRecordedByUserId !== currentUserId);
}

export function DepositsPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const authSession = useSession();
  const queryClient = useQueryClient();
  const [searchParams] = useSearchParams();
  const [query, setQuery] = usePrivateListSearch("deposits");
  const [status, setStatus] = useListSessionState(
    "deposits:status",
    () =>
      statusOptions.find((option) => option === searchParams.get("status")) ??
      "",
  );
  const [page, setPage] = useListSessionState("deposits:page", 0);
  const [pageSize, setPageSize] = useListSessionState("deposits:size", 20);
  const normalizedQuery = query.trim();
  const depositsQuery = useQuery({
    queryKey: ["deposits", normalizedQuery, status, page, pageSize],
    queryFn: () =>
      deposits(
        page,
        pageSize,
        normalizedQuery || undefined,
        status || undefined,
      ),
    placeholderData: keepPreviousData,
  });
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [detailsDeposit, setDetailsDeposit] =
    useState<DepositClaimResponse | null>(null);
  const [verificationDepositId, setVerificationDepositId] = useState<number | null>(null);
  const [comment, setComment] = useState("");
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [mode, setMode] = useState<"APPROVE" | "REJECT">("APPROVE");
  const idempotency = useIdempotencyKey();
  const isAdmin = authSession?.user.roles.includes("ADMIN") ?? false;
  const isSupport = authSession?.user.roles.includes("SUPPORT") ?? false;
  const canApproveDeposits = isAdmin;
  const canRejectDeposits = isSupport && !isAdmin;
  const displayPaymentReference = (reference: string) =>
    isSupport && !isAdmin ? maskPaymentReference(reference) : reference;

  useEffect(() => {
    if (searchParams.has("status"))
      setStatus(
        statusOptions.find((option) => option === searchParams.get("status")) ??
          "",
      );
  }, [searchParams, setStatus]);

  const actionMutation = useMutation({
    mutationFn: async () => {
      if (selectedId == null) {
        throw new Error("Missing deposit id");
      }
      if (mode === "APPROVE") {
        return approveDeposit(selectedId, {
          reviewNote: comment.trim(),
          idempotencyKey: idempotency.getKey(),
        });
      }
      return rejectDeposit(selectedId, {
        reviewNote: comment.trim(),
        idempotencyKey: idempotency.getKey(),
      });
    },
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["deposits"] });
      await queryClient.invalidateQueries({ queryKey: ["dashboard"] });
      idempotency.resetKey();
      setComment("");
      setConfirmOpen(false);
      setSelectedId(null);
    },
    onError: (error) => {
      if (!parseApiError(error).outcomeUnknown) idempotency.resetKey();
    },
  });
  const actionOutcomeUnknown =
    actionMutation.isError &&
    parseApiError(actionMutation.error).outcomeUnknown;
  if (depositsQuery.isLoading) {
    return (
      <StatusState
        title={t("Loading deposits")}
        loading
        message={t("Fetching deposit queue")}
      />
    );
  }

  if (depositsQuery.error && !depositsQuery.data) {
    return (
      <StatusState
        title={t("Unable to load deposits")}
        message={t(
          getUserFacingErrorMessage(depositsQuery.error) ??
            "Something went wrong. Please try again.",
        )}
        actionLabel={t("Retry")}
        onAction={() => depositsQuery.refetch()}
      />
    );
  }

  return (
    <AdminTablePage>
      <Stack spacing={3}>
        <Stack direction={{ xs: "column", md: "row" }} spacing={1.5} alignItems={{ xs: "stretch", md: "center" }}>
          <TextField
            label={t("Search deposit, player, payment reference, or operation")}
            value={query}
            onChange={(event) => {
              setQuery(event.target.value);
              setPage(0);
            }}
            fullWidth
            sx={{ flex: 1, minWidth: { md: 260 } }}
          />
          <TextField
            select
            label={t("Status")}
            value={status}
            onChange={(event) => {
              setStatus(event.target.value);
              setPage(0);
            }}
            sx={{ minWidth: { xs: "100%", md: 200 } }}
          >
            <MenuItem value="">{t("All statuses")}</MenuItem>
            {statusOptions.map((option) => (
              <MenuItem key={option} value={option}>
                {translateAdminStatus(option, t)}
              </MenuItem>
            ))}
          </TextField>
          <ListRefreshButton
            refreshing={depositsQuery.isFetching}
            onRefresh={() => depositsQuery.refetch()}
          />
        </Stack>

        {depositsQuery.isRefetchError ? (
          <ListRefreshError
            retrying={depositsQuery.isFetching}
            error={depositsQuery.error}
            onRetry={() => depositsQuery.refetch()}
          />
        ) : null}

        {depositsQuery.isFetching && !depositsQuery.isLoading ? (
          <Alert severity="info">{t("Updating deposit results...")}</Alert>
        ) : null}
        <Box sx={{ overflowX: "auto" }}>
          <Table size="small" aria-label={t("deposit reviews table")}>
            <TableHead>
              <TableRow>
                <TableCell>{t("Deposit")}</TableCell>
                <TableCell>{t("Player")}</TableCell>
                <TableCell>{t("Phone number")}</TableCell>
                <TableCell>{t("Payment reference")}</TableCell>
                <TableCell align="right">{t("Submitted cash")}</TableCell>
                <TableCell align="right">{t("Credit")}</TableCell>
                <TableCell>{t("Status")}</TableCell>
                <TableCell>{t("Submitted")}</TableCell>
                <TableCell>{t("Review note")}</TableCell>
                <TableCell align="right">{t("Actions")}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {(depositsQuery.data?.content ?? []).map((deposit) => (
                <TableRow
                  key={deposit.id}
                  hover
                  data-testid={`deposit-row-${deposit.id}`}
                >
                  <TableCell>
                    <Stack spacing={0.25}>
                      <Button
                        data-testid={`deposit-details-${deposit.id}`}
                        aria-label={deposit.operationId}
                        onClick={() => setDetailsDeposit(deposit)}
                        sx={{
                          alignSelf: "flex-start",
                          minWidth: 0,
                          p: 0,
                          fontWeight: 600,
                          textTransform: "none",
                          textDecoration: "underline",
                        }}
                      >
                        {deposit.operationId}
                      </Button>
                    </Stack>
                  </TableCell>
                  <TableCell>
                    <Stack spacing={0.25}>
                      <Typography fontWeight={600}>
                        {deposit.playerDisplayName ||
                          t("Player details unavailable")}
                      </Typography>
                    </Stack>
                  </TableCell>
                  <TableCell>{deposit.playerPhoneNumber ?? t("n/a")}</TableCell>
                  <TableCell>
                    {displayPaymentReference(
                      deposit.normalizedTelebirrReference,
                    )}
                  </TableCell>
                  <TableCell align="right">
                    {deposit.submittedCashAmount} {deposit.currency}
                  </TableCell>
                  <TableCell align="right">
                    {deposit.calculatedCreditAmount}
                  </TableCell>
                  <TableCell>
                    <AdminStatusChip
                      status={deposit.status}
                      label={displayedDepositStatus(deposit.status, t)}
                      size="small"
                    />
                    {deposit.status === "PENDING" && deposit.verifiedBy == null ? (
                      <Typography
                        variant="caption"
                        display="block"
                        color="warning.main"
                      >
                        {t("Awaiting payment reference verification")}
                      </Typography>
                    ) : null}
                    {deposit.verifiedBy != null ? (
                      <Typography
                        variant="caption"
                        display="block"
                        color="text.secondary"
                      >
                        {t("Verified by user #")}
                        {deposit.verifiedBy}
                      </Typography>
                    ) : null}
                  </TableCell>
                  <TableCell>
                    {formatEthiopianDateTime(deposit.submittedAt)}
                  </TableCell>
                  <TableCell>{deposit.reviewNote ?? t("n/a")}</TableCell>
                  <TableCell align="right">
                    <Stack
                      direction="row"
                      spacing={1}
                      justifyContent="flex-end"
                    >
                      {finalDepositStatuses.has(deposit.status) ? (
                        <Button size="small" disabled>
                          {displayedDepositStatus(deposit.status, t)}
                        </Button>
                      ) : null}
                      {canApproveDeposits &&
                      (deposit.status === "PENDING" || (isAdmin && deposit.status === "REJECTED")) ? (
                        <Tooltip
                          title={
                            deposit.verifiedBy == null
                              ? t(
                                  "A matching player-submitted payment reference is required before approval.",
                                )
                              : deposit.verifiedBy === authSession?.user.id
                                ? t("A different authorized staff member must approve this verified deposit.")
                                : deposit.status === "REJECTED" && !isAdmin
                                  ? t("An administrator must approve a verified rejected deposit.")
                                  : ""
                          }
                        >
                          <span>
                            <AdminActionButton action="approve"
                              data-testid={`deposit-approve-${deposit.id}`}
                              size="small"
                              disabled={
                                !canApproveDeposit(deposit, authSession?.user.id, isAdmin)
                              }
                              onClick={() => {
                                idempotency.resetKey();
                                actionMutation.reset();
                                setComment("");
                                setMode("APPROVE");
                                setSelectedId(deposit.id);
                                setConfirmOpen(true);
                              }}
                            >
                              {t("Approve")}
                            </AdminActionButton>
                          </span>
                        </Tooltip>
                      ) : null}
                      {canVerifyDeposit(deposit, authSession?.user.id, isAdmin, isSupport) ? (
                        <AdminActionButton action="review"
                          data-testid={`deposit-verify-${deposit.id}`}
                          size="small"
                          onClick={() => {
                            if (isSupport && !isAdmin) {
                              setVerificationDepositId(deposit.id);
                            } else {
                              navigate(`/deposits/${deposit.id}`);
                            }
                          }}
                        >
                          {t("Verify deposit")}
                        </AdminActionButton>
                      ) : null}
                      {canRejectDeposits && deposit.status === "PENDING" ? (
                        <AdminActionButton action="reject"
                          data-testid={`deposit-reject-${deposit.id}`}
                          size="small"
                          disabled={
                            deposit.status !== "PENDING"
                          }
                          onClick={() => {
                            idempotency.resetKey();
                            actionMutation.reset();
                            setComment("");
                            setMode("REJECT");
                            setSelectedId(deposit.id);
                            setConfirmOpen(true);
                          }}
                        >
                          {t("Reject")}
                        </AdminActionButton>
                      ) : null}
                    </Stack>
                  </TableCell>
                </TableRow>
              ))}
              {depositsQuery.data && depositsQuery.data.content.length === 0 ? (
                <TableRow>
                  <TableCell colSpan={10}>
                    <Alert severity="info">
                      {t("No deposits match the current search and filters.")}
                    </Alert>
                  </TableCell>
                </TableRow>
              ) : null}
            </TableBody>
          </Table>
        </Box>

        <AdminTablePagination
          component="div"
          dataLoaded={!!depositsQuery.data}
          count={depositsQuery.data?.totalElements ?? 0}
          page={page}
          onPageChange={(_, nextPage) => setPage(nextPage)}
          rowsPerPage={pageSize}
          onRowsPerPageChange={(event) => {
            setPageSize(Number(event.target.value));
            setPage(0);
          }}
          rowsPerPageOptions={[10, 20, 50]}
        />

        <Dialog
          open={detailsDeposit != null}
          onClose={() => setDetailsDeposit(null)}
          fullWidth
          maxWidth="sm"
        >
          <DialogTitle>
            {detailsDeposit
              ? `${t("Deposit details")} #${detailsDeposit.id}`
              : t("Deposit details")}
          </DialogTitle>
          <DialogContent>
            {detailsDeposit ? (
              <Stack spacing={1.5} sx={{ pt: 1 }}>
                {[
                  [t("Status"), displayedDepositStatus(detailsDeposit.status, t)],
                  [t("Operation ID"), detailsDeposit.operationId],
                  [
                    t("Player"),
                    `${detailsDeposit.playerDisplayName || `${t("Player")} #${detailsDeposit.playerId}`} (#${detailsDeposit.playerId})`,
                  ],
                  [
                    t("Phone number"),
                    detailsDeposit.playerPhoneNumber ?? t("n/a"),
                  ],
                  [
                    t("Payment reference"),
                    displayPaymentReference(
                      detailsDeposit.normalizedTelebirrReference,
                    ),
                  ],
                  [
                    t("Submitted cash"),
                    `${detailsDeposit.submittedCashAmount} ${detailsDeposit.currency}`,
                  ],
                  [t("Conversion rate"), detailsDeposit.conversionRateSnapshot],
                  [
                    t("Credit"),
                    `${detailsDeposit.calculatedCreditAmount} ${detailsDeposit.currency}`,
                  ],
                  [
                    t("Submitted"),
                    formatDualCalendarDateTime(detailsDeposit.submittedAt),
                  ],
                  [
                    t("Verified by user #"),
                    detailsDeposit.verifiedBy == null
                      ? t("n/a")
                      : String(detailsDeposit.verifiedBy),
                  ],
                  [
                    t("Verified at"),
                    detailsDeposit.verifiedAt
                      ? formatDualCalendarDateTime(detailsDeposit.verifiedAt)
                      : t("n/a"),
                  ],
                  [
                    t("Reviewed by"),
                    detailsDeposit.reviewedBy == null
                      ? t("n/a")
                      : String(detailsDeposit.reviewedBy),
                  ],
                  [
                    t("Reviewed at"),
                    detailsDeposit.reviewedAt
                      ? formatDualCalendarDateTime(detailsDeposit.reviewedAt)
                      : t("n/a"),
                  ],
                  [t("Review note"), detailsDeposit.reviewNote ?? t("n/a")],
                  [
                    t("Payment instructions"),
                    detailsDeposit.paymentInstructions?.paymentInstructions ??
                      t("n/a"),
                  ],
                ].map(([label, value]) => (
                  <Box key={label}>
                    <Typography variant="caption" color="text.secondary">
                      {label}
                    </Typography>
                    <Typography sx={{ overflowWrap: "anywhere" }}>
                      {value}
                    </Typography>
                  </Box>
                ))}
              </Stack>
            ) : null}
            {detailsDeposit && detailsDeposit.verifiedBy === authSession?.user.id ? (
              <Alert severity="info">
                {isAdmin
                  ? t("You verified this deposit. A different authorized staff member must approve it.")
                  : t("The payment reference matched. The deposit will be credited automatically.")}
              </Alert>
            ) : detailsDeposit && detailsDeposit.verifiedBy == null ? (
              <Alert severity="info">
                {t("A matching payment reference must be verified before approval.")}
              </Alert>
            ) : null}
          </DialogContent>
          <DialogActions>
            {detailsDeposit &&
            finalDepositStatuses.has(detailsDeposit.status) ? (
              <Button disabled>
                {displayedDepositStatus(detailsDeposit.status, t)}
              </Button>
            ) : null}
            {detailsDeposit &&
            (canApproveDeposits || canRejectDeposits) &&
            (detailsDeposit.status === "PENDING" || (isAdmin && detailsDeposit.status === "REJECTED")) ? (
              <>
                {canApproveDeposits ? <Button
                  variant="contained"
                  disabled={
                    !canApproveDeposit(detailsDeposit, authSession?.user.id, isAdmin)
                  }
                  onClick={() => {
                    idempotency.resetKey();
                    actionMutation.reset();
                    setComment("");
                    setMode("APPROVE");
                    setSelectedId(detailsDeposit.id);
                    setDetailsDeposit(null);
                    setConfirmOpen(true);
                  }}
                >
                  {t("Approve")}
                </Button> : null}
                {canRejectDeposits && detailsDeposit.status === "PENDING" ? <Button
                  color="error"
                  disabled={
                    detailsDeposit.status !== "PENDING"
                  }
                  onClick={() => {
                    idempotency.resetKey();
                    actionMutation.reset();
                    setComment("");
                    setMode("REJECT");
                    setSelectedId(detailsDeposit.id);
                    setDetailsDeposit(null);
                    setConfirmOpen(true);
                  }}
                >
                  {t("Reject")}
                </Button> : null}
              </>
            ) : null}
            {detailsDeposit &&
            canVerifyDeposit(detailsDeposit, authSession?.user.id, isAdmin, isSupport) ? (
              <Button
                variant="outlined"
                onClick={() => {
                  const depositId = detailsDeposit.id;
                  setDetailsDeposit(null);
                  if (isSupport && !isAdmin) {
                    setVerificationDepositId(depositId);
                  } else {
                    navigate(`/deposits/${depositId}`);
                  }
                }}
              >
                {t("Verify deposit")}
              </Button>
            ) : null}
            <Button onClick={() => setDetailsDeposit(null)}>
              {t("Close")}
            </Button>
          </DialogActions>
        </Dialog>

        <Dialog
          open={verificationDepositId != null}
          onClose={() => setVerificationDepositId(null)}
          fullWidth
          maxWidth="sm"
        >
          <DialogTitle>{t("Verify and deposit")}</DialogTitle>
          <DialogContent>
            {verificationDepositId != null
              ? <SupportDepositVerification
                depositId={verificationDepositId}
                onApproved={() => {
                  setVerificationDepositId(null);
                  void depositsQuery.refetch();
                }}
              />
              : null}
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setVerificationDepositId(null)}>{t("Close")}</Button>
          </DialogActions>
        </Dialog>

        <Dialog
          open={confirmOpen}
          onClose={() =>
            !actionOutcomeUnknown &&
            !actionMutation.isPending &&
            setConfirmOpen(false)
          }
          fullWidth
          maxWidth="sm"
        >
          <DialogTitle>
            {mode === "APPROVE" ? t("Approve deposit") : t("Reject deposit")}
          </DialogTitle>
          <DialogContent>
            <Stack spacing={2} sx={{ pt: 1 }}>
              {actionMutation.isError ? (
                <Alert severity="error">
                  {t(
                    getUserFacingErrorMessage(actionMutation.error) ??
                      "Something went wrong. Please try again.",
                  )}
                </Alert>
              ) : null}
              <TextField
                select={mode === "REJECT"}
                label={t("Review note")}
                value={comment}
                onChange={(event) => setComment(event.target.value)}
                disabled={actionOutcomeUnknown}
                fullWidth
                multiline={mode === "APPROVE"}
                minRows={mode === "APPROVE" ? 3 : undefined}
                required
              >
                {mode === "REJECT" ? rejectionReasons.map((item) => (
                  <MenuItem key={item} value={item}>{t(item)}</MenuItem>
                )) : null}
              </TextField>
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button
              onClick={() => setConfirmOpen(false)}
              disabled={actionOutcomeUnknown || actionMutation.isPending}
            >
              {t("Cancel")}
            </Button>
            <Button
              color={mode === "REJECT" ? "error" : "primary"}
              variant="contained"
              onClick={() => actionMutation.mutate()}
              disabled={!comment.trim() || actionMutation.isPending}
            >
              {actionOutcomeUnknown
                ? t("Retry same decision")
                : mode === "APPROVE"
                  ? t("Approve")
                  : t("Reject")}
            </Button>
          </DialogActions>
        </Dialog>
      </Stack>
    </AdminTablePage>
  );
}
