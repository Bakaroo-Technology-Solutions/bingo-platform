import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useTranslation } from "react-i18next";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { Link as RouterLink, useSearchParams } from "react-router-dom";
import {
  Alert,
  Box,
  Button,
  Chip,
  Link,
  MenuItem,
  Stack,
  Tab,
  Tabs,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { keepPreviousData } from "@tanstack/react-query";
import { expireUnclaimedWin, unclaimedWins, winClaims } from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { StatusState } from "../../components/StatusState";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { AdminTablePage } from "../../components/AdminTablePage";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { translateAdminStatus, translateAdminValue } from "../../i18n";
import { usePrivateListSearch } from "../../components/usePrivateListSearch";
import { useListSessionState } from "../../components/useListSessionState";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";
import {
  EntitlementReferenceDialog,
  type EntitlementReference,
} from "../prizeEntitlements/EntitlementReferenceDialog";

const statusOptions = [
  "PENDING_REVIEW",
  "APPROVED",
  "REJECTED",
  "FAILED_SERVER_VALIDATION",
  "EXPIRED",
  "VOID",
] as const;
const patternOptions = [
  "LINE",
  "TWO_LINES",
  "FOUR_CORNERS",
  "POSTAGE_STAMP",
  "X_SHAPE",
  "T_SHAPE",
  "L_SHAPE",
  "OUTER_FRAME",
  "FULL_HOUSE",
  "HORIZONTAL_LINE",
  "VERTICAL_LINE",
  "DIAGONAL_LINES",
  "LINE_TOUCHING_FREE",
  "LINE_NOT_TOUCHING_FREE",
  "NON_CROSSING_LINES",
  "SQUARE",
  "RECTANGLE",
  "SMALL_X",
  "SMALL_T",
  "SMALL_CROSS",
  "BIG_T",
  "BIG_Z",
  "BIG_H",
  "BIG_L",
  "BIG_U",
  "HALF_HOUSE",
  "BIG_O",
  "CORNER_BALLS",
] as const;

export function ClaimsPage() {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const queryClient = useQueryClient();
  const [searchParams] = useSearchParams();
  const [query, setQuery] = usePrivateListSearch("claims");
  const [activeTab, setActiveTab] = useState<"claims" | "unclaimed">("claims");
  const [status, setStatus] = useListSessionState(
    "claims:status",
    () =>
      statusOptions.find((option) => option === searchParams.get("status")) ??
      "",
  );
  const [pattern, setPattern] = useListSessionState("claims:pattern", "");
  const [validation, setValidation] = useListSessionState(
    "claims:validation",
    "",
  );
  const [page, setPage] = useListSessionState("claims:page", 0);
  const [pageSize, setPageSize] = useListSessionState("claims:size", 20);
  const normalizedQuery = query.trim();
  const claimsQuery = useQuery({
    queryKey: [
      "win-claims",
      normalizedQuery,
      status,
      pattern,
      validation,
      page,
      pageSize,
    ],
    queryFn: () =>
      winClaims(
        page,
        pageSize,
        normalizedQuery || undefined,
        status || undefined,
        pattern || undefined,
        validation === "" ? undefined : validation === "true",
      ),
    placeholderData: keepPreviousData,
  });
  const unclaimedQuery = useQuery({ queryKey: ["unclaimed-wins"], queryFn: unclaimedWins });
  const [reference, setReference] = useState<EntitlementReference | null>(null);
  const [dispositionReason, setDispositionReason] = useState("");
  const dispositionKeys = useRef(new Map<string, string>());

  useEffect(() => {
    if (searchParams.has("status"))
      setStatus(
        statusOptions.find((option) => option === searchParams.get("status")) ??
          "",
      );
  }, [searchParams, setStatus]);

  const expireMutation = useMutation({
    mutationFn: ({ ticketId, pattern, reason }: { ticketId: number; pattern: string; reason: string }) => {
      const key = `${ticketId}:${pattern}`;
      const requestKey = dispositionKeys.current.get(key) ?? crypto.randomUUID();
      dispositionKeys.current.set(key, requestKey);
      return expireUnclaimedWin(ticketId, pattern, reason, requestKey);
    },
    onSuccess: async (_, variables) => {
      dispositionKeys.current.delete(`${variables.ticketId}:${variables.pattern}`);
      setDispositionReason("");
      await queryClient.invalidateQueries({ queryKey: ["unclaimed-wins"] });
    },
    onError: (error) => {
      if (!parseApiError(error).outcomeUnknown) dispositionKeys.current.clear();
    },
  });
  return (
    <AdminTablePage>
      <Stack spacing={3}>
        <AdminPageHeader
          title={t("Win claims")}
          description={t(
            "Review the server-validated claim. Approving it credits the verified prize amount to the player's wallet.",
          )}
          refresh={{
            isFetching:
              activeTab === "claims"
                ? claimsQuery.isFetching
                : unclaimedQuery.isFetching,
            failed:
              activeTab === "claims"
                ? claimsQuery.isRefetchError
                : unclaimedQuery.isRefetchError,
            error:
              activeTab === "claims"
                ? claimsQuery.error
                : unclaimedQuery.error,
            onRefresh: () =>
              activeTab === "claims"
                ? claimsQuery.refetch()
                : unclaimedQuery.refetch(),
          }}
        />

        <Tabs
          value={activeTab}
          onChange={(_, value: "claims" | "unclaimed") => setActiveTab(value)}
          variant="scrollable"
          scrollButtons="auto"
          aria-label={t("Win claims")}
        >
          <Tab
            id="claims-tab-review"
            aria-controls="claims-panel-review"
            value="claims"
            label={t("Win claims")}
          />
          <Tab
            id="claims-tab-unclaimed"
            aria-controls="claims-panel-unclaimed"
            value="unclaimed"
            label={t("Unclaimed eligible wins")}
          />
        </Tabs>

        <Box
          role="tabpanel"
          id="claims-panel-unclaimed"
          aria-labelledby="claims-tab-unclaimed"
          hidden={activeTab !== "unclaimed"}
        >
          <Typography variant="h6" sx={{ mb: 1 }}>{t("Unclaimed eligible wins")}</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>
            {t("Winning tickets are evaluated and submitted automatically after committed draws. Do not record an expired disposition while automatic claim processing or historical recovery is incomplete.")}
          </Typography>
          <TextField size="small" label={t("Expired win disposition reason")} value={dispositionReason} onChange={(event) => setDispositionReason(event.target.value)} sx={{ mb: 1, minWidth: 320 }} />
          {unclaimedQuery.isLoading ? (
            <StatusState title={t("Loading unclaimed wins")} loading />
          ) : null}
          {unclaimedQuery.isError ? <Alert severity="error">{t("Unable to load unclaimed wins.")}</Alert> : null}
          {unclaimedQuery.data?.length === 0 ? <Alert severity="info">{t("There are no unclaimed eligible wins.")}</Alert> : null}
          {unclaimedQuery.data?.length ? <Table size="small"><TableHead><TableRow>
            <TableCell>{t("Session")}</TableCell><TableCell>{t("Player")}</TableCell><TableCell>{t("Ticket")}</TableCell>
            <TableCell>{t("Pattern")}</TableCell><TableCell>{t("Result")}</TableCell><TableCell align="right">{t("Prize amount")}</TableCell><TableCell>{t("Claim deadline")}</TableCell><TableCell>{t("Disposition")}</TableCell>
          </TableRow></TableHead><TableBody>{unclaimedQuery.data.map((win) => <TableRow key={`${win.ticketId}-${win.pattern}`}>
            <TableCell>{win.sessionName} (#{win.sessionId})</TableCell><TableCell>{win.playerName} (#{win.playerId})</TableCell>
            <TableCell>{win.ticketCode}</TableCell><TableCell>{translateAdminValue(win.pattern, t)}</TableCell>
            <TableCell>{t(win.resultStatus === "PROVISIONAL" ? "Provisional (draw in progress)" : win.resultStatus === "ACTIONABLE" ? "Eligible win (session closed)" : "Blocked: automatic processing is incomplete or the claim deadline is unavailable")}</TableCell>
            <TableCell align="right">{formatCurrency(win.prizeAmount, win.currency)}</TableCell><TableCell>{win.claimDeadline ? formatEthiopianDateTime(win.claimDeadline) : t("Available after session closure")}</TableCell>
            <TableCell><Button size="small" color="error" disabled={win.resultStatus !== "ACTIONABLE" || expireMutation.isPending || !dispositionReason.trim() || !win.claimDeadline || Date.parse(win.claimDeadline) > Date.now()} onClick={() => expireMutation.mutate({ ticketId: win.ticketId, pattern: win.pattern, reason: dispositionReason.trim() })}>{t("Record expired disposition")}</Button></TableCell>
          </TableRow>)}</TableBody></Table> : null}
        </Box>

        <Box
          role="tabpanel"
          id="claims-panel-review"
          aria-labelledby="claims-tab-review"
          hidden={activeTab !== "claims"}
        >
          {claimsQuery.isLoading ? (
            <StatusState
              title={t("Loading claims")}
              loading
              message={t("Fetching win claims")}
            />
          ) : claimsQuery.error && !claimsQuery.data ? (
            <StatusState
              title={t("Unable to load claims")}
              message={t(
                getUserFacingErrorMessage(claimsQuery.error) ??
                  "Something went wrong. Please try again.",
              )}
              actionLabel={t("Retry")}
              onAction={() => claimsQuery.refetch()}
            />
          ) : (
            <Stack spacing={3}>
        <Stack direction={{ xs: "column", md: "row" }} spacing={2}>
          <TextField
            label={t("Search claim, player, ticket, or session")}
            value={query}
            onChange={(event) => {
              setQuery(event.target.value);
              setPage(0);
            }}
            fullWidth
          />
          <TextField
            select
            label={t("Status")}
            value={status}
            onChange={(event) => {
              setStatus(event.target.value);
              setPage(0);
            }}
            sx={{ minWidth: { xs: "100%", md: 220 } }}
          >
            <MenuItem value="">{t("All statuses")}</MenuItem>
            {statusOptions.map((option) => (
              <MenuItem key={option} value={option}>
                {translateAdminStatus(option, t)}
              </MenuItem>
            ))}
          </TextField>
          <TextField
            select
            label={t("Pattern")}
            value={pattern}
            onChange={(event) => {
              setPattern(event.target.value);
              setPage(0);
            }}
            sx={{ minWidth: { xs: "100%", md: 180 } }}
          >
            <MenuItem value="">{t("All patterns")}</MenuItem>
            {patternOptions.map((option) => (
              <MenuItem key={option} value={option}>
                {translateAdminValue(option, t)}
              </MenuItem>
            ))}
          </TextField>
          <TextField
            select
            label={t("Validation")}
            value={validation}
            onChange={(event) => {
              setValidation(event.target.value);
              setPage(0);
            }}
            sx={{ minWidth: { xs: "100%", md: 180 } }}
          >
            <MenuItem value="">{t("All results")}</MenuItem>
            <MenuItem value="true">{t("Passed")}</MenuItem>
            <MenuItem value="false">{t("Failed")}</MenuItem>
          </TextField>
        </Stack>

        {claimsQuery.isFetching && !claimsQuery.isLoading ? (
          <Alert severity="info">{t("Updating claim results...")}</Alert>
        ) : null}
        <Box sx={{ overflowX: "auto" }}>
          <Table size="small" aria-label={t("win claims table")}>
            <TableHead>
              <TableRow>
                <TableCell>{t("Claim number")}</TableCell>
                <TableCell>{t("Player")}</TableCell>
                <TableCell>{t("Ticket / session")}</TableCell>
                <TableCell>{t("Pattern")}</TableCell>
                <TableCell>{t("Status")}</TableCell>
                <TableCell>{t("Validation")}</TableCell>
                <TableCell>{t("Prize credit")}</TableCell>
                <TableCell align="right">{t("Draw seq.")}</TableCell>
                <TableCell>{t("Submitted")}</TableCell>
                <TableCell align="right">{t("Actions")}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {(claimsQuery.data?.content ?? []).map((claim) => (
                <TableRow
                  key={claim.id}
                  hover
                  data-testid={`claim-row-${claim.id}`}
                >
                  <TableCell>
                    <Stack spacing={0.5}>
                      <Link
                        component="button"
                        type="button"
                        data-testid={`claim-details-${claim.id}`}
                        variant="body2"
                        underline="hover"
                        sx={{
                          maxWidth: 240,
                          overflowWrap: "anywhere",
                          textAlign: "left",
                        }}
                        onClick={() =>
                          setReference({ kind: "claim", id: claim.id })
                        }
                      >
                        {claim.operationId}
                      </Link>
                      <Typography variant="caption" color="text.secondary">
                        {claim.playerInitiated
                          ? t("Player initiated")
                          : t("Automatically submitted")}
                        {" · "}
                        {claim.serverValidationCode ?? t("No validation code")}
                      </Typography>
                    </Stack>
                  </TableCell>
                  <TableCell>
                    <Stack spacing={0.5}>
                      <Link
                        component="button"
                        type="button"
                        variant="body2"
                        underline="hover"
                        onClick={() =>
                          setReference({ kind: "player", id: claim.claimantId })
                        }
                      >
                        {claim.claimantDisplayName ||
                          t("Player details unavailable")}
                      </Link>
                    </Stack>
                  </TableCell>
                  <TableCell>
                    <Stack spacing={0.5}>
                      <Link
                        component="button"
                        type="button"
                        variant="body2"
                        underline="hover"
                        onClick={() =>
                          setReference({
                            kind: "ticket",
                            id: claim.ticketId,
                            winningClaimId: claim.id,
                          })
                        }
                      >
                        {t("Ticket")}{" "}
                        {claim.publicTicketCode ||
                          t("Ticket number unavailable")}
                      </Link>
                      <Link
                        component="button"
                        type="button"
                        variant="caption"
                        underline="hover"
                        onClick={() =>
                          setReference({ kind: "session", id: claim.sessionId })
                        }
                      >
                        {claim.sessionName?.trim() || `${t("Session")} ${claim.sessionId}`}
                      </Link>
                    </Stack>
                  </TableCell>
                  <TableCell>
                    {translateAdminValue(claim.claimedPattern, t)}
                  </TableCell>
                  <TableCell>
                    <AdminStatusChip
                      status={claim.status}
                      label={translateAdminStatus(claim.status, t)}
                      size="small"
                    />
                  </TableCell>
                  <TableCell>
                    <Chip
                      label={
                        claim.serverValidationPassed ? t("Passed") : t("Failed")
                      }
                      color={claim.serverValidationPassed ? "success" : "error"}
                      variant="outlined"
                      size="small"
                    />
                  </TableCell>
                  <TableCell>
                    {claim.entitlementId == null ? t("Not approved") : (
                      <Stack spacing={0.5}>
                        <Link component="button" type="button" underline="hover"
                          aria-label={t("View wallet credit {{id}}", { id: claim.entitlementId })}
                          onClick={() => setReference({ kind: "entitlement", id: claim.entitlementId! })}>
                          {t("Prize entitlement #")}{claim.entitlementId}
                        </Link>
                        <Typography variant="caption" color="text.secondary">
                          {translateAdminStatus(claim.prizeStatus ?? "PENDING", t)}
                          {claim.prizeAmount ? ` · ${formatCurrency(claim.prizeAmount, claim.prizeCurrency)}` : ""}
                        </Typography>
                      </Stack>
                    )}
                  </TableCell>
                  <TableCell align="right">
                    {claim.winningDrawSequence ?? claim.drawSequenceSnapshot}
                  </TableCell>
                  <TableCell>
                    {formatEthiopianDateTime(claim.createdAt)}
                  </TableCell>
                  <TableCell align="right">
                    <Button
                      component={RouterLink}
                      to={`/claims/${claim.id}`}
                      data-testid={`claim-review-${claim.id}`}
                      size="small"
                      variant="contained"
                    >
                      {claim.status === "PENDING_REVIEW" || claim.status === "FAILED_SERVER_VALIDATION"
                        ? t("Review & approve")
                        : t("View details")}
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
              {claimsQuery.data && claimsQuery.data.content.length === 0 ? (
                <TableRow>
                  <TableCell colSpan={10}>
                    <Alert severity="info">
                      {t("No claims match the current search and filters.")}
                    </Alert>
                  </TableCell>
                </TableRow>
              ) : null}
            </TableBody>
          </Table>
        </Box>

        <AdminTablePagination
          component="div"
          dataLoaded={!!claimsQuery.data}
          count={claimsQuery.data?.totalElements ?? 0}
          page={page}
          onPageChange={(_, nextPage) => setPage(nextPage)}
          rowsPerPage={pageSize}
          onRowsPerPageChange={(event) => {
            setPageSize(Number(event.target.value));
            setPage(0);
          }}
          rowsPerPageOptions={[10, 20, 50]}
        />
            </Stack>
          )}
        </Box>

        <EntitlementReferenceDialog
          reference={reference}
          onClose={() => setReference(null)}
        />
      </Stack>
    </AdminTablePage>
  );
}
