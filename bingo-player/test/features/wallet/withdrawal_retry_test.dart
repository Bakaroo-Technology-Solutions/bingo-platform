import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/storage/session_storage.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/wallet/data/pending_withdrawal_storage.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_api.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_repository.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:bingo_player/src/features/wallet/presentation/wallet_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('unknown timeout retries the same withdrawal after app restart', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(800, 1000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final repository = _WithdrawalRepository();
    final storage = _MemoryPendingWithdrawalStorage();
    await tester.pumpWidget(_app(repository, storage));
    await tester.pumpAndSettle();
    await tester.tap(
      find.byKey(const ValueKey('wallet-open-withdrawal-form-button')),
    );
    await tester.pumpAndSettle();
    expect(
      find.byKey(const ValueKey('wallet-withdrawal-submission-screen')),
      findsOneWidget,
    );
    await tester.enterText(
      find.byKey(const ValueKey('wallet-withdrawal-amount-field')),
      '25.50',
    );
    await tester.enterText(
      find.byKey(const ValueKey('wallet-withdrawal-account-name-field')),
      'Player',
    );
    await tester.tap(
      find.byKey(const ValueKey('wallet-submit-withdrawal-button')),
    );
    await tester.pumpAndSettle();

    expect(repository.calls, 1);
    expect(storage.values[7], isNotNull);
    final pending = await storage.read(7);
    expect(pending?.request.amount, '25.50');
    expect(pending?.request.accountName, 'Player');
    expect(find.text('Retry pending withdrawal'), findsOneWidget);

    await tester.pumpWidget(const SizedBox.shrink());
    await tester.pump();
    await tester.pumpWidget(_app(repository, storage));
    await tester.pumpAndSettle();
    expect(
      find.byKey(const ValueKey('wallet-withdrawal-submission-screen')),
      findsOneWidget,
    );
    expect(find.text('Retry pending withdrawal'), findsOneWidget);
    final retryButton = find.byKey(
      const ValueKey('wallet-submit-withdrawal-button'),
    );
    await tester.ensureVisible(retryButton);
    await tester.tap(retryButton);
    await tester.pumpAndSettle();

    expect(repository.calls, 2);
    expect(repository.keys[1], repository.keys[0]);
    expect(repository.requests[1].toJson(), repository.requests[0].toJson());
    expect(await storage.read(7), isNull);
    expect(
      find.byKey(const ValueKey('wallet-withdrawal-submission-screen')),
      findsNothing,
    );
  });
}

Widget _app(
  _WithdrawalRepository repository,
  _MemoryPendingWithdrawalStorage storage,
) => ProviderScope(
  overrides: [
    walletRepositoryProvider.overrideWithValue(repository),
    pendingWithdrawalStorageProvider.overrideWithValue(storage),
    authSessionControllerProvider.overrideWith(
      (ref) => _ReadySessionController(),
    ),
    walletBalanceProvider.overrideWith(
      (ref) async => WalletBalance(
        walletId: 1,
        currency: 'ETB',
        availableBalance: '100',
        promotionalBalance: '0',
        totalBalance: '100',
        updatedAt: DateTime.utc(2026),
      ),
    ),
    walletTransactionsProvider.overrideWith(
      (ref, page) async => _emptyPage<WalletTransaction>(page),
    ),
    walletDepositsProvider.overrideWith(
      (ref, page) async => _emptyPage<DepositClaim>(page),
    ),
    walletWithdrawalsProvider.overrideWith(
      (ref, page) async => _emptyPage<WalletWithdrawal>(page),
    ),
    walletTransfersProvider.overrideWith(
      (ref, page) async => _emptyPage<WalletOwnTransfer>(page),
    ),
  ],
  child: MaterialApp(
    localizationsDelegates: const [
      AppLocalizations.delegate,
      GlobalMaterialLocalizations.delegate,
      GlobalWidgetsLocalizations.delegate,
      GlobalCupertinoLocalizations.delegate,
    ],
    supportedLocales: AppLocalizations.supportedLocales,
    home: const WalletScreen(initialTab: 3),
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

class _MemoryPendingWithdrawalStorage implements PendingWithdrawalStorage {
  final Map<int, String> values = {};
  @override
  Future<PendingWithdrawal?> read(int userId) async {
    final value = values[userId];
    return value == null ? null : PendingWithdrawal.decode(value);
  }

  @override
  Future<void> write(int userId, PendingWithdrawal pending) async {
    values[userId] = pending.encode();
  }

  @override
  Future<void> clear(int userId) async {
    values.remove(userId);
  }
}

class _WithdrawalRepository extends WalletRepository {
  _WithdrawalRepository() : super(WalletApi(Dio()));
  int calls = 0;
  final keys = <String>[];
  final requests = <WithdrawalRequest>[];
  @override
  Future<WalletWithdrawal> submitWithdrawal(
    WithdrawalRequest request,
    String key,
  ) async {
    calls++;
    requests.add(request);
    keys.add(key);
    if (calls == 1) throw ApiError(code: 'NETWORK_ERROR', outcomeUnknown: true);
    return WalletWithdrawal(
      id: 10,
      amount: request.amount,
      currency: request.currency,
      destinationType: request.destinationType,
      accountName: request.accountName,
      status: 'PENDING',
      createdAt: DateTime.utc(2026),
    );
  }
}
