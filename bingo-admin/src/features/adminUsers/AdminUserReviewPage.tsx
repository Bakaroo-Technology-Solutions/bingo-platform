import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  Chip,
  CircularProgress,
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
  staffRoleAssignmentReasons,
  updateAdminUser,
  type AdminUserUpdateRequest,
  type UserSummaryResponse,
} from "../../api/admin";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { AdminTablePage } from "../../components/AdminTablePage";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { StatusState } from "../../components/StatusState";
import { translateAdminRole, translateAdminRoleDescription, translateAdminStatus } from "../../i18n";
import { hasPermission, useSession } from "../../api/session";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { operationalStaffRoleKeys, operationalStaffRoles } from "./staffRoleCatalog";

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
  const { t, i18n } = useTranslation();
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
  const [detailsEditing, setDetailsEditing] = useState(false);
  const [staffRolesEditing, setStaffRolesEditing] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [phoneError, setPhoneError] = useState<string | null>(null);
  const [saveSuccess, setSaveSuccess] = useState<string | null>(null);
  const [resendDialogOpen, setResendDialogOpen] = useState(false);
  const [resetDialogOpen, setResetDialogOpen] = useState(false);
  const [resendError, setResendError] = useState<string | null>(null);
  const [resetError, setResetError] = useState<string | null>(null);
  const [activitySuccess, setActivitySuccess] = useState<string | null>(null);
  const [selectedStaffRoles, setSelectedStaffRoles] = useState<string[]>([]);
  const [staffRoleReasonCode, setStaffRoleReasonCode] = useState("");
  const [staffRoleReasonDetails, setStaffRoleReasonDetails] = useState("");
  const [staffRoleReplaceConfirmOpen, setStaffRoleReplaceConfirmOpen] = useState(false);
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
  const canManageStaffAccount = hasPermission(session?.user, "ADMIN_USER_STATUS_MANAGE");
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
  const staffRoleAssignmentReasonsQuery = useQuery({
    queryKey: ["staff-role-assignment-reasons"],
    queryFn: staffRoleAssignmentReasons,
    enabled: canManageStaffRoles && Boolean(userQuery.data) && staffRolesEditing,
  });
  useEffect(() => {
    if (!userQuery.data) return;
    setSelectedStaffRoles(operationalStaffRoleKeys(userQuery.data.staffRoles));
    setStaffRoleReasonCode("");
    setStaffRoleReasonDetails("");
    setStaffRolesEditing(false);
  }, [userQuery.data]);
  const staffRoleAssignmentMutation = useMutation({
    mutationFn: () =>
      assignAdminUserStaffRoles(userId, {
        roleKeys: selectedStaffRoles,
        expectedSecurityTokenVersion: userQuery.data!.securityTokenVersion,
        reasonCode: staffRoleReasonCode,
        reasonDetails: staffRoleReasonDetails.trim() || null,
      }),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["admin-user", userId] }),
        queryClient.invalidateQueries({ queryKey: ["admin-users"] }),
      ]);
      setStaffRoleReasonCode("");
      setStaffRoleReasonDetails("");
      setStaffRolesEditing(false);
    },
  });
  useEffect(() => {
    if (!userQuery.data) return;
    setForm(toAdminUserEditState(userQuery.data));
    setFormError(null);
    setPhoneError(null);
    setDetailsEditing(false);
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
      setDetailsEditing(false);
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
  const onboardingState = user.onboardingState ?? (
    user.status === "ACTIVE" ? "ACTIVE"
      : user.status === "SUSPENDED" ? "SUSPENDED"
        : user.status === "DISABLED" ? "DISABLED"
          : (user.effectivePermissions ?? []).length > 0
            ? "READY_FOR_ACTIVATION"
            : "PENDING_ROLE_ASSIGNMENT"
  );
  const availableStatusTransitions = getStatusTransitions(user.status);
  const activationStatus = user.activationEmailStatus;
  const passwordResetStatus = user.passwordResetEmailStatus;
  const isSendingActivation = activationStatus === "SENDING";
  const isSendingPasswordReset = passwordResetStatus === "SENDING";
  const hasChanges =
    form.displayName !== user.displayName ||
    form.phoneNumber !== toLocalPhoneNumber(user.phoneNumber) ||
    form.status !== user.status;
  const currentPermissions = new Set(user.effectivePermissions ?? []);
  const delegablePermissions = new Set(
    (staffPermissionsQuery.data ?? [])
      .filter((permission) => permission.delegable)
      .map((permission) => permission.key),
  );
  const proposedPermissions = new Set(
    (staffRolesQuery.data ?? [])
      .filter((role) => role.active && selectedStaffRoles.includes(role.roleKey))
      .flatMap((role) => role.permissions),
  );
  const permissionsToAdd = [...proposedPermissions].filter((permission) => !currentPermissions.has(permission)).sort();
  const permissionsToRemove = [...currentPermissions].filter((permission) => !proposedPermissions.has(permission)).sort();
  const canGrantRole = (roleKey: string) => {
    const role = staffRolesQuery.data?.find((item) => item.roleKey === roleKey);
    if (!role) return false;
    return role.permissions
      .filter((permission) => !currentPermissions.has(permission))
      .every((permission) => delegablePermissions.has(permission));
  };
  const reasonDetailsRequired = staffRoleReasonCode === "OTHER";
  const reasonDetailsMissing = reasonDetailsRequired && !staffRoleReasonDetails.trim();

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
    <Box className="admin-workspace-panel" sx={{ minWidth: 0, p: { xs: 1, sm: 1.5 } }}>
      <Stack
        spacing={1}
        sx={{ "& .MuiCardContent-root": { p: 1.25, "&:last-child": { pb: 1.25 } } }}
      >
        <AdminPageHeader
          title={t("Review admin user")}
          actions={
            <Stack direction="row" spacing={1} alignItems="center">
              <AdminStatusChip
                status={user.status}
                label={translateAdminStatus(user.status, t)}
              />
              {isPending && canManageStaffAccount && onboardingState === "READY_FOR_ACTIVATION" ? (
                <Button
                  size="small"
                  variant="outlined"
                  disabled={isEditingOwnAccount || resendMutation.isPending || isSendingActivation}
                  title={isEditingOwnAccount ? t("You cannot resend an activation email to your own account.") : undefined}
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
              ) : null}
              {isActive && canManageStaffAccount ? (
                <Button
                  size="small"
                  variant="outlined"
                  color="warning"
                  disabled={isEditingOwnAccount || resetPasswordMutation.isPending || isSendingPasswordReset}
                  title={isEditingOwnAccount ? t("You cannot send a password reset link to your own account.") : undefined}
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
              ) : null}
              <Button onClick={goBack}>{t("Back to admin users")}</Button>
            </Stack>
          }
          refresh={{
            isFetching: userQuery.isFetching,
            failed: userQuery.isRefetchError,
            error: userQuery.error,
            onRefresh: () => userQuery.refetch(),
          }}
        />
        <Box
          sx={{
            display: "grid",
            gridTemplateColumns: { xs: "minmax(0, 1fr)", lg: "minmax(320px, 0.9fr) minmax(0, 1.1fr)" },
            gridTemplateAreas: {
              xs: '"account" "access" "activity"',
              lg: '"account access" "activity access"',
            },
            gap: 1,
            alignItems: "start",
          }}
        >
          <Card component="section" aria-label={t("Account details")} sx={{ gridArea: "account" }}>
            <CardContent>
              <Stack spacing={1.25}>
                <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
                  <Typography component="h2" variant="h6">
                    {t("Account details")}
                  </Typography>
                  {detailsEditing && canManageStaffAccount ? (
                    <Button
                      type="button"
                      onClick={() => {
                        setForm(toAdminUserEditState(user));
                        setFormError(null);
                        setPhoneError(null);
                        setSaveSuccess(null);
                        setDetailsEditing(false);
                      }}
                      disabled={updateMutation.isPending}
                    >
                      {t("Cancel")}
                    </Button>
                  ) : (
                    canManageStaffAccount ? <Button variant="outlined" onClick={() => setDetailsEditing(true)}>
                      {t("Edit details")}
                    </Button> : null
                  )}
                </Stack>
                {detailsEditing ? (
                  <Stack
                    component="form"
                    spacing={1.25}
                    onSubmit={(event) => {
                      event.preventDefault();
                      saveChanges();
                    }}
                  >
                    <TextField
                      label={t("Display name")}
                      value={form.displayName}
                      onChange={(event) => {
                        setForm((current) => ({ ...current, displayName: event.target.value }));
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
                          phoneNumber: event.target.value.replace(/\D/g, "").slice(0, 10),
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
                        const nextStatus = statusOptions.find((status) => status === event.target.value);
                        if (nextStatus) {
                          setForm((current) => ({ ...current, status: nextStatus }));
                          setFormError(null);
                          setSaveSuccess(null);
                        }
                      }}
                      disabled={
                        !canManageStaffAccount ||
                        isEditingOwnAccount ||
                        availableStatusTransitions.length === 0 ||
                        updateMutation.isPending
                      }
                      helperText={
                        isEditingOwnAccount
                          ? t("You cannot change your own account status.")
                          : user.status === "PENDING"
                            ? t("Status stays pending until the invited user activates the account.")
                            : user.status === "DISABLED"
                              ? t("Disabled accounts are permanently deactivated and cannot be reactivated.")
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
                    {formError ? <Alert severity="error">{t(formError)}</Alert> : null}
                    {phoneError && !formError ? <Alert severity="error">{t(phoneError)}</Alert> : null}
                    <Box display="flex" justifyContent="flex-end">
                      <Button
                        type="submit"
                        variant="contained"
                        disabled={!hasChanges || updateMutation.isPending}
                      >
                        {updateMutation.isPending ? t("Saving...") : t("Save changes")}
                      </Button>
                    </Box>
                  </Stack>
                ) : (
                  <Box
                    component="dl"
                    sx={{
                      display: "grid",
                      gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(2, minmax(0, 1fr))" },
                      gap: 1.25,
                      m: 0,
                    }}
                  >
                    <Detail label={t("Display name")} value={user.displayName} />
                    <Detail label={t("Phone number")} value={user.phoneNumber ? toLocalPhoneNumber(user.phoneNumber) : t("Not provided")} />
                    <Box component="div">
                      <Typography component="dt" variant="caption" color="text.secondary">
                        {t("Status")}
                      </Typography>
                      <Box component="dd" sx={{ m: 0, mt: 0.5 }}>
                        <AdminStatusChip status={user.status} label={translateAdminStatus(user.status, t)} size="small" />
                      </Box>
                    </Box>
                  </Box>
                )}
                {saveSuccess ? (
                  <Alert severity="success" role="status">{t(saveSuccess)}</Alert>
                ) : null}
                <Divider />
                <Box component="section" aria-label={t("Account information")}>
                  <Typography component="h3" variant="subtitle1" fontWeight={600}>
                    {t("Account information")}
                  </Typography>
                  <Box
                    component="dl"
                    sx={{
                      display: "grid",
                      gridTemplateColumns: { xs: "minmax(0, 1fr)", md: "repeat(3, minmax(0, 1fr))" },
                      gap: 1.25,
                      m: 0,
                    }}
                  >
                    <Detail label={t("Email")} value={user.email} />
                    <Detail label={t("Identity type")} value={user.identityType ?? t("Not recorded")} />
                    <Detail
                      label={t("Last login")}
                      value={user.lastLoginAt ? formatEthiopianDateTime(user.lastLoginAt) : t("Not recorded")}
                    />
                  </Box>
                  <Divider />
                  <Box
                    component="dl"
                    sx={{
                      display: "grid",
                      gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(2, minmax(0, 1fr))", lg: "repeat(4, minmax(0, 1fr))" },
                      gap: 1.25,
                      m: 0,
                    }}
                  >
                    <Detail label={t("Created at")} value={formatEthiopianDateTime(user.createdAt)} />
                    <Detail label={t("Created by")} value={user.createdByDisplayName || t("Not recorded")} />
                    <Detail label={t("Updated at")} value={formatEthiopianDateTime(user.updatedAt)} />
                    <Detail label={t("Updated by")} value={user.updatedByDisplayName || t("Not recorded")} />
                  </Box>
                </Box>
              </Stack>
            </CardContent>
          </Card>
        <Card component="section" aria-label={t("Staff roles and permissions")} sx={{ gridArea: "access" }}>
          <CardContent>
            <Stack spacing={1.25}>
              <Alert severity={onboardingState === "AWAITING_INDEPENDENT_APPROVAL" ? "warning" : "info"}>
                {t("onboarding.status")}: {t(`onboarding.${onboardingState}`)}
              </Alert>
              {onboardingState === "PENDING_ROLE_ASSIGNMENT" ? <Alert severity="info">
                {t("Assign an initial staff role before this user activates their account.")}
              </Alert> : null}
              {onboardingState === "AWAITING_INDEPENDENT_APPROVAL" ? <Alert severity="warning">
                {t("Initial staff roles are awaiting independent approval. Unapproved permissions are not active.")}
              </Alert> : null}
              <Box>
                <Typography component="h2" variant="h6">{t("Staff roles and permissions")}</Typography>
                <Typography color="text.secondary" variant="body2">
                  {t("Effective permissions are inherited from all assigned active staff roles.")}
                </Typography>
              </Box>
              <Box
                sx={{
                  display: "grid",
                  gridTemplateColumns: "minmax(0, 1fr)",
                  gap: 1.5,
                  alignItems: "start",
                }}
              >
                <Stack component="section" aria-label={t("Assigned staff roles")} spacing={0.75}>
                  <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
                    <Typography component="h3" variant="subtitle1" fontWeight={600}>
                      {t("Assigned staff roles")}
                    </Typography>
                    {canManageStaffRoles && (isActive || isPending) && !isEditingOwnAccount && user.identityType === "STAFF" ? (
                      <Button
                        size="small"
                        variant={staffRolesEditing ? "text" : "outlined"}
                        onClick={() => {
                          if (staffRolesEditing) {
                            setSelectedStaffRoles(user.staffRoles ?? []);
                            setStaffRoleReasonCode("");
                            setStaffRoleReasonDetails("");
                            setStaffRolesEditing(false);
                          } else {
                            staffRoleAssignmentMutation.reset();
                            setStaffRolesEditing(true);
                          }
                        }}
                      >
                        {staffRolesEditing ? t("Cancel") : t("Manage roles")}
                      </Button>
                    ) : null}
                  </Stack>
                  {!staffRolesEditing ? (
                    <Stack direction="row" spacing={1} useFlexGap flexWrap="wrap">
                      {operationalStaffRoleKeys(user.staffRoles).length > 0 ? (
                        operationalStaffRoleKeys(user.staffRoles).map((roleKey) => (
                          <Chip
                            key={roleKey}
                            label={translateAdminRole(
                              roleKey,
                              t,
                              staffRolesQuery.data?.find((role) => role.roleKey === roleKey)?.displayName,
                            )}
                            size="small"
                          />
                        ))
                      ) : (
                        <Typography color="text.secondary" variant="body2">
                          {t("No staff roles assigned")}
                        </Typography>
                      )}
                    </Stack>
                  ) : null}
                  {staffRolesEditing ? (
                    staffRolesQuery.isPending || staffRoleAssignmentReasonsQuery.isPending ? (
                      <Stack direction="row" spacing={1} alignItems="center" role="status">
                        <CircularProgress size={18} />
                        <Typography color="text.secondary" variant="body2">{t("Loading staff roles")}</Typography>
                      </Stack>
                    ) : staffRolesQuery.error || staffRoleAssignmentReasonsQuery.error ? (
                      <Alert severity="error">
                        {t(getUserFacingErrorMessage(
                          staffRolesQuery.error ?? staffRoleAssignmentReasonsQuery.error,
                        ) ?? "Unable to load staff roles")}
                        <Button
                          size="small"
                          onClick={() => {
                            void staffRolesQuery.refetch();
                            void staffRoleAssignmentReasonsQuery.refetch();
                          }}
                        >
                          {t("Retry")}
                        </Button>
                      </Alert>
                    ) : (
                      <Stack spacing={0.75}>
                        <FormGroup>
                          {operationalStaffRoles(staffRolesQuery.data)
                            .filter((role) => role.active)
                            .map((role) => (
                              <FormControlLabel
                                key={role.roleKey}
                                control={
                                  <Checkbox
                                    checked={selectedStaffRoles.includes(role.roleKey)}
                                    disabled={
                                      staffRoleAssignmentMutation.isPending ||
                                      (!selectedStaffRoles.includes(role.roleKey) && !canGrantRole(role.roleKey))
                                    }
                                    onChange={(event) =>
                                      setSelectedStaffRoles((current) =>
                                        event.target.checked
                                          ? [...new Set([...current, role.roleKey])]
                                          : current.filter((key) => key !== role.roleKey),
                                      )
                                    }
                                  />
                                }
                                label={
                                  <Stack>
                                    <Typography variant="body2" fontWeight={600}>
                                      {translateAdminRole(role.roleKey, t, role.displayName)}
                                    </Typography>
                                    <Typography variant="caption" color="text.secondary">
                                      {translateAdminRoleDescription(role.roleKey, role.description, t)}
                                    </Typography>
                                    {!selectedStaffRoles.includes(role.roleKey) && !canGrantRole(role.roleKey) ? (
                                      <Typography variant="caption" color="text.secondary">
                                        {t("Outside your delegation scope")}
                                      </Typography>
                                    ) : null}
                                  </Stack>
                                }
                              />
                            ))}
                        </FormGroup>
                        <TextField
                          select
                          label={t("Reason for role assignment")}
                          value={staffRoleReasonCode}
                          onChange={(event) => setStaffRoleReasonCode(event.target.value)}
                          disabled={staffRoleAssignmentMutation.isPending}
                          required
                          helperText={
                            reasonDetailsMissing
                              ? t("Additional details are required when Other is selected.")
                              : !staffRoleReasonCode
                                ? t("Select a reason to enable saving.")
                                : undefined
                          }
                          fullWidth
                        >
                          <MenuItem value="" disabled>{t("Select a reason")}</MenuItem>
                          {(staffRoleAssignmentReasonsQuery.data ?? []).map((reason) => (
                            <MenuItem key={reason.code} value={reason.code}>
                              {i18n.language.startsWith("am") ? reason.labelAm : reason.labelEn}
                            </MenuItem>
                          ))}
                        </TextField>
                        <TextField
                          label={t("Additional details")}
                          value={staffRoleReasonDetails}
                          onChange={(event) => setStaffRoleReasonDetails(event.target.value)}
                          disabled={staffRoleAssignmentMutation.isPending}
                          required={reasonDetailsRequired}
                          error={reasonDetailsMissing}
                          helperText={t("Additional details are optional unless Other is selected.")}
                          fullWidth
                          multiline
                          minRows={2}
                          inputProps={{ maxLength: 500 }}
                        />
                        {!staffRolesQuery.isPending && !staffRolesQuery.error
                          && (permissionsToAdd.length > 0 || permissionsToRemove.length > 0) ? (
                            <Alert severity="info">
                              {permissionsToAdd.length > 0 ? (
                                <Typography variant="body2">
                                  {t("Permissions to add")}: {permissionsToAdd.join(", ")}
                                </Typography>
                              ) : null}
                              {permissionsToRemove.length > 0 ? (
                                <Typography variant="body2">
                                  {t("Permissions to remove")}: {permissionsToRemove.join(", ")}
                                </Typography>
                              ) : null}
                            </Alert>
                          ) : null}
                        {staffRoleAssignmentMutation.error ? (
                          <Alert severity="error">
                            {t({
                              STAFF_ROLE_REASON_REQUIRED: "Select a reason to enable saving.",
                              STAFF_ROLE_REASON_UNSUPPORTED: "Select a supported reason for this role change.",
                              STAFF_ROLE_REASON_DETAILS_REQUIRED: "Additional details are required when Other is selected.",
                              STAFF_ROLE_REASON_DETAILS_TOO_LONG: "Additional details cannot exceed 500 characters.",
                            }[parseApiError(staffRoleAssignmentMutation.error).code]
                              ?? getUserFacingErrorMessage(staffRoleAssignmentMutation.error)
                              ?? "Unable to update staff roles")}
                          </Alert>
                        ) : null}
                        <Box display="flex" justifyContent="flex-end">
                          <Button
                            variant="contained"
                            disabled={
                              staffRoleAssignmentMutation.isPending ||
                              !staffRoleReasonCode ||
                              reasonDetailsMissing ||
                              JSON.stringify([...selectedStaffRoles].sort()) ===
                                JSON.stringify([...(user.staffRoles ?? [])].sort())
                            }
                            onClick={() => setStaffRoleReplaceConfirmOpen(true)}
                          >
                            {staffRoleAssignmentMutation.isPending ? t("Saving...") : t("Save staff roles")}
                          </Button>
                        </Box>
                      </Stack>
                    )
                  ) : null}
                  {staffRoleAssignmentMutation.isSuccess ? (
                    <Alert severity="success" role="status">
                      {staffRoleAssignmentMutation.data.accessRequestStatus === "PENDING"
                        ? t("Safe role changes are applied. Sensitive permissions remain unavailable until independent approval.")
                        : t("Staff roles updated. The account's existing tokens were revoked.")}
                    </Alert>
                  ) : null}
                </Stack>

                <Stack component="section" aria-label={t("Effective permissions")} spacing={0.75}>
                  <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
                    <Typography component="h3" variant="subtitle1" fontWeight={600}>
                      {t("Effective permissions")}
                    </Typography>
                    <Chip size="small" label={(user.effectivePermissions ?? []).length} />
                  </Stack>
                  <Typography variant="body2" color="text.secondary">
                    {t("Effective permissions are inherited from all assigned active staff roles.")}
                  </Typography>
                  {(user.effectivePermissions ?? []).length > 0 ? (
                    <Box
                      component="div"
                      sx={{
                        display: "grid",
                        gridTemplateColumns: { xs: "minmax(0, 1fr)", md: "repeat(2, minmax(0, 1fr))" },
                        columnGap: 2,
                        rowGap: 0.5,
                      }}
                    >
                      {(user.effectivePermissions ?? []).map((permissionKey) => {
                        const permission = staffPermissionsQuery.data?.find((item) => item.key === permissionKey);
                        return (
                          <Stack
                            key={permissionKey}
                            direction="row"
                            justifyContent="space-between"
                            alignItems="flex-start"
                            gap={1}
                            sx={{ borderBottom: "1px solid", borderColor: "divider", pb: 0.5 }}
                          >
                            <Box sx={{ minWidth: 0 }}>
                              <Typography variant="body2" fontWeight={600} sx={{ overflowWrap: "anywhere" }}>
                                {permissionKey}
                              </Typography>
                              {permission?.description ? (
                                <Typography variant="caption" color="text.secondary">
                                  {permission.description}
                                </Typography>
                              ) : null}
                            </Box>
                            {permission?.sensitive ? (
                              <Chip size="small" color="warning" label={t("Sensitive")} />
                            ) : null}
                          </Stack>
                        );
                      })}
                    </Box>
                  ) : (
                    <Typography color="text.secondary" variant="body2">
                      {t("No effective permissions")}
                    </Typography>
                  )}
                </Stack>
              </Box>
            </Stack>
          </CardContent>
        </Card>

        <Card component="section" aria-label={t("Account activity")} sx={{ gridArea: "activity" }}>
          <CardContent>
            <Stack spacing={1}>
              <Typography component="h2" variant="h6">{t("Account activity")}</Typography>
              {isPending ? (
                <Stack spacing={0.5}>
                  <Typography variant="subtitle2" fontWeight={600}>{t("Activation email")}</Typography>
                  <Detail
                    label={t("Activation email status")}
                    value={t(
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
                  />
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
                </Stack>
              ) : null}
              {isActive ? (
                <Stack spacing={0.5}>
                  <Typography variant="subtitle2" fontWeight={600}>{t("Password reset")}</Typography>
                  <Detail
                    label={t("Password reset email status")}
                    value={t(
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
                  />
                  <Detail
                    label={t("Password reset email status date")}
                    value={
                      user.passwordResetEmailStatusUpdatedAt
                        ? formatEthiopianDateTime(user.passwordResetEmailStatusUpdatedAt)
                        : t("Not recorded")
                    }
                  />
                </Stack>
              ) : null}
              {activitySuccess ? <Alert severity="success" role="status">{t(activitySuccess)}</Alert> : null}
              {!isPending && !isActive ? (
                <Typography color="text.secondary">
                  {t("No email activity is available for this account status.")}
                </Typography>
              ) : null}
            </Stack>
          </CardContent>
        </Card>
        </Box>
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
        <ConfirmDialog
          open={staffRoleReplaceConfirmOpen}
          title={t("Replace pending role request?")}
          description={t(
            "Saving a new role assignment can supersede an existing pending request for this staff member. The older request will move to History and cannot be approved. Continue?",
          )}
          confirmLabel={t("Continue")}
          cancelLabel={t("Go back")}
          confirming={staffRoleAssignmentMutation.isPending}
          onCancel={() => setStaffRoleReplaceConfirmOpen(false)}
          onConfirm={() => {
            if (staffRoleAssignmentMutation.isPending) return;
            staffRoleAssignmentMutation.mutate();
            setStaffRoleReplaceConfirmOpen(false);
          }}
        />
      </Stack>
    </Box>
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
