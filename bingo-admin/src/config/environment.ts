import { apiBaseUrl, isTestApiBaseUrl } from "../api/http";

const testAdminHosts = new Set(["admin.test.bingo.bakaroo.com", "test.bingo.bakaroo.com"]);

export function isTestEnvironmentConfig(
  configuredApiUrl: string,
  appHostname: string,
  deploymentEnvironment?: string,
): boolean {
  return (
    deploymentEnvironment?.trim().toLowerCase() === "test" ||
    isTestApiBaseUrl(configuredApiUrl) ||
    testAdminHosts.has(appHostname.trim().toLowerCase())
  );
}

export const isTestEnvironment = isTestEnvironmentConfig(
  apiBaseUrl,
  typeof window === "undefined" ? "" : window.location.hostname,
  import.meta.env.VITE_DEPLOY_ENVIRONMENT,
);

export const testEnvironmentBannerHeight = 44;
