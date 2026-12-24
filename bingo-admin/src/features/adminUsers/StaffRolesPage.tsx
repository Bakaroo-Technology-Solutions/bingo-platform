import { useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Checkbox,
  Divider,
  FormControlLabel,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { useTranslation } from "react-i18next";
import {
  createStaffRole,
  deactivateStaffRole,
  staffPermissions,
  staffRoles,
  updateStaffRole,
  type StaffPermissionResponse,
  type StaffRoleResponse,
} from "../../api/admin";
import { hasPermission, useSession } from "../../api/session";
import { getUserFacingErrorMessage, parseApiError } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { ConfirmDialog } from "../../components/ConfirmDialog";

interface RoleForm {
  displayName: string;
  description: string;
  reason: string;
  permissions: string[];
}

const emptyForm: RoleForm = { displayName: "", description: "", reason: "", permissions: [] };
const roleQueryKey = ["staffRoles"];

export function StaffRolesPage() {
  const { t } = useTranslation();
  const session = useSession();
  const queryClient = useQueryClient();
  const [editingRole, setEditingRole] = useState<StaffRoleResponse | null>(null);
  const [deactivatingRole, setDeactivatingRole] = useState<StaffRoleResponse | null>(null);
  const [form, setForm] = useState<RoleForm>(emptyForm);
  const canManageRoles = hasPermission(session?.user, "ADMIN_ROLE_MANAGE");
  const canAssignSensitive = hasPermission(session?.user, "ADMIN_ROLE_ASSIGN_SENSITIVE");
  const rolesQuery = useQuery({ queryKey: roleQueryKey, queryFn: staffRoles });
  const permissionsQuery = useQuery({ queryKey: ["staffPermissions"], queryFn: staffPermissions });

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
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: roleQueryKey });
      setEditingRole(null);
      setForm(emptyForm);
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
    },
  });

  const editingSensitiveRole = editingRole?.permissions.some((key) =>
    permissionsQuery.data?.some((permission) => permission.key === key && permission.sensitive),
  ) ?? false;
  const blockedBySensitiveAuthority = editingSensitiveRole && !canAssignSensitive;
  const loadError = rolesQuery.error ?? permissionsQuery.error;
  const mutationError = saveMutation.error ?? deactivateMutation.error;

  function startEditing(role: StaffRoleResponse) {
    setEditingRole(role);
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
        />
        {errorMessage && <Alert severity="error">{errorMessage}</Alert>}
        {blockedBySensitiveAuthority && (
          <Alert severity="warning">
            {t("This role contains sensitive permissions. You need sensitive-role assignment authority to modify it.")}
          </Alert>
        )}
        <Stack direction={{ xs: "column", lg: "row" }} spacing={2} alignItems="flex-start">
          <Stack spacing={1.5} sx={{ width: { xs: "100%", lg: "42%" } }}>
            <Stack direction="row" justifyContent="space-between" alignItems="center">
              <Typography variant="h6">{t("Available roles")}</Typography>
              {canManageRoles && (
                <Button variant="outlined" onClick={startCreating}>{t("Create role")}</Button>
              )}
            </Stack>
            {rolesQuery.data?.map((role) => (
              <Card key={role.roleKey} variant="outlined">
                <CardContent>
                  <Stack spacing={1}>
                    <Stack direction="row" justifyContent="space-between" alignItems="center" gap={1}>
                      <Typography variant="subtitle1">{role.displayName}</Typography>
                      <Typography variant="caption">
                        {role.systemProtected ? t("System role") : role.active ? t("Active") : t("Inactive")}
                      </Typography>
                    </Stack>
                    <Typography variant="body2" color="text.secondary">{role.description}</Typography>
                    <Typography variant="caption">
                      {t("{{count}} permissions", { count: role.permissions.length })}
                    </Typography>
                    {!role.systemProtected && role.active && canManageRoles && (
                      <Button
                        size="small"
                        sx={{ alignSelf: "flex-start" }}
                        onClick={() => startEditing(role)}
                      >
                        {t("Edit role")}
                      </Button>
                    )}
                  </Stack>
                </CardContent>
              </Card>
            ))}
            {rolesQuery.isLoading && <Typography>{t("Loading staff roles...")}</Typography>}
          </Stack>

          {canManageRoles && (
            <Card variant="outlined" sx={{ width: { xs: "100%", lg: "58%" } }}>
              <CardContent>
                <Stack component="form" spacing={2} onSubmit={(event) => {
                  event.preventDefault();
                  saveMutation.mutate();
                }}>
                  <Typography variant="h6">
                    {editingRole ? t("Edit custom role") : t("Create custom role")}
                  </Typography>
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
                  <Typography variant="subtitle1">{t("Permissions")}</Typography>
                  {Object.entries(permissionsByDomain).map(([domain, permissions]) => (
                    <Box key={domain}>
                      <Typography variant="subtitle2" sx={{ mb: 0.5 }}>{domain}</Typography>
                      <Stack>
                        {permissions.map((permission) => {
                          const checked = form.permissions.includes(permission.key);
                          const disabled = permission.sensitive && !canAssignSensitive;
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
                        saveMutation.isPending ||
                        blockedBySensitiveAuthority
                      }
                    >
                      {saveMutation.isPending ? t("Saving...") : t("Save role")}
                    </Button>
                    {editingRole && !editingRole.systemProtected && editingRole.active && (
                      <Button
                        color="error"
                        disabled={!form.reason.trim() || deactivateMutation.isPending}
                        onClick={() => setDeactivatingRole(editingRole)}
                      >
                        {t("Deactivate role")}
                      </Button>
                    )}
                    <Button onClick={startCreating}>{t("Clear")}</Button>
                  </Stack>
                </Stack>
              </CardContent>
            </Card>
          )}
        </Stack>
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
