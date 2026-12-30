import axios from 'axios';
import { preferExactMoneyFields } from './exactMoney';
import { clearSession, readSession, requestPermissionRefresh } from './session';
import { parseApiError } from './types';

function getApiBaseUrl(): string {
  const baseUrl = import.meta.env.VITE_API_BASE_URL as string | undefined;
  return baseUrl?.replace(/\/$/, '') ?? '';
}

export const apiBaseUrl = getApiBaseUrl();
const requestBaseUrl = import.meta.env.DEV ? '' : apiBaseUrl;

export function isTestApiBaseUrl(baseUrl: string): boolean {
  try {
    return new URL(baseUrl).hostname.toLowerCase() === 'api.test.bingo.bakaroo.com';
  } catch {
    return false;
  }
}

export const http = axios.create({
  baseURL: requestBaseUrl,
  timeout: 30000,
});

export const publicHttp = axios.create({
  baseURL: requestBaseUrl,
  timeout: 30000,
});

http.interceptors.request.use((config) => {
  const session = readSession();
  if (session?.accessToken) {
    config.headers = config.headers ?? {};
    config.headers.Authorization = `Bearer ${session.accessToken}`;
  }
  return config;
});

http.interceptors.response.use(
  (response) => {
    response.data = preferExactMoneyFields(response.data);
    return response;
  },
  (error) => {
    const requestUrl = String(error?.config?.url ?? "");
    const isPasswordVerificationFailure = requestUrl.endsWith('/api/v1/admin/me/password');
    const isLoginRequest = /(?:^|\/)admin\/login\/?$/.test(requestUrl);
    const sentAuthorization = error?.config?.headers?.Authorization;
    const session = readSession();
    const isCurrentSessionRequest =
      typeof sentAuthorization === "string" &&
      session?.accessToken != null &&
      sentAuthorization === `Bearer ${session.accessToken}`;
    if (
      error?.response?.status === 401 &&
      !isPasswordVerificationFailure &&
      !isLoginRequest &&
      isCurrentSessionRequest
    ) {
      clearSession({ expired: true });
    } else if (
      error?.response?.status === 403 &&
      isCurrentSessionRequest &&
      !requestUrl.endsWith('/api/v1/auth/me')
    ) {
      requestPermissionRefresh();
    }
    return Promise.reject(parseApiError(error));
  },
);

publicHttp.interceptors.response.use(
  (response) => {
    response.data = preferExactMoneyFields(response.data);
    return response;
  },
  (error) => Promise.reject(parseApiError(error)),
);
