import { useEffect, useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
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
  MenuItem,
  Paper,
  Stack,
  Tab,
  Tabs,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { useTranslation } from "react-i18next";
import {
  createStaffRole,
  decideStaffRoleAccessRequest,
  deactivateStaffRole,
  cancelStaffRoleAccessRequest,
  staffPermissions,
  staffRoleAccessRequests,
  staffRoles,
  updateStaffRole,
  type StaffPermissionResponse,
  type StaffRoleAccessRequestResponse,
  type StaffRoleResponse,
} from "../../api/admin";
import { hasPermission, useSession } from "../../api/session";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { ListRefreshButton } from "../../components/ListRefreshButton";
import { translateAdminRole, translateAdminRoleDescription, translateAdminStatus } from "../../i18n";
import {
  Link as RouterLink,
  useNavigate,
  useParams,
  useSearchParams,
} from "react-router-dom";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { operationalStaffRoleKeys, operationalStaffRoles } from "./staffRoleCatalog";
import { useListSessionState } from "../../components/useListSessionState";

interface RoleForm {
  displayName: string;
  description: string;
  reason: string;
  permissions: string[];
}

const emptyForm: RoleForm = { displayName: "", description: "", reason: "", permissions: [] };
const noPermissionKeys: string[] = [];
const roleQueryKey = ["staffRoles"];
const approvalDecisionReasonOptions = [
  "Approval: Business need verified",
  "Approval: Requested roles align with responsibilities",
] as const;
const rejectionDecisionReasonOptions = [
  "Rejection: Insufficient business justification",
  "Rejection: Requested access exceeds responsibilities",
  "Rejection: Separation-of-duties concern",
  "Rejection: Supporting information could not be verified",
  "Rejection: Duplicate or obsolete request",
] as const;
const decisionReasonOptions = [
  ...approvalDecisionReasonOptions,
  ...rejectionDecisionReasonOptions,
  "Other",
] as const;
const cancellationReasonOptions = [
  "Submitted in error",
  "Access is no longer needed",
  "Incorrect target or roles",
  "Duplicate request",
  "Other",
] as const;

function isSupersededRequest(
  request: StaffRoleAccessRequestResponse,
): boolean {
  return request.status === "STALE"
    && (typeof request.supersededByRequestId === "number"
      || request.decisionReason === "Superseded by a newer role assignment request");
}

function localDateKey(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "";
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

export function StaffRolesPage() {
  const { t } = useTranslation();
  const session = useSession();
  const queryClient = useQueryClient();
  const [editingRole, setEditingRole] = useState<StaffRoleResponse | null>(null);
  const [deactivatingRole, setDeactivatingRole] = useState<StaffRoleResponse | null>(null);
  const [form, setForm] = useState<RoleForm>(emptyForm);
  const [editorOpen, setEditorOpen] = useState(false);
  const [roleSearch, setRoleSearch] = useState("");
  const [selectedRoleKey, setSelectedRoleKey] = useState<string | null>(null);
  const canManageRoles = hasPermission(session?.user, "ADMIN_ROLE_MANAGE");
  const rolesQuery = useQuery({ queryKey: roleQueryKey, queryFn: staffRoles });
  const permissionsQuery = useQuery({ queryKey: ["staffPermissions"], queryFn: staffPermissions });
  const roles = operationalStaffRoles(rolesQuery.data);
  const filteredRoles = useMemo(() => {
    const searchTerm = roleSearch.trim().toLocaleLowerCase();
    if (!searchTerm) return roles;
    return roles.filter((role) =>
      [role.displayName, role.roleKey, role.description, ...role.permissions]
        .join(" ")
        .toLocaleLowerCase()
        .includes(searchTerm),
    );
  }, [roleSearch, roles]);
  const selectedRole = filteredRoles.find((role) => role.roleKey === selectedRoleKey) ?? filteredRoles[0] ?? null;
  const selectedPermissionKeys = selectedRole?.permissions ?? noPermissionKeys;
  const uncataloguedPermissionKeys = selectedPermissionKeys.filter(
    (key) => !permissionsQuery.data?.some((permission) => permission.key === key),
  );

  const permissionsByDomain = useMemo(() => {
    return (permissionsQuery.data ?? []).reduce<Record<string, StaffPermissionResponse[]>>((groups, permission) => {
      (groups[permission.domain] ??= []).push(permission);
      return groups;
    }, {});
  }, [permissionsQuery.data]);

  const saveMutation = useMutation({
    mutationFn: async () => {
      const request = {
        displayName: form.displayName.trim(),
        description: form.description.trim(),
        permissions: form.permissions,
        reason: form.reason.trim(),
      };
      return editingRole
        ? updateStaffRole(editingRole.roleKey, { ...request, expectedVersion: editingRole.version })
        : createStaffRole(request);
    },
    onSuccess: async (savedRole) => {
      await queryClient.invalidateQueries({ queryKey: roleQueryKey });
      setSelectedRoleKey(savedRole.roleKey);
      setEditingRole(null);
      setForm(emptyForm);
      setEditorOpen(false);
    },
  });

  const deactivateMutation = useMutation({
    mutationFn: ({ role, reason }: { role: StaffRoleResponse; reason: string }) =>
      deactivateStaffRole(role.roleKey, reason),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: roleQueryKey });
      setEditingRole(null);
      setDeactivatingRole(null);
      setForm(emptyForm);
      setEditorOpen(false);
    },
  });

  const loadError = rolesQuery.error ?? permissionsQuery.error;
  const mutationError = saveMutation.error ?? deactivateMutation.error;

  function startEditing(role: StaffRoleResponse) {
    setSelectedRoleKey(role.roleKey);
    setEditingRole(role);
    setEditorOpen(true);
    setForm({
      displayName: role.displayName,
      description: role.description,
      reason: "",
      permissions: role.permissions,
    });
    saveMutation.reset();
    deactivateMutation.reset();
  }

  function startCreating() {
    setEditingRole(null);
    setEditorOpen(true);
    setRoleSearch("");
    setForm(emptyForm);
    saveMutation.reset();
    deactivateMutation.reset();
  }

  function closeEditor() {
    setEditingRole(null);
    setEditorOpen(false);
    setForm(emptyForm);
    saveMutation.reset();
    deactivateMutation.reset();
  }

  function setField<K extends keyof RoleForm>(key: K, value: RoleForm[K]) {
    setForm((current) => ({ ...current, [key]: value }));
  }

  const errorMessage = loadError
    ? getUserFacingErrorMessage(parseApiError(loadError)) ?? t("Unable to load staff roles.")
    : mutationError
      ? getUserFacingErrorMessage(parseApiError(mutationError)) ?? t("The staff role change could not be saved.")
      : null;

  return (
    <Box className="admin-workspace-panel">
      <Stack spacing={2.5}>
        <AdminPageHeader
          title={t("Staff roles")}
          description={t("Create custom staff roles and assign only the permissions each job requires.")}
          actions={canManageRoles ? (
            <Button variant="contained" onClick={startCreating}>{t("Create role")}</Button>
          ) : undefined}
        />
        {errorMessage && <Alert severity="error">{errorMessage}</Alert>}
        <Box
          sx={{
            display: "grid",
            gridTemplateColumns: { xs: "minmax(0, 1fr)", lg: "minmax(280px, 0.85fr) minmax(0, 1.65fr)" },
            gap: 2,
            alignItems: "start",
          }}
        >
          <Card component="section" aria-labelledby="staff-roles-heading" variant="outlined">
            <CardContent>
              <Stack spacing={1.5}>
                <Stack direction="row" justifyContent="space-between" alignItems="flex-start" gap={1}>
                  <Box>
                    <Typography id="staff-roles-heading" variant="h6" component="h2">
                      {t("Roles")}
                    </Typography>
                    <Typography variant="body2" color="text.secondary">
                      {t("Select a role to review its permissions.")}
                    </Typography>
                  </Box>
                  <Chip size="small" label={t("{{count}} roles", { count: roles.length })} />
                </Stack>
                <TextField
                  size="small"
                  label={t("Search roles")}
                  placeholder={t("Search by name, role key, or permission")}
                  value={roleSearch}
                  onChange={(event) => setRoleSearch(event.target.value)}
                />
                {rolesQuery.isPending ? (
                  <Stack direction="row" spacing={1} alignItems="center" role="status">
                    <CircularProgress size={18} />
                    <Typography>{t("Loading staff roles...")}</Typography>
                  </Stack>
                ) : null}
                {!rolesQuery.isPending && filteredRoles.length === 0 ? (
                  <Alert severity="info">
                    {roles.length === 0
                      ? t("No staff roles are available yet.")
                      : t("No staff roles match your search.")}
                  </Alert>
                ) : null}
                <Stack component="nav" aria-label={t("Roles")} spacing={0.75}>
                  {filteredRoles.map((role) => {
                    const selected = selectedRole?.roleKey === role.roleKey;
                    const status = role.systemProtected
                      ? t("System role")
                      : role.active
                        ? t("Active")
                        : t("Inactive");
                    return (
                      <Button
                        key={role.roleKey}
                        fullWidth
                        variant={selected ? "outlined" : "text"}
                        aria-pressed={selected}
                        disabled={editorOpen}
                        onClick={() => setSelectedRoleKey(role.roleKey)}
                        sx={{
                          justifyContent: "flex-start",
                          textAlign: "left",
                          textTransform: "none",
                          px: 1.5,
                          py: 1.25,
                          borderColor: selected ? "primary.main" : "divider",
                          bgcolor: selected ? "action.selected" : "transparent",
                        }}
                      >
                        <Stack
                          direction="row"
                          justifyContent="space-between"
                          alignItems="center"
                          gap={1}
                          sx={{ width: "100%", minWidth: 0 }}
                        >
                          <Box sx={{ minWidth: 0 }}>
                            <Typography variant="subtitle1" fontWeight={selected ? 700 : 500} noWrap>
                              {translateAdminRole(role.roleKey, t, role.displayName)}
                            </Typography>
                            <Typography variant="caption" color="text.secondary" noWrap>
                              {role.roleKey}
                            </Typography>
                          </Box>
                          <Stack alignItems="flex-end" spacing={0.5} sx={{ flexShrink: 0 }}>
                            <Chip
                              size="small"
                              label={status}
                              color={role.active ? "success" : "default"}
                              variant={role.active ? "filled" : "outlined"}
                            />
                            <Typography variant="caption" color="text.secondary">
                              {t("{{count}} permissions", { count: role.permissions.length })}
                            </Typography>
                          </Stack>
                        </Stack>
                      </Button>
                    );
                  })}
                </Stack>
              </Stack>
            </CardContent>
          </Card>

          {editorOpen && canManageRoles ? (
            <Card component="section" aria-labelledby="staff-role-editor-heading" variant="outlined">
              <CardContent>
                <Stack component="form" spacing={2} onSubmit={(event) => {
                  event.preventDefault();
                  saveMutation.mutate();
                }}>
                  <Stack direction="row" justifyContent="space-between" alignItems="flex-start" gap={1}>
                    <Box>
                      <Typography id="staff-role-editor-heading" variant="h6" component="h2">
                        {editingRole ? t("Edit custom role") : t("Create custom role")}
                      </Typography>
                      <Typography variant="body2" color="text.secondary">
                        {t("Set the role details, then choose its permissions below.")}
                      </Typography>
                    </Box>
                    <Button type="button" onClick={closeEditor} disabled={saveMutation.isPending}>
                      {t("Cancel")}
                    </Button>
                  </Stack>
                  <TextField
                    label={t("Role name")}
                    value={form.displayName}
                    onChange={(event) => setField("displayName", event.target.value)}
                    required
                    inputProps={{ maxLength: 100 }}
                  />
                  <TextField
                    label={t("Description")}
                    value={form.description}
                    onChange={(event) => setField("description", event.target.value)}
                    required
                    multiline
                    minRows={2}
                    inputProps={{ maxLength: 500 }}
                  />
                  <Divider />
                  <Box>
                    <Typography variant="h6">{t("Permissions")}</Typography>
                    <Typography variant="body2" color="text.secondary">
                      {t("Choose only the access this role needs. Permissions are grouped by area.")}
                    </Typography>
                  </Box>
                  {permissionsQuery.isPending ? (
                    <Stack direction="row" spacing={1} alignItems="center" role="status">
                      <CircularProgress size={18} />
                      <Typography>{t("Loading staff permissions...")}</Typography>
                    </Stack>
                  ) : null}
                  {Object.entries(permissionsByDomain).map(([domain, permissions]) => (
                    <Box
                      key={domain}
                      component="section"
                      aria-label={domain}
                      sx={{ border: "1px solid", borderColor: "divider", borderRadius: 1, p: 1.5 }}
                    >
                      <Typography variant="subtitle1" fontWeight={700} sx={{ mb: 0.5 }}>{domain}</Typography>
                      <Stack>
                        {permissions.map((permission) => {
                          const checked = form.permissions.includes(permission.key);
                          const disabled = !form.permissions.includes(permission.key)
                            && (!permission.delegable || permission.sensitive);
                          return (
                            <FormControlLabel
                              key={permission.key}
                              control={
                                <Checkbox
                                  checked={checked}
                                  disabled={disabled}
                                  onChange={(event) => setField(
                                    "permissions",
                                    event.target.checked
                                      ? [...form.permissions, permission.key]
                                      : form.permissions.filter((key) => key !== permission.key),
                                  )}
                                />
                              }
                              label={
                                <Stack>
                                  <Typography variant="body2">
                                    {permission.key}{permission.sensitive ? ` · ${t("Sensitive")}` : ""}
                                  </Typography>
                                  <Typography variant="caption" color="text.secondary">{permission.description}</Typography>
                                </Stack>
                              }
                            />
                          );
                        })}
                      </Stack>
                    </Box>
                  ))}
                  <TextField
                    label={t("Reason for change")}
                    value={form.reason}
                    onChange={(event) => setField("reason", event.target.value)}
                    required
                    multiline
                    minRows={2}
                    inputProps={{ maxLength: 500 }}
                  />
                  <Stack direction="row" spacing={1} flexWrap="wrap">
                    <Button
                      type="submit"
                      variant="contained"
                      disabled={
                        !form.displayName.trim() ||
                        !form.description.trim() ||
                        !form.reason.trim() ||
                        form.permissions.length === 0 ||
                        saveMutation.isPending
                      }
                    >
                      {saveMutation.isPending ? t("Saving...") : t("Save role")}
                    </Button>
                    {editingRole && !editingRole.systemProtected && editingRole.active && (
                      <Button
                        type="button"
                        color="error"
                        disabled={!form.reason.trim() || deactivateMutation.isPending}
                        onClick={() => setDeactivatingRole(editingRole)}
                      >
                        {t("Deactivate role")}
                      </Button>
                    )}
                  </Stack>
                </Stack>
              </CardContent>
            </Card>
          ) : selectedRole ? (
            <Card component="section" aria-labelledby="selected-role-heading" variant="outlined">
              <CardContent>
                <Stack spacing={2}>
                  <Stack direction="row" justifyContent="space-between" alignItems="flex-start" gap={2}>
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="overline" color="text.secondary">
                        {t("Role details")}
                      </Typography>
                      <Typography id="selected-role-heading" variant="h5" component="h2" sx={{ overflowWrap: "anywhere" }}>
                        {translateAdminRole(selectedRole.roleKey, t, selectedRole.displayName)}
                      </Typography>
                      <Typography variant="body2" color="text.secondary" sx={{ overflowWrap: "anywhere" }}>
                        {selectedRole.roleKey}
                      </Typography>
                    </Box>
                    <Chip
                      size="small"
                      label={selectedRole.systemProtected
                        ? t("System role")
                        : selectedRole.active
                          ? t("Active")
                          : t("Inactive")}
                      color={selectedRole.active ? "success" : "default"}
                      variant={selectedRole.active ? "filled" : "outlined"}
                    />
                  </Stack>
                  <Typography color="text.secondary">
                    {selectedRole.description
                      ? translateAdminRoleDescription(selectedRole.roleKey, selectedRole.description, t)
                      : t("No description provided.")}
                  </Typography>
                  <Divider />
                  <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
                    <Box>
                      <Typography variant="h6">{t("Permissions assigned to this role")}</Typography>
                      <Typography variant="body2" color="text.secondary">
                        {t("These are the specific actions this role is allowed to perform.")}
                      </Typography>
                    </Box>
                    <Chip
                      size="small"
                      label={t("{{count}} permissions", { count: selectedRole.permissions.length })}
                    />
                  </Stack>
                  {permissionsQuery.isPending ? (
                    <Stack direction="row" spacing={1} alignItems="center" role="status">
                      <CircularProgress size={18} />
                      <Typography>{t("Loading staff permissions...")}</Typography>
                    </Stack>
                  ) : null}
                  {Object.entries(permissionsByDomain).map(([domain, permissions]) => {
                    const assignedPermissions = permissions.filter((permission) =>
                      selectedPermissionKeys.includes(permission.key),
                    );
                    if (assignedPermissions.length === 0) return null;
                    return (
                      <Box
                        key={domain}
                        component="section"
                        aria-label={domain}
                        sx={{ border: "1px solid", borderColor: "divider", borderRadius: 1, p: 1.5 }}
                      >
                        <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 0.5 }}>
                          <Typography variant="subtitle1" fontWeight={700}>{domain}</Typography>
                          <Chip size="small" label={assignedPermissions.length} />
                        </Stack>
                        <Stack divider={<Divider flexItem />}>
                          {assignedPermissions.map((permission) => (
                            <Stack
                              key={permission.key}
                              direction="row"
                              justifyContent="space-between"
                              alignItems="center"
                              gap={1.5}
                              sx={{ py: 1 }}
                            >
                              <Box sx={{ minWidth: 0 }}>
                                <Typography variant="body2" fontWeight={600} sx={{ overflowWrap: "anywhere" }}>
                                  {permission.key}
                                </Typography>
                                <Typography variant="body2" color="text.secondary">
                                  {permission.description}
                                </Typography>
                              </Box>
                              {permission.sensitive ? (
                                <Chip size="small" color="warning" label={t("Sensitive")} />
                              ) : null}
                            </Stack>
                          ))}
                        </Stack>
                      </Box>
                    );
                  })}
                  {!permissionsQuery.isPending && uncataloguedPermissionKeys.length > 0 ? (
                    <Box
                      component="section"
                      aria-label={t("Other permissions")}
                      sx={{ border: "1px solid", borderColor: "divider", borderRadius: 1, p: 1.5 }}
                    >
                      <Typography variant="subtitle1" fontWeight={700} sx={{ mb: 0.5 }}>
                        {t("Other permissions")}
                      </Typography>
                      <Stack direction="row" spacing={0.75} useFlexGap flexWrap="wrap">
                        {uncataloguedPermissionKeys.map((permission) => (
                          <Chip key={permission} size="small" label={permission} variant="outlined" />
                        ))}
                      </Stack>
                    </Box>
                  ) : null}
                  {selectedRole.permissions.length === 0 ? (
                    <Alert severity="info">{t("No permissions assigned.")}</Alert>
                  ) : null}
                  {!selectedRole.systemProtected && selectedRole.active && canManageRoles ? (
                    <Button
                      variant="outlined"
                      sx={{ alignSelf: "flex-start" }}
                      onClick={() => startEditing(selectedRole)}
                    >
                      {t("Edit role")}
                    </Button>
                  ) : null}
                </Stack>
              </CardContent>
            </Card>
          ) : (
            <Card component="section" aria-labelledby="role-details-empty-heading" variant="outlined">
              <CardContent>
                <Stack spacing={1}>
                  <Typography id="role-details-empty-heading" variant="h6" component="h2">
                    {t("Role details")}
                  </Typography>
                  <Alert severity="info">
                    {t("Select a role from the list to see its permissions.")}
                  </Alert>
                </Stack>
              </CardContent>
            </Card>
          )}
        </Box>
      </Stack>
      <ConfirmDialog
        open={Boolean(deactivatingRole)}
        title={t("Deactivate custom role?")}
        description={t("This prevents the role from being assigned. Remove all staff assignments before deactivating it.")}
        confirmLabel={t("Deactivate role")}
        cancelLabel={t("Cancel")}
        destructive
        confirming={deactivateMutation.isPending}
        disableConfirm={!form.reason.trim()}
        error={deactivateMutation.error
          ? getUserFacingErrorMessage(parseApiError(deactivateMutation.error)) ?? t("The staff role change could not be saved.")
          : undefined}
        onCancel={() => setDeactivatingRole(null)}
        onConfirm={() => {
          if (deactivatingRole) {
            deactivateMutation.mutate({ role: deactivatingRole, reason: form.reason.trim() });
          }
        }}
      />
    </Box>
  );
}

export function StaffRoleAccessRequestsPage() {
  const { t } = useTranslation();

  return (
    <Box className="admin-workspace-panel">
      <Stack spacing={2.5}>
        <AdminPageHeader
          title={t("nav.staffRoleAccessRequests")}
          description={t("Review sensitive role assignment requests independently.")}
        />
        <StaffRoleAccessRequestsPanel />
      </Stack>
    </Box>
  );
}

function StaffRoleAccessRequestsPanel() {
  const { t } = useTranslation();
  const session = useSession();
  const queryClient = useQueryClient();
  const [searchParams, setSearchParams] = useSearchParams();
  const [decisionReasons, setDecisionReasons] = useState<Record<number, string>>({});
  const [decisionReasonDetails, setDecisionReasonDetails] = useState<Record<number, string>>({});
  const [cancellationReasons, setCancellationReasons] = useState<Record<number, string>>({});
  const [cancellationDetails, setCancellationDetails] = useState<Record<number, string>>({});
  const requestView = searchParams.get("view") === "history" ? "history" : "pending";
  const canViewStaffUsers = hasPermission(session?.user, "ADMIN_USER_VIEW");
  const canReview = hasPermission(session?.user, "ADMIN_ROLE_ASSIGN")
    && hasPermission(session?.user, "ADMIN_ROLE_ASSIGN_SENSITIVE");
  const canView = hasPermission(session?.user, "ADMIN_ROLE_ASSIGN");
  const query = useQuery({
    queryKey: ["staffRoleAccessRequests"],
    queryFn: staffRoleAccessRequests,
    enabled: canView,
  });
  const getCancellationReason = (requestId: number) => {
    const reason = cancellationReasons[requestId];
    if (!reason) return "";
    if (reason === "Other") {
      const details = cancellationDetails[requestId]?.trim();
      return details ? `${t("Other")}: ${details}` : "";
    }
    return t(reason);
  };
  const getDecisionReason = (requestId: number) => {
    const reason = decisionReasons[requestId];
    if (!reason) return "";
    if (reason === "Other") {
      const details = decisionReasonDetails[requestId]?.trim();
      return details ? `${t("Other")}: ${details}` : "";
    }
    return t(reason);
  };
  const canSubmitDecision = (requestId: number, decision: "approve" | "reject") => {
    const reason = decisionReasons[requestId];
    if (reason === "Other") {
      const details = decisionReasonDetails[requestId]?.trim();
      return Boolean(details) && (details?.length ?? 0) <= 500;
    }
    const matchingOptions = decision === "approve"
      ? approvalDecisionReasonOptions
      : rejectionDecisionReasonOptions;
    return matchingOptions.some((option) => option === reason);
  };
  const decisionMutation = useMutation({
    mutationFn: ({ request, decision }: {
      request: StaffRoleAccessRequestResponse;
      decision: "approve" | "reject" | "cancel";
    }) => {
      const body = {
        expectedRequestVersion: request.requestVersion,
        reason: decision === "cancel"
          ? getCancellationReason(request.id)
          : getDecisionReason(request.id),
      };
      return decision === "cancel"
        ? cancelStaffRoleAccessRequest(request.id, body)
        : decideStaffRoleAccessRequest(request.id, decision, body);
    },
    onSuccess: async (_result, variables) => {
      setDecisionReasons((current) => ({ ...current, [variables.request.id]: "" }));
      setDecisionReasonDetails((current) => ({ ...current, [variables.request.id]: "" }));
      setCancellationReasons((current) => ({ ...current, [variables.request.id]: "" }));
      setCancellationDetails((current) => ({ ...current, [variables.request.id]: "" }));
      await queryClient.invalidateQueries({ queryKey: ["staffRoleAccessRequests"] });
      await queryClient.invalidateQueries({ queryKey: ["admin-users"] });
      await queryClient.invalidateQueries({ queryKey: ["admin-user"] });
    },
  });
  const requests = query.data ?? [];
  const pendingRequests = requests.filter((request) => request.status === "PENDING");
  const historyRequests = requests.filter((request) => request.status !== "PENDING");
  const visibleRequests = requestView === "pending" ? pendingRequests : historyRequests;
  useEffect(() => {
    const focusRequestId = Number(searchParams.get("focusRequestId"));
    if (!Number.isSafeInteger(focusRequestId) || focusRequestId < 1) return;
    const requestCard = document.getElementById(`staff-role-access-request-${focusRequestId}`);
    if (!requestCard) return;
    requestCard.scrollIntoView?.({ behavior: "smooth", block: "center" });
    requestCard.focus({ preventScroll: true });
    const nextSearchParams = new URLSearchParams(searchParams);
    nextSearchParams.delete("focusRequestId");
    setSearchParams(nextSearchParams, { replace: true });
  }, [requestView, searchParams, setSearchParams, visibleRequests]);
  if (!canView) return null;

  function changeRequestView(view: "pending" | "history") {
    const nextSearchParams = new URLSearchParams(searchParams);
    nextSearchParams.set("view", view);
    nextSearchParams.delete("focusRequestId");
    setSearchParams(nextSearchParams, { replace: true });
  }

  return (
    <Stack spacing={2}>
      <Stack
        direction={{ xs: "column", sm: "row" }}
        justifyContent="space-between"
        alignItems={{ xs: "stretch", sm: "center" }}
        gap={1}
      >
        <Tabs
          value={requestView}
          onChange={(_, value: string) => changeRequestView(value === "history" ? "history" : "pending")}
          aria-label={t("Access request status")}
          variant="scrollable"
          allowScrollButtonsMobile
          sx={{ minHeight: 48 }}
        >
          <Tab
            value="pending"
            label={`${t("Pending")} (${pendingRequests.length})`}
            sx={{ minHeight: 48 }}
          />
          <Tab
            value="history"
            label={`${t("History")} (${requests.length - pendingRequests.length})`}
            sx={{ minHeight: 48 }}
          />
        </Tabs>
        <Stack direction="row" spacing={1} alignItems="center" justifyContent="flex-end">
          <Chip
            size="small"
            color={pendingRequests.length > 0 ? "warning" : "default"}
            label={t("{{count}} pending", { count: pendingRequests.length })}
          />
          <ListRefreshButton refreshing={query.isFetching} onRefresh={query.refetch} />
        </Stack>
      </Stack>
      {query.error ? (
        <Alert severity="error">
          {t(getUserFacingErrorMessage(query.error) ?? "Unable to load access requests.")}
        </Alert>
      ) : null}
      {decisionMutation.error ? (
        <Alert severity="error">
          {t(getUserFacingErrorMessage(decisionMutation.error) ?? "Unable to save the access decision.")}
        </Alert>
      ) : null}
      {query.isPending ? (
        <Stack direction="row" spacing={1} alignItems="center" role="status">
          <CircularProgress size={18} />
          <Typography>{t("Loading access requests...")}</Typography>
        </Stack>
      ) : null}
      {!query.isPending && visibleRequests.length === 0 ? (
        <Alert severity="info">
          {requestView === "pending"
            ? t("No sensitive access requests have been submitted.")
            : t("No access request history is available.")}
        </Alert>
      ) : null}
      {!query.isPending && requestView === "history" && historyRequests.length > 0 ? (
        <StaffRoleAccessRequestHistoryTable
          requests={historyRequests}
          canViewStaffUsers={canViewStaffUsers}
        />
      ) : null}
      {requestView === "pending" ? pendingRequests.map((request) => {
        const currentUserId = session?.user.id;
        const independent = currentUserId !== request.requesterUserId
          && currentUserId !== request.targetUserId;
        const pending = request.status === "PENDING";
        const canCancel = request.requesterUserId === currentUserId
          || (canReview && independent);
        const showActions = pending && (canReview || canCancel);
        const cancellationReason = getCancellationReason(request.id);
        const currentRoles = operationalStaffRoleKeys(request.expectedRoleKeys);
        const proposedRoles = operationalStaffRoleKeys(request.proposedRoleKeys);
        return (
          <Card
            id={`staff-role-access-request-${request.id}`}
            key={request.id}
            component="article"
            variant="outlined"
            tabIndex={-1}
          >
            <CardContent>
              <Stack spacing={2}>
                <Stack
                  direction={{ xs: "column", sm: "row" }}
                  justifyContent="space-between"
                  alignItems={{ xs: "flex-start", sm: "center" }}
                  gap={1}
                >
                  <Box sx={{ minWidth: 0 }}>
                    <Typography component="h2" variant="h6" sx={{ overflowWrap: "anywhere" }}>
                      {canViewStaffUsers ? (
                        <Box
                          component={RouterLink}
                          to={`/admin-users/${request.targetUserId}`}
                          sx={{
                            color: "text.primary",
                            textDecoration: "none",
                            "&:hover": { color: "primary.main", textDecoration: "underline" },
                          }}
                        >
                          {request.targetDisplayName} · {request.targetEmail}
                        </Box>
                      ) : (
                        `${request.targetDisplayName} · ${request.targetEmail}`
                      )}
                    </Typography>
                    <Typography variant="caption" color="text.secondary">
                      {t("Submitted")}: {formatEthiopianDateTime(request.submittedAt)}
                      {" · "}
                      {t("Requested by")}: {request.requesterDisplayName}
                      {request.approverDisplayName
                        ? ` · ${t("Reviewed by")}: ${request.approverDisplayName}`
                        : ""}
                    </Typography>
                  </Box>
                  <Chip
                    size="small"
                    color="warning"
                    label={t(request.status)}
                  />
                </Stack>
                <Divider />
                <Box
                  sx={{
                    display: "grid",
                    gridTemplateColumns: showActions
                      ? { xs: "minmax(0, 1fr)", md: "minmax(0, 1.5fr) minmax(300px, 1fr)" }
                      : "minmax(0, 1fr)",
                    gap: 2,
                    alignItems: "start",
                  }}
                >
                  <Stack spacing={1.5}>
                    <Box>
                      <Typography variant="overline" color="text.secondary">
                        {t("Roles")}
                      </Typography>
                      <Box
                        sx={{
                          display: "grid",
                          gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "minmax(0, 1fr) auto minmax(0, 1fr)" },
                          gap: 1.5,
                          alignItems: "center",
                        }}
                      >
                        <Stack spacing={0.75} sx={{ minWidth: 0 }}>
                          <Typography variant="caption" color="text.secondary">{t("Current roles")}</Typography>
                          <Stack direction="row" flexWrap="wrap" gap={0.75}>
                            {currentRoles.length
                              ? currentRoles.map((role) => (
                                <Chip key={role} size="small" variant="outlined" label={translateAdminRole(role, t)} />
                              ))
                              : <Chip size="small" variant="outlined" label={t("None")} />}
                          </Stack>
                        </Stack>
                        <Typography
                          aria-hidden="true"
                          color="text.secondary"
                          sx={{ display: { xs: "none", sm: "block" }, textAlign: "center" }}
                        >
                          →
                        </Typography>
                        <Stack spacing={0.75} sx={{ minWidth: 0 }}>
                          <Typography variant="caption" color="text.secondary">{t("Requested roles")}</Typography>
                          <Stack direction="row" flexWrap="wrap" gap={0.75}>
                            {proposedRoles.length
                              ? proposedRoles.map((role) => (
                                <Chip key={role} size="small" color="primary" label={translateAdminRole(role, t)} />
                              ))
                              : <Chip size="small" color="primary" label={t("None")} />}
                          </Stack>
                        </Stack>
                      </Box>
                    </Box>
                    <Box sx={{ p: 1.5, borderRadius: 1, bgcolor: "action.hover" }}>
                      <Typography variant="caption" color="text.secondary">{t("Reason")}</Typography>
                      <Typography variant="body2">{request.reason}</Typography>
                      {request.reasonDetails ? (
                        <Typography variant="body2" color="text.secondary" sx={{ mt: 0.75 }}>
                          {t("Additional details")}: {request.reasonDetails}
                        </Typography>
                      ) : null}
                      {!pending ? (
                        <Typography variant="caption" color="text.secondary" display="block" sx={{ mt: 0.75 }}>
                          {request.decisionReason
                            ? `${t("Decision reason")}: ${request.decisionReason}`
                            : request.outcome}
                        </Typography>
                      ) : null}
                    </Box>
                  </Stack>
                  {showActions ? (
                    <Stack spacing={1.25} sx={{ p: 1.5, borderRadius: 1, bgcolor: "action.hover" }}>
                      {canReview && independent ? (
                        <Stack spacing={1}>
                          <TextField
                            select
                            size="small"
                            label={t("Decision reason")}
                            value={decisionReasons[request.id] ?? ""}
                            onChange={(event) => {
                              setDecisionReasons((current) => ({
                                ...current,
                                [request.id]: event.target.value,
                              }));
                              setDecisionReasonDetails((current) => ({ ...current, [request.id]: "" }));
                            }}
                            helperText={t("Choose a reason that matches the approval or rejection action.")}
                            fullWidth
                          >
                            <MenuItem value="">{t("Select a decision reason")}</MenuItem>
                            {decisionReasonOptions.map((reason) => (
                              <MenuItem key={reason} value={reason}>{t(reason)}</MenuItem>
                            ))}
                          </TextField>
                          {decisionReasons[request.id] === "Other" ? (
                            <TextField
                              size="small"
                              label={t("Additional details")}
                              value={decisionReasonDetails[request.id] ?? ""}
                              onChange={(event) => setDecisionReasonDetails((current) => ({
                                ...current,
                                [request.id]: event.target.value,
                              }))}
                              inputProps={{ maxLength: 500 }}
                              helperText={t("Enter a brief explanation.")}
                              fullWidth
                            />
                          ) : null}
                          <Stack direction="row" spacing={1} flexWrap="wrap">
                            <Button
                              variant="contained"
                              disabled={!canSubmitDecision(request.id, "approve") || decisionMutation.isPending}
                              onClick={() => decisionMutation.mutate({ request, decision: "approve" })}
                            >
                              {t("Approve")}
                            </Button>
                            <Button
                              variant="outlined"
                              color="error"
                              disabled={!canSubmitDecision(request.id, "reject") || decisionMutation.isPending}
                              onClick={() => decisionMutation.mutate({ request, decision: "reject" })}
                            >
                              {t("Reject")}
                            </Button>
                          </Stack>
                        </Stack>
                      ) : null}
                      {canCancel ? (
                        <Stack spacing={1}>
                          {canReview && independent ? <Divider /> : null}
                          <TextField
                            select
                            size="small"
                            label={t("Reason for cancellation")}
                            value={cancellationReasons[request.id] ?? ""}
                            onChange={(event) => setCancellationReasons((current) => ({
                              ...current,
                              [request.id]: event.target.value,
                            }))}
                            fullWidth
                          >
                            <MenuItem value="">{t("Select a cancellation reason")}</MenuItem>
                            {cancellationReasonOptions.map((reason) => (
                              <MenuItem key={reason} value={reason}>{t(reason)}</MenuItem>
                            ))}
                          </TextField>
                          {cancellationReasons[request.id] === "Other" ? (
                            <TextField
                              size="small"
                              label={t("Additional details")}
                              value={cancellationDetails[request.id] ?? ""}
                              onChange={(event) => setCancellationDetails((current) => ({
                                ...current,
                                [request.id]: event.target.value,
                              }))}
                              inputProps={{ maxLength: 500 }}
                              helperText={t("Enter a brief explanation.")}
                              fullWidth
                            />
                          ) : null}
                          <Button
                            variant="outlined"
                            color="inherit"
                            disabled={!cancellationReason || cancellationReason.length > 500 || decisionMutation.isPending}
                            onClick={() => decisionMutation.mutate({ request, decision: "cancel" })}
                            sx={{ alignSelf: "flex-start" }}
                          >
                            {t("Cancel request")}
                          </Button>
                        </Stack>
                      ) : null}
                      {canReview && !independent ? (
                        <Typography variant="caption" color="text.secondary">
                          {t("The requester and target cannot review this request.")}
                        </Typography>
                      ) : null}
                    </Stack>
                  ) : null}
                </Box>
              </Stack>
            </CardContent>
          </Card>
        );
      }) : null}
    </Stack>
  );
}

function StaffRoleAccessRequestHistoryTable({
  requests,
  canViewStaffUsers,
}: {
  requests: StaffRoleAccessRequestResponse[];
  canViewStaffUsers: boolean;
}) {
  const { t } = useTranslation();
  const [search, setSearch] = useListSessionState("staff-role-access-history:search", "");
  const [statusFilter, setStatusFilter] = useListSessionState("staff-role-access-history:status", "");
  const [fromDate, setFromDate] = useListSessionState("staff-role-access-history:from", "");
  const [toDate, setToDate] = useListSessionState("staff-role-access-history:to", "");
  const [page, setPage] = useListSessionState("staff-role-access-history:page", 0);
  const [rowsPerPage, setRowsPerPage] = useListSessionState("staff-role-access-history:page-size", 10);

  const statusOptions = [...new Set(requests.map((request) => request.status))]
    .sort((left, right) => translateAdminStatus(left, t).localeCompare(translateAdminStatus(right, t)));
  const invalidDateRange = Boolean(fromDate && toDate && fromDate > toDate);
  const filteredRequests = requests
    .filter((request) => {
      if (statusFilter && request.status !== statusFilter) return false;
      const requestDate = localDateKey(request.submittedAt);
      if (fromDate && requestDate < fromDate) return false;
      if (toDate && requestDate > toDate) return false;
      if (search.trim()) {
        const query = search.trim().toLocaleLowerCase();
        const searchText = [
          request.id,
          request.targetDisplayName,
          request.targetEmail,
          request.requesterDisplayName,
          request.approverDisplayName,
          request.reason,
          request.reasonDetails,
          request.decisionReason,
          request.outcome,
          request.status,
          ...request.expectedRoleKeys,
          ...request.proposedRoleKeys,
          ...(request.finalRoleKeys ?? []),
        ].filter(Boolean).join(" ").toLocaleLowerCase();
        if (!searchText.includes(query)) return false;
      }
      return true;
    })
    .sort((left, right) => Date.parse(right.submittedAt) - Date.parse(left.submittedAt));
  const pageRequests = filteredRequests.slice(page * rowsPerPage, (page + 1) * rowsPerPage);

  function clearFilters() {
    setSearch("");
    setStatusFilter("");
    setFromDate("");
    setToDate("");
    setPage(0);
  }

  function renderRoleNames(roleKeys: string[]) {
    const names = operationalStaffRoleKeys(roleKeys).map((role) => translateAdminRole(role, t));
    return names.length ? names.join(", ") : t("None");
  }

  return (
    <Stack spacing={1.5}>
      <Stack
        direction={{ xs: "column", md: "row" }}
        spacing={1}
        alignItems={{ xs: "stretch", md: "center" }}
      >
        <TextField
          size="small"
          type="search"
          label={t("Search history")}
          value={search}
          onChange={(event) => {
            setSearch(event.target.value);
            setPage(0);
          }}
          sx={{ flex: 1, minWidth: { md: 220 } }}
        />
        <TextField
          select
          size="small"
          label={t("Status")}
          value={statusFilter}
          onChange={(event) => {
            setStatusFilter(event.target.value);
            setPage(0);
          }}
          sx={{ minWidth: { xs: "100%", md: 180 } }}
        >
          <MenuItem value="">{t("All statuses")}</MenuItem>
          {statusOptions.map((status) => (
            <MenuItem key={status} value={status}>{translateAdminStatus(status, t)}</MenuItem>
          ))}
        </TextField>
        <TextField
          size="small"
          type="date"
          label={t("From date")}
          value={fromDate}
          onChange={(event) => {
            setFromDate(event.target.value);
            setPage(0);
          }}
          slotProps={{ inputLabel: { shrink: true } }}
          sx={{ minWidth: { xs: "100%", md: 160 } }}
        />
        <TextField
          size="small"
          type="date"
          label={t("To date")}
          value={toDate}
          onChange={(event) => {
            setToDate(event.target.value);
            setPage(0);
          }}
          slotProps={{ inputLabel: { shrink: true } }}
          sx={{ minWidth: { xs: "100%", md: 160 } }}
        />
        {(search || statusFilter || fromDate || toDate) ? (
          <Button onClick={clearFilters} sx={{ flexShrink: 0 }}>
            {t("Clear filters")}
          </Button>
        ) : null}
      </Stack>
      {invalidDateRange ? (
        <Alert severity="warning">{t("The start date must be on or before the end date.")}</Alert>
      ) : null}
      {filteredRequests.length === 0 ? (
        <Alert severity="info">{t("No history requests match your filters.")}</Alert>
      ) : (
        <TableContainer component={Paper} variant="outlined">
          <Table size="small" sx={{ minWidth: 1050 }} aria-label={t("Staff role access request history")}>
            <TableHead>
              <TableRow>
                <TableCell>{t("Submitted")}</TableCell>
                <TableCell>{t("Target")}</TableCell>
                <TableCell>{t("Requested by")}</TableCell>
                <TableCell>{t("Access change")}</TableCell>
                <TableCell>{t("Status")}</TableCell>
                <TableCell>{t("Reviewed by")}</TableCell>
                <TableCell align="right">{t("Details")}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {pageRequests.map((request) => {
                const superseded = isSupersededRequest(request);
                const statusColor = request.status === "APPROVED"
                  ? "success"
                  : request.status === "REJECTED"
                    ? "error"
                    : superseded
                      ? "info"
                      : "default";
                return (
                  <TableRow
                    id={`staff-role-access-request-${request.id}`}
                    key={request.id}
                    hover
                    tabIndex={-1}
                  >
                    <TableCell sx={{ whiteSpace: "nowrap" }}>
                      {formatEthiopianDateTime(request.submittedAt)}
                    </TableCell>
                    <TableCell sx={{ minWidth: 180 }}>
                      {canViewStaffUsers ? (
                        <Box
                          component={RouterLink}
                          to={`/admin-users/${request.targetUserId}`}
                          sx={{
                            color: "text.primary",
                            textDecoration: "none",
                            "&:hover": { color: "primary.main", textDecoration: "underline" },
                          }}
                        >
                          <Typography variant="body2">{request.targetDisplayName}</Typography>
                          <Typography variant="caption" color="text.secondary">
                            {request.targetEmail ?? "—"}
                          </Typography>
                        </Box>
                      ) : (
                        <>
                          <Typography variant="body2">{request.targetDisplayName}</Typography>
                          <Typography variant="caption" color="text.secondary">
                            {request.targetEmail ?? "—"}
                          </Typography>
                        </>
                      )}
                    </TableCell>
                    <TableCell>{request.requesterDisplayName}</TableCell>
                    <TableCell
                      sx={{
                        maxWidth: 300,
                        overflow: "hidden",
                        textOverflow: "ellipsis",
                        whiteSpace: "nowrap",
                      }}
                      title={`${t("Current roles")}: ${renderRoleNames(request.expectedRoleKeys)}; ${t("Requested roles")}: ${renderRoleNames(request.proposedRoleKeys)}`}
                    >
                      {t("Current roles")}: {renderRoleNames(request.expectedRoleKeys)}
                      {" → "}
                      {t("Requested roles")}: {renderRoleNames(request.proposedRoleKeys)}
                    </TableCell>
                    <TableCell>
                      <Stack spacing={0.5} alignItems="flex-start">
                        <Chip
                          size="small"
                          color={statusColor}
                          label={superseded ? t("Superseded") : translateAdminStatus(request.status, t)}
                        />
                        {request.decisionReason ? (
                          <Typography
                            variant="caption"
                            color="text.secondary"
                            sx={{ maxWidth: 220, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}
                            title={request.decisionReason}
                          >
                            {request.decisionReason}
                          </Typography>
                        ) : null}
                      </Stack>
                    </TableCell>
                    <TableCell sx={{ minWidth: 140 }}>
                      <Typography variant="body2">{request.approverDisplayName ?? "—"}</Typography>
                      {request.decidedAt ? (
                        <Typography variant="caption" color="text.secondary">
                          {formatEthiopianDateTime(request.decidedAt)}
                        </Typography>
                      ) : null}
                    </TableCell>
                    <TableCell align="right">
                      <Button
                        component={RouterLink}
                        to={`/staff-role-access-requests/${request.id}`}
                        size="small"
                      >
                        {t("View details")}
                      </Button>
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        </TableContainer>
      )}
      <AdminTablePagination
        component="div"
        dataLoaded
        count={filteredRequests.length}
        page={page}
        onPageChange={(_, nextPage) => setPage(nextPage)}
        rowsPerPage={rowsPerPage}
        onRowsPerPageChange={(event) => {
          setRowsPerPage(Number(event.target.value));
          setPage(0);
        }}
        rowsPerPageOptions={[10, 20, 50]}
      />
    </Stack>
  );
}

export function StaffRoleAccessRequestDetailsPage() {
  const { t } = useTranslation();
  const { requestId: requestIdParam } = useParams<{ requestId: string }>();
  const navigate = useNavigate();
  const session = useSession();
  const requestId = Number(requestIdParam);
  const validRequestId = Number.isSafeInteger(requestId) && requestId > 0;
  const query = useQuery({
    queryKey: ["staffRoleAccessRequests"],
    queryFn: staffRoleAccessRequests,
    enabled: validRequestId,
  });
  const request = query.data?.find((candidate) => candidate.id === requestId) ?? null;

  function viewReplacement(replacement: StaffRoleAccessRequestResponse) {
    if (replacement.status === "PENDING") {
      navigate(`/staff-role-access-requests?view=pending&focusRequestId=${replacement.id}`);
    } else {
      navigate(`/staff-role-access-requests/${replacement.id}`);
    }
  }

  return (
    <Box className="admin-workspace-panel">
      <Stack spacing={2.5}>
        <AdminPageHeader
          title={t("Request details")}
          actions={(
            <Button component={RouterLink} to="/staff-role-access-requests?view=history">
              {t("Back to history")}
            </Button>
          )}
        />
        {!validRequestId ? (
          <Alert severity="warning">{t("The access request could not be found.")}</Alert>
        ) : query.error ? (
          <Alert severity="error">
            {t(getUserFacingErrorMessage(query.error) ?? "Unable to load access requests.")}
          </Alert>
        ) : query.isPending ? (
          <Stack direction="row" spacing={1} alignItems="center" role="status">
            <CircularProgress size={18} />
            <Typography>{t("Loading access requests...")}</Typography>
          </Stack>
        ) : request ? (
          <StaffRoleAccessRequestDetails
            request={request}
            allRequests={query.data ?? []}
            canViewStaffUsers={hasPermission(session?.user, "ADMIN_USER_VIEW")}
            onViewRequest={viewReplacement}
          />
        ) : (
          <Alert severity="info">{t("The access request could not be found.")}</Alert>
        )}
      </Stack>
    </Box>
  );
}

function StaffRoleAccessRequestDetails({
  request,
  allRequests,
  canViewStaffUsers,
  onViewRequest,
}: {
  request: StaffRoleAccessRequestResponse;
  allRequests: StaffRoleAccessRequestResponse[];
  canViewStaffUsers: boolean;
  onViewRequest: (request: StaffRoleAccessRequestResponse) => void;
}) {
  const { t } = useTranslation();
  const replacement = typeof request.supersededByRequestId === "number"
    ? allRequests.find((candidate) => candidate.id === request.supersededByRequestId)
    : undefined;
  const superseded = isSupersededRequest(request);
  const statusColor = request.status === "APPROVED"
    ? "success"
    : request.status === "REJECTED"
      ? "error"
      : superseded
        ? "info"
        : "default";

  function renderKeyChips(values: string[], kind: "role" | "permission") {
    if (values.length === 0) return <Typography variant="body2">{t("None")}</Typography>;
    return (
      <Stack direction="row" flexWrap="wrap" gap={0.75}>
        {values.map((value) => (
          <Chip
            key={value}
            size="small"
            variant="outlined"
            label={kind === "role" ? translateAdminRole(value, t) : value}
          />
        ))}
      </Stack>
    );
  }

  const [permissionsExpanded, setPermissionsExpanded] = useState(false);
  const roleGroups = [
    { label: "Current roles", values: operationalStaffRoleKeys(request.expectedRoleKeys) },
    { label: "Requested roles", values: operationalStaffRoleKeys(request.proposedRoleKeys) },
    ...(request.finalRoleKeys
      ? [{ label: "Final roles", values: operationalStaffRoleKeys(request.finalRoleKeys) }]
      : []),
  ];
  const permissionGroups = [
    { label: "Previous permissions", values: request.previousPermissions },
    { label: "Proposed permissions", values: request.proposedPermissions },
    ...(request.finalPermissions
      ? [{ label: "Final permissions", values: request.finalPermissions }]
      : []),
  ];

  return (
    <Paper variant="outlined" sx={{ p: { xs: 2, sm: 3 } }}>
      <Stack spacing={2}>
        <Stack
          direction={{ xs: "column", sm: "row" }}
          justifyContent="space-between"
          alignItems={{ xs: "flex-start", sm: "center" }}
          gap={1}
        >
          <Box>
            <Typography variant="h6">
              {canViewStaffUsers ? (
                <Box
                  component={RouterLink}
                  to={`/admin-users/${request.targetUserId}`}
                  sx={{
                    color: "text.primary",
                    textDecoration: "none",
                    "&:hover": { color: "primary.main", textDecoration: "underline" },
                  }}
                >
                  {request.targetDisplayName}
                </Box>
              ) : request.targetDisplayName}
            </Typography>
            <Typography variant="body2" color="text.secondary">
              {request.targetEmail ?? "—"}
            </Typography>
          </Box>
          <Stack direction="row" spacing={1} alignItems="center">
            <Typography variant="caption" color="text.secondary">#{request.id}</Typography>
            <Chip
              size="small"
              color={statusColor}
              label={superseded ? t("Superseded") : translateAdminStatus(request.status, t)}
            />
          </Stack>
        </Stack>
        {superseded ? (
          <Alert
            severity="info"
            action={replacement ? (
              <Button color="inherit" size="small" onClick={() => onViewRequest(replacement)}>
                {t("View newer request")}
              </Button>
            ) : undefined}
          >
            {replacement
              ? t("This request was replaced by a newer role assignment request from {{requester}} on {{date}}.", {
                requester: replacement.requesterDisplayName,
                date: formatEthiopianDateTime(replacement.submittedAt),
              })
              : t("This request was replaced by a newer role assignment request.")}
          </Alert>
        ) : null}
        <Box
          sx={{
            display: "grid",
            gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(4, minmax(0, 1fr))" },
            gap: 1,
            p: 1.5,
            borderRadius: 1,
            bgcolor: "action.hover",
          }}
        >
          <Box>
            <Typography variant="caption" color="text.secondary">{t("Requested by")}</Typography>
            <Typography variant="body2">{request.requesterDisplayName}</Typography>
          </Box>
          <Box>
            <Typography variant="caption" color="text.secondary">{t("Submitted")}</Typography>
            <Typography variant="body2">{formatEthiopianDateTime(request.submittedAt)}</Typography>
          </Box>
          <Box>
            <Typography variant="caption" color="text.secondary">{t("Reviewed by")}</Typography>
            <Typography variant="body2">{request.approverDisplayName ?? "—"}</Typography>
          </Box>
          <Box>
            <Typography variant="caption" color="text.secondary">{t("Decision date")}</Typography>
            <Typography variant="body2">
              {request.decidedAt ? formatEthiopianDateTime(request.decidedAt) : "—"}
            </Typography>
          </Box>
        </Box>
        <Divider />
        <Box>
          <Typography variant="subtitle2" sx={{ mb: 1 }}>{t("Role changes")}</Typography>
          <Box
            sx={{
              display: "grid",
              gridTemplateColumns: {
                xs: "minmax(0, 1fr)",
                md: `repeat(${roleGroups.length}, minmax(0, 1fr))`,
              },
              gap: 1,
            }}
          >
            {roleGroups.map((group) => (
              <Box
                key={group.label}
                sx={{ p: 1.5, border: 1, borderColor: "divider", borderRadius: 1 }}
              >
                <Typography variant="caption" color="text.secondary">{t(group.label)}</Typography>
                {renderKeyChips(group.values, "role")}
              </Box>
            ))}
          </Box>
        </Box>
        <Box sx={{ p: 1.5, border: 1, borderColor: "divider", borderRadius: 1 }}>
          <Stack
            direction={{ xs: "column", sm: "row" }}
            justifyContent="space-between"
            alignItems={{ xs: "flex-start", sm: "center" }}
            gap={1}
          >
            <Box>
              <Typography variant="subtitle2">{t("Permission changes")}</Typography>
              <Typography variant="caption" color="text.secondary">
                {t("Previous permissions")}: {request.previousPermissions.length}
                {" · "}
                {t("Proposed permissions")}: {request.proposedPermissions.length}
                {request.finalPermissions ? ` · ${t("Final permissions")}: ${request.finalPermissions.length}` : ""}
              </Typography>
            </Box>
            <Button
              size="small"
              aria-expanded={permissionsExpanded}
              aria-controls="staff-role-access-permission-details"
              onClick={() => setPermissionsExpanded((expanded) => !expanded)}
            >
              {t(permissionsExpanded ? "Hide permission details" : "View permission details")}
            </Button>
          </Stack>
          {permissionsExpanded ? (
            <Box
              id="staff-role-access-permission-details"
              sx={{
                display: "grid",
                gridTemplateColumns: {
                  xs: "minmax(0, 1fr)",
                  md: `repeat(${permissionGroups.length}, minmax(0, 1fr))`,
                },
                gap: 1.5,
                mt: 2,
              }}
            >
              {permissionGroups.map((group) => (
                <Box key={group.label}>
                  <Typography variant="caption" color="text.secondary">{t(group.label)}</Typography>
                  {renderKeyChips(group.values, "permission")}
                </Box>
              ))}
            </Box>
          ) : null}
        </Box>
        <Box
          sx={{
            display: "grid",
            gridTemplateColumns: { xs: "minmax(0, 1fr)", md: "repeat(2, minmax(0, 1fr))" },
            gap: 1.5,
          }}
        >
          <Box sx={{ p: 1.5, borderRadius: 1, bgcolor: "action.hover" }}>
            <Typography variant="subtitle2">{t("Reason")}</Typography>
            <Typography variant="body2">{request.reason}</Typography>
            {request.reasonDetails ? (
              <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
                {t("Additional details")}: {request.reasonDetails}
              </Typography>
            ) : null}
          </Box>
          <Box sx={{ p: 1.5, borderRadius: 1, bgcolor: "action.hover" }}>
            <Typography variant="subtitle2">{t("Decision reason")}</Typography>
            <Typography variant="body2">{request.decisionReason ?? request.outcome ?? "—"}</Typography>
          </Box>
        </Box>
      </Stack>
    </Paper>
  );
}
