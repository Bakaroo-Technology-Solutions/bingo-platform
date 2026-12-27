import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  Typography,
} from "@mui/material";
import { useQuery } from "@tanstack/react-query";
import { Link as RouterLink, useParams } from "react-router-dom";
import { useTranslation } from "react-i18next";
import { paymentGatewayProvider, paymentGatewayProviders } from "../../api/admin";
import type { PaymentGatewayProviderCatalogEntry } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminPageHeader } from "../../components/AdminPageHeader";

function statusColor(status: string): "success" | "warning" | "error" | "default" {
  if (status === "READY") return "success";
  if (status === "SUSPENDED") return "error";
  if (status === "NOT_INTEGRATED") return "warning";
  return "default";
}

function ProviderStatus({ status }: { status: string }) {
  const { t } = useTranslation();
  return <Chip size="small" color={statusColor(status)} label={t(status)} />;
}

function ProviderCapabilities({ provider }: { provider: PaymentGatewayProviderCatalogEntry }) {
  const { t } = useTranslation();
  const capabilities = [
    [t("SMS parsing"), provider.smsParsingSupported],
    [t("Payment matching"), provider.paymentMatchingSupported],
    [t("Trusted verification"), provider.trustedVerificationSupported],
    [t("Automatic approval"), provider.automaticApprovalEligible],
    [t("Reconciliation"), provider.reconciliationSupported],
    [t("Player deposits"), provider.depositsAvailable],
    [t("Withdrawals"), provider.withdrawalsAvailable],
  ] as const;

  return (
    <Stack spacing={1}>
      {capabilities.map(([label, enabled]) => (
        <Stack key={label} direction="row" alignItems="center" justifyContent="space-between" gap={2}>
          <Typography>{label}</Typography>
          <Chip size="small" color={enabled ? "success" : "default"}
            label={enabled ? t("Available") : t("Unavailable")} />
        </Stack>
      ))}
    </Stack>
  );
}

function ProviderDetails({ provider }: { provider: PaymentGatewayProviderCatalogEntry }) {
  const { t } = useTranslation();
  const updatedAt = new Date(provider.updatedAt);
  const dateLabel = Number.isNaN(updatedAt.valueOf()) ? provider.updatedAt : updatedAt.toLocaleString();

  return (
    <Stack spacing={2}>
      <AdminPageHeader
        title={provider.displayName}
        description={provider.description}
        actions={<Button component={RouterLink} to="/payment-gateways/providers" variant="outlined">
          {t("Back to payment providers")}
        </Button>}
      />
      {provider.integrationStatus === "NOT_INTEGRATED" ? (
        <Alert severity="info">
          {t("This provider is registered for visibility only. It cannot be enabled or used for payment operations until a verified integration is implemented.")}
        </Alert>
      ) : null}
      <Box sx={{ display: "grid", gridTemplateColumns: { xs: "1fr", lg: "repeat(2, minmax(0, 1fr))" }, gap: 2 }}>
        <Card variant="outlined">
          <CardContent>
            <Stack spacing={2}>
              <Typography variant="h6">{t("Provider status")}</Typography>
              <Stack direction="row" spacing={1} flexWrap="wrap">
                <ProviderStatus status={provider.integrationStatus} />
                <Chip size="small" label={provider.administrativelyEnabled ? t("Enabled") : t("Disabled")} />
              </Stack>
              <Typography color="text.secondary">{t("Operational health")}: {t(provider.operationalHealth)}</Typography>
              <Typography color="text.secondary">{t("Verification availability")}: {t(provider.verificationAvailability)}</Typography>
              <Typography color="text.secondary">{t("Eligible receiving accounts")}: {provider.eligibleReceivingAccountCount}</Typography>
              <Typography color="text.secondary">{t("Registered gateway devices")}: {provider.registeredDeviceCount}</Typography>
              <Typography color="text.secondary">{t("Configuration version")}: {provider.configurationVersion}</Typography>
              <Typography color="text.secondary">{t("Last updated")}: {dateLabel}</Typography>
              {provider.updatedByUserId != null ? (
                <Typography color="text.secondary">{t("Updated by Admin #{{id}}", { id: provider.updatedByUserId })}</Typography>
              ) : null}
              {provider.providerCode === "TELEBIRR" ? (
                <Button component={RouterLink} to="/payment-gateways/settings" variant="text" sx={{ alignSelf: "flex-start" }}>
                  {t("Manage Telebirr gateway settings")}
                </Button>
              ) : null}
            </Stack>
          </CardContent>
        </Card>
        <Card variant="outlined">
          <CardContent>
            <Stack spacing={2}>
              <Typography variant="h6">{t("Capabilities")}</Typography>
              <ProviderCapabilities provider={provider} />
            </Stack>
          </CardContent>
        </Card>
        <Card variant="outlined">
          <CardContent>
            <Stack spacing={1.5}>
              <Typography variant="h6">{t("Supported currencies")}</Typography>
              {provider.supportedCurrencies.length
                ? <Stack direction="row" gap={1} flexWrap="wrap">
                    {provider.supportedCurrencies.map((currency) => <Chip key={currency} label={currency} size="small" />)}
                  </Stack>
                : <Typography color="text.secondary">{t("None configured")}</Typography>}
            </Stack>
          </CardContent>
        </Card>
        <Card variant="outlined">
          <CardContent>
            <Stack spacing={1.5}>
              <Typography variant="h6">{t("Supported integration methods")}</Typography>
              {provider.supportedIntegrationMethods.length
                ? <Stack direction="row" gap={1} flexWrap="wrap">
                    {provider.supportedIntegrationMethods.map((method) => <Chip key={method} label={t(method)} size="small" />)}
                  </Stack>
                : <Typography color="text.secondary">{t("None configured")}</Typography>}
            </Stack>
          </CardContent>
        </Card>
      </Box>
      <Alert severity="warning">
        {t("Payment evidence, including SMS parsing and matching, is not trusted verification and cannot authorize wallet credit.")}
      </Alert>
    </Stack>
  );
}

export function PaymentGatewayProvidersPage() {
  const { providerCode } = useParams();
  const { t } = useTranslation();
  const providers = useQuery({
    queryKey: ["payment-gateway-providers"],
    queryFn: paymentGatewayProviders,
    enabled: !providerCode,
  });
  const provider = useQuery({
    queryKey: ["payment-gateway-provider", providerCode],
    queryFn: () => paymentGatewayProvider(providerCode!),
    enabled: Boolean(providerCode),
  });

  if (providerCode) {
    if (provider.isPending) return <Stack direction="row" spacing={1} alignItems="center" role="status">
      <CircularProgress size={18} /><Typography>{t("Loading payment provider...")}</Typography>
    </Stack>;
    if (provider.isError) return <Stack spacing={2}>
      <AdminPageHeader title={t("Payment Provider Details")} />
      <Alert severity="error">{getUserFacingErrorMessage(provider.error) ?? t("Unable to load payment provider.")}</Alert>
      <Button component={RouterLink} to="/payment-gateways/providers" variant="outlined">
        {t("Back to payment providers")}
      </Button>
    </Stack>;
    return <ProviderDetails provider={provider.data} />;
  }

  return (
    <Stack spacing={2}>
      <AdminPageHeader
        title={t("Payment Providers")}
        description={t("Review integrated providers, availability, supported capabilities and configuration state.")}
        refresh={{ isFetching: providers.isFetching, onRefresh: () => providers.refetch(),
          error: providers.error, failed: providers.isError }}
      />
      {providers.isPending ? <Stack direction="row" spacing={1} alignItems="center" role="status">
        <CircularProgress size={18} /><Typography>{t("Loading payment providers...")}</Typography>
      </Stack> : null}
      {providers.isError ? <Alert severity="error">
        {getUserFacingErrorMessage(providers.error) ?? t("Unable to load payment providers.")}
      </Alert> : null}
      {providers.data ? (
        <Card variant="outlined">
          <Table aria-label={t("Payment providers")}>
            <TableHead>
              <TableRow>
                <TableCell>{t("Provider")}</TableCell>
                <TableCell>{t("Integration status")}</TableCell>
                <TableCell>{t("Enabled")}</TableCell>
                <TableCell>{t("Currencies")}</TableCell>
                <TableCell>{t("Capabilities")}</TableCell>
                <TableCell align="right">{t("Details")}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {providers.data.map((entry) => (
                <TableRow key={entry.providerCode}>
                  <TableCell>
                    <Stack>
                      <Typography fontWeight={600}>{entry.displayName}</Typography>
                      <Typography variant="body2" color="text.secondary">{entry.providerCode}</Typography>
                    </Stack>
                  </TableCell>
                  <TableCell><ProviderStatus status={entry.integrationStatus} /></TableCell>
                  <TableCell>{entry.administrativelyEnabled ? t("Enabled") : t("Disabled")}</TableCell>
                  <TableCell>{entry.supportedCurrencies.length ? entry.supportedCurrencies.join(", ") : t("None configured")}</TableCell>
                  <TableCell>
                    {entry.playerDepositSupported ? t("Player deposits") : t("No transaction capabilities")}
                  </TableCell>
                  <TableCell align="right">
                    <Button component={RouterLink} to={`/payment-gateways/providers/${encodeURIComponent(entry.providerCode)}`}>
                      {t("View details")}
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Card>
      ) : null}
    </Stack>
  );
}
