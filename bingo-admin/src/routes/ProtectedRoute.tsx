import { useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { Navigate, Outlet, useLocation, useNavigate } from "react-router-dom";
import { logoutAdminSession, refreshAdminUserProfile } from "../api/admin";
import {
  clearSession,
  hasPermission,
  readSession,
  subscribeToPermissionRefresh,
  useSession,
  writeSession,
} from "../api/session";
import { StatusState } from "../components/StatusState";
import { getUserFacingErrorMessage, parseApiError } from "../api/types";

interface ProtectedRouteProps {
  requiredPermission?: string;
  requiredPermissions?: readonly string[];
  refreshSession?: boolean;
}

export function ProtectedRoute({
  requiredPermission,
  requiredPermissions,
  refreshSession = false,
}: ProtectedRouteProps) {
  const { t } = useTranslation();
  const session = useSession();
  const location = useLocation();
  const navigate = useNavigate();
  const [verifiedToken, setVerifiedToken] = useState<string | null>(null);
  const [refreshError, setRefreshError] = useState<string | null>(null);
  const [refreshAttempt, setRefreshAttempt] = useState(0);
  const signOut = () => {
    const token = session?.accessToken;
    clearSession();
    if (token) {
      void logoutAdminSession(token).catch((error: unknown) => {
        console.warn("Admin session could not be invalidated on the server.", error instanceof Error ? error.name : "Unknown error");
      });
    }
    navigate("/login", { replace: true });
  };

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
        if (parsed.status === 401 || parsed.status === 403) {
          clearSession({ expired: true });
          return;
        }
        setRefreshError(getUserFacingErrorMessage(parsed) ?? "Something went wrong. Please try again.");
        setVerifiedToken(session.accessToken);
      });
    return () => { active = false; };
  }, [refreshAttempt, refreshSession, session?.accessToken]);

  useEffect(() => subscribeToPermissionRefresh(() => {
    setRefreshAttempt((attempt) => attempt + 1);
  }), []);

  useEffect(() => {
    if (!refreshSession || !session?.accessToken) return;
    const refreshWhenVisible = () => {
      if (document.visibilityState === "visible") {
        setRefreshAttempt((attempt) => attempt + 1);
      }
    };
    document.addEventListener("visibilitychange", refreshWhenVisible);
    return () => document.removeEventListener("visibilitychange", refreshWhenVisible);
  }, [refreshSession, session?.accessToken]);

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
        actionLabel={t("Sign out")}
        onAction={signOut}
      />
    );
  }

  const allowedByPermission = requiredPermission
    ? hasPermission(session.user, requiredPermission)
    : requiredPermissions?.some((permission) => hasPermission(session.user, permission)) ?? true;
  if (!allowedByPermission) {
    return (
      <StatusState
        title={t("Access denied")}
        message={t("Your account does not have the permission required for this page.")}
        actionLabel={t("Sign out")}
        onAction={signOut}
      />
    );
  }

  if (session.user.mustChangePassword && location.pathname !== "/change-password") {
    return <Navigate to="/change-password" replace />;
  }

  return <Outlet />;
}
