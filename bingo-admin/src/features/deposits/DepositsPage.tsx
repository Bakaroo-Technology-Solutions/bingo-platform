import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Alert, Box, MenuItem, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useTranslation } from "react-i18next";
import { useNavigate, useSearchParams } from "react-router-dom";
import { deposits } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminActionButton } from "../../components/AdminActionButton";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { AdminTablePage } from "../../components/AdminTablePage";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { ListRefreshButton, ListRefreshError } from "../../components/ListRefreshButton";
import { StatusState } from "../../components/StatusState";
import { useListSessionState } from "../../components/useListSessionState";
import { usePrivateListSearch } from "../../components/usePrivateListSearch";
import { useSession } from "../../api/session";
import { translateAdminStatus } from "../../i18n";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";
import { maskPaymentReference } from "./depositReference";

const statusOptions = ["PENDING", "COMPLETION_PENDING", "APPROVED", "REJECTED"] as const;

export function DepositsPage() {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const navigate = useNavigate();
  const authSession = useSession();
  const [searchParams] = useSearchParams();
  const [query, setQuery] = usePrivateListSearch("deposits");
  const [status, setStatus] = useListSessionState(
    "deposits:status",
    () => statusOptions.find((option) => option === searchParams.get("status")) ?? "",
  );
  const [page, setPage] = useListSessionState("deposits:page", 0);
  const [pageSize, setPageSize] = useListSessionState("deposits:size", 20);
  const normalizedQuery = query.trim();
  const depositsQuery = useQuery({
    queryKey: ["deposits", normalizedQuery, status, page, pageSize],
    queryFn: () => deposits(page, pageSize, normalizedQuery || undefined, status || undefined),
    placeholderData: keepPreviousData,
  });
  const isAdmin = authSession?.user.roles.includes("ADMIN") ?? false;
  const isSupport = authSession?.user.roles.includes("SUPPORT") ?? false;
  const displayPaymentReference = (reference: string) =>
    isSupport && !isAdmin ? maskPaymentReference(reference) : reference;

  if (depositsQuery.isLoading) {
    return <StatusState title={t("Loading deposits")} loading message={t("Fetching deposit queue")} />;
  }
  if (depositsQuery.error && !depositsQuery.data) {
    return (
      <StatusState
        title={t("Unable to load deposits")}
        message={t(getUserFacingErrorMessage(depositsQuery.error) ?? "Something went wrong. Please try again.")}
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
              <MenuItem key={option} value={option}>{translateAdminStatus(option, t)}</MenuItem>
            ))}
          </TextField>
          <ListRefreshButton refreshing={depositsQuery.isFetching} onRefresh={() => depositsQuery.refetch()} />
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
                <TableCell>{t("Decision reason")}</TableCell>
                <TableCell align="right">{t("Actions")}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {(depositsQuery.data?.content ?? []).map((deposit) => (
                <TableRow key={deposit.id} hover data-testid={`deposit-row-${deposit.id}`}>
                  <TableCell>
                    <Stack spacing={0.25}>
                      <Typography fontWeight={600}>{deposit.operationId}</Typography>
                      <Typography variant="caption" color="text.secondary">#{deposit.id}</Typography>
                    </Stack>
                  </TableCell>
                  <TableCell>{deposit.playerDisplayName || t("Player details unavailable")}</TableCell>
                  <TableCell>{deposit.playerPhoneNumber ?? t("n/a")}</TableCell>
                  <TableCell>{displayPaymentReference(deposit.normalizedTelebirrReference)}</TableCell>
                  <TableCell align="right">{formatCurrency(deposit.submittedCashAmount, deposit.currency)}</TableCell>
                  <TableCell align="right">{formatCurrency(deposit.calculatedCreditAmount, deposit.currency)}</TableCell>
                  <TableCell>
                    <AdminStatusChip
                      status={deposit.status}
                      label={translateAdminStatus(deposit.status, t)}
                      size="small"
                    />
                    {deposit.status === "COMPLETION_PENDING" ? (
                      <Typography variant="caption" display="block" color="warning.main">
                        {t("Awaiting administrator confirmation")}
                      </Typography>
                    ) : null}
                  </TableCell>
                  <TableCell>{formatEthiopianDateTime(deposit.submittedAt)}</TableCell>
                  <TableCell>
                    {deposit.approvalReason
                      ? t(deposit.approvalReason)
                      : deposit.reviewNote
                        ? t(deposit.reviewNote)
                        : t("n/a")}
                  </TableCell>
                  <TableCell align="right">
                    <AdminActionButton
                      action="review"
                      size="small"
                      data-testid={`deposit-review-${deposit.id}`}
                      aria-label={t("Review deposit #{{id}}", { id: deposit.id })}
                      onClick={() => navigate(`/deposits/${deposit.id}`)}
                    >
                      {t("Review")}
                    </AdminActionButton>
                  </TableCell>
                </TableRow>
              ))}
              {depositsQuery.data && depositsQuery.data.content.length === 0 ? (
                <TableRow>
                  <TableCell colSpan={10}>
                    <Alert severity="info">{t("No deposits match the current search and filters.")}</Alert>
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
      </Stack>
    </AdminTablePage>
  );
}
