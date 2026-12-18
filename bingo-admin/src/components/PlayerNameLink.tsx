import { Link, SvgIcon } from "@mui/material";
import { Link as RouterLink } from "react-router-dom";
import type { ReactNode } from "react";

export function PlayerNameLink({ to, children }: { to: string; children: ReactNode }) {
  return (
    <Link
      component={RouterLink}
      to={to}
      underline="none"
      sx={{
        display: "inline-flex",
        alignItems: "center",
        gap: 0.5,
        maxWidth: "100%",
        color: "text.primary",
        fontWeight: 650,
        borderRadius: 1,
        px: 0.75,
        py: 0.5,
        mx: -0.75,
        transition: "color 150ms ease, background-color 150ms ease",
        "& svg": { color: "text.secondary", flexShrink: 0 },
        "&:hover, &:focus-visible": {
          color: "primary.dark",
          bgcolor: "primary.light",
          "& svg": { color: "primary.main" },
        },
      }}
    >
      <span>{children}</span>
      <SvgIcon aria-hidden="true" sx={{ fontSize: 16 }}>
        <path d="m9 5-1.4 1.4 5.6 5.6-5.6 5.6L9 19l7-7z" />
      </SvgIcon>
    </Link>
  );
}
