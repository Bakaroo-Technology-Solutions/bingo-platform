import { Alert, Box, Button, Card, CardContent, Chip, Stack, Typography } from "@mui/material";
import { useQuery } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate, useParams } from "react-router-dom";
import { adminUserDetail } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { StatusState } from "../../components/StatusState";
import { translateAdminRole, translateAdminStatus } from "../../i18n";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";

export function AdminUserReviewPage() {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const { userId: userIdParam } = useParams<{ userId: string }>();
  const userId = Number(userIdParam);
  const validUserId = Number.isSafeInteger(userId) && userId > 0;
  const userQuery = useQuery({
    queryKey: ["admin-user", userId],
    queryFn: () => adminUserDetail(userId),
    enabled: validUserId,
  });
  const goBack = () => navigate(`/admin-users${location.search}`);

  if (!validUserId || (userQuery.error && !userQuery.data)) {
    return (
      <AdminTablePage>
        <Stack spacing={3}>
          <AdminPageHeader
            title={t("Review admin user")}
            actions={<Button onClick={goBack}>{t("Back to admin users")}</Button>}
          />
          <StatusState
            title={t("Unable to load admin users")}
            message={t(
              !validUserId
                ? "Admin user not found. Return to the list and open the account again."
                : getUserFacingErrorMessage(userQuery.error) ??
                    "Something went wrong. Please try again.",
            )}
            actionLabel={t(validUserId ? "Retry" : "Back to admin users")}
            onAction={
              validUserId ? () => userQuery.refetch() : goBack
            }
          />
        </Stack>
      </AdminTablePage>
    );
  }

  if (userQuery.isLoading || !userQuery.data) {
    return (
      <AdminTablePage>
        <Stack spacing={3}>
          <AdminPageHeader
            title={t("Review admin user")}
            actions={<Button onClick={goBack}>{t("Back to admin users")}</Button>}
          />
          <StatusState
            title={t("Loading admin user")}
            loading
            message={t("Fetching admin and support accounts")}
          />
        </Stack>
      </AdminTablePage>
    );
  }

  const user = userQuery.data;
  const isPending = user.status === "PENDING";
  const isActive = user.status === "ACTIVE";
  const activationStatus = user.activationEmailStatus;
  const passwordResetStatus = user.passwordResetEmailStatus;

  return (
    <AdminTablePage>
      <Stack spacing={3}>
        <AdminPageHeader
          title={t("Review admin user")}
          description={t("Review this admin or support account before editing.")}
          actions={
            <>
              <Button onClick={goBack}>{t("Back to admin users")}</Button>
              <Button
                variant="contained"
                onClick={() =>
                  navigate(`/admin-users/${user.id}/edit${location.search}`, {
                    state: { adminUser: user },
                  })
                }
              >
                {t("Edit")}
              </Button>
            </>
          }
          refresh={{
            isFetching: userQuery.isFetching,
            failed: userQuery.isRefetchError,
            error: userQuery.error,
            onRefresh: () => userQuery.refetch(),
          }}
        />

        <Card component="section" aria-label={t("Account details")}>
          <CardContent>
            <Typography component="h2" variant="h6" gutterBottom>
              {t("Account details")}
            </Typography>
            <Box
              component="dl"
              sx={{
                display: "grid",
                gridTemplateColumns: {
                  xs: "minmax(0, 1fr)",
                  sm: "repeat(2, minmax(0, 1fr))",
                },
                gap: 2,
                m: 0,
              }}
            >
              <Detail label={t("Name")} value={user.displayName} />
              <Detail label={t("Email")} value={user.email} />
              <Detail
                label={t("Phone")}
                value={user.phoneNumber || t("Not recorded")}
              />
              <Box component="div">
                <Typography component="dt" variant="caption" color="text.secondary">
                  {t("Roles")}
                </Typography>
                <Stack component="dd" direction="row" spacing={1} flexWrap="wrap" sx={{ m: 0 }}>
                  {user.roles.map((role) => (
                    <Chip key={role} label={translateAdminRole(role, t)} size="small" />
                  ))}
                </Stack>
              </Box>
              <Box component="div">
                <Typography component="dt" variant="caption" color="text.secondary">
                  {t("Status")}
                </Typography>
                <Box component="dd" sx={{ m: 0 }}>
                  <Chip
                    color={user.status === "ACTIVE" ? "success" : user.status === "SUSPENDED" ? "warning" : "default"}
                    label={translateAdminStatus(user.status, t)}
                    size="small"
                  />
                </Box>
              </Box>
              <Detail
                label={t("Created at")}
                value={formatEthiopianDateTime(user.createdAt)}
              />
              <Detail
                label={t("Updated at")}
                value={formatEthiopianDateTime(user.updatedAt)}
              />
              <Detail
                label={t("Created by")}
                value={user.createdByDisplayName || t("Not recorded")}
              />
              <Detail
                label={t("Updated by")}
                value={user.updatedByDisplayName || t("Not recorded")}
              />
            </Box>
          </CardContent>
        </Card>

        <Card component="section" aria-label={t("Account activity")}>
          <CardContent>
            <Typography component="h2" variant="h6" gutterBottom>
              {t("Account activity")}
            </Typography>
            <Stack spacing={2}>
              {isPending ? (
                <>
                  <Alert
                    severity={
                      activationStatus === "SENT"
                        ? "success"
                        : activationStatus === "FAILED"
                          ? "error"
                          : "info"
                    }
                    role="status"
                  >
                    {t("Activation email status")}:{" "}
                    {t(
                      activationStatus === "SENT"
                        ? "Sent successfully"
                        : activationStatus === "FAILED"
                          ? "Failed to send"
                          : activationStatus === "SENDING"
                            ? "Sending"
                            : activationStatus === "NOT_SENT"
                              ? "Not sent"
                              : "Not recorded",
                    )}
                  </Alert>
                  <Detail
                    label={t("Activation email status date")}
                    value={
                      user.activationEmailStatusUpdatedAt
                        ? formatEthiopianDateTime(user.activationEmailStatusUpdatedAt)
                        : t("Not recorded")
                    }
                  />
                  {user.activationEmailSentAt ? (
                    <Detail
                      label={t("Activation email last sent")}
                      value={formatEthiopianDateTime(user.activationEmailSentAt)}
                    />
                  ) : null}
                </>
              ) : null}
              {isActive ? (
                <>
                  <Alert
                    severity={
                      passwordResetStatus === "SENT"
                        ? "success"
                        : passwordResetStatus === "FAILED"
                          ? "error"
                          : "info"
                    }
                    role="status"
                  >
                    {t("Password reset email status")}:{" "}
                    {t(
                      passwordResetStatus === "SENT"
                        ? "Sent successfully"
                        : passwordResetStatus === "FAILED"
                          ? "Failed to send"
                          : passwordResetStatus === "SENDING"
                            ? "Sending"
                            : passwordResetStatus === "NOT_REQUESTED"
                              ? "Not requested"
                              : "Not recorded",
                    )}
                  </Alert>
                  <Detail
                    label={t("Password reset email status date")}
                    value={
                      user.passwordResetEmailStatusUpdatedAt
                        ? formatEthiopianDateTime(user.passwordResetEmailStatusUpdatedAt)
                        : t("Not recorded")
                    }
                  />
                </>
              ) : null}
              {!isPending && !isActive ? (
                <Typography color="text.secondary">
                  {t("No email activity is available for this account status.")}
                </Typography>
              ) : null}
            </Stack>
          </CardContent>
        </Card>
      </Stack>
    </AdminTablePage>
  );
}

function Detail({ label, value }: { label: string; value: string }) {
  return (
    <Box component="div">
      <Typography component="dt" variant="caption" color="text.secondary">
        {label}
      </Typography>
      <Typography component="dd" variant="body2" sx={{ m: 0, overflowWrap: "anywhere" }}>
        {value}
      </Typography>
    </Box>
  );
}
