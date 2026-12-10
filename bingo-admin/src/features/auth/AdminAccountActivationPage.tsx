import { Alert, Button, Container, Paper, Stack, TextField, Typography } from "@mui/material";
import { useMutation } from "@tanstack/react-query";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import {
  activateAdminAccount,
  resetAdminAccountPassword,
  validateAdminPasswordResetToken,
} from "../../api/admin";
import { getFieldError, parseApiError } from "../../api/types";
import i18n from "../../i18n";

type ResetTokenStatus = "checking" | "valid" | "invalid" | "error";

export function AdminAccountActivationPage({ resetPassword = false }: { resetPassword?: boolean }) {
  // Unauthenticated account activation always renders in English.
  const t = i18n.getFixedT("en");
  const navigate = useNavigate();
  const location = useLocation();
  const [token, setToken] = useState(() => new URLSearchParams(window.location.hash.slice(1)).get("token") ?? "");
  const [resetTokenStatus, setResetTokenStatus] = useState<ResetTokenStatus>(() =>
    resetPassword ? (token ? "checking" : "invalid") : "valid",
  );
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
  const [successMessage, setSuccessMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const activationMutation = useMutation({
    mutationFn: () => (resetPassword ? resetAdminAccountPassword : activateAdminAccount)({
      token,
      newPassword: newPasswordInput.current?.value ?? "",
    }),
    onSuccess: () => {
      setErrorMessage(null);
      if (newPasswordInput.current) newPasswordInput.current.value = "";
      if (confirmPasswordInput.current) confirmPasswordInput.current.value = "";
      if (resetPassword) {
        setSuccessMessage("Password reset. You can now sign in with your new password.");
        navigate("/reset-password", { replace: true });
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
        if (resetPassword) {
          setResetTokenStatus("invalid");
          setErrorMessage(null);
        } else {
          setErrorMessage("activation.invalidCredentials");
        }
      } else {
        setErrorMessage("activation.unexpected");
      }
      setNewPasswordChangedAfterFailure(false);
      setConfirmPasswordChangedAfterFailure(false);
      setSuccessMessage(null);
    },
  });

  useEffect(() => {
    if (!resetPassword || !token) return;
    let active = true;
    void validateAdminPasswordResetToken(token)
      .then(() => {
        if (active) setResetTokenStatus("valid");
      })
      .catch(error => {
        if (!active) return;
        const status = parseApiError(error).status;
        setResetTokenStatus(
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
      setResetTokenStatus(resetPassword ? (nextToken ? "checking" : "invalid") : "valid");
      setValidationAttempt(attempt => attempt + 1);
      setSuccessMessage(null);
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
    Boolean(token) && (!resetPassword || resetTokenStatus === "valid") &&
    newPasswordValid && passwordsMatch &&
    !activationMutation.isPending && !successMessage;
  const retryResetTokenValidation = () => {
    setResetTokenStatus("checking");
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
          {resetPassword && resetTokenStatus === "checking" ? (
            <Alert severity="info">{t("auth.checkingResetLink")}</Alert>
          ) : null}
          {resetPassword && resetTokenStatus === "invalid" ? (
            <Alert severity="error">{t("auth.resetPasswordInvalidLink")}</Alert>
          ) : null}
          {resetPassword && resetTokenStatus === "error" ? (
            <Alert severity="error">
              {t("auth.resetPasswordVerifyError")}
              <Button type="button" size="small" onClick={retryResetTokenValidation}>{t("Retry")}</Button>
            </Alert>
          ) : null}
          {!resetPassword && !token && !successMessage ? (
            <Alert severity="error">{t("activation.invalidLink")}</Alert>
          ) : null}
          {(!resetPassword || resetTokenStatus === "valid") ? (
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
                disabled={!token || activationMutation.isPending || Boolean(successMessage)}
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
                disabled={!token || activationMutation.isPending || Boolean(successMessage)}
              />
              {errorMessage && !newPasswordError && !confirmationError ? (
                <Alert severity="error">{t(errorMessage)}</Alert>
              ) : null}
              {successMessage ? <Alert severity="success">{t(successMessage)}</Alert> : null}
              {successMessage ? (
                <Button type="button" variant="contained" onClick={() => navigate("/login")}>
                  {t("activation.signIn")}
                </Button>
              ) : (
                <Button
                  variant="contained"
                  type="submit"
                  disabled={!canActivate}
                >
                  {activationMutation.isPending
                    ? (resetPassword ? "Resetting password..." : t("activation.activating"))
                    : (resetPassword ? "Reset password" : t("activation.activate"))}
                </Button>
              )}
              {!successMessage && token && !canActivate && !activationMutation.isPending ? (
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
