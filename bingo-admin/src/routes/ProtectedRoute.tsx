import { useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { Navigate, Outlet, useLocation } from "react-router-dom";
import { refreshAdminUserProfile } from "../api/admin";
import { clearSession, hasPermission, readSession, useSession, writeSession } from "../api/session";
import { StatusState } from "../components/StatusState";
import { getUserFacingErrorMessage, parseApiError } from "../api/types";

interface ProtectedRouteProps {
  requiredPermission?: string;
  refreshSession?: boolean;
}

export function ProtectedRoute({
  requiredPermission,
  refreshSession = false,
}: ProtectedRouteProps) {
  const { t } = useTranslation();
  const session = useSession();
  const location = useLocation();
  const [verifiedToken, setVerifiedToken] = useState<string | null>(null);
  const [refreshError, setRefreshError] = useState<string | null>(null);
  const [refreshAttempt, setRefreshAttempt] = useState(0);

  useEffect(() => {
    if (!refreshSession || !session?.accessToken) {
      setVerifiedToken(session?.accessToken ?? null);
      return;
    }
    let active = true;
    setVerifiedToken(null);
    setRefreshError(null);
    refreshAdminUserProfile()
      .then((user) => {
        if (!active) return;
        const latestSession = readSession();
        if (latestSession?.accessToken === session.accessToken) {
          writeSession({ ...latestSession, user });
        }
        setVerifiedToken(session.accessToken);
      })
      .catch((error: unknown) => {
        if (!active) return;
        const parsed = parseApiError(error);
        if (parsed.status === 401) {
          clearSession({ expired: true });
          return;
        }
        setRefreshError(getUserFacingErrorMessage(parsed) ?? "Something went wrong. Please try again.");
        setVerifiedToken(session.accessToken);
      });
    return () => { active = false; };
  }, [refreshAttempt, refreshSession, session?.accessToken]);

  if (!session) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }

  if (refreshSession && refreshError) {
    return (
      <StatusState
        title={t("Unable to verify access")}
        message={t(refreshError)}
        actionLabel={t("Retry")}
        onAction={() => setRefreshAttempt((attempt) => attempt + 1)}
      />
    );
  }

  if (refreshSession && verifiedToken !== session.accessToken) {
    return <StatusState title={t("Checking access")} loading message={t("Refreshing your account permissions")} />;
  }

  if (session.user.identityType !== "STAFF") {
    return (
      <StatusState
        title={t("Access denied")}
        message={t("This area is only available to authenticated staff accounts.")}
      />
    );
  }

  if (requiredPermission && !hasPermission(session.user, requiredPermission)) {
    return (
      <StatusState
        title={t("Access denied")}
        message={t("Your account does not have the permission required for this page.")}
      />
    );
  }

  if (session.user.mustChangePassword && location.pathname !== "/change-password") {
    return <Navigate to="/change-password" replace />;
  }

  return <Outlet />;
}
