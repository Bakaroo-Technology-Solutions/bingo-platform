import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useTranslation } from "react-i18next";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Chip,
  Card,
  CardContent,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  MenuItem,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import {
  adminUsers,
  createAdminUser,
  resendAdminUserActivation,
  resetAdminUserPassword,
  updateAdminUser,
  type UserSummaryResponse,
} from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { StatusState } from "../../components/StatusState";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { usePrivateListSearch } from "../../components/usePrivateListSearch";
import { useListSessionState } from "../../components/useListSessionState";
import { AdminTablePage } from "../../components/AdminTablePage";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { ListRefreshButton, ListRefreshError } from "../../components/ListRefreshButton";
import { translateAdminRole, translateAdminStatus } from "../../i18n";
import { hasPermission, useSession } from "../../api/session";
import { Link as RouterLink, useLocation, useNavigate, useParams } from "react-router-dom";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { operationalStaffRoleKeys } from "./staffRoleCatalog";

const statusOptions = ["ACTIVE", "PENDING", "SUSPENDED", "DISABLED"] as const;

interface AdminUserFormState {
  displayName: string;
  email: string;
  phoneNumber: string;
  status: string;
}

const emptyForm: AdminUserFormState = {
  displayName: "",
  email: "",
  phoneNumber: "",
  status: "PENDING",
};

function toLocalEthiopianPhone(phoneNumber: string | null) {
  if (!phoneNumber) return "";
  const normalized = phoneNumber.replace(/\D/g, "");
  return normalized.startsWith("251") && normalized.length === 12
    ? `0${normalized.slice(3)}`
    : phoneNumber;
}

function getOnboardingState(user: UserSummaryResponse) {
  if (user.onboardingState) return user.onboardingState;
  if (user.status === "PENDING") {
    return (user.effectivePermissions ?? []).length > 0
      ? "READY_FOR_ACTIVATION"
      : "PENDING_ROLE_ASSIGNMENT";
  }
  return user.status === "SUSPENDED" || user.status === "DISABLED" || user.status === "ACTIVE"
    ? user.status
    : "PENDING_ROLE_ASSIGNMENT";
}

function toAdminUserForm(user: UserSummaryResponse): AdminUserFormState {
  return {
    displayName: user.displayName,
    email: user.email,
    phoneNumber: toLocalEthiopianPhone(user.phoneNumber),
    status: user.status,
  };
}

function hasAdminUserFormChanges(
  form: AdminUserFormState,
  user: UserSummaryResponse,
) {
  const original = toAdminUserForm(user);
  return (
    form.displayName !== original.displayName ||
    form.email !== original.email ||
    form.phoneNumber !== original.phoneNumber ||
    form.status !== original.status
  );
}

export function AdminUsersPage() {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const { userId: userIdParam } = useParams<{ userId: string }>();
  const isCreatePage = location.pathname === "/admin-users/new";
  const isEditPage = location.pathname.endsWith("/edit");
  const isEditorPage = isCreatePage || isEditPage;
  const session = useSession();
  const canViewStaffUsers = hasPermission(session?.user, "ADMIN_USER_VIEW");
  const canCreateStaffUsers = hasPermission(session?.user, "ADMIN_USER_CREATE");
  const canManageStaffUsers = hasPermission(session?.user, "ADMIN_USER_STATUS_MANAGE");
  const canAssignStaffRoles = hasPermission(session?.user, "ADMIN_ROLE_ASSIGN");
  const queryClient = useQueryClient();
  const [page, setPage] = useListSessionState("admin-users:page", 0);
  const [pageSize, setPageSize] = useListSessionState("admin-users:size", 20);
  const [search, setSearch] = usePrivateListSearch("admin-users");
  const [statusFilter, setStatusFilter] = useListSessionState(
    "admin-users:status",
    "",
  );
  const [discardOpen, setDiscardOpen] = useState(false);
  const [resendError, setResendError] = useState<string | null>(null);
  const [resendSuccess, setResendSuccess] = useState<string | null>(null);
  const [resendTarget, setResendTarget] = useState<UserSummaryResponse | null>(
    null,
  );
  const routeUser = (
    location.state as { adminUser?: UserSummaryResponse } | null
  )?.adminUser;
  const routeUserId = Number(userIdParam);
  const [resetTarget, setResetTarget] = useState<UserSummaryResponse | null>(
    null,
  );
  const [form, setForm] = useState<AdminUserFormState>(emptyForm);
  const [formError, setFormError] = useState<string | null>(null);
  const [emailError, setEmailError] = useState<string | null>(null);
  const [phoneError, setPhoneError] = useState<string | null>(null);

  const usersQuery = useQuery({
    queryKey: ["admin-users", page, pageSize, search, statusFilter],
    queryFn: () => adminUsers(page, pageSize, search, statusFilter),
    enabled: canViewStaffUsers && !isCreatePage,
    refetchInterval: (query) =>
      query.state.data?.content.some((user) => {
        if (user.id !== routeUserId) return false;
        if (user.status === "PENDING") {
          return (
            user.activationEmailStatus === "SENDING" ||
            user.activationEmailStatus === "UNKNOWN" ||
            user.activationEmailStatus === undefined
          );
        }
        return (
          user.status === "ACTIVE" &&
          user.passwordResetEmailStatus === "SENDING"
        );
      })
        ? 1000
        : false,
  });

  const selectedUser = isEditPage
    ? (usersQuery.data?.content.find((user) => user.id === routeUserId) ??
      (routeUser?.id === routeUserId ? routeUser : null))
    : null;

  const resendMutation = useMutation({
    mutationFn: (userId: number) => resendAdminUserActivation(userId),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["admin-users"] });
      setResendTarget(null);
      setResendError(null);
      setResendSuccess("Activation email queued.");
    },
    onError: (error) =>
      setResendError(
        getUserFacingErrorMessage(error) ??
          "Something went wrong. Please try again.",
      ),
  });

  const resetPasswordMutation = useMutation({
    mutationFn: (userId: number) => resetAdminUserPassword(userId),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["admin-users"] });
      setResetTarget(null);
      setResendSuccess(
        "Password reset email queued. The user must reset their password before signing in.",
      );
    },
    onError: (error) => {
      setResetTarget(null);
      setResendError(
        getUserFacingErrorMessage(error) ??
          "Something went wrong. Please try again.",
      );
    },
  });

  const users = usersQuery.data?.content ?? [];
  const isEditingOwnAccount = selectedUser?.id === session?.user.id;

  useEffect(() => {
    if (!isEditorPage) return;
    if (isCreatePage) {
      setForm(emptyForm);
      setFormError(null);
      setEmailError(null);
      setPhoneError(null);
      setResendError(null);
      setResendSuccess(null);
    } else if (selectedUser) {
      setForm(toAdminUserForm(selectedUser));
      setFormError(null);
      setEmailError(null);
      setPhoneError(null);
      setResendError(null);
      setResendSuccess(null);
    }
  }, [location.pathname, isEditorPage, isCreatePage, selectedUser]);

  const validateForm = () => {
    if (!form.displayName.trim()) return "Enter a display name.";
    if (
      !selectedUser &&
      (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim()) ||
        form.email !== form.email.trim())
    ) {
      return "Enter a valid email address.";
    }
    if (form.phoneNumber && !/^\d{10}$/.test(form.phoneNumber))
      return "Enter exactly 10 digits.";
    if (!statusOptions.some((status) => status === form.status))
      return "Choose a valid status.";
    return null;
  };

  const submitForm = () => {
    const validationError = validateForm();
    if (validationError) {
      setFormError(validationError);
      return;
    }
    setFormError(null);
    setEmailError(null);
    setPhoneError(null);
    saveMutation.mutate();
  };

  const saveMutation = useMutation({
    mutationFn: async () => {
      if (selectedUser) {
        return updateAdminUser(selectedUser.id, {
          displayName: form.displayName,
          email: form.email,
          phoneNumber: form.phoneNumber || null,
          status: form.status,
        });
      }

      return createAdminUser({
        displayName: form.displayName,
        email: form.email,
        phoneNumber: form.phoneNumber || null,
        status: "PENDING",
      });
    },
    onSuccess: async (createdUser) => {
      await queryClient.invalidateQueries({ queryKey: ["admin-users"] });
      navigate(canViewStaffUsers && canAssignStaffRoles
        ? `/admin-users/${createdUser.id}${location.search}`
        : `/admin-users${location.search}`);
    },
    onError: (error) => {
      const apiError = parseApiError(error);
      const message =
        getUserFacingErrorMessage(error) ??
        "Something went wrong. Please try again.";
      if (apiError.code === "EMAIL_ALREADY_REGISTERED") {
        setEmailError(message);
        setFormError(null);
        return;
      }
      if (apiError.code === "PHONE_ALREADY_REGISTERED") {
        setPhoneError(message);
        setFormError(null);
        return;
      }
      setFormError(message);
    },
  });
  const hasEditChanges =
    selectedUser !== null && hasAdminUserFormChanges(form, selectedUser);
  const hasUnsavedChanges = selectedUser
    ? hasEditChanges
    : Boolean(
        form.displayName ||
        form.email ||
        form.phoneNumber ||
        form.status !== emptyForm.status,
      );

  const cancelEditor = () => {
    if (hasUnsavedChanges) setDiscardOpen(true);
    else navigate(`/admin-users${location.search}`);
  };

  const openCreate = () => navigate(`/admin-users/new${location.search}`);
  if (!isEditorPage && usersQuery.isLoading) {
    return (
      <StatusState
        title={t("Loading admin users")}
        loading
        message={t("Fetching staff accounts")}
      />
    );
  }

  if (!isEditorPage && usersQuery.error && !usersQuery.data) {
    return (
      <StatusState
        title={t("Unable to load admin users")}
        message={t(
          getUserFacingErrorMessage(usersQuery.error) ??
            "Something went wrong. Please try again.",
        )}
        actionLabel={t("Retry")}
        onAction={() => usersQuery.refetch()}
      />
    );
  }

  return (
    <AdminTablePage>
      <Stack spacing={3}>
        {!isEditorPage ? (
          <>
            {resendError && !resetTarget ? (
              <Alert severity="error" role="alert">
                {t(resendError)}
              </Alert>
            ) : null}
            {resendSuccess ? (
              <Alert severity="success" role="status">
                {t(resendSuccess)}
              </Alert>
            ) : null}

            <Stack direction={{ xs: "column", xl: "row" }} spacing={1.5} alignItems={{ xs: "stretch", xl: "center" }}>
              <TextField
                label={t("Search by name, email, or phone")}
                value={search}
                onChange={(event) => {
                  setSearch(event.target.value);
                  setPage(0);
                }}
                sx={{ flex: 1, minWidth: { xl: 260 } }}
              />
              <TextField
                select
                label={t("Status")}
                value={statusFilter}
                onChange={(event) => {
                  setStatusFilter(event.target.value);
                  setPage(0);
                }}
                sx={{ flex: 1, minWidth: { xl: 200 } }}
              >
                <MenuItem value="">{t("All statuses")}</MenuItem>
                {statusOptions.map((option) => (
                  <MenuItem key={option} value={option}>
                    {translateAdminStatus(option, t)}
                  </MenuItem>
                ))}
              </TextField>
              {canCreateStaffUsers ? <Button variant="contained" onClick={openCreate}>
                {t("Create admin user")}
              </Button> : null}
              <ListRefreshButton
                refreshing={usersQuery.isFetching}
                onRefresh={() => usersQuery.refetch()}
              />
            </Stack>
            {usersQuery.isRefetchError ? (
              <ListRefreshError
                retrying={usersQuery.isFetching}
                error={usersQuery.error}
                onRetry={() => usersQuery.refetch()}
              />
            ) : null}

            {users.length === 0 ? (
              <Alert severity="info">
                {t("No admin users match the current filters.")}
              </Alert>
            ) : null}

            <Box sx={{ overflowX: "auto" }}>
              <Table size="small" aria-label={t("admin users table")}>
                <TableHead>
                  <TableRow>
                    <TableCell>{t("Name")}</TableCell>
                    <TableCell>{t("Email")}</TableCell>
                    <TableCell>{t("Phone")}</TableCell>
                    <TableCell>{t("Assigned staff roles")}</TableCell>
                    <TableCell>{t("Status")}</TableCell>
                    <TableCell>{t("onboarding.status")}</TableCell>
                    <TableCell>{t("Updated")}</TableCell>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {users.map((user) => (
                    <TableRow key={user.id} hover>
                      <TableCell>
                        <Typography
                          component={RouterLink}
                          to={`/admin-users/${user.id}${location.search}`}
                          state={{ adminUser: user }}
                          fontWeight={600}
                          sx={{
                            color: "text.primary",
                            textDecoration: "none",
                            "&:hover": {
                              color: "primary.main",
                              textDecoration: "underline",
                            },
                          }}
                        >
                          {user.displayName}
                        </Typography>
                      </TableCell>
                      <TableCell>{user.email}</TableCell>
                      <TableCell>{user.phoneNumber}</TableCell>
                      <TableCell>
                        <Stack direction="row" spacing={1} flexWrap="wrap">
                          {operationalStaffRoleKeys(user.staffRoles).map((role) => (
                            <Chip
                              key={role}
                              label={translateAdminRole(role, t)}
                              size="small"
                            />
                          ))}
                          {operationalStaffRoleKeys(user.staffRoles).length === 0 ? (
                            <Typography color="text.secondary" variant="body2">
                              {t("No roles assigned")}
                            </Typography>
                          ) : null}
                        </Stack>
                      </TableCell>
                      <TableCell>
                        {translateAdminStatus(user.status, t)}
                      </TableCell>
                      <TableCell>
                        <Chip
                          size="small"
                          color={getOnboardingState(user) === "AWAITING_INDEPENDENT_APPROVAL" ? "warning" : "default"}
                          label={t(`onboarding.${getOnboardingState(user)}`)}
                        />
                      </TableCell>
                      <TableCell>
                        {formatEthiopianDateTime(user.updatedAt)}
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </Box>

            <AdminTablePagination
              component="div"
              dataLoaded={!!usersQuery.data}
              count={usersQuery.data?.totalElements ?? 0}
              page={page}
              onPageChange={(_, nextPage) => setPage(nextPage)}
              rowsPerPage={pageSize}
              onRowsPerPageChange={(event) => {
                setPageSize(Number(event.target.value));
                setPage(0);
              }}
              rowsPerPageOptions={[10, 20, 50]}
            />
          </>
        ) : null}

        {isEditorPage ? (
          <>
            <AdminPageHeader
              title={t(selectedUser ? "Edit admin user" : "Create admin user")}
              description={t(
                selectedUser
                  ? "Update this staff account."
                  : "Create a staff account without assigning roles. Assign roles separately from the account review page.",
              )}
              actions={<Button onClick={cancelEditor}>{t("Cancel")}</Button>}
            />
            {isEditPage && usersQuery.isLoading ? (
              <StatusState
                title={t("Loading admin user")}
                loading
                message={t("Fetching staff accounts")}
              />
            ) : null}
            {isEditPage && !usersQuery.isLoading && !selectedUser ? (
              <Alert
                severity="error"
                action={
                  <Button
                    color="inherit"
                    onClick={() => navigate(`/admin-users${location.search}`)}
                  >
                    {t("Back to admin users")}
                  </Button>
                }
              >
                {t(
                  "Admin user not found. Return to the list and open the account again.",
                )}
              </Alert>
            ) : null}
            {(!isEditPage || selectedUser) &&
            !(isEditPage && usersQuery.isLoading) ? (
              <Card
                component="section"
                aria-label={t(
                  selectedUser ? "Edit admin user" : "Create admin user",
                )}
              >
                <CardContent
                  sx={{
                    display: "grid",
                    gridTemplateColumns: selectedUser
                      ? {
                          xs: "minmax(0, 1fr)",
                          lg: "minmax(0, 2fr) minmax(260px, 1fr)",
                        }
                      : {
                          xs: "minmax(0, 1fr)",
                          lg: "minmax(0, 1.65fr) minmax(280px, 0.85fr)",
                        },
                    gap: { xs: 2.5, md: 3.5 },
                    p: { xs: 2, md: 3 },
                  }}
                >
                  <Box
                    sx={{
                      display: "grid",
                      gridTemplateColumns: selectedUser
                        ? "minmax(0, 1fr)"
                        : {
                            xs: "minmax(0, 1fr)",
                            md: "repeat(2, minmax(0, 1fr))",
                          },
                      alignContent: "start",
                      gap: 2,
                      minWidth: 0,
                    }}
                  >
                    {!selectedUser ? (
                      <Box sx={{ gridColumn: "1 / -1", mb: 0.5 }}>
                        <Typography component="h2" variant="h6">
                          {t("Account information")}
                        </Typography>
                        <Typography variant="body2" color="text.secondary">
                          {t("Enter the invited staff member's details.")}
                        </Typography>
                      </Box>
                    ) : null}
                    <TextField
                      label={t("Display name")}
                      value={form.displayName}
                      onChange={(event) =>
                        setForm((current) => ({
                          ...current,
                          displayName: event.target.value,
                        }))
                      }
                      disabled={Boolean(selectedUser) && !canManageStaffUsers}
                      fullWidth
                      required
                    />
                    <TextField
                      label={t("Email")}
                      type="email"
                      value={form.email}
                      onChange={(event) => {
                        setEmailError(null);
                        setForm((current) => ({
                          ...current,
                          email: event.target.value,
                        }));
                      }}
                      fullWidth
                      required
                      disabled={Boolean(selectedUser)}
                      error={Boolean(emailError)}
                      helperText={
                        emailError
                          ? t(emailError)
                          : selectedUser
                            ? t(
                                "Email cannot be changed after account creation.",
                              )
                            : undefined
                      }
                    />
                    <TextField
                      label={t("Phone number (optional)")}
                      value={form.phoneNumber}
                      onChange={(event) => {
                        setPhoneError(null);
                        setForm((current) => ({
                          ...current,
                          phoneNumber: event.target.value
                            .replace(/\D/g, "")
                            .slice(0, 10),
                        }));
                      }}
                      fullWidth
                      error={Boolean(phoneError)}
                      inputProps={{ inputMode: "numeric", maxLength: 10 }}
                      helperText={
                        phoneError
                          ? t(phoneError)
                          : t("Leave blank or enter exactly 10 digits.")
                      }
                      sx={!selectedUser ? { gridColumn: { xs: "1 / -1", md: "auto" } } : undefined}
                    />
                    {selectedUser ? (
                      <TextField
                        select
                        label={t("Status")}
                        value={form.status}
                        onChange={(event) =>
                          setForm((current) => ({
                            ...current,
                            status: event.target.value,
                          }))
                        }
                        fullWidth
                        disabled={
                          !canManageStaffUsers ||
                          isEditingOwnAccount ||
                          selectedUser.status === "PENDING" ||
                          selectedUser.status === "DISABLED"
                        }
                        helperText={
                          isEditingOwnAccount
                            ? t("You cannot change your own account status.")
                            : selectedUser.status === "PENDING"
                              ? t(
                                  "Status stays pending until the invited user activates the account.",
                                )
                              : selectedUser.status === "DISABLED"
                                ? t(
                                    "Disabled accounts are permanently deactivated and cannot be reactivated.",
                                  )
                                : form.status === "DISABLED"
                                  ? t(
                                      "Disabling an account is permanent and cannot be undone.",
                                    )
                                  : form.status === "SUSPENDED"
                                    ? t(
                                        "Suspension temporarily blocks sign-in and can be reversed later.",
                                      )
                                    : undefined
                        }
                      >
                        {(selectedUser.status === "PENDING"
                          ? ["PENDING"]
                          : selectedUser.status === "DISABLED"
                            ? ["DISABLED"]
                            : statusOptions.filter(
                                (option) => option !== "PENDING",
                              )
                        ).map((option) => (
                          <MenuItem key={option} value={option}>
                            {translateAdminStatus(option, t)}
                          </MenuItem>
                        ))}
                      </TextField>
                    ) : null}
                    {selectedUser ? (
                      <TextField
                        label={t("Identity type")}
                        value={selectedUser.identityType}
                        fullWidth
                        disabled
                      />
                    ) : null}
                    {formError ? (
                      <Alert severity="error" sx={{ gridColumn: "1 / -1" }}>
                        {t(formError)}
                      </Alert>
                    ) : null}
                  </Box>
                  {selectedUser ? (
                    <Box
                      component="section"
                      aria-label={t("Account activity")}
                      sx={{
                        borderLeft: { lg: 1 },
                        borderTop: { xs: 1, lg: 0 },
                        borderColor: "divider",
                        pl: { lg: 2 },
                        pt: { xs: 2, lg: 0 },
                        minWidth: 0,
                      }}
                    >
                      <Typography
                        variant="subtitle1"
                        fontWeight={600}
                        gutterBottom
                      >
                        {t("Account activity")}
                      </Typography>
                      <Stack spacing={2}>
                        {canManageStaffUsers && selectedUser.status === "PENDING" ? (
                          <>
                            <Alert
                              severity={
                                selectedUser.activationEmailStatus === "SENT"
                                  ? "success"
                                  : selectedUser.activationEmailStatus ===
                                      "FAILED"
                                    ? "error"
                                    : "info"
                              }
                              role="status"
                            >
                              {t("Activation email status")}:{" "}
                              {t(
                                selectedUser.activationEmailStatus === "SENT"
                                  ? "Sent successfully"
                                  : selectedUser.activationEmailStatus ===
                                      "FAILED"
                                    ? "Failed to send"
                                    : selectedUser.activationEmailStatus ===
                                        "SENDING"
                                      ? "Sending"
                                      : selectedUser.activationEmailStatus ===
                                          "NOT_SENT"
                                        ? "Not sent"
                                        : "Not recorded — resend the activation email to check delivery",
                              )}
                            </Alert>
                            <Box>
                              <Typography
                                variant="caption"
                                color="text.secondary"
                              >
                                {t("Activation email status date")}
                              </Typography>
                              <Typography variant="body2">
                                {selectedUser.activationEmailStatusUpdatedAt
                                  ? formatEthiopianDateTime(
                                      selectedUser.activationEmailStatusUpdatedAt,
                                    )
                                  : t("Not recorded")}
                              </Typography>
                            </Box>
                            {selectedUser.activationEmailSentAt ? (
                              <Box>
                                <Typography
                                  variant="caption"
                                  color="text.secondary"
                                >
                                  {t("Activation email last sent")}
                                </Typography>
                                <Typography variant="body2">
                                  {formatEthiopianDateTime(
                                    selectedUser.activationEmailSentAt,
                                  )}
                                </Typography>
                              </Box>
                            ) : null}
                          </>
                        ) : selectedUser.status === "ACTIVE" ? (
                          <>
                            <Alert
                              severity={
                                selectedUser.passwordResetEmailStatus === "SENT"
                                  ? "success"
                                  : selectedUser.passwordResetEmailStatus ===
                                      "FAILED"
                                    ? "error"
                                    : "info"
                              }
                              role="status"
                            >
                              {t("Password reset email status")}:{" "}
                              {t(
                                selectedUser.passwordResetEmailStatus === "SENT"
                                  ? "Sent successfully"
                                  : selectedUser.passwordResetEmailStatus ===
                                      "FAILED"
                                    ? "Failed to send"
                                    : selectedUser.passwordResetEmailStatus ===
                                        "SENDING"
                                      ? "Sending"
                                      : selectedUser.passwordResetEmailStatus ===
                                          "NOT_REQUESTED"
                                        ? "Not requested"
                                        : "Not recorded",
                              )}
                            </Alert>
                            <Box>
                              <Typography
                                variant="caption"
                                color="text.secondary"
                              >
                                {t("Password reset email status date")}
                              </Typography>
                              <Typography variant="body2">
                                {selectedUser.passwordResetEmailStatusUpdatedAt
                                  ? formatEthiopianDateTime(
                                      selectedUser.passwordResetEmailStatusUpdatedAt,
                                    )
                                  : t("Not recorded")}
                              </Typography>
                            </Box>
                          </>
                        ) : null}
                        {selectedUser.status === "PENDING" ? (
                          <Button
                            size="small"
                            variant="outlined"
                            disabled={
                              isEditingOwnAccount ||
                              resendMutation.isPending ||
                              selectedUser.activationEmailStatus === "SENDING"
                            }
                            title={
                              isEditingOwnAccount
                                ? t(
                                    "You cannot resend an activation email to your own account.",
                                  )
                                : undefined
                            }
                            onClick={() => {
                              setResendError(null);
                              setResendSuccess(null);
                              setResendTarget(selectedUser);
                            }}
                          >
                            {resendMutation.isPending ||
                            selectedUser.activationEmailStatus === "SENDING"
                              ? t("Sending...")
                              : t("Resend activation email")}
                          </Button>
                        ) : null}
                        {resendSuccess ? (
                          <Alert severity="success" role="status">
                            {t(resendSuccess)}
                          </Alert>
                        ) : null}
                        {resendError && !resetTarget && !resendTarget ? (
                          <Alert severity="error" role="alert">
                            {t(resendError)}
                          </Alert>
                        ) : null}
                        <Box>
                          <Typography variant="caption" color="text.secondary">
                            {t("Created by")}
                          </Typography>
                          <Typography
                            variant="body2"
                            sx={{ overflowWrap: "anywhere" }}
                          >
                            {selectedUser.createdByDisplayName ||
                              t("Not recorded")}
                          </Typography>
                        </Box>
                        <Box>
                          <Typography variant="caption" color="text.secondary">
                            {t("Created at")}
                          </Typography>
                          <Typography variant="body2">
                            {formatEthiopianDateTime(selectedUser.createdAt)}
                          </Typography>
                        </Box>
                        <Box>
                          <Typography variant="caption" color="text.secondary">
                            {t("Updated by")}
                          </Typography>
                          <Typography
                            variant="body2"
                            sx={{ overflowWrap: "anywhere" }}
                          >
                            {selectedUser.updatedByDisplayName ||
                              t("Not recorded")}
                          </Typography>
                        </Box>
                        <Box>
                          <Typography variant="caption" color="text.secondary">
                            {t("Updated at")}
                          </Typography>
                          <Typography variant="body2">
                            {formatEthiopianDateTime(selectedUser.updatedAt)}
                          </Typography>
                        </Box>
                        {canManageStaffUsers && selectedUser.status === "ACTIVE" ? (
                          <Button
                            size="small"
                            color="warning"
                            sx={{ alignSelf: "flex-start" }}
                            disabled={
                              isEditingOwnAccount ||
                              resetPasswordMutation.isPending
                            }
                            title={
                              isEditingOwnAccount
                                ? t(
                                    "You cannot send a password reset link to your own account.",
                                  )
                                : undefined
                            }
                            onClick={() => {
                              setResendError(null);
                              setResendSuccess(null);
                              setResetTarget(selectedUser);
                            }}
                          >
                            {t("Reset password")}
                          </Button>
                        ) : null}
                      </Stack>
                    </Box>
                  ) : (
                    <Box
                      component="aside"
                      aria-label={t("onboarding.status")}
                      sx={{
                        alignSelf: "start",
                        minWidth: 0,
                        p: { xs: 2, md: 2.5 },
                        border: "1px solid",
                        borderColor: "divider",
                        borderRadius: 2,
                        bgcolor: "background.default",
                        backgroundImage: "linear-gradient(145deg, #f8fafc, #edf2f8)",
                      }}
                    >
                      <Typography component="h2" variant="h6" sx={{ mb: 2 }}>
                        {t("onboarding.status")}
                      </Typography>
                      <Box
                        component="ol"
                        sx={{
                          display: "grid",
                          gap: 2,
                          m: 0,
                          p: 0,
                          listStyle: "none",
                        }}
                      >
                        {[
                          {
                            title: t("Staff details"),
                            description: t("Enter the invited staff member's details."),
                          },
                          {
                            title: t("Assign staff roles"),
                            description: t("Staff roles are assigned separately after the account is created."),
                          },
                          {
                            title: t("Activation email"),
                            description: t("The account stays pending until its initial staff roles are assigned and any required independent approvals are complete. Then an activation link will be emailed to the user."),
                          },
                        ].map((step, index) => (
                          <Box
                            key={step.title}
                            component="li"
                            sx={{ display: "flex", alignItems: "flex-start", gap: 1.5 }}
                          >
                            <Box
                              component="span"
                              aria-hidden="true"
                              sx={{
                                display: "grid",
                                placeItems: "center",
                                flex: "0 0 28px",
                                width: 28,
                                height: 28,
                                borderRadius: "50%",
                                bgcolor: index === 0 ? "primary.main" : "background.paper",
                                color: index === 0 ? "primary.contrastText" : "text.secondary",
                                border: "1px solid",
                                borderColor: index === 0 ? "primary.main" : "divider",
                                fontSize: "0.75rem",
                                fontWeight: 700,
                              }}
                            >
                              {index + 1}
                            </Box>
                            <Box sx={{ minWidth: 0, pt: 0.25 }}>
                              <Typography variant="subtitle2">
                                {step.title}
                              </Typography>
                              {index === 2 ? (
                                <Alert severity="info" sx={{ mt: 1 }}>
                                  {step.description}
                                </Alert>
                              ) : (
                                <Typography variant="body2" color="text.secondary">
                                  {step.description}
                                </Typography>
                              )}
                            </Box>
                          </Box>
                        ))}
                      </Box>
                    </Box>
                  )}
                </CardContent>
                <Divider />
                <Stack
                  direction="row"
                  justifyContent="flex-end"
                  spacing={1}
                  sx={{ p: { xs: 1.5, md: 2 }, bgcolor: "#f8fafc" }}
                >
                  <Button
                    onClick={cancelEditor}
                    disabled={saveMutation.isPending}
                  >
                    {t("Cancel")}
                  </Button>
                  {selectedUser && !canManageStaffUsers ? null : <Button
                    variant="contained"
                    onClick={submitForm}
                    disabled={saveMutation.isPending || (selectedUser !== null && !hasEditChanges)}
                  >
                    {saveMutation.isPending
                      ? t("Saving...")
                      : selectedUser
                        ? t("Save changes")
                        : t("Create admin user")}
                  </Button>}
                </Stack>
              </Card>
            ) : null}
          </>
        ) : null}

        <Dialog
          open={Boolean(resetTarget)}
          onClose={() =>
            resetPasswordMutation.isPending ? undefined : setResetTarget(null)
          }
          fullWidth
          maxWidth="xs"
        >
          <DialogTitle>{t("Send password reset link?")}</DialogTitle>
          <DialogContent>
            <Typography color="text.secondary">
              {t(
                "A reset link will be sent to {{email}}. They cannot sign in until they choose a new password.",
                { email: resetTarget?.email ?? "" },
              )}
            </Typography>
            {resendError ? (
              <Alert severity="error" role="alert" sx={{ mt: 2 }}>
                {t(resendError)}
              </Alert>
            ) : null}
          </DialogContent>
          <DialogActions>
            <Button
              onClick={() => setResetTarget(null)}
              disabled={resetPasswordMutation.isPending}
            >
              {t("Cancel")}
            </Button>
            <Button
              variant="contained"
              color="warning"
              disabled={!resetTarget || resetPasswordMutation.isPending}
              onClick={() =>
                resetTarget && resetPasswordMutation.mutate(resetTarget.id)
              }
            >
              {resetPasswordMutation.isPending
                ? t("Sending...")
                : t("Send reset link")}
            </Button>
          </DialogActions>
        </Dialog>

        <ConfirmDialog
          open={Boolean(resendTarget)}
          title={t("Resend activation email?")}
          description={t(
            "A new activation link will be sent to {{email}}. The previous activation link will stop working.",
            {
              email: resendTarget?.email ?? "",
            },
          )}
          confirmLabel={t("Send activation email")}
          cancelLabel={t("Cancel")}
          confirming={resendMutation.isPending}
          error={resendError ? t(resendError) : undefined}
          onCancel={() => {
            setResendTarget(null);
            setResendError(null);
          }}
          onConfirm={() => {
            if (resendTarget) resendMutation.mutate(resendTarget.id);
          }}
        />

        <ConfirmDialog
          open={discardOpen}
          title={t("Discard unsaved changes?")}
          description={t("Your changes have not been saved. Discard them?")}
          confirmLabel={t("Discard")}
          cancelLabel={t("Keep editing")}
          destructive
          onCancel={() => setDiscardOpen(false)}
          onConfirm={() => {
            setDiscardOpen(false);
            navigate(`/admin-users${location.search}`);
          }}
        />
      </Stack>
    </AdminTablePage>
  );
}
