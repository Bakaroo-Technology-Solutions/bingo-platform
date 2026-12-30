import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:dio/dio.dart';

class ApiError implements Exception {
  ApiError({
    required this.code,
    this.statusCode,
    this.details = const [],
    this.correlationId,
    this.requestPath,
    this.outcomeUnknown = false,
    this.cancelled = false,
  });

  final String code;
  final int? statusCode;
  final List<ApiValidationError> details;
  final String? correlationId;
  final String? requestPath;
  final bool outcomeUnknown;
  final bool cancelled;

  String userMessage(AppLocalizations localizations) {
    final message = _baseUserMessage(localizations);
    final reference = correlationId;
    if (!cancelled &&
        (outcomeUnknown || (statusCode != null && statusCode! >= 500)) &&
        reference != null &&
        RegExp(r'^[A-Za-z0-9._-]{1,100}$').hasMatch(reference)) {
      return '$message ${localizations.errorReference(reference)}';
    }
    return message;
  }

  String _baseUserMessage(AppLocalizations localizations) {
    if (cancelled) return '';
    if (_isPrivateGameJoin &&
        (code == 'PRIVATE_GAME_INVITE_INVALID' ||
            (code == 'VALIDATION_ERROR' &&
                details.any(
                  (detail) =>
                      detail.field.toLowerCase().split('.').last == 'code',
                )))) {
      return localizations.privateInvalidCode;
    }
    if (code == 'ACCOUNT_SUSPENDED') return localizations.errorAccountSuspended;
    if (code == 'PLAYER_ALREADY_LOGGED_IN' ||
        code == 'PLAYER_SESSION_REPLACED') {
      return localizations.errorPlayerAlreadyLoggedIn;
    }
    if (outcomeUnknown) return localizations.errorTransactionUnknown;
    if (_isLoginPath &&
        ((statusCode == 401 || statusCode == 403) ||
            code == 'AUTH_INVALID_CREDENTIALS')) {
      return localizations.errorInvalidCredentials;
    }
    if (statusCode == 401 ||
        code == 'SESSION_EXPIRED' ||
        code == 'UNAUTHORIZED') {
      return localizations.sessionExpired;
    }
    if (code == 'AUTH_INVALID_CREDENTIALS' || code == 'AUTHENTICATION_DENIED') {
      return localizations.errorInvalidCredentials;
    }
    if (code == 'INSUFFICIENT_BALANCE' || code == 'INSUFFICIENT_FUNDS') {
      return localizations.errorInsufficientBalance;
    }
    if (code == 'GAME_CLOSED' ||
        code == 'ROOM_CLOSED' ||
        code == 'ROUND_CLOSED' ||
        code == 'SESSION_CLOSED') {
      return localizations.errorGameClosed;
    }
    if (code == 'CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS') {
      return localizations.errorClaimPatternIncomplete;
    }
    if (code == 'NOT_EARLIEST_WINNER') {
      return localizations.errorClaimNotEligible;
    }
    if (code == 'TICKET_DISQUALIFIED') {
      return localizations.errorTicketDisqualified;
    }
    if (code == 'WIN_ALREADY_CLAIMED') {
      return localizations.errorPrizeAlreadyClaimed;
    }
    if (code == 'DUPLICATE_WIN_CLAIM') {
      return localizations.claimAlreadySubmitted;
    }
    if (code == 'WIN_CLAIMS_AUTOMATIC') {
      return localizations.automaticClaimPolicy;
    }
    if (code == 'CLAIM_WINDOW_EXPIRED' || code == 'WIN_CLAIM_WINDOW_EXPIRED') {
      return localizations.errorClaimWindowExpired;
    }
    if (code == 'TICKET_PRIZE_ALREADY_AWARDED') {
      return localizations.errorTicketPrizeAwarded;
    }
    if (code == 'WIN_CLAIM_TERMINAL') {
      return localizations.errorClaimAlreadyFinal;
    }
    if (code == 'CLAIMANT_CANNOT_REVIEW') {
      return localizations.errorClaimReviewSeparation;
    }
    if (code == 'WIN_NOT_UNCLAIMED') {
      return localizations.errorUnclaimedWinResolved;
    }
    if (code == 'CLAIM_WINDOW_OPEN') {
      return localizations.errorClaimWindowStillOpen;
    }
    if (code == 'PRIZE_CREDIT_SUSPENDED' ||
        code == 'PRIZE_NOT_PAYABLE' ||
        code == 'PRIZE_SETTLEMENT_BLOCKED' ||
        code == 'PRIZE_SETTLEMENT_PATH_UNSUPPORTED') {
      return localizations.errorPrizeSettlementUnavailable;
    }
    if (code == 'CLAIM_REVIEWER_CANNOT_SETTLE' ||
        code == 'CLAIMANT_CANNOT_SETTLE') {
      return localizations.errorPrizeSettlementSeparation;
    }
    if (code == 'SESSION_UNDERFUNDED') return localizations.errorGameFunding;
    if (code == 'SESSION_NOT_CLAIMABLE' || code == 'SESSION_ALREADY_STARTED') {
      return localizations.errorGameClosed;
    }
    if (code == 'SESSION_NOT_DRAWING') return localizations.errorGameNotOpen;
    if (code == 'PRIVATE_GAME_INVITATION_REQUIRED') {
      return localizations.privateInvitationRequired;
    }
    if (code == 'PRIVATE_GAME_INVITE_EXPIRED') {
      return localizations.privateInviteExpired;
    }
    if (code == 'PRIVATE_GAME_UNAVAILABLE' ||
        code == 'PRIVATE_GAME_NOT_OPEN' ||
        code == 'ROOM_INACTIVE') {
      return localizations.privateGameUnavailable;
    }
    if (code == 'PRIVATE_GAME_LIMIT') return localizations.privateGameLimit;
    if (code == 'PRIVATE_GAME_INVITEES_REQUIRED') {
      return localizations.privateInviteesRequired;
    }
    if (code == 'INVALID_PRIVATE_SCHEDULE') {
      return localizations.privateInvalidSchedule;
    }
    if (code == 'PRIVATE_INVITATION_ALREADY_RESPONDED') {
      return localizations.privateInvitationAlreadyAnswered;
    }
    if (code == 'PRIVATE_GAME_NEEDS_PLAYERS') {
      return localizations.privateNeedPlayersToStart;
    }
    if (code == 'PRIVATE_GAME_CAPACITY_EXCEEDED' ||
        code == 'TOO_MANY_PRIVATE_GAME_INVITEES') {
      return localizations.privateCapacityExceeded;
    }
    if (code == 'PRIVATE_GAME_INVITEE_NOT_FOUND') {
      return localizations.privateInviteeUnavailable;
    }
    if (code == 'SESSION_CAPACITY_REACHED' || code == 'PRIVATE_GAME_FULL') {
      return localizations.errorGameFull;
    }
    if (code == 'PRIVATE_GAME_CANNOT_CANCEL') {
      return localizations.privateCancelWarning;
    }
    if (code == 'SESSION_SALES_CUTOFF_REACHED') {
      return localizations.errorTicketSalesCutoffReached;
    }
    if (code == 'TICKET_PRICE_CHANGED') {
      return localizations.errorTicketPriceChanged;
    }
    if (code == 'PLAYER_TICKET_LIMIT_REACHED') {
      return localizations.errorPlayerTicketLimitReached;
    }
    if (code == 'ACCESS_DENIED' || code == 'FORBIDDEN') {
      return localizations.errorPermissionDenied;
    }
    if (code == 'DEPOSIT_VERIFICATION_REQUIRED') {
      return localizations.errorDepositVerificationRequired;
    }
    if (code == 'DEPOSIT_AMOUNT_BELOW_MINIMUM') {
      return localizations.depositAmountPositive;
    }
    if (code == 'DEPOSIT_AMOUNT_PRECISION_INVALID') {
      return localizations.depositAmountPrecision;
    }
    if (code == 'DEPOSIT_AMOUNT_ABOVE_MAXIMUM') {
      return localizations.depositAmountAboveMaximum;
    }
    if (code == 'DEPOSIT_BANK_ACCOUNT_INACTIVE') {
      return localizations.errorDepositBankAccountInactive;
    }
    if (code == 'DEPOSIT_BANK_ACCOUNT_NOT_ELIGIBLE' ||
        code == 'RECEIVING_ACCOUNT_NOT_APPROVED_FOR_PLAYER_DEPOSITS') {
      return localizations.errorDepositBankAccountNotEligible;
    }
    if (code == 'DEPOSIT_BANK_EVIDENCE_REQUIRED' ||
        code == 'DEPOSIT_BANK_TRANSACTION_ALREADY_USED') {
      return localizations.errorDepositBankEvidence;
    }
    if (code == 'WITHDRAWAL_AMOUNT_OUT_OF_RANGE') {
      return localizations.errorWithdrawalAmountRange;
    }
    if (code == 'WITHDRAWAL_DAILY_AMOUNT_LIMIT_REACHED') {
      return localizations.errorWithdrawalDailyAmountLimit;
    }
    if (code == 'WITHDRAWAL_DAILY_REQUEST_LIMIT_REACHED') {
      return localizations.errorWithdrawalDailyRequestLimit;
    }
    if (code == 'WITHDRAWAL_SEPARATION_OF_DUTIES_REQUIRED' ||
        code == 'WITHDRAWAL_SELF_REVIEW') {
      return localizations.errorWithdrawalSeparation;
    }
    if (code == 'TELEBIRR_REFERENCE_INVALID' ||
        code == 'TELEBIRR_REFERENCE_REQUIRED') {
      return localizations.telebirrReferenceInvalid;
    }
    if (code == 'WALLET_ADJUSTMENT_SEPARATION_OF_DUTIES_REQUIRED') {
      return localizations.errorFinanceSeparation;
    }
    if (code == 'PAYOUT_ALREADY_SETTLED') {
      return localizations.errorPayoutSettled;
    }
    if (code == 'DEPOSIT_ALREADY_REVIEWED') {
      return localizations.errorAlreadyReviewed;
    }
    if (code == 'CLOSED_TICKET_TERMINAL') {
      return localizations.errorClosedTicket;
    }
    if (code == 'SELF_TRANSFER_NOT_ALLOWED') {
      return localizations.errorSelfTransfer;
    }
    if (code == 'TRANSFER_LIMIT_EXCEEDED') {
      return localizations.errorTransferLimit;
    }
    if (code == 'DAILY_TRANSFER_LIMIT_EXCEEDED' ||
        code == 'PERIOD_TRANSFER_LIMIT_EXCEEDED') {
      return localizations.errorDailyTransferLimit;
    }
    if (code == 'TRANSFERS_DISABLED' || code == 'TRANSFER_POLICY_INACTIVE') {
      return localizations.errorTransferUnavailable;
    }
    if (code == 'PHONE_ALREADY_REGISTERED') {
      return localizations.errorAccountCreation;
    }
    if (code == 'INVALID_PHONE_NUMBER' || code == 'PHONE_REQUIRED') {
      return localizations.errorInvalidPhone;
    }
    if (code == 'INVALID_PIN') return localizations.errorInvalidPin;
    if (code == 'INVALID_CURRENT_PIN') return localizations.currentPinIncorrect;
    if (code == 'PIN_REUSE_NOT_ALLOWED') return localizations.pinMustDiffer;
    if (code == 'DUPLICATE_TELEBIRR_REFERENCE' ||
        code == 'DUPLICATE_BANK_REFERENCE') {
      return localizations.errorDuplicateReference;
    }
    if (code == 'RATE_LIMIT_EXCEEDED' ||
        code == 'AUTH_RATE_LIMITED' ||
        code.endsWith('_RATE_LIMITED')) {
      return localizations.errorTooManyAttempts;
    }
    if (code == 'VALIDATION_ERROR' || code == 'INVALID_REQUEST') {
      return localizations.errorValidation;
    }
    if (statusCode == 0 || code == 'NETWORK_ERROR') {
      return localizations.errorNoConnection;
    }
    if (statusCode == 403) return localizations.errorPermissionDenied;
    if (statusCode == 404) return localizations.errorItemMissing;
    if (statusCode == 400 || statusCode == 422) {
      return localizations.errorValidation;
    }
    if (statusCode == 429) return localizations.errorTooManyAttempts;
    if (statusCode != null && statusCode! >= 500) {
      return localizations.errorServiceUnavailable;
    }
    return localizations.errorGeneric;
  }

  bool get _isLoginPath =>
      (requestPath ?? '').endsWith('/auth/login') ||
      (requestPath ?? '').endsWith('/player/login');

  bool get _isPrivateGameJoin =>
      (requestPath ?? '').endsWith('/api/v1/private-games/join');

  String get message {
    if (cancelled) return '';
    if (code == 'ACCOUNT_SUSPENDED') {
      return 'Your account has been suspended, please reach out to Sunset Bingo support team at 0956047345';
    }
    if (outcomeUnknown) {
      return 'We couldn’t confirm the transaction status. Check your transaction history before trying again.';
    }
    if (statusCode == 401 ||
        code == 'SESSION_EXPIRED' ||
        code == 'UNAUTHORIZED') {
      return 'Your session has expired. Please sign in again.';
    }
    if (statusCode == 403 || code == 'ACCESS_DENIED' || code == 'FORBIDDEN') {
      return 'You don’t have permission to perform this action.';
    }
    if (statusCode == 0) {
      return 'We’re reconnecting. One moment, then try again.';
    }
    if (statusCode != null && statusCode! >= 500) {
      return 'We’re getting things ready. One moment, then try again.';
    }
    return 'Something went wrong. Please try again.';
  }

  @override
  String toString() => message;
}

class ApiValidationError {
  const ApiValidationError({required this.field, required this.message});

  final String field;
  final String message;
}

ApiError mapDioApiError(DioException error) {
  final response = error.response;
  final data = response?.data;
  final body = data is Map ? data : const <Object?, Object?>{};
  final statusCode =
      response?.statusCode ??
      (body['status'] is int ? body['status'] as int : null);
  final method = error.requestOptions.method.toUpperCase();
  final path = _pathWithoutQuery(error.requestOptions.uri.path);
  final code = body['code'] is String
      ? body['code'] as String
      : statusCode == 401
      ? 'UNAUTHORIZED'
      : statusCode == 403
      ? 'FORBIDDEN'
      : statusCode == 0 || statusCode == null
      ? 'NETWORK_ERROR'
      : 'HTTP_$statusCode';
  final cancelled = error.type == DioExceptionType.cancel;
  final financialAction = _isFinancialMutation(method, path);
  final transportFailure =
      response == null &&
      (error.type == DioExceptionType.connectionError ||
          error.type == DioExceptionType.connectionTimeout ||
          error.type == DioExceptionType.sendTimeout ||
          error.type == DioExceptionType.receiveTimeout ||
          error.type == DioExceptionType.unknown);
  final outcomeUnknown =
      financialAction &&
      !cancelled &&
      (transportFailure ||
          statusCode == 408 ||
          (statusCode != null && statusCode >= 500));

  return ApiError(
    code: code,
    statusCode: statusCode,
    details: _safeDetails(body['details']),
    correlationId: body['correlationId'] is String
        ? body['correlationId'] as String
        : null,
    requestPath: path,
    outcomeUnknown: outcomeUnknown,
    cancelled: cancelled,
  );
}

ApiError normalizeApiError(Object error) {
  if (error is ApiError) return error;
  if (error is DioException) return mapDioApiError(error);
  return ApiError(code: 'UNEXPECTED_ERROR');
}

String? userFacingApiError(
  Object? error,
  AppLocalizations localizations, {
  bool financialAction = false,
}) {
  if (error is ApiError) {
    return error.cancelled ? null : error.userMessage(localizations);
  }
  if (error is DioException) {
    final mapped = mapDioApiError(error);
    if (financialAction && !mapped.cancelled && !mapped.outcomeUnknown) {
      return ApiError(
        code: mapped.code,
        statusCode: mapped.statusCode,
        requestPath: mapped.requestPath,
        outcomeUnknown: true,
      ).userMessage(localizations);
    }
    return mapped.cancelled ? null : mapped.userMessage(localizations);
  }
  return localizations.errorGeneric;
}

String? fieldErrorMessage(
  Object? error,
  String field,
  AppLocalizations localizations,
) {
  if (error is! ApiError) return null;
  ApiValidationError? detail;
  for (final item in error.details) {
    if (item.field.toLowerCase() == field.toLowerCase()) {
      detail = item;
      break;
    }
  }
  if (detail == null) {
    if (error.code == 'PHONE_REQUIRED' &&
        const {
          'phone',
          'phonenumber',
          'playerphonenumber',
          'recipientphonenumber',
        }.contains(field.toLowerCase())) {
      return localizations.errorInvalidPhone;
    }
    return null;
  }
  switch (field.toLowerCase()) {
    case 'phone':
    case 'phonenumber':
    case 'playerphonenumber':
    case 'recipientphonenumber':
      return localizations.errorInvalidPhone;
    case 'pin':
    case 'password':
      return localizations.errorInvalidPin;
    case 'amount':
    case 'submittedcashamount':
    case 'payoutamount':
      return localizations.errorInvalidAmount;
    case 'reference':
    case 'referencenumber':
    case 'telebirrreference':
    case 'transferreference':
    case 'transactionreference':
    case 'supportingreference':
      return localizations.errorInvalidReference;
    default:
      return localizations.errorValidation;
  }
}

List<ApiValidationError> _safeDetails(Object? rawDetails) {
  if (rawDetails is! List) return const [];
  return rawDetails
      .whereType<Map>()
      .where((item) => item['field'] is String)
      .map((item) {
        return ApiValidationError(
          field: item['field'] as String,
          message: 'Check this field and try again.',
        );
      })
      .toList();
}

String _pathWithoutQuery(String path) => path.split('?').first;

bool _isFinancialMutation(String method, String path) =>
    const {'POST', 'PUT', 'PATCH', 'DELETE'}.contains(method) &&
    RegExp(
      r'/(?:wallet/(?:deposits?|transfers?|withdrawals?|adjustments?|top-ups?|purchases?|tickets?|claims?)|wallet-adjustment(?:s|-requests)?|deposits?|transfers?|withdrawals?|payments?|top-ups?|purchases?|tickets?|claims?|prize-entitlements)(?:/|-|$)',
      caseSensitive: false,
    ).hasMatch(path);
