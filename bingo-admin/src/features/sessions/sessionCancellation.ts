export interface SessionCancellationEligibility {
  state: string;
  drawCount: number;
  ticketCount: number;
}

export function sessionCancellationResult(session: SessionCancellationEligibility): {
  eligible: boolean;
  reason: "SESSION_ALREADY_DRAWN" | "SESSION_STATE_NOT_CANCELLABLE" | null;
} {
  if (session.drawCount > 0) return { eligible: false, reason: "SESSION_ALREADY_DRAWN" };
  if (!["DRAFT", "OPEN", "STARTED"].includes(session.state)) {
    return { eligible: false, reason: "SESSION_STATE_NOT_CANCELLABLE" };
  }
  return { eligible: true, reason: null };
}

export function canCancelSession(session: SessionCancellationEligibility): boolean {
  return sessionCancellationResult(session).eligible;
}
