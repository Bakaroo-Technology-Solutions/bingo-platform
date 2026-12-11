import { Alert, Box, Button, InputAdornment, Stack, TextField, Typography } from "@mui/material";
import { useMutation } from "@tanstack/react-query";
import { useEffect, useMemo, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { login } from "../../api/admin";
import { clearSession, consumeSessionExpired, writeSession } from "../../api/session";
import { parseApiError } from "../../api/types";
import {
  isTestEnvironment,
  testEnvironmentBannerHeight,
} from "../../config/environment";
import { TestEnvironmentBanner } from "../../components/TestEnvironmentBanner";
import i18n from "../../i18n";
import bingoHeroImage from "../../assets/bingo-ethiopia-hero.png";

const LOGIN_EMAIL_KEY = "bingo-admin-login-email";

function SunsetBingoBrand({ compact = false }: { compact?: boolean }) {
  return (
    <Stack direction="row" spacing={1.5} alignItems="center">
      <Box
        sx={{
          width: compact ? 40 : 48,
          height: compact ? 40 : 48,
          display: "grid",
          placeItems: "center",
          borderRadius: 2.5,
          bgcolor: "primary.main",
          flexShrink: 0,
        }}
      >
        <svg width="30" height="30" viewBox="0 0 40 40" fill="none" aria-hidden="true" focusable="false">
          <path
            d="M11 23a9 9 0 0 1 18 0M20 5v4M8.7 10.7l2.8 2.8M5 23h4M31 23h4M28.5 13.5l2.8-2.8"
            stroke="white"
            strokeWidth="2.5"
            strokeLinecap="round"
          />
          <path d="M7 25h26M11 30h18" stroke="white" strokeWidth="2.5" strokeLinecap="round" />
        </svg>
      </Box>
      <Typography
        variant={compact ? "h6" : "h5"}
        sx={{ color: compact ? "text.primary" : "#ffffff", fontWeight: 750 }}
      >
        Sunset Bingo
      </Typography>
    </Stack>
  );
}

export function LoginPage() {
  // The login screen always renders in English, regardless of the browser
  // language or any previously signed-in account's preference.
  const t = i18n.getFixedT("en");
  const navigate = useNavigate();
  const location = useLocation();
  const [email, setEmail] = useState(() => window.localStorage.getItem(LOGIN_EMAIL_KEY) ?? "");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [sessionExpired, setSessionExpired] = useState(false);
  const loginPanelMinHeight = `calc(100dvh - ${isTestEnvironment ? testEnvironmentBannerHeight : 0}px)`;

  useEffect(() => {
    if (consumeSessionExpired()) setSessionExpired(true);
  }, []);

  useEffect(() => {
    if (email.trim()) {
      window.localStorage.setItem(LOGIN_EMAIL_KEY, email.trim());
    } else {
      window.localStorage.removeItem(LOGIN_EMAIL_KEY);
    }
  }, [email]);

  const redirectTo = useMemo(() => {
    return typeof location.state === "object" && location.state && "from" in location.state
      ? String((location.state as { from?: unknown }).from ?? "/dashboard")
      : "/dashboard";
  }, [location.state]);
  const accountActivated =
    typeof location.state === "object" &&
    location.state !== null &&
    "accountActivated" in location.state &&
    location.state.accountActivated === true;
  const passwordReset =
    typeof location.state === "object" &&
    location.state !== null &&
    "passwordReset" in location.state &&
    location.state.passwordReset === true;

  const mutation = useMutation({
    mutationFn: () => login({ email, password }),
    onSuccess: (response) => {
      writeSession({
        accessToken: response.accessToken,
        tokenType: response.tokenType,
        user: response.user,
      });
      navigate(response.user.mustChangePassword ? "/change-password" : redirectTo, { replace: true });
    },
    onError: (error) => {
      const parsed = parseApiError(error);
      if (parsed.cancelled) {
        setErrorMessage(null);
      } else if (parsed.status === 0) {
        setErrorMessage("login.noConnection");
      } else if (parsed.status === 503) {
        setErrorMessage("login.serviceUnavailable");
      } else if (parsed.status === 401 || parsed.status === 403 || parsed.code === "AUTH_INVALID_CREDENTIALS") {
        setErrorMessage("login.invalidCredentials");
      } else {
        setErrorMessage("login.unexpected");
      }
      clearSession();
    },
  });

  return (
    <Box
      component="main"
      data-testid="login-page"
      sx={{
        minHeight: "100dvh",
        display: "grid",
        gridTemplateColumns: { xs: "minmax(0, 1fr)", md: "minmax(0, 42fr) minmax(0, 58fr)" },
        gridTemplateRows: isTestEnvironment
          ? `${testEnvironmentBannerHeight}px minmax(0, 1fr)`
          : "minmax(0, 1fr)",
        bgcolor: "background.paper",
      }}
    >
      <TestEnvironmentBanner />
      <Box
        component="aside"
        data-testid="login-brand-panel"
        aria-labelledby="login-brand-title"
        sx={{
          position: "relative",
          display: { xs: "none", md: "flex" },
          minWidth: 0,
          minHeight: loginPanelMinHeight,
          overflow: "hidden",
          flexDirection: "column",
          justifyContent: "flex-start",
          px: { md: 5, lg: 7, xl: 9 },
          py: { md: 5, lg: 7 },
          color: "#ffffff",
          bgcolor: "#142033",
          backgroundImage: "linear-gradient(145deg, #1d304e 0%, #142033 58%, #101a2b 100%)",
        }}
      >
        <Box
          aria-hidden="true"
          sx={{
            position: "absolute",
            width: 380,
            height: 300,
            right: -88,
            bottom: -96,
            transform: "rotate(-12deg)",
            opacity: 0.48,
            pointerEvents: "none",
            backgroundImage:
              "linear-gradient(rgba(220, 231, 247, 0.14) 1px, transparent 1px), linear-gradient(90deg, rgba(220, 231, 247, 0.14) 1px, transparent 1px)",
            backgroundSize: "52px 52px",
            maskImage: "linear-gradient(to top, #000 5%, transparent 90%)",
          }}
        />
        <Box sx={{ position: "relative", zIndex: 1 }}>
          <SunsetBingoBrand />
        </Box>
        <Box sx={{ position: "relative", zIndex: 1, maxWidth: 570, py: 6, my: "auto" }}>
          <Box
            component="img"
            src={bingoHeroImage}
            alt="Bingo Ethiopia"
            sx={{
              display: "block",
              width: "100%",
              maxWidth: 520,
              height: "auto",
              mb: 4,
              borderRadius: 3,
              boxShadow: "0 16px 40px rgba(4, 12, 24, 0.28)",
            }}
          />
          <Typography
            variant="overline"
            sx={{ color: "primary.light", letterSpacing: "0.14em" }}
          >
            {t("login.adminConsole")}
          </Typography>
          <Typography
            id="login-brand-title"
            component="p"
            variant="h1"
            sx={{
              mt: 2,
              color: "#ffffff",
              fontSize: { md: "2.5rem", lg: "3.15rem", xl: "3.6rem" },
              lineHeight: 1.12,
            }}
          >
            {t("login.brandHeading")}
          </Typography>
          <Typography sx={{ mt: 2.5, maxWidth: 460, color: "#d0d8e5", fontSize: "1rem", lineHeight: 1.75 }}>
            {t("login.brandDescription")}
          </Typography>
          <Box sx={{ mt: 4, width: 44, height: 3, borderRadius: 99, bgcolor: "primary.main" }} />
        </Box>
      </Box>
      <Box
        component="section"
        data-testid="login-form-panel"
        aria-labelledby="login-heading"
        sx={{
          display: "flex",
          minWidth: 0,
          minHeight: loginPanelMinHeight,
          alignItems: { xs: "flex-start", md: "center" },
          justifyContent: "center",
          px: { xs: 3, sm: 5, md: 6, lg: 8 },
          py: { xs: 3, sm: 5, md: 6 },
          bgcolor: "background.default",
        }}
      >
        <Box sx={{ width: "100%", maxWidth: 430 }}>
          <Box sx={{ display: { xs: "block", md: "none" }, mb: 4 }}>
            <SunsetBingoBrand compact />
          </Box>
          <Stack spacing={3.5}>
            {accountActivated ? <Alert severity="success">{t("activation.success")}</Alert> : null}
            {passwordReset ? <Alert severity="success">{t("auth.passwordResetSuccess")}</Alert> : null}
            {sessionExpired ? <Alert severity="info">{t("login.sessionExpired")}</Alert> : null}
            <Stack spacing={1}>
              <Typography
                component="h1"
                id="login-heading"
                variant="h3"
                sx={{ color: "text.primary", fontSize: { xs: "1.75rem", sm: "2rem" } }}
              >
                {t("login.signInHeading")}
              </Typography>
            </Stack>
            <Stack
              spacing={2}
              component="form"
              data-testid="login-form"
              aria-busy={mutation.isPending}
              onSubmit={(event) => {
                event.preventDefault();
                if (mutation.isPending) return;
                setErrorMessage(null);
                mutation.mutate();
              }}
            >
              <TextField
                label={t("login.email")}
                value={email}
                onChange={(event) => setEmail(event.target.value)}
                name="email"
                autoComplete="username"
                fullWidth
                required
              />
              <TextField
                label={t("login.password")}
                type={showPassword ? "text" : "password"}
                value={password}
                onChange={(event) => setPassword(event.target.value)}
                name="password"
                autoComplete="current-password"
                fullWidth
                required
                InputProps={{
                  endAdornment: (
                    <InputAdornment position="end">
                      <Button
                        onClick={() => setShowPassword((current) => !current)}
                        aria-label={showPassword ? t("login.hidePassword") : t("login.showPassword")}
                        color="inherit"
                        size="small"
                        sx={{ minWidth: 0, px: 1 }}
                        type="button"
                      >
                        {showPassword ? t("login.hide") : t("login.show")}
                      </Button>
                    </InputAdornment>
                  ),
                }}
              />
              {errorMessage ? <Alert severity="error">{t(errorMessage)}</Alert> : null}
              <Button
                type="submit"
                variant="contained"
                size="large"
                fullWidth
                disabled={mutation.isPending}
                aria-busy={mutation.isPending}
                sx={{ minHeight: 50, mt: 0.5 }}
              >
                {mutation.isPending ? t("login.signingIn") : t("login.signIn")}
              </Button>
            </Stack>
            <Typography variant="caption" color="text.secondary">
              {t("login.secureAccess")}
            </Typography>
          </Stack>
        </Box>
      </Box>
    </Box>
  );
}
