import 'dart:convert';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';

String walletTransactionTypeLabel(
  AppLocalizations localizations,
  String transactionType,
) {
  return switch (transactionType) {
    'SIGNUP_REWARD_CREDIT' => localizations.signupRewardTransactionLabel,
    'PROMOTIONAL_REWARD_CREDIT' =>
      localizations.promotionalRewardTransactionLabel,
    'TICKET_PURCHASE_DEBIT' => localizations.ticketPurchaseTransactionLabel,
    'WALLET_TRANSFER_DEBIT' => localizations.walletTransferSentLabel,
    'WALLET_TRANSFER_CREDIT' => localizations.walletTransferReceivedLabel,
    'DEPOSIT_CREDIT' => localizations.depositTransactionLabel,
    'PRIZE_CREDIT' => localizations.prizeTransactionLabel,
    'TICKET_REFUND_CREDIT' => localizations.ticketRefundTransactionLabel,
    'WALLET_ADJUSTMENT' => localizations.walletAdjustmentTransactionLabel,
    'WALLET_WITHDRAWAL_DEBIT' => localizations.withdrawalTransactionLabel,
    'WALLET_WITHDRAWAL_REFUND' =>
      localizations.withdrawalRefundTransactionLabel,
    _ => transactionType,
  };
}

String depositClaimStatusLabel(
  AppLocalizations localizations,
  DepositClaim deposit,
) {
  switch (deposit.status) {
    case 'APPROVED':
      return localizations.depositStatusSuccessful;
    case 'REJECTED':
      return localizations.depositStatusRejected;
    case 'COMPLETION_PENDING':
      return localizations.depositStatusProcessing;
    case 'PENDING':
      return localizations.depositStatusProcessing;
    default:
      return localizations.depositStatusProcessing;
  }
}

String depositClaimStatusDescription(
  AppLocalizations localizations,
  DepositClaim deposit,
) {
  switch (deposit.status) {
    case 'APPROVED':
      return localizations.depositStatusApprovedDescription;
    case 'REJECTED':
      return localizations.depositStatusRejectedDescription;
    case 'COMPLETION_PENDING':
      return localizations.depositStatusAwaitingFinalApprovalDescription;
    case 'PENDING':
      return deposit.paymentProgress == 'ADDITIONAL_REVIEW_REQUIRED'
          ? localizations.depositStatusAdditionalReviewDescription
          : deposit.paymentProgress == 'PAYMENT_MATCHED' ||
                deposit.verificationMode == 'SMS_ASSISTED'
          ? localizations.depositStatusMatchedDescription
          : localizations.depositStatusWaitingDescription;
    default:
      return localizations.depositStatusWaitingDescription;
  }
}

String walletTransactionDisplayLabel(
  AppLocalizations localizations,
  WalletTransaction entry, {
  int ticketCount = 1,
}) {
  final metadata = _metadata(entry.metadataJson);
  switch (entry.transactionType) {
    case 'TICKET_PURCHASE_DEBIT':
      final gameName = entry.note?.trim();
      if (ticketCount > 1 && gameName != null && gameName.isNotEmpty) {
        return localizations.ticketsPurchasedForGame(ticketCount, gameName);
      }
      if (ticketCount > 1) {
        return localizations.ticketsPurchasedCount(ticketCount);
      }
      return gameName == null ||
              gameName.isEmpty ||
              gameName == 'Bingo ticket purchase'
          ? localizations.ticketPurchaseTransactionLabel
          : '${localizations.ticketPurchasedForLabel} $gameName';
    case 'WALLET_TRANSFER_DEBIT':
      return _withCounterparty(
        localizations.walletTransferToLabel,
        metadata['recipientName'] ?? metadata['recipientPhone'],
      );
    case 'WALLET_TRANSFER_CREDIT':
      return _withCounterparty(
        localizations.walletTransferFromLabel,
        metadata['senderName'] ?? metadata['senderPhone'],
      );
    case 'DEPOSIT_CREDIT':
      final provider = metadata['providerName'];
      if (provider != null && provider.isNotEmpty) {
        return '${localizations.depositFromLabel} $provider';
      }
      final note = entry.note?.trim() ?? '';
      final providerPrefix = note.startsWith('Deposit from ')
          ? 'Deposit from '
          : note.startsWith('Simulated QA deposit from ')
          ? 'Simulated QA deposit from '
          : null;
      if (providerPrefix != null) {
        return '${localizations.depositFromLabel} ${note.substring(providerPrefix.length)}';
      }
      if (note.toLowerCase().contains('telebirr')) {
        return '${localizations.depositFromLabel} Telebirr';
      }
      return localizations.depositTransactionLabel;
    default:
      return walletTransactionTypeLabel(localizations, entry.transactionType);
  }
}

class WalletTransactionDisplayGroup {
  const WalletTransactionDisplayGroup({
    required this.transaction,
    required this.amount,
    required this.ticketCount,
  });

  final WalletTransaction transaction;
  final String amount;
  final int ticketCount;
}

List<WalletTransactionDisplayGroup> groupWalletTransactions(
  List<WalletTransaction> transactions,
) {
  final byBatch = <String, List<WalletTransaction>>{};
  final expectedCounts = <String, int>{};
  for (final transaction in transactions) {
    final metadata = _metadata(transaction.metadataJson);
    final batchId = metadata['ticketPurchaseBatchId'];
    if (batchId == null || batchId.isEmpty) continue;
    byBatch.putIfAbsent(batchId, () => []).add(transaction);
    expectedCounts[batchId] = int.tryParse(metadata['ticketCount'] ?? '') ?? 1;
  }

  final emittedBatches = <String>{};
  final grouped = <WalletTransactionDisplayGroup>[];
  for (final transaction in transactions) {
    final batchId = _metadata(
      transaction.metadataJson,
    )['ticketPurchaseBatchId'];
    if (batchId == null || batchId.isEmpty) {
      grouped.add(
        WalletTransactionDisplayGroup(
          transaction: transaction,
          amount: transaction.amount,
          ticketCount: 1,
        ),
      );
      continue;
    }

    final batch = byBatch[batchId]!;
    final expectedCount = expectedCounts[batchId] ?? 1;
    if (batch.length != expectedCount) {
      // A batch split across API pages stays as individual rows instead of
      // showing an incomplete total.
      grouped.add(
        WalletTransactionDisplayGroup(
          transaction: transaction,
          amount: transaction.amount,
          ticketCount: 1,
        ),
      );
      continue;
    }
    final amountMinor = batch.fold<BigInt?>(BigInt.zero, (total, item) {
      final itemMinor = parseAmountMinorUnits(item.amount);
      return total == null || itemMinor == null ? null : total + itemMinor;
    });
    if (amountMinor == null) {
      grouped.add(
        WalletTransactionDisplayGroup(
          transaction: transaction,
          amount: transaction.amount,
          ticketCount: 1,
        ),
      );
      continue;
    }
    if (!emittedBatches.add(batchId)) continue;
    grouped.add(
      WalletTransactionDisplayGroup(
        transaction: transaction,
        amount: minorUnitsToAmount(amountMinor),
        ticketCount: expectedCount,
      ),
    );
  }
  return grouped;
}

Map<String, String> _metadata(String? json) {
  if (json == null || json.isEmpty) return const {};
  try {
    final decoded = jsonDecode(json);
    if (decoded is! Map) return const {};
    return decoded.map(
      (key, value) => MapEntry(key.toString(), value.toString()),
    );
  } on FormatException {
    return const {};
  }
}

String _withCounterparty(String prefix, String? name) =>
    name == null || name.trim().isEmpty ? prefix : '$prefix ${name.trim()}';

String walletTransactionCampaignName(
  AppLocalizations localizations,
  String transactionType,
  String? note,
) {
  if (!transactionType.endsWith('_REWARD_CREDIT')) {
    return walletTransactionTypeLabel(localizations, transactionType);
  }
  final campaignName = note?.split(RegExp(r'\s+[—–-]\s+')).first.trim();
  return campaignName == null || campaignName.isEmpty
      ? walletTransactionTypeLabel(localizations, transactionType)
      : campaignName;
}

bool isWalletCampaignReward(String transactionType) =>
    transactionType.endsWith('_REWARD_CREDIT');
