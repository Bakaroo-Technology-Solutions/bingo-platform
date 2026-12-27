import 'dart:convert';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:bingo_player/src/features/wallet/presentation/wallet_transaction_labels.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter/widgets.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('deposit statuses expose only processing, successful, or rejected', () {
    DepositClaim depositWithStatus(String status) =>
        DepositClaim.fromJson({'status': status});

    expect(depositWithStatus('PENDING').displayStatus, 'PROCESSING');
    expect(
      depositWithStatus('AWAITING_VERIFICATION').displayStatus,
      'PROCESSING',
    );
    expect(depositWithStatus('VERIFIED').displayStatus, 'PROCESSING');
    expect(
      depositWithStatus('VERIFICATION_EXCEPTION').displayStatus,
      'PROCESSING',
    );
    expect(depositWithStatus('APPROVED').displayStatus, 'SUCCESSFUL');
    expect(depositWithStatus('REJECTED').displayStatus, 'REJECTED');
  });

  test(
    'deposit history labels the backend lifecycle in every player locale',
    () async {
      DepositClaim claim(
        String status, {
        String verificationMode = 'MANUAL',
        String paymentProgress = 'WAITING_FOR_PAYMENT',
      }) => DepositClaim.fromJson({
        'status': status,
        'verificationMode': verificationMode,
        'paymentProgress': paymentProgress,
      });
      final smsMatched = claim('PENDING', verificationMode: 'SMS_ASSISTED');
      final reviewRequired = claim(
        'PENDING',
        paymentProgress: 'ADDITIONAL_REVIEW_REQUIRED',
      );

      for (final locale in const [Locale('en'), Locale('am'), Locale('ti')]) {
        final localizations = await AppLocalizations.delegate.load(locale);

        expect(
          depositClaimStatusLabel(localizations, claim('PENDING')),
          localizations.depositStatusProcessing,
        );
        expect(
          depositClaimStatusLabel(localizations, smsMatched),
          localizations.depositStatusProcessing,
        );
        expect(
          depositClaimStatusDescription(localizations, smsMatched),
          localizations.depositStatusMatchedDescription,
        );
        expect(
          depositClaimStatusLabel(localizations, reviewRequired),
          localizations.depositStatusProcessing,
        );
        expect(
          depositClaimStatusDescription(localizations, reviewRequired),
          localizations.depositStatusAdditionalReviewDescription,
        );
        expect(
          depositClaimStatusLabel(localizations, claim('COMPLETION_PENDING')),
          localizations.depositStatusProcessing,
        );
        expect(
          depositClaimStatusDescription(
            localizations,
            claim('COMPLETION_PENDING'),
          ),
          localizations.depositStatusAwaitingFinalApprovalDescription,
        );
        expect(
          depositClaimStatusLabel(localizations, claim('APPROVED')),
          localizations.depositStatusSuccessful,
        );
        expect(
          depositClaimStatusLabel(localizations, claim('REJECTED')),
          localizations.depositStatusRejected,
        );
      }
    },
  );

  test('campaign credit transaction labels are localized in English', () async {
    final localizations = await AppLocalizations.delegate.load(
      const Locale('en'),
    );

    expect(
      walletTransactionTypeLabel(localizations, 'SIGNUP_REWARD_CREDIT'),
      'Signup reward',
    );
    expect(
      walletTransactionTypeLabel(localizations, 'PROMOTIONAL_REWARD_CREDIT'),
      'Promotional reward',
    );
    expect(
      walletTransactionCampaignName(
        localizations,
        'PROMOTIONAL_REWARD_CREDIT',
        'Referral reward – This is a reward from the first time registered players',
      ),
      'Referral reward',
    );
  });

  test(
    'cancelled ticket refunds are labeled as refunds in player history',
    () async {
      final localizations = await AppLocalizations.delegate.load(
        const Locale('en'),
      );

      expect(
        walletTransactionDisplayLabel(
          localizations,
          WalletTransaction.fromJson({
            'transactionType': 'TICKET_REFUND_CREDIT',
            'amount': 100,
            'currency': 'ETB',
            'createdAt': '2026-12-07T21:00:00Z',
          }),
        ),
        'Ticket refund',
      );
    },
  );

  test('ticket purchase batches sum exact decimal amounts', () {
    WalletTransaction transaction(int id, String amount) =>
        WalletTransaction.fromJson({
          'id': id,
          'transactionType': 'TICKET_PURCHASE_DEBIT',
          'amountExact': amount,
          'currency': 'ETB',
          'metadataJson': jsonEncode({
            'ticketPurchaseBatchId': 'batch-1',
            'ticketCount': 2,
          }),
          'createdAt': '2026-12-07T21:00:00Z',
        });

    final groups = groupWalletTransactions([
      transaction(1, '0.10'),
      transaction(2, '0.20'),
    ]);

    expect(groups, hasLength(1));
    expect(groups.single.amount, '0.30');
    expect(groups.single.ticketCount, 2);
  });

  test('campaign credit transaction labels are localized in Amharic', () async {
    final localizations = await AppLocalizations.delegate.load(
      const Locale('am'),
    );

    expect(
      walletTransactionTypeLabel(localizations, 'SIGNUP_REWARD_CREDIT'),
      'የምዝገባ ሽልማት',
    );
    expect(
      walletTransactionTypeLabel(localizations, 'PROMOTIONAL_REWARD_CREDIT'),
      'የዘመቻ ሽልማት',
    );
  });
}
