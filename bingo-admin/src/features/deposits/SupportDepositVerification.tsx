import { useState } from "react";
import { Alert, Button, Stack, TextField, Typography } from "@mui/material";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { approveDeposit, verifyDeposit } from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

interface SupportDepositVerificationProps {
  depositId: number;
  onApproved?: () => void;
}

export function SupportDepositVerification({
  depositId,
  onApproved,
}: SupportDepositVerificationProps) {
  const { t } = useTranslation();
  const client = useQueryClient();
  const idempotency = useIdempotencyKey(`support-deposit-verification-${depositId}`);
  const [paymentReference, setPaymentReference] = useState("");
  const [verificationOutcome, setVerificationOutcome] = useState<string | null>(null);

  const verification = useMutation({
    mutationFn: async () => {
      const reference = paymentReference.trim();
      if (!reference || reference.length > 120) {
        throw new Error(t("Enter a valid payment reference."));
      }

      const key = idempotency.getKey();
      const result = await verifyDeposit(depositId, reference, `${key}-verify`);
      if (result.outcome === "MATCHED") {
        await approveDeposit(depositId, {
          reviewNote: "SUPPORT_REFERENCE_MATCHED",
          idempotencyKey: `${key}-approve`,
        });
      }
      return result;
    },
    onSuccess: async result => {
      await Promise.all([
        client.invalidateQueries({ queryKey: ["deposit", depositId] }),
        client.invalidateQueries({ queryKey: ["deposits"] }),
        client.invalidateQueries({ queryKey: ["dashboard"] }),
      ]);
      idempotency.resetKey();
      if (result.outcome === "MATCHED") {
        setPaymentReference("");
        setVerificationOutcome(null);
        onApproved?.();
      } else {
        setVerificationOutcome(result.outcome);
      }
    },
    onError: error => {
      const failure = parseApiError(error);
      if (!failure.outcomeUnknown && !failure.cancelled) idempotency.resetKey();
    },
  });
  const outcomeUnknown = verification.isError && parseApiError(verification.error).outcomeUnknown;

  return <Stack spacing={2}>
    <Typography variant="body2" color="text.secondary">
      {t("Enter the full payment reference from the bank transaction. Support sees only the last four digits of the player's submitted reference.")}
    </Typography>
    {verification.isError && <Alert severity="error">
      {t(getUserFacingErrorMessage(verification.error) ?? "Unable to verify and deposit.")}
    </Alert>}
    {verificationOutcome && <Alert severity="warning">
      {t("The payment reference did not match the player's submitted reference. Check it and try again.")}
    </Alert>}
    <TextField
      label={t("Bank statement payment reference")}
      value={paymentReference}
      onChange={event => {
        setPaymentReference(event.target.value);
        setVerificationOutcome(null);
      }}
      inputProps={{ maxLength: 120, autoComplete: "off" }}
      disabled={verification.isPending || outcomeUnknown}
      required
      fullWidth
    />
    <Button
      variant="contained"
      disabled={!paymentReference.trim() || paymentReference.trim().length > 120
        || verification.isPending}
      onClick={() => {
        if (!outcomeUnknown) {
          idempotency.resetKey();
          verification.reset();
        }
        verification.mutate();
      }}
    >
      {verification.isPending
        ? t("Verifying and depositing...")
        : outcomeUnknown
          ? t("Retry same decision")
          : t("Verify and deposit")}
    </Button>
  </Stack>;
}
