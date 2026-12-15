import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Alert, Button, Card, CardContent, Stack, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from "@mui/material";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { currentWalletDepositPolicy, saveWalletDepositPolicy, walletDepositPolicyHistory, type WalletDepositPolicyRequest } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { useTranslation } from "react-i18next";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";

type SavePolicyVariables = { request: WalletDepositPolicyRequest; idempotencyKey: string };
const depositMaximumPattern = /^(?:0|[1-9]\d{0,16})(?:\.\d{1,2})?$/;

export function WalletDepositPolicyPage() {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const queryClient = useQueryClient();
  const saveKey = useIdempotencyKey();
  const current = useQuery({ queryKey: ["wallet-deposit-policy", "current"], queryFn: currentWalletDepositPolicy });
  const history = useQuery({ queryKey: ["wallet-deposit-policy", "history"], queryFn: () => walletDepositPolicyHistory() });
  const [maximumAmount, setMaximumAmount] = useState<string | null>(null);
  const [reason, setReason] = useState("");
  const maximumInput = maximumAmount ?? current.data?.maximumAmount ?? "10000.00";
  const maximumAmountValid = depositMaximumPattern.test(maximumInput) && /[1-9]/.test(maximumInput);
  const save = useMutation({
    mutationFn: ({ request, idempotencyKey }: SavePolicyVariables) =>
      saveWalletDepositPolicy(request, idempotencyKey),
    onSuccess: async () => {
      saveKey.resetKey();
      await queryClient.invalidateQueries({ queryKey: ["wallet-deposit-policy"] });
    },
  });
  const submit = () => {
    if (save.isError) {
      if (save.variables) save.mutate(save.variables);
      return;
    }
    save.mutate({
      request: { maximumAmount: maximumInput, reason: reason.trim() || undefined },
      idempotencyKey: saveKey.getKey(),
    });
  };
  const inputsDisabled = save.isPending || save.isError;

  return <Stack spacing={3}>
    <AdminPageHeader
      title={t("Deposit policy")}
      description={t("Set the maximum ETB deposit players can request. The deployment value applies until an administrator saves a policy.")}
    />
    <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
      <CardContent><Stack spacing={2}>
        {current.data && <Alert severity="info">
          {t("Current deposit maximum")}: {formatCurrency(current.data.maximumAmount, current.data.currency)}
          {current.data.deploymentFallback ? ` (${t("deployment fallback")})` : ""}
        </Alert>}
        {current.error && <Alert severity="error">{t(getUserFacingErrorMessage(current.error) ?? "Unable to load deposit policy.")}</Alert>}
        {save.error && <Alert severity="error">{t(getUserFacingErrorMessage(save.error) ?? "Unable to save deposit policy.")}</Alert>}
        <Typography variant="h6">{t("Create policy")}</Typography>
        <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
          <TextField
            label={t("Maximum deposit (ETB)")}
            type="text"
            inputProps={{ inputMode: "decimal" }}
            value={maximumInput}
            onChange={event => setMaximumAmount(event.target.value)}
            disabled={inputsDisabled}
          />
          <TextField label={t("Reason")} value={reason} onChange={event => setReason(event.target.value)} fullWidth disabled={inputsDisabled} />
          <Button
            variant="contained"
            disabled={save.isPending || (save.isError ? !save.variables : !maximumAmountValid)}
            onClick={submit}
          >
            {save.isError ? t("Retry same request") : t("Save policy")}
          </Button>
        </Stack>
      </Stack></CardContent>
    </Card>
    <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
      <CardContent>
        <Typography variant="h6" sx={{ mb: 2 }}>{t("Policy history")}</Typography>
        {history.error && <Alert severity="error">{t(getUserFacingErrorMessage(history.error) ?? "Unable to load deposit policy history.")}</Alert>}
        <Table size="small">
          <TableHead><TableRow>{["Maximum", "Effective from", "Reason"].map(label => <TableCell key={label}>{t(label)}</TableCell>)}</TableRow></TableHead>
          <TableBody>{(history.data?.content ?? []).map(row => (
            <TableRow key={row.id}>
              <TableCell>{formatCurrency(row.maximumAmount, row.currency)}</TableCell>
              <TableCell>{row.effectiveFrom ? new Date(row.effectiveFrom).toLocaleString() : "—"}</TableCell>
              <TableCell>{row.reason ?? "—"}</TableCell>
            </TableRow>
          ))}</TableBody>
        </Table>
      </CardContent>
    </Card>
  </Stack>;
}
