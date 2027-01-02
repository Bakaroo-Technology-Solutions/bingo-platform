import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/storage/session_storage.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/player_content/presentation/notification_providers.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_api.dart';
import 'package:bingo_player/src/features/wallet/data/pending_wallet_mutation_storage.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_repository.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:bingo_player/src/features/wallet/presentation/wallet_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  testWidgets('wallet starts with hidden balances and can reveal them', (
    tester,
  ) async {
    SharedPreferences.setMockInitialValues({'player.hideBalances': false});
    final repository = _DepositRepository();
    _setTestViewport(tester);
    await tester.pumpWidget(_app(repository, initialTab: 0));
    await tester.pumpAndSettle();

    expect(find.text('••••'), findsNWidgets(3));
    await tester.tap(find.byTooltip('Show balances'));
    await tester.pumpAndSettle();
    expect(find.text('••••'), findsNothing);
    expect(find.byTooltip('Hide balances'), findsOneWidget);
  });

  test('parses the backend provider code for a receiving account', () {
    final account = DepositReceivingAccount.fromJson({
      'id': 21,
      'paymentProviderCode': 'TELEBIRR',
      'bankName': 'Telebirr',
      'accountNumber': '0914708903',
      'accountHolderName': 'Sunset Bingo',
      'currency': 'ETB',
    });

    expect(account.paymentProviderCode, 'TELEBIRR');
  });

  testWidgets('refreshes the wallet balance after a claim notification', (
    tester,
  ) async {
    final repository = _DepositRepository();
    var depositReads = 0;
    _setTestViewport(tester);
    await tester.pumpWidget(
      _app(
        repository,
        depositPage: (page) {
          depositReads++;
          return _emptyPage<DepositClaim>(page);
        },
      ),
    );
    await tester.pumpAndSettle();
    final initialBalanceReads = repository.balanceCalls;
    final initialDepositReads = depositReads;
    final container = ProviderScope.containerOf(
      tester.element(find.byType(WalletScreen)),
    );
    final userId = container
        .read(authSessionControllerProvider)
        .session!
        .user
        .id;

    container
        .read(notificationRealtimeEventProvider.notifier)
        .state = NotificationRealtimeEvent(
      userId: userId,
      type: 'NOTIFICATION_CREATED',
      notificationId: 900,
      unreadCount: 1,
      sequence: 1,
    );
    await tester.pump();
    await tester.pumpAndSettle();

    expect(repository.balanceCalls, greaterThan(initialBalanceReads));
    expect(depositReads, greaterThan(initialDepositReads));
  });

  testWidgets('refreshes wallet and deposit state when the app resumes', (
    tester,
  ) async {
    final repository = _DepositRepository();
    var depositReads = 0;
    _setTestViewport(tester);
    await tester.pumpWidget(
      _app(
        repository,
        depositPage: (page) {
          depositReads++;
          return _emptyPage<DepositClaim>(page);
        },
      ),
    );
    await tester.pumpAndSettle();
    final initialBalanceReads = repository.balanceCalls;
    final initialDepositReads = depositReads;

    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
    await tester.pump();
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();

    expect(repository.balanceCalls, greaterThan(initialBalanceReads));
    expect(depositReads, greaterThan(initialDepositReads));
  });

  testWidgets(
    'shows matched and approved deposits as distinct lifecycle states',
    (tester) async {
      final repository = _DepositRepository();
      final matched = DepositClaim(
        id: 1,
        operationId: 'deposit-matched',
        playerId: 7,
        submittedCashAmount: '25',
        currency: 'ETB',
        conversionRateSnapshot: '1',
        calculatedCreditAmount: '25',
        normalizedTelebirrReference: 'AB••23',
        status: 'PENDING',
        verificationMode: 'SMS_ASSISTED',
        submittedAt: DateTime.utc(2026, 12, 20, 12),
      );
      final approved = DepositClaim(
        id: 2,
        operationId: 'deposit-approved',
        playerId: 7,
        submittedCashAmount: '50',
        currency: 'ETB',
        conversionRateSnapshot: '1',
        calculatedCreditAmount: '50',
        normalizedTelebirrReference: 'CD••45',
        status: 'APPROVED',
        submittedAt: DateTime.utc(2026, 12, 20, 13),
      );
      _setTestViewport(tester);
      await tester.pumpWidget(
        _app(
          repository,
          depositPage: (page) => PageResult(
            content: [matched, approved],
            page: page,
            size: 10,
            totalElements: 2,
            totalPages: 1,
            first: true,
            last: true,
          ),
        ),
      );
      await tester.pumpAndSettle();
      final localizations = AppLocalizations.of(
        tester.element(find.byType(WalletScreen)),
      )!;

      expect(find.text(localizations.depositStatusProcessing), findsOneWidget);
      expect(
        find.textContaining(localizations.depositStatusMatchedDescription),
        findsOneWidget,
      );
      expect(find.text(localizations.depositStatusSuccessful), findsOneWidget);
      expect(
        find.textContaining(localizations.depositStatusApprovedDescription),
        findsOneWidget,
      );
      expect(find.byTooltip(localizations.refresh), findsOneWidget);
    },
  );

  testWidgets(
    'shows deposit instructions and offers SMS or manual deposit entry',
    (tester) async {
      final repository = _DepositRepository()
        ..receivingAccounts = const [
          DepositReceivingAccount(
            id: 21,
            paymentProviderCode: 'TELEBIRR',
            bankName: 'Telebirr',
            accountNumber: '0914708903',
            accountHolderName: 'Ephrem Tesfaye',
            currency: 'ETB',
          ),
          DepositReceivingAccount(
            id: 22,
            paymentProviderCode: 'CBE_BIRR',
            bankName: 'Telebirr',
            accountNumber: '1234567890',
            accountHolderName: 'Not shown',
            currency: 'ETB',
          ),
        ];
      final copiedNumbers = <String>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        SystemChannels.platform,
        (call) async {
          if (call.method == 'Clipboard.setData') {
            copiedNumbers.add(
              (call.arguments as Map<dynamic, dynamic>)['text'] as String,
            );
          }
          return null;
        },
      );
      addTearDown(
        () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          SystemChannels.platform,
          null,
        ),
      );

      _setTestViewport(tester);
      await tester.pumpWidget(_app(repository));
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-deposit-form-button')),
      );
      await tester.pumpAndSettle();

      expect(find.textContaining('Bingo 10:20 Deposit'), findsNothing);
      expect(find.text('Pay with Telebirr'), findsOneWidget);
      expect(find.text('Submit Payment Details'), findsOneWidget);
      expect(find.text('Your phone number'), findsNothing);
      expect(
        find.byKey(const ValueKey('deposit-phone-number-field')),
        findsNothing,
      );
      expect(find.text('Paste Telebirr SMS'), findsOneWidget);
      expect(find.text('Enter manually'), findsOneWidget);
      expect(
        find.byKey(const ValueKey('deposit-payer-phone-field')),
        findsNothing,
      );
      expect(find.text('Submit Deposit'), findsOneWidget);
      expect(find.text('0914708903 (Ephrem)'), findsOneWidget);
      expect(find.text('1234567890 (Not)'), findsNothing);
      await tester.tap(find.byTooltip('Copy phone number'));
      await tester.pumpAndSettle();

      expect(copiedNumbers, ['0914708903']);
      expect(find.text('Telebirr number copied.'), findsOneWidget);
    },
  );

  testWidgets(
    'lists and copies receiving accounts without requiring account selection',
    (tester) async {
      final repository = _DepositRepository()
        ..receivingAccounts = const [
          DepositReceivingAccount(
            id: 21,
            paymentProviderCode: 'TELEBIRR',
            bankName: 'Telebirr',
            accountNumber: '0914708903',
            accountHolderName: 'Ephrem Tesfaye',
            currency: 'ETB',
          ),
          DepositReceivingAccount(
            id: 22,
            paymentProviderCode: 'TELEBIRR',
            bankName: 'Telebirr',
            accountNumber: '0914708904',
            accountHolderName: 'Marta Ali',
            currency: 'ETB',
          ),
        ];
      final copiedNumbers = <String>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        SystemChannels.platform,
        (call) async {
          if (call.method == 'Clipboard.setData') {
            copiedNumbers.add(
              (call.arguments as Map<dynamic, dynamic>)['text'] as String,
            );
          }
          return null;
        },
      );
      addTearDown(
        () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          SystemChannels.platform,
          null,
        ),
      );
      _setTestViewport(tester);
      await tester.pumpWidget(_app(repository));
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-deposit-form-button')),
      );
      await tester.pumpAndSettle();

      expect(find.byType(DropdownButtonFormField<int>), findsNothing);
      expect(
        find.byKey(const ValueKey('telebirr-recipient-21')),
        findsOneWidget,
      );
      expect(
        find.byKey(const ValueKey('telebirr-recipient-22')),
        findsOneWidget,
      );
      expect(find.byType(Radio<int>), findsNothing);
      await tester.tap(find.byKey(const ValueKey('telebirr-copy-22')));
      await tester.pumpAndSettle();
      expect(copiedNumbers, ['0914708904']);

      await tester.enterText(
        find.byKey(const ValueKey('deposit-amount-field')),
        '5.25',
      );
      await tester.enterText(
        find.byKey(const ValueKey('deposit-reference-field')),
        'TBR-SELECTED',
      );
      final submit = find.byKey(
        const ValueKey('wallet-confirm-deposit-button'),
      );
      await tester.ensureVisible(submit);
      await tester.tap(submit);
      await tester.pumpAndSettle();

      expect(repository.calls, 1);
      expect(repository.requests.single.receivingBankAccountId, isNull);
      expect(repository.requests.single.payerPhoneNumber, isNull);
      expect(
        repository.requests.single.toJson().containsKey('payerPhoneNumber'),
        isFalse,
      );
      expect(repository.requests.single.recipientAccountSuffix, isNull);
      expect(repository.requests.single.playerTransactionAt, isNull);
      expect(repository.requests.single.submissionMethod, 'MANUAL');
    },
  );

  testWidgets(
    'submits parsed recipient suffix and provider time as support data',
    (tester) async {
      final repository = _DepositRepository();
      _setTestViewport(tester);
      await tester.pumpWidget(_app(repository));
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-deposit-form-button')),
      );
      await tester.pumpAndSettle();
      await tester.enterText(
        find.byKey(const ValueKey('deposit-sms-paste-area')),
        '''
You have transferred ETB 25.00 to Sunset Bingo
(2519****8903) on 01/01/2026 10:20:30. Your transaction number is TBR-SUPPORT-123.
''',
      );
      final extract = find.byKey(const ValueKey('deposit-sms-extract-button'));
      await tester.ensureVisible(extract);
      await tester.tap(extract);
      await tester.pumpAndSettle();

      final submit = find.byKey(
        const ValueKey('wallet-confirm-deposit-button'),
      );
      await tester.ensureVisible(submit);
      await tester.tap(submit);
      await tester.pumpAndSettle();

      final request = repository.requests.single;
      expect(request.submittedCashAmount, '25.00');
      expect(request.telebirrReference, 'TBR-SUPPORT-123');
      expect(request.recipientAccountSuffix, '8903');
      expect(request.playerTransactionAt, DateTime.utc(2026, 1, 1, 7, 20, 30));
      expect(request.submissionMethod, 'SMS_PASTE');
      expect(
        request.toJson().values,
        isNot(contains(contains('Sunset Bingo'))),
      );
    },
  );

  testWidgets(
    'extracts pasted SMS fields, clears the message, and treats edits as manual claims',
    (tester) async {
      final repository = _DepositRepository();
      _setTestViewport(tester);
      await tester.pumpWidget(_app(repository));
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-deposit-form-button')),
      );
      await tester.pumpAndSettle();

      const sms = '''
Dear Sender Name
You have transferred ETB 25.00 to Sunset Bingo (0914708903) on 01/01/2026 10:20:30. Your transaction number is TBR-123-ABC.
The service fee is ETB 1.00 and 15% VAT on the service fee is ETB 0.15.
Your current E-Money Account balance is ETB 500.00.
To download your payment information please click this link : https://example.invalid/receipt
Thank you for using telebirr
Ethio telecom
''';
      await tester.enterText(
        find.byKey(const ValueKey('deposit-sms-paste-area')),
        sms,
      );
      final extract = find.byKey(const ValueKey('deposit-sms-extract-button'));
      await tester.ensureVisible(extract);
      await tester.tap(extract);
      await tester.pumpAndSettle();

      final smsInput = tester.widget<TextField>(
        find.byKey(const ValueKey('deposit-sms-paste-area')),
      );
      expect(smsInput.controller!.text, isEmpty);
      expect(
        tester
            .widget<TextFormField>(
              find.byKey(const ValueKey('deposit-amount-field')),
            )
            .controller!
            .text,
        '25.00',
      );
      expect(
        tester
            .widget<TextFormField>(
              find.byKey(const ValueKey('deposit-reference-field')),
            )
            .controller!
            .text,
        'TBR-123-ABC',
      );

      await tester.enterText(
        find.byKey(const ValueKey('deposit-amount-field')),
        '30.00',
      );
      await tester.enterText(
        find.byKey(const ValueKey('deposit-reference-field')),
        'TBR-MANUAL',
      );
      final localizations = AppLocalizations.of(
        tester.element(find.byType(DepositSubmissionScreen)),
      )!;
      expect(find.text(localizations.depositSmsEditedManual), findsOneWidget);

      final submit = find.byKey(
        const ValueKey('wallet-confirm-deposit-button'),
      );
      await tester.ensureVisible(submit);
      await tester.tap(submit);
      await tester.pumpAndSettle();

      expect(repository.calls, 1);
      expect(repository.requests.single.submittedCashAmount, '30.00');
      expect(repository.requests.single.telebirrReference, 'TBR-MANUAL');
      expect(repository.requests.single.submissionMethod, 'MANUAL');
      expect(
        repository.requests.single.toJson().containsKey('payerPhoneNumber'),
        isFalse,
      );
    },
  );

  testWidgets('offers manual entry when the pasted SMS cannot be parsed', (
    tester,
  ) async {
    final repository = _DepositRepository();
    _setTestViewport(tester);
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    await tester.tap(
      find.byKey(const ValueKey('wallet-open-deposit-form-button')),
    );
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('deposit-sms-paste-area')),
      'This is not a Telebirr confirmation.',
    );
    final extract = find.byKey(const ValueKey('deposit-sms-extract-button'));
    await tester.ensureVisible(extract);
    await tester.tap(extract);
    await tester.pumpAndSettle();

    final localizations = AppLocalizations.of(
      tester.element(find.byType(DepositSubmissionScreen)),
    )!;
    expect(find.text(localizations.depositSmsParsingFailed), findsOneWidget);
    await tester.enterText(
      find.byKey(const ValueKey('deposit-amount-field')),
      '12.50',
    );
    await tester.enterText(
      find.byKey(const ValueKey('deposit-reference-field')),
      'TBR-MANUAL',
    );
    final submit = find.byKey(const ValueKey('wallet-confirm-deposit-button'));
    await tester.ensureVisible(submit);
    await tester.tap(submit);
    await tester.pumpAndSettle();

    expect(repository.calls, 1);
    expect(repository.requests.single.submittedCashAmount, '12.50');
    expect(repository.requests.single.telebirrReference, 'TBR-MANUAL');
  });

  testWidgets('renders transaction history with pagination controls', (
    tester,
  ) async {
    final repository = _DepositRepository();
    final requestedPages = <int>[];
    PageResult<WalletTransaction> transactions(int page) {
      requestedPages.add(page);
      final content = page == 0
          ? List.generate(
              10,
              (index) => WalletTransaction(
                id: index + 1,
                operationId: 'transaction-${index + 1}',
                transactionType: index.isEven
                    ? 'DEPOSIT_CREDIT'
                    : 'TRANSFER_DEBIT',
                amount: '${index + 1}',
                balanceBefore: '$index',
                balanceAfter: '${index + 1}',
                currency: 'ETB',
                createdAt: DateTime.utc(2026, 1, index + 1),
                note: index == 0 ? 'campaign reward' : null,
              ),
            )
          : <WalletTransaction>[];
      return PageResult(
        content: content,
        page: page,
        size: 10,
        totalElements: 11,
        totalPages: 2,
        first: page == 0,
        last: page == 1,
      );
    }

    _setTestViewport(tester);
    await tester.pumpWidget(
      _app(repository, initialTab: 0, transactionPage: transactions),
    );
    await tester.pumpAndSettle();

    expect(find.textContaining('1 ETB'), findsOneWidget);
    expect(find.textContaining('1/2'), findsOneWidget);
    final localizations = AppLocalizations.of(
      tester.element(find.byType(WalletScreen)),
    )!;
    final next = tester.widget<TextButton>(
      find.widgetWithText(TextButton, localizations.next),
    );
    final previous = tester.widget<TextButton>(
      find.widgetWithText(TextButton, localizations.previous),
    );
    expect(next.onPressed, isNotNull);
    expect(previous.onPressed, isNull);
    expect(requestedPages, contains(0));
  });

  testWidgets('validates before API call and retains key for unknown retry', (
    tester,
  ) async {
    final repository = _DepositRepository();
    _setTestViewport(tester);
    await tester.pumpWidget(_app(repository));
    await tester.pumpAndSettle();
    await tester.tap(
      find.byKey(const ValueKey('wallet-open-deposit-form-button')),
    );
    await tester.pumpAndSettle();
    expect(
      find.byKey(const ValueKey('wallet-deposit-submission-screen')),
      findsOneWidget,
    );
    expect(
      find.textContaining('Use the exact player reference.'),
      findsOneWidget,
    );
    expect(find.text('Between 1 and 1,000 ETB'), findsOneWidget);

    await tester.enterText(
      find.byKey(const ValueKey('deposit-amount-field')),
      '0',
    );
    await tester.enterText(
      find.byKey(const ValueKey('deposit-reference-field')),
      '---',
    );
    final confirmButton = find.byKey(
      const ValueKey('wallet-confirm-deposit-button'),
    );
    expect(tester.widget<FilledButton>(confirmButton).onPressed, isNotNull);
    expect(
      find.text(
        'No receiving bank account is currently available for deposits.',
      ),
      findsNothing,
    );
    await tester.ensureVisible(confirmButton);
    await tester.tap(confirmButton);
    await tester.pumpAndSettle();
    expect(repository.calls, 0);

    await tester.enterText(
      find.byKey(const ValueKey('deposit-amount-field')),
      '5.25',
    );
    await tester.enterText(
      find.byKey(const ValueKey('deposit-reference-field')),
      'TBR-123',
    );
    await tester.ensureVisible(confirmButton);
    await tester.tap(confirmButton);
    await tester.pumpAndSettle();
    expect(repository.calls, 1);
    expect(
      find.textContaining('couldn’t confirm the transaction status'),
      findsOneWidget,
    );

    await tester.ensureVisible(confirmButton);
    await tester.tap(confirmButton);
    await tester.pumpAndSettle();
    expect(repository.calls, 2);
    expect(repository.keys.first, isNotEmpty);
    expect(repository.keys[1], repository.keys[0]);
    expect(repository.requests[0].submittedCashAmount, '5.25');
    expect(repository.requests[0].telebirrReference, 'TBR-123');
    expect(repository.requests[0].receivingBankAccountId, isNull);
    expect(
      find.byKey(const ValueKey('wallet-deposit-submission-screen')),
      findsNothing,
    );
    expect(
      find.byKey(const ValueKey('wallet-open-deposit-form-button')),
      findsOneWidget,
    );
  });

  testWidgets(
    'does not show success twice when clearing the confirmed retry record fails',
    (tester) async {
      final repository = _DepositRepository()..succeedFirstCall = true;
      final storage = _MemoryPendingWalletMutationStorage()
        ..failNextDepositClear = true;
      _setTestViewport(tester);
      await tester.pumpWidget(_app(repository, mutationStorage: storage));
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-deposit-form-button')),
      );
      await tester.pumpAndSettle();
      await tester.enterText(
        find.byKey(const ValueKey('deposit-amount-field')),
        '5.25',
      );
      await tester.enterText(
        find.byKey(const ValueKey('deposit-reference-field')),
        'TBR-CLEAR-RETRY',
      );
      final confirm = find.byKey(
        const ValueKey('wallet-confirm-deposit-button'),
      );
      await tester.ensureVisible(confirm);
      await tester.tap(confirm);
      await tester.pumpAndSettle();

      final localizations = AppLocalizations.of(
        tester.element(find.byType(DepositSubmissionScreen)),
      )!;
      expect(find.text(localizations.walletPendingClearError), findsOneWidget);
      expect(await storage.readDeposit(7), isNotNull);
      expect(
        find.byKey(const ValueKey('wallet-deposit-submission-screen')),
        findsOneWidget,
      );
      expect(find.text(localizations.depositSubmissionReceived), findsNothing);
      expect(tester.takeException(), isA<StateError>());

      await tester.ensureVisible(confirm);
      await tester.tap(confirm);
      await tester.pumpAndSettle();

      expect(repository.calls, 2);
      expect(repository.keys[1], repository.keys[0]);
      expect(await storage.readDeposit(7), isNull);
      expect(
        find.byKey(const ValueKey('wallet-deposit-submission-screen')),
        findsNothing,
      );
      expect(
        find.text(localizations.depositSubmissionReceived),
        findsOneWidget,
      );
    },
  );

  testWidgets(
    'restores a pending deposit with its original key after restart',
    (tester) async {
      final repository = _DepositRepository();
      final storage = _MemoryPendingWalletMutationStorage();
      _setTestViewport(tester);
      await tester.pumpWidget(_app(repository, mutationStorage: storage));
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-deposit-form-button')),
      );
      await tester.pumpAndSettle();
      await tester.enterText(
        find.byKey(const ValueKey('deposit-amount-field')),
        '5.25',
      );
      await tester.enterText(
        find.byKey(const ValueKey('deposit-reference-field')),
        'TBR-RESTART',
      );
      final confirm = find.byKey(
        const ValueKey('wallet-confirm-deposit-button'),
      );
      await tester.ensureVisible(confirm);
      await tester.tap(confirm);
      await tester.pumpAndSettle();

      final pending = await storage.readDeposit(7);
      expect(pending, isNotNull);
      expect(repository.calls, 1);
      expect(
        find.textContaining('couldn’t confirm the transaction status'),
        findsOneWidget,
      );

      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pump();
      await tester.pumpWidget(_app(repository, mutationStorage: storage));
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-deposit-form-button')),
      );
      await tester.pumpAndSettle();

      expect(
        tester
            .widget<TextFormField>(
              find.byKey(const ValueKey('deposit-amount-field')),
            )
            .controller!
            .text,
        '5.25',
      );
      await tester.ensureVisible(confirm);
      await tester.tap(confirm);
      await tester.pumpAndSettle();

      expect(repository.calls, 2);
      expect(repository.keys[1], pending!.idempotencyKey);
      expect(repository.requests[1].toJson(), repository.requests[0].toJson());
      expect(await storage.readDeposit(7), isNull);
    },
  );

  testWidgets(
    'restores a pending transfer with its original key after restart',
    (tester) async {
      final repository = _TransferRepository();
      final storage = _MemoryPendingWalletMutationStorage();
      _setTestViewport(tester);
      await tester.pumpWidget(
        _app(repository, initialTab: 2, mutationStorage: storage),
      );
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-transfer-form-button')),
      );
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField).first, '251911000099');
      await tester.enterText(find.byType(TextField).at(1), '10');
      final submit = find.byKey(
        const ValueKey('wallet-submit-transfer-button'),
      );
      await tester.tap(
        find.text(
          AppLocalizations.of(
            tester.element(find.byType(TransferSubmissionScreen)),
          )!.lookupRecipient,
        ),
      );
      await tester.pumpAndSettle();
      await tester.tap(submit);
      await tester.pumpAndSettle();
      await tester.tap(
        find.text(
          AppLocalizations.of(
            tester.element(find.byType(TransferSubmissionScreen)),
          )!.confirm,
        ),
      );
      await tester.pumpAndSettle();

      final pending = await storage.readTransfer(7);
      expect(pending, isNotNull);
      expect(repository.calls, 1);

      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pump();
      await tester.pumpWidget(
        _app(repository, initialTab: 2, mutationStorage: storage),
      );
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-transfer-form-button')),
      );
      await tester.pumpAndSettle();
      expect(find.text('Recipient'), findsOneWidget);
      await tester.tap(submit);
      await tester.pumpAndSettle();
      await tester.tap(
        find.text(
          AppLocalizations.of(
            tester.element(find.byType(TransferSubmissionScreen)),
          )!.confirm,
        ),
      );
      await tester.pumpAndSettle();

      expect(repository.calls, 2);
      expect(repository.keys[1], pending!.idempotencyKey);
      expect(repository.requests[1].toJson(), repository.requests[0].toJson());
      expect(await storage.readTransfer(7), isNull);
    },
  );

  testWidgets('does not reuse transfer details after pending-save failure', (
    tester,
  ) async {
    final repository = _TransferRepository();
    final storage = _MemoryPendingWalletMutationStorage()
      ..failNextTransferWrite = true;
    _setTestViewport(tester);
    await tester.pumpWidget(
      _app(repository, initialTab: 2, mutationStorage: storage),
    );
    await tester.pumpAndSettle();
    await tester.tap(
      find.byKey(const ValueKey('wallet-open-transfer-form-button')),
    );
    await tester.pumpAndSettle();

    final localizations = AppLocalizations.of(
      tester.element(find.byType(TransferSubmissionScreen)),
    )!;
    await tester.enterText(find.byType(TextField).first, '251911000099');
    await tester.enterText(find.byType(TextField).at(1), '10');
    await tester.tap(find.text(localizations.lookupRecipient));
    await tester.pumpAndSettle();
    await tester.tap(
      find.byKey(const ValueKey('wallet-submit-transfer-button')),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text(localizations.confirm));
    await tester.pumpAndSettle();

    expect(repository.calls, 0);
    expect(await storage.readTransfer(7), isNull);

    await tester.enterText(find.byType(TextField).first, '251911000088');
    await tester.enterText(find.byType(TextField).at(1), '20');
    await tester.tap(find.text(localizations.lookupRecipient));
    await tester.pumpAndSettle();
    await tester.tap(
      find.byKey(const ValueKey('wallet-submit-transfer-button')),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text(localizations.confirm));
    await tester.pumpAndSettle();

    expect(repository.calls, 1);
    expect(repository.requests.single.recipientPhoneNumber, '251911000088');
    expect(repository.requests.single.amount, '20');
  });

  testWidgets('deposit field validation is localized in Amharic', (
    tester,
  ) async {
    _setTestViewport(tester);
    await tester.pumpWidget(
      _app(_DepositRepository(), locale: const Locale('am')),
    );
    await tester.pumpAndSettle();
    await tester.tap(
      find.byKey(const ValueKey('wallet-open-deposit-form-button')),
    );
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('deposit-amount-field')),
      '5.123',
    );
    await tester.enterText(
      find.byKey(const ValueKey('deposit-reference-field')),
      'valid12',
    );
    final confirmButton = find.byKey(
      const ValueKey('wallet-confirm-deposit-button'),
    );
    await tester.ensureVisible(confirmButton);
    await tester.tap(confirmButton);
    await tester.pumpAndSettle();
    final l10n = AppLocalizations.of(
      tester.element(find.byType(DepositSubmissionScreen)),
    )!;
    expect(find.text(l10n.depositAmountPrecision), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'refreshes the displayed deposit maximum after a stale-limit rejection',
    (tester) async {
      final repository = _DepositRepository()..rejectAboveChangedMaximum = true;
      _setTestViewport(tester);
      await tester.pumpWidget(_app(repository));
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('wallet-open-deposit-form-button')),
      );
      await tester.pumpAndSettle();
      expect(find.text('Between 1 and 1,000 ETB'), findsOneWidget);

      await tester.enterText(
        find.byKey(const ValueKey('deposit-amount-field')),
        '900',
      );
      await tester.enterText(
        find.byKey(const ValueKey('deposit-reference-field')),
        'TBR-STALE',
      );
      final button = find.byKey(
        const ValueKey('wallet-confirm-deposit-button'),
      );
      await tester.ensureVisible(button);
      await tester.tap(button);
      await tester.pumpAndSettle();

      expect(repository.calls, 1);
      expect(repository.balanceCalls, greaterThanOrEqualTo(2));
      expect(find.text('Between 1 and 500 ETB'), findsOneWidget);
      expect(
        find.textContaining('exceeds the allowed maximum'),
        findsOneWidget,
      );
    },
  );
}

void _setTestViewport(WidgetTester tester) {
  tester.view.physicalSize = const Size(800, 1000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
}

Widget _app(
  WalletRepository repository, {
  Locale locale = const Locale('en'),
  int initialTab = 1,
  PageResult<WalletTransaction> Function(int page)? transactionPage,
  PageResult<DepositClaim> Function(int page)? depositPage,
  PendingWalletMutationStorage? mutationStorage,
}) => ProviderScope(
  overrides: [
    walletRepositoryProvider.overrideWithValue(repository),
    pendingWalletMutationStorageProvider.overrideWithValue(
      mutationStorage ?? _MemoryPendingWalletMutationStorage(),
    ),
    authSessionControllerProvider.overrideWith(
      (ref) => _ReadySessionController(),
    ),
    walletBalanceProvider.overrideWith((ref) => repository.getBalance()),
    walletTransactionsProvider.overrideWith(
      (ref, page) async =>
          transactionPage?.call(page) ?? _emptyPage<WalletTransaction>(page),
    ),
    walletDepositsProvider.overrideWith(
      (ref, page) async =>
          depositPage?.call(page) ?? _emptyPage<DepositClaim>(page),
    ),
    walletWithdrawalsProvider.overrideWith(
      (ref, page) async => _emptyPage<WalletWithdrawal>(page),
    ),
    walletTransfersProvider.overrideWith(
      (ref, page) async => _emptyPage<WalletOwnTransfer>(page),
    ),
    walletDepositPaymentInstructionsProvider.overrideWith(
      (ref) async => const PaymentInstructions(
        providerName: 'Test provider',
        businessAccount: 'Bingo Platform',
        paymentInstructions: 'Use the exact player reference.',
        currency: 'ETB',
      ),
    ),
  ],
  child: MaterialApp(
    locale: locale,
    localizationsDelegates: const [
      AppLocalizations.delegate,
      GlobalMaterialLocalizations.delegate,
      GlobalWidgetsLocalizations.delegate,
      GlobalCupertinoLocalizations.delegate,
    ],
    supportedLocales: AppLocalizations.supportedLocales,
    home: WalletScreen(initialTab: initialTab),
  ),
);

PageResult<T> _emptyPage<T>(int page) => PageResult(
  content: <T>[],
  page: page,
  size: 10,
  totalElements: 0,
  totalPages: 0,
  first: true,
  last: true,
);

class _ReadySessionController extends AuthSessionController {
  _ReadySessionController()
    : super(const SessionStorage(), restoreOnInit: false) {
    state = AuthSessionState(
      isLoading: false,
      session: AuthSession(
        accessToken: 'test-token',
        expiresAt: DateTime.utc(2030),
        user: UserProfile(
          id: 7,
          displayName: 'Player',
          phoneNumber: '251911000007',
          roles: const ['PLAYER'],
          status: 'ACTIVE',
          createdAt: DateTime.utc(2026),
          updatedAt: DateTime.utc(2026),
        ),
      ),
    );
  }
}

class _MemoryPendingWalletMutationStorage
    implements PendingWalletMutationStorage {
  final Map<int, String> deposits = {};
  final Map<int, String> transfers = {};
  bool failNextDepositClear = false;
  bool failNextTransferWrite = false;

  @override
  Future<PendingDeposit?> readDeposit(int userId) async {
    final value = deposits[userId];
    return value == null ? null : PendingDeposit.decode(value);
  }

  @override
  Future<void> writeDeposit(int userId, PendingDeposit pending) async {
    deposits[userId] = pending.encode();
  }

  @override
  Future<void> clearDeposit(int userId) async {
    if (failNextDepositClear) {
      failNextDepositClear = false;
      throw StateError('Unable to clear pending deposit');
    }
    deposits.remove(userId);
  }

  @override
  Future<PendingWalletTransfer?> readTransfer(int userId) async {
    final value = transfers[userId];
    return value == null ? null : PendingWalletTransfer.decode(value);
  }

  @override
  Future<void> writeTransfer(int userId, PendingWalletTransfer pending) async {
    if (failNextTransferWrite) {
      failNextTransferWrite = false;
      throw StateError('Unable to persist transfer');
    }
    transfers[userId] = pending.encode();
  }

  @override
  Future<void> clearTransfer(int userId) async {
    transfers.remove(userId);
  }
}

class _DepositRepository extends WalletRepository {
  _DepositRepository() : super(WalletApi(Dio()));

  int calls = 0;
  final keys = <String>[];
  final requests = <DepositRequest>[];
  int balanceCalls = 0;
  bool rejectAboveChangedMaximum = false;
  bool succeedFirstCall = false;
  List<DepositReceivingAccount> receivingAccounts = const [];

  @override
  Future<List<DepositReceivingAccount>> getDepositReceivingAccounts() async =>
      receivingAccounts;

  @override
  Future<WalletBalance> getBalance() async {
    final maximum = balanceCalls++ == 0 ? '1000.00' : '500.00';
    return WalletBalance(
      walletId: 1,
      currency: 'ETB',
      availableBalance: '0',
      promotionalBalance: '0',
      totalBalance: '0',
      updatedAt: DateTime.utc(2026),
      minimumDepositAmount: '1.00',
      maximumDepositAmount: maximum,
    );
  }

  @override
  Future<DepositClaim> submitDeposit(DepositRequest request, String key) async {
    calls++;
    requests.add(request);
    keys.add(key);
    if (rejectAboveChangedMaximum) {
      throw ApiError(code: 'DEPOSIT_AMOUNT_ABOVE_MAXIMUM', statusCode: 400);
    }
    if (calls == 1 && !succeedFirstCall) {
      throw ApiError(code: 'NETWORK_ERROR', outcomeUnknown: true);
    }
    return DepositClaim(
      id: 4,
      operationId: 'deposit-4',
      playerId: 1,
      submittedCashAmount: '5.25',
      currency: 'ETB',
      conversionRateSnapshot: '1',
      calculatedCreditAmount: '5.25',
      normalizedTelebirrReference: 'TBR123',
      status: 'PENDING',
      submittedAt: DateTime.utc(2026),
      paymentInstructions: PaymentInstructions(
        providerName: 'Telebirr',
        businessAccount: 'account',
        paymentInstructions: 'instructions',
        currency: 'ETB',
      ),
    );
  }
}

class _TransferRepository extends WalletRepository {
  _TransferRepository() : super(WalletApi(Dio()));

  int calls = 0;
  final keys = <String>[];
  final requests = <WalletTransferRequest>[];

  @override
  Future<List<DepositReceivingAccount>> getDepositReceivingAccounts() async =>
      const [];

  @override
  Future<WalletBalance> getBalance() async => WalletBalance(
    walletId: 7,
    currency: 'ETB',
    availableBalance: '100',
    promotionalBalance: '0',
    totalBalance: '100',
    updatedAt: DateTime.utc(2026),
  );

  @override
  Future<WalletRecipientLookup> lookupRecipient(String phoneNumber) async =>
      WalletRecipientLookup(
        userId: 99,
        displayName: 'Recipient',
        normalizedPhone: phoneNumber,
      );

  @override
  Future<WalletTransferResponse> submitTransfer(
    WalletTransferRequest request,
    String idempotencyKey,
  ) async {
    calls++;
    requests.add(request);
    keys.add(idempotencyKey);
    if (calls == 1) {
      throw ApiError(code: 'NETWORK_ERROR', outcomeUnknown: true);
    }
    return WalletTransferResponse(
      id: 3,
      operationId: 'transfer-3',
      senderId: 7,
      senderPhoneNumber: '251911000007',
      recipientId: 99,
      recipientPhoneNumber: request.recipientPhoneNumber,
      amount: request.amount,
      currency: request.currency,
      status: 'COMPLETED',
      senderBalanceBefore: '100',
      senderBalanceAfter: '90',
      recipientBalanceBefore: '0',
      recipientBalanceAfter: '10',
      createdAt: DateTime.utc(2026),
    );
  }
}
