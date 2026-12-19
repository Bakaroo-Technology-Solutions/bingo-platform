import { http } from "./http";

export type NotificationPage<T> = { content: T[]; page: number; size: number; totalElements: number; totalPages: number };
export type NotificationOverview = {
  totals: Record<string, number>;
  byCategory: Array<{ name: string; value: number }>;
  byChannel: Array<{ name: string; value: number }>;
  globalDeliveryEnabled: boolean;
  health: { scheduler: string; pushProvider: string };
  deliverySemantics: { providerAccepted: string; readStatus: string };
};
export type NotificationHistoryRow = {
  notificationId: number; playerId: number; playerName: string; eventType: string | null; category: string;
  priority: string; channel: string | null; deliveryStatus: string | null; readAt: string | null;
  attempts: number | null; lastError: string | null; lastAttempt: string | null; createdAt: string;
};

export async function notificationOverview() {
  return (await http.get<NotificationOverview>("/api/v1/admin/notifications/overview")).data;
}
export async function notificationHistory(params: Record<string, unknown>) {
  return (await http.get<NotificationPage<NotificationHistoryRow>>("/api/v1/admin/notifications/history", { params })).data;
}
export async function notificationDetail(notificationId: number, playerId: number) {
  return (await http.get<Record<string, unknown>>(`/api/v1/admin/notifications/history/${notificationId}`, { params: { playerId } })).data;
}
export async function notificationTemplates(eventType?: string) {
  return (await http.get<Record<string, unknown>[]>("/api/v1/admin/notifications/templates", { params: eventType ? { eventType } : {} })).data;
}
export async function setNotificationTemplateActive(id: number, active: boolean) {
  return (await http.put(`/api/v1/admin/notifications/templates/${id}/active`, { active })).data;
}
export async function createNotificationTemplateVersion(eventType: string, locale: string, template: Record<string, unknown>) {
  return (await http.post(`/api/v1/admin/notifications/templates/${encodeURIComponent(eventType)}/${locale}`, template)).data;
}
export async function notificationRules() {
  return (await http.get<Record<string, unknown>[]>("/api/v1/admin/notifications/rules")).data;
}
export async function updateNotificationRule(category: string, channel: string, enabled: boolean) {
  return (await http.put(`/api/v1/admin/notifications/rules/${category}/${channel}`, { enabled })).data;
}
export async function notificationEventDefaults() {
  return (await http.get<Record<string, unknown>[]>("/api/v1/admin/notifications/event-defaults")).data;
}
export async function updateNotificationEventDefault(eventType: string, channel: string, enabled: boolean) {
  return (await http.put(`/api/v1/admin/notifications/event-defaults/${encodeURIComponent(eventType)}/${channel}`, { enabled })).data;
}
export async function failedNotificationDeliveries(params: Record<string, unknown>) {
  return (await http.get<NotificationPage<Record<string, unknown>>>("/api/v1/admin/notifications/failed-deliveries", { params })).data;
}
export async function retryNotificationDelivery(id: number, reason: string) {
  return (await http.post(`/api/v1/admin/notifications/deliveries/${id}/retry`, { reason })).data;
}
