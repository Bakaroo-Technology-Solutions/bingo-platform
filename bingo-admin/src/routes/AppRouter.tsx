import { useTranslation } from "react-i18next";
import { lazy, Suspense, useEffect } from "react";
import { Box, CircularProgress } from "@mui/material";
import { Navigate, Route, Routes, useLocation, useParams } from "react-router-dom";
import { ProtectedRoute } from "./ProtectedRoute";
import { useSession } from "../api/session";
import { getVisibleNavigationGroups } from "../components/adminNavigation";

const AppShell = lazy(() => import("../components/AppShell").then((module) => ({ default: module.AppShell })));
const LoginPage = lazy(() => import("../features/auth/LoginPage").then((module) => ({ default: module.LoginPage })));
const AdminAccountActivationPage = lazy(() =>
  import("../features/auth/AdminAccountActivationPage").then((module) => ({
    default: module.AdminAccountActivationPage,
  })),
);
const DashboardPage = lazy(() =>
  import("../features/dashboard/DashboardPage").then((module) => ({ default: module.DashboardPage })),
);
const ScheduledProcessesPage = lazy(() =>
  import("../features/operations/ScheduledProcessesPage").then((module) => ({
    default: module.ScheduledProcessesPage,
  })),
);
const AdminUsersPage = lazy(() =>
  import("../features/adminUsers/AdminUsersPage").then((module) => ({ default: module.AdminUsersPage })),
);
const AdminUserReviewPage = lazy(() =>
  import("../features/adminUsers/AdminUserReviewPage").then((module) => ({
    default: module.AdminUserReviewPage,
  })),
);
const StaffRolesPage = lazy(() =>
  import("../features/adminUsers/StaffRolesPage").then((module) => ({ default: module.StaffRolesPage })),
);
const StaffRoleAccessRequestsPage = lazy(() =>
  import("../features/adminUsers/StaffRolesPage").then((module) => ({
    default: module.StaffRoleAccessRequestsPage,
  })),
);
const StaffRoleAccessRequestDetailsPage = lazy(() =>
  import("../features/adminUsers/StaffRolesPage").then((module) => ({
    default: module.StaffRoleAccessRequestDetailsPage,
  })),
);

function AdminUserEditRedirect() {
  const { userId } = useParams();
  return <Navigate to={`/admin-users/${userId}`} replace />;
}
const RoomsPage = lazy(() => import("../features/rooms/RoomsPage").then((module) => ({ default: module.RoomsPage })));
const SessionsPage = lazy(() =>
  import("../features/sessions/SessionsPage").then((module) => ({ default: module.SessionsPage })),
);
const SessionCreatePage = lazy(() =>
  import("../features/sessions/SessionCreatePage").then((module) => ({ default: module.SessionCreatePage })),
);
const SessionEditPage = lazy(() =>
  import("../features/sessions/SessionEditPage").then((module) => ({ default: module.SessionEditPage })),
);
const SessionDetailPage = lazy(() =>
  import("../features/sessions/SessionDetailPage").then((module) => ({ default: module.SessionDetailPage })),
);
const SessionTicketsPage = lazy(() =>
  import("../features/sessions/SessionTicketsPage").then((module) => ({ default: module.SessionTicketsPage })),
);
const PlayersPage = lazy(() =>
  import("../features/players/PlayersPage").then((module) => ({ default: module.PlayersPage })),
);
const PlayerVerificationPage = lazy(() =>
  import("../features/verification/PlayerVerificationPage").then((module) => ({
    default: module.PlayerVerificationPage,
  })),
);
const PlayerDetailPage = lazy(() =>
  import("../features/players/PlayerDetailPage").then((module) => ({ default: module.PlayerDetailPage })),
);
const ReportsPage = lazy(() =>
  import("../features/reports/ReportsPage").then((module) => ({ default: module.ReportsPage })),
);
const ClaimsPage = lazy(() =>
  import("../features/claims/ClaimsPage").then((module) => ({ default: module.ClaimsPage })),
);
const WinClaimReviewPage = lazy(() =>
  import("../features/claims/WinClaimReviewPage").then((module) => ({ default: module.WinClaimReviewPage })),
);
const DepositsPage = lazy(() =>
  import("../features/deposits/DepositsPage").then((module) => ({ default: module.DepositsPage })),
);
const DepositDetailPage = lazy(() =>
  import("../features/deposits/DepositDetailPage").then((module) => ({ default: module.DepositDetailPage })),
);
const AuditLogsPage = lazy(() =>
  import("../features/audit/AuditLogsPage").then((module) => ({ default: module.AuditLogsPage })),
);
const SupportTicketsPage = lazy(() =>
  import("../features/support/SupportTicketsPage").then((module) => ({ default: module.SupportTicketsPage })),
);
const SupportTicketDetailPage = lazy(() =>
  import("../features/support/SupportTicketDetailPage").then((module) => ({ default: module.SupportTicketDetailPage })),
);
const ProfilePage = lazy(() =>
  import("../features/profile/ProfilePage").then((module) => ({ default: module.ProfilePage })),
);
const ChangePasswordPage = lazy(() =>
  import("../features/profile/ChangePasswordPage").then((module) => ({ default: module.ChangePasswordPage })),
);
const WalletPoliciesPage = lazy(() =>
  import("../features/wallet/WalletPoliciesPage").then((module) => ({ default: module.WalletPoliciesPage })),
);
const PromotionalRewardsPage = lazy(() =>
  import("../features/wallet/PromotionalRewardsPage").then((module) => ({
    default: module.PromotionalRewardsPage,
  })),
);
const WalletDepositPolicyPage = lazy(() =>
  import("../features/wallet/WalletDepositPolicyPage").then((module) => ({ default: module.WalletDepositPolicyPage })),
);
const ScheduledSessionStartPolicyPage = lazy(() =>
  import("../features/game/ScheduledSessionStartPolicyPage").then((module) => ({
    default: module.ScheduledSessionStartPolicyPage,
  })),
);
const PrizeCreditControlPage = lazy(() =>
  import("../features/finance/PrizeCreditControlPage").then((module) => ({
    default: module.PrizeCreditControlPage,
  })),
);
const PrivateGamePolicyPage = lazy(() =>
  import("../features/game/PrivateGamePolicyPage").then((module) => ({
    default: module.PrivateGamePolicyPage,
  })),
);
const GameDrawSettingsPage = lazy(() =>
  import("../features/game/GameDrawSettingsPage").then((module) => ({
    default: module.GameDrawSettingsPage,
  })),
);
const WalletTransferManagementPage = lazy(() =>
  import("../features/wallet/WalletTransferManagementPage").then((module) => ({
    default: module.WalletTransferManagementPage,
  })),
);
const WalletTransferDetailPage = lazy(() =>
  import("../features/wallet/WalletTransferDetailPage").then((module) => ({ default: module.WalletTransferDetailPage })),
);
const WalletWithdrawalDetailPage = lazy(() =>
  import("../features/wallet/WalletWithdrawalDetailPage").then((module) => ({ default: module.WalletWithdrawalDetailPage })),
);
const WalletWithdrawalManagementPage = lazy(() =>
  import("../features/wallet/WalletWithdrawalManagementPage").then((module) => ({
    default: module.WalletWithdrawalManagementPage,
  })),
);
const FinancialLedgerPage = lazy(() =>
  import("../features/finance/FinancialLedgerPage").then((module) => ({ default: module.FinancialLedgerPage })),
);
const PaymentGatewayManagementPage = lazy(() =>
  import("../features/finance/PaymentGatewayManagementPage").then((module) => ({
    default: module.PaymentGatewayManagementPage,
  })),
);
const GatewayDeviceRegistrationPage = lazy(() =>
  import("../features/finance/GatewayDeviceRegistrationPage").then((module) => ({
    default: module.GatewayDeviceRegistrationPage,
  })),
);
const GatewayDeviceDetailsPage = lazy(() =>
  import("../features/finance/GatewayDeviceDetailsPage").then((module) => ({
    default: module.GatewayDeviceDetailsPage,
  })),
);
const PaymentGatewayProvidersPage = lazy(() =>
  import("../features/finance/PaymentGatewayProvidersPage").then((module) => ({
    default: module.PaymentGatewayProvidersPage,
  })),
);
const ReceivingAccountsPage = lazy(() =>
  import("../features/finance/ReceivingAccountsPage").then((module) => ({
    default: module.ReceivingAccountsPage,
  })),
);
const ReceivingAccountCreatePage = lazy(() =>
  import("../features/finance/ReceivingAccountsPage").then((module) => ({
    default: module.ReceivingAccountCreatePage,
  })),
);
const ReceivingAccountDetailsPage = lazy(() =>
  import("../features/finance/ReceivingAccountsPage").then((module) => ({
    default: module.ReceivingAccountDetailsPage,
  })),
);

const CommunityPage = lazy(() => import("../features/community/CommunityPage").then(module => ({ default: module.CommunityPage })));
const PlayerAppPage = lazy(() => import("../features/playerApp/PlayerAppPage").then(module => ({ default: module.PlayerAppPage })));
const NotificationsPage = lazy(() => import("../features/notifications/NotificationsPage").then(module => ({ default: module.NotificationsPage })));
const NotificationBroadcastsPage = lazy(() => import("../features/notifications/NotificationBroadcastsPage").then(module => ({ default: module.NotificationBroadcastsPage })));

export function AppRouter() {
  const { t } = useTranslation();
  const location = useLocation();
  useEffect(() => {
    const title = location.pathname === "/login"
      ? "auth.signInTitle"
      : location.pathname === "/reset-password" ? "auth.resetPasswordTitle"
        : location.pathname === "/activate-account" ? "auth.activateAccountTitle" : null;
    if (title) document.title = `${t(title)} | ${t("brand")}`;
  }, [location.pathname, t]);
  return (
    <Suspense
      fallback={
        <Box sx={{ display: "flex", justifyContent: "center", p: 4 }}>
          <CircularProgress aria-label={t("Loading page")} />
        </Box>
      }
    >
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/activate-account" element={<AdminAccountActivationPage />} />
        <Route path="/reset-password" element={<AdminAccountActivationPage resetPassword />} />
        <Route element={<ProtectedRoute refreshSession />}>
          <Route element={<AppShell />}>
            <Route index element={<RoleHomeRedirect />} />
            <Route path="profile" element={<ProfilePage />} />
            <Route path="change-password" element={<ChangePasswordPage />} />
            <Route element={<ProtectedRoute requiredPermission="GAME_TICKET_VIEW" />}>
              <Route path="session-tickets" element={<SessionTicketsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="DASHBOARD_VIEW" />}>
              <Route path="dashboard" element={<DashboardPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="PLAYER_VIEW" />}>
              <Route path="players" element={<PlayersPage />} />
              <Route path="players/:playerId" element={<PlayerDetailPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="PLAYER_VERIFY" />}>
              <Route path="player-verifications" element={<PlayerVerificationPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="PLAYER_COMMUNITY_MODERATE" />}>
              <Route path="community" element={<CommunityPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="ADMIN_AUDIT_VIEW" />}>
              <Route path="audit-logs" element={<AuditLogsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="ADMIN_SCHEDULER_MANAGE" />}>
              <Route path="scheduled-processes" element={<ScheduledProcessesPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="SUPPORT_TICKET_VIEW" />}>
              <Route path="support/tickets" element={<SupportTicketsPage />} />
              <Route path="support/tickets/:ticketId" element={<SupportTicketDetailPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="ADMIN_PLAYER_APP_MANAGE" />}>
              <Route path="player-app" element={<PlayerAppPage />} />
              <Route path="player-app/:tab" element={<PlayerAppPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="ADMIN_APK_MANAGE" />}>
              <Route path="player-app/apk" element={<PlayerAppPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_PROVIDER_VIEW" />}>
              <Route path="payment-gateways/providers" element={<PaymentGatewayProvidersPage />} />
              <Route path="payment-gateways/providers/:providerCode" element={<PaymentGatewayProvidersPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_RECEIVING_ACCOUNT_VIEW" />}>
              <Route path="payment-gateways/receiving-accounts" element={<ReceivingAccountsPage />} />
              <Route path="payment-gateways/receiving-accounts/:accountId" element={<ReceivingAccountDetailsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_RECEIVING_ACCOUNT_MANAGE" />}>
              <Route path="payment-gateways/receiving-accounts/new" element={<ReceivingAccountCreatePage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_DEVICE_VIEW" />}>
              <Route path="payment-gateways/devices/:deviceIdentifier" element={<GatewayDeviceDetailsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_DEVICE_ENROLL" />}>
              <Route path="payment-gateways/devices/new" element={<GatewayDeviceRegistrationPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_DEVICE_VIEW" />}>
              <Route path="payment-gateways/devices" element={<PaymentGatewayManagementPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_EXCEPTION_REVIEW" />}>
              <Route path="payment-gateways/exceptions" element={<PaymentGatewayManagementPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_RECONCILIATION_VIEW" />}>
              <Route path="payment-gateways/reconciliation" element={<PaymentGatewayManagementPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_PROVIDER_VIEW" />}>
              <Route path="payment-gateways/settings" element={<PaymentGatewayManagementPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_PAYMENT_VIEW" />}>
              <Route path="payment-gateways/overview" element={<PaymentGatewayManagementPage />} />
              <Route path="payment-gateways/payments" element={<PaymentGatewayManagementPage />} />
              <Route path="payment-gateways/unmatched" element={<PaymentGatewayManagementPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="NOTIFICATION_VIEW" />}>
              <Route path="notifications" element={<NotificationsPage />} />
              <Route path="notifications/history" element={<NotificationsPage />} />
              <Route path="notifications/failed" element={<NotificationsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="NOTIFICATION_TEMPLATE_MANAGE" />}>
              <Route path="notifications/templates" element={<NotificationsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="NOTIFICATION_RULE_MANAGE" />}>
              <Route path="notifications/rules" element={<NotificationsPage />} />
              <Route path="notifications/reminders" element={<NotificationsPage />} />
              <Route path="notifications/settings" element={<NotificationsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermissions={["NOTIFICATION_BROADCAST_MANAGE", "ADMIN_PLAYER_APP_MANAGE"]} />}>
              <Route path="notifications/broadcasts" element={<NotificationBroadcastsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_PAYMENT_VIEW" />}>
              <Route path="payment-gateways/*" element={<PaymentGatewayManagementPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="FINANCE_TRANSFER_VIEW" />}>
              <Route path="wallet/transfers" element={<WalletTransferManagementPage />} />
              <Route path="wallet/transfers/:transferId" element={<WalletTransferDetailPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="FINANCE_TRANSFER_POLICY_MANAGE" />}>
              <Route path="wallet/transfer-policy" element={<WalletTransferManagementPage />} />
              <Route path="wallet/transfer-policy/new" element={<WalletPoliciesPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="REPORT_VIEW" />}>
              <Route path="reports" element={<ReportsPage />} />
              <Route path="reports/history" element={<ReportsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="REPORT_SCHEDULE_MANAGE" />}>
              <Route path="reports/saved" element={<ReportsPage />} />
              <Route path="reports/scheduled" element={<ReportsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GAME_CLAIM_REVIEW" />}>
              <Route path="claims/:claimId" element={<WinClaimReviewPage />} />
              <Route path="claims" element={<ClaimsPage />} />
              <Route path="prize-entitlements" element={<Navigate to="/claims" replace />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="ADMIN_ROLE_VIEW" />}>
              <Route path="staff-roles" element={<StaffRolesPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="ADMIN_ROLE_ASSIGN" />}>
              <Route
                path="staff-role-access-requests/:requestId"
                element={<StaffRoleAccessRequestDetailsPage />}
              />
              <Route path="staff-role-access-requests" element={<StaffRoleAccessRequestsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="FINANCE_DEPOSIT_VIEW" />}>
              <Route path="deposits/:depositId" element={<DepositDetailPage />} />
              <Route path="deposits" element={<DepositsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="FINANCE_WITHDRAWAL_VIEW" />}>
              <Route path="wallet/withdrawals/:withdrawalId" element={<WalletWithdrawalDetailPage />} />
              <Route path="wallet/withdrawals" element={<WalletWithdrawalManagementPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="FINANCE_WITHDRAWAL_POLICY_MANAGE" />}>
              <Route path="wallet/withdrawal-policy" element={<WalletWithdrawalManagementPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="FINANCE_LEDGER_VIEW" />}>
              <Route path="finance/ledger" element={<FinancialLedgerPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="FINANCE_DEPOSIT_POLICY_MANAGE" />}>
              <Route path="wallet/deposit-policy" element={<WalletDepositPolicyPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="FINANCE_PRIZE_CREDIT_CONTROL" />}>
              <Route path="finance/prize-credit-control" element={<PrizeCreditControlPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GAME_ROOM_MANAGE" />}>
              <Route path="rooms" element={<RoomsPage />} />
              <Route path="rooms/new" element={<RoomsPage />} />
              <Route path="rooms/:roomId/edit" element={<RoomsPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GAME_SESSION_VIEW" />}>
              <Route path="sessions" element={<SessionsPage />} />
              <Route path="sessions/:sessionId" element={<SessionDetailPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GAME_SESSION_CREATE" />}>
              <Route path="sessions/new" element={<SessionCreatePage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GAME_SESSION_UPDATE" />}>
              <Route path="sessions/:sessionId/edit" element={<SessionEditPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GAME_POLICY_MANAGE" />}>
              <Route path="game-policy/scheduled-start" element={<ScheduledSessionStartPolicyPage />} />
              <Route path="game-policy/private-games" element={<PrivateGamePolicyPage />} />
              <Route path="game-policy/draw" element={<GameDrawSettingsPage />} />
            </Route>
            <Route element={<ProtectedRoute />}>
              <Route path="management" element={<Navigate to="/dashboard" replace />} />
              <Route path="wallet" element={<WalletHomeRedirect />} />
              <Route element={<ProtectedRoute requiredPermission="REWARD_GRANT_VIEW" />}>
                <Route path="wallet/promotional-reward/grants" element={<PromotionalRewardsPage />} />
                <Route path="wallet/promotional-reward-grants" element={<Navigate to="/wallet/promotional-reward/grants" replace />} />
                <Route path="wallet/signup-reward-grants" element={<Navigate to="/wallet/promotional-reward/grants" replace />} />
              </Route>
            </Route>
            <Route element={<ProtectedRoute requiredPermission="REWARD_CAMPAIGN_MANAGE" />}>
              <Route path="wallet/promotional-reward" element={<PromotionalRewardsPage />} />
              <Route path="wallet/promotional-reward/new" element={<WalletPoliciesPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="ADMIN_USER_VIEW" />}>
              <Route path="admin-users" element={<AdminUsersPage />} />
              <Route path="admin-users/:userId" element={<AdminUserReviewPage />} />
              <Route path="admin-users/:userId/edit" element={<AdminUserEditRedirect />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="ADMIN_USER_CREATE" />}>
              <Route path="admin-users/new" element={<AdminUsersPage />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="REWARD_CAMPAIGN_MANAGE" />}>
              <Route path="wallet/signup-reward" element={<Navigate to="/wallet/promotional-reward" replace />} />
              <Route path="wallet/signup-reward/new" element={<Navigate to="/wallet/promotional-reward/new" replace />} />
            </Route>
            <Route element={<ProtectedRoute requiredPermission="GATEWAY_RECEIVING_ACCOUNT_VIEW" />}>
              <Route path="player-app/telebirr" element={<Navigate to="/payment-gateways/receiving-accounts" replace />} />
              <Route path="wallet/telebirr-numbers" element={<Navigate to="/payment-gateways/receiving-accounts" replace />} />
            </Route>
          </Route>
        </Route>
        <Route path="*" element={<RoleHomeRedirect />} />
      </Routes>
    </Suspense>
  );
}

function RoleHomeRedirect() {
  const session = useSession();
  const firstItem = getVisibleNavigationGroups(
    session?.user.effectivePermissions ?? [],
  ).flatMap((group) => group.items)[0];
  return <Navigate to={firstItem?.to ?? "/dashboard"} replace />;
}

function WalletHomeRedirect() {
  const session = useSession();
  const walletItem = getVisibleNavigationGroups(session?.user.effectivePermissions ?? [])
    .flatMap((group) => group.items)
    .find((item) => item.to.startsWith("/wallet/"));
  return <Navigate to={walletItem?.to ?? "/dashboard"} replace />;
}
