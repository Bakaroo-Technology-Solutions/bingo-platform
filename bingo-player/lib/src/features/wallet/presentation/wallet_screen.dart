import 'dart:async';
import 'package:bingo_player/src/features/support/presentation/support_shortcut.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'dart:math';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/widgets/app_status_view.dart';
import 'package:bingo_player/src/core/widgets/section_card.dart';
import 'package:bingo_player/src/core/storage/player_preferences.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_repository.dart';
import 'package:bingo_player/src/features/wallet/data/pending_withdrawal_storage.dart';
import 'package:bingo_player/src/features/wallet/data/pending_wallet_mutation_storage.dart';
import 'package:bingo_player/src/features/wallet/domain/deposit_validation.dart';
import 'package:bingo_player/src/features/wallet/domain/telebirr_deposit_sms_parser.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:bingo_player/src/features/wallet/presentation/wallet_transaction_labels.dart';
import 'package:bingo_player/src/features/auth/data/auth_repository.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/features/player_content/presentation/notification_providers.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:uuid/uuid.dart';

final walletBalanceProvider = FutureProvider.autoDispose<WalletBalance>((
  ref,
) async {
  return ref.read(walletRepositoryProvider).getBalance();
});

final walletDepositPaymentInstructionsProvider =
    FutureProvider.autoDispose<PaymentInstructions>(
      (ref) =>
          ref.read(walletRepositoryProvider).getDepositPaymentInstructions(),
    );

final walletDepositReceivingAccountsProvider =
    FutureProvider.autoDispose<List<DepositReceivingAccount>>(
      (ref) => ref.read(walletRepositoryProvider).getDepositReceivingAccounts(),
    );

final walletTransactionsProvider = FutureProvider.autoDispose
    .family<PageResult<WalletTransaction>, int>((ref, page) async {
      return ref
          .read(walletRepositoryProvider)
          .getTransactions(page: page, size: 50);
    });

final walletDepositsProvider = FutureProvider.autoDispose
    .family<PageResult<DepositClaim>, int>((ref, page) async {
      return ref
          .read(walletRepositoryProvider)
          .getDeposits(page: page, size: 10);
    });

final walletWithdrawalsProvider = FutureProvider.autoDispose
    .family<PageResult<WalletWithdrawal>, int>(
      (ref, page) async => ref
          .read(walletRepositoryProvider)
          .getWithdrawals(page: page, size: 10),
    );

final walletTransfersProvider = FutureProvider.autoDispose
    .family<PageResult<WalletOwnTransfer>, int>(
      (ref, page) async => ref
          .read(walletRepositoryProvider)
          .getOwnTransfers(page: page, size: 10),
    );

class WalletScreen extends ConsumerStatefulWidget {
  const WalletScreen({super.key, this.initialTab = 0});

  final int initialTab;

  @override
  ConsumerState<WalletScreen> createState() => _WalletScreenState();
}

class _WalletScreenState extends ConsumerState<WalletScreen>
    with SingleTickerProviderStateMixin, WidgetsBindingObserver {
  static const _walletRefreshInterval = Duration(seconds: 15);

  int _transactionPage = 0;
  int _depositPage = 0;
  Timer? _walletRefreshTimer;
  bool _isWalletVisible = false;
  bool _isAppActive = true;
  bool _skipNextBalanceRefresh = false;
  int _selectedTabIndex = 0;
  late final TabController _tabController = TabController(
    length: 4,
    initialIndex: widget.initialTab.clamp(0, 3).toInt(),
    vsync: this,
  );

  @override
  void initState() {
    super.initState();
    _selectedTabIndex = _tabController.index;
    _tabController.addListener(_handleTabChanged);
    WidgetsBinding.instance.addObserver(this);
    _walletRefreshTimer = Timer.periodic(_walletRefreshInterval, (_) {
      if (_isWalletVisible && _isAppActive) {
        _refreshWalletData();
      }
    });
  }

  void _handleTabChanged() {
    if (_tabController.index == _selectedTabIndex) return;
    if (mounted) {
      setState(() {
        _selectedTabIndex = _tabController.index;
      });
    }
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final isVisible = TickerMode.valuesOf(context).enabled;
    if (isVisible && !_isWalletVisible) {
      _isWalletVisible = true;
      if (_skipNextBalanceRefresh) {
        _skipNextBalanceRefresh = false;
      } else {
        _refreshWalletData();
      }
      unawaited(_refreshCurrentProfile());
    } else if (!isVisible) {
      _isWalletVisible = false;
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _isAppActive = state == AppLifecycleState.resumed;
    if (_isAppActive && _isWalletVisible) {
      _refreshWalletData();
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _tabController.removeListener(_handleTabChanged);
    _walletRefreshTimer?.cancel();
    _tabController.dispose();
    super.dispose();
  }

  void _refreshWalletData({bool refreshBalance = true}) {
    if (refreshBalance) ref.invalidate(walletBalanceProvider);
    ref.invalidate(walletTransactionsProvider(_transactionPage));
    ref.invalidate(walletDepositsProvider(_depositPage));
    ref.invalidate(walletTransfersProvider);
    ref.invalidate(walletWithdrawalsProvider(0));
    ref.invalidate(walletDepositPaymentInstructionsProvider);
  }

  Future<void> _openDepositSubmission(WalletBalance balance) async {
    _skipNextBalanceRefresh = true;
    final route = MaterialPageRoute<bool>(
      builder: (_) => DepositSubmissionScreen(initialBalance: balance),
    );
    final submitted = await Navigator.of(context).push<bool>(route);
    _skipNextBalanceRefresh = false;
    await route.completed;
    await WidgetsBinding.instance.endOfFrame;
    if (submitted == true && mounted) {
      _refreshWalletData(refreshBalance: false);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            AppLocalizations.of(context)!.depositSubmissionReceived,
          ),
        ),
      );
    }
  }

  Future<void> _openTransferSubmission(String currency) async {
    final submitted = await Navigator.of(context).push<bool>(
      MaterialPageRoute<bool>(
        builder: (_) => TransferSubmissionScreen(currency: currency),
      ),
    );
    if (submitted == true && mounted) {
      _refreshWalletData();
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(AppLocalizations.of(context)!.transferSubmitted),
        ),
      );
    }
  }

  Future<void> _refreshCurrentProfile() async {
    final session = ref.read(authSessionControllerProvider).session;
    if (session == null) return;
    try {
      final profile = await ref.read(authRepositoryProvider).me();
      if (!mounted) return;
      await ref
          .read(authSessionControllerProvider.notifier)
          .updateUser(profile, expectedAccessToken: session.accessToken);
    } catch (_) {}
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final walletTabs = [
      localizations.walletTransactionsTab,
      localizations.walletDepositsTab,
      localizations.walletTransfersTab,
      localizations.walletWithdrawalsTab,
    ];
    final walletTabsNeedScrolling = _walletTabsNeedScrolling(
      context,
      walletTabs,
    );
    final balanceAsync = ref.watch(walletBalanceProvider);
    final walletBalance = balanceAsync.asData?.value;
    final transactionsAsync = ref.watch(
      walletTransactionsProvider(_transactionPage),
    );
    final depositsAsync = ref.watch(walletDepositsProvider(_depositPage));
    final session = ref.watch(authSessionControllerProvider).session;
    ref.listen(notificationRealtimeEventProvider, (previous, next) {
      if (next == null ||
          next.sequence == previous?.sequence ||
          session?.user.id != next.userId ||
          !_isWalletVisible ||
          (next.type != 'NOTIFICATION_CREATED' &&
              next.type != 'REST_RECONCILE')) {
        return;
      }
      ref.invalidate(walletBalanceProvider);
      ref.invalidate(walletDepositsProvider(_depositPage));
      ref.invalidate(walletTransactionsProvider(_transactionPage));
    });
    final referralCode = session?.user.referralCode ?? '';
    final hideBalances = ref.watch(playerPreferencesProvider).hideBalances;
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final isDark = theme.brightness == Brightness.dark;
    final bannerHeight = walletBalance == null
        ? 0.0
        : _WalletBalanceBanner.heightFor(
            textScale: MediaQuery.textScalerOf(context).scale(14) / 14,
            hasReferralCode: referralCode.isNotEmpty,
          );

    return Scaffold(
      appBar: AppBar(
        backgroundColor: const Color(0xFF10264A),
        surfaceTintColor: Colors.transparent,
        elevation: 0,
        toolbarHeight: 0,
        automaticallyImplyLeading: false,
        title: const SizedBox.shrink(),
        bottom: PreferredSize(
          preferredSize: Size.fromHeight(49 + bannerHeight),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              if (walletBalance != null)
                _WalletBalanceBanner(
                  balance: walletBalance,
                  referralCode: referralCode,
                  hideBalances: hideBalances,
                  onToggleVisibility: () => ref
                      .read(playerPreferencesProvider)
                      .setHideBalances(!hideBalances),
                ),
              DecoratedBox(
                decoration: BoxDecoration(color: colorScheme.surface),
                child: TabBar(
                  isScrollable: walletTabsNeedScrolling,
                  tabAlignment: walletTabsNeedScrolling
                      ? TabAlignment.start
                      : TabAlignment.fill,
                  controller: _tabController,
                  labelColor: isDark
                      ? const Color(0xFFFFB46A)
                      : const Color(0xFFB84500),
                  unselectedLabelColor: isDark
                      ? colorScheme.onSurfaceVariant
                      : const Color(0xFF526176),
                  indicatorColor: isDark
                      ? const Color(0xFFFFB46A)
                      : const Color(0xFFB84500),
                  indicatorWeight: 3,
                  dividerColor: colorScheme.outlineVariant,
                  labelPadding: EdgeInsets.symmetric(
                    horizontal: walletTabsNeedScrolling ? 12 : 4,
                  ),
                  onTap: (index) => setState(() => _selectedTabIndex = index),
                  tabs: [for (final label in walletTabs) Tab(text: label)],
                ),
              ),
            ],
          ),
        ),
      ),
      body: ResponsiveContent(
        child: balanceAsync.when(
          loading: () => Center(child: Text(localizations.loading)),
          error: (error, stack) => AppStatusView(
            title: localizations.errorGeneric,
            message:
                userFacingApiError(error, localizations) ??
                localizations.errorGeneric,
            onAction: () => ref.invalidate(walletBalanceProvider),
          ),
          data: (balance) {
            return ListView(
              padding: const EdgeInsets.all(16),
              children: [
                if (_selectedTabIndex == 1) ...[
                  SectionCard(
                    child: SizedBox(
                      width: double.infinity,
                      child: FilledButton.icon(
                        key: const ValueKey('wallet-open-deposit-form-button'),
                        onPressed: () => _openDepositSubmission(balance),
                        icon: const Icon(Icons.add_rounded),
                        label: Text(localizations.submitDeposit),
                      ),
                    ),
                  ),
                  const SizedBox(height: 16),
                ],
                SizedBox(
                  height:
                      (MediaQuery.sizeOf(context).height *
                              (_selectedTabIndex == 0 ? .78 : .65))
                          .clamp(360.0, 640.0)
                          .toDouble(),
                  child: TabBarView(
                    controller: _tabController,
                    children: [
                      _TransactionsPane(
                        asyncValue: transactionsAsync,
                        page: _transactionPage,
                        canGoPrevious: _transactionPage > 0,
                        canGoNext:
                            transactionsAsync.asData?.value.content.length ==
                            10,
                        onPrev: () => setState(() => _transactionPage -= 1),
                        onNext: () => setState(() => _transactionPage += 1),
                        localizations: localizations,
                      ),
                      _DepositsPane(
                        asyncValue: depositsAsync,
                        page: _depositPage,
                        canGoPrevious: _depositPage > 0,
                        canGoNext:
                            depositsAsync.asData?.value.content.length == 10,
                        onPrev: () => setState(() => _depositPage -= 1),
                        onNext: () => setState(() => _depositPage += 1),
                        onRefresh: () {
                          ref.invalidate(walletDepositsProvider(_depositPage));
                          ref.invalidate(walletBalanceProvider);
                        },
                        localizations: localizations,
                      ),
                      _TransfersPane(
                        onSubmit: () =>
                            _openTransferSubmission(balance.currency),
                      ),
                      _WithdrawalsPane(
                        currency: balance.currency,
                        onCompleted: _refreshWalletData,
                      ),
                    ],
                  ),
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}

class DepositSubmissionScreen extends ConsumerStatefulWidget {
  const DepositSubmissionScreen({super.key, this.initialBalance});

  final WalletBalance? initialBalance;

  @override
  ConsumerState<DepositSubmissionScreen> createState() =>
      _DepositSubmissionScreenState();
}

enum _DepositEntryMethod { pasteSms, manual }

enum _DepositSmsParseState { none, complete, partial, failed }

class _DepositSubmissionScreenState
    extends ConsumerState<DepositSubmissionScreen> {
  AsyncValue<WalletBalance>? _refreshedBalance;
  bool _restoringPendingDeposit = true;
  bool _pendingDepositRestoreFailed = false;
  bool _pendingDepositRestoreStarted = false;
  bool _submittingDeposit = false;
  int? _selectedReceivingAccountId;
  _DepositEntryMethod _entryMethod = _DepositEntryMethod.pasteSms;
  _DepositSmsParseState _smsParseState = _DepositSmsParseState.none;
  bool _hasParsedValues = false;
  bool _parsedValuesEdited = false;
  bool _clearingSmsInput = false;
  bool _updatingExtractedFields = false;
  String? _parsedAmount;
  String? _parsedReference;
  String? _parsedRecipientAccountSuffix;
  DateTime? _parsedTransactionTimestamp;
  final _depositFormKey = GlobalKey<FormState>();
  final _depositAmountController = TextEditingController();
  final _depositReferenceController = TextEditingController();
  final _depositSmsController = TextEditingController();
  DepositRequest? _pendingDeposit;
  String? _pendingDepositIdempotencyKey;
  bool _depositOutcomeUnknown = false;
  String? _depositError;
  ApiError? _depositApiError;

  @override
  void initState() {
    super.initState();
    _depositAmountController.addListener(_handleParsedValueEdit);
    _depositReferenceController.addListener(_handleParsedValueEdit);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      final userId = ref.read(authSessionControllerProvider).session?.user.id;
      if (userId == null) {
        setState(() {
          _restoringPendingDeposit = false;
          _pendingDepositRestoreFailed = true;
          _depositError = AppLocalizations.of(context)!.errorGeneric;
        });
        return;
      }
      unawaited(_restorePendingDeposit(userId));
    });
  }

  Future<void> _restorePendingDeposit(int userId) async {
    if (_pendingDepositRestoreStarted) return;
    _pendingDepositRestoreStarted = true;
    setState(() {
      _restoringPendingDeposit = true;
      _pendingDepositRestoreFailed = false;
      _depositError = null;
    });
    try {
      final pending = await ref
          .read(pendingWalletMutationStorageProvider)
          .readDeposit(userId);
      if (!mounted) return;
      setState(() {
        _pendingDeposit = pending?.request;
        _pendingDepositIdempotencyKey = pending?.idempotencyKey;
        _depositOutcomeUnknown = pending != null;
        if (pending != null) {
          _entryMethod = _DepositEntryMethod.manual;
          _depositAmountController.text = pending.request.submittedCashAmount
              .toString();
          _depositReferenceController.text = pending.request.telebirrReference;
        }
      });
    } catch (_) {
      if (mounted) {
        setState(() {
          _pendingDepositRestoreFailed = true;
          _depositError = AppLocalizations.of(
            context,
          )!.walletPendingRestoreError;
        });
      }
    } finally {
      _restoringPendingDeposit = false;
      if (mounted) setState(() {});
    }
  }

  @override
  void dispose() {
    _depositAmountController.dispose();
    _depositReferenceController.dispose();
    _depositSmsController.dispose();
    super.dispose();
  }

  void _handleParsedValueEdit() {
    if (_updatingExtractedFields) return;
    if (_hasParsedValues) {
      if (!_parsedValuesEdited &&
          (_depositAmountController.text.trim() != _parsedAmount ||
              _depositReferenceController.text.trim() != _parsedReference)) {
        setState(() => _parsedValuesEdited = true);
      }
      return;
    }
    if (_entryMethod == _DepositEntryMethod.pasteSms &&
        (_depositAmountController.text.isNotEmpty ||
            _depositReferenceController.text.isNotEmpty)) {
      _clearingSmsInput = true;
      _depositSmsController.clear();
      _clearingSmsInput = false;
      setState(() {
        _entryMethod = _DepositEntryMethod.manual;
        _smsParseState = _DepositSmsParseState.none;
      });
    }
  }

  void _handleSmsInputChanged(String value) {
    if (_clearingSmsInput ||
        value.trim().isEmpty ||
        _smsParseState == _DepositSmsParseState.none) {
      return;
    }
    setState(() {
      _smsParseState = _DepositSmsParseState.none;
      _hasParsedValues = false;
      _parsedValuesEdited = false;
      _parsedAmount = null;
      _parsedReference = null;
      _parsedRecipientAccountSuffix = null;
      _parsedTransactionTimestamp = null;
      _depositAmountController.clear();
      _depositReferenceController.clear();
    });
  }

  void _extractDepositDetails() {
    final parsed = parseOutgoingTelebirrDepositSms(_depositSmsController.text);
    _clearingSmsInput = true;
    _depositSmsController.clear();
    _clearingSmsInput = false;
    setState(() {
      _depositError = null;
      _depositApiError = null;
      _hasParsedValues = false;
      _parsedValuesEdited = false;
      _updatingExtractedFields = true;
      _depositAmountController.text = parsed.amount ?? '';
      _depositReferenceController.text = parsed.transactionReference ?? '';
      _updatingExtractedFields = false;
      _parsedAmount = parsed.amount;
      _parsedReference = parsed.transactionReference;
      _parsedRecipientAccountSuffix = parsed.recipientAccountSuffix;
      _parsedTransactionTimestamp = parsed.transactionTimestamp;
      _hasParsedValues = parsed.hasAnyDetails;
      _parsedValuesEdited = false;
      _smsParseState = parsed.isComplete
          ? _DepositSmsParseState.complete
          : parsed.hasAnyDetails
          ? _DepositSmsParseState.partial
          : _DepositSmsParseState.failed;
      if (!parsed.hasAnyDetails) _entryMethod = _DepositEntryMethod.manual;
    });
  }

  void _selectEntryMethod(_DepositEntryMethod method) {
    if (method == _entryMethod) return;
    if (method == _DepositEntryMethod.manual &&
        _depositSmsController.text.isNotEmpty) {
      _clearingSmsInput = true;
      _depositSmsController.clear();
      _clearingSmsInput = false;
      _smsParseState = _DepositSmsParseState.none;
      _hasParsedValues = false;
      _parsedValuesEdited = false;
      _parsedAmount = null;
      _parsedReference = null;
      _parsedRecipientAccountSuffix = null;
      _parsedTransactionTimestamp = null;
      _depositAmountController.clear();
      _depositReferenceController.clear();
    }
    setState(() => _entryMethod = method);
  }

  void _cancelDeposit() {
    if (_depositOutcomeUnknown && _pendingDeposit != null) return;
    _depositAmountController.clear();
    _depositReferenceController.clear();
    _depositSmsController.clear();
    Navigator.of(context).pop(false);
  }

  Future<void> _confirmDeposit(
    String currency, {
    int? receivingBankAccountId,
    required bool receivingAccountRequired,
  }) async {
    if (_restoringPendingDeposit || _pendingDepositRestoreFailed) return;
    if (_depositOutcomeUnknown && _pendingDeposit != null) {
      await _submitPendingDeposit();
      return;
    }
    if (receivingAccountRequired && receivingBankAccountId == null) {
      setState(
        () => _depositError = AppLocalizations.of(
          context,
        )!.depositReceivingAccountRequired,
      );
      return;
    }
    if (!_depositFormKey.currentState!.validate()) return;
    _pendingDeposit = DepositRequest(
      receivingBankAccountId: receivingBankAccountId,
      submittedCashAmount: num.parse(_depositAmountController.text.trim()),
      currency: currency,
      telebirrReference: _depositReferenceController.text.trim(),
      recipientAccountSuffix:
          _smsParseState == _DepositSmsParseState.complete &&
              !_parsedValuesEdited
          ? _parsedRecipientAccountSuffix
          : null,
      playerTransactionAt:
          _smsParseState == _DepositSmsParseState.complete &&
              !_parsedValuesEdited
          ? _parsedTransactionTimestamp
          : null,
      submissionMethod:
          _entryMethod == _DepositEntryMethod.pasteSms &&
              _smsParseState == _DepositSmsParseState.complete &&
              !_parsedValuesEdited
          ? 'SMS_PASTE'
          : 'MANUAL',
    );
    _pendingDepositIdempotencyKey = const Uuid().v4();
    _depositOutcomeUnknown = false;
    await _submitPendingDeposit();
  }

  Future<void> _submitPendingDeposit() async {
    final request = _pendingDeposit;
    if (request == null || _submittingDeposit) return;
    final userId = ref.read(authSessionControllerProvider).session?.user.id;
    if (userId == null) {
      setState(
        () => _depositError = AppLocalizations.of(context)!.errorGeneric,
      );
      return;
    }
    final key = _pendingDepositIdempotencyKey ?? const Uuid().v4();
    setState(() {
      _pendingDepositIdempotencyKey = key;
      _submittingDeposit = true;
      _depositError = null;
      _depositApiError = null;
    });
    try {
      await ref
          .read(pendingWalletMutationStorageProvider)
          .writeDeposit(
            userId,
            PendingDeposit(request: request, idempotencyKey: key),
          );
    } catch (_) {
      if (mounted) {
        setState(() {
          _depositError = AppLocalizations.of(context)!.walletPendingSaveError;
          _submittingDeposit = false;
        });
      }
      return;
    }
    setState(() => _depositOutcomeUnknown = true);
    try {
      await ref.read(walletRepositoryProvider).submitDeposit(request, key);
      try {
        await ref
            .read(pendingWalletMutationStorageProvider)
            .clearDeposit(userId);
      } catch (error, stackTrace) {
        FlutterError.reportError(
          FlutterErrorDetails(
            exception: error,
            stack: stackTrace,
            library: 'bingo_player',
            context: ErrorDescription(
              'clearing a confirmed deposit retry record',
            ),
          ),
        );
        if (!mounted) return;
        setState(() {
          _depositError = AppLocalizations.of(context)!.walletPendingClearError;
          _depositOutcomeUnknown = true;
        });
        return;
      }
      if (!mounted) return;
      setState(() {
        _pendingDeposit = null;
        _pendingDepositIdempotencyKey = null;
        _depositOutcomeUnknown = false;
        _depositError = null;
        _depositAmountController.clear();
        _depositReferenceController.clear();
        _depositSmsController.clear();
        _submittingDeposit = false;
      });
      await WidgetsBinding.instance.endOfFrame;
      if (mounted) Navigator.of(context).pop(true);
    } catch (error) {
      if (!mounted) return;
      final parsed = normalizeApiError(error);
      setState(() {
        _depositApiError = parsed;
        _depositError = parsed.cancelled
            ? null
            : parsed.userMessage(AppLocalizations.of(context)!);
        _depositOutcomeUnknown = parsed.outcomeUnknown;
        if (!parsed.outcomeUnknown) _pendingDepositIdempotencyKey = null;
      });
      if (!parsed.outcomeUnknown) {
        try {
          await ref
              .read(pendingWalletMutationStorageProvider)
              .clearDeposit(userId);
        } catch (_) {
          // A definitive rejection cannot debit funds; a retry writes a fresh key.
        }
      }
      if (!parsed.outcomeUnknown) {
        ref.invalidate(walletBalanceProvider);
        if (widget.initialBalance != null) {
          setState(() => _refreshedBalance = const AsyncLoading());
          try {
            final refreshedBalance = await ref.read(
              walletBalanceProvider.future,
            );
            if (mounted) {
              setState(() => _refreshedBalance = AsyncData(refreshedBalance));
            }
          } catch (refreshError, stackTrace) {
            if (mounted) {
              setState(
                () => _refreshedBalance = AsyncError(refreshError, stackTrace),
              );
            }
          }
        }
      }
    } finally {
      if (mounted && _submittingDeposit) {
        setState(() => _submittingDeposit = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final initialBalance = widget.initialBalance;
    final balanceAsync = initialBalance == null
        ? ref.watch(walletBalanceProvider)
        : _refreshedBalance ?? AsyncValue.data(initialBalance);
    final paymentInstructionsAsync = ref.watch(
      walletDepositPaymentInstructionsProvider,
    );
    final receivingAccountsAsync = ref.watch(
      walletDepositReceivingAccountsProvider,
    );
    final paymentInstructionsReady =
        paymentInstructionsAsync.asData?.value.paymentInstructions
            .trim()
            .isNotEmpty ??
        false;
    return PopScope<bool>(
      canPop:
          !_submittingDeposit &&
          !_restoringPendingDeposit &&
          !_pendingDepositRestoreFailed &&
          !_depositOutcomeUnknown,
      child: Scaffold(
        key: const ValueKey('wallet-deposit-submission-screen'),
        appBar: AppBar(
          title: Text(localizations.submitDeposit),
          leading: IconButton(
            onPressed:
                _submittingDeposit ||
                    _restoringPendingDeposit ||
                    _pendingDepositRestoreFailed ||
                    _depositOutcomeUnknown
                ? null
                : _cancelDeposit,
            icon: const Icon(Icons.arrow_back),
          ),
          actions: const [SupportShortcut()],
        ),
        body: ResponsiveContent(
          child: balanceAsync.when(
            loading: () => Center(child: Text(localizations.loading)),
            error: (error, stack) => AppStatusView(
              title: localizations.errorGeneric,
              message:
                  userFacingApiError(error, localizations) ??
                  localizations.errorGeneric,
              onAction: () => ref.invalidate(walletBalanceProvider),
            ),
            data: (balance) => _buildDepositContent(
              context,
              localizations,
              balance,
              paymentInstructionsAsync,
              receivingAccountsAsync,
              paymentInstructionsReady,
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildDepositContent(
    BuildContext context,
    AppLocalizations localizations,
    WalletBalance balance,
    AsyncValue<PaymentInstructions> paymentInstructionsAsync,
    AsyncValue<List<DepositReceivingAccount>> receivingAccountsAsync,
    bool paymentInstructionsReady,
  ) {
    final colorScheme = Theme.of(context).colorScheme;
    final telebirrAccounts = (receivingAccountsAsync.asData?.value ?? [])
        .where((account) => account.paymentProviderCode.toUpperCase() == 'TELEBIRR')
        .toList(growable: false);
    final selectedReceivingAccountId = _effectiveReceivingAccountId(
      telebirrAccounts,
    );
    final selectedReceivingAccount = selectedReceivingAccountId == null
        ? null
        : telebirrAccounts.singleWhere(
            (account) => account.id == selectedReceivingAccountId,
          );
    final minimum = formatCurrencyAmount(
      balance.minimumDepositAmount,
      null,
      localizations.localeName,
      unavailable: '0',
      minimumFractionDigits: 0,
    );
    final maximum = formatCurrencyAmount(
      balance.maximumDepositAmount,
      null,
      localizations.localeName,
      unavailable: '0',
      minimumFractionDigits: 0,
    );
    final isFormEnabled =
        !_submittingDeposit &&
        !_restoringPendingDeposit &&
        !_pendingDepositRestoreFailed &&
        !_depositOutcomeUnknown;
    final depositEntryMessages = _depositEntryMessages(localizations);

    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
      children: [
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
          decoration: BoxDecoration(
            color: colorScheme.tertiaryContainer,
            borderRadius: BorderRadius.circular(PlayerRadii.card),
          ),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.center,
            children: [
              Icon(Icons.info_outline, color: colorScheme.tertiary, size: 20),
              const SizedBox(width: PlayerSpacing.sm),
              Expanded(
                child: paymentInstructionsAsync.when(
                  loading: () => Text(
                    localizations.depositPaymentInstructionsLoading,
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                  error: (error, stack) => Row(
                    children: [
                      Expanded(
                        child: Text(
                          localizations.depositReceivingAccountsUnavailable,
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                      ),
                      TextButton(
                        onPressed: () => ref.invalidate(
                          walletDepositPaymentInstructionsProvider,
                        ),
                        child: Text(localizations.retry),
                      ),
                    ],
                  ),
                  data: (instructions) {
                    final accountDetails = [
                      instructions.providerName,
                      instructions.businessAccount,
                      instructions.currency,
                    ].where((value) => value.trim().isNotEmpty).join(' · ');
                    return Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        if (accountDetails.isNotEmpty)
                          Text(
                            accountDetails,
                            style: Theme.of(context).textTheme.labelSmall,
                          ),
                        if (instructions.paymentInstructions.trim().isNotEmpty)
                          Text(
                            instructions.paymentInstructions,
                            style: Theme.of(context).textTheme.bodySmall,
                          ),
                        if (instructions.paymentInstructions.trim().isEmpty)
                          Text(
                            localizations.depositReceivingAccountsUnavailable,
                            style: Theme.of(context).textTheme.bodySmall,
                          ),
                      ],
                    );
                  },
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: PlayerSpacing.sm),
        SectionCard(
          padding: const EdgeInsets.all(PlayerSpacing.sm),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _buildDepositStepHeader(
                context,
                1,
                localizations.depositPayWithTelebirrTitle,
              ),
              const SizedBox(height: PlayerSpacing.xs),
              receivingAccountsAsync.when(
                loading: () => Padding(
                  padding: const EdgeInsets.symmetric(
                    vertical: PlayerSpacing.xs,
                  ),
                  child: Text(
                    localizations.telebirrDepositNumbersLoading,
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                ),
                error: (error, stack) => Row(
                  children: [
                    Expanded(
                      child: Text(
                        localizations.telebirrDepositNumbersError,
                        style: Theme.of(context).textTheme.bodySmall?.copyWith(
                          color: colorScheme.error,
                        ),
                      ),
                    ),
                    TextButton(
                      onPressed: () => ref.invalidate(
                        walletDepositReceivingAccountsProvider,
                      ),
                      child: Text(localizations.retry),
                    ),
                  ],
                ),
                data: (_) {
                  if (telebirrAccounts.isEmpty) {
                    return Padding(
                      padding: const EdgeInsets.symmetric(
                        vertical: PlayerSpacing.xs,
                      ),
                      child: Text(
                        localizations.telebirrDepositNumbersEmpty,
                        style: Theme.of(context).textTheme.bodySmall,
                      ),
                    );
                  }
                  return Column(
                    children: [
                      if (telebirrAccounts.length > 1) ...[
                        DropdownButtonFormField<int>(
                          key: ValueKey(
                            'deposit-account-selector-$selectedReceivingAccountId',
                          ),
                          initialValue: selectedReceivingAccountId,
                          decoration: InputDecoration(
                            labelText: localizations.depositReceivingAccount,
                          ),
                          items: telebirrAccounts
                              .map(
                                (account) => DropdownMenuItem<int>(
                                  value: account.id,
                                  child: Text(_telebirrRecipientLabel(account)),
                                ),
                              )
                              .toList(growable: false),
                          onChanged: isFormEnabled
                              ? (value) => setState(() {
                                  _selectedReceivingAccountId = value;
                                  _depositError = null;
                                })
                              : null,
                        ),
                        const SizedBox(height: PlayerSpacing.xs),
                      ],
                      if (selectedReceivingAccount != null)
                        _buildTelebirrRecipientRow(
                          selectedReceivingAccount,
                          localizations,
                        ),
                      if (telebirrAccounts.length > 1 &&
                          selectedReceivingAccountId == null) ...[
                        for (final account in telebirrAccounts)
                          Padding(
                            padding: const EdgeInsets.only(
                              top: PlayerSpacing.xs,
                            ),
                            child: _buildTelebirrRecipientRow(
                              account,
                              localizations,
                            ),
                          ),
                      ],
                    ],
                  );
                },
              ),
            ],
          ),
        ),
        const SizedBox(height: PlayerSpacing.sm),
        SectionCard(
          padding: const EdgeInsets.all(PlayerSpacing.sm),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _buildDepositStepHeader(
                context,
                2,
                localizations.depositSubmitPaymentDetailsTitle,
              ),
              const SizedBox(height: PlayerSpacing.sm),
              Text(
                localizations.depositSubmissionMethodLabel,
                style: Theme.of(context).textTheme.labelLarge,
              ),
              const SizedBox(height: PlayerSpacing.xs),
              SegmentedButton<_DepositEntryMethod>(
                showSelectedIcon: false,
                segments: [
                  ButtonSegment(
                    value: _DepositEntryMethod.pasteSms,
                    icon: const Icon(Icons.content_paste_rounded),
                    label: Text(localizations.depositPasteSmsMethod),
                  ),
                  ButtonSegment(
                    value: _DepositEntryMethod.manual,
                    icon: const Icon(Icons.edit_note_rounded),
                    label: Text(localizations.depositManualMethod),
                  ),
                ],
                selected: {_entryMethod},
                onSelectionChanged: isFormEnabled
                    ? (selection) => _selectEntryMethod(selection.first)
                    : null,
              ),
              if (_entryMethod == _DepositEntryMethod.pasteSms) ...[
                const SizedBox(height: PlayerSpacing.sm),
                Text(
                  localizations.depositSmsPasteHelp,
                  style: Theme.of(context).textTheme.bodySmall,
                ),
                const SizedBox(height: PlayerSpacing.xs),
                TextField(
                  key: const ValueKey('deposit-sms-paste-area'),
                  controller: _depositSmsController,
                  enabled: isFormEnabled,
                  minLines: 3,
                  maxLines: 5,
                  maxLength: 4000,
                  onChanged: _handleSmsInputChanged,
                  decoration: InputDecoration(
                    labelText: localizations.depositSmsPasteLabel,
                    alignLabelWithHint: true,
                    counterText: '',
                  ),
                ),
                Align(
                  alignment: AlignmentDirectional.centerEnd,
                  child: FilledButton.tonalIcon(
                    key: const ValueKey('deposit-sms-extract-button'),
                    onPressed: isFormEnabled ? _extractDepositDetails : null,
                    icon: const Icon(Icons.manage_search_rounded),
                    label: Text(localizations.depositSmsExtractAction),
                  ),
                ),
              ],
              for (
                var index = 0;
                index < depositEntryMessages.length;
                index++
              ) ...[
                const SizedBox(height: PlayerSpacing.xs),
                Text(
                  depositEntryMessages[index],
                  key: ValueKey('deposit-entry-source-message-$index'),
                  style: Theme.of(
                    context,
                  ).textTheme.bodySmall?.copyWith(color: colorScheme.tertiary),
                ),
              ],
              const SizedBox(height: PlayerSpacing.sm),
              Form(
                key: _depositFormKey,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      '${localizations.amountLabel} (${balance.currency})',
                      style: Theme.of(context).textTheme.bodyMedium,
                    ),
                    const SizedBox(height: PlayerSpacing.xs),
                    TextFormField(
                      key: const ValueKey('deposit-amount-field'),
                      controller: _depositAmountController,
                      enabled: isFormEnabled,
                      keyboardType: const TextInputType.numberWithOptions(
                        decimal: true,
                      ),
                      style: Theme.of(context).textTheme.titleMedium,
                      decoration: InputDecoration(
                        isDense: true,
                        suffixText: balance.currency,
                        contentPadding: const EdgeInsets.symmetric(
                          horizontal: PlayerSpacing.sm,
                          vertical: 12,
                        ),
                        border: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(
                            PlayerRadii.control,
                          ),
                          borderSide: BorderSide(
                            color: colorScheme.outlineVariant,
                          ),
                        ),
                        enabledBorder: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(
                            PlayerRadii.control,
                          ),
                          borderSide: BorderSide(
                            color: colorScheme.outlineVariant,
                          ),
                        ),
                        focusedBorder: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(
                            PlayerRadii.control,
                          ),
                          borderSide: BorderSide(
                            color: colorScheme.secondary,
                            width: 1.5,
                          ),
                        ),
                        errorText: fieldErrorMessage(
                          _depositApiError,
                          'submittedCashAmount',
                          localizations,
                        ),
                      ),
                      validator: (value) => depositAmountError(
                        value ?? '',
                        minimum: balance.minimumDepositAmount,
                        maximum: balance.maximumDepositAmount,
                        l10n: localizations,
                      ),
                    ),
                    const SizedBox(height: PlayerSpacing.xs),
                    Text(
                      localizations.depositAmountRange(
                        minimum,
                        maximum,
                        balance.currency,
                      ),
                      key: const ValueKey('deposit-amount-range'),
                      style: Theme.of(context).textTheme.labelSmall,
                    ),
                    const SizedBox(height: PlayerSpacing.sm),
                    TextFormField(
                      key: const ValueKey('deposit-reference-field'),
                      controller: _depositReferenceController,
                      enabled: isFormEnabled,
                      decoration: InputDecoration(
                        isDense: true,
                        contentPadding: const EdgeInsets.symmetric(
                          horizontal: PlayerSpacing.sm,
                          vertical: 12,
                        ),
                        labelText: localizations.telebirrReferenceLabel,
                        errorText: fieldErrorMessage(
                          _depositApiError,
                          'telebirrReference',
                          localizations,
                        ),
                      ),
                      validator: (value) =>
                          depositReferenceError(value ?? '', localizations),
                    ),
                    if (_depositError != null) ...[
                      const SizedBox(height: PlayerSpacing.sm),
                      Text(
                        _depositError!,
                        style: TextStyle(color: colorScheme.error),
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(height: PlayerSpacing.md),
              SizedBox(
                width: double.infinity,
                height: 54,
                child: FilledButton(
                  key: const ValueKey('wallet-confirm-deposit-button'),
                  style: FilledButton.styleFrom(
                    backgroundColor: const Color(0xFFEB6500),
                    foregroundColor: Colors.white,
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(PlayerRadii.control),
                    ),
                  ),
                  onPressed:
                      _submittingDeposit ||
                          _restoringPendingDeposit ||
                          _pendingDepositRestoreFailed ||
                          !paymentInstructionsReady
                      ? null
                      : () => _confirmDeposit(
                          balance.currency,
                          receivingBankAccountId: selectedReceivingAccountId,
                          receivingAccountRequired: telebirrAccounts.length > 1,
                        ),
                  child: _submittingDeposit
                      ? const SizedBox(
                          width: 20,
                          height: 20,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : Text(
                          _restoringPendingDeposit
                              ? localizations.loading
                              : _depositOutcomeUnknown
                              ? localizations.retry
                              : localizations.depositSubmitAction,
                          style: Theme.of(
                            context,
                          ).textTheme.titleLarge?.copyWith(color: Colors.white),
                        ),
                ),
              ),
              if (_pendingDepositRestoreFailed) ...[
                const SizedBox(height: PlayerSpacing.sm),
                Center(
                  child: TextButton(
                    key: const ValueKey('wallet-retry-pending-deposit-restore'),
                    onPressed: () {
                      _pendingDepositRestoreStarted = false;
                      final userId = ref
                          .read(authSessionControllerProvider)
                          .session
                          ?.user
                          .id;
                      if (userId != null) {
                        unawaited(_restorePendingDeposit(userId));
                      }
                    },
                    child: Text(localizations.retry),
                  ),
                ),
              ],
              const SizedBox(height: PlayerSpacing.md),
              Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Icon(
                    Icons.verified_user_outlined,
                    color: colorScheme.secondary,
                    size: 20,
                  ),
                  const SizedBox(width: PlayerSpacing.sm),
                  Flexible(
                    child: Text(
                      localizations.balanceDisclaimer,
                      style: Theme.of(context).textTheme.bodySmall,
                    ),
                  ),
                ],
              ),
            ],
          ),
        ),
      ],
    );
  }

  List<String> _depositEntryMessages(AppLocalizations localizations) {
    final messages = <String>[];
    if (_smsParseState == _DepositSmsParseState.failed) {
      messages.add(localizations.depositSmsParsingFailed);
    } else if (_smsParseState == _DepositSmsParseState.partial) {
      messages.add(localizations.depositSmsPartialDetails);
    }

    if (_hasParsedValues &&
        (_entryMethod == _DepositEntryMethod.manual || _parsedValuesEdited)) {
      messages.add(localizations.depositSmsEditedManual);
    } else if (_smsParseState == _DepositSmsParseState.complete) {
      messages.add(localizations.depositSmsParsedUnverified);
    } else if (_entryMethod == _DepositEntryMethod.manual) {
      messages.add(localizations.depositManualClaimNotice);
    }
    return messages;
  }

  Widget _buildDepositStepHeader(BuildContext context, int step, String title) {
    final colorScheme = Theme.of(context).colorScheme;
    return Row(
      children: [
        Container(
          width: 32,
          height: 32,
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: colorScheme.primary,
            shape: BoxShape.circle,
          ),
          child: Text(
            '$step',
            style: Theme.of(context).textTheme.titleMedium?.copyWith(
              color: colorScheme.onPrimary,
              fontWeight: FontWeight.w700,
            ),
          ),
        ),
        const SizedBox(width: PlayerSpacing.sm),
        Expanded(
          child: Text(
            title,
            style: Theme.of(
              context,
            ).textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w700),
          ),
        ),
      ],
    );
  }

  Widget _buildTelebirrRecipientRow(
    DepositReceivingAccount account,
    AppLocalizations localizations,
  ) {
    final colorScheme = Theme.of(context).colorScheme;
    return Container(
      key: ValueKey('telebirr-recipient-${account.id}'),
      decoration: BoxDecoration(
        color: colorScheme.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(PlayerRadii.control),
      ),
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
      child: Row(
        children: [
          Expanded(
            child: Text(
              _telebirrRecipientLabel(account),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: Theme.of(
                context,
              ).textTheme.bodyLarge?.copyWith(fontWeight: FontWeight.w700),
            ),
          ),
          const SizedBox(width: PlayerSpacing.xs),
          Tooltip(
            message: localizations.copyPhoneNumber,
            child: TextButton.icon(
              onPressed: () => _copyPhoneNumber(account.accountNumber),
              style: TextButton.styleFrom(
                foregroundColor: colorScheme.secondary,
                minimumSize: const Size(64, 40),
                padding: const EdgeInsets.symmetric(horizontal: 8),
                visualDensity: VisualDensity.compact,
              ),
              icon: const Icon(Icons.copy_rounded, size: 16),
              label: Text(localizations.copyShort),
            ),
          ),
        ],
      ),
    );
  }

  int? _effectiveReceivingAccountId(
    List<DepositReceivingAccount> telebirrAccounts,
  ) {
    if (_selectedReceivingAccountId != null &&
        telebirrAccounts.any(
          (account) => account.id == _selectedReceivingAccountId,
        )) {
      return _selectedReceivingAccountId;
    }
    return telebirrAccounts.length == 1 ? telebirrAccounts.single.id : null;
  }

  String _telebirrRecipientLabel(DepositReceivingAccount account) {
    final nameParts = account.accountHolderName.trim().split(RegExp(r'\s+'));
    final firstName = nameParts.isEmpty ? '' : nameParts.first;
    return firstName.isEmpty
        ? account.accountNumber
        : '${account.accountNumber} ($firstName)';
  }

  Future<void> _copyPhoneNumber(String phoneNumber) async {
    final localizations = AppLocalizations.of(context)!;
    try {
      await Clipboard.setData(ClipboardData(text: phoneNumber));
    } catch (_) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(localizations.telebirrNumberCopyFailed)),
      );
      return;
    }
    if (!mounted) return;
    ScaffoldMessenger.of(
      context,
    ).showSnackBar(SnackBar(content: Text(localizations.telebirrNumberCopied)));
  }
}

class _WithdrawalsPane extends ConsumerStatefulWidget {
  const _WithdrawalsPane({required this.currency, required this.onCompleted});
  final String currency;
  final VoidCallback onCompleted;
  @override
  ConsumerState<_WithdrawalsPane> createState() => _WithdrawalsPaneState();
}

class _WithdrawalsPaneState extends ConsumerState<_WithdrawalsPane> {
  int _page = 0;
  int? _checkedPendingUserId;
  bool _checkingPending = false;
  String? _pendingRestoreError;

  Future<void> _openSubmission() async {
    final submitted = await Navigator.of(context).push<bool>(
      MaterialPageRoute<bool>(
        builder: (_) => WithdrawalSubmissionScreen(currency: widget.currency),
      ),
    );
    if (submitted != true || !mounted) return;
    setState(() => _page = 0);
    widget.onCompleted();
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(AppLocalizations.of(context)!.withdrawalSubmitted),
      ),
    );
  }

  Future<void> _openRestoredPendingWithdrawal(int userId) async {
    if (_checkingPending || _checkedPendingUserId == userId) return;
    _checkingPending = true;
    try {
      final pending = await ref
          .read(pendingWithdrawalStorageProvider)
          .read(userId);
      if (!mounted) return;
      _checkedPendingUserId = userId;
      if (pending != null &&
          ref.read(authSessionControllerProvider).session?.user.id == userId) {
        await _openSubmission();
      }
    } catch (_) {
      if (mounted) {
        _checkedPendingUserId = userId;
        setState(
          () => _pendingRestoreError =
              'Unable to restore the pending withdrawal securely.',
        );
      }
    } finally {
      _checkingPending = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    final async = ref.watch(walletWithdrawalsProvider(_page));
    final userId = ref.watch(authSessionControllerProvider).session?.user.id;
    if (userId != null &&
        _checkedPendingUserId != userId &&
        !_checkingPending) {
      unawaited(_openRestoredPendingWithdrawal(userId));
    }
    return ListView(
      padding: const EdgeInsets.fromLTRB(12, 20, 12, 16),
      children: [
        SizedBox(
          width: double.infinity,
          height: 48,
          child: FilledButton.icon(
            key: const ValueKey('wallet-open-withdrawal-form-button'),
            style: FilledButton.styleFrom(
              backgroundColor: const Color(0xFFB84500),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(9),
              ),
            ),
            onPressed: _openSubmission,
            icon: const Icon(Icons.north_east_rounded),
            label: Text(AppLocalizations.of(context)!.requestWithdrawal),
          ),
        ),
        if (_pendingRestoreError != null) ...[
          const SizedBox(height: 8),
          Text(
            _pendingRestoreError!,
            style: TextStyle(color: Theme.of(context).colorScheme.error),
          ),
        ],
        const SizedBox(height: 12),
        async.when(
          loading: () => const Center(child: CircularProgressIndicator()),
          error: (e, s) => Text(
            userFacingApiError(e, AppLocalizations.of(context)!) ??
                'Unable to load withdrawals',
          ),
          data: (result) => Column(
            children: [
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    AppLocalizations.of(context)!.withdrawalHistoryTitle,
                    style: Theme.of(context).textTheme.headlineSmall?.copyWith(
                      color: const Color(0xFF10264A),
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                  const SizedBox(height: 12),
                  if (result.content.isEmpty)
                    SizedBox(
                      height: 150,
                      child: Center(
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            const Icon(
                              Icons.receipt_long_outlined,
                              size: 34,
                              color: Color(0xFF718096),
                            ),
                            const SizedBox(height: 10),
                            Text(
                              AppLocalizations.of(
                                context,
                              )!.noWithdrawalRequests,
                              style: Theme.of(context).textTheme.titleMedium
                                  ?.copyWith(color: const Color(0xFF526176)),
                            ),
                          ],
                        ),
                      ),
                    )
                  else
                    for (final r in result.content)
                      ListTile(
                        visualDensity: const VisualDensity(vertical: -2),
                        minVerticalPadding: 0,
                        contentPadding: EdgeInsets.zero,
                        leading: Icon(
                          Icons.north_east_rounded,
                          color: Theme.of(context).colorScheme.primary,
                        ),
                        title: Row(
                          children: [
                            Expanded(
                              child: Text(
                                '${formatCurrencyAmount(r.amount, r.currency, Localizations.localeOf(context).toLanguageTag())} · ${r.destinationType}',
                                style: Theme.of(context).textTheme.titleSmall,
                              ),
                            ),
                            Text(
                              r.status,
                              style: Theme.of(context).textTheme.labelSmall,
                            ),
                          ],
                        ),
                        subtitle: Text(
                          '${r.accountName}${r.transferReference == null ? '' : ' · Ref ${r.transferReference}'}${r.reviewNote == null ? '' : ' · ${r.reviewNote}'}\n${EthiopianDateTime.deviceDateTime(r.createdAt, languageCode: Localizations.localeOf(context).languageCode)}',
                        ),
                      ),
                ],
              ),
              if (result.totalPages > 1)
                Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    IconButton(
                      onPressed: _page > 0
                          ? () => setState(() => _page--)
                          : null,
                      icon: const Icon(Icons.chevron_left),
                    ),
                    Text(
                      '${AppLocalizations.of(context)!.walletPageLabel} ${_page + 1}',
                    ),
                    IconButton(
                      onPressed: _page + 1 < result.totalPages
                          ? () => setState(() => _page++)
                          : null,
                      icon: const Icon(Icons.chevron_right),
                    ),
                  ],
                ),
            ],
          ),
        ),
      ],
    );
  }
}

class WithdrawalSubmissionScreen extends ConsumerStatefulWidget {
  const WithdrawalSubmissionScreen({super.key, required this.currency});

  final String currency;

  @override
  ConsumerState<WithdrawalSubmissionScreen> createState() =>
      _WithdrawalSubmissionScreenState();
}

class _WithdrawalSubmissionScreenState
    extends ConsumerState<WithdrawalSubmissionScreen> {
  final _formKey = GlobalKey<FormState>();
  final _amount = TextEditingController();
  final _name = TextEditingController();
  final _phone = TextEditingController();
  final _bank = TextEditingController();
  final _account = TextEditingController();
  String _type = 'TELEBIRR';
  bool _busy = false;
  String? _error;
  WithdrawalRequest? _pendingRequest;
  String? _pendingIdempotencyKey;
  int? _pendingUserId;
  bool _withdrawalOutcomeUnknown = false;
  bool _restoringPending = false;
  bool _pendingRestoreFailed = false;
  Map<String, dynamic>? _withdrawalLimits;

  @override
  void initState() {
    super.initState();
    Future<void>.microtask(() async {
      try {
        final limits = await ref
            .read(walletRepositoryProvider)
            .getWithdrawalLimits();
        if (mounted) setState(() => _withdrawalLimits = limits);
      } catch (_) {
        // The request remains server-validated if the informational limits endpoint is unavailable.
      }
    });
  }

  Future<void> _restorePendingWithdrawal(int userId) async {
    if (_restoringPending) return;
    _restoringPending = true;
    _pendingRestoreFailed = false;
    try {
      final pending = await ref
          .read(pendingWithdrawalStorageProvider)
          .read(userId);
      if (!mounted) return;
      setState(() {
        _pendingUserId = userId;
        _pendingRequest = pending?.request;
        _pendingIdempotencyKey = pending?.idempotencyKey;
        _withdrawalOutcomeUnknown = pending != null;
        if (pending != null) {
          _amount.text = pending.request.amount.toString();
          _name.text = pending.request.accountName;
          _phone.text = pending.request.phoneNumber ?? '';
          _bank.text = pending.request.bankName ?? '';
          _account.text = pending.request.accountNumber ?? '';
          _type = pending.request.destinationType;
        }
      });
    } catch (_) {
      if (mounted) {
        setState(() {
          _pendingUserId = userId;
          _pendingRestoreFailed = true;
          _error = AppLocalizations.of(context)!.walletPendingRestoreError;
        });
      }
    } finally {
      _restoringPending = false;
      if (mounted) setState(() {});
    }
  }

  void _populateTelebirrDetails(UserProfile? user) {
    if (_type != 'TELEBIRR' || user == null) return;
    _name.text = user.displayName;
    _phone.text = user.phoneNumber;
  }

  void _cancelSubmission() {
    if (_busy || _restoringPending || _withdrawalOutcomeUnknown) return;
    _amount.clear();
    _name.clear();
    _phone.clear();
    _bank.clear();
    _account.clear();
    Navigator.of(context).pop(false);
  }

  @override
  void dispose() {
    _amount.dispose();
    _name.dispose();
    _phone.dispose();
    _bank.dispose();
    _account.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_pendingRequest != null) {
      await _submitPendingWithdrawal();
      return;
    }
    if (!_formKey.currentState!.validate()) return;
    final session = ref.read(authSessionControllerProvider).session;
    if (session == null) return;
    setState(() {
      _pendingRequest = WithdrawalRequest(
        amount: num.parse(_amount.text.trim()),
        currency: widget.currency,
        destinationType: _type,
        accountName: _name.text.trim(),
        phoneNumber: _type == 'TELEBIRR' ? _phone.text.trim() : null,
        bankName: _type == 'BANK' ? _bank.text.trim() : null,
        accountNumber: _type == 'BANK' ? _account.text.trim() : null,
      );
      _pendingIdempotencyKey = const Uuid().v4();
      _pendingUserId = session.user.id;
      _withdrawalOutcomeUnknown = false;
      _error = null;
    });
    await _submitPendingWithdrawal();
  }

  Future<void> _submitPendingWithdrawal() async {
    final request = _pendingRequest;
    final key = _pendingIdempotencyKey;
    final userId = _pendingUserId;
    if (request == null || key == null || userId == null || _busy) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(pendingWithdrawalStorageProvider)
          .write(
            userId,
            PendingWithdrawal(request: request, idempotencyKey: key),
          );
      if (mounted) setState(() => _withdrawalOutcomeUnknown = true);
    } catch (_) {
      if (mounted) {
        setState(() {
          _error =
              'Unable to save this withdrawal securely. Try again before submitting.';
          _busy = false;
        });
      }
      return;
    }
    try {
      await ref.read(walletRepositoryProvider).submitWithdrawal(request, key);
      try {
        await ref.read(pendingWithdrawalStorageProvider).clear(userId);
      } catch (_) {
        // If secure deletion is temporarily unavailable, a replay uses the same server key.
      }
      if (!mounted) return;
      setState(() {
        _pendingRequest = null;
        _pendingIdempotencyKey = null;
        _withdrawalOutcomeUnknown = false;
        _amount.clear();
        _name.clear();
        _phone.clear();
        _bank.clear();
        _account.clear();
        _busy = false;
      });
      await WidgetsBinding.instance.endOfFrame;
      if (mounted) Navigator.of(context).pop(true);
    } catch (e) {
      if (mounted) {
        final parsed = normalizeApiError(e);
        setState(() {
          _error = parsed.cancelled
              ? null
              : (userFacingApiError(e, AppLocalizations.of(context)!) ??
                    'Unable to submit withdrawal request.');
          _withdrawalOutcomeUnknown = parsed.outcomeUnknown;
        });
        if (!parsed.outcomeUnknown) {
          try {
            await ref.read(pendingWithdrawalStorageProvider).clear(userId);
          } catch (_) {}
          if (mounted) {
            setState(() {
              _pendingRequest = null;
              _pendingIdempotencyKey = null;
            });
          }
        }
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final user = ref.watch(authSessionControllerProvider).session?.user;
    if (user != null && _pendingUserId != user.id && !_restoringPending) {
      unawaited(_restorePendingWithdrawal(user.id));
    }
    _populateTelebirrDetails(user);
    return PopScope<bool>(
      canPop:
          !_busy &&
          !_restoringPending &&
          !_pendingRestoreFailed &&
          !_withdrawalOutcomeUnknown,
      child: Scaffold(
        key: const ValueKey('wallet-withdrawal-submission-screen'),
        appBar: AppBar(
          title: const Text('Withdraw funds'),
          leading: IconButton(
            onPressed:
                _busy ||
                    _restoringPending ||
                    _pendingRestoreFailed ||
                    _withdrawalOutcomeUnknown
                ? null
                : _cancelSubmission,
            icon: const Icon(Icons.arrow_back),
          ),
          actions: const [SupportShortcut()],
        ),
        body: ResponsiveContent(
          child: ListView(
            padding: const EdgeInsets.all(12),
            children: [
              SectionCard(
                child: Form(
                  key: _formKey,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'Withdrawal details',
                        style: Theme.of(context).textTheme.titleMedium,
                      ),
                      const SizedBox(height: 12),
                      if (_withdrawalLimits case final limits?)
                        Padding(
                          padding: const EdgeInsets.only(bottom: 12),
                          child: Container(
                            width: double.infinity,
                            padding: const EdgeInsets.all(12),
                            decoration: BoxDecoration(
                              color: Theme.of(
                                context,
                              ).colorScheme.surfaceContainerHighest,
                              borderRadius: BorderRadius.circular(12),
                            ),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  'Withdrawal limits',
                                  style: Theme.of(context).textTheme.labelLarge,
                                ),
                                const SizedBox(height: 4),
                                Text(
                                  '${formatCurrencyAmount(limits['minimumAmount'], null, Localizations.localeOf(context).toLanguageTag())}–${formatCurrencyAmount(limits['maximumAmount'], limits['currency'], Localizations.localeOf(context).toLanguageTag())} per request',
                                ),
                                Text(
                                  'Up to ${formatCurrencyAmount(limits['dailyAmountLimit'], limits['currency'], Localizations.localeOf(context).toLanguageTag())} and ${limits['dailyRequestLimit']} requests per day',
                                ),
                                Text(
                                  'Daily limits use ${limits['timeZone']} time',
                                ),
                              ],
                            ),
                          ),
                        ),
                      if (_withdrawalOutcomeUnknown)
                        const Padding(
                          padding: EdgeInsets.only(top: 8),
                          child: Text(
                            'The last response was not conclusive. Retry the saved request; its amount and destination are locked.',
                          ),
                        ),
                      DropdownButtonFormField<String>(
                        initialValue: _type,
                        decoration: const InputDecoration(labelText: 'Send to'),
                        items: const [
                          DropdownMenuItem(
                            value: 'TELEBIRR',
                            child: Text('Telebirr'),
                          ),
                          DropdownMenuItem(
                            value: 'BANK',
                            child: Text('Bank account'),
                          ),
                        ],
                        onChanged:
                            _busy ||
                                _withdrawalOutcomeUnknown ||
                                _restoringPending
                            ? null
                            : (v) => setState(() {
                                _type = v ?? 'TELEBIRR';
                                _populateTelebirrDetails(user);
                              }),
                      ),
                      const SizedBox(height: 8),
                      TextFormField(
                        controller: _amount,
                        key: const ValueKey('wallet-withdrawal-amount-field'),
                        enabled:
                            !_busy &&
                            !_restoringPending &&
                            !_withdrawalOutcomeUnknown,
                        keyboardType: const TextInputType.numberWithOptions(
                          decimal: true,
                        ),
                        decoration: InputDecoration(
                          labelText: 'Amount (${widget.currency})',
                        ),
                        validator: (v) {
                          final n = num.tryParse(v ?? '');
                          return n == null || n <= 0
                              ? 'Enter an amount greater than zero'
                              : null;
                        },
                      ),
                      const SizedBox(height: 8),
                      TextFormField(
                        controller: _name,
                        key: const ValueKey(
                          'wallet-withdrawal-account-name-field',
                        ),
                        readOnly:
                            _type == 'TELEBIRR' || _withdrawalOutcomeUnknown,
                        enabled: !_busy && !_restoringPending,
                        decoration: const InputDecoration(
                          labelText: 'Account holder name',
                        ),
                        validator: (v) =>
                            (v == null || v.trim().isEmpty) ? 'Required' : null,
                      ),
                      if (_type == 'TELEBIRR') const SizedBox(height: 8),
                      if (_type == 'TELEBIRR')
                        TextFormField(
                          controller: _phone,
                          readOnly: true,
                          decoration: const InputDecoration(
                            labelText: 'Telebirr phone number',
                          ),
                          validator: (v) => (v == null || v.trim().isEmpty)
                              ? 'Required'
                              : null,
                        ),
                      if (_type == 'BANK') ...[
                        const SizedBox(height: 8),
                        TextFormField(
                          controller: _bank,
                          enabled:
                              !_busy &&
                              !_restoringPending &&
                              !_withdrawalOutcomeUnknown,
                          decoration: const InputDecoration(
                            labelText: 'Bank name',
                          ),
                          validator: (v) => (v == null || v.trim().isEmpty)
                              ? 'Required'
                              : null,
                        ),
                        const SizedBox(height: 8),
                        TextFormField(
                          controller: _account,
                          enabled:
                              !_busy &&
                              !_restoringPending &&
                              !_withdrawalOutcomeUnknown,
                          decoration: const InputDecoration(
                            labelText: 'Account number',
                          ),
                          validator: (v) => (v == null || v.trim().isEmpty)
                              ? 'Required'
                              : null,
                        ),
                      ],
                      if (_error != null)
                        Text(
                          _error!,
                          style: TextStyle(
                            color: Theme.of(context).colorScheme.error,
                          ),
                        ),
                      if (_pendingRestoreFailed)
                        TextButton(
                          key: const ValueKey(
                            'wallet-retry-pending-withdrawal-restore',
                          ),
                          onPressed: () {
                            final userId = ref
                                .read(authSessionControllerProvider)
                                .session
                                ?.user
                                .id;
                            if (userId != null) {
                              unawaited(_restorePendingWithdrawal(userId));
                            }
                          },
                          child: Text(AppLocalizations.of(context)!.retry),
                        ),
                      const SizedBox(height: 8),
                      FilledButton(
                        key: const ValueKey('wallet-submit-withdrawal-button'),
                        onPressed:
                            _busy || _restoringPending || _pendingRestoreFailed
                            ? null
                            : _submit,
                        child: _busy
                            ? const SizedBox(
                                width: 18,
                                height: 18,
                                child: CircularProgressIndicator(
                                  strokeWidth: 2,
                                ),
                              )
                            : Text(
                                _pendingRequest != null &&
                                        _withdrawalOutcomeUnknown
                                    ? 'Retry pending withdrawal'
                                    : 'Request withdrawal',
                              ),
                      ),
                      const SizedBox(height: 8),
                      OutlinedButton(
                        onPressed:
                            _busy ||
                                _restoringPending ||
                                _pendingRestoreFailed ||
                                _withdrawalOutcomeUnknown
                            ? null
                            : _cancelSubmission,
                        child: Text(AppLocalizations.of(context)!.cancel),
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _TransfersPane extends StatelessWidget {
  const _TransfersPane({required this.onSubmit});

  final VoidCallback onSubmit;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    return SingleChildScrollView(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          SectionCard(
            child: SizedBox(
              width: double.infinity,
              child: FilledButton.icon(
                key: const ValueKey('wallet-open-transfer-form-button'),
                onPressed: onSubmit,
                icon: const Icon(Icons.north_east_rounded),
                label: Text(localizations.submitTransfer),
              ),
            ),
          ),
          const SizedBox(height: 16),
          const _PlayerTransferHistory(),
        ],
      ),
    );
  }
}

class TransferSubmissionScreen extends ConsumerStatefulWidget {
  const TransferSubmissionScreen({super.key, required this.currency});

  final String currency;

  @override
  ConsumerState<TransferSubmissionScreen> createState() =>
      _TransferSubmissionScreenState();
}

class _TransferSubmissionScreenState
    extends ConsumerState<TransferSubmissionScreen> {
  final TextEditingController _phoneController = TextEditingController();
  final TextEditingController _amountController = TextEditingController();
  final TextEditingController _noteController = TextEditingController();
  bool _restoringPendingTransfer = true;
  bool _pendingTransferRestoreFailed = false;
  bool _pendingTransferRestoreStarted = false;
  bool _lookingUp = false;
  bool _submitting = false;
  WalletRecipientLookup? _recipient;
  String? _errorMessage;
  ApiError? _apiError;
  WalletTransferRequest? _pendingTransfer;
  String? _transferIdempotencyKey;
  bool _transferOutcomeUnknown = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      final userId = ref.read(authSessionControllerProvider).session?.user.id;
      if (userId == null) {
        setState(() {
          _restoringPendingTransfer = false;
          _pendingTransferRestoreFailed = true;
          _errorMessage = AppLocalizations.of(context)!.errorGeneric;
        });
        return;
      }
      unawaited(_restorePendingTransfer(userId));
    });
  }

  Future<void> _restorePendingTransfer(int userId) async {
    if (_pendingTransferRestoreStarted) return;
    _pendingTransferRestoreStarted = true;
    setState(() {
      _restoringPendingTransfer = true;
      _pendingTransferRestoreFailed = false;
      _errorMessage = null;
    });
    try {
      final pending = await ref
          .read(pendingWalletMutationStorageProvider)
          .readTransfer(userId);
      if (!mounted) return;
      setState(() {
        _pendingTransfer = pending?.request;
        _recipient = pending?.recipient;
        _transferIdempotencyKey = pending?.idempotencyKey;
        _transferOutcomeUnknown = pending != null;
        if (pending != null) {
          _phoneController.text = pending.request.recipientPhoneNumber;
          _amountController.text = pending.request.amount.toString();
          _noteController.text = pending.request.note ?? '';
        }
      });
    } catch (_) {
      if (mounted) {
        setState(() {
          _pendingTransferRestoreFailed = true;
          _errorMessage = AppLocalizations.of(
            context,
          )!.walletPendingRestoreError;
        });
      }
    } finally {
      _restoringPendingTransfer = false;
      if (mounted) setState(() {});
    }
  }

  void _cancelTransferForm() {
    if (_submitting || _transferOutcomeUnknown) return;
    _phoneController.clear();
    _amountController.clear();
    _noteController.clear();
    Navigator.of(context).pop(false);
  }

  @override
  void dispose() {
    _phoneController.dispose();
    _amountController.dispose();
    _noteController.dispose();
    super.dispose();
  }

  Future<void> _lookupRecipient() async {
    final phone = _phoneController.text.trim();
    if (phone.isEmpty) {
      setState(
        () => _errorMessage = AppLocalizations.of(
          context,
        )!.recipientPhoneRequired,
      );
      return;
    }

    setState(() {
      _lookingUp = true;
      _errorMessage = null;
      _apiError = null;
      _recipient = null;
    });

    try {
      final lookup = await ref
          .read(walletRepositoryProvider)
          .lookupRecipient(phone);
      if (!mounted) return;
      setState(() => _recipient = lookup);
    } catch (error) {
      if (!mounted) return;
      final parsed = normalizeApiError(error);
      setState(() {
        _apiError = parsed;
        _errorMessage = parsed.cancelled
            ? null
            : parsed.userMessage(AppLocalizations.of(context)!);
      });
    } finally {
      if (mounted) {
        setState(() => _lookingUp = false);
      }
    }
  }

  Future<void> _submitTransfer() async {
    if (_submitting ||
        _restoringPendingTransfer ||
        _pendingTransferRestoreFailed) {
      return;
    }
    if (_pendingTransfer == null) {
      final amount = num.tryParse(_amountController.text.trim());
      if (_recipient == null) {
        setState(
          () => _errorMessage = AppLocalizations.of(
            context,
          )!.lookupRecipientFirst,
        );
        return;
      }
      if (amount == null || amount <= 0) {
        setState(
          () => _errorMessage = AppLocalizations.of(
            context,
          )!.transferAmountInvalid,
        );
        return;
      }
      _pendingTransfer = WalletTransferRequest(
        recipientPhoneNumber: _recipient!.normalizedPhone,
        amount: amount,
        currency: widget.currency,
        note: _noteController.text.trim().isEmpty
            ? null
            : _noteController.text.trim(),
      );
      _transferIdempotencyKey = const Uuid().v4();
    }
    final request = _pendingTransfer!;
    final recipient = _recipient!;
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(AppLocalizations.of(context)!.sendTransfer),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(AppLocalizations.of(context)!.recipientPreviewTitle),
            const SizedBox(height: 8),
            Text(recipient.displayName),
            Text(recipient.normalizedPhone),
            const SizedBox(height: 12),
            Text(
              formatCurrencyAmount(
                request.amount,
                request.currency,
                Localizations.localeOf(context).toLanguageTag(),
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(false),
            child: Text(AppLocalizations.of(context)!.cancel),
          ),
          FilledButton(
            onPressed: () => Navigator.of(dialogContext).pop(true),
            child: Text(AppLocalizations.of(context)!.confirm),
          ),
        ],
      ),
    );
    if (!mounted) return;
    if (confirmed != true) {
      if (!_transferOutcomeUnknown) {
        setState(() {
          _pendingTransfer = null;
          _transferIdempotencyKey = null;
        });
      }
      return;
    }

    final idempotencyKey = _transferIdempotencyKey ?? const Uuid().v4();
    final userId = ref.read(authSessionControllerProvider).session?.user.id;
    if (userId == null) {
      setState(
        () => _errorMessage = AppLocalizations.of(context)!.errorGeneric,
      );
      return;
    }

    setState(() {
      _submitting = true;
      _transferIdempotencyKey = idempotencyKey;
      _errorMessage = null;
      _apiError = null;
    });

    try {
      await ref
          .read(pendingWalletMutationStorageProvider)
          .writeTransfer(
            userId,
            PendingWalletTransfer(
              request: request,
              recipient: recipient,
              idempotencyKey: idempotencyKey,
            ),
          );
    } catch (_) {
      if (mounted) {
        setState(() {
          _errorMessage = AppLocalizations.of(context)!.walletPendingSaveError;
          _submitting = false;
          if (!_transferOutcomeUnknown) {
            _pendingTransfer = null;
            _transferIdempotencyKey = null;
          }
        });
      }
      return;
    }
    setState(() => _transferOutcomeUnknown = true);
    try {
      await ref
          .read(walletRepositoryProvider)
          .submitTransfer(request, idempotencyKey);
      try {
        await ref
            .read(pendingWalletMutationStorageProvider)
            .clearTransfer(userId);
      } catch (_) {
        // A replay with the same key safely recovers a committed transfer.
      }
      if (!mounted) return;
      setState(() {
        _recipient = null;
        _pendingTransfer = null;
        _transferIdempotencyKey = null;
        _transferOutcomeUnknown = false;
        _phoneController.clear();
        _amountController.clear();
        _noteController.clear();
        _submitting = false;
      });
      await WidgetsBinding.instance.endOfFrame;
      if (mounted) Navigator.of(context).pop(true);
    } catch (error) {
      if (!mounted) return;
      final parsed = normalizeApiError(error);
      setState(() {
        _apiError = parsed;
        _errorMessage = parsed.cancelled
            ? null
            : parsed.userMessage(AppLocalizations.of(context)!);
        _transferOutcomeUnknown = parsed.outcomeUnknown;
        if (!parsed.outcomeUnknown) {
          _pendingTransfer = null;
          _transferIdempotencyKey = null;
        }
      });
      if (!parsed.outcomeUnknown) {
        try {
          await ref
              .read(pendingWalletMutationStorageProvider)
              .clearTransfer(userId);
        } catch (_) {
          // A definitive rejection cannot debit funds; the next request saves a new key.
        }
      }
    } finally {
      if (mounted) {
        setState(() => _submitting = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final phoneError = fieldErrorMessage(
      _apiError,
      'recipientPhoneNumber',
      localizations,
    );
    final amountError = fieldErrorMessage(_apiError, 'amount', localizations);
    final hasInlineError = phoneError != null || amountError != null;
    return PopScope<bool>(
      canPop:
          !_submitting &&
          !_restoringPendingTransfer &&
          !_pendingTransferRestoreFailed &&
          !_transferOutcomeUnknown,
      child: Scaffold(
        key: const ValueKey('wallet-transfer-submission-screen'),
        appBar: AppBar(
          title: Text(localizations.submitTransfer),
          leading: IconButton(
            onPressed:
                _submitting ||
                    _restoringPendingTransfer ||
                    _pendingTransferRestoreFailed ||
                    _transferOutcomeUnknown
                ? null
                : _cancelTransferForm,
            icon: const Icon(Icons.arrow_back),
          ),
          actions: const [SupportShortcut()],
        ),
        body: ResponsiveContent(
          child: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              SectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      localizations.sendMoneyTitle,
                      style: Theme.of(context).textTheme.titleLarge,
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: _phoneController,
                      keyboardType: TextInputType.phone,
                      readOnly:
                          _transferOutcomeUnknown ||
                          _restoringPendingTransfer ||
                          _pendingTransferRestoreFailed,
                      decoration: InputDecoration(
                        labelText: localizations.recipientPhoneLabel,
                        errorText: phoneError,
                      ),
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: _amountController,
                      keyboardType: TextInputType.number,
                      readOnly:
                          _transferOutcomeUnknown ||
                          _restoringPendingTransfer ||
                          _pendingTransferRestoreFailed,
                      decoration: InputDecoration(
                        labelText:
                            '${localizations.amountLabel} (${widget.currency})',
                        errorText: amountError,
                      ),
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: _noteController,
                      readOnly:
                          _transferOutcomeUnknown ||
                          _restoringPendingTransfer ||
                          _pendingTransferRestoreFailed,
                      decoration: InputDecoration(
                        labelText: localizations.transferNoteOptionalLabel,
                      ),
                      maxLines: 2,
                    ),
                    const SizedBox(height: 12),
                    Wrap(
                      spacing: 12,
                      runSpacing: 12,
                      children: [
                        OutlinedButton(
                          onPressed:
                              _submitting ||
                                  _restoringPendingTransfer ||
                                  _pendingTransferRestoreFailed ||
                                  _transferOutcomeUnknown
                              ? null
                              : _cancelTransferForm,
                          child: Text(localizations.cancel),
                        ),
                        OutlinedButton(
                          onPressed:
                              _lookingUp ||
                                  _restoringPendingTransfer ||
                                  _pendingTransferRestoreFailed ||
                                  _transferOutcomeUnknown
                              ? null
                              : _lookupRecipient,
                          child: Text(
                            _lookingUp
                                ? localizations.lookingUpRecipient
                                : localizations.lookupRecipient,
                          ),
                        ),
                        FilledButton(
                          key: const ValueKey('wallet-submit-transfer-button'),
                          onPressed:
                              _submitting ||
                                  _restoringPendingTransfer ||
                                  _pendingTransferRestoreFailed
                              ? null
                              : _submitTransfer,
                          child: Text(
                            _submitting
                                ? localizations.sendingTransfer
                                : _restoringPendingTransfer
                                ? localizations.loading
                                : _transferOutcomeUnknown
                                ? localizations.retry
                                : localizations.sendTransfer,
                          ),
                        ),
                      ],
                    ),
                    if (_errorMessage != null && !hasInlineError) ...[
                      const SizedBox(height: 12),
                      Text(
                        _errorMessage!,
                        style: TextStyle(
                          color: Theme.of(context).colorScheme.error,
                        ),
                      ),
                    ],
                    if (_pendingTransferRestoreFailed)
                      TextButton(
                        key: const ValueKey(
                          'wallet-retry-pending-transfer-restore',
                        ),
                        onPressed: () {
                          _pendingTransferRestoreStarted = false;
                          final userId = ref
                              .read(authSessionControllerProvider)
                              .session
                              ?.user
                              .id;
                          if (userId != null) {
                            unawaited(_restorePendingTransfer(userId));
                          }
                        },
                        child: Text(localizations.retry),
                      ),
                  ],
                ),
              ),
              const SizedBox(height: 16),
              SectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      localizations.recipientPreviewTitle,
                      style: Theme.of(context).textTheme.titleMedium,
                    ),
                    const SizedBox(height: 8),
                    if (_recipient == null)
                      Text(localizations.lookupRecipientHint)
                    else ...[
                      Text(_recipient!.displayName),
                      Text(_recipient!.normalizedPhone),
                    ],
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _PlayerTransferHistory extends ConsumerStatefulWidget {
  const _PlayerTransferHistory();

  @override
  ConsumerState<_PlayerTransferHistory> createState() =>
      _PlayerTransferHistoryState();
}

class _PlayerTransferHistoryState
    extends ConsumerState<_PlayerTransferHistory> {
  int _page = 0;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final history = ref.watch(walletTransfersProvider(_page));
    return SectionCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            localizations.transferHistoryTitle,
            style: Theme.of(context).textTheme.titleMedium,
          ),
          const SizedBox(height: 8),
          history.when(
            loading: () => Padding(
              padding: const EdgeInsets.symmetric(vertical: 16),
              child: Center(child: Text(localizations.loading)),
            ),
            error: (error, stack) => Text(
              userFacingApiError(error, localizations) ??
                  localizations.errorGeneric,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
            data: (result) {
              if (result.content.isEmpty && _page == 0) {
                return Padding(
                  padding: const EdgeInsets.symmetric(vertical: 12),
                  child: Text(localizations.transferHistoryEmpty),
                );
              }
              return Column(
                children: [
                  for (final transfer in result.content)
                    ListTile(
                      visualDensity: const VisualDensity(vertical: -2),
                      minVerticalPadding: 0,
                      contentPadding: EdgeInsets.zero,
                      leading: Icon(
                        Icons.north_east_rounded,
                        color: Theme.of(context).colorScheme.primary,
                      ),
                      title: Row(
                        children: [
                          Expanded(
                            child: Text(
                              formatCurrencyAmount(
                                transfer.amount,
                                transfer.currency,
                                localizations.localeName,
                              ),
                              style: Theme.of(context).textTheme.titleSmall,
                            ),
                          ),
                          Text(
                            transfer.status,
                            style: Theme.of(context).textTheme.labelSmall,
                          ),
                        ],
                      ),
                      subtitle: Text(
                        '${localizations.recipientPhoneLabel}: ${transfer.recipientPhoneNumber}\n${EthiopianDateTime.deviceDateTime(transfer.createdAt, languageCode: Localizations.localeOf(context).languageCode)}',
                      ),
                    ),
                  if (result.totalPages > 1)
                    Row(
                      mainAxisAlignment: MainAxisAlignment.end,
                      children: [
                        IconButton(
                          tooltip: localizations.previous,
                          onPressed: _page > 0
                              ? () => setState(() => _page--)
                              : null,
                          icon: const Icon(Icons.chevron_left),
                        ),
                        Text('${_page + 1} / ${result.totalPages}'),
                        IconButton(
                          tooltip: localizations.next,
                          onPressed: _page + 1 < result.totalPages
                              ? () => setState(() => _page++)
                              : null,
                          icon: const Icon(Icons.chevron_right),
                        ),
                      ],
                    ),
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}

class _TransactionsPane extends StatelessWidget {
  const _TransactionsPane({
    required this.asyncValue,
    required this.page,
    required this.canGoPrevious,
    required this.canGoNext,
    required this.onPrev,
    required this.onNext,
    required this.localizations,
  });

  final AsyncValue<PageResult<WalletTransaction>> asyncValue;
  final int page;
  final bool canGoPrevious;
  final bool canGoNext;
  final VoidCallback onPrev;
  final VoidCallback onNext;
  final AppLocalizations localizations;

  @override
  Widget build(BuildContext context) {
    return asyncValue.when(
      loading: () => Center(child: Text(localizations.loading)),
      error: (error, stack) => AppStatusView(
        title: localizations.errorGeneric,
        message:
            userFacingApiError(error, localizations) ??
            localizations.errorGeneric,
      ),
      data: (result) {
        if (result.content.isEmpty) {
          return AppStatusView(
            title: localizations.emptyState,
            message: localizations.transactionHistoryEmpty,
          );
        }
        return Column(
          children: [
            Expanded(
              child: ListView(
                children: [
                  SectionCard(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          localizations.transactionsTitle,
                          style: Theme.of(context).textTheme.titleMedium,
                        ),
                        const SizedBox(height: 8),
                        for (final displayGroup in groupWalletTransactions(
                          result.content,
                        ))
                          Builder(
                            builder: (context) {
                              final entry = displayGroup.transaction;
                              final campaignReward = isWalletCampaignReward(
                                entry.transactionType,
                              );
                              final outgoing = entry.transactionType.endsWith(
                                '_DEBIT',
                              );
                              final incoming = entry.transactionType.endsWith(
                                '_CREDIT',
                              );
                              final directionColor = outgoing
                                  ? Colors.red.shade700
                                  : incoming
                                  ? Colors.green.shade700
                                  : Theme.of(context).colorScheme.secondary;
                              final transactionDate =
                                  EthiopianDateTime.deviceDateTime(
                                    entry.createdAt,
                                    languageCode: Localizations.localeOf(
                                      context,
                                    ).languageCode,
                                  );
                              return ListTile(
                                contentPadding: EdgeInsets.zero,
                                leading: CircleAvatar(
                                  radius: 18,
                                  backgroundColor: directionColor.withValues(
                                    alpha: 0.12,
                                  ),
                                  child: Icon(
                                    outgoing
                                        ? Icons.north_east_rounded
                                        : incoming
                                        ? Icons.south_west_rounded
                                        : Icons.swap_horiz_rounded,
                                    color: directionColor,
                                    size: 19,
                                  ),
                                ),
                                title: Text(
                                  campaignReward
                                      ? walletTransactionCampaignName(
                                          localizations,
                                          entry.transactionType,
                                          entry.note,
                                        )
                                      : walletTransactionDisplayLabel(
                                          localizations,
                                          entry,
                                          ticketCount: displayGroup.ticketCount,
                                        ),
                                  style: Theme.of(context).textTheme.titleSmall,
                                ),
                                subtitle: Text(
                                  '${formatCurrencyAmount(displayGroup.amount, entry.currency, localizations.localeName)} · $transactionDate',
                                ),
                                trailing: Text(
                                  formatCurrencyAmount(
                                    entry.balanceAfter,
                                    null,
                                    localizations.localeName,
                                  ),
                                ),
                              );
                            },
                          ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 12,
              runSpacing: 8,
              children: [
                Text(
                  '${localizations.walletPageLabel} ${page + 1}/${max(1, result.totalPages)}',
                ),
                Wrap(
                  spacing: 4,
                  runSpacing: 4,
                  children: [
                    TextButton(
                      onPressed: canGoPrevious ? onPrev : null,
                      child: Text(localizations.previous),
                    ),
                    TextButton(
                      onPressed: canGoNext ? onNext : null,
                      child: Text(localizations.next),
                    ),
                  ],
                ),
              ],
            ),
          ],
        );
      },
    );
  }
}

class _DepositsPane extends StatelessWidget {
  const _DepositsPane({
    required this.asyncValue,
    required this.page,
    required this.canGoPrevious,
    required this.canGoNext,
    required this.onPrev,
    required this.onNext,
    required this.onRefresh,
    required this.localizations,
  });

  final AsyncValue<PageResult<DepositClaim>> asyncValue;
  final int page;
  final bool canGoPrevious;
  final bool canGoNext;
  final VoidCallback onPrev;
  final VoidCallback onNext;
  final VoidCallback onRefresh;
  final AppLocalizations localizations;

  @override
  Widget build(BuildContext context) {
    return asyncValue.when(
      loading: () => Center(child: Text(localizations.loading)),
      error: (error, stack) => AppStatusView(
        title: localizations.errorGeneric,
        message:
            userFacingApiError(error, localizations) ??
            localizations.errorGeneric,
        onAction: onRefresh,
      ),
      data: (result) {
        if (result.content.isEmpty) {
          return AppStatusView(
            title: localizations.emptyState,
            message: localizations.depositHistoryEmpty,
          );
        }
        return Column(
          children: [
            Expanded(
              child: SectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            localizations.depositHistoryTitle,
                            style: Theme.of(context).textTheme.titleMedium,
                          ),
                        ),
                        IconButton(
                          onPressed: onRefresh,
                          tooltip: localizations.refresh,
                          icon: const Icon(Icons.refresh_rounded),
                        ),
                      ],
                    ),
                    const SizedBox(height: 8),
                    for (final entry in result.content)
                      ListTile(
                        contentPadding: EdgeInsets.zero,
                        leading: Icon(
                          Icons.south_west_rounded,
                          color: Theme.of(context).colorScheme.primary,
                        ),
                        title: Row(
                          children: [
                            Expanded(
                              child: Text(
                                formatCurrencyAmount(
                                  entry.submittedCashAmount,
                                  entry.currency,
                                  Localizations.localeOf(
                                    context,
                                  ).toLanguageTag(),
                                ),
                                style: Theme.of(context).textTheme.titleSmall,
                              ),
                            ),
                            Flexible(
                              child: Text(
                                depositClaimStatusLabel(localizations, entry),
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                textAlign: TextAlign.end,
                                style: Theme.of(context).textTheme.labelSmall,
                              ),
                            ),
                          ],
                        ),
                        subtitle: Text(
                          '${entry.normalizedTelebirrReference}\n'
                          '${entry.paymentInstructions?.providerName ?? localizations.statusPending} · '
                          '${EthiopianDateTime.deviceDateTime(entry.submittedAt, languageCode: Localizations.localeOf(context).languageCode)}\n'
                          '${depositClaimStatusDescription(localizations, entry)}',
                        ),
                      ),
                  ],
                ),
              ),
            ),
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 12,
              runSpacing: 8,
              children: [
                Text(
                  '${localizations.walletPageLabel} ${page + 1}/${max(1, result.totalPages)}',
                ),
                Wrap(
                  spacing: 4,
                  runSpacing: 4,
                  children: [
                    TextButton(
                      onPressed: canGoPrevious ? onPrev : null,
                      child: Text(localizations.previous),
                    ),
                    TextButton(
                      onPressed: canGoNext ? onNext : null,
                      child: Text(localizations.next),
                    ),
                  ],
                ),
              ],
            ),
          ],
        );
      },
    );
  }
}

bool _walletTabsNeedScrolling(BuildContext context, List<String> labels) {
  final theme = Theme.of(context);
  final style =
      (theme.tabBarTheme.labelStyle ??
              theme.textTheme.titleSmall ??
              const TextStyle(fontSize: 14, fontWeight: FontWeight.w700))
          .copyWith(fontWeight: FontWeight.w800);
  final textScaler = MediaQuery.textScalerOf(context);
  final textDirection = Directionality.of(context);
  final textWidth = labels.fold<double>(0, (total, label) {
    final painter = TextPainter(
      text: TextSpan(text: label, style: style),
      textDirection: textDirection,
      textScaler: textScaler,
      maxLines: 1,
    )..layout();
    return total + painter.width;
  });
  final requiredWidth = textWidth + labels.length * 24 + 16;
  return requiredWidth > MediaQuery.sizeOf(context).width;
}

class _WalletBalanceBanner extends StatelessWidget {
  const _WalletBalanceBanner({
    required this.balance,
    required this.referralCode,
    required this.hideBalances,
    required this.onToggleVisibility,
  });
  final WalletBalance balance;
  final String referralCode;
  final bool hideBalances;
  final VoidCallback onToggleVisibility;

  static double heightFor({
    required double textScale,
    required bool hasReferralCode,
  }) =>
      max(122.0, 112 * textScale + 10) + (hasReferralCode ? 26 * textScale : 0);

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return SizedBox(
      height: heightFor(
        textScale: MediaQuery.textScalerOf(context).scale(14) / 14,
        hasReferralCode: referralCode.isNotEmpty,
      ),
      child: DecoratedBox(
        decoration: const BoxDecoration(color: Color(0xFF10264A)),
        child: Padding(
          padding: const EdgeInsets.fromLTRB(20, 5, 20, 10),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Expanded(
                    child: Text(
                      l.totalBalance,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(color: Colors.white, fontSize: 16),
                    ),
                  ),
                  Flexible(
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      alignment: AlignmentDirectional.centerEnd,
                      child: Text(
                        hideBalances
                            ? '••••'
                            : formatCurrencyAmount(
                                balance.totalBalance,
                                balance.currency,
                                l.localeName,
                              ),
                        maxLines: 1,
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 28,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                  ),
                  IconButton(
                    constraints: const BoxConstraints(
                      minWidth: 36,
                      minHeight: 36,
                    ),
                    padding: const EdgeInsets.only(left: 6),
                    visualDensity: VisualDensity.compact,
                    tooltip: hideBalances ? l.showBalances : l.hideBalances,
                    onPressed: onToggleVisibility,
                    icon: Icon(
                      hideBalances ? Icons.visibility_off : Icons.visibility,
                      color: Colors.white,
                      size: 18,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 7),
              const Divider(color: Color(0xFF40516D), height: 1),
              const SizedBox(height: 10),
              Row(
                children: [
                  Expanded(
                    child: _BalanceFigure(
                      label: l.availableBalanceLabel,
                      value: balance.availableBalance,
                      currency: balance.currency,
                      hideBalance: hideBalances,
                    ),
                  ),
                  Container(
                    width: 1,
                    height: 34,
                    color: const Color(0xFF40516D),
                  ),
                  const SizedBox(width: 18),
                  Expanded(
                    child: Row(
                      children: [
                        Expanded(
                          child: _BalanceFigure(
                            label: l.promotionalBalanceLabel,
                            value: balance.promotionalBalance,
                            currency: balance.currency,
                            hideBalance: hideBalances,
                          ),
                        ),
                        Tooltip(
                          message: l.promotionalBalanceRestrictionHelp,
                          child: const Icon(
                            Icons.info_outline,
                            size: 16,
                            color: Color(0xFF9ACBFF),
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
              if (referralCode.isNotEmpty) ...[
                const SizedBox(height: 5),
                Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: SelectableText(
                    '${l.yourReferralCode}: $referralCode',
                    key: const ValueKey('player-referral-code'),
                    maxLines: 1,
                    style: const TextStyle(
                      color: Color(0xFFDAE8FF),
                      fontSize: 12,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

class _BalanceFigure extends StatelessWidget {
  const _BalanceFigure({
    required this.label,
    required this.value,
    required this.currency,
    required this.hideBalance,
  });

  final String label;
  final num value;
  final String currency;
  final bool hideBalance;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    mainAxisSize: MainAxisSize.min,
    children: [
      Text(
        label,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: const TextStyle(color: Color(0xFFDAE8FF), fontSize: 12),
      ),
      Text(
        hideBalance
            ? '••••'
            : formatCurrencyAmount(
                value,
                currency,
                Localizations.localeOf(context).toLanguageTag(),
              ),
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: const TextStyle(
          color: Colors.white,
          fontSize: 15,
          fontWeight: FontWeight.w700,
        ),
      ),
    ],
  );
}
