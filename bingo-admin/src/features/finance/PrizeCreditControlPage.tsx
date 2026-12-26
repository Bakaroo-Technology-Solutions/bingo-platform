import { useState } from "react";
import {
  Alert,
  Button,
  Card,
  CardContent,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { prizeCreditControl, updatePrizeCreditControl } from "../../api/admin";
import { hasPermission, useSession } from "../../api/session";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";

export function PrizeCreditControlPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const canManageControl = hasPermission(session?.user, "FINANCE_PRIZE_CREDIT_CONTROL");
  const control = useQuery({
    queryKey: ["game-policies", "prize-credit-control"],
    queryFn: prizeCreditControl,
  });
  const [reason, setReason] = useState("");
  const [confirmOpen, setConfirmOpen] = useState(false);
  const update = useMutation({
    mutationFn: () => {
      if (!control.data) throw new Error(t("Unable to load prize credit control."));
      return updatePrizeCreditControl(!control.data.creditingEnabled, reason.trim());
    },
    onSuccess: () => {
      setReason("");
      setConfirmOpen(false);
      void client.invalidateQueries({ queryKey: ["game-policies", "prize-credit-control"] });
      void client.invalidateQueries({ queryKey: ["audit-logs"] });
    },
  });
  const canUpdate = canManageControl && reason.trim().length > 0 && !update.isPending;
  const enabling = control.data?.creditingEnabled === false;

  return (
    <Stack spacing={3}>
      <AdminPageHeader
        title={t("Prize credit control")}
        description={t("Emergency control for prize approval and wallet crediting.")}
      />
      {control.error ? (
        <Alert severity="error">
          {getUserFacingErrorMessage(control.error) ?? t("Unable to load prize credit control.")}
        </Alert>
      ) : null}
      {control.data ? (
        <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider", maxWidth: 800 }}>
          <CardContent>
            <Stack spacing={2}>
              <Typography variant="h6">
                {control.data.creditingEnabled
                  ? t("Prize credits are enabled")
                  : t("Prize credits are suspended")}
              </Typography>
              <Alert severity={control.data.creditingEnabled ? "success" : "warning"}>
                {control.data.creditingEnabled
                  ? t("Validated claims can be approved. Approval credits the prize atomically to the player's transferable wallet balance.")
                  : t("Claims remain visible and may be rejected, but cannot be approved while credits are suspended. Resuming does not automatically approve claims or credit historical entitlements.")}
              </Alert>
              <Typography variant="body2" color="text.secondary">
                {t("Last changed by {{actor}} on {{time}}", {
                  actor: control.data.updatedBy == null
                    ? t("System")
                    : t("Admin #{{id}}", { id: control.data.updatedBy }),
                  time: formatEthiopianDateTime(control.data.updatedAt),
                })}
              </Typography>
              <Typography variant="body2" color="text.secondary">
                {t("Control version {{version}}", { version: control.data.version })}
              </Typography>
              {control.data.updateReason ? (
                <Typography variant="body2">
                  {t("Reason: {{reason}}", { reason: control.data.updateReason })}
                </Typography>
              ) : null}
              <TextField
                label={t("Change reason (required)")}
                value={reason}
                onChange={(event) => setReason(event.target.value)}
                inputProps={{ maxLength: 500 }}
                multiline
                minRows={2}
                required
              />
              <Button
                variant="contained"
                color={control.data.creditingEnabled ? "warning" : "primary"}
                disabled={!canUpdate}
                onClick={() => setConfirmOpen(true)}
                sx={{ alignSelf: "flex-start" }}
              >
                {control.data.creditingEnabled
                  ? t("Suspend prize credits")
                  : t("Resume prize credits")}
              </Button>
              {!canManageControl ? (
                <Alert severity="info">{t("Only Admins can change prize credit control.")}</Alert>
              ) : null}
              {update.error ? (
                <Alert severity="error">
                  {getUserFacingErrorMessage(update.error) ?? t("Unable to update prize credit control.")}
                </Alert>
              ) : null}
            </Stack>
          </CardContent>
        </Card>
      ) : null}
      <Dialog
        open={confirmOpen}
        onClose={() => !update.isPending && setConfirmOpen(false)}
        fullWidth
        maxWidth="sm"
      >
        <DialogTitle>
          {enabling ? t("Resume prize credits?") : t("Suspend prize credits?")}
        </DialogTitle>
        <DialogContent>
          <Typography>
            {enabling
              ? t("Resuming allows future claim approvals. Historical pending entitlements still require explicit recovery.")
              : t("Suspending blocks claim approvals and prize credits until an Admin resumes this control.")}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button disabled={update.isPending} onClick={() => setConfirmOpen(false)}>
            {t("Cancel")}
          </Button>
          <Button
            variant="contained"
            color={enabling ? "primary" : "warning"}
            disabled={!canUpdate}
            onClick={() => update.mutate()}
          >
            {update.isPending ? t("Saving...") : t("Confirm")}
          </Button>
        </DialogActions>
      </Dialog>
    </Stack>
  );
}
