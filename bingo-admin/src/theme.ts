import { createTheme, alpha } from "@mui/material/styles";

const ink = "#17243b";
const primary = "#b74616";
const border = "#ccd5e1";
const canvas = "#eaf0f6";

export const adminTheme = createTheme({
  palette: {
    mode: "light",
    primary: { main: primary, dark: "#94380f", light: "#ffede4", contrastText: "#fff" },
    secondary: { main: "#276168", dark: "#1b4c52", light: "#e8f2f2", contrastText: "#fff" },
    success: { main: "#176b48", light: "#e8f5ee" },
    warning: { main: "#985f13", light: "#fff2dc" },
    error: { main: "#b33d3d", light: "#fceded" },
    info: { main: "#286ca5", light: "#eaf3fb" },
    text: { primary: ink, secondary: "#566276", disabled: "#8c98a9" },
    divider: border,
    background: { default: canvas, paper: "#ffffff" },
    action: { selected: alpha(primary, 0.09), hover: "#eef2f7", focus: alpha("#f07835", 0.2) },
  },
  shape: { borderRadius: 7 },
  spacing: 8,
  typography: {
    fontFamily: [
      "Inter", "system-ui", "-apple-system", "BlinkMacSystemFont", "Segoe UI",
      "Helvetica Neue", "Arial", "Noto Sans Ethiopic", "Ebrima", "sans-serif",
    ].join(","),
    fontSize: 14,
    h1: { fontSize: "2rem", fontWeight: 750, letterSpacing: "-0.035em", lineHeight: 1.15 },
    h2: { fontSize: "1.75rem", fontWeight: 740, letterSpacing: "-0.03em", lineHeight: 1.2 },
    h3: { fontSize: "1.5rem", fontWeight: 720, letterSpacing: "-0.025em", lineHeight: 1.25 },
    h4: { fontSize: "1.65rem", fontWeight: 740, letterSpacing: "-0.03em", lineHeight: 1.2 },
    h5: { fontSize: "1.2rem", fontWeight: 700, letterSpacing: "-0.015em", lineHeight: 1.3 },
    h6: { fontSize: "1rem", fontWeight: 700, letterSpacing: "-0.005em", lineHeight: 1.35 },
    subtitle1: { fontSize: "0.95rem", fontWeight: 650, lineHeight: 1.45 },
    subtitle2: { fontSize: "0.82rem", fontWeight: 650, lineHeight: 1.4 },
    body1: { fontSize: "0.9rem", lineHeight: 1.55 },
    body2: { fontSize: "0.82rem", lineHeight: 1.5 },
    button: { fontSize: "0.82rem", fontWeight: 650, textTransform: "none" },
    caption: { fontSize: "0.73rem", lineHeight: 1.45 },
    overline: { fontSize: "0.68rem", fontWeight: 700, letterSpacing: "0.08em", lineHeight: 1.5 },
  },
  components: {
    MuiCssBaseline: {
      styleOverrides: {
        html: { minWidth: 320, scrollBehavior: "smooth" },
        body: { minHeight: "100dvh", color: ink, backgroundColor: canvas },
        "::-webkit-scrollbar": { width: 8, height: 8 },
        "::-webkit-scrollbar-thumb": { backgroundColor: "#b4bfce", borderRadius: 8, border: "2px solid transparent", backgroundClip: "padding-box" },
        ".admin-page-content": { minWidth: 0, width: "100%" },
        ".admin-workspace-panel": { backgroundColor: "#fff", border: "1px solid #cbd5e2", borderRadius: 10, padding: 20, boxShadow: "0 2px 4px #17243b08, 0 12px 32px #17243b08", minWidth: 0, "@media (max-width: 600px)": { padding: 12 } },
        ".admin-filter-bar": { background: "linear-gradient(180deg, #f9fbfd, #f0f4f8)", border: "1px solid #dbe2ec", borderRadius: 8, padding: 14 },
        ".admin-page-content > .MuiStack-root, .admin-page-content > .admin-table-page > .MuiStack-root": {
          minWidth: 0,
          gap: "16px !important",
          "@media (max-width: 600px)": { gap: "12px !important" },
        },
        ".admin-page-content .MuiGrid-root, .admin-page-content .MuiStack-root": { minWidth: 0 },
        ".admin-page-content .MuiGrid-container": { margin: "0 !important", width: "100% !important", maxWidth: "100%" },
        ".admin-page-content .MuiTableContainer-root": { width: "100%", maxWidth: "100%", minWidth: 0 },
        ".admin-page-content .MuiTableCell-body": { overflowWrap: "anywhere" },
        ".admin-table-page": {
          height: "calc(100dvh - var(--admin-header-height, 60px) - 76px)",
          minHeight: 320,
          minWidth: 0,
          "@media (min-width: 900px)": { height: "calc(100dvh - var(--admin-header-height, 60px) - 84px)" },
        },
        ".admin-table-page > .MuiStack-root": { height: "100%", minHeight: 0 },
        ".admin-table-page > .MuiStack-root > :has(.MuiTable-root)": { flex: "1 1 0", minHeight: 0, overflow: "auto" },
        ".admin-table-page > .MuiStack-root > .MuiPaper-root:has(.MuiTable-root)": {
          display: "flex",
          minHeight: 0,
          flexDirection: "column",
        },
        ".admin-table-page .MuiTableContainer-root": { flex: "1 1 auto", minHeight: 0 },
        "*": { boxSizing: "border-box" },
        "*:focus-visible": { outline: `3px solid ${alpha("#e76a2f", 0.8)}`, outlineOffset: 2 },
        "::selection": { color: "#173460", backgroundColor: "#cddcf4" },
        "@media (prefers-reduced-motion: reduce)": {
          html: { scrollBehavior: "auto" },
          "*, *::before, *::after": {
            scrollBehavior: "auto !important",
            transitionDuration: "0.01ms !important",
            animationDuration: "0.01ms !important",
            animationIterationCount: "1 !important",
          },
        },
      },
    },
    MuiAppBar: {
      styleOverrides: {
        root: { color: ink, backgroundColor: "#fff", backgroundImage: "linear-gradient(180deg, #ffffff, #f5f7fa)", borderBottom: "1px solid #c8d2df", boxShadow: "0 2px 8px #17243b0c" },
      },
    },
    MuiToolbar: { styleOverrides: { root: { minHeight: "60px !important" } } },
    MuiDrawer: {
      styleOverrides: {
        paper: { color: "#e8edf5", backgroundColor: "#142033", backgroundImage: "linear-gradient(180deg, #1a2b47 0%, #142033 44%, #111d31 100%)", borderRight: "1px solid #293b56" },
      },
    },
    MuiButton: {
      defaultProps: { disableElevation: true, size: "medium" },
      styleOverrides: {
        root: {
          minHeight: 40,
          borderRadius: 9,
          paddingInline: 16,
          whiteSpace: "nowrap",
          transition: "background-color 160ms ease, border-color 160ms ease, color 160ms ease, transform 160ms ease",
          "&:active:not(.Mui-disabled)": { transform: "translateY(1px)" },
          "&.Mui-focusVisible": { outline: "3px solid #94380f", outlineOffset: 2 },
          "&[aria-busy='true']": { cursor: "progress" },
          "&.Mui-disabled": { cursor: "not-allowed" },
        },
        sizeSmall: { minHeight: 34, borderRadius: 8, paddingInline: 12 },
        containedPrimary: {
          color: "#ffffff",
          backgroundColor: primary,
          boxShadow: "inset 0 1px 0 #ffffff35, 0 2px 3px #94380f20",
          backgroundImage: "linear-gradient(180deg, #c45120, #ad3e12)",
          "&:hover": { backgroundColor: "#94380f", backgroundImage: "none", boxShadow: "0 3px 7px #94380f30" },
          "&:active": { backgroundColor: "#7d2f0d" },
          "&.Mui-disabled": { color: "#687486", backgroundColor: "#e4e9ef" },
        },
        containedError: {
          color: "#ffffff",
          backgroundColor: "#b33d3d",
          "&:hover": { backgroundColor: "#963232" },
          "&:active": { backgroundColor: "#802b2b" },
          "&.Mui-disabled": { color: "#687486", backgroundColor: "#e4e9ef" },
        },
        text: {
          color: ink,
          "&:hover": { backgroundColor: alpha(ink, 0.06) },
          "&:active": { backgroundColor: alpha(ink, 0.12) },
          "&.Mui-disabled": { color: "#8c98a9" },
        },
        textPrimary: {
          color: ink,
          "&:hover": { backgroundColor: alpha(ink, 0.06) },
          "&:active": { backgroundColor: alpha(ink, 0.12) },
          "&.Mui-disabled": { color: "#8c98a9" },
        },
        textInherit: {
          color: ink,
          "&:hover": { backgroundColor: alpha(ink, 0.06) },
          "&:active": { backgroundColor: alpha(ink, 0.12) },
          "&.Mui-disabled": { color: "#8c98a9" },
        },
        textError: {
          color: "#a83232",
          "&:hover": { backgroundColor: alpha("#b33d3d", 0.08) },
          "&:active": { backgroundColor: alpha("#b33d3d", 0.14) },
          "&.Mui-disabled": { color: "#8c98a9" },
        },
        outlined: {
          color: ink,
          borderColor: "#8a97a8",
          "&:hover": { borderColor: "#566276", backgroundColor: "#f4f6f9" },
          "&:active": { backgroundColor: "#e8edf3" },
          "&.Mui-disabled": { borderColor: "#dfe5ec", color: "#8c98a9" },
        },
        outlinedPrimary: {
          color: ink,
          borderColor: "#8a97a8",
          "&:hover": { borderColor: "#566276", backgroundColor: "#f4f6f9" },
          "&:active": { backgroundColor: "#e8edf3" },
          "&.Mui-disabled": { borderColor: "#dfe5ec", color: "#8c98a9" },
        },
        outlinedError: {
          color: "#a83232",
          borderColor: alpha("#b33d3d", 0.5),
          "&:hover": { borderColor: "#b33d3d", backgroundColor: alpha("#b33d3d", 0.06) },
          "&:active": { backgroundColor: alpha("#b33d3d", 0.12) },
          "&.Mui-disabled": { borderColor: "#dfe5ec", color: "#8c98a9" },
        },
      },
    },
    MuiIconButton: { styleOverrides: { root: { borderRadius: 10 } } },
    MuiPaper: {
      defaultProps: { elevation: 0 },
      styleOverrides: { outlined: { borderColor: border, backgroundImage: "none", boxShadow: "0 1px 2px #17243b06, 0 4px 12px #17243b06" } },
    },
    MuiCard: {
      styleOverrides: {
        root: { border: `1px solid ${border}`, borderRadius: 9, backgroundImage: "linear-gradient(180deg, #ffffff, #fcfdff)", boxShadow: "0 1px 2px #17243b08, 0 5px 14px #17243b08" },
      },
    },
    MuiCardContent: { styleOverrides: { root: { padding: 16, "&:last-child": { paddingBottom: 16 }, "@media (max-width: 600px)": { padding: 14, "&:last-child": { paddingBottom: 14 } } } } },
    MuiTextField: { defaultProps: { size: "small", variant: "outlined" } },
    MuiOutlinedInput: {
      styleOverrides: {
        root: { borderRadius: 7, boxShadow: "inset 0 1px 2px #17243b08", backgroundColor: "#fff", "&:hover .MuiOutlinedInput-notchedOutline": { borderColor: "#aab7c8" }, "&.Mui-focused .MuiOutlinedInput-notchedOutline": { borderWidth: 1.5 } },
        input: { paddingTop: 11, paddingBottom: 11 },
        notchedOutline: { borderColor: "#d5dde8" },
      },
    },
    MuiFormLabel: { styleOverrides: { root: { fontSize: "0.84rem" } } },
    MuiFormHelperText: { styleOverrides: { root: { marginLeft: 2, marginRight: 2, lineHeight: 1.4 } } },
    MuiTableContainer: {
      styleOverrides: { root: { border: `1px solid ${border}`, borderRadius: 8, backgroundColor: "#fff", backgroundImage: "none", boxShadow: "0 1px 3px #17243b08", overflowX: "auto" } },
    },
    MuiTable: { defaultProps: { size: "small", stickyHeader: true } },
    MuiTableCell: {
      styleOverrides: {
        root: { borderColor: "#e9edf3", padding: "7px 12px", verticalAlign: "middle", "&[align='right']": { fontVariantNumeric: "tabular-nums" } },
        head: { color: "#566276", backgroundColor: "#edf2f8", backgroundImage: "linear-gradient(180deg, #f6f8fc, #eaf0f7)", fontSize: "0.72rem", fontWeight: 700, letterSpacing: "0.045em", textTransform: "uppercase", whiteSpace: "nowrap", borderBottom: `1px solid ${border}` },
        body: { fontSize: "0.82rem" },
      },
    },
    MuiTableRow: { styleOverrides: { root: { "&:last-child td, &:last-child th": { borderBottom: 0 }, "&:nth-of-type(even)": { backgroundColor: "#f8fafd" }, "&:hover": { backgroundColor: "#edf3fb" } } } },
    MuiTablePagination: {
      styleOverrides: {
        root: { color: "#566276", borderTop: `1px solid ${border}`, minHeight: 48 },
        toolbar: { minHeight: "48px !important", paddingInline: 8 },
        selectLabel: { fontSize: "0.76rem" },
        displayedRows: { fontSize: "0.76rem" },
      },
    },
    MuiChip: {
      styleOverrides: {
        root: { minHeight: 25, borderRadius: 7, fontWeight: 650, backgroundColor: "#f0f3f7" },
        sizeSmall: { minHeight: 23 },
        label: { paddingInline: 9, fontSize: "0.74rem" },
        colorPrimary: { color: "#94380f", backgroundColor: "#ffede4" },
        colorSuccess: { color: "#176543", backgroundColor: "#e8f5ee" },
        colorWarning: { color: "#86500e", backgroundColor: "#fff2dc" },
        colorError: { color: "#963737", backgroundColor: "#fbeaea" },
        colorInfo: { color: "#265f8e", backgroundColor: "#eaf3fb" },
      },
    },
    MuiAlert: {
      styleOverrides: { root: { borderRadius: 11, alignItems: "center" }, message: { minWidth: 0 } },
    },
    MuiDialog: {
      styleOverrides: {
        paper: {
          maxHeight: "calc(100dvh - 32px)",
          borderRadius: 16,
          border: `1px solid ${border}`,
          boxShadow: "0 24px 70px rgba(23,36,59,0.18)",
          "@media (max-width: 600px)": { margin: 8, maxHeight: "calc(100dvh - 16px)", width: "calc(100% - 16px)" },
        },
      },
    },
    MuiDialogContent: { styleOverrides: { root: { minHeight: 0, overflowY: "auto" } } },
    MuiDialogActions: { styleOverrides: { root: { flexWrap: "wrap", gap: 8 } } },
    MuiTooltip: { styleOverrides: { tooltip: { borderRadius: 7, fontSize: "0.74rem", backgroundColor: "#24334c" } } },
    MuiLink: { styleOverrides: { root: { textUnderlineOffset: "3px", textDecorationThickness: "1px" } } },
  },
});
