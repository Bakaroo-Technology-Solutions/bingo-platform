import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:bingo_player/src/features/wallet/presentation/wallet_transaction_labels.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter/widgets.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('deposit statuses show only pending, approved, or rejected', () {
    DepositClaim depositWithStatus(String status) =>
        DepositClaim.fromJson({'status': status});

    expect(depositWithStatus('PENDING').displayStatus, 'PENDING');
    expect(depositWithStatus('AWAITING_VERIFICATION').displayStatus, 'PENDING');
    expect(depositWithStatus('VERIFIED').displayStatus, 'PENDING');
    expect(
      depositWithStatus('VERIFICATION_EXCEPTION').displayStatus,
      'PENDING',
    );
    expect(depositWithStatus('APPROVED').displayStatus, 'APPROVED');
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
          localizations.depositStatusWaitingForPayment,
        );
        expect(
          depositClaimStatusLabel(localizations, smsMatched),
          localizations.depositStatusPaymentMatched,
        );
        expect(
          depositClaimStatusDescription(localizations, smsMatched),
          localizations.depositStatusMatchedDescription,
        );
        expect(
          depositClaimStatusLabel(localizations, reviewRequired),
          localizations.depositStatusAdditionalReview,
        );
        expect(
          depositClaimStatusDescription(localizations, reviewRequired),
          localizations.depositStatusAdditionalReviewDescription,
        );
        expect(
          depositClaimStatusLabel(localizations, claim('COMPLETION_PENDING')),
          localizations.depositStatusAwaitingFinalApproval,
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
          localizations.depositStatusApproved,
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
