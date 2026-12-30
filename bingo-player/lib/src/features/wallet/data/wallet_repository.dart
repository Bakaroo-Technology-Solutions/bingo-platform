import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_api.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

final walletRepositoryProvider = Provider<WalletRepository>((ref) {
  return WalletRepository(ref.watch(walletApiProvider));
});

final walletBalanceProvider = FutureProvider.autoDispose<WalletBalance>(
  (ref) => ref.read(walletRepositoryProvider).getBalance(),
);

class WalletRepository {
  WalletRepository(this._api);

  final WalletApi _api;

  Future<WalletBalance> getBalance() => _api.getBalance();

  Future<List<DepositReceivingAccount>> getDepositReceivingAccounts() =>
      _api.getDepositReceivingAccounts();

  Future<PaymentInstructions> getDepositPaymentInstructions() =>
      _api.getDepositPaymentInstructions();

  Future<PageResult<WalletTransaction>> getTransactions({
    required int page,
    required int size,
  }) => _api.getTransactions(page: page, size: size);

  Future<PageResult<DepositClaim>> getDeposits({
    required int page,
    required int size,
  }) => _api.getDeposits(page: page, size: size);

  Future<DepositClaim> submitDeposit(
    DepositRequest request,
    String idempotencyKey,
  ) => _api.submitDeposit(request, idempotencyKey);

  Future<WalletRecipientLookup> lookupRecipient(String phoneNumber) =>
      _api.lookupRecipient(phoneNumber);

  Future<WalletTransferResponse> submitTransfer(
    WalletTransferRequest request,
    String idempotencyKey,
  ) => _api.submitTransfer(request, idempotencyKey);

  Future<PageResult<WalletOwnTransfer>> getOwnTransfers({
    required int page,
    required int size,
  }) => _api.getOwnTransfers(page: page, size: size);

  Future<PageResult<WalletWithdrawal>> getWithdrawals({
    required int page,
    required int size,
  }) => _api.getWithdrawals(page: page, size: size);
  Future<Map<String, dynamic>> getWithdrawalLimits() =>
      _api.getWithdrawalLimits();
  Future<WalletWithdrawal> submitWithdrawal(
    WithdrawalRequest request,
    String key,
  ) => _api.submitWithdrawal(request, key);
}
