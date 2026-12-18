import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert,
  Button,
  Card,
  CardContent,
  Chip,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import {
  createTelebirrDepositAccount,
  setTelebirrDepositAccountActive,
  telebirrDepositAccounts,
} from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { useTranslation } from "react-i18next";

const phoneNumberPattern = /^\+?\d{9,15}$/;

export function TelebirrDepositAccountsPage({ embedded = false }: { embedded?: boolean } = {}) {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const accounts = useQuery({
    queryKey: ["telebirr-deposit-accounts"],
    queryFn: telebirrDepositAccounts,
  });
  const [fullName, setFullName] = useState("");
  const [phoneNumber, setPhoneNumber] = useState("");
  const [pendingStatus, setPendingStatus] = useState<{
    id: number;
    active: boolean;
    fullName: string;
    phoneNumber: string;
  } | null>(null);
  const normalizedPhoneNumber = phoneNumber.trim().replace(/[\s-]/g, "");
  const duplicatePhoneNumber = accounts.data?.some(
    (account) => account.phoneNumber === normalizedPhoneNumber,
  ) ?? false;
  const create = useMutation({
    mutationFn: createTelebirrDepositAccount,
    onSuccess: async () => {
      setFullName("");
      setPhoneNumber("");
      await queryClient.invalidateQueries({
        queryKey: ["telebirr-deposit-accounts"],
      });
    },
  });
  const setActive = useMutation({
    mutationFn: ({
      id,
      active,
    }: {
      id: number;
      active: boolean;
    }) => setTelebirrDepositAccountActive(id, active),
    onSuccess: async () => {
      setPendingStatus(null);
      await queryClient.invalidateQueries({
        queryKey: ["telebirr-deposit-accounts"],
      });
    },
  });
  const canCreate =
    fullName.trim().length > 0 &&
    fullName.trim().length <= 120 &&
    phoneNumberPattern.test(normalizedPhoneNumber) &&
    !duplicatePhoneNumber;

  return (
    <Stack spacing={3}>
      {embedded ? (
        <Stack direction="row" justifyContent="space-between" alignItems="center">
          <Typography variant="h6">{t("Telebirr deposit numbers")}</Typography>
          <Button
            size="small"
            disabled={accounts.isFetching}
            onClick={() => accounts.refetch()}
          >
            {t("Refresh")}
          </Button>
        </Stack>
      ) : (
        <AdminPageHeader
          title={t("Telebirr deposit numbers")}
          description={t(
            "Manage the Telebirr numbers players can copy when making deposits.",
          )}
          refresh={{
            isFetching: accounts.isFetching,
            failed: accounts.isRefetchError,
            error: accounts.error,
            onRefresh: () => accounts.refetch(),
          }}
        />
      )}
      {create.error && (
        <Alert
          severity="error"
          action={
            <Button
              color="inherit"
              size="small"
              onClick={async () => {
                const result = await accounts.refetch();
                if (result.isSuccess) create.reset();
              }}
            >
              {t("Refresh list")}
            </Button>
          }
        >
          {t(
            getUserFacingErrorMessage(create.error) ??
              "Could not confirm the number was saved. Refresh the list before trying again.",
          )}
        </Alert>
      )}
      <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
        <CardContent>
          <Stack spacing={2}>
            <Typography variant="h6">
              {t("Add Telebirr number")}
            </Typography>
            <Stack
              direction={{ xs: "column", sm: "row" }}
              spacing={2}
              alignItems={{ sm: "flex-start" }}
            >
              <TextField
                label={t("Full registered name")}
                value={fullName}
                onChange={(event) => setFullName(event.target.value)}
                inputProps={{ maxLength: 120, autoComplete: "name" }}
                fullWidth
                disabled={create.isPending || Boolean(create.error)}
              />
              <TextField
                label={t("Telebirr phone number")}
                value={phoneNumber}
                onChange={(event) => setPhoneNumber(event.target.value)}
                inputProps={{ inputMode: "tel", maxLength: 20 }}
                helperText={t("Enter 9 to 15 digits. Spaces, dashes, and a leading plus are allowed.")}
                fullWidth
                disabled={create.isPending || Boolean(create.error)}
              />
              <Button
                variant="contained"
                sx={{ minWidth: { sm: 150 }, minHeight: 56 }}
                disabled={!canCreate || create.isPending || Boolean(create.error)}
                onClick={() =>
                  create.mutate({
                    fullName: fullName.trim(),
                    phoneNumber: normalizedPhoneNumber,
                  })
                }
              >
                {create.isPending ? t("Saving...") : t("Add number")}
              </Button>
            </Stack>
          </Stack>
        </CardContent>
      </Card>
      <Card elevation={0} sx={{ border: "1px solid", borderColor: "divider" }}>
        <CardContent>
          <Typography variant="h6" sx={{ mb: 2 }}>
            {t("Configured numbers")}
          </Typography>
          {accounts.isLoading && (
            <Typography color="text.secondary">
              {t("Loading Telebirr numbers...")}
            </Typography>
          )}
          {accounts.error && (
            <Alert severity="error">
              {t(
                getUserFacingErrorMessage(accounts.error) ??
                  "Unable to load Telebirr numbers.",
              )}
            </Alert>
          )}
          {accounts.data?.length === 0 && (
            <Typography color="text.secondary">
              {t("No Telebirr numbers have been added.")}
            </Typography>
          )}
          {Boolean(accounts.data?.length) && (
            <Table size="small">
              <TableHead>
                <TableRow>
                  <TableCell>{t("Full registered name")}</TableCell>
                  <TableCell>{t("Phone number")}</TableCell>
                  <TableCell>{t("Status")}</TableCell>
                  <TableCell align="right">{t("Action")}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {accounts.data?.map((account) => {
                  const enabled =
                    account.active && account.playerDepositsEnabled;
                  return (
                    <TableRow key={account.id}>
                      <TableCell>{account.fullName}</TableCell>
                      <TableCell>{account.phoneNumber}</TableCell>
                      <TableCell>
                        <Chip
                          size="small"
                          color={enabled ? "success" : "default"}
                          label={t(enabled ? "Active" : "Inactive")}
                        />
                      </TableCell>
                      <TableCell align="right">
                        <Button
                          size="small"
                          disabled={setActive.isPending}
                          onClick={() => {
                            setActive.reset();
                            setPendingStatus({
                              id: account.id,
                              active: !enabled,
                              fullName: account.fullName,
                              phoneNumber: account.phoneNumber,
                            });
                          }}
                        >
                          {t(enabled ? "Deactivate" : "Activate")}
                        </Button>
                      </TableCell>
                    </TableRow>
                  );
                })}
              </TableBody>
            </Table>
          )}
        </CardContent>
      </Card>
      <ConfirmDialog
        open={pendingStatus !== null}
        title={t(
          pendingStatus?.active
            ? "Activate Telebirr number?"
            : "Deactivate Telebirr number?",
        )}
        description={
          pendingStatus
            ? t(
                pendingStatus.active
                ? "Activate Telebirr number {{phoneNumber}} for {{fullName}} so players can make deposits?"
                : "Deactivate Telebirr number {{phoneNumber}} for {{fullName}}? Players will no longer see it as a deposit option.",
                {
                  fullName: pendingStatus.fullName,
                  phoneNumber: pendingStatus.phoneNumber,
                },
              )
            : ""
        }
        confirmLabel={t("Confirm")}
        cancelLabel={t("Cancel")}
        destructive={pendingStatus !== null && !pendingStatus.active}
        confirming={setActive.isPending}
        error={
          setActive.error
            ? getUserFacingErrorMessage(setActive.error) ?? undefined
            : undefined
        }
        onCancel={() => {
          setPendingStatus(null);
          setActive.reset();
        }}
        onConfirm={() => {
          if (pendingStatus) {
            setActive.mutate({
              id: pendingStatus.id,
              active: pendingStatus.active,
            });
          }
        }}
      />
    </Stack>
  );
}
