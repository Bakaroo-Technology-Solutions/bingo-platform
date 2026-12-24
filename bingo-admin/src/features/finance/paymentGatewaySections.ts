export const paymentGatewaySections = [
  { value: "overview", to: "/payment-gateways/overview", label: "Overview" },
  { value: "providers", to: "/payment-gateways/providers", label: "Payment Providers" },
  { value: "receiving-accounts", to: "/payment-gateways/receiving-accounts", label: "Receiving Accounts" },
  { value: "devices", to: "/payment-gateways/devices", label: "Gateway Devices" },
  { value: "payments", to: "/payment-gateways/payments", label: "Received Payments" },
  { value: "unmatched", to: "/payment-gateways/unmatched", label: "Unmatched Payments" },
  { value: "exceptions", to: "/payment-gateways/exceptions", label: "Verification Exceptions" },
  { value: "reconciliation", to: "/payment-gateways/reconciliation", label: "Reconciliation" },
  { value: "settings", to: "/payment-gateways/settings", label: "Settings" },
] as const;

export type GatewaySection = (typeof paymentGatewaySections)[number]["value"];
