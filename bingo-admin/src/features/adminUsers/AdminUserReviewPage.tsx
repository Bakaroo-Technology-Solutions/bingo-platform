import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  Chip,
  Divider,
  FormControlLabel,
  FormGroup,
  MenuItem,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate, useParams } from "react-router-dom";
import {
  adminUserDetail,
  assignAdminUserStaffRoles,
  resendAdminUserActivation,
  resetAdminUserPassword,
  staffPermissions,
  staffRoles,
  updateAdminUser,
  type AdminUserUpdateRequest,
  type UserSummaryResponse,
} from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { StatusState } from "../../components/StatusState";
import { translateAdminStatus } from "../../i18n";
import { hasPermission, useSession } from "../../api/session";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";

const statusOptions = ["ACTIVE", "PENDING", "SUSPENDED", "DISABLED"] as const;

function getStatusTransitions(status: string) {
  if (status === "ACTIVE") return ["SUSPENDED"] as const;
  if (status === "SUSPENDED") return ["ACTIVE"] as const;
  return [] as const;
}

interface AdminUserEditState {
  displayName: string;
  phoneNumber: string;
  status: (typeof statusOptions)[number];
}

function toLocalPhoneNumber(phoneNumber: string | null) {
  if (!phoneNumber) return "";
  const normalized = phoneNumber.replace(/\D/g, "");
  return normalized.startsWith("251") && normalized.length === 12
    ? `0${normalized.slice(3)}`
    : phoneNumber;
}

function toAdminUserEditState(user: UserSummaryResponse): AdminUserEditState {
  return {
    displayName: user.displayName,
    phoneNumber: toLocalPhoneNumber(user.phoneNumber),
    status:
      statusOptions.find((status) => status === user.status) ?? "ACTIVE",
  };
}

export function AdminUserReviewPage() {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const session = useSession();
  const { userId: userIdParam } = useParams<{ userId: string }>();
  const userId = Number(userIdParam);
  const validUserId = Number.isSafeInteger(userId) && userId > 0;
  const [form, setForm] = useState<AdminUserEditState>({
    displayName: "",
    phoneNumber: "",
    status: "ACTIVE",
  });
  const [formError, setFormError] = useState<string | null>(null);
  const [phoneError, setPhoneError] = useState<string | null>(null);
  const [saveSuccess, setSaveSuccess] = useState<string | null>(null);
  const [resendDialogOpen, setResendDialogOpen] = useState(false);
  const [resetDialogOpen, setResetDialogOpen] = useState(false);
  const [resendError, setResendError] = useState<string | null>(null);
  const [resetError, setResetError] = useState<string | null>(null);
  const [activitySuccess, setActivitySuccess] = useState<string | null>(null);
  const [selectedStaffRoles, setSelectedStaffRoles] = useState<string[]>([]);
  const [staffRoleReason, setStaffRoleReason] = useState("");
  const userQuery = useQuery({
    queryKey: ["admin-user", userId],
    queryFn: () => adminUserDetail(userId),
    enabled: validUserId,
    refetchInterval: (query) => {
      const currentUser = query.state.data;
      if (currentUser?.status === "PENDING") {
        return currentUser.activationEmailStatus === "SENDING" ||
          currentUser.activationEmailStatus === "UNKNOWN" ||
          currentUser.activationEmailStatus === undefined
          ? 1000
          : false;
      }
      return currentUser?.status === "ACTIVE" &&
        currentUser.passwordResetEmailStatus === "SENDING"
        ? 1000
        : false;
    },
  });
  const canManageStaffRoles = hasPermission(session?.user, "ADMIN_ROLE_ASSIGN");
  const staffRolesQuery = useQuery({
    queryKey: ["staff-roles"],
    queryFn: staffRoles,
    enabled: canManageStaffRoles && Boolean(userQuery.data),
  });
  const staffPermissionsQuery = useQuery({
    queryKey: ["staff-permissions"],
    queryFn: staffPermissions,
    enabled: canManageStaffRoles && Boolean(userQuery.data),
  });
  useEffect(() => {
    if (!userQuery.data) return;
    setSelectedStaffRoles(userQuery.data.staffRoles ?? []);
    setStaffRoleReason("");
  }, [userQuery.data]);
  const staffRoleAssignmentMutation = useMutation({
    mutationFn: () =>
      assignAdminUserStaffRoles(userId, {
        roleKeys: selectedStaffRoles,
        expectedSecurityTokenVersion: userQuery.data!.securityTokenVersion,
        reason: staffRoleReason.trim(),
      }),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["admin-user", userId] }),
        queryClient.invalidateQueries({ queryKey: ["admin-users"] }),
      ]);
      setStaffRoleReason("");
    },
  });
  useEffect(() => {
    if (!userQuery.data) return;
    setForm(toAdminUserEditState(userQuery.data));
    setFormError(null);
    setPhoneError(null);
  }, [userQuery.data]);

  const updateMutation = useMutation({
    mutationFn: (request: AdminUserUpdateRequest) =>
      updateAdminUser(userId, request),
    onSuccess: async (updatedUser) => {
      queryClient.setQueryData(["admin-user", userId], updatedUser);
      await queryClient.invalidateQueries({ queryKey: ["admin-users"] });
      setForm(toAdminUserEditState(updatedUser));
      setFormError(null);
      setPhoneError(null);
      setSaveSuccess("Admin user updated.");
    },
    onError: (error) => {
      const message =
        getUserFacingErrorMessage(error) ??
        "Something went wrong. Please try again.";
      if (parseApiError(error).code === "PHONE_ALREADY_REGISTERED") {
        setPhoneError(message);
        setFormError(null);
        return;
      }
      setFormError(message);
    },
  });
  const invalidateAccountQueries = async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["admin-user", userId] }),
      queryClient.invalidateQueries({ queryKey: ["admin-users"] }),
    ]);
  };
  const resendMutation = useMutation({
    mutationFn: () => resendAdminUserActivation(userId),
    onSuccess: async () => {
      await invalidateAccountQueries();
      setResendDialogOpen(false);
      setResendError(null);
      setActivitySuccess("Activation email queued.");
    },
    onError: (error) => {
      setResendError(
        getUserFacingErrorMessage(error) ??
          "Something went wrong. Please try again.",
      );
    },
  });
  const resetPasswordMutation = useMutation({
    mutationFn: () => resetAdminUserPassword(userId),
    onSuccess: async () => {
      await invalidateAccountQueries();
      setResetDialogOpen(false);
      setResetError(null);
      setActivitySuccess(
        "Password reset email queued. The user must reset their password before signing in.",
      );
    },
    onError: (error) => {
      setResetError(
        getUserFacingErrorMessage(error) ??
          "Something went wrong. Please try again.",
      );
    },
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
  const isEditingOwnAccount = user.id === session?.user.id;
  const availableStatusTransitions = getStatusTransitions(user.status);
  const activationStatus = user.activationEmailStatus;
  const passwordResetStatus = user.passwordResetEmailStatus;
  const isSendingActivation = activationStatus === "SENDING";
  const isSendingPasswordReset = passwordResetStatus === "SENDING";
  const hasChanges =
    form.displayName !== user.displayName ||
    form.phoneNumber !== toLocalPhoneNumber(user.phoneNumber) ||
    form.status !== user.status;

  const saveChanges = () => {
    if (!form.displayName.trim()) {
      setFormError("Enter a display name.");
      return;
    }
    if (form.phoneNumber && !/^\d{10}$/.test(form.phoneNumber)) {
      setPhoneError("Enter exactly 10 digits.");
      setFormError(null);
      return;
    }
    if (!statusOptions.some((status) => status === form.status)) {
      setFormError("Choose a valid status.");
      return;
    }

    setFormError(null);
    setPhoneError(null);
    updateMutation.mutate({
      displayName: form.displayName.trim(),
      email: user.email,
      phoneNumber: form.phoneNumber || null,
      status: form.status,
    });
  };

  return (
    <AdminTablePage>
      <Stack spacing={3}>
        <AdminPageHeader
          title={t("Review admin user")}
          actions={<Button onClick={goBack}>{t("Back to admin users")}</Button>}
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
              sx={{
                display: "grid",
                gridTemplateColumns: {
                  xs: "minmax(0, 1fr)",
                  md: "minmax(0, 2fr) minmax(280px, 1fr)",
                },
                gap: 3,
              }}
            >
              <Stack spacing={2} minWidth={0}>
              <TextField
                label={t("Display name")}
                value={form.displayName}
                onChange={(event) => {
                  setForm((current) => ({
                    ...current,
                    displayName: event.target.value,
                  }));
                  setFormError(null);
                  setSaveSuccess(null);
                }}
                disabled={updateMutation.isPending}
                fullWidth
                required
              />
              <TextField
                label={t("Phone number (optional)")}
                value={form.phoneNumber}
                onChange={(event) => {
                  setForm((current) => ({
                    ...current,
                    phoneNumber: event.target.value
                      .replace(/\D/g, "")
                      .slice(0, 10),
                  }));
                  setPhoneError(null);
                  setFormError(null);
                  setSaveSuccess(null);
                }}
                disabled={updateMutation.isPending}
                fullWidth
                error={Boolean(phoneError)}
                helperText={
                  phoneError
                    ? t(phoneError)
                    : t("Leave blank or enter exactly 10 digits.")
                }
                inputProps={{ inputMode: "numeric", maxLength: 10 }}
              />
              <Box component="div">
                <TextField
                  select
                  label={t("Status")}
                  value={form.status === user.status ? "" : form.status}
                  SelectProps={{
                    displayEmpty: true,
                    renderValue: (value) =>
                      value
                        ? translateAdminStatus(String(value), t)
                        : translateAdminStatus(user.status, t),
                  }}
                  InputLabelProps={{ shrink: true }}
                  onChange={(event) => {
                    const value = event.target.value;
                    const nextStatus = statusOptions.find(
                      (status) => status === value,
                    );
                    if (nextStatus) {
                      setForm((current) => ({
                        ...current,
                        status: nextStatus,
                      }));
                      setFormError(null);
                      setSaveSuccess(null);
                    }
                  }}
                  disabled={
                    isEditingOwnAccount ||
                    availableStatusTransitions.length === 0 ||
                    updateMutation.isPending
                  }
                  helperText={
                    isEditingOwnAccount
                      ? t("You cannot change your own account status.")
                      : user.status === "PENDING"
                        ? t(
                            "Status stays pending until the invited user activates the account.",
                          )
                        : user.status === "DISABLED"
                          ? t(
                              "Disabled accounts are permanently deactivated and cannot be reactivated.",
                            )
                          : undefined
                  }
                  fullWidth
                >
                  {availableStatusTransitions.map((status) => (
                    <MenuItem key={status} value={status}>
                      {translateAdminStatus(status, t)}
                    </MenuItem>
                  ))}
                </TextField>
              </Box>
              {formError ? (
                <Alert severity="error">
                  {t(formError)}
                </Alert>
              ) : null}
              {saveSuccess ? (
                <Alert severity="success" role="status">
                  {t(saveSuccess)}
                </Alert>
              ) : null}
              {hasChanges ? (
                <Stack
                  direction="row"
                  justifyContent="flex-end"
                  spacing={1}
                  sx={{ pt: 1 }}
                >
                  <Button
                    disabled={updateMutation.isPending}
                    onClick={() => {
                      setForm(toAdminUserEditState(user));
                      setFormError(null);
                      setPhoneError(null);
                      setSaveSuccess(null);
                    }}
                  >
                    {t("Cancel")}
                  </Button>
                  <Button
                    variant="contained"
                    disabled={updateMutation.isPending}
                    onClick={saveChanges}
                  >
                    {updateMutation.isPending ? t("Saving...") : t("Save changes")}
                  </Button>
                </Stack>
              ) : null}
              </Stack>
              <Stack
                component="section"
                aria-label={t("Account information")}
                spacing={2}
                sx={{
                  minWidth: 0,
                  borderLeft: { md: 1 },
                  borderTop: { xs: 1, md: 0 },
                  borderColor: "divider",
                  pl: { md: 3 },
                  pt: { xs: 2, md: 0 },
                }}
              >
                <Typography component="h3" variant="subtitle1" fontWeight={600}>
                  {t("Account information")}
                </Typography>
                <Detail label={t("Email")} value={user.email} />
                <Box component="div">
                  <Typography component="dt" variant="caption" color="text.secondary">
                    {t("Identity type")}
                  </Typography>
                  <Typography component="dd" variant="body2" sx={{ m: 0 }}>
                    {user.identityType}
                  </Typography>
                </Box>
                <Detail
                  label={t("Last login")}
                  value={
                    user.lastLoginAt
                      ? formatEthiopianDateTime(user.lastLoginAt)
                      : t("Not recorded")
                  }
                />
                <Divider />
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
                  <Detail
                    label={t("Created at")}
                    value={formatEthiopianDateTime(user.createdAt)}
                  />
                  <Detail
                    label={t("Created by")}
                    value={user.createdByDisplayName || t("Not recorded")}
                  />
                  <Detail
                    label={t("Updated at")}
                    value={formatEthiopianDateTime(user.updatedAt)}
                  />
                  <Detail
                    label={t("Updated by")}
                    value={user.updatedByDisplayName || t("Not recorded")}
                  />
                </Box>
              </Stack>
            </Box>
          </CardContent>
        </Card>

        <Card component="section" aria-label={t("Staff roles and permissions")}>
          <CardContent>
            <Stack spacing={2}>
              <Box>
                <Typography component="h2" variant="h6">
                  {t("Staff roles and permissions")}
                </Typography>
                <Typography color="text.secondary" variant="body2">
                  {t("Effective permissions are calculated from active staff roles.")}
                </Typography>
              </Box>
              <Stack direction="row" spacing={1} flexWrap="wrap">
                {(user.staffRoles ?? []).length > 0 ? (
                  (user.staffRoles ?? []).map((roleKey) => (
                    <Chip key={roleKey} label={staffRolesQuery.data?.find((role) => role.roleKey === roleKey)?.displayName ?? roleKey} size="small" />
                  ))
                ) : (
                  <Typography color="text.secondary" variant="body2">
                    {t("No staff roles assigned")}
                  </Typography>
                )}
              </Stack>
              <Box>
                <Typography component="h3" variant="subtitle2" gutterBottom>
                  {t("Effective permissions")}
                </Typography>
                <Stack direction="row" spacing={1} useFlexGap flexWrap="wrap">
                  {(user.effectivePermissions ?? []).length > 0 ? (
                    (user.effectivePermissions ?? []).map((permissionKey) => {
                      const permission = staffPermissionsQuery.data?.find((item) => item.key === permissionKey);
                      return (
                        <Chip
                          key={permissionKey}
                          label={permission ? `${permissionKey} — ${permission.description}` : permissionKey}
                          color={permission?.sensitive ? "warning" : "default"}
                          size="small"
                          variant="outlined"
                        />
                      );
                    })
                  ) : (
                    <Typography color="text.secondary" variant="body2">
                      {t("No effective permissions")}
                    </Typography>
                  )}
                </Stack>
              </Box>
              {canManageStaffRoles && isActive && !isEditingOwnAccount &&
              user.identityType === "STAFF" ? (
                <Box component="section" aria-label={t("Assign staff roles")}>
                  <Divider sx={{ my: 1 }} />
                  <Typography component="h3" variant="subtitle1" gutterBottom>
                    {t("Assign staff roles")}
                  </Typography>
                  {staffRolesQuery.isLoading ? (
                    <Typography color="text.secondary" variant="body2">
                      {t("Loading staff roles")}
                    </Typography>
                  ) : staffRolesQuery.error ? (
                    <Alert severity="error">
                      {t(getUserFacingErrorMessage(staffRolesQuery.error) ?? "Unable to load staff roles")}
                    </Alert>
                  ) : (
                    <>
                      <FormGroup>
                        {(staffRolesQuery.data ?? [])
                          .filter((role) => role.active)
                          .map((role) => (
                            <FormControlLabel
                              key={role.roleKey}
                              control={
                                <Checkbox
                                  checked={selectedStaffRoles.includes(role.roleKey)}
                                  disabled={staffRoleAssignmentMutation.isPending}
                                  onChange={(event) =>
                                    setSelectedStaffRoles((current) =>
                                      event.target.checked
                                        ? [...new Set([...current, role.roleKey])]
                                        : current.filter((key) => key !== role.roleKey),
                                    )
                                  }
                                />
                              }
                              label={`${role.displayName} — ${role.description}`}
                            />
                          ))}
                      </FormGroup>
                      <TextField
                        label={t("Reason for role assignment")}
                        value={staffRoleReason}
                        onChange={(event) => setStaffRoleReason(event.target.value)}
                        disabled={staffRoleAssignmentMutation.isPending}
                        required
                        fullWidth
                        multiline
                        minRows={2}
                        inputProps={{ maxLength: 500 }}
                      />
                      {staffRoleAssignmentMutation.error ? (
                        <Alert severity="error">
                          {t(
                            getUserFacingErrorMessage(staffRoleAssignmentMutation.error) ??
                              "Unable to update staff roles",
                          )}
                        </Alert>
                      ) : null}
                      {staffRoleAssignmentMutation.isSuccess ? (
                        <Alert severity="success" role="status">
                          {t("Staff roles updated. The account's existing tokens were revoked.")}
                        </Alert>
                      ) : null}
                      <Box display="flex" justifyContent="flex-end">
                        <Button
                          variant="contained"
                          disabled={
                            staffRoleAssignmentMutation.isPending ||
                            !staffRoleReason.trim() ||
                            JSON.stringify([...selectedStaffRoles].sort()) ===
                              JSON.stringify([...(user.staffRoles ?? [])].sort())
                          }
                          onClick={() => staffRoleAssignmentMutation.mutate()}
                        >
                          {staffRoleAssignmentMutation.isPending ? t("Saving...") : t("Save staff roles")}
                        </Button>
                      </Box>
                    </>
                  )}
                </Box>
              ) : null}
            </Stack>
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
                  <Button
                    size="small"
                    variant="outlined"
                    disabled={
                      isEditingOwnAccount ||
                      resendMutation.isPending ||
                      isSendingActivation
                    }
                    title={
                      isEditingOwnAccount
                        ? t("You cannot resend an activation email to your own account.")
                        : undefined
                    }
                    onClick={() => {
                      setResendError(null);
                      setActivitySuccess(null);
                      setResendDialogOpen(true);
                    }}
                  >
                    {resendMutation.isPending || isSendingActivation
                      ? t("Sending...")
                      : t("Resend activation email")}
                  </Button>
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
                  <Button
                    size="small"
                    color="warning"
                    sx={{ alignSelf: "flex-start" }}
                    disabled={
                      isEditingOwnAccount ||
                      resetPasswordMutation.isPending ||
                      isSendingPasswordReset
                    }
                    title={
                      isEditingOwnAccount
                        ? t("You cannot send a password reset link to your own account.")
                        : undefined
                    }
                    onClick={() => {
                      setResetError(null);
                      setActivitySuccess(null);
                      setResetDialogOpen(true);
                    }}
                  >
                    {resetPasswordMutation.isPending || isSendingPasswordReset
                      ? t("Sending...")
                      : t("Reset password")}
                  </Button>
                </>
              ) : null}
              {activitySuccess ? (
                <Alert severity="success" role="status">
                  {t(activitySuccess)}
                </Alert>
              ) : null}
              {!isPending && !isActive ? (
                <Typography color="text.secondary">
                  {t("No email activity is available for this account status.")}
                </Typography>
              ) : null}
            </Stack>
          </CardContent>
        </Card>
        <ConfirmDialog
          open={resendDialogOpen}
          title={t("Resend activation email?")}
          description={t(
            "A new activation link will be sent to {{email}}. The previous activation link will stop working.",
            { email: user.email },
          )}
          confirmLabel={t("Send activation email")}
          cancelLabel={t("Cancel")}
          confirming={resendMutation.isPending}
          error={resendError ? t(resendError) : undefined}
          onCancel={() => {
            setResendDialogOpen(false);
            setResendError(null);
          }}
          onConfirm={() => resendMutation.mutate()}
        />
        <ConfirmDialog
          open={resetDialogOpen}
          title={t("Send password reset link?")}
          description={t(
            "A reset link will be sent to {{email}}. They cannot sign in until they choose a new password.",
            { email: user.email },
          )}
          confirmLabel={t("Send reset link")}
          cancelLabel={t("Cancel")}
          confirming={resetPasswordMutation.isPending}
          error={resetError ? t(resetError) : undefined}
          onCancel={() => {
            setResetDialogOpen(false);
            setResetError(null);
          }}
          onConfirm={() => resetPasswordMutation.mutate()}
        />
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
