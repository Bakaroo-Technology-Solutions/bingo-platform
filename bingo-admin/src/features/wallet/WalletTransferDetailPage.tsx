import { useQuery } from "@tanstack/react-query";
import { Alert, Box, Button, Card, CardContent, Chip, Divider, Stack, Table, TableBody, TableCell, TableHead, TableRow, Typography } from "@mui/material";
import { useTranslation } from "react-i18next";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";
import { useNavigate, useParams } from "react-router-dom";
import { walletTransferDetail } from "../../api/admin";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { StatusState } from "../../components/StatusState";
import { translateAdminStatus, translateAdminValue } from "../../i18n";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";

function DetailSection({ title, items }: { title: string; items: Array<[string, string]> }) {
  return (
    <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2, minWidth: 0 }}>
      <CardContent>
        <Typography variant="h6" sx={{ mb: 1.5 }}>{title}</Typography>
        <Divider sx={{ mb: 2 }} />
        <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", sm: "repeat(2, minmax(0, 1fr))" }, columnGap: 3, rowGap: 2 }}>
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

export function WalletTransferDetailPage() {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const navigate = useNavigate();
  const { transferId = "" } = useParams();
  const id = Number(transferId);
  const validId = Number.isInteger(id) && id > 0;
  const detailQuery = useQuery({
    queryKey: ["wallet-transfer-detail", id],
    queryFn: () => walletTransferDetail(id),
    enabled: validId,
  });

  if (!validId) {
    return <StatusState title={t("Unable to load transfers")} message={t("Transfer details could not be loaded. Please try again.")} actionLabel={t("Back to transfers")} onAction={() => navigate("/wallet/transfers")} />;
  }
  if (detailQuery.isLoading) {
    return <StatusState title={t("Loading transfer detail")} loading message={t("Fetching transfer and ledger details")} />;
  }
  if (!detailQuery.data) {
    return <StatusState title={t("Unable to load transfers")} message={t("Transfer details could not be loaded. Please try again.")} actionLabel={t("Retry")} onAction={() => detailQuery.refetch()} />;
  }

  const { transfer, ledgerEntries } = detailQuery.data;
  const participants: Array<[string, string]> = [
    [t("Sender"), `${detailQuery.data.senderDisplayName} · ${transfer.senderPhoneNumber}`],
    [t("Receiver"), `${detailQuery.data.recipientDisplayName} · ${transfer.recipientPhoneNumber}`],
  ];
  const timeline: Array<[string, string]> = [
    [t("Created"), formatEthiopianDateTime(transfer.createdAt)],
    [t("Completed"), transfer.completedAt ? formatEthiopianDateTime(transfer.completedAt) : t("Pending")],
  ];
  const balances: Array<[string, string]> = [
    [t("Sender before/after"), `${formatCurrency(transfer.senderBalanceBefore, null)} → ${formatCurrency(transfer.senderBalanceAfter, transfer.currency)}`],
    [t("Recipient before/after"), `${formatCurrency(transfer.recipientBalanceBefore, null)} → ${formatCurrency(transfer.recipientBalanceAfter, transfer.currency)}`],
  ];
  const additionalDetails: Array<[string, string]> = [
    ...(transfer.note ? [[t("Note"), transfer.note] as [string, string]] : []),
    ...(transfer.failureReason ? [[t("Failure reason"), transfer.failureReason] as [string, string]] : []),
  ];

  return (
    <AdminTablePage enabled={false}>
      <Stack spacing={2}>
        <AdminPageHeader
          title={`${t("Transfer detail")} #${transfer.id}`}
          description={t("Review the sender, receiver, and wallet ledger entries for this transfer.")}
          actions={<Button onClick={() => navigate("/wallet/transfers")}>← {t("Back to transfers")}</Button>}
          refresh={{ isFetching: detailQuery.isFetching, failed: detailQuery.isRefetchError, error: detailQuery.error, onRefresh: () => detailQuery.refetch() }}
        />
        <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
          <CardContent>
            <Stack direction={{ xs: "column", sm: "row" }} justifyContent="space-between" alignItems={{ xs: "flex-start", sm: "center" }} spacing={1}>
              <Box>
                <Typography variant="overline" color="text.secondary">{t("Transfer amount")}</Typography>
                <Typography variant="h4" fontWeight={700}>{formatCurrency(transfer.amount, transfer.currency)}</Typography>
                <Typography variant="body2" color="text.secondary">{t("Operation")}: {transfer.operationId}</Typography>
              </Box>
              <Chip
                label={translateAdminStatus(transfer.status, t)}
                color={transfer.status === "COMPLETED" ? "success" : transfer.status === "FAILED" ? "error" : "warning"}
              />
            </Stack>
          </CardContent>
        </Card>
        <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", md: "repeat(2, minmax(0, 1fr))" }, gap: 2, alignItems: "start" }}>
          <DetailSection title={t("Transfer participants")} items={participants} />
          <DetailSection title={t("Transfer timeline")} items={timeline} />
          <DetailSection title={t("Wallet balances")} items={balances} />
          {additionalDetails.length ? <DetailSection title={t("Additional information")} items={additionalDetails} /> : null}
        </Box>
        <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
          <CardContent>
            <Typography variant="h6" sx={{ mb: 1.5 }}>{t("Related wallet ledger entries")}</Typography>
            {ledgerEntries.length ? <Box sx={{ overflowX: "auto" }}>
              <Table size="small" aria-label={t("transfer ledger entries")}>
                <TableHead><TableRow>
                  <TableCell>{t("Entry")}</TableCell><TableCell>{t("Wallet owner")}</TableCell><TableCell>{t("Type")}</TableCell><TableCell align="right">{t("Amount")}</TableCell><TableCell>{t("Balance before → after")}</TableCell>
                </TableRow></TableHead>
                <TableBody>{ledgerEntries.map((entry) => <TableRow key={entry.id} data-testid={`wallet-transfer-ledger-${entry.id}`}>
                  <TableCell>{entry.id}</TableCell><TableCell>{entry.walletOwnerDisplayName}</TableCell><TableCell>{translateAdminValue(entry.transactionType, t)}</TableCell><TableCell align="right">{formatCurrency(entry.amount, entry.currency)}</TableCell><TableCell>{formatCurrency(entry.balanceBefore, null)} → {formatCurrency(entry.balanceAfter, null)}</TableCell>
                </TableRow>)}</TableBody>
              </Table>
            </Box> : <Alert severity="warning" data-testid="wallet-transfer-ledger-missing">{t("No linked wallet ledger entries were found for this transfer.")}</Alert>}
          </CardContent>
        </Card>
      </Stack>
    </AdminTablePage>
  );
}
