import { Box, Stack, Tab, Tabs } from "@mui/material";
import { useTranslation } from "react-i18next";
import { useLocation, useNavigate } from "react-router-dom";
import { useSession } from "../../api/session";
import { SignupRewardGrantsPage } from "./SignupRewardGrantsPage";
import { WalletPoliciesPage } from "./WalletPoliciesPage";

const campaignsPath = "/wallet/promotional-reward";
const grantsPath = "/wallet/promotional-reward/grants";

export function PromotionalRewardsPage() {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const isAdmin = Boolean(useSession()?.user.roles.includes("ADMIN"));
  const selectedTab = location.pathname === grantsPath ? "grants" : "campaigns";

  return (
    <Stack spacing={2} sx={{ minWidth: 0 }}>
      {isAdmin ? (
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
      <Box
        role={isAdmin ? "tabpanel" : undefined}
        id={isAdmin ? "promotional-rewards-panel" : undefined}
        aria-labelledby={
          isAdmin
            ? `promotional-rewards-tab-${selectedTab}`
            : undefined
        }
      >
        {selectedTab === "grants" ? (
          <SignupRewardGrantsPage />
        ) : (
          <WalletPoliciesPage />
        )}
      </Box>
    </Stack>
  );
}
