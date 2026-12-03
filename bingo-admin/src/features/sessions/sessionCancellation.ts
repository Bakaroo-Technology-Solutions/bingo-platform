export interface SessionCancellationEligibility {
  state: string;
  drawCount: number;
  ticketCount: number;
  payoutsEnabled?: boolean;
}

export function canCancelSession(session: SessionCancellationEligibility): boolean {
  return ["DRAFT", "OPEN", "STARTED"].includes(session.state)
    && session.drawCount === 0
    && (session.ticketCount === 0 || session.payoutsEnabled === true);
}
