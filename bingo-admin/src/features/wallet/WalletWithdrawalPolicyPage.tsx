import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Alert, Button, Card, CardContent, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { currentWalletWithdrawalPolicy, saveWalletWithdrawalPolicy, setWalletWithdrawalPolicyStatus, walletWithdrawalPolicyHistory } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";

export function WalletWithdrawalPolicyPage() {
  const queryClient = useQueryClient();
  const current = useQuery({ queryKey: ["wallet-policies", "withdrawal-current"], queryFn: currentWalletWithdrawalPolicy });
  const history = useQuery({ queryKey: ["wallet-policies", "withdrawal-history"], queryFn: () => walletWithdrawalPolicyHistory() });
  const [minimumAmount, setMinimumAmount] = useState("10.00");
  const [maximumAmount, setMaximumAmount] = useState("5000.00");
  const [reason, setReason] = useState("");
  const save = useMutation({ mutationFn: () => saveWalletWithdrawalPolicy({
    enabled: true, minimumAmount: Number(minimumAmount), maximumAmount: Number(maximumAmount), currency: "ETB",
    effectiveFrom: new Date().toISOString(), reason: reason.trim() || undefined,
  }), onSuccess: () => queryClient.invalidateQueries({ queryKey: ["wallet-policies"] }) });
  const toggle = useMutation({ mutationFn: ({ id, enabled }: { id: number; enabled: boolean }) => setWalletWithdrawalPolicyStatus(id, enabled),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["wallet-policies"] }) });
  return <Stack spacing={3}>
    <AdminPageHeader title="Withdrawal policy" description="Set the server-enforced minimum and maximum withdrawal amount for ETB." />
    <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}><CardContent><Stack spacing={2}>
      {current.data && <Alert severity="info">Current effective range: {current.data.minimumAmount}–{current.data.maximumAmount} {current.data.currency}{current.data.id === null ? " (deployment fallback)" : ""}</Alert>}
      {save.error && <Alert severity="error">{getUserFacingErrorMessage(save.error) ?? "Unable to save withdrawal policy."}</Alert>}
      <Typography variant="h6">Create policy</Typography>
      <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
        <TextField label="Minimum withdrawal (ETB)" type="number" inputProps={{ min: 0.01, step: 0.01 }} value={minimumAmount} onChange={e => setMinimumAmount(e.target.value)} />
        <TextField label="Maximum withdrawal (ETB)" type="number" inputProps={{ min: 0.01, step: 0.01 }} value={maximumAmount} onChange={e => setMaximumAmount(e.target.value)} />
        <TextField label="Reason" value={reason} onChange={e => setReason(e.target.value)} fullWidth />
        <Button variant="contained" disabled={save.isPending || Number(minimumAmount) <= 0 || Number(maximumAmount) < Number(minimumAmount)} onClick={() => save.mutate()}>Save policy</Button>
      </Stack>
    </Stack></CardContent></Card>
    <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}><CardContent>
      <Typography variant="h6" sx={{ mb: 2 }}>Policy history</Typography>
      {history.error && <Alert severity="error">{getUserFacingErrorMessage(history.error) ?? "Unable to load withdrawal policy history."}</Alert>}
      <Table size="small"><TableHead><TableRow><TableCell>Status</TableCell><TableCell>Minimum</TableCell><TableCell>Maximum</TableCell><TableCell>Effective from</TableCell><TableCell>Reason</TableCell><TableCell>Action</TableCell></TableRow></TableHead>
        <TableBody>{(history.data?.content ?? []).map(row => <TableRow key={row.id}><TableCell>{row.activeNow ? "Active" : row.enabled ? "Scheduled" : "Inactive"}</TableCell><TableCell>{row.minimumAmount} {row.currency}</TableCell><TableCell>{row.maximumAmount} {row.currency}</TableCell><TableCell>{new Date(row.effectiveFrom).toLocaleString()}</TableCell><TableCell>{row.reason ?? "—"}</TableCell><TableCell>{row.id !== null && <Button size="small" disabled={toggle.isPending} onClick={() => toggle.mutate({ id: row.id!, enabled: !row.enabled })}>{row.enabled ? "Deactivate" : "Activate"}</Button>}</TableCell></TableRow>)}</TableBody>
      </Table>
    </CardContent></Card>
  </Stack>;
}
