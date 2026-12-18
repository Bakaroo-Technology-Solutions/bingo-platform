import { Chip } from "@mui/material";
import type { ChipProps } from "@mui/material";

const successfulStatuses = new Set([
  "ACTIVE",
  "APPROVED",
  "COMPLETED",
  "MATCHED",
  "PAID",
  "SETTLED",
  "VERIFIED",
]);
const warningStatuses = new Set([
  "DRAFT",
  "PENDING",
  "UNDER_REVIEW",
  "UNVERIFIED",
]);
const failedStatuses = new Set([
  "CANCELLED",
  "DECLINED",
  "DISABLED",
  "EXPIRED",
  "REJECTED",
  "SUSPENDED",
]);
const informationalStatuses = new Set([
  "CLOSED",
  "DRAWING",
  "IN_PROGRESS",
  "OPEN",
  "STARTED",
]);

function statusColor(status: string): NonNullable<ChipProps["color"]> {
  const normalizedStatus = status.toUpperCase();
  if (successfulStatuses.has(normalizedStatus)) return "success";
  if (warningStatuses.has(normalizedStatus) || normalizedStatus.startsWith("PENDING_")) return "warning";
  if (failedStatuses.has(normalizedStatus) || normalizedStatus.startsWith("FAILED")) return "error";
  if (informationalStatuses.has(normalizedStatus)) return "info";
  return "default";
}

export function AdminStatusChip({ status, ...props }: Omit<ChipProps, "color"> & { status: string }) {
  return <Chip {...props} color={statusColor(status)} />;
}
