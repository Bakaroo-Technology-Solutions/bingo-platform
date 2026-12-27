import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:dio/dio.dart';

bool _sameAmount(String first, String second) {
  final firstMinor = parseAmountMinorUnits(first);
  return firstMinor != null && firstMinor == parseAmountMinorUnits(second);
}

class WalletApi {
  WalletApi(this._dio);

  final Dio _dio;

  Future<WalletBalance> getBalance() async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/wallet/balance',
    );
    return WalletBalance.fromJson(response.data ?? const <String, dynamic>{});
  }

  Future<List<DepositReceivingAccount>> getDepositReceivingAccounts() async {
    final response = await _dio.get<List<dynamic>>(
      '/api/v1/wallet/deposits/receiving-accounts',
    );
    return (response.data ?? const <dynamic>[])
        .whereType<Map<String, dynamic>>()
        .map(DepositReceivingAccount.fromJson)
        .toList(growable: false);
  }

  Future<PaymentInstructions> getDepositPaymentInstructions() async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/wallet/deposits/payment-instructions',
    );
    return PaymentInstructions.fromJson(response.data ?? const {});
  }

  Future<PageResult<WalletTransaction>> getTransactions({
    required int page,
    required int size,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/wallet/transactions',
      queryParameters: {'page': page, 'size': size},
    );
    return PageResult.fromJson(
      response.data ?? const <String, dynamic>{},
      WalletTransaction.fromJson,
    );
  }

  Future<PageResult<DepositClaim>> getDeposits({
    required int page,
    required int size,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/wallet/deposits',
      queryParameters: {'page': page, 'size': size},
    );
    return PageResult.fromJson(
      response.data ?? const <String, dynamic>{},
      DepositClaim.fromJson,
    );
  }

  Future<DepositClaim> submitDeposit(
    DepositRequest request,
    String idempotencyKey,
  ) async {
    final response = await _dio.post<Map<String, dynamic>>(
      '/api/v1/wallet/deposits',
      data: request.toJson(),
      options: Options(headers: {'Idempotency-Key': idempotencyKey}),
    );
    return _parseMutationResponse<DepositClaim>(
      response.data,
      '/api/v1/wallet/deposits',
      DepositClaim.fromJson,
      (claim) =>
          claim.id > 0 &&
          claim.operationId.isNotEmpty &&
          _sameAmount(claim.submittedCashAmount, request.submittedCashAmount) &&
          claim.currency == request.currency &&
          claim.status.isNotEmpty,
    );
  }

  Future<WalletRecipientLookup> lookupRecipient(String phoneNumber) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/wallet/transfers/recipient',
      queryParameters: {'phoneNumber': phoneNumber},
    );
    return WalletRecipientLookup.fromJson(
      response.data ?? const <String, dynamic>{},
    );
  }

  Future<WalletTransferResponse> submitTransfer(
    WalletTransferRequest request,
    String idempotencyKey,
  ) async {
    final response = await _dio.post<Map<String, dynamic>>(
      '/api/v1/wallet/transfers',
      data: request.toJson(),
      options: Options(headers: {'Idempotency-Key': idempotencyKey}),
    );
    return _parseMutationResponse<WalletTransferResponse>(
      response.data,
      '/api/v1/wallet/transfers',
      WalletTransferResponse.fromJson,
      (transfer) =>
          transfer.id > 0 &&
          transfer.operationId.isNotEmpty &&
          _sameAmount(transfer.amount, request.amount) &&
          transfer.currency == request.currency &&
          transfer.recipientPhoneNumber == request.recipientPhoneNumber &&
          transfer.status.isNotEmpty,
    );
  }

  Future<PageResult<WalletOwnTransfer>> getOwnTransfers({
    required int page,
    required int size,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/wallet/transfers',
      queryParameters: {'page': page, 'size': size},
    );
    return PageResult.fromJson(
      response.data ?? const <String, dynamic>{},
      WalletOwnTransfer.fromJson,
    );
  }

  Future<PageResult<WalletWithdrawal>> getWithdrawals({
    required int page,
    required int size,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/wallet/withdrawals',
      queryParameters: {'page': page, 'size': size},
    );
    return PageResult.fromJson(
      response.data ?? const {},
      WalletWithdrawal.fromJson,
    );
  }

  Future<Map<String, dynamic>> getWithdrawalLimits() async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/wallet/withdrawals/limits',
    );
    return response.data ?? const <String, dynamic>{};
  }

  Future<WalletWithdrawal> submitWithdrawal(
    WithdrawalRequest request,
    String key,
  ) async {
    final response = await _dio.post<Map<String, dynamic>>(
      '/api/v1/wallet/withdrawals',
      data: request.toJson(),
      options: Options(headers: {'Idempotency-Key': key}),
    );
    return _parseMutationResponse<WalletWithdrawal>(
      response.data,
      '/api/v1/wallet/withdrawals',
      WalletWithdrawal.fromJson,
      (withdrawal) =>
          withdrawal.id > 0 &&
          _sameAmount(withdrawal.amount, request.amount) &&
          withdrawal.currency == request.currency &&
          withdrawal.status.isNotEmpty,
    );
  }

  T _parseMutationResponse<T>(
    Map<String, dynamic>? data,
    String path,
    T Function(Map<String, dynamic>) parse,
    bool Function(T) isValid,
  ) {
    try {
      final result = parse(data ?? const <String, dynamic>{});
      if (isValid(result)) return result;
    } on Object {
      // The server may have committed; preserve the idempotency key for recovery.
    }
    throw ApiError(
      code: 'TRANSACTION_RESPONSE_INVALID',
      requestPath: path,
      outcomeUnknown: true,
    );
  }
}
