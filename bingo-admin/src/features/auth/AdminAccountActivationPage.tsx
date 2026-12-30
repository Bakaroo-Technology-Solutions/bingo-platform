import { Alert, Button, Container, Paper, Stack, TextField, Typography } from "@mui/material";
import { useMutation } from "@tanstack/react-query";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import {
  activateAdminAccount,
  validateAdminAccountActivationToken,
  resetAdminAccountPassword,
  validateAdminPasswordResetToken,
} from "../../api/admin";
import { getFieldError, parseApiError } from "../../api/types";
import i18n from "../../i18n";

type TokenStatus = "checking" | "valid" | "waiting" | "invalid" | "error";

export function AdminAccountActivationPage({ resetPassword = false }: { resetPassword?: boolean }) {
  // Unauthenticated account activation always renders in English.
  const t = i18n.getFixedT("en");
  const navigate = useNavigate();
  const location = useLocation();
  const [token, setToken] = useState(() => new URLSearchParams(window.location.hash.slice(1)).get("token") ?? "");
  const [tokenStatus, setTokenStatus] = useState<TokenStatus>(() =>
    token ? "checking" : "invalid",
  );
  const [onboardingState, setOnboardingState] = useState<
    "PENDING_ROLE_ASSIGNMENT" | "AWAITING_INDEPENDENT_APPROVAL" | "READY_FOR_ACTIVATION" | null
  >(null);
  const [validationAttempt, setValidationAttempt] = useState(0);
  const newPasswordInput = useRef<HTMLInputElement>(null);
  const confirmPasswordInput = useRef<HTMLInputElement>(null);
  const [newPasswordTouched, setNewPasswordTouched] = useState(false);
  const [confirmPasswordTouched, setConfirmPasswordTouched] = useState(false);
  const [newPasswordValid, setNewPasswordValid] = useState(false);
  const [confirmPasswordHasValue, setConfirmPasswordHasValue] = useState(false);
  const [passwordsMatch, setPasswordsMatch] = useState(false);
  const [newPasswordChangedAfterFailure, setNewPasswordChangedAfterFailure] = useState(false);
  const [confirmPasswordChangedAfterFailure, setConfirmPasswordChangedAfterFailure] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const activationMutation = useMutation({
    mutationFn: () => (resetPassword ? resetAdminAccountPassword : activateAdminAccount)({
      token,
      newPassword: newPasswordInput.current?.value ?? "",
    }),
    onSuccess: () => {
      setErrorMessage(null);
      setToken("");
      setTokenStatus("invalid");
      if (newPasswordInput.current) newPasswordInput.current.value = "";
      if (confirmPasswordInput.current) confirmPasswordInput.current.value = "";
      if (resetPassword) {
        navigate("/login", { replace: true, state: { passwordReset: true } });
        return;
      }
      navigate("/login", { replace: true, state: { accountActivated: true } });
    },
    onError: (error) => {
      const parsed = parseApiError(error);
      if (parsed.cancelled) {
        setErrorMessage(null);
      } else if (parsed.status === 0) {
        setErrorMessage("login.noConnection");
      } else if (parsed.status === 401 || parsed.status === 403 || parsed.status === 404) {
        setTokenStatus("invalid");
        setErrorMessage(null);
      } else if (parsed.code === "STAFF_ROLE_APPROVAL_PENDING"
        || parsed.code === "STAFF_INITIAL_ROLE_ASSIGNMENT_REQUIRED") {
        setOnboardingState(parsed.code === "STAFF_ROLE_APPROVAL_PENDING"
          ? "AWAITING_INDEPENDENT_APPROVAL"
          : "PENDING_ROLE_ASSIGNMENT");
        setTokenStatus("waiting");
        setErrorMessage(null);
      } else {
        setErrorMessage("activation.unexpected");
      }
      setNewPasswordChangedAfterFailure(false);
      setConfirmPasswordChangedAfterFailure(false);
    },
  });

  useEffect(() => {
    if (!token) return;
    let active = true;
    const validation = resetPassword
      ? validateAdminPasswordResetToken(token).then(() => null)
      : validateAdminAccountActivationToken(token).then((result) => result.onboardingState);
    void validation
      .then((state) => {
        if (!active) return;
        if (state === null) {
          setTokenStatus("valid");
          return;
        }
        setOnboardingState(state);
        setTokenStatus(state === "READY_FOR_ACTIVATION" ? "valid" : "waiting");
      })
      .catch(error => {
        if (!active) return;
        const status = parseApiError(error).status;
        setTokenStatus(
          status === 400 || status === 401 || status === 403 || status === 404
            ? "invalid"
            : "error",
        );
      });
    return () => {
      active = false;
    };
  }, [resetPassword, token, validationAttempt]);

  useEffect(() => {
    const handleHashChange = () => {
      const nextToken = new URLSearchParams(window.location.hash.slice(1)).get("token") ?? "";
      setToken(nextToken);
      setTokenStatus(nextToken ? "checking" : "invalid");
      setOnboardingState(null);
      setValidationAttempt(attempt => attempt + 1);
      setErrorMessage(null);
      setNewPasswordTouched(false);
      setConfirmPasswordTouched(false);
      setNewPasswordValid(false);
      setConfirmPasswordHasValue(false);
      setPasswordsMatch(false);
      if (newPasswordInput.current) newPasswordInput.current.value = "";
      if (confirmPasswordInput.current) confirmPasswordInput.current.value = "";
    };
    window.addEventListener("hashchange", handleHashChange);
    return () => window.removeEventListener("hashchange", handleHashChange);
  }, [resetPassword]);

  const newPasswordError = (newPasswordTouched && !newPasswordValid) ||
    (!newPasswordChangedAfterFailure &&
      getFieldError(activationMutation.error, "newPassword"))
    ? t("activation.passwordRequirements")
    : undefined;
  const confirmationError = !confirmPasswordChangedAfterFailure &&
    getFieldError(activationMutation.error, "confirmPassword")
    ? t("activation.passwordMismatch")
    : confirmPasswordTouched
      ? !confirmPasswordHasValue
        ? t("This field is required.")
        : !passwordsMatch
          ? t("activation.passwordMismatch")
          : undefined
      : undefined;
  const canActivate =
    Boolean(token) && tokenStatus === "valid" &&
    newPasswordValid && passwordsMatch &&
    !activationMutation.isPending;
  const retryTokenValidation = () => {
    setTokenStatus("checking");
    setValidationAttempt(attempt => attempt + 1);
  };

  const updatePasswordValidity = (field: "newPassword" | "confirmPassword") => {
    const newPassword = newPasswordInput.current?.value ?? "";
    const confirmPassword = confirmPasswordInput.current?.value ?? "";
    const nextPasswordValid = newPassword.length >= 8 && newPassword.length <= 72;
    const nextConfirmHasValue = confirmPassword.length > 0;
    const nextPasswordsMatch = nextConfirmHasValue && newPassword === confirmPassword;
    setNewPasswordTouched((touched) => touched || Boolean(newPassword));
    setConfirmPasswordTouched((touched) => touched || nextConfirmHasValue);
    setNewPasswordValid((valid) => valid === nextPasswordValid ? valid : nextPasswordValid);
    setConfirmPasswordHasValue((hasValue) =>
      hasValue === nextConfirmHasValue ? hasValue : nextConfirmHasValue,
    );
    setPasswordsMatch((matches) =>
      matches === nextPasswordsMatch ? matches : nextPasswordsMatch,
    );
    if (field === "newPassword") {
      setNewPasswordChangedAfterFailure(true);
    } else {
      setConfirmPasswordChangedAfterFailure(true);
    }
    if (errorMessage) setErrorMessage(null);
  };

  const submitActivation = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!token || tokenStatus !== "valid" || activationMutation.isPending) return;
    updatePasswordValidity("newPassword");
    updatePasswordValidity("confirmPassword");
    const newPassword = newPasswordInput.current?.value ?? "";
    const confirmPassword = confirmPasswordInput.current?.value ?? "";
    if (newPassword.length < 8 || newPassword.length > 72 ||
        !confirmPassword || newPassword !== confirmPassword) {
      setNewPasswordTouched(true);
      setConfirmPasswordTouched(true);
      return;
    }
    setErrorMessage(null);
    activationMutation.mutate();
  };

  useEffect(() => {
    if (token && window.location.hash) {
      window.history.replaceState(window.history.state, document.title, `${location.pathname}${location.search}`);
    }
  }, [location.pathname, location.search, token]);

  return (
    <Container maxWidth="sm" sx={{ minHeight: "100vh", display: "flex", alignItems: "center", py: { xs: 3, sm: 6 } }}>
      <Paper elevation={0} variant="outlined" sx={{ width: "100%", p: { xs: 2.5, sm: 4 }, borderRadius: 3 }}>
        <Stack component="form" spacing={3} onSubmit={submitActivation} noValidate>
          <div>
            <Typography variant="h4" fontWeight={700} gutterBottom>
              {resetPassword ? "Reset your password" : t("activation.title")}
            </Typography>
            <Typography color="text.secondary">
              {resetPassword
                ? "Choose a new password to restore access to your admin account."
                : t("activation.description")}
            </Typography>
          </div>
          {tokenStatus === "checking" ? (
            <Alert severity="info">{resetPassword ? t("auth.checkingResetLink") : t("Checking activation link...")}</Alert>
          ) : null}
          {tokenStatus === "invalid" ? (
            <Alert severity="error">{resetPassword ? t("auth.resetPasswordInvalidLink") : t("This activation link is invalid, expired or already used. Sign in or request a new invitation.")}</Alert>
          ) : null}
          {tokenStatus === "error" ? (
            <Alert severity="error">
              {resetPassword ? t("auth.resetPasswordVerifyError") : t("Unable to verify this activation link. Please try again.")}
              <Button type="button" size="small" onClick={retryTokenValidation}>{t("Retry")}</Button>
            </Alert>
          ) : null}
          {tokenStatus === "waiting" ? (
            <Alert severity="info">
              {onboardingState === "AWAITING_INDEPENDENT_APPROVAL"
                ? t("activation.awaitingApproval")
                : t("activation.awaitingRoleAssignment")}
              <Button type="button" size="small" onClick={retryTokenValidation}>
                {t("Check again")}
              </Button>
            </Alert>
          ) : null}
          {tokenStatus === "valid" ? (
            <>
              <TextField
                label={t("activation.newPassword")}
                type="password"
                inputRef={newPasswordInput}
                autoComplete="new-password"
                error={Boolean(newPasswordError)}
                helperText={newPasswordError ?? t("activation.passwordHint")}
                required
                fullWidth
                inputProps={{ maxLength: 72 }}
                onChange={() => updatePasswordValidity("newPassword")}
                disabled={!token || activationMutation.isPending}
              />
              <TextField
                label={t("activation.confirmPassword")}
                type="password"
                inputRef={confirmPasswordInput}
                autoComplete="new-password"
                error={Boolean(confirmationError)}
                required
                fullWidth
                helperText={confirmationError ?? t("activation.confirmPasswordHint")}
                onChange={() => updatePasswordValidity("confirmPassword")}
                disabled={!token || activationMutation.isPending}
              />
              {errorMessage && !newPasswordError && !confirmationError ? (
                <Alert severity="error">{t(errorMessage)}</Alert>
              ) : null}
              <Button
                variant="contained"
                type="submit"
                disabled={!canActivate}
              >
                {activationMutation.isPending
                  ? (resetPassword ? "Resetting password..." : t("activation.activating"))
                  : (resetPassword ? "Reset password" : t("activation.activate"))}
              </Button>
              {token && !canActivate && !activationMutation.isPending ? (
                <Typography variant="body2" color="text.secondary">
                  {t("Complete all required fields and make sure the passwords match.")}
                </Typography>
              ) : null}
            </>
          ) : null}
        </Stack>
      </Paper>
    </Container>
  );
}
