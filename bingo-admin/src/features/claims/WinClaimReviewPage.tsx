import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  Grid,
  MenuItem,
  Paper,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { useState, type ReactNode } from "react";
import { Link as RouterLink, useNavigate, useParams } from "react-router-dom";
import {
  adminSessionDetail,
  adminTicketDetail,
  adminWinClaimDetail,
  approveWinClaim,
  rejectWinClaim,
  sessionDraws,
} from "../../api/admin";
import type {
  DrawEventResponse,
  GameSessionResponse,
  TicketResponse,
} from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { AdminTablePage } from "../../components/AdminTablePage";
import { StatusState } from "../../components/StatusState";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { translateAdminStatus, translateAdminValue } from "../../i18n";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import { hasPermission, useSession } from "../../api/session";
import {
  EntitlementReferenceDialog,
  type EntitlementReference,
} from "../prizeEntitlements/EntitlementReferenceDialog";
import { useTranslation } from "react-i18next";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";

type Decision = "APPROVE" | "REJECT";

function ReviewField({ label, children }: { label: string; children: ReactNode }) {
  return (
    <Grid item xs={12} sm={6}>
      <Typography variant="caption" color="text.secondary">
        {label}
      </Typography>
      <Typography component="div" variant="body2" sx={{ overflowWrap: "anywhere" }}>
        {children ?? "—"}
      </Typography>
    </Grid>
  );
}

function ReviewSection({
  title,
  children,
}: {
  title: string;
  children: ReactNode;
}) {
  return (
    <Card variant="outlined">
      <CardContent>
        <Typography variant="h6" component="h2" sx={{ mb: 1.5 }}>
          {title}
        </Typography>
        <Divider sx={{ mb: 2 }} />
        {children}
      </CardContent>
    </Card>
  );
}

function formatDate(value: string | null | undefined, unavailable: string) {
  return value ? formatEthiopianDateTime(value) : unavailable;
}

export function WinClaimReviewPage() {
  const { t } = useTranslation();
  const authSession = useSession();
  const formatCurrency = useAdminCurrencyFormatter();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { claimId: claimIdParam } = useParams();
  const claimId = Number(claimIdParam);
  const validClaimId = Number.isSafeInteger(claimId) && claimId > 0;
  const claimQuery = useQuery({
    queryKey: ["win-claim", claimId],
    queryFn: () => adminWinClaimDetail(claimId),
    enabled: validClaimId,
  });
  const claim = claimQuery.data;
  const sessionQuery = useQuery({
    queryKey: ["session-detail", claim?.sessionId],
    queryFn: () => adminSessionDetail(claim!.sessionId),
    enabled: claim != null,
  });
  const ticketQuery = useQuery({
    queryKey: ["ticket-detail", claim?.ticketId],
    queryFn: () => adminTicketDetail(claim!.ticketId),
    enabled: claim != null,
  });
  const drawsQuery = useQuery({
    queryKey: ["session-draws", claim?.sessionId],
    queryFn: () => sessionDraws(claim!.sessionId),
    enabled: claim != null,
  });
  const [dialogOpen, setDialogOpen] = useState(false);
  const [decision, setDecision] = useState<Decision>("APPROVE");
  const [reviewNote, setReviewNote] = useState("");
  const [completedDecision, setCompletedDecision] = useState<Decision | null>(null);
  const [approvedEntitlementId, setApprovedEntitlementId] = useState<number | null>(null);
  const [reference, setReference] = useState<EntitlementReference | null>(null);
  const idempotency = useIdempotencyKey(
    validClaimId ? `win-claim-review:${claimId}` : undefined,
  );

  const detailsReady =
    sessionQuery.isSuccess && ticketQuery.isSuccess && drawsQuery.isSuccess;
  const canApprove =
    detailsReady &&
    hasPermission(authSession?.user, "GAME_CLAIM_APPROVE") &&
    claim?.status === "PENDING_REVIEW" &&
    claim.serverValidationPassed &&
    claim.prizeCreditEnabled;
  const canReject =
    hasPermission(authSession?.user, "GAME_CLAIM_REJECT") &&
    detailsReady &&
    (claim?.status === "PENDING_REVIEW" ||
      claim?.status === "FAILED_SERVER_VALIDATION");
  const actionMutation = useMutation({
    mutationFn: () => {
      if (!claim || !reviewNote.trim()) {
        throw new Error(t("A review note is required."));
      }
      const request = {
        reviewNote: reviewNote.trim(),
        idempotencyKey: idempotency.getKey(decision),
      };
      return decision === "APPROVE"
        ? approveWinClaim(claim.id, request)
        : rejectWinClaim(claim.id, request);
    },
    onSuccess: async (result) => {
      setCompletedDecision(decision);
      setApprovedEntitlementId(
        decision === "APPROVE" ? result.entitlementId ?? null : null,
      );
      setDialogOpen(false);
      setReviewNote("");
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["win-claim", claimId] }),
        queryClient.invalidateQueries({ queryKey: ["win-claims"] }),
        queryClient.invalidateQueries({ queryKey: ["dashboard"] }),
      ]);
      idempotency.resetKey();
    },
    onError: (error) => {
      if (!parseApiError(error).outcomeUnknown) idempotency.resetKey();
    },
  });
  const outcomeUnknown =
    actionMutation.isError && parseApiError(actionMutation.error).outcomeUnknown;

  const openDecisionDialog = (nextDecision: Decision) => {
    actionMutation.reset();
    setDecision(nextDecision);
    setReviewNote("");
    setDialogOpen(true);
  };

  if (!validClaimId) {
    return (
      <AdminTablePage>
        <StatusState
          title={t("Claim not found")}
          message={t("This claim number is invalid.")}
          actionLabel={t("Back to claims")}
          onAction={() => navigate("/claims")}
        />
      </AdminTablePage>
    );
  }

  if (claimQuery.isLoading) {
    return (
      <AdminTablePage>
        <StatusState title={t("Loading claim review")} loading />
      </AdminTablePage>
    );
  }

  if (claimQuery.isError || !claim) {
    return (
      <AdminTablePage>
        <StatusState
          title={t("Unable to load claim")}
          message={t(
            getUserFacingErrorMessage(claimQuery.error) ??
              "This claim is no longer available.",
          )}
          actionLabel={t("Back to claims")}
          onAction={() => navigate("/claims")}
        />
      </AdminTablePage>
    );
  }

  const session: GameSessionResponse | undefined = sessionQuery.data;
  const ticket: TicketResponse | undefined = ticketQuery.data;
  const draws: DrawEventResponse[] = drawsQuery.data ?? [];
  const drawsThroughClaim = draws
    .filter((draw) => draw.sequenceNo <= claim.drawSequenceSnapshot)
    .sort((left, right) => left.sequenceNo - right.sequenceNo);
  const calledNumbers = new Set(claim.calledNumbersSnapshot);
  const unavailable = t("Not available");

  return (
    <AdminTablePage>
      <Stack spacing={2.5}>
        <AdminPageHeader
          title={`${t("Review claim")} #${claim.id}`}
          description={t(
            "Review the player, ticket, draw history, and session details before deciding.",
          )}
          actions={
            <Button component={RouterLink} to="/claims" variant="outlined">
              {t("Back to claims")}
            </Button>
          }
        />

        {completedDecision ? (
          <Alert severity="success" action={
            approvedEntitlementId != null ? (
              <Button
                color="inherit"
                size="small"
                onClick={() => setReference({ kind: "entitlement", id: approvedEntitlementId })}
              >
                {t("View prize entitlement #")}{approvedEntitlementId}
              </Button>
            ) : null
          }>
            {completedDecision === "APPROVE"
              ? t("Claim approved and the prize was credited to the player's transferable wallet balance.")
              : t("Claim rejected successfully.")}
          </Alert>
        ) : null}

        {!claim.serverValidationPassed ? (
          <Alert severity="warning">
            {claim.serverValidationMessage ??
              t("Server validation failed; this claim cannot be approved.")}
          </Alert>
        ) : null}
        {!claim.prizeCreditEnabled && claim.status === "PENDING_REVIEW" ? (
          <Alert severity="warning">
            {t("Prize credits are suspended. This claim cannot be approved until an Admin resumes crediting.")}
          </Alert>
        ) : null}

        {sessionQuery.isLoading || ticketQuery.isLoading || drawsQuery.isLoading ? (
          <Alert severity="info">{t("Loading game and ticket details...")}</Alert>
        ) : null}
        {sessionQuery.isError || ticketQuery.isError || drawsQuery.isError ? (
          <Alert severity="error">
            {t("Some game or ticket details could not be loaded. Refresh before deciding.")}
          </Alert>
        ) : null}

        <Grid container spacing={2}>
          <Grid item xs={12} lg={6}>
            <ReviewSection title={t("Claim and player")}>
              <Grid container spacing={1.5}>
                <ReviewField label={t("Claim number")}>{claim.operationId}</ReviewField>
                <ReviewField label={t("Status")}>
                  <AdminStatusChip
                    status={claim.status}
                    label={translateAdminStatus(claim.status, t)}
                    size="small"
                  />
                </ReviewField>
                <ReviewField label={t("Player")}>
                  {claim.claimantDisplayName ?? unavailable} (#{claim.claimantId})
                </ReviewField>
                <ReviewField label={t("Claim source")}>
                  {claim.playerInitiated
                    ? t("Player initiated")
                    : t("Automatically submitted by the system")}
                </ReviewField>
                <ReviewField label={t("Phone")}>
                  {claim.claimantPhoneNumber ?? unavailable}
                </ReviewField>
                <ReviewField label={t("Submitted")}>
                  {formatDate(claim.createdAt, unavailable)}
                </ReviewField>
                <ReviewField label={t("Claimed pattern")}>
                  {translateAdminValue(claim.claimedPattern, t)}
                </ReviewField>
                {claim.prizeAmount != null ? (
                  <ReviewField label={t("Claim payout")}>
                    {formatCurrency(claim.prizeAmount, claim.prizeCurrency ?? session?.currency ?? "ETB")}
                  </ReviewField>
                ) : null}
                <ReviewField label={t("Draw sequence at claim")}>
                  {claim.drawSequenceSnapshot}
                </ReviewField>
                <ReviewField label={t("Winning draw sequence")}>
                  {claim.winningDrawSequence ?? unavailable}
                </ReviewField>
                <ReviewField label={t("Server validation")}>
                  <Chip
                    size="small"
                    variant="outlined"
                    color={claim.serverValidationPassed ? "success" : "error"}
                    label={claim.serverValidationPassed ? t("Passed") : t("Failed")}
                  />
                </ReviewField>
                <ReviewField label={t("Validation code")}>
                  {claim.serverValidationCode ?? unavailable}
                </ReviewField>
                <ReviewField label={t("Validation message")}>
                  {claim.serverValidationMessage ?? unavailable}
                </ReviewField>
                <ReviewField label={t("Previous review note")}>
                  {claim.reviewNote ?? t("No review note")}
                </ReviewField>
                <ReviewField label={t("Claim evidence")}>
                  {claim.evidenceJson ?? unavailable}
                </ReviewField>
              </Grid>
            </ReviewSection>
          </Grid>

          <Grid item xs={12} lg={6}>
            <ReviewSection title={t("Game session")}>
              {session ? (
                <>
                  <Grid container spacing={1.5}>
                    <ReviewField label={t("Session")}>
                      {session.sessionName} (#{session.id})
                    </ReviewField>
                    <ReviewField label={t("Room")}>
                      {session.roomName} (#{session.roomId})
                    </ReviewField>
                    <ReviewField label={t("Session status")}>
                      {translateAdminStatus(session.state, t)}
                    </ReviewField>
                    <ReviewField label={t("Scheduled start")}>
                      {formatDate(session.scheduledStartAt, unavailable)}
                    </ReviewField>
                    <ReviewField label={t("Started")}>
                      {formatDate(session.startedAt, unavailable)}
                    </ReviewField>
                    <ReviewField label={t("Ended")}>
                      {formatDate(session.endedAt, unavailable)}
                    </ReviewField>
                    <ReviewField label={t("Ticket price")}>
                      {formatCurrency(session.ticketPrice, session.currency)}
                    </ReviewField>
                    <ReviewField label={t("Prize percentage")}>
                      {session.prizePercentage}%
                    </ReviewField>
                    <ReviewField label={t("Tickets / capacity")}>
                      {session.ticketCount} / {session.sessionCapacity}
                    </ReviewField>
                    <ReviewField label={t("Draw count")}>{session.drawCount}</ReviewField>
                  </Grid>
                  <Typography variant="subtitle2" sx={{ mt: 2, mb: 1 }}>
                    {t("Configured prizes")}
                  </Typography>
                  <Stack spacing={0.5}>
                    {session.configuredPrizes.map((prize, index) => (
                      <Typography key={`${prize.prizeType}-${index}`} variant="body2">
                        {translateAdminValue(prize.prizeType, t)} — {formatCurrency(prize.amount, session.currency)}
                      </Typography>
                    ))}
                    {session.configuredPrizes.length === 0 ? (
                      <Typography variant="body2" color="text.secondary">{t("No prizes configured.")}</Typography>
                    ) : null}
                  </Stack>
                  <Typography variant="subtitle2" sx={{ mt: 2, mb: 1 }}>
                    {t("Calculated prize pools")}
                  </Typography>
                  <Stack spacing={0.5}>
                    {(session.actualPrizePools ?? []).map((prize, index) => (
                      <Typography key={`${prize.prizeType}-${index}`} variant="body2">
                        {translateAdminValue(prize.prizeType, t)} — {formatCurrency(prize.amount, session.currency)}
                      </Typography>
                    ))}
                    {(session.actualPrizePools ?? []).length === 0 ? (
                      <Typography variant="body2" color="text.secondary">{t("Not available")}</Typography>
                    ) : null}
                  </Stack>
                  {session.funding ? (
                    <>
                      <Typography variant="subtitle2" sx={{ mt: 2, mb: 1 }}>
                        {t("Game funding")}
                      </Typography>
                      <Grid container spacing={1.5}>
                        <ReviewField label={t("Ticket sales")}>
                          {formatCurrency(session.funding.ticketSalesRevenue, session.currency)}
                        </ReviewField>
                        <ReviewField label={t("Prize liability")}>
                          {formatCurrency(session.funding.prizeLiability, session.currency)}
                        </ReviewField>
                        <ReviewField label={t("Cost reserve")}>
                          {formatCurrency(session.funding.costReserve, session.currency)}
                        </ReviewField>
                        <ReviewField label={t("Funded")}>
                          {session.funding.funded ? t("Yes") : t("No")}
                        </ReviewField>
                      </Grid>
                    </>
                  ) : null}
                </>
              ) : null}
            </ReviewSection>
          </Grid>

          <Grid item xs={12} lg={6}>
            <ReviewSection title={t("Ticket card")}>
              {ticket ? (
                <>
                  <Grid container spacing={1.5} sx={{ mb: 2 }}>
                    <ReviewField label={t("Ticket")}>
                      {ticket.publicTicketCode} (#{ticket.id})
                    </ReviewField>
                    <ReviewField label={t("Ticket owner")}>
                      #{ticket.ownerId} {ticket.ownerId === claim.claimantId ? `· ${t("Matches claimant")}` : `· ${t("Does not match claimant")}`}
                    </ReviewField>
                    <ReviewField label={t("Purchased")}>
                      {formatDate(ticket.purchasedAt, unavailable)}
                    </ReviewField>
                    <ReviewField label={t("Winning pattern")}>
                      {translateAdminValue(claim.claimedPattern, t)}
                    </ReviewField>
                  </Grid>
                  <Box sx={{ overflowX: "auto" }}>
                    <Table size="small" aria-label={t("Bingo ticket numbers")} sx={{ maxWidth: 420 }}>
                      <TableHead>
                        <TableRow>
                          {"BINGO".split("").map((letter) => (
                            <TableCell key={letter} align="center">{letter}</TableCell>
                          ))}
                        </TableRow>
                      </TableHead>
                      <TableBody>
                        {ticket.grid.map((row, rowIndex) => (
                          <TableRow key={rowIndex}>
                            {row.map((number, columnIndex) => {
                              const called = calledNumbers.has(number);
                              return (
                                <TableCell key={`${rowIndex}-${columnIndex}`} align="center" sx={{ p: 0.5 }}>
                                  <Box
                                    sx={{
                                      display: "grid",
                                      placeItems: "center",
                                      minWidth: 42,
                                      minHeight: 42,
                                      borderRadius: 1,
                                      fontWeight: 700,
                                      color: called ? "success.contrastText" : "text.primary",
                                      bgcolor: called ? "success.main" : "background.default",
                                    }}
                                  >
                                    {number === 0 ? t("FREE") : number}
                                  </Box>
                                </TableCell>
                              );
                            })}
                          </TableRow>
                        ))}
                      </TableBody>
                    </Table>
                  </Box>
                  <Typography variant="caption" color="text.secondary">
                    {t("Highlighted numbers were called before the claim was submitted.")}
                  </Typography>
                </>
              ) : null}
            </ReviewSection>
          </Grid>

          <Grid item xs={12} lg={6}>
            <ReviewSection title={t("Draw history through claim")}>
              <Typography variant="body2" color="text.secondary" sx={{ mb: 1.5 }}>
                {t("Numbers submitted with the claim")}: {claim.calledNumbersSnapshot.join(", ") || t("None")}
              </Typography>
              {drawsThroughClaim.length ? (
                <Paper variant="outlined" sx={{ maxHeight: 360, overflow: "auto" }}>
                  <Table size="small" stickyHeader aria-label={t("Draw history")}>
                    <TableHead>
                      <TableRow>
                        <TableCell>{t("Sequence")}</TableCell>
                        <TableCell>{t("Number")}</TableCell>
                        <TableCell>{t("Drawn at")}</TableCell>
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {drawsThroughClaim.map((draw) => (
                        <TableRow key={draw.id}>
                          <TableCell>{draw.sequenceNo}</TableCell>
                          <TableCell>{draw.numberDrawn}</TableCell>
                          <TableCell>{formatDate(draw.drawnAt, unavailable)}</TableCell>
                        </TableRow>
                      ))}
                    </TableBody>
                  </Table>
                </Paper>
              ) : (
                <Alert severity="info">{t("No draw history was available at the time of this claim.")}</Alert>
              )}
            </ReviewSection>
          </Grid>
        </Grid>

        {claim.status !== "PENDING_REVIEW" &&
        claim.status !== "FAILED_SERVER_VALIDATION" ? (
          <Alert severity="info">
            {t("This claim has already been reviewed.")}
          </Alert>
        ) : null}

        <Stack direction={{ xs: "column", sm: "row" }} spacing={1} justifyContent="flex-end">
          {hasPermission(authSession?.user, "GAME_CLAIM_REJECT") ? (
            <Button
              color="error"
              variant="outlined"
              disabled={!canReject || actionMutation.isPending}
              onClick={() => openDecisionDialog("REJECT")}
            >
              {t("Reject")}
            </Button>
          ) : null}
          <Button
            variant="contained"
            disabled={!canApprove || actionMutation.isPending}
            onClick={() => openDecisionDialog("APPROVE")}
          >
            {t("Approve")}
          </Button>
        </Stack>

        <Dialog
          open={dialogOpen}
          onClose={() => !outcomeUnknown && !actionMutation.isPending && setDialogOpen(false)}
          fullWidth
          maxWidth="sm"
        >
          <DialogTitle>
            {decision === "APPROVE" ? t("Approve claim") : t("Reject claim")}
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
              {decision === "APPROVE" ? (
                <>
                  <Alert severity="info">
                    {t("Approval credits the verified prize amount atomically to the player's transferable wallet balance.")}
                  </Alert>
                  <TextField
                    select
                    label={t("Validation note")}
                    value={reviewNote}
                    onChange={(event) => {
                      setReviewNote(event.target.value);
                      actionMutation.reset();
                    }}
                    disabled={outcomeUnknown || actionMutation.isPending}
                    fullWidth
                    required
                  >
                    <MenuItem value="" disabled>{t("Select a validation note")}</MenuItem>
                    <MenuItem value={t("Ticket ownership and claim details were verified.")}>
                      {t("Ticket ownership and claim details were verified.")}
                    </MenuItem>
                    <MenuItem value={t("The winning pattern was confirmed against the draw history.")}>
                      {t("The winning pattern was confirmed against the draw history.")}
                    </MenuItem>
                    <MenuItem value={t("Claim evidence and game records were reviewed.")}>
                      {t("Claim evidence and game records were reviewed.")}
                    </MenuItem>
                  </TextField>
                </>
              ) : null}
              {decision === "REJECT" ? (
                <TextField
                  select
                  label={t("Rejection reason")}
                  value={reviewNote}
                  onChange={(event) => {
                    setReviewNote(event.target.value);
                    actionMutation.reset();
                  }}
                  disabled={outcomeUnknown || actionMutation.isPending}
                  fullWidth
                  required
                >
                  <MenuItem value="" disabled>{t("Select a rejection reason")}</MenuItem>
                  <MenuItem value={t("Ticket does not belong to the claimant.")}>
                    {t("Ticket does not belong to the claimant.")}
                  </MenuItem>
                  <MenuItem value={t("Claimed pattern does not match the ticket.")}>
                    {t("Claimed pattern does not match the ticket.")}
                  </MenuItem>
                  <MenuItem value={t("Claimed numbers do not match the recorded draw history.")}>
                    {t("Claimed numbers do not match the recorded draw history.")}
                  </MenuItem>
                  <MenuItem value={t("Claim was submitted after the winning draw sequence.")}>
                    {t("Claim was submitted after the winning draw sequence.")}
                  </MenuItem>
                  <MenuItem value={t("The claim failed server-side win validation.")}>
                    {t("The claim failed server-side win validation.")}
                  </MenuItem>
                  <MenuItem value={t("Insufficient evidence to validate the claim.")}>
                    {t("Insufficient evidence to validate the claim.")}
                  </MenuItem>
                </TextField>
              ) : null}
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button
              onClick={() => setDialogOpen(false)}
              disabled={outcomeUnknown || actionMutation.isPending}
            >
              {t("Cancel")}
            </Button>
            <Button
              color={decision === "REJECT" ? "error" : "primary"}
              variant="contained"
              onClick={() => actionMutation.mutate()}
              disabled={
                !reviewNote.trim() ||
                (decision === "APPROVE" ? !canApprove : !canReject) ||
                actionMutation.isPending
              }
            >
              {outcomeUnknown ? t("Retry same decision") : t("Confirm")}
            </Button>
          </DialogActions>
        </Dialog>
        <EntitlementReferenceDialog
          reference={reference}
          onClose={() => setReference(null)}
        />
      </Stack>
    </AdminTablePage>
  );
}
