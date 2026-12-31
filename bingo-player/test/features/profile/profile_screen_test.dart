import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/core/storage/player_preferences.dart';
import 'package:bingo_player/src/core/storage/session_storage.dart';
import 'package:bingo_player/src/features/auth/data/auth_api.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/features/auth/data/auth_repository.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/player_content/data/player_content_api.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:bingo_player/src/features/lobby/presentation/general_game_rules_screen.dart';
import 'package:bingo_player/src/features/profile/presentation/profile_screen.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_api.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_repository.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:bingo_player/src/core/localization/player_localization_delegates.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  setUp(() async {
    SharedPreferences.setMockInitialValues({});
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(
          const MethodChannel('bingo_player/notifications'),
          (call) async {
            if (call.method == 'notificationPermissionGranted') return false;
            if (call.method == 'getTimeZoneId') return 'UTC';
            return null;
          },
        );
  });

  testWidgets(
    'profile puts identity before balance and referral, with working copy',
    (tester) async {
      String? copiedText;
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(SystemChannels.platform, (call) async {
            if (call.method == 'Clipboard.setData') {
              copiedText = (call.arguments as Map)['text'] as String;
            }
            return null;
          });
      addTearDown(
        () => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
            .setMockMethodCallHandler(SystemChannels.platform, null),
      );
      final api = _ProfileApi()..profile = _user(referralCode: 'ABC123');
      final container = await _mount(tester, api, _ProfileContentApi());
      addTearDown(container.dispose);
      tester.view.physicalSize = const Size(390, 844);
      await tester.pumpAndSettle();
      final identity = find.byKey(const ValueKey('profile-identity-card'));
      final balance = find.byKey(const ValueKey('profile-balance-card'));
      final referral = find.byKey(const ValueKey('profile-referral-card'));
      expect(find.text('••••'), findsNWidgets(3));
      await tester.tap(find.byTooltip('Show balances'));
      await tester.pumpAndSettle();
      expect(find.textContaining('125.50'), findsWidgets);
      expect(
        tester.getTopLeft(identity).dy,
        lessThan(tester.getTopLeft(balance).dy),
      );
      expect(
        tester.getTopLeft(balance).dy,
        lessThan(tester.getTopLeft(referral).dy),
      );
      expect(find.text('ABC123'), findsOneWidget);
      expect(tester.takeException(), isNull);
      await tester.ensureVisible(
        find.byKey(const ValueKey('profile-copy-referral')),
      );
      await tester.tap(find.byKey(const ValueKey('profile-copy-referral')));
      await tester.pumpAndSettle();
      expect(copiedText, 'ABC123');
      expect(find.text('Referral code copied.'), findsOneWidget);
    },
  );

  testWidgets('profile opens the general game rules page', (tester) async {
    final container = await _mount(tester, _ProfileApi(), _ProfileContentApi());
    addTearDown(container.dispose);
    final rules = find.byKey(const ValueKey('profile-general-game-rules'));

    await tester.ensureVisible(rules);
    await tester.tap(rules);
    await tester.pumpAndSettle();

    expect(find.byType(GeneralGameRulesScreen), findsOneWidget);
    expect(find.text('General game rules'), findsOneWidget);
    expect(find.text('1. Eligibility'), findsOneWidget);
    expect(find.text('2. How to Play'), findsOneWidget);
    expect(find.text('Winning patterns'), findsNothing);
    expect(find.text('3. Game-Specific Rules'), findsOneWidget);
    expect(find.text('4. Winning and Prizes'), findsOneWidget);
    expect(find.text('5. Connection Interruptions'), findsOneWidget);
    expect(find.text('6. Delays and Cancellations'), findsOneWidget);
    expect(find.text('7. Support'), findsOneWidget);
    expect(
      find.text(
        'Eligible ticket purchases are refunded when a game is cancelled.',
      ),
      findsOneWidget,
    );
    await tester.pageBack();
    await tester.pumpAndSettle();
    expect(find.byType(ProfileScreen), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  for (final language in ['am', 'ti']) {
    testWidgets('general game rules are localized in $language', (
      tester,
    ) async {
      final container = await _mount(
        tester,
        _ProfileApi(),
        _ProfileContentApi(),
        locale: Locale(language),
      );
      addTearDown(container.dispose);
      final rules = find.byKey(const ValueKey('profile-general-game-rules'));

      await tester.ensureVisible(rules);
      await tester.tap(rules);
      await tester.pumpAndSettle();

      final localizations = AppLocalizations.of(
        tester.element(find.byType(GeneralGameRulesScreen)),
      )!;
      expect(
        find.text(localizations.generalGameRulesEligibilityHeading),
        findsOneWidget,
      );
      expect(
        find.text(localizations.generalGameRulesTicketGrid),
        findsOneWidget,
      );
      expect(
        find.text(localizations.generalGameRulesSupportText),
        findsOneWidget,
      );
      expect(find.text('1. Eligibility'), findsNothing);
      expect(
        find.text(
          'Each ticket contains a 5 × 5 grid with 24 numbers and a FREE center square.',
        ),
        findsNothing,
      );
    });
  }

  for (final language in ['en', 'am', 'ti']) {
    testWidgets('profile fits a narrow screen with large $language text', (
      tester,
    ) async {
      final api = _ProfileApi()..profile = _user(referralCode: 'ABC123');
      final container = await _mount(
        tester,
        api,
        _ProfileContentApi(),
        viewport: const Size(320, 900),
        textScale: 1.5,
        locale: Locale(language),
      );
      addTearDown(container.dispose);
      expect(
        find.byKey(const ValueKey('profile-balance-card')),
        findsOneWidget,
      );
      await tester.scrollUntilVisible(
        find.byKey(const ValueKey('profile-share-referral')),
        150,
        scrollable: find.byType(Scrollable).first,
      );
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
    });
  }

  testWidgets('opens the account deletion request page from profile', (
    tester,
  ) async {
    final openedUrls = <String>[];
    const channel = MethodChannel('bingo_player/external_links');
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
          openedUrls.add(call.arguments as String);
          return null;
        });
    addTearDown(
      () => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, null),
    );

    final container = await _mount(tester, _ProfileApi(), _ProfileContentApi());
    addTearDown(container.dispose);
    final localizations = AppLocalizations.of(
      tester.element(find.byType(ProfileScreen)),
    )!;
    final deletionRequest = find.byKey(
      const ValueKey('profile-account-deletion'),
    );

    await tester.scrollUntilVisible(
      deletionRequest,
      400,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.ensureVisible(deletionRequest);
    await tester.pumpAndSettle();
    final deletionTile = tester.widget<ListTile>(deletionRequest);
    expect(
      (deletionTile.title as Text).data,
      localizations.accountDeletionRequest,
    );
    expect(deletionTile.subtitle, isNull);
    await tester.tap(deletionRequest);
    await tester.pumpAndSettle();

    expect(openedUrls, ['https://bingo.bakaroo.com/account-deletion/']);
  });

  testWidgets('loads profile, wallet, banners and contact content', (
    tester,
  ) async {
    final api = _ProfileApi();
    final contentApi = _ProfileContentApi()
      ..content = const PlayerAppContent(
        bannerTitleEn: 'Welcome to Bingo',
        bannerBodyEn: 'Play with friends',
        termsUrl: 'https://example.test/terms',
        telegramUrl: 'https://example.test/telegram',
        tiktokUrl: 'https://example.test/tiktok',
        supportPhoneNumbers: ' 12345, , 67890 ',
      )
      ..slides = [_announcement(1, 'Announcement')];
    final container = await _mount(tester, api, contentApi);
    addTearDown(container.dispose);
    final l = AppLocalizations.of(tester.element(find.byType(ProfileScreen)))!;

    expect(find.text('Server profile'), findsOneWidget);
    expect(find.text('••••'), findsWidgets);
    expect(find.text('125.50'), findsNothing);
    await tester.tap(find.byTooltip(l.showBalances));
    await tester.pumpAndSettle();
    expect(find.text('125.50'), findsOneWidget);
    expect(find.text('ETB'), findsOneWidget);
    expect(find.text('Welcome to Bingo'), findsOneWidget);
    expect(find.text('Play with friends'), findsOneWidget);
    expect(find.text('Telegram'), findsOneWidget);
    expect(find.text('TikTok'), findsOneWidget);
    expect(find.text(l.termsAndConditions), findsOneWidget);
    expect(find.text(l.phoneLabelWithNumbers('12345, 67890')), findsOneWidget);

    await tester.drag(find.byType(PageView), const Offset(-500, 0));
    await tester.pumpAndSettle();
    expect(find.text('Announcement'), findsOneWidget);
  });

  testWidgets('retries failed profile loading and updates profile settings', (
    tester,
  ) async {
    final api = _ProfileApi()
      ..meFailures.add(StateError('temporary profile failure'));
    final preferences = PlayerPreferences()..notificationsEnabled = true;
    final container = await _mount(
      tester,
      api,
      _ProfileContentApi(),
      preferences: preferences,
    );
    addTearDown(container.dispose);
    final l = AppLocalizations.of(tester.element(find.byType(ProfileScreen)))!;

    expect(find.text(l.profileLoadError), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('profile-retry-button')));
    await tester.pumpAndSettle();
    expect(find.text('Server profile'), findsOneWidget);

    final autoMark = find.byType(Switch).first;
    await tester.ensureVisible(autoMark);
    final autoMarkTile = find.ancestor(
      of: autoMark,
      matching: find.byType(SwitchListTile),
    );
    expect(tester.widget<SwitchListTile>(autoMarkTile).subtitle, isNull);
    api.failAutoMarkUpdate = true;
    await tester.tap(autoMark);
    await tester.pumpAndSettle();
    expect(find.text(l.autoMarkPreferenceSaveFailed), findsOneWidget);
    await tester.tap(autoMark);
    await tester.pumpAndSettle();
    expect(api.autoMarkUpdates, [false]);
    expect(
      container
          .read(authSessionControllerProvider)
          .session!
          .user
          .autoMarkCalledNumbers,
      isFalse,
    );

    final notificationFrequency = find
        .byType(DropdownButtonFormField<String>)
        .first;
    await tester.ensureVisible(notificationFrequency);
    await tester.tap(notificationFrequency);
    await tester.pumpAndSettle();
    await tester.tap(find.text(l.notificationWin).last);
    await tester.pumpAndSettle();
    expect(preferences.notificationMode, 'win');
    await tester.tap(find.text(l.notificationsTitle));
    await tester.pumpAndSettle();
    expect(preferences.notificationsEnabled, isFalse);

    await tester.ensureVisible(find.text(l.soundTitle));
    await tester.tap(find.text(l.soundTitle));
    await tester.pumpAndSettle();
    expect(preferences.soundEnabled, isFalse);

    final calendar = find.byType(CalendarPreferenceSelector);
    await tester.ensureVisible(calendar);
    final calendarDropdown = find.byKey(const ValueKey('AUTO-false'));
    await tester.drag(find.byType(ListView).first, const Offset(0, -250));
    await tester.pumpAndSettle();
    api.failCalendarUpdate = true;
    await tester.tap(calendarDropdown);
    await tester.pumpAndSettle();
    await tester.tap(find.text(l.calendarGregorian).last);
    await tester.pumpAndSettle();
    expect(find.text(l.calendarPreferenceSaveFailed), findsOneWidget);

    await tester.drag(find.byType(ListView).first, const Offset(0, -250));
    await tester.pumpAndSettle();
    await tester.tap(calendarDropdown);
    await tester.pumpAndSettle();
    await tester.tap(find.text(l.calendarGregorian).last);
    await tester.pumpAndSettle();
    expect(api.calendarUpdates, ['GREGORIAN']);
    expect(
      container
          .read(authSessionControllerProvider)
          .session!
          .user
          .preferredCalendar,
      'GREGORIAN',
    );

    final darkMode = find.text(l.themeDark);
    await tester.ensureVisible(darkMode);
    await tester.tap(darkMode);
    await tester.pumpAndSettle();
    expect(preferences.themeMode, ThemeMode.dark);
  });

  testWidgets('validates, handles a failed PIN change, then confirms success', (
    tester,
  ) async {
    final api = _ProfileApi()
      ..changePinFailures.add(StateError('temporary PIN error'));
    final container = await _mount(tester, api, _ProfileContentApi());
    addTearDown(container.dispose);
    final l = AppLocalizations.of(tester.element(find.byType(ProfileScreen)))!;

    final changePin = find.byKey(const ValueKey('profile-change-pin'));
    await tester.ensureVisible(changePin);
    await tester.tap(changePin);
    await tester.pumpAndSettle();

    final submit = find.byKey(const ValueKey('profile-change-pin-submit'));
    await tester.tap(submit);
    await tester.pumpAndSettle();
    expect(find.text(l.requiredField), findsNWidgets(3));

    await tester.enterText(
      find.byKey(const ValueKey('profile-current-pin-field')),
      '123',
    );
    await tester.enterText(
      find.byKey(const ValueKey('profile-new-pin-field')),
      '654321',
    );
    await tester.enterText(
      find.byKey(const ValueKey('profile-confirm-pin-field')),
      '123456',
    );
    await tester.tap(submit);
    await tester.pumpAndSettle();
    expect(find.text(l.pinConfirmationMismatch), findsOneWidget);

    await tester.enterText(
      find.byKey(const ValueKey('profile-current-pin-field')),
      '123456',
    );
    await tester.enterText(
      find.byKey(const ValueKey('profile-confirm-pin-field')),
      '654321',
    );
    await tester.tap(submit);
    await tester.pumpAndSettle();
    expect(find.text(l.errorGeneric), findsOneWidget);
    expect(api.pinChanges, hasLength(1));

    await tester.tap(submit);
    await tester.pumpAndSettle();
    expect(api.pinChanges, hasLength(2));
    expect(api.pinChanges.last.currentPin, '123456');
    expect(api.pinChanges.last.newPin, '654321');
    expect(find.byType(AlertDialog), findsNothing);
    expect(find.text(l.pinChanged), findsOneWidget);
  });

  testWidgets('renders the signed-out state', (tester) async {
    final api = _ProfileApi();
    final container = await _mount(
      tester,
      api,
      _ProfileContentApi(),
      authenticated: false,
    );
    addTearDown(container.dispose);

    expect(
      find.text(
        AppLocalizations.of(
          tester.element(find.byType(ProfileScreen)),
        )!.errorGeneric,
      ),
      findsOneWidget,
    );
  });

  testWidgets('reports a logout failure after clearing the local session', (
    tester,
  ) async {
    final api = _ProfileApi()..logoutFailures.add(StateError('offline'));
    final container = await _mount(tester, api, _ProfileContentApi());
    addTearDown(container.dispose);
    final l = AppLocalizations.of(tester.element(find.byType(ProfileScreen)))!;

    final logout = find.text(l.logout);
    await tester.scrollUntilVisible(
      logout,
      400,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.pumpAndSettle();
    await tester.ensureVisible(logout);
    await tester.tap(logout);
    await tester.pumpAndSettle();

    expect(api.logoutCalls, 1);
    expect(container.read(authSessionControllerProvider).session, isNull);
    expect(find.text(l.errorGeneric), findsWidgets);
  });
}

Future<ProviderContainer> _mount(
  WidgetTester tester,
  _ProfileApi api,
  _ProfileContentApi contentApi, {
  PlayerPreferences? preferences,
  bool authenticated = true,
  Size viewport = const Size(800, 1000),
  double textScale = 1,
  Locale? locale,
}) async {
  tester.view.physicalSize = viewport;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  final container = ProviderContainer(
    overrides: [
      authRepositoryProvider.overrideWithValue(api),
      playerContentApiProvider.overrideWithValue(contentApi),
      walletRepositoryProvider.overrideWithValue(_ProfileWalletRepository()),
      appConfigProvider.overrideWithValue(
        const AppConfig(
          apiBaseUrl: 'https://example.test',
          apiBaseUrlLabel: 'test',
        ),
      ),
      playerPreferencesProvider.overrideWith(
        (ref) => preferences ?? PlayerPreferences(),
      ),
      authSessionControllerProvider.overrideWith(
        (ref) => AuthSessionController(
          _MemorySessionStorage(),
          restoreOnInit: false,
        ),
      ),
    ],
  );
  if (authenticated) {
    await container
        .read(authSessionControllerProvider.notifier)
        .setSession(_authResponse());
  }
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        locale: locale,
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(
            context,
          ).copyWith(textScaler: TextScaler.linear(textScale)),
          child: child!,
        ),
        localizationsDelegates: playerLocalizationDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: const ProfileScreen(),
      ),
    ),
  );
  await tester.pumpAndSettle();
  return container;
}

AuthResponse _authResponse() => AuthResponse(
  accessToken: 'profile-test-token',
  tokenType: 'Bearer',
  expiresInSeconds: 3600,
  user: _user(displayName: 'Session profile', referralCode: 'PLAYER42'),
);

UserProfile _user({
  String displayName = 'Server profile',
  String preferredCalendar = 'AUTO',
  bool autoMark = true,
  String referralCode = '',
}) => UserProfile(
  id: 42,
  displayName: displayName,
  phoneNumber: '251911000042',
  roles: const ['PLAYER'],
  status: 'ACTIVE',
  createdAt: DateTime.utc(2025),
  updatedAt: DateTime.utc(2026),
  referralCode: referralCode,
  preferredCalendar: preferredCalendar,
  autoMarkCalledNumbers: autoMark,
);

PlayerAnnouncement _announcement(int id, String title) => PlayerAnnouncement(
  id: id,
  titleEn: title,
  titleAm: null,
  bodyEn: 'Announcement body',
  bodyAm: null,
  imageUrl: null,
  published: true,
  read: false,
  createdAt: DateTime.utc(2026),
);

class _MemorySessionStorage extends SessionStorage {
  @override
  Future<Map<String, String?>> readSession() async => {};

  @override
  Future<void> saveSession({
    required String accessToken,
    required String expiresAtIso,
    required String userJson,
  }) async {}

  @override
  Future<void> clear() async {}
}

class _ProfileApi extends AuthRepository {
  _ProfileApi() : super(AuthApi(Dio()));

  UserProfile profile = _user();
  int meCalls = 0;
  final meFailures = <Object>[];
  final changePinFailures = <Object>[];
  final logoutFailures = <Object>[];
  final pinChanges = <ChangePlayerPinRequest>[];
  final autoMarkUpdates = <bool>[];
  final calendarUpdates = <String>[];
  bool failAutoMarkUpdate = false;
  bool failCalendarUpdate = false;
  int logoutCalls = 0;

  @override
  Future<UserProfile> me() async {
    meCalls++;
    if (meFailures.isNotEmpty) throw meFailures.removeAt(0);
    return profile;
  }

  @override
  Future<void> changePin(ChangePlayerPinRequest request) async {
    pinChanges.add(request);
    if (changePinFailures.isNotEmpty) throw changePinFailures.removeAt(0);
  }

  @override
  Future<void> logout() async {
    logoutCalls++;
    if (logoutFailures.isNotEmpty) throw logoutFailures.removeAt(0);
  }

  @override
  Future<UserProfile> updatePreferences({
    String? preferredLanguage,
    String? preferredCalendar,
    bool? autoMarkCalledNumbers,
  }) async {
    if (preferredCalendar != null) {
      if (failCalendarUpdate) {
        failCalendarUpdate = false;
        throw StateError('calendar update failed');
      }
      calendarUpdates.add(preferredCalendar);
    }
    if (autoMarkCalledNumbers != null) {
      if (failAutoMarkUpdate) {
        failAutoMarkUpdate = false;
        throw StateError('auto-mark update failed');
      }
      autoMarkUpdates.add(autoMarkCalledNumbers);
    }
    profile = _user(
      displayName: profile.displayName,
      preferredCalendar: preferredCalendar ?? profile.preferredCalendar,
      autoMark: autoMarkCalledNumbers ?? profile.autoMarkCalledNumbers,
      referralCode: profile.referralCode,
    );
    return profile;
  }
}

class _ProfileContentApi extends PlayerContentApi {
  _ProfileContentApi() : super(Dio());

  PlayerAppContent content = const PlayerAppContent();
  List<PlayerAnnouncement> slides = const [];

  @override
  Future<PlayerAppContent> getContent() async => content;

  @override
  Future<List<PlayerAnnouncement>> getBannerSlides() async => slides;

  @override
  Future<PlayerNotificationPreferences> getNotificationPreferences() async =>
      PlayerNotificationPreferences.fromJson({
        'timezone': 'UTC',
        'categories': const [],
      });

  @override
  Future<PlayerNotificationPreferences> updateNotificationPreferences(
    PlayerNotificationPreferences preferences,
  ) async => preferences;
}

class _ProfileWalletRepository extends WalletRepository {
  _ProfileWalletRepository() : super(WalletApi(Dio()));

  @override
  Future<WalletBalance> getBalance() async => WalletBalance(
    walletId: 1,
    currency: 'ETB',
    availableBalance: '100',
    promotionalBalance: '25.50',
    totalBalance: '125.50',
    updatedAt: DateTime.utc(2026),
  );
}
