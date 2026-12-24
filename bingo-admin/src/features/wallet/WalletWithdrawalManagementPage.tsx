import { Tab, Tabs } from "@mui/material";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate } from "react-router-dom";
import { hasPermission, useSession } from "../../api/session";
import { WalletWithdrawalPolicyPage } from "./WalletWithdrawalPolicyPage";
import { WalletWithdrawalsPage } from "./WalletWithdrawalsPage";

const withdrawalRequestsPath = "/wallet/withdrawals";
const withdrawalPolicyPath = "/wallet/withdrawal-policy";

export function WalletWithdrawalManagementPage() {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const session = useSession();
  const canManagePolicy = hasPermission(session?.user, "FINANCE_WITHDRAWAL_POLICY_MANAGE");
  const selectedTab =
    canManagePolicy && location.pathname === withdrawalPolicyPath ? "policy" : "requests";
  const tabs = canManagePolicy ? (
    <Tabs
      value={selectedTab}
      onChange={(_, value: string) =>
        navigate(value === "policy" ? withdrawalPolicyPath : withdrawalRequestsPath)
      }
      aria-label={t("nav.withdrawals")}
    >
      <Tab
        id="wallet-withdrawals-tab-requests"
        value="requests"
        label={t("nav.withdrawals")}
      />
      <Tab
        id="wallet-withdrawals-tab-policy"
        value="policy"
        label={t("nav.withdrawalPolicy")}
      />
    </Tabs>
  ) : null;

  if (selectedTab === "policy") {
    return <WalletWithdrawalPolicyPage tabs={tabs} />;
  }
  return <WalletWithdrawalsPage tabs={tabs} />;
}
