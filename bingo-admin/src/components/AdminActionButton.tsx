import { forwardRef } from "react";
import { Button, SvgIcon, type ButtonProps } from "@mui/material";

export type AdminAction = "start" | "edit" | "cancel" | "approve" | "reject" | "review" | "view" | "tickets" | "open" | "close" | "settle";

const paths: Record<AdminAction, string> = {
  start: "m8 5 11 7-11 7z",
  edit: "m17.7 3.3 3 3-2 2-3-3zM4 17l10.3-10.3 3 3L7 20H4z",
  cancel: "m6 4 6 6 6-6 2 2-6 6 6 6-2 2-6-6-6 6-2-2 6-6-6-6z",
  approve: "m9 16-5-5-2 2 7 7L22 7l-2-2z",
  reject: "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20m0 2a8 8 0 0 1 6.3 12.9L7.1 5.7A8 8 0 0 1 12 4M5.7 7.1l11.2 11.2A8 8 0 0 1 5.7 7.1",
  review: "M4 3h16v18H4zm2 2v14h12V5zm2 3h8v2H8zm0 4h5v2H8z",
  view: "M12 5C6 5 2 12 2 12s4 7 10 7 10-7 10-7-4-7-10-7m0 2c4 0 7 5 7 5s-3 5-7 5-7-5-7-5 3-5 7-5m0 2a3 3 0 1 0 0 6 3 3 0 0 0 0-6",
  tickets: "M3 5h18v5a2 2 0 0 0 0 4v5H3v-5a2 2 0 0 0 0-4zm2 2v2a4 4 0 0 1 0 6v2h14v-2a4 4 0 0 1 0-6V7zm6 1h2v2h-2zm0 4h2v2h-2zm0 4h2v1h-2z",
  open: "M5 3h14v18H5zm2 2v14h10V5zm5 6h3v2h-3z",
  close: "M6 6h12v12H6z",
  settle: "m9 16-5-5-2 2 7 7L22 7l-2-2z",
};

/** Shared visual hierarchy for row actions; callers retain permission and confirmation logic. */
export const AdminActionButton = forwardRef<HTMLButtonElement, Omit<ButtonProps, "action"> & { action: AdminAction; to?: string }>(function AdminActionButton({ action, sx, ...props }, ref) {
  const positive = action === "start" || action === "approve";
  const destructive = action === "cancel" || action === "reject";
  return (
    <Button
      ref={ref}
      size="small"
      variant={positive ? "contained" : destructive ? "text" : "outlined"}
      color={positive ? "success" : destructive ? "error" : "inherit"}
      startIcon={<SvgIcon aria-hidden="true" sx={{ fontSize: "16px !important" }}><path d={paths[action]} /></SvgIcon>}
      {...props}
      sx={[
        {
          minHeight: 32,
          minWidth: 0,
          px: 1.25,
          borderRadius: "6px",
          fontSize: "0.76rem",
          lineHeight: 1.4,
          fontWeight: 650,
          whiteSpace: "nowrap",
          flexShrink: 0,
          "& .MuiButton-startIcon": { mr: 0.65, ml: 0 },
          ...(positive ? {
            border: "1px solid #155d40",
            backgroundImage: "linear-gradient(180deg, #238057, #196b49)",
            boxShadow: "inset 0 1px 0 #ffffff20, 0 1px 2px #164c2920",
            "&:hover": { backgroundImage: "none", bgcolor: "#155d40" },
            "&.Mui-disabled": { backgroundImage: "none", borderColor: "transparent" },
          } : destructive ? {
            color: "#a83232",
            border: "1px solid transparent",
            bgcolor: "#fdf3f2",
            "&:hover": { bgcolor: "#fbe5e2", borderColor: "#f0c7c2" },
          } : {
            color: "#34445e",
            borderColor: "#d7dfe9",
            bgcolor: "#f8fafd",
            boxShadow: "inset 0 1px 0 #fff",
            "&:hover": { bgcolor: "#eaf0f8", borderColor: "#a9b9ce" },
          }),
        },
        ...(Array.isArray(sx) ? sx : [sx]),
      ]}
    />
  );
});
