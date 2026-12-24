import { Box, Stack, Tab, Tabs } from "@mui/material";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate } from "react-router-dom";
import { hasPermission, useSession } from "../../api/session";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { WalletTransfersPage } from "./WalletTransfersPage";
import { WalletPoliciesPage } from "./WalletPoliciesPage";

const transferHistoryPath = "/wallet/transfers";
const transferPolicyPath = "/wallet/transfer-policy";

export function WalletTransferManagementPage() {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const session = useSession();
  const canManagePolicy = hasPermission(session?.user, "FINANCE_TRANSFER_POLICY_MANAGE");
  const selectedTab =
    canManagePolicy && location.pathname === transferPolicyPath ? "policy" : "history";

  return (
    <Stack spacing={2} sx={{ minWidth: 0 }}>
      <AdminPageHeader
        title={t("nav.walletTransfers")}
        description={
          canManagePolicy
            ? t("Review player-to-player transfer history and manage transfer limits.")
            : undefined
        }
      />
      {canManagePolicy ? (
        <Tabs
          value={selectedTab}
          onChange={(_, value: string) =>
            navigate(value === "policy" ? transferPolicyPath : transferHistoryPath)
          }
          aria-label={t("nav.walletTransfers")}
        >
          <Tab
            id="wallet-transfers-tab-history"
            aria-controls="wallet-transfers-panel"
            value="history"
            label={t("Transfer history")}
          />
          <Tab
            id="wallet-transfers-tab-policy"
            aria-controls="wallet-transfers-panel"
            value="policy"
            label={t("Transfer policy")}
          />
        </Tabs>
      ) : null}
      <Box
        role={canManagePolicy ? "tabpanel" : undefined}
        id={canManagePolicy ? "wallet-transfers-panel" : undefined}
        aria-labelledby={canManagePolicy ? `wallet-transfers-tab-${selectedTab}` : undefined}
      >
        {selectedTab === "policy" ? (
          <WalletPoliciesPage showHeader={false} />
        ) : (
          <WalletTransfersPage />
        )}
      </Box>
    </Stack>
  );
}
