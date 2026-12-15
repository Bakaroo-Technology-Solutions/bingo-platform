import type { ReactNode } from "react";
import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Alert, Button, Card, CardContent, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { currentWalletWithdrawalPolicy, saveWalletWithdrawalPolicy, setWalletWithdrawalPolicyStatus, walletWithdrawalPolicyHistory } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { useTranslation } from "react-i18next";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

export function WalletWithdrawalPolicyPage({ tabs }: { tabs?: ReactNode }) {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const queryClient = useQueryClient();
  const saveKey = useIdempotencyKey();
  const statusKey = useIdempotencyKey();
  const current = useQuery({ queryKey: ["wallet-policies", "withdrawal-current"], queryFn: currentWalletWithdrawalPolicy });
  const history = useQuery({ queryKey: ["wallet-policies", "withdrawal-history"], queryFn: () => walletWithdrawalPolicyHistory() });
  const [minimumAmount, setMinimumAmount] = useState<string | null>(null);
  const [maximumAmount, setMaximumAmount] = useState<string | null>(null);
  const [dailyAmountLimit, setDailyAmountLimit] = useState<string | null>(null);
  const [dailyRequestLimit, setDailyRequestLimit] = useState<string | null>(null);
  const [reason, setReason] = useState("");
  const minimumInput = minimumAmount ?? current.data?.minimumAmount ?? "500.00";
  const maximumInput = maximumAmount ?? current.data?.maximumAmount ?? "100000.00";
  const dailyAmountInput = dailyAmountLimit ?? current.data?.dailyAmountLimit ?? "10000.00";
  const dailyRequestInput = dailyRequestLimit ?? String(current.data?.dailyRequestLimit ?? 5);
  const save = useMutation({ mutationFn: () => saveWalletWithdrawalPolicy({
    enabled: true, minimumAmount: Number(minimumInput), maximumAmount: Number(maximumInput), dailyAmountLimit: Number(dailyAmountInput), dailyRequestLimit: Number(dailyRequestInput), currency: "ETB",
    effectiveFrom: new Date().toISOString(), reason: reason.trim() || undefined,
  }, saveKey.getKey()), onSuccess: async () => { saveKey.resetKey(); await queryClient.invalidateQueries({ queryKey: ["wallet-policies"] }); } });
  const toggle = useMutation({ mutationFn: ({ id, enabled }: { id: number; enabled: boolean }) => setWalletWithdrawalPolicyStatus(id, enabled, statusKey.getKey()),
    onSuccess: async () => { statusKey.resetKey(); await queryClient.invalidateQueries({ queryKey: ["wallet-policies"] }); } });
  return <Stack spacing={3}>
    <AdminPageHeader title={t("Withdrawal policy")} description={t("Set the server-enforced withdrawal amount and daily limits for ETB. The daily window uses East Africa Time; pending, completion-pending, and completed requests count, while rejected and refunded requests do not.")} />
    {tabs}
    <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}><CardContent><Stack spacing={2}>
      {current.data && <Alert severity="info">{t("Current effective limits")}: {formatCurrency(current.data.minimumAmount, current.data.currency)}–{formatCurrency(current.data.maximumAmount, current.data.currency)}; {t("daily amount")}: {formatCurrency(current.data.dailyAmountLimit, current.data.currency)}; {t("daily requests")}: {current.data.dailyRequestLimit}{current.data.id === null ? ` (${t("deployment fallback")})` : ""}</Alert>}
      {save.error && <Alert severity="error">{t(getUserFacingErrorMessage(save.error) ?? "Unable to save withdrawal policy.")}</Alert>}
      <Typography variant="h6">{t("Create policy")}</Typography>
      <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
        <TextField label={t("Minimum withdrawal (ETB)")} type="number" inputProps={{ min: 0.01, step: 0.01 }} value={minimumInput} onChange={e => setMinimumAmount(e.target.value)} />
        <TextField label={t("Maximum withdrawal (ETB)")} type="number" inputProps={{ min: 0.01, step: 0.01 }} value={maximumInput} onChange={e => setMaximumAmount(e.target.value)} />
        <TextField label={t("Daily withdrawal amount limit (ETB)")} type="number" inputProps={{ min: 0.01, step: 0.01 }} value={dailyAmountInput} onChange={e => setDailyAmountLimit(e.target.value)} />
        <TextField label={t("Daily withdrawal request limit")} type="number" inputProps={{ min: 1, step: 1 }} value={dailyRequestInput} onChange={e => setDailyRequestLimit(e.target.value)} />
        <TextField label={t("Reason")} value={reason} onChange={e => setReason(e.target.value)} fullWidth />
        <Button variant="contained" disabled={save.isPending || Number(minimumInput) <= 0 || Number(maximumInput) < Number(minimumInput) || Number(dailyAmountInput) <= 0 || Number(dailyRequestInput) < 1} onClick={() => save.mutate()}>{save.isError ? t("Retry same request") : t("Save policy")}</Button>
      </Stack>
    </Stack></CardContent></Card>
    <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}><CardContent>
      <Typography variant="h6" sx={{ mb: 2 }}>{t("Policy history")}</Typography>
      {history.error && <Alert severity="error">{t(getUserFacingErrorMessage(history.error) ?? "Unable to load withdrawal policy history.")}</Alert>}
      <Table size="small"><TableHead><TableRow>{["Status", "Minimum", "Maximum", "Daily amount", "Daily requests", "Effective from", "Reason", "Action"].map(label => <TableCell key={label}>{t(label)}</TableCell>)}</TableRow></TableHead>
        <TableBody>{(history.data?.content ?? []).map(row => <TableRow key={row.id}><TableCell>{t(row.activeNow ? "Active" : row.enabled ? "Scheduled" : "Inactive")}</TableCell><TableCell>{formatCurrency(row.minimumAmount, row.currency)}</TableCell><TableCell>{formatCurrency(row.maximumAmount, row.currency)}</TableCell><TableCell>{formatCurrency(row.dailyAmountLimit, row.currency)}</TableCell><TableCell>{row.dailyRequestLimit}</TableCell><TableCell>{new Date(row.effectiveFrom).toLocaleString()}</TableCell><TableCell>{row.reason ?? "—"}</TableCell><TableCell>{row.id !== null && <Button size="small" disabled={toggle.isPending} onClick={() => toggle.mutate({ id: row.id!, enabled: !row.enabled })}>{t(row.enabled ? "Deactivate" : "Activate")}</Button>}</TableCell></TableRow>)}</TableBody>
      </Table>
    </CardContent></Card>
  </Stack>;
}
