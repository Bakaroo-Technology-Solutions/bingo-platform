const retiredStaffRoleKeys = new Set([
  "FINANCE_APPROVER",
  "FINANCE_POLICY_MANAGER",
  "FINANCE_LEDGER_PREPARER",
  "FINANCE_LEDGER_APPROVER",
  "FINANCE_LEDGER_EXECUTOR",
  "LEDGER_BACKFILL_PREPARER",
  "LEDGER_BACKFILL_APPROVER",
  "LEDGER_BACKFILL_EXECUTOR",
]);

export function isRetiredStaffRoleKey(roleKey: string) {
  return retiredStaffRoleKeys.has(roleKey);
}

export function operationalStaffRoleKeys(roleKeys: readonly string[] | null | undefined) {
  return (roleKeys ?? []).filter((roleKey) => !isRetiredStaffRoleKey(roleKey));
}

export function operationalStaffRoles<Role extends { roleKey: string }>(
  roles: readonly Role[] | null | undefined,
) {
  return (roles ?? []).filter((role) => !isRetiredStaffRoleKey(role.roleKey));
}
