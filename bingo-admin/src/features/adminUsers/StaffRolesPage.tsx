import { useMemo, useState } from "react";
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
  Stack,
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
import { translateAdminRole, translateAdminRoleDescription } from "../../i18n";
import { operationalStaffRoleKeys, operationalStaffRoles } from "./staffRoleCatalog";

interface RoleForm {
  displayName: string;
  description: string;
  reason: string;
  permissions: string[];
}

const emptyForm: RoleForm = { displayName: "", description: "", reason: "", permissions: [] };
const noPermissionKeys: string[] = [];
const roleQueryKey = ["staffRoles"];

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
        <StaffRoleAccessRequestsPanel />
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

function StaffRoleAccessRequestsPanel() {
  const { t } = useTranslation();
  const session = useSession();
  const queryClient = useQueryClient();
  const [decisionReasons, setDecisionReasons] = useState<Record<number, string>>({});
  const canReview = hasPermission(session?.user, "ADMIN_ROLE_ASSIGN")
    && hasPermission(session?.user, "ADMIN_ROLE_ASSIGN_SENSITIVE");
  const canView = hasPermission(session?.user, "ADMIN_ROLE_ASSIGN");
  const query = useQuery({
    queryKey: ["staffRoleAccessRequests"],
    queryFn: staffRoleAccessRequests,
    enabled: canView,
  });
  const decisionMutation = useMutation({
    mutationFn: ({ request, decision }: {
      request: StaffRoleAccessRequestResponse;
      decision: "approve" | "reject" | "cancel";
    }) => {
      const body = {
        expectedRequestVersion: request.requestVersion,
        reason: decisionReasons[request.id]?.trim() ?? "",
      };
      return decision === "cancel"
        ? cancelStaffRoleAccessRequest(request.id, body)
        : decideStaffRoleAccessRequest(request.id, decision, body);
    },
    onSuccess: async (_result, variables) => {
      setDecisionReasons((current) => ({ ...current, [variables.request.id]: "" }));
      await queryClient.invalidateQueries({ queryKey: ["staffRoleAccessRequests"] });
      await queryClient.invalidateQueries({ queryKey: ["admin-users"] });
      await queryClient.invalidateQueries({ queryKey: ["admin-user"] });
    },
  });
  const requests = query.data ?? [];
  if (!canView) return null;

  return (
    <Card component="section" aria-labelledby="staff-role-access-requests-heading" variant="outlined">
      <CardContent>
        <Stack spacing={1.5}>
          <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
            <Box>
              <Typography id="staff-role-access-requests-heading" variant="h6" component="h2">
                {t("Sensitive access requests")}
              </Typography>
              <Typography variant="body2" color="text.secondary">
                {t("Review role and exceptional ledger access requests independently.")}
              </Typography>
            </Box>
            <Chip size="small" label={t("{{count}} requests", { count: requests.length })} />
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
          {!query.isPending && requests.length === 0 ? (
            <Alert severity="info">{t("No sensitive access requests have been submitted.")}</Alert>
          ) : null}
          {requests.map((request) => {
            const currentUserId = session?.user.id;
            const independent = currentUserId !== request.requesterUserId
              && currentUserId !== request.targetUserId;
            const pending = request.status === "PENDING";
            return (
              <Box
                key={request.id}
                component="article"
                sx={{ border: "1px solid", borderColor: "divider", borderRadius: 1, p: 1.5 }}
              >
                <Stack spacing={1}>
                  <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
                    <Typography fontWeight={700}>
                      {request.targetDisplayName} · {request.targetEmail}
                    </Typography>
                    <Chip size="small" color={pending ? "warning" : "default"} label={t(request.status)} />
                  </Stack>
                  <Typography variant="body2">
                    {t("Requested by")}: {request.requesterDisplayName}
                    {request.approverDisplayName ? ` · ${t("Reviewed by")}: ${request.approverDisplayName}` : ""}
                  </Typography>
                  {request.requestType === "DIRECT_PERMISSION" ? (
                    <Typography variant="body2">
                      {t("Exceptional ledger permissions")}: {request.requestedDirectPermissions.join(", ")}
                    </Typography>
                  ) : (
                    <Typography variant="body2">
                      {t("Roles")}: {operationalStaffRoleKeys(request.expectedRoleKeys).join(", ") || t("None")}
                      {" → "}
                      {operationalStaffRoleKeys(request.proposedRoleKeys).join(", ") || t("None")}
                    </Typography>
                  )}
                  <Typography variant="body2">{t("Reason")}: {request.reason}</Typography>
                  {!pending ? (
                    <Typography variant="caption" color="text.secondary">
                      {request.decisionReason
                        ? `${t("Decision reason")}: ${request.decisionReason}`
                        : request.outcome}
                    </Typography>
                  ) : null}
                  {pending ? (
                    <Stack direction={{ xs: "column", sm: "row" }} spacing={1} alignItems={{ sm: "center" }}>
                      <TextField
                        size="small"
                        label={t(canReview && independent ? "Decision reason" : "Reason for cancellation")}
                        value={decisionReasons[request.id] ?? ""}
                        onChange={(event) => setDecisionReasons((current) => ({
                          ...current,
                          [request.id]: event.target.value,
                        }))}
                        inputProps={{ maxLength: 500 }}
                        fullWidth
                      />
                      {canReview ? (
                        <>
                          <Button
                            variant="contained"
                            disabled={!independent || !decisionReasons[request.id]?.trim() || decisionMutation.isPending}
                            onClick={() => decisionMutation.mutate({ request, decision: "approve" })}
                          >
                            {t("Approve")}
                          </Button>
                          <Button
                            variant="outlined"
                            color="error"
                            disabled={!independent || !decisionReasons[request.id]?.trim() || decisionMutation.isPending}
                            onClick={() => decisionMutation.mutate({ request, decision: "reject" })}
                          >
                            {t("Reject")}
                          </Button>
                        </>
                      ) : null}
                      {(request.requesterUserId === session?.user.id || (canReview && independent)) ? (
                        <Button
                          variant="outlined"
                          disabled={!decisionReasons[request.id]?.trim() || decisionMutation.isPending}
                          onClick={() => decisionMutation.mutate({ request, decision: "cancel" })}
                        >
                          {t("Cancel request")}
                        </Button>
                      ) : null}
                    </Stack>
                  ) : null}
                  {canReview && !independent && pending ? (
                    <Typography variant="caption" color="text.secondary">
                      {t("The requester and target cannot review this request.")}
                    </Typography>
                  ) : null}
                </Stack>
              </Box>
            );
          })}
        </Stack>
      </CardContent>
    </Card>
  );
}
