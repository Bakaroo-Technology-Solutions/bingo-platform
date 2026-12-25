import 'dart:ui' show Locale;

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  late AppLocalizations localizations;

  setUpAll(() async {
    localizations = await AppLocalizations.delegate.load(const Locale('en'));
  });

  DioException responseError({
    required int status,
    required String path,
    required String method,
    Object? data,
  }) {
    final request = RequestOptions(path: path, method: method);
    return DioException(
      requestOptions: request,
      response: Response(
        requestOptions: request,
        statusCode: status,
        data: data,
      ),
    );
  }

  test(
    'suspension takes precedence over login and generic authorization errors',
    () async {
      for (final path in [
        '/api/v1/auth/login',
        '/api/v1/player/login',
        '/api/v1/auth/me',
      ]) {
        final error = mapDioApiError(
          responseError(
            status: 403,
            path: path,
            method: 'POST',
            data: {'code': 'ACCOUNT_SUSPENDED'},
          ),
        );
        expect(
          error.userMessage(localizations),
          'Your account has been suspended, please reach out to Sunset Bingo support team at 0956047345',
        );
        expect(error.message, error.userMessage(localizations));
        final am = await AppLocalizations.delegate.load(const Locale('am'));
        expect(error.userMessage(am), am.errorAccountSuspended);
        expect(error.userMessage(am), contains('0956047345'));
      }
    },
  );

  test('maps session, permission, and login statuses to safe messages', () {
    final loginError = mapDioApiError(
      responseError(
        status: 401,
        path: '/api/v1/player/login',
        method: 'POST',
        data: {'message': 'Account user@example.com exists'},
      ),
    );
    final sessionError = mapDioApiError(
      responseError(status: 401, path: '/api/v1/player/profile', method: 'GET'),
    );
    final permissionError = mapDioApiError(
      responseError(
        status: 403,
        path: '/api/v1/admin/users',
        method: 'GET',
        data: {'message': 'SQL permissions detail'},
      ),
    );

    expect(
      loginError.userMessage(localizations),
      localizations.errorInvalidCredentials,
    );
    expect(
      sessionError.userMessage(localizations),
      localizations.sessionExpired,
    );
    expect(
      permissionError.userMessage(localizations),
      localizations.errorPermissionDenied,
    );
    expect(permissionError.userMessage(localizations), isNot(contains('SQL')));
  });

  test(
    'maps prize and unclaimed-win errors to actionable localized messages',
    () async {
      ApiError errorFor(String code) => mapDioApiError(
        responseError(
          status: 409,
          path: '/api/v1/player/win-claims',
          method: 'POST',
          data: {'code': code},
        ),
      );
      expect(
        errorFor('WIN_CLAIM_TERMINAL').userMessage(localizations),
        localizations.errorClaimAlreadyFinal,
      );
      expect(
        errorFor('WIN_NOT_UNCLAIMED').userMessage(localizations),
        localizations.errorUnclaimedWinResolved,
      );
      expect(
        errorFor('WIN_CLAIMS_AUTOMATIC').userMessage(localizations),
        localizations.automaticClaimPolicy,
      );
      final automaticClaimError = errorFor('WIN_CLAIMS_AUTOMATIC');
      final amharic = await AppLocalizations.delegate.load(const Locale('am'));
      final tigrinya = await AppLocalizations.delegate.load(const Locale('ti'));
      expect(
        automaticClaimError.userMessage(amharic),
        amharic.automaticClaimPolicy,
      );
      expect(
        automaticClaimError.userMessage(tigrinya),
        tigrinya.automaticClaimPolicy,
      );
      expect(
        errorFor('CLAIM_WINDOW_OPEN').userMessage(localizations),
        localizations.errorClaimWindowStillOpen,
      );
      expect(
        errorFor('PRIZE_CREDIT_SUSPENDED').userMessage(localizations),
        localizations.errorPrizeSettlementUnavailable,
      );
      expect(
        errorFor('CLAIMANT_CANNOT_SETTLE').userMessage(localizations),
        localizations.errorPrizeSettlementSeparation,
      );
    },
  );

  test('localizes safe login and unknown-code fallbacks in Amharic', () async {
    final amharic = await AppLocalizations.delegate.load(const Locale('am'));
    final loginError = mapDioApiError(
      responseError(
        status: 401,
        path: '/api/v1/player/login',
        method: 'POST',
        data: {'code': 'AUTH_INVALID_CREDENTIALS'},
      ),
    );
    final unknownError = mapDioApiError(
      responseError(
        status: 599,
        path: '/api/v1/player/profile',
        method: 'GET',
        data: {'code': 'UNRECOGNIZED_BACKEND_CODE'},
      ),
    );

    expect(loginError.userMessage(amharic), amharic.errorInvalidCredentials);
    expect(unknownError.userMessage(amharic), amharic.errorServiceUnavailable);
  });

  test('maps PHONE_REQUIRED to a safe inline phone-field message', () {
    final error = ApiError(code: 'PHONE_REQUIRED', statusCode: 400);

    expect(error.userMessage(localizations), localizations.errorInvalidPhone);
    expect(
      fieldErrorMessage(error, 'phoneNumber', localizations),
      localizations.errorInvalidPhone,
    );
    expect(fieldErrorMessage(error, 'amount', localizations), isNull);
  });

  test(
    'maps server deposit maximum errors to the accurate safe message',
    () async {
      final error = ApiError(
        code: 'DEPOSIT_AMOUNT_ABOVE_MAXIMUM',
        statusCode: 400,
      );
      final tigrinya = await AppLocalizations.delegate.load(const Locale('ti'));

      expect(
        error.userMessage(localizations),
        localizations.depositAmountAboveMaximum,
      );
      expect(
        error.userMessage(localizations),
        isNot(localizations.depositAmountLimitChanged),
      );
      expect(error.userMessage(tigrinya), tigrinya.depositAmountAboveMaximum);
    },
  );

  test('maps the per-player ticket limit to a clear message', () {
    final error = ApiError(
      code: 'PLAYER_TICKET_LIMIT_REACHED',
      statusCode: 409,
    );

    expect(
      error.userMessage(localizations),
      localizations.errorPlayerTicketLimitReached,
    );
  });

  test('maps a sold-out session to the game-full message', () {
    final error = ApiError(code: 'SESSION_CAPACITY_REACHED', statusCode: 409);

    expect(error.userMessage(localizations), localizations.errorGameFull);
  });

  test(
    'maps withdrawal policy and player deposit evidence errors in both locales',
    () async {
      final amharic = await AppLocalizations.delegate.load(const Locale('am'));
      final cases = <String, String Function(AppLocalizations)>{
        'WITHDRAWAL_AMOUNT_OUT_OF_RANGE': (l) => l.errorWithdrawalAmountRange,
        'WITHDRAWAL_DAILY_AMOUNT_LIMIT_REACHED': (l) =>
            l.errorWithdrawalDailyAmountLimit,
        'WITHDRAWAL_DAILY_REQUEST_LIMIT_REACHED': (l) =>
            l.errorWithdrawalDailyRequestLimit,
        'WITHDRAWAL_SEPARATION_OF_DUTIES_REQUIRED': (l) =>
            l.errorWithdrawalSeparation,
        'DEPOSIT_BANK_ACCOUNT_INACTIVE': (l) =>
            l.errorDepositBankAccountInactive,
        'DEPOSIT_BANK_ACCOUNT_NOT_ELIGIBLE': (l) =>
            l.errorDepositBankAccountNotEligible,
        'DEPOSIT_BANK_EVIDENCE_REQUIRED': (l) => l.errorDepositBankEvidence,
      };

      for (final entry in cases.entries) {
        final error = ApiError(code: entry.key, statusCode: 409);
        expect(
          error.userMessage(localizations),
          entry.value(localizations),
          reason: entry.key,
        );
        expect(
          error.userMessage(amharic),
          entry.value(amharic),
          reason: entry.key,
        );
        expect(error.userMessage(amharic), isNot(entry.key));
      }
    },
  );

  test('maps the scheduled ticket sales cutoff to a localized message', () {
    final error = ApiError(
      code: 'SESSION_SALES_CUTOFF_REACHED',
      statusCode: 409,
    );

    expect(
      error.userMessage(localizations),
      localizations.errorTicketSalesCutoffReached,
    );
  });

  test(
    'distinguishes malformed responses and connection failures from server text',
    () {
      final malformed = mapDioApiError(
        responseError(
          status: 500,
          path: '/api/v1/player/profile',
          method: 'GET',
          data: '<html>java.lang.Exception: internal host</html>',
        ),
      );
      final connection = mapDioApiError(
        DioException(
          requestOptions: RequestOptions(
            path: '/api/v1/player/profile',
            method: 'GET',
          ),
          type: DioExceptionType.connectionError,
          message: 'SocketException at internal-host',
        ),
      );

      expect(
        malformed.userMessage(localizations),
        localizations.errorServiceUnavailable,
      );
      expect(
        malformed.userMessage(localizations),
        isNot(contains('Exception')),
      );
      expect(
        connection.userMessage(localizations),
        localizations.errorNoConnection,
      );
    },
  );

  test('uses safe validation field messages and hides backend detail text', () {
    final error = mapDioApiError(
      responseError(
        status: 400,
        path: '/api/v1/player/register',
        method: 'POST',
        data: {
          'code': 'VALIDATION_ERROR',
          'details': [
            {'field': 'phoneNumber', 'message': 'SQL constraint failed'},
          ],
        },
      ),
    );

    expect(
      fieldErrorMessage(error, 'phoneNumber', localizations),
      localizations.errorInvalidPhone,
    );
    expect(error.details.single.message, 'Check this field and try again.');
  });

  test(
    'marks financial transport failures uncertain and ignores cancellation',
    () {
      final failure = mapDioApiError(
        DioException(
          requestOptions: RequestOptions(
            path: '/api/v1/player/wallet/transfers',
            method: 'POST',
          ),
          type: DioExceptionType.connectionTimeout,
        ),
      );
      final cancelled = mapDioApiError(
        DioException(
          requestOptions: RequestOptions(
            path: '/api/v1/player/wallet/transfers',
            method: 'POST',
          ),
          type: DioExceptionType.cancel,
        ),
      );

      expect(failure.outcomeUnknown, isTrue);
      expect(
        failure.userMessage(localizations),
        localizations.errorTransactionUnknown,
      );
      expect(cancelled.cancelled, isTrue);
      expect(userFacingApiError(cancelled, localizations), isNull);
    },
  );
}
