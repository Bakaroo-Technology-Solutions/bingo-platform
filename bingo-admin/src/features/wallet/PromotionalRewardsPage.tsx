import { Box, Stack, Tab, Tabs } from "@mui/material";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate } from "react-router-dom";
import { hasPermission, useSession } from "../../api/session";
import { SignupRewardGrantsPage } from "./SignupRewardGrantsPage";
import { WalletPoliciesPage } from "./WalletPoliciesPage";

const campaignsPath = "/wallet/promotional-reward";
const grantsPath = "/wallet/promotional-reward/grants";

export function PromotionalRewardsPage() {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const session = useSession();
  const canManageCampaigns = hasPermission(
    session?.user,
    "REWARD_CAMPAIGN_MANAGE",
  );
  const canViewGrants = hasPermission(session?.user, "REWARD_GRANT_VIEW");
  const selectedTab =
    location.pathname === grantsPath && canViewGrants
      ? "grants"
      : canManageCampaigns
        ? "campaigns"
        : "grants";

  return (
    <Stack spacing={2} sx={{ minWidth: 0 }}>
      {canManageCampaigns && canViewGrants ? (
        <Tabs
          value={selectedTab}
          onChange={(_, value: string) =>
            navigate(value === "grants" ? grantsPath : campaignsPath)
          }
          aria-label={t("Promotional rewards sections")}
        >
          <Tab
            id="promotional-rewards-tab-campaigns"
            aria-controls="promotional-rewards-panel"
            value="campaigns"
            label={t("Campaigns")}
          />
          <Tab
            id="promotional-rewards-tab-grants"
            aria-controls="promotional-rewards-panel"
            value="grants"
            label={t("Grant history")}
          />
        </Tabs>
      ) : null}
      {selectedTab === "grants" && canViewGrants ? (
        <Box
          role={canManageCampaigns ? "tabpanel" : undefined}
          id={canManageCampaigns ? "promotional-rewards-panel" : undefined}
          aria-labelledby={
            canManageCampaigns
              ? "promotional-rewards-tab-grants"
              : undefined
          }
        >
          <SignupRewardGrantsPage />
        </Box>
      ) : canManageCampaigns ? (
        <Box
          role={canViewGrants ? "tabpanel" : undefined}
          id={canViewGrants ? "promotional-rewards-panel" : undefined}
          aria-labelledby={
            canViewGrants
              ? "promotional-rewards-tab-campaigns"
              : undefined
          }
        >
          <WalletPoliciesPage />
        </Box>
      ) : null}
    </Stack>
  );
}
