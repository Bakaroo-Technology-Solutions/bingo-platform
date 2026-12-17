import type { ReactNode } from "react";
import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Alert, Box, Button, Chip, MenuItem, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { useNavigate, useSearchParams } from "react-router-dom";
import { withdrawals } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { useTranslation } from "react-i18next";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { translateAdminStatus } from "../../i18n";

const ALL_STATUSES = "ALL";

export function WalletWithdrawalsPage({ tabs }: { tabs?: ReactNode }) {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const [status, setStatus] = useState(() => {
    const requested = searchParams.get("status");
    return requested && [ALL_STATUSES, "PENDING", "COMPLETION_PENDING", "COMPLETED", "REJECTED"].includes(requested)
      ? requested : "PENDING";
  });
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const list = useQuery({
    queryKey: ["wallet-withdrawals", query, status, page, size],
    queryFn: () =>
      withdrawals(
        page,
        size,
        query || undefined,
        status === ALL_STATUSES ? undefined : status,
      ),
  });
  const openWithdrawal = (id: number) => navigate(`/wallet/withdrawals/${id}`);

  return (
    <AdminTablePage>
      <Stack spacing={3}>
        <AdminPageHeader
          title={t("nav.withdrawals")}
          description={t("Review player requests for manual Telebirr or bank payouts. Submitted funds are already reserved. A second staff member must approve each recorded payment before completion.")}
          refresh={{
            isFetching: list.isFetching,
            failed: list.isRefetchError,
            error: list.error,
            onRefresh: () => list.refetch(),
          }}
        />
        {tabs}
        <Stack direction={{ xs: "column", md: "row" }} spacing={2}>
          <TextField
            fullWidth
            label={t("Search player, phone, request, or operation")}
            value={query}
            onChange={(event) => {
              setQuery(event.target.value);
              setPage(0);
            }}
          />
          <TextField
            select
            label={t("Status")}
            value={status}
            onChange={(event) => {
              setStatus(event.target.value);
              const next = new URLSearchParams(searchParams);
              if (event.target.value === "PENDING") next.delete("status");
              else next.set("status", event.target.value);
              setSearchParams(next);
              setPage(0);
            }}
            sx={{ minWidth: 220 }}
          >
            <MenuItem value={ALL_STATUSES}>{t("All statuses")}</MenuItem>
            {["PENDING", "COMPLETION_PENDING", "COMPLETED", "REJECTED"].map((item) => (
              <MenuItem key={item} value={item}>{translateAdminStatus(item, t)}</MenuItem>
            ))}
          </TextField>
        </Stack>
        {list.error ? (
          <Alert severity="error">
            {t(getUserFacingErrorMessage(list.error) ?? "Something went wrong. Please try again.")}
          </Alert>
        ) : null}
        <Box sx={{ overflowX: "auto" }}>
          <Table size="small">
            <TableHead>
              <TableRow>
                {["Request", "Player", "Amount", "Destination", "Status", "Submitted", "Actions"].map((heading) => (
                  <TableCell key={heading}>{t(heading)}</TableCell>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {(list.data?.content ?? []).map((withdrawal) => (
                <TableRow key={withdrawal.id} hover>
                  <TableCell>
                    <Button
                      size="small"
                      sx={{ textTransform: "none", whiteSpace: "nowrap", fontFamily: "monospace" }}
                      onClick={() => openWithdrawal(withdrawal.id)}
                    >
                      {withdrawal.operationId}
                    </Button>
                  </TableCell>
                  <TableCell>
                    {withdrawal.playerDisplayName} · {withdrawal.playerPhoneNumber ?? `#${withdrawal.playerId}`}
                  </TableCell>
                  <TableCell>{formatCurrency(withdrawal.amount, withdrawal.currency)}</TableCell>
                  <TableCell>
                    <Typography>{withdrawal.destinationType} · {withdrawal.accountName}</Typography>
                    <Typography variant="caption">
                      {withdrawal.destinationType === "BANK"
                        ? `${withdrawal.bankName} · ${withdrawal.accountNumber}`
                        : withdrawal.phoneNumber}
                    </Typography>
                  </TableCell>
                  <TableCell>
                    <Chip
                      size="small"
                      label={translateAdminStatus(withdrawal.status, t)}
                      color={
                        withdrawal.status === "PENDING" || withdrawal.status === "COMPLETION_PENDING"
                          ? "warning"
                          : withdrawal.status === "COMPLETED"
                            ? "success"
                            : "default"
                      }
                    />
                  </TableCell>
                  <TableCell>{formatEthiopianDateTime(withdrawal.createdAt)}</TableCell>
                  <TableCell>
                    <Stack spacing={0.5} alignItems="flex-start">
                      <Button size="small" onClick={() => openWithdrawal(withdrawal.id)}>
                        {t("Review")}
                      </Button>
                      {withdrawal.transferReference || withdrawal.reviewNote ? (
                        <Typography variant="body2">
                          {withdrawal.transferReference ?? withdrawal.reviewNote}
                        </Typography>
                      ) : null}
                      {withdrawal.completionMakerUserId != null ? (
                        <Typography variant="caption" display="block">
                          {t("Maker")}: #{withdrawal.completionMakerUserId} · {withdrawal.completionDecision ?? t("Awaiting checker")}
                          {withdrawal.reviewedBy != null ? ` · ${t("Checker")}: #${withdrawal.reviewedBy}` : ""}
                        </Typography>
                      ) : null}
                      {withdrawal.paymentEvidence ? (
                        <Typography variant="caption" display="block">{t("Manual evidence recorded")}</Typography>
                      ) : withdrawal.status === "COMPLETED" ? (
                        <Typography variant="caption" display="block">{t("Legacy record: manual evidence not stored")}</Typography>
                      ) : null}
                    </Stack>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          {!list.isLoading && (list.data?.content.length ?? 0) === 0 ? (
            <Typography sx={{ p: 3 }}>{t("No withdrawal requests found.")}</Typography>
          ) : null}
          <AdminTablePagination
            component="div"
            count={list.data?.totalElements ?? 0}
            page={page}
            rowsPerPage={size}
            rowsPerPageOptions={[10, 20, 50]}
            dataLoaded={!!list.data}
            onPageChange={(_, nextPage) => setPage(nextPage)}
            onRowsPerPageChange={(event) => {
              setSize(Number.parseInt(event.target.value, 10));
              setPage(0);
            }}
          />
        </Box>
      </Stack>
    </AdminTablePage>
  );
}
