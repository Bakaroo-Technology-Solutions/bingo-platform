import {
  AppBar,
  Alert,
  AlertTitle,
  Avatar,
  Box,
  Breadcrumbs,
  Button,
  CssBaseline,
  Dialog,
  DialogContent,
  DialogTitle,
  TextField,
  SvgIcon,
  Divider,
  Drawer,
  IconButton,
  Menu,
  MenuItem,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  Link,
  Stack,
  Toolbar,
  Tooltip,
  Typography,
  useMediaQuery,
} from "@mui/material";
import type { Theme } from "@mui/material/styles";
import {
  isTestEnvironment,
  testEnvironmentBannerHeight,
} from "../config/environment";
import {
  TestEnvironmentBanner,
} from "./TestEnvironmentBanner";
import { useCallback, useEffect, useMemo, useState } from "react";
import {
  Link as RouterLink,
  NavLink,
  Outlet,
  useLocation,
  useNavigate,
} from "react-router-dom";
import { clearSession, useSession } from "../api/session";
import { logoutAdminSession } from "../api/admin";
import { useTranslation } from "react-i18next";
import { translateAdminRole } from "../i18n";
import {
  adminNavigationGroups,
  getAdminRouteMetadata,
  getNavigationHref,
  getNavigationItem,
  getNavigationSearchText,
  getNavigationTarget,
  getVisibleNavigationGroups,
  isNavigationItemVisible,
  type NavIconName,
} from "./adminNavigation";

const expandedDrawerWidth = 236;
const collapsedDrawerWidth = 72;
const idleTimeoutMs = 15 * 60 * 1000;
const activityEvents = ["click", "keydown", "mousemove", "mousedown", "scroll", "touchstart", "pointerdown"];
const selectedNavigationColor = "#ffc098";
const selectedNavigationBackground = "rgba(231,106,47,0.16)";
const navigationIndicatorColor = "#ed7436";
const emptyPermissions: string[] = [];
const navGroupAccents: Record<string, { color: string; background: string }> = {
  "nav.overview": { color: "#8fc5ff", background: "rgba(80, 153, 255, 0.18)" },
  "nav.gameOperations": { color: "#62dec5", background: "rgba(47, 201, 168, 0.16)" },
  "nav.playersSupport": { color: "#c4a4ff", background: "rgba(159, 111, 240, 0.18)" },
  "nav.finance": { color: "#74d6ff", background: "rgba(71, 185, 232, 0.17)" },
  "nav.paymentGateways": { color: "#bca6ff", background: "rgba(159, 111, 240, 0.18)" },
  "nav.reports": { color: "#ffbd74", background: "rgba(241, 161, 67, 0.17)" },
  "nav.administration": { color: "#ff9eae", background: "rgba(234, 104, 132, 0.17)" },
};

const navIconPaths: Record<NavIconName, string[]> = {
  dashboard: ["M3 3h8v8H3z", "M13 3h8v5h-8z", "M13 10h8v11h-8z", "M3 13h8v8H3z"],
  sessions: ["M3 5h18", "M5 3v4", "M19 3v4", "M5 9h14v11H5z", "M8 13h3", "M8 16h6"],
  rooms: ["M3 21V8l9-5 9 5v13", "M9 21v-7h6v7", "M7 10h.01", "M17 10h.01"],
  community: ["M16 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2", "M10 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8", "M20 21v-2a4 4 0 0 0-3-3.87", "M16 3.13a4 4 0 0 1 0 7.75"],
  deposits: ["M12 3v12", "m7 10 5 5 5-5", "M5 17v4h14v-4"],
  claims: ["M4 4h16v16H4z", "m8 12 3 3 5-6", "M8 8h.01", "M16 8h.01"],
  support: ["M21 11.5a8.4 8.4 0 0 1-.9 3.8 8.5 8.5 0 0 1-7.6 4.7 8.4 8.4 0 0 1-3.8-.9L3 21l1.9-5.7a8.4 8.4 0 0 1-.9-3.8 8.5 8.5 0 0 1 4.7-7.6 8.4 8.4 0 0 1 3.8-.9h.5a8.5 8.5 0 0 1 8 8z"],
  players: ["M16 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2", "M10 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8", "M20 8v6", "M17 11h6"],
  verification: ["M12 3 4 6v5c0 5 3.4 8.8 8 10 4.6-1.2 8-5 8-10V6z", "m9 12 2 2 4-4"],
  wallet: ["M4 6h16v14H4z", "M4 6V4h13", "M16 12h4", "M16 12a2 2 0 1 0 0 4h4v-4z"],
  transfers: ["M7 7h14", "m17 3 4 4-4 4", "M17 17H3", "m7 13-4 4 4 4"],
  analytics: ["M3 3v18h18", "M7 14l4-4 4 3 5-7", "M7 18h.01", "M11 18h.01", "M15 18h.01", "M19 18h.01"],
  providers: ["M3 21h18", "M5 21V7l7-4 7 4v14", "M9 10h.01", "M15 10h.01", "M9 14h.01", "M15 14h.01", "M10 21v-4h4v4"],
  accounts: ["M3 8h18", "M5 8V5h14v3", "M5 8v11h14V8", "M8 12h3", "M8 15h6"],
  devices: ["M7 2h10v20H7z", "M10 5h4", "M11 18h2"],
  payments: ["M3 6h18v13H3z", "M3 10h18", "M7 15h4"],
  unmatched: ["M10.5 3a7.5 7.5 0 1 0 0 15 7.5 7.5 0 0 0 0-15", "m16 16 5 5", "m8 8 5 5", "m13 8-5 5"],
  reconciliation: ["M4 5h16", "M4 12h16", "M4 19h16", "m7 5 1 1 2-2", "m7 12 1 1 2-2", "m7 19 1 1 2-2"],
  settings: ["M4 6h16", "M4 12h16", "M4 18h16", "M8 4v4", "M15 10v4", "M11 16v4"],
  adminUsers: ["M16 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2", "M10 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8", "M19 8v6", "M16 11h6"],
  staffRoles: ["M12 3 4 7v5c0 5 3.5 8 8 9 4.5-1 8-4 8-9V7z", "m9 12 2 2 4-4"],
  audit: ["M8 6h13", "M8 12h13", "M8 18h13", "M3 6h.01", "M3 12h.01", "M3 18h.01"],
  collapse: ["m15 18-6-6 6-6"],
  expand: ["m9 18 6-6-6-6"],
  close: ["m18 6-12 12", "m6 6 12 12"],
};

function NavIcon({ name, size = 20 }: { name: NavIconName; size?: number }) {
  return (
    <Box component="svg" viewBox="0 0 24 24" aria-hidden="true" focusable="false" sx={{ width: size, height: size, flexShrink: 0 }}>
      {navIconPaths[name].map((path) => (
        <Box
          component="path"
          key={path}
          d={path}
          fill="none"
          stroke="currentColor"
          strokeWidth="1.8"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      ))}
    </Box>
  );
}

export function AppShell() {
  const { t } = useTranslation();
  const session = useSession();
  const location = useLocation();
  const navigate = useNavigate();
  const [accountMenuAnchor, setAccountMenuAnchor] = useState<null | HTMLElement>(null);
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [pageSearchOpen, setPageSearchOpen] = useState(false);
  const [pageSearch, setPageSearch] = useState("");
  const isMobile = useMediaQuery("(max-width:899.95px)");
  const [desktopNavCollapsed, setDesktopNavCollapsed] = useState(() => {
    try {
      return window.localStorage.getItem("bingo-admin-nav-collapsed") === "true";
    } catch (error) {
      console.warn("Could not read the saved navigation preference.", error);
      return false;
    }
  });
  const navigationCollapsed = !isMobile && desktopNavCollapsed;
  const drawerWidth = navigationCollapsed ? collapsedDrawerWidth : expandedDrawerWidth;
  const pageTrail = useMemo(
    () => getAdminRouteMetadata(location.pathname),
    [location.pathname],
  );
  const endSession = useCallback(() => {
    const token = session?.accessToken;
    clearSession();
    if (token) {
      void logoutAdminSession(token).catch((error: unknown) => {
        console.warn(
          "Admin session could not be invalidated on the server.",
          error instanceof Error ? error.name : "Unknown error",
        );
      });
    }
    setAccountMenuAnchor(null);
    navigate("/login", { replace: true });
  }, [navigate, session?.accessToken]);

  useEffect(() => {
    if (pageTrail) {
      document.title = `${t(pageTrail.title)} | ${t("brand")}`;
    }
  }, [pageTrail, t]);
  const permissions = session?.user.effectivePermissions ?? emptyPermissions;
  const visibleNavGroups = useMemo(
    () => getVisibleNavigationGroups(permissions),
    [permissions],
  );
  const searchablePages = useMemo(
    () => visibleNavGroups
      .flatMap((group) => group.items.map((item) => ({ item, group })))
      .filter(({ item, group }) =>
        getNavigationSearchText(item, group, t).includes(pageSearch.trim().toLocaleLowerCase()),
      ),
    [pageSearch, t, visibleNavGroups],
  );
  useEffect(() => {
    const onShortcut = (event: KeyboardEvent) => {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === "k") {
        event.preventDefault();
        setPageSearch("");
        setPageSearchOpen((open) => !open);
      }
    };
    window.addEventListener("keydown", onShortcut);
    return () => window.removeEventListener("keydown", onShortcut);
  }, []);

  const [expandedGroups, setExpandedGroups] = useState<Set<string>>(() => new Set(
    visibleNavGroups
      .filter((group) => group.items.some((item) => item.id === pageTrail?.navigationId))
      .map((group) => group.title),
  ));

  const accountMenuOpen = Boolean(accountMenuAnchor);

  const activeGroupTitles = useMemo(
    () => visibleNavGroups
      .filter((group) => group.items.some((item) => item.id === pageTrail?.navigationId))
      .map((group) => group.title),
    [pageTrail?.navigationId, visibleNavGroups],
  );

  useEffect(() => {
    if (activeGroupTitles.length) {
      setExpandedGroups((current) => new Set([...current, ...activeGroupTitles]));
    }
  }, [activeGroupTitles]);

  const breadcrumbItems = useMemo(() => {
    if (!pageTrail) {
      return [];
    }
    const navigationItem = getNavigationItem(pageTrail.navigationId);
    const group = adminNavigationGroups.find((candidate) => candidate.id === navigationItem?.groupId);
    const parent = getNavigationItem(pageTrail.parentNavigationId);
    const items: Array<{ label: string; href?: string }> = [];
    if (group && group.id !== "overview") {
      items.push({ label: group.title });
    }
    if (parent && isNavigationItemVisible(parent, permissions)) {
      const parentTo = getNavigationTarget(parent, permissions);
      if (parentTo !== location.pathname) {
        items.push({
          label: parent.label,
          href: getNavigationHref(parentTo, location.pathname, location.search),
        });
      }
    }
    items.push({ label: pageTrail.title });
    return items;
  }, [location.pathname, location.search, pageTrail, permissions]);

  useEffect(() => {
    try {
      window.localStorage.setItem("bingo-admin-nav-collapsed", String(desktopNavCollapsed));
    } catch (error) {
      console.warn("Could not save the navigation preference.", error);
    }
  }, [desktopNavCollapsed]);

  useEffect(() => {
    if (!session) {
      return;
    }

    let timeoutId = window.setTimeout(handleIdleLogout, idleTimeoutMs);

    function resetIdleTimer() {
      window.clearTimeout(timeoutId);
      timeoutId = window.setTimeout(handleIdleLogout, idleTimeoutMs);
    }

    function handleIdleLogout() {
      endSession();
    }

    activityEvents.forEach((eventName) => {
      window.addEventListener(eventName, resetIdleTimer, { passive: true });
    });

    return () => {
      window.clearTimeout(timeoutId);
      activityEvents.forEach((eventName) => {
        window.removeEventListener(eventName, resetIdleTimer);
      });
    };
  }, [endSession, session]);

  const handleLogout = endSession;

  return (
    <Box sx={{ display: "flex", minHeight: "100dvh", bgcolor: "background.default" }}>
      <CssBaseline />
      <Link
        href="#admin-main-content"
        sx={{
          position: "fixed",
          zIndex: (theme: Theme) => theme.zIndex.tooltip + 1,
          top: 8,
          left: 8,
          px: 2,
          py: 1,
          borderRadius: 2,
          bgcolor: "background.paper",
          boxShadow: 3,
          transform: "translateY(-160%)",
          "&:focus": { transform: "translateY(0)" },
        }}
      >{t("Skip to main content")}</Link>
      <Dialog open={pageSearchOpen} onClose={() => setPageSearchOpen(false)} fullWidth maxWidth="sm">
        <DialogTitle>{t("Search pages")}</DialogTitle>
        <DialogContent>
          <TextField autoFocus fullWidth label={t("Search pages")} value={pageSearch} onChange={(event) => setPageSearch(event.target.value)} sx={{ mt: 1 }} />
          <List aria-label={t("navigation.primary")} sx={{ maxHeight: "50vh", overflowY: "auto", mt: 1 }}>
            {searchablePages.map(({ item, group }) => <ListItemButton component={RouterLink} to={getNavigationHref(item.to, location.pathname, location.search)} key={item.id} onClick={() => setPageSearchOpen(false)} sx={{ borderRadius: 1 }}>
              <ListItemIcon sx={{ minWidth: 36 }}><NavIcon name={item.icon} size={18} /></ListItemIcon>
              <ListItemText primary={t(item.label)} secondary={t(group.title)} />
            </ListItemButton>)}
            {!searchablePages.length ? <Typography color="text.secondary" sx={{ p: 2 }}>{t("No pages found")}</Typography> : null}
          </List>
        </DialogContent>
      </Dialog>
      <AppBar position="fixed" sx={{ zIndex: (theme: Theme) => theme.zIndex.drawer + 1 }}>
        <TestEnvironmentBanner />
        <Toolbar sx={{ gap: 1, px: { xs: 1, sm: 2 } }}>
          {isMobile ? (
            <Button
              color="inherit"
              aria-label={t("menu.openNavigation")}
              aria-expanded={mobileNavOpen}
              aria-controls="admin-primary-navigation"
              onClick={() => setMobileNavOpen(true)}
              sx={{ minWidth: 0, px: 1, textTransform: "none" }}
            >
              {t("menu.open")}
            </Button>
          ) : null}
          <Box
            aria-hidden="true"
            sx={{ width: 34, height: 34, display: "grid", placeItems: "center", borderRadius: "8px", background: "linear-gradient(145deg, #d16629, #a6370d)", boxShadow: "inset 0 1px 1px #ffffff55, 0 2px 4px #94380f26", color: "#fff", fontSize: 17, fontWeight: 800, letterSpacing: "-0.06em", flexShrink: 0 }}
          >S</Box>
          <Stack spacing={0} sx={{ flexGrow: 1, minWidth: 0 }}>
            <Typography variant="subtitle1" noWrap sx={{ color: "text.primary", fontWeight: 750, lineHeight: 1.2 }}>
              {t("brand")}
            </Typography>
            <Typography variant="caption" color="text.secondary" noWrap sx={{ display: { xs: "none", sm: "block" } }}>
              {t("Operations console")}
            </Typography>
          </Stack>
          <Button
            variant="outlined"
            onClick={() => { setPageSearch(""); setPageSearchOpen(true); }}
            aria-label={t("Search pages")}
            startIcon={<SvgIcon sx={{ fontSize: 18 }}><path d="M9.5 3a6.5 6.5 0 1 0 4.06 11.58L19 20l1-1-5.42-5.44A6.5 6.5 0 0 0 9.5 3m0 2a4.5 4.5 0 1 1 0 9 4.5 4.5 0 0 1 0-9" /></SvgIcon>}
            sx={{ mr: 1, minWidth: 0, width: { xs: 36, md: 230 }, justifyContent: { xs: "center", md: "flex-start" }, bgcolor: "#fff", color: "text.secondary", borderColor: "#d0d9e5", px: { xs: 1, md: 1.5 }, "& .MuiButton-startIcon": { m: { xs: 0, md: undefined }, mr: { md: 1 } } }}
          >
            <Box component="span" sx={{ display: { xs: "none", md: "block" }, flex: 1, textAlign: "left" }}>{t("Search pages")}</Box>
            <Box component="kbd" sx={{ display: { xs: "none", md: "block" }, ml: 2, fontSize: 11, bgcolor: "#eef2f7", border: "1px solid #dbe2ec", borderRadius: 1, px: 0.5 }}>⌘ / Ctrl K</Box>
          </Button>
          <Button
            color="inherit"
            onClick={(event) => setAccountMenuAnchor(event.currentTarget)}
            aria-haspopup="menu"
            aria-expanded={accountMenuOpen}
            aria-controls={accountMenuOpen ? "admin-account-menu" : undefined}
            sx={{
              px: 1.5,
              py: 0.75,
              borderRadius: 2,
              border: "1px solid",
              borderColor: "divider",
              textTransform: "none",
              color: "text.primary",
              maxWidth: { xs: 156, sm: 230 },
              minWidth: 0,
              "&:hover": { bgcolor: "action.hover" },
            }}
          >
            <Stack direction="row" spacing={1} alignItems="center">
              <Avatar sx={{ width: 30, height: 30, bgcolor: "primary.light", color: "primary.dark", fontSize: 13, fontWeight: 700 }}>
                {session?.user.displayName?.slice(0, 1)?.toUpperCase() ?? "A"}
              </Avatar>
              <Stack spacing={0} alignItems="flex-start">
                <Typography variant="body2" lineHeight={1.2} noWrap sx={{ maxWidth: { xs: 88, sm: 160 } }}>
                  {session?.user.displayName ?? t("account")}
                </Typography>
                <Typography variant="caption" color="text.secondary" noWrap sx={{ lineHeight: 1.2, maxWidth: 160, display: { xs: "none", sm: "block" } }}>
                  {session?.user.staffRoles?.map((role) => translateAdminRole(role, t)).join(", ") || t("noRole")}
                </Typography>
              </Stack>
            </Stack>
          </Button>
          <Menu
            id="admin-account-menu"
            anchorEl={accountMenuAnchor}
            open={accountMenuOpen}
            onClose={() => setAccountMenuAnchor(null)}
            anchorOrigin={{ vertical: "bottom", horizontal: "right" }}
            transformOrigin={{ vertical: "top", horizontal: "right" }}
          >
            <MenuItem
              onClick={() => {
                navigate("/profile");
                setAccountMenuAnchor(null);
              }}
            >
              {t("menu.profile")}
            </MenuItem>
            <MenuItem
              onClick={() => {
                navigate("/change-password");
                setAccountMenuAnchor(null);
              }}
            >
              {t("menu.changePassword")}
            </MenuItem>
            <MenuItem onClick={handleLogout}>{t("menu.logout")}</MenuItem>
          </Menu>
        </Toolbar>
      </AppBar>
      <Drawer
        variant={isMobile ? "temporary" : "permanent"}
        open={!isMobile || mobileNavOpen}
        onClose={() => setMobileNavOpen(false)}
        ModalProps={{ keepMounted: true }}
        sx={{
          width: drawerWidth,
          flexShrink: 0,
          [`& .MuiDrawer-paper`]: {
            width: drawerWidth,
            boxSizing: "border-box",
            overflowX: "hidden",
            color: "#e8edf5",
            backgroundColor: "#142033",
            backgroundImage: "linear-gradient(180deg, #1a2b47 0%, #142033 44%, #111d31 100%)",
            borderRight: "1px solid #293b56",
            transition: (theme: Theme) => theme.transitions.create("width"),
            "& .MuiIconButton-root": {
              color: "#a9bad4",
              "&:hover": { color: "#fff", bgcolor: "rgba(255,255,255,0.08)" },
            },
          },
        }}
      >
        {isTestEnvironment ? <Box aria-hidden="true" sx={{ height: testEnvironmentBannerHeight, flexShrink: 0 }} /> : null}
        <Toolbar />
        <Box
          component="nav"
          id="admin-primary-navigation"
          aria-label={t("navigation.primary")}
          sx={{ display: "flex", flex: 1, minHeight: 0, flexDirection: "column", overflowY: "auto", px: 1.25, pb: 1.5 }}
        >
          <Stack
            direction={navigationCollapsed ? "column" : "row"}
            alignItems="center"
            justifyContent={navigationCollapsed ? "center" : "space-between"}
            sx={{ px: navigationCollapsed ? 0 : 0.75, py: 1, mb: 0.5 }}
          >
            {!navigationCollapsed ? (
              <Typography variant="overline" noWrap sx={{ color: "#9bacc7", fontSize: "0.72rem", fontWeight: 750, letterSpacing: "0.12em" }}>
                {t("navigation.primary")}
              </Typography>
            ) : null}
            {isMobile ? (
              <IconButton
                aria-label={t("menu.closeNavigation")}
                onClick={() => setMobileNavOpen(false)}
                sx={{ alignSelf: "flex-end" }}
              >
                <NavIcon name="close" />
              </IconButton>
            ) : (
              <Tooltip title={t(navigationCollapsed ? "menu.expandNavigation" : "menu.collapseNavigation")} placement="right">
                <IconButton
                  aria-label={t(navigationCollapsed ? "menu.expandNavigation" : "menu.collapseNavigation")}
                  aria-pressed={navigationCollapsed}
                  onClick={() => setDesktopNavCollapsed((collapsed) => !collapsed)}
                  size="small"
                >
                  <NavIcon name={navigationCollapsed ? "expand" : "collapse"} />
                </IconButton>
              </Tooltip>
            )}
          </Stack>
          <Box sx={{ flex: 1 }}>
            {visibleNavGroups.map((group, groupIndex) => {
              const isExpanded = expandedGroups.has(group.title);
              const activeGroup = activeGroupTitles.includes(group.title);
              const groupId = `nav-group-${group.title.replace(/[^a-z0-9]+/gi, "-").toLowerCase()}`;
              const groupIcon = group.items[0]?.icon ?? "dashboard";
              const accent = navGroupAccents[group.title] ?? navGroupAccents["nav.gameOperations"];
              if ("standalone" in group && group.standalone) {
                const item = group.items[0];
                const active = pageTrail?.navigationId === item.id;
                return (
                  <Tooltip key={group.title} title={navigationCollapsed ? t(item.label) : ""} placement="right">
                    <ListItemButton
                      component={RouterLink}
                      to={getNavigationHref(item.to, location.pathname, location.search)}
                      onClick={() => setMobileNavOpen(false)}
                      selected={active}
                      aria-current={active ? "page" : undefined}
                      sx={{
                        position: "relative",
                        borderRadius: "12px",
                        minHeight: 44,
                        mb: 0.75,
                        px: navigationCollapsed ? 1.5 : 1,
                        justifyContent: navigationCollapsed ? "center" : "flex-start",
                        color: active ? selectedNavigationColor : "#d5deed",
                        transition: "background-color 160ms ease, color 160ms ease",
                        "&:hover": { bgcolor: "rgba(255,255,255,0.07)" },
                        "&.Mui-selected": {
                          color: selectedNavigationColor,
                          bgcolor: selectedNavigationBackground,
                          "&::before": {
                            content: '""',
                            position: "absolute",
                            left: -10,
                            top: 9,
                            bottom: 9,
                            width: 3,
                            borderRadius: "0 4px 4px 0",
                            bgcolor: navigationIndicatorColor,
                          },
                        },
                      }}
                    >
                      <ListItemIcon sx={{ minWidth: navigationCollapsed ? 0 : 38, color: "inherit", justifyContent: "center" }}>
                        <NavIcon name={item.icon} />
                      </ListItemIcon>
                      {!navigationCollapsed ? <ListItemText primary={t(item.label)} /> : null}
                    </ListItemButton>
                  </Tooltip>
                );
              }
              return (
                <Box key={group.title} sx={{ mb: 0.25 }}>
                  <Tooltip title={navigationCollapsed ? t(group.title) : ""} placement="right">
                    <ListItemButton
                      onClick={() => {
                        setExpandedGroups((currentGroups) => {
                          const nextGroups = new Set(currentGroups);
                          if (nextGroups.has(group.title)) {
                            nextGroups.delete(group.title);
                          } else {
                            nextGroups.add(group.title);
                          }
                          return nextGroups;
                        });
                      }}
                      sx={{
                        borderRadius: "10px",
                        minHeight: navigationCollapsed ? 40 : 36,
                        mb: 0.5,
                        px: navigationCollapsed ? 1.5 : 1.25,
                        justifyContent: navigationCollapsed ? "center" : "flex-start",
                        color: activeGroup ? selectedNavigationColor : "#d5deed",
                        transition: "background-color 160ms ease, color 160ms ease",
                        "&:hover": {
                          bgcolor: "rgba(255,255,255,0.06)",
                        },
                      }}
                      aria-expanded={isExpanded}
                      aria-controls={groupId}
                    >
                      <ListItemIcon
                        sx={{
                          minWidth: navigationCollapsed ? 0 : 34,
                          color: accent.color,
                          justifyContent: "center",
                          "& > svg": {
                            boxSizing: "content-box",
                            p: 0.6,
                            borderRadius: "9px",
                            backgroundColor: accent.background,
                          },
                        }}
                      >
                        <NavIcon name={groupIcon} size={16} />
                      </ListItemIcon>
                      {!navigationCollapsed ? (
                        <>
                          <ListItemText
                            primary={t(group.title)}
                            primaryTypographyProps={{
                              variant: "caption",
                              fontWeight: 700,
                              fontSize: "0.78rem",
                              letterSpacing: "0.055em",
                              lineHeight: 1.2,
                              sx: { color: "inherit", whiteSpace: "normal", overflowWrap: "anywhere" },
                            }}
                          />
                          <Typography component="span" variant="caption" aria-hidden="true" sx={{ ml: 0.5, color: "#8fa2c0" }}>
                            {isExpanded ? "▾" : "▸"}
                          </Typography>
                        </>
                      ) : null}
                    </ListItemButton>
                  </Tooltip>
                  {isExpanded ? (
                    <List
                      id={groupId}
                      disablePadding
                      sx={{
                        position: "relative",
                        py: 0.25,
                        ml: navigationCollapsed ? 0 : 1.5,
                        pl: navigationCollapsed ? 0 : 1.25,
                        borderLeft: navigationCollapsed ? "none" : "1px solid",
                        borderColor: "rgba(164, 185, 218, 0.18)",
                      }}
                    >
                      {group.items.map((item) => {
                        const active = pageTrail?.navigationId === item.id;
                        return (
                          <Tooltip key={item.to} title={navigationCollapsed ? t(item.label) : ""} placement="right">
                            <ListItemButton
                              component={RouterLink}
                              to={getNavigationHref(item.to, location.pathname, location.search)}
                              onClick={() => setMobileNavOpen(false)}
                              selected={active}
                              aria-current={active ? "page" : undefined}
                              sx={{
                                position: "relative",
                                borderRadius: "10px",
                                minHeight: 38,
                                mb: 0.25,
                                px: navigationCollapsed ? 1.5 : 0.75,
                                justifyContent: navigationCollapsed ? "center" : "flex-start",
                                color: active ? selectedNavigationColor : "#bac8dc",
                                transition: "background-color 160ms ease, color 160ms ease",
                                "&:hover": { bgcolor: "rgba(255,255,255,0.07)" },
                                "&.Mui-selected": {
                                  color: selectedNavigationColor,
                                  bgcolor: selectedNavigationBackground,
                                  "&::before": {
                                    content: '""',
                                    position: "absolute",
                                    left: -10,
                                    top: 8,
                                    bottom: 8,
                                    width: 3,
                                    borderRadius: "0 4px 4px 0",
                                    bgcolor: navigationIndicatorColor,
                                  },
                                },
                              }}
                            >
                              <ListItemIcon
                                sx={{
                                  minWidth: navigationCollapsed ? 0 : 34,
                                  color: active ? selectedNavigationColor : "#91a3bd",
                                  justifyContent: "center",
                                }}
                              >
                                <NavIcon name={item.icon} size={18} />
                              </ListItemIcon>
                              {!navigationCollapsed ? (
                                <ListItemText
                                  primary={t(item.label)}
                                  primaryTypographyProps={{
                                    variant: "body2",
                                    fontWeight: active ? 650 : 450,
                                    sx: { color: "inherit", fontSize: "0.875rem", lineHeight: 1.35, whiteSpace: "normal", overflowWrap: "anywhere" },
                                  }}
                                />
                              ) : null}
                            </ListItemButton>
                          </Tooltip>
                        );
                      })}
                    </List>
                  ) : null}
                  {groupIndex < visibleNavGroups.length - 1 ? <Divider sx={{ my: 0.5, mx: 1, borderColor: "rgba(164, 185, 218, 0.13)" }} /> : null}
                </Box>
              );
            })}
          </Box>
          {!navigationCollapsed ? (
            <Typography variant="caption" sx={{ mx: 0.75, px: 0.25, pt: 1.5, mt: 1, color: "#91a3bd", borderTop: "1px solid rgba(164, 185, 218, 0.16)" }}>
              {t("Operations console")}
            </Typography>
          ) : null}
        </Box>
      </Drawer>
      <Box
        component="main"
        id="admin-main-content"
        tabIndex={-1}
        sx={{
          flex: 1,
          minWidth: 0,
          "--admin-header-height": `${60 + (isTestEnvironment ? testEnvironmentBannerHeight : 0)}px`,
          px: { xs: 1.5, sm: 2.5, lg: 3 },
          pb: { xs: 3, md: 4 },
        }}
      >
        {isTestEnvironment ? <Box aria-hidden="true" sx={{ height: testEnvironmentBannerHeight, flexShrink: 0 }} /> : null}
        <Toolbar />
          <Box className="admin-page-content" sx={{ width: "100%", minWidth: 0, mx: "auto" }}>
          {pageTrail ? (
            <Breadcrumbs aria-label={t("Breadcrumbs")} sx={{ py: 1.75, mb: 0, color: "text.secondary", "& .MuiBreadcrumbs-separator": { mx: 1 } }}>
              {breadcrumbItems.map((item, index) => {
                const current = index === breadcrumbItems.length - 1;
                return item.href ? (
                  <Link key={`${item.label}-${item.href}`} component={NavLink} to={item.href} underline="hover" color="inherit" sx={{ fontSize: "0.79rem", fontWeight: 550 }}>
                    {t(item.label)}
                  </Link>
                ) : (
                  <Typography
                    key={`${item.label}-${index}`}
                    color={current ? "text.primary" : "text.secondary"}
                    variant="body2"
                    aria-current={current ? "page" : undefined}
                    sx={{ fontSize: "0.79rem", fontWeight: current ? 650 : 550 }}
                  >
                    {t(item.label)}
                  </Typography>
                );
              })}
            </Breadcrumbs>
          ) : null}
          {session?.user.identityType === "STAFF" && permissions.length === 0 ? (
            <Alert
              severity="warning"
              action={
                <Button color="inherit" size="small" onClick={handleLogout}>
                  {t("menu.logout")}
                </Button>
              }
              sx={{ mb: 2 }}
            >
              <AlertTitle>{t("Access not configured")}</AlertTitle>
              {t("Your account is signed in, but no staff permissions are assigned. Contact an administrator to configure your access.")}
            </Alert>
          ) : null}
          <Outlet />
        </Box>
      </Box>
    </Box>
  );
}
