import { useState } from "react";
import {
  Alert,
  Button,
  Card,
  CardContent,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { prizeSettlementPolicy, updatePrizeSettlementPolicy } from "../../api/admin";
import { useSession } from "../../api/session";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";

export function PrizeSettlementPolicyPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const isAdmin = session?.user.roles.includes("ADMIN") === true;
  const policy = useQuery({
    queryKey: ["game-policies", "prize-settlement"],
    queryFn: prizeSettlementPolicy,
  });
  const [reason, setReason] = useState("");
  const update = useMutation({
    mutationFn: () => {
      if (!policy.data) throw new Error(t("Unable to load prize settlement policy."));
      return updatePrizeSettlementPolicy(!policy.data.enabled, reason.trim());
    },
    onSuccess: () => {
      setReason("");
      void client.invalidateQueries({ queryKey: ["game-policies", "prize-settlement"] });
      void client.invalidateQueries({ queryKey: ["audit-logs"] });
    },
  });
  const canUpdate = isAdmin && reason.trim().length > 0 && !update.isPending;

  return <Stack spacing={3}>
    <AdminPageHeader
      title={t("Prize settlement")}
      description={t("Pause or resume approved prize wallet credits. Claims and staff review remain available while paused.")}
    />
    {policy.error && <Alert severity="error">
      {getUserFacingErrorMessage(policy.error) ?? t("Unable to load prize settlement policy.")}
    </Alert>}
    {policy.data && <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider", maxWidth: 800 }}>
      <CardContent><Stack spacing={2}>
        <Typography variant="h6">
          {policy.data.enabled ? t("Prize payouts are enabled") : t("Prize payouts are paused")}
        </Typography>
        <Alert severity={policy.data.enabled ? "success" : "warning"}>
          {policy.data.enabled
            ? t("Approved prizes are credited. Pending approved prizes will be processed automatically.")
            : t("Players may still submit claims and authorized staff may review them. Approved prizes wait in the payable balance until settlement resumes.")}
        </Alert>
        <Typography variant="body2" color="text.secondary">
          {t("Last changed by {{actor}} on {{time}}", {
            actor: policy.data.updatedBy == null
              ? t("System")
              : t("Admin #{{id}}", { id: policy.data.updatedBy }),
            time: formatEthiopianDateTime(policy.data.updatedAt),
          })}
        </Typography>
        {policy.data.updateReason && <Typography variant="body2">
          {t("Reason: {{reason}}", { reason: policy.data.updateReason })}
        </Typography>}
        <TextField
          label={t("Change reason (required)")}
          value={reason}
          onChange={event => setReason(event.target.value)}
          inputProps={{ maxLength: 500 }}
          multiline
          minRows={2}
        />
        <Button
          variant="contained"
          color={policy.data.enabled ? "warning" : "primary"}
          disabled={!canUpdate}
          onClick={() => update.mutate()}
          sx={{ alignSelf: "flex-start" }}
        >
          {update.isPending
            ? t("Saving...")
            : policy.data.enabled ? t("Pause prize payouts") : t("Resume prize payouts")}
        </Button>
        {!isAdmin && <Alert severity="info">{t("Only Admins can change prize settlement policy.")}</Alert>}
        {update.error && <Alert severity="error">
          {getUserFacingErrorMessage(update.error) ?? t("Unable to update prize settlement policy.")}
        </Alert>}
      </Stack></CardContent>
    </Card>}
  </Stack>;
}
