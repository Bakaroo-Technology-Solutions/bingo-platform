import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/core/storage/session_storage.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/support/data/pending_support_ticket_storage.dart';
import 'package:bingo_player/src/features/support/data/support_api.dart';
import 'package:bingo_player/src/features/support/domain/support_models.dart';
import 'package:bingo_player/src/features/support/presentation/support_screen.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('loads another ticket page and opens a reply conversation', (
    tester,
  ) async {
    final api = _SupportApi()
      ..pages[0] = [_ticket(1, 'First ticket')]
      ..pages[1] = [_ticket(2, 'Second ticket')];
    final storage = _SupportStorage();
    final container = await _mount(tester, api, storage);
    addTearDown(container.dispose);

    expect(find.text('First ticket'), findsOneWidget);
    final localizations = AppLocalizations.of(
      tester.element(find.byType(SupportScreen)),
    )!;
    await tester.tap(find.text(localizations.supportLoadMore));
    await tester.pumpAndSettle();
    expect(api.ticketPages, [0, 1]);
    expect(find.text('Second ticket'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('support-ticket-2')));
    await tester.pumpAndSettle();
    expect(find.text('Ticket 2'), findsNWidgets(2));
    expect(find.text('Player message'), findsOneWidget);
    expect(find.text('Support response'), findsOneWidget);

    await tester.enterText(find.byType(TextField).last, 'Thanks for the help');
    await tester.tap(find.text(localizations.supportSendReply));
    await tester.pumpAndSettle();

    expect(api.replies.single, (2, 'Thanks for the help'));
    expect(storage.replyWrites.single.userId, 42);
    expect(storage.replyClears, [(42, 2)]);
  });

  testWidgets('validates ticket form and creates a ticket with stored key', (
    tester,
  ) async {
    final api = _SupportApi();
    final storage = _SupportStorage();
    final container = await _mount(tester, api, storage);
    addTearDown(container.dispose);

    final localizations = AppLocalizations.of(
      tester.element(find.byType(SupportScreen)),
    )!;
    await tester.tap(find.byKey(const ValueKey('support-create-button')));
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('support-submit-button')));
    await tester.pumpAndSettle();
    expect(find.text(localizations.requiredField), findsNWidgets(2));
    expect(api.createRequests, isEmpty);

    await tester.enterText(
      find.byKey(const ValueKey('support-subject-field')),
      '  Account access  ',
    );
    await tester.enterText(
      find.byKey(const ValueKey('support-description-field')),
      '  I cannot sign in.  ',
    );
    await tester.tap(find.byKey(const ValueKey('support-category-field')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('ACCOUNT').last);
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('support-priority-field')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('HIGH').last);
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('support-submit-button')));
    await tester.pumpAndSettle();

    expect(api.createRequests.single.subject, 'Account access');
    expect(api.createRequests.single.description, 'I cannot sign in.');
    expect(api.createRequests.single.category, 'ACCOUNT');
    expect(api.createRequests.single.priority, 'HIGH');
    expect(api.createKeys.single, isNotEmpty);
    expect(storage.pendingWrites.single.userId, 42);
    expect(storage.clears, [42]);
    expect(find.byType(SupportScreen), findsOneWidget);
    expect(find.text(localizations.supportSubmitted), findsOneWidget);
  });

  testWidgets(
    'retains the same request key after an unknown submission outcome',
    (tester) async {
      final api = _SupportApi()
        ..createFailures.add(
          ApiError(code: 'NETWORK_ERROR', outcomeUnknown: true),
        );
      final storage = _SupportStorage();
      final container = await _mount(tester, api, storage);
      addTearDown(container.dispose);
      final localizations = AppLocalizations.of(
        tester.element(find.byType(SupportScreen)),
      )!;
      await tester.tap(find.byKey(const ValueKey('support-create-button')));
      await tester.pumpAndSettle();
      await tester.enterText(
        find.byKey(const ValueKey('support-subject-field')),
        'Account access',
      );
      await tester.enterText(
        find.byKey(const ValueKey('support-description-field')),
        'I cannot sign in.',
      );

      final submit = find.byKey(const ValueKey('support-submit-button'));
      await tester.tap(submit);
      await tester.pumpAndSettle();
      expect(find.text(localizations.errorTransactionUnknown), findsOneWidget);
      expect(storage.pending, isNotNull);
      expect(storage.clears, isEmpty);

      await tester.tap(submit);
      await tester.pumpAndSettle();
      expect(api.createKeys, hasLength(2));
      expect(api.createKeys[1], api.createKeys[0]);
      expect(storage.clears, [42]);
    },
  );

  testWidgets('shows ticket-list errors and supports retry', (tester) async {
    final api = _SupportApi()
      ..ticketFailures.add(ApiError(code: 'NETWORK_ERROR'));
    final container = await _mount(tester, api, _SupportStorage());
    addTearDown(container.dispose);

    final localizations = AppLocalizations.of(
      tester.element(find.byType(SupportScreen)),
    )!;
    expect(find.text(localizations.errorNoConnection), findsOneWidget);
    await tester.tap(find.text(localizations.retry));
    await tester.pumpAndSettle();

    expect(api.ticketPages, [0, 0]);
    expect(find.text(localizations.supportEmpty), findsOneWidget);
  });

  testWidgets('retries a failed next-page request without losing the list', (
    tester,
  ) async {
    final api = _SupportApi()..pages[0] = [_ticket(1, 'First ticket')];
    final container = await _mount(tester, api, _SupportStorage());
    addTearDown(container.dispose);
    final l = AppLocalizations.of(
      tester.element(find.byType(SupportScreen, skipOffstage: false)),
    )!;
    api.ticketFailures.add(ApiError(code: 'NETWORK_ERROR'));

    await tester.tap(find.text(l.supportLoadMore));
    await tester.pumpAndSettle();
    expect(find.text('First ticket'), findsOneWidget);
    expect(find.text(l.errorNoConnection), findsOneWidget);

    api.pages[1] = [_ticket(2, 'Second ticket')];
    await tester.tap(find.text(l.supportLoadMore));
    await tester.pumpAndSettle();
    expect(api.ticketPages, [0, 1, 1]);
    expect(find.text('Second ticket'), findsOneWidget);
  });

  testWidgets(
    'restores a pending request and creates a new key after a known failure',
    (tester) async {
      final api = _SupportApi()
        ..createFailures.add(ApiError(code: 'VALIDATION_ERROR'));
      final storage = _SupportStorage()
        ..pending = const PendingSupportTicket(
          SupportTicketCreateRequest(
            subject: 'Restored subject',
            description: 'Restored description',
            category: 'WALLET',
            priority: 'HIGH',
          ),
          'stored-key',
        );
      final container = await _mount(tester, api, storage);
      addTearDown(container.dispose);
      await tester.tap(find.byKey(const ValueKey('support-create-button')));
      await tester.pumpAndSettle();

      expect(
        tester
            .widget<TextFormField>(
              find.byKey(const ValueKey('support-subject-field')),
            )
            .controller!
            .text,
        'Restored subject',
      );
      final submit = find.byKey(const ValueKey('support-submit-button'));
      await tester.tap(submit);
      await tester.pumpAndSettle();
      expect(api.createKeys.single, 'stored-key');
      expect(storage.clears, [42]);
      expect(storage.pending, isNull);

      await tester.tap(submit);
      await tester.pumpAndSettle();
      expect(api.createKeys, hasLength(2));
      expect(api.createKeys[1], isNot('stored-key'));
    },
  );

  testWidgets('does not submit when secure storage cannot save the request', (
    tester,
  ) async {
    final api = _SupportApi();
    final storage = _SupportStorage()..failWrites = true;
    final container = await _mount(tester, api, storage);
    addTearDown(container.dispose);
    await tester.tap(find.byKey(const ValueKey('support-create-button')));
    await tester.pumpAndSettle();
    final l = AppLocalizations.of(
      tester.element(find.byType(SupportScreen, skipOffstage: false)),
    )!;
    await tester.enterText(
      find.byKey(const ValueKey('support-subject-field')),
      'Account access',
    );
    await tester.enterText(
      find.byKey(const ValueKey('support-description-field')),
      'I cannot sign in.',
    );

    await tester.tap(find.byKey(const ValueKey('support-submit-button')));
    await tester.pumpAndSettle();

    expect(find.text(l.supportRequestSaveError), findsOneWidget);
    expect(api.createRequests, isEmpty);
  });

  testWidgets('blocks submission until pending request restoration succeeds', (
    tester,
  ) async {
    final api = _SupportApi();
    final storage = _SupportStorage()
      ..failReads = true
      ..pending = const PendingSupportTicket(
        SupportTicketCreateRequest(
          subject: 'Restored subject',
          description: 'Restored description',
          category: 'WALLET',
          priority: 'HIGH',
        ),
        'restored-key',
      );
    final container = await _mount(tester, api, storage);
    addTearDown(container.dispose);
    final l = AppLocalizations.of(tester.element(find.byType(SupportScreen)))!;

    await tester.tap(find.byKey(const ValueKey('support-create-button')));
    await tester.pumpAndSettle();
    expect(find.text(l.supportPendingRestoreError), findsOneWidget);
    expect(
      tester
          .widget<FilledButton>(
            find.byKey(const ValueKey('support-submit-button')),
          )
          .onPressed,
      isNull,
    );

    storage.failReads = false;
    await tester.tap(
      find.byKey(const ValueKey('support-retry-pending-restore')),
    );
    await tester.pumpAndSettle();
    expect(
      tester
          .widget<TextFormField>(
            find.byKey(const ValueKey('support-subject-field')),
          )
          .controller!
          .text,
      'Restored subject',
    );
    await tester.tap(find.byKey(const ValueKey('support-submit-button')));
    await tester.pumpAndSettle();
    expect(api.createKeys, ['restored-key']);
  });

  testWidgets('keeps the reply key when the server outcome is unknown', (
    tester,
  ) async {
    final api = _SupportApi()
      ..pages[0] = [_ticket(1, 'First ticket')]
      ..replyFailures.add(
        ApiError(code: 'NETWORK_ERROR', outcomeUnknown: true),
      );
    final storage = _SupportStorage();
    final container = await _mount(tester, api, storage);
    addTearDown(container.dispose);
    final l = AppLocalizations.of(tester.element(find.byType(SupportScreen)))!;
    await tester.tap(find.byKey(const ValueKey('support-ticket-1')));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField).last, 'Please check this');
    final send = find.text(l.supportSendReply);

    await tester.tap(send);
    await tester.pumpAndSettle();
    expect(find.text(l.errorTransactionUnknown), findsOneWidget);
    final retained = storage.pendingReplies[(42, 1)]!;

    await tester.tap(send);
    await tester.pumpAndSettle();
    expect(api.replyKeys, [retained.key, retained.key]);
    expect(storage.replyClears, [(42, 1)]);
  });

  testWidgets('shows the detail error and hides replies on a closed ticket', (
    tester,
  ) async {
    final api = _SupportApi()
      ..pages[0] = [_ticket(1, 'First ticket')]
      ..detailFailures.add(ApiError(code: 'NETWORK_ERROR'));
    final container = await _mount(tester, api, _SupportStorage());
    addTearDown(container.dispose);
    final l = AppLocalizations.of(tester.element(find.byType(SupportScreen)))!;

    await tester.tap(find.byKey(const ValueKey('support-ticket-1')));
    await tester.pumpAndSettle();
    expect(find.text(l.supportLoadError), findsOneWidget);
    await tester.pageBack();
    await tester.pumpAndSettle();

    api.details[1] = _detail(1, status: 'CLOSED');
    await tester.tap(find.byKey(const ValueKey('support-ticket-1')));
    await tester.pumpAndSettle();
    expect(find.text(l.supportStatus('CLOSED')), findsOneWidget);
    expect(find.byType(TextField), findsNothing);
  });
}

Future<ProviderContainer> _mount(
  WidgetTester tester,
  _SupportApi api,
  _SupportStorage storage,
) async {
  tester.view.physicalSize = const Size(800, 1000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  final container = ProviderContainer(
    overrides: [
      supportApiProvider.overrideWithValue(api),
      pendingSupportTicketStorageProvider.overrideWithValue(storage),
      authSessionControllerProvider.overrideWith(
        (ref) => AuthSessionController(
          _MemorySessionStorage(),
          restoreOnInit: false,
        ),
      ),
    ],
  );
  await container
      .read(authSessionControllerProvider.notifier)
      .setSession(_authResponse());
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        localizationsDelegates: const [
          AppLocalizations.delegate,
          GlobalMaterialLocalizations.delegate,
          GlobalWidgetsLocalizations.delegate,
          GlobalCupertinoLocalizations.delegate,
        ],
        supportedLocales: AppLocalizations.supportedLocales,
        home: const SupportScreen(),
      ),
    ),
  );
  await tester.pumpAndSettle();
  return container;
}

AuthResponse _authResponse() => AuthResponse(
  accessToken: 'support-test-token',
  tokenType: 'Bearer',
  expiresInSeconds: 3600,
  user: UserProfile(
    id: 42,
    displayName: 'Player',
    phoneNumber: '251911000042',
    roles: const ['PLAYER'],
    status: 'ACTIVE',
    createdAt: DateTime.utc(2026),
    updatedAt: DateTime.utc(2026),
  ),
);

SupportTicketSummary _ticket(int id, String subject) => SupportTicketSummary(
  id: id,
  ticketNumber: 'TICKET-$id',
  subject: subject,
  category: 'ACCOUNT',
  priority: 'NORMAL',
  status: 'OPEN',
  createdAt: DateTime.utc(2026),
);

SupportTicketDetail _detail(int id, {String status = 'OPEN'}) =>
    SupportTicketDetail(
      id: id,
      ticketNumber: 'Ticket $id',
      subject: 'Ticket $id',
      description: 'Support request',
      status: status,
      messages: [
        SupportTicketMessage(
          id: 1,
          authorId: 42,
          body: 'Player message',
          createdAt: DateTime.utc(2026),
        ),
        SupportTicketMessage(
          id: 2,
          authorId: 5,
          body: 'Support response',
          createdAt: DateTime.utc(2026),
        ),
      ],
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

class _SupportStorage extends PendingSupportTicketStorage {
  PendingSupportTicket? pending;
  bool failWrites = false;
  bool failReads = false;
  final pendingReplies = <(int, int), PendingSupportReply>{};
  final pendingWrites = <({int userId, PendingSupportTicket request})>[];
  final replyWrites =
      <({int userId, int ticketId, PendingSupportReply reply})>[];
  final clears = <int>[];
  final replyClears = <(int, int)>[];

  @override
  Future<PendingSupportTicket?> read(int userId) async {
    if (failReads) throw StateError('secure storage unavailable');
    return pending;
  }

  @override
  Future<void> write(int userId, PendingSupportTicket value) async {
    if (failWrites) throw StateError('secure storage unavailable');
    pending = value;
    pendingWrites.add((userId: userId, request: value));
  }

  @override
  Future<void> clear(int userId) async {
    pending = null;
    clears.add(userId);
  }

  @override
  Future<PendingSupportReply?> readReply(int userId, int ticketId) async =>
      pendingReplies[(userId, ticketId)];

  @override
  Future<void> writeReply(
    int userId,
    int ticketId,
    PendingSupportReply value,
  ) async {
    pendingReplies[(userId, ticketId)] = value;
    replyWrites.add((userId: userId, ticketId: ticketId, reply: value));
  }

  @override
  Future<void> clearReply(int userId, int ticketId) async {
    pendingReplies.remove((userId, ticketId));
    replyClears.add((userId, ticketId));
  }
}

class _SupportApi extends SupportApi {
  _SupportApi() : super(Dio());

  final pages = <int, List<SupportTicketSummary>>{};
  final ticketFailures = <Object>[];
  final createFailures = <Object>[];
  final detailFailures = <Object>[];
  final replyFailures = <Object>[];
  final ticketPages = <int>[];
  final createRequests = <SupportTicketCreateRequest>[];
  final createKeys = <String>[];
  final replies = <(int, String)>[];
  final replyKeys = <String>[];
  final details = <int, SupportTicketDetail>{};

  @override
  Future<SupportTicketPage> getMyTickets({
    required int page,
    required int size,
  }) async {
    ticketPages.add(page);
    if (ticketFailures.isNotEmpty) throw ticketFailures.removeAt(0);
    final content = pages[page] ?? const <SupportTicketSummary>[];
    return PageResult(
      content: content,
      page: page,
      size: size,
      totalElements: content.length,
      totalPages: 1,
      first: page == 0,
      last: page > 0 || content.isEmpty,
    );
  }

  @override
  Future<SupportTicketSummary> createTicket(
    SupportTicketCreateRequest request, {
    String? idempotencyKey,
  }) async {
    createRequests.add(request);
    createKeys.add(idempotencyKey ?? '');
    if (createFailures.isNotEmpty) throw createFailures.removeAt(0);
    return _ticket(3, request.subject);
  }

  @override
  Future<SupportTicketDetail> getMyTicket(int id) async {
    if (detailFailures.isNotEmpty) throw detailFailures.removeAt(0);
    return details[id] ?? _detail(id);
  }

  @override
  Future<SupportTicketDetail> reply(
    int id,
    String body, {
    required String idempotencyKey,
  }) async {
    replies.add((id, body));
    replyKeys.add(idempotencyKey);
    if (replyFailures.isNotEmpty) throw replyFailures.removeAt(0);
    return details[id] ?? _detail(id);
  }
}
