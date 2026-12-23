import { describe, expect, it } from 'vitest';
import { getApiErrorReference, getFieldError, getUserFacingErrorMessage, pageDefaults, parseApiError } from './types';

describe('api types helpers', () => {
  it('builds a default empty page response', () => {
    const page = pageDefaults<string>();
    expect(page.content).toEqual([]);
    expect(page.first).toBe(true);
    expect(page.last).toBe(true);
  });

  it('maps stable error codes without displaying backend message text', () => {
    const error = parseApiError({
      response: {
        status: 409,
        data: { status: 409, message: 'SQL exception at internal host', code: 'INSUFFICIENT_BALANCE' },
      },
    });

    expect(error.status).toBe(409);
    expect(error.code).toBe('INSUFFICIENT_BALANCE');
    expect(error.message).toBe('You don’t have enough balance to complete this transaction.');
    expect(error.message).not.toContain('SQL');
  });

  it('explains deposit four-eyes conflicts without exposing backend details', () => {
    const error = parseApiError({
      response: {
        status: 409,
        data: { code: 'DEPOSIT_SEPARATION_OF_DUTIES_REQUIRED', message: 'Internal verifier record detail' },
      },
    });

    expect(error.message).toBe('A different authorized staff member must approve this deposit.');
    expect(error.message).not.toContain('Internal');
    expect(parseApiError({
      response: { status: 409, data: { code: 'DEPOSIT_REVIEW_NOT_AUTHORIZED' } },
    }).message).toContain('Your role cannot approve this deposit');
  });

  it('maps the reported wallet, settlement, and session codes to actionable guidance', () => {
    const cases = [
      ['DEPOSIT_SELF_VERIFICATION_DENIED', 'different eligible staff member'],
      ['SESSION_HAS_UNCLAIMED_WINS', 'Automatic claim processing'],
      ['AUTOMATIC_CLAIM_PROCESSING_INCOMPLETE', 'Do not record an expired disposition'],
      ['PRIZE_SETTLEMENT_SELF_APPROVAL', 'different Admin'],
      ['PRIZE_SETTLEMENT_RESUME_STALE', 'Refresh the policy'],
      ['PRIZE_SETTLEMENT_ALREADY_ENABLED', 'already enabled'],
      ['WITHDRAWAL_AMOUNT_OUT_OF_RANGE', 'per-request range'],
    ] as const;
    for (const [code, expected] of cases) {
      const error = parseApiError({ response: { status: 409, data: { code, message: 'Internal detail' } } });
      expect(error.message, code).toContain(expected);
      expect(error.message, code).not.toContain('Internal');
    }
  });

  it('maps receiving-account and statement-evidence failures to actionable deposit guidance', () => {
    const cases = [
      ['DEPOSIT_BANK_TRANSACTION_ALREADY_USED', 'already linked to another deposit'],
      ['DEPOSIT_REMEDIATION_EVIDENCE_REQUIRED', 'supporting evidence'],
      ['DEPOSIT_BANK_EVIDENCE_REQUIRED', 'reconciled bank statement entry'],
      ['BANK_ACCOUNT_ENCRYPTION_NOT_CONFIGURED', 'encryption is configured'],
      ['DEPOSIT_AMOUNT_PRECISION_INVALID', 'two decimal places'],
    ] as const;
    for (const [code, expected] of cases) {
      const error = parseApiError({ response: { status: 409, data: { code } } });
      expect(error.message, code).toContain(expected);
      expect(error.message, code).not.toContain(code);
    }
  });

  it('explains manual withdrawal evidence and reused transfer references', () => {
    expect(parseApiError({ response: { status: 400, data: { code: 'PAYMENT_EVIDENCE_REQUIRED', message: 'Internal detail' } } }).message)
      .toBe('Record evidence that you verified the external transfer before completing this withdrawal.');
    expect(parseApiError({ response: { status: 409, data: { code: 'TRANSFER_REFERENCE_ALREADY_USED' } } }).message)
      .toContain('already recorded for this payout provider');
    expect(parseApiError({ response: { status: 400, data: { code: 'TRANSFER_REFERENCE_INVALID' } } }).message)
      .toContain('letters or numbers');
  });

  it('explains game funding and claim-window blockers using safe messages', () => {
    expect(parseApiError({ response: { status: 409, data: { code: 'SESSION_NO_TICKETS_SOLD' } } }).message)
      .toBe('This game cannot be started because no tickets have been sold.');
    const underfunded = parseApiError({ response: { status: 409, data: { code: 'SESSION_UNDERFUNDED' } } }).message;
    expect(underfunded).toContain('promotional balances do not count');
    expect(underfunded).toContain('review the prize pool, cost reserve, and margin settings');
    expect(parseApiError({ response: { status: 409, data: { code: 'CLAIM_WINDOW_OPEN' } } }).message).toContain('claim window closes');
  });

  it('uses status fallbacks for malformed responses', () => {
    const forbidden = parseApiError({ response: { status: 403, data: 'not-json' } });
    const missing = parseApiError({ response: { status: 404, data: { message: 'internal details' } } });

    expect(forbidden.message).toBe('You don’t have permission to perform this action.');
    expect(missing.message).toBe('This item is no longer available. Refresh and try again.');
    expect(missing.message).not.toContain('internal details');
  });

  it('maps login failures to a non-enumerating message', () => {
    const error = parseApiError({
      config: { url: '/api/v1/admin/login', method: 'post' },
      response: { status: 401, data: { code: 'AUTH_INVALID_CREDENTIALS', message: 'account does not exist' } },
    });

    expect(error.message).toBe('The phone number or password is incorrect.');
    expect(error.message).not.toContain('account');
  });

  it('maps validation fields to safe inline messages', () => {
    const error = parseApiError({
      response: {
        status: 400,
        data: {
          code: 'VALIDATION_ERROR',
          details: [{ field: 'phoneNumber', message: 'SQL constraint failed' }],
        },
      },
    });

    expect(error.message).toBe('Check the highlighted fields and try again.');
    expect(getFieldError(error, 'phoneNumber')).toBe('Enter a valid phone number.');
  });

  it('maps PHONE_REQUIRED to a safe inline phone-field message', () => {
    const error = parseApiError({
      response: { status: 400, data: { code: 'PHONE_REQUIRED', message: 'Phone number is required' } },
    });

    expect(error.message).toBe('Enter a valid phone number.');
    expect(getFieldError(error, 'phoneNumber')).toBe('Enter a valid phone number.');
    expect(getFieldError(error, 'amount')).toBeUndefined();
  });

  it('does not expose raw error text from non-JSON responses', () => {
    expect(getUserFacingErrorMessage(new Error('java.sql.SQLException: internal host'))).toBe(
      'Something went wrong. Please try again.',
    );
    expect(getUserFacingErrorMessage({ response: { status: 500, data: '<html>stack trace</html>' } })).toBe(
      'Something went wrong. Please try again.',
    );
  });

  it('only displays correlation IDs in the safe reference format', () => {
    const safe = parseApiError({
      response: { status: 500, data: { correlationId: 'req_123-abc' } },
    });
    const unsafe = parseApiError({
      response: { status: 500, data: { correlationId: 'https://internal/token=secret' } },
    });

    expect(getApiErrorReference(safe)).toBe('Reference: req_123-abc');
    expect(getApiErrorReference(unsafe)).toBeUndefined();
  });

  it('distinguishes an uncertain financial network outcome from ordinary connection failures', () => {
    const payment = parseApiError({
      isAxiosError: true,
      code: 'ERR_NETWORK',
      config: { url: '/api/v1/player/wallet/transfers', method: 'post' },
    });
    const read = parseApiError({ isAxiosError: true, code: 'ERR_NETWORK', config: { url: '/api/v1/player/wallet', method: 'get' } });

    expect(payment.outcomeUnknown).toBe(true);
    expect(payment.message).toBe(
      'We couldn’t confirm the transaction status. Check your transaction history before trying again.',
    );
    expect(read.message).toBe('We couldn’t reach the server right now. Check your connection or try again in a moment.');
  });

  it('does not report normal cancellation as an error', () => {
    const error = parseApiError({ code: 'ERR_CANCELED', name: 'CanceledError' });

    expect(error.cancelled).toBe(true);
    expect(getUserFacingErrorMessage(error)).toBeUndefined();
  });
});
