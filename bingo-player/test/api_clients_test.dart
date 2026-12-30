import 'dart:convert';
import 'dart:typed_data';

import 'package:bingo_player/src/features/auth/data/auth_api.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/features/game/data/game_api.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/wallet/data/wallet_api.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:bingo_player/src/features/support/data/support_api.dart';
import 'package:bingo_player/src/features/support/domain/support_models.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_api.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';

class ApiTestAdapter implements HttpClientAdapter {
  final requests = <RequestOptions>[];
  int statusCode = 200;
  Object response = <String, dynamic>{};
  final statusCodes = <int>[];
  final responses = <Object>[];

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    requests.add(options);
    final selectedStatus = statusCodes.isEmpty
        ? statusCode
        : statusCodes.removeAt(0);
    final selectedResponse = responses.isEmpty
        ? response
        : responses.removeAt(0);
    final body = jsonEncode(selectedResponse);
    return ResponseBody.fromString(
      body,
      selectedStatus,
      headers: {
        Headers.contentTypeHeader: [Headers.jsonContentType],
      },
    );
  }

  @override
  void close({bool force = false}) {}
}

void main() {
  late ApiTestAdapter adapter;
  late Dio dio;

  setUp(() {
    adapter = ApiTestAdapter();
    dio = Dio(BaseOptions(baseUrl: 'https://api.example.test'))
      ..httpClientAdapter = adapter;
  });

  tearDown(() => dio.close(force: true));

  test('prefers exact wallet decimals and preserves exact request strings', () {
    final balance = WalletBalance.fromJson({
      'walletId': 7,
      'currency': 'ETB',
      'availableBalance': 1.01,
      'availableBalanceExact': '99999999999999999.98',
      'promotionalBalance': 0.01,
      'promotionalBalanceExact': '0.01',
      'totalBalance': 1.02,
      'totalBalanceExact': '99999999999999999.99',
      'updatedAt': '2026-12-01T00:00:00Z',
    });
    const request = WalletTransferRequest(
      recipientPhoneNumber: '251911000001',
      amount: '0.01',
      currency: 'ETB',
    );

    expect(balance.availableBalance, '99999999999999999.98');
    expect(balance.promotionalBalance, '0.01');
    expect(balance.totalBalance, '99999999999999999.99');
    expect(request.toJson()['amount'], '0.01');
    expect(
      WalletTransferRequest.fromJson(request.toJson()).amount,
      '0.01',
    );
    expect(
      WalletBalance.fromJson({
        'walletId': 7,
        'currency': 'ETB',
        'availableBalance': 0.01,
        'promotionalBalance': 0,
        'totalBalance': 0.01,
        'updatedAt': '2026-12-01T00:00:00Z',
      }).availableBalance,
      '0.01',
    );
  });

  test(
    'lobby list skips malformed items and accepts tolerant boolean values',
    () async {
      adapter.response = [
        {'id': 'bad-id'},
        {
          'id': 12,
          'roomId': 4,
          'ticketSalesCloseOnSessionStart': 'true',
          'allowMultipleWinnersPerPrize': 1,
          'payoutsEnabled': 'false',
        },
      ];

      final sessions = await LobbyApi(dio).getSessions();

      expect(sessions, hasLength(1));
      expect(sessions.single.id, 12);
      expect(sessions.single.ticketSalesCloseOnSessionStart, isTrue);
      expect(sessions.single.allowMultipleWinnersPerPrize, isTrue);
      expect(sessions.single.payoutsEnabled, isFalse);
      expect(adapter.requests.single.path, '/api/v1/sessions');
    },
  );

  test('win claim exposes the player-safe prize-credit state', () {
    final claim = WinClaimRecord.fromJson({
      'id': 9,
      'ticketId': 2,
      'sessionId': 3,
      'claimantId': 4,
      'claimedPattern': 'LINE',
      'status': 'APPROVED',
      'serverValidationPassed': true,
      'drawSequenceSnapshot': 10,
      'prizeCreditEnabled': false,
    });
    expect(claim.prizeCreditEnabled, isFalse);
  });

  group('WalletApi direct HTTP client contract', () {
    test('loads player-scoped effective withdrawal limits', () async {
      adapter.response = {
        'minimumAmount': 10,
        'maximumAmount': 5000,
        'dailyAmountLimit': 10000,
        'dailyAmountUsed': 100,
        'dailyRequestLimit': 5,
        'dailyRequestsUsed': 1,
        'currency': 'ETB',
        'timeZone': 'Africa/Addis_Ababa',
        'windowStartsAt': '2026-12-03T21:00:00Z',
      };
      final limits = await WalletApi(dio).getWithdrawalLimits();
      expect(limits['dailyRequestLimit'], 5);
      expect(limits['timeZone'], 'Africa/Addis_Ababa');
      expect(adapter.requests.single.path, '/api/v1/wallet/withdrawals/limits');
    });

    test(
      'loads current receiving accounts and payment instructions before a deposit',
      () async {
        adapter.response = [
          {
            'id': 7,
            'bankName': 'Fixture Bank',
            'accountNumber': '001234',
            'accountHolderName': 'Bingo Platform',
            'currency': 'ETB',
          },
        ];
        final accounts = await WalletApi(dio).getDepositReceivingAccounts();
        expect(accounts.single.id, 7);
        expect(
          adapter.requests.single.path,
          '/api/v1/wallet/deposits/receiving-accounts',
        );

        adapter.response = {
          'providerName': 'Bank transfer',
          'businessAccount': 'Bingo Platform',
          'paymentInstructions': 'Use the exact player reference.',
          'currency': 'ETB',
        };
        final instructions = await WalletApi(
          dio,
        ).getDepositPaymentInstructions();
        expect(
          instructions.paymentInstructions,
          'Use the exact player reference.',
        );
        expect(
          adapter.requests.last.path,
          '/api/v1/wallet/deposits/payment-instructions',
        );
      },
    );

    test(
      'posts a deposit with its idempotency key and parses response',
      () async {
        adapter.response = {
          'id': 9,
          'operationId': 'deposit-op',
          'playerId': 3,
          'submittedCashAmount': 25.5,
          'currency': 'ETB',
          'conversionRateSnapshot': 1,
          'calculatedCreditAmount': 25.5,
          'normalizedTelebirrReference': 'AB123',
          'status': 'PENDING',
          'verificationMode': 'SMS_ASSISTED',
          'paymentProgress': 'PAYMENT_MATCHED',
          'submittedAt': '2026-05-01T10:00:00Z',
        };
        final result = await WalletApi(dio).submitDeposit(
          const DepositRequest(
            receivingBankAccountId: 3,
            submittedCashAmount: '25.50',
            currency: 'ETB',
            telebirrReference: 'AB123',
            payerPhoneNumber: '0911 223 344',
          ),
          'deposit-key',
        );

        expect(result.id, 9);
        expect(result.verificationMode, 'SMS_ASSISTED');
        expect(result.paymentProgress, 'PAYMENT_MATCHED');
        expect(adapter.requests.single.path, '/api/v1/wallet/deposits');
        expect(
          adapter.requests.single.headers['Idempotency-Key'],
          'deposit-key',
        );
        expect(adapter.requests.single.data, {
          'receivingBankAccountId': 3,
          'submittedCashAmount': '25.50',
          'currency': 'ETB',
          'telebirrReference': 'AB123',
          'payerPhoneNumber': '0911 223 344',
          'submissionMethod': 'MANUAL',
        });
      },
    );

    test(
      'submits a manual Telebirr claim without a receiving account',
      () async {
        adapter.response = {
          'id': 10,
          'operationId': 'manual-deposit-op',
          'playerId': 3,
          'submittedCashAmount': 25,
          'currency': 'ETB',
          'conversionRateSnapshot': 1,
          'calculatedCreditAmount': 25,
          'normalizedTelebirrReference': 'AB123',
          'status': 'PENDING',
          'submittedAt': '2026-05-01T10:00:00Z',
        };

        await WalletApi(dio).submitDeposit(
          const DepositRequest(
            submittedCashAmount: '25',
            currency: 'ETB',
            telebirrReference: 'AB123',
          ),
          'manual-deposit-key',
        );

        expect(adapter.requests.single.data, {
          'submittedCashAmount': '25',
          'currency': 'ETB',
          'telebirrReference': 'AB123',
          'submissionMethod': 'MANUAL',
        });
      },
    );

    test(
      'posts the retained withdrawal request with its idempotency key',
      () async {
        adapter.response = {
          'id': 10,
          'amount': 25.5,
          'currency': 'ETB',
          'destinationType': 'BANK',
          'accountName': 'Player',
          'status': 'PENDING',
          'createdAt': '2026-05-01T10:00:00Z',
        };
        const request = WithdrawalRequest(
          amount: '25.50',
          currency: 'ETB',
          destinationType: 'BANK',
          accountName: 'Player',
          bankName: 'Fixture Bank',
          accountNumber: '0012',
        );
        final result = await WalletApi(
          dio,
        ).submitWithdrawal(request, 'withdrawal-key');
        expect(result.id, 10);
        expect(adapter.requests.single.path, '/api/v1/wallet/withdrawals');
        expect(
          adapter.requests.single.headers['Idempotency-Key'],
          'withdrawal-key',
        );
        expect(adapter.requests.single.data, request.toJson());
      },
    );

    test(
      'sends wallet transfer key and converts server failures to Dio errors',
      () async {
        adapter.response = {
          'id': 1,
          'operationId': 'transfer-op',
          'senderId': 2,
          'senderPhoneNumber': '0911000000',
          'recipientId': 3,
          'recipientPhoneNumber': '0922000000',
          'amount': 10,
          'currency': 'ETB',
          'status': 'COMPLETED',
          'senderBalanceBefore': 20,
          'senderBalanceAfter': 10,
          'recipientBalanceBefore': 0,
          'recipientBalanceAfter': 10,
          'createdAt': '2026-05-01T10:00:00Z',
        };
        final result = await WalletApi(dio).submitTransfer(
          const WalletTransferRequest(
            recipientPhoneNumber: '0922000000',
            amount: '10',
            currency: 'ETB',
          ),
          'transfer-key',
        );
        expect(result.id, 1);
        expect(
          adapter.requests.single.headers['Idempotency-Key'],
          'transfer-key',
        );

        adapter.statusCode = 503;
        adapter.response = {'message': 'Unavailable'};
        await expectLater(
          WalletApi(dio).getBalance(),
          throwsA(isA<DioException>()),
        );
      },
    );

    test(
      'treats a malformed successful transfer response as unknown outcome',
      () async {
        adapter.response = <String, dynamic>{};
        await expectLater(
          WalletApi(dio).submitTransfer(
            const WalletTransferRequest(
              recipientPhoneNumber: '0922000000',
              amount: '10',
              currency: 'ETB',
            ),
            'transfer-key',
          ),
          throwsA(
            isA<ApiError>()
                .having(
                  (error) => error.outcomeUnknown,
                  'outcomeUnknown',
                  isTrue,
                )
                .having(
                  (error) => error.code,
                  'code',
                  'TRANSACTION_RESPONSE_INVALID',
                ),
          ),
        );
      },
    );
  });

  group('SupportApi conversation contract', () {
    test(
      'posts ticket with stable idempotency key and reads owner conversation',
      () async {
        adapter.response = {
          'id': 17,
          'ticketNumber': 'SB-17',
          'subject': 'Wallet',
          'description': 'Help',
          'status': 'OPEN',
          'messages': [
            {
              'id': 2,
              'authorUserId': 4,
              'body': 'Please help',
              'createdAt': '2026-12-03T10:00:00Z',
            },
          ],
        };
        final api = SupportApi(dio);
        await api.createTicket(
          const SupportTicketCreateRequest(
            subject: 'Wallet',
            description: 'Help',
            category: 'WALLET',
            priority: 'NORMAL',
          ),
          idempotencyKey: 'same-key',
        );
        expect(adapter.requests.last.headers['Idempotency-Key'], 'same-key');
        final ticket = await api.getMyTicket(17);
        expect(adapter.requests.last.path, '/api/v1/support/tickets/17');
        expect(ticket.messages.single.body, 'Please help');
        adapter.response = {
          'id': 17,
          'ticketNumber': 'SB-17',
          'subject': 'Wallet',
          'description': 'Help',
          'status': 'IN_PROGRESS',
          'messages': [
            {
              'id': 3,
              'authorUserId': 4,
              'body': 'Thanks',
              'createdAt': '2026-12-03T10:02:00Z',
            },
          ],
        };
        final replied = await api.reply(
          17,
          'Thanks',
          idempotencyKey: 'reply-key',
        );
        expect(
          adapter.requests.last.path,
          '/api/v1/support/tickets/17/messages',
        );
        expect(adapter.requests.last.headers['Idempotency-Key'], 'reply-key');
        expect(replied.messages.single.body, 'Thanks');
      },
    );
  });

  group('GameApi direct HTTP client contract', () {
    test(
      'purchases a ticket with a stable retry key and parses the ticket',
      () async {
        adapter.response = {
          'ticket': {
            'id': 42,
            'sessionId': 7,
            'ownerId': 3,
            'publicTicketCode': 'T-42',
            'operationId': 'purchase-op',
            'grid': _validTicketGrid(),
            'purchasedAt': '2026-05-01T10:00:00Z',
          },
        };
        final result = await GameApi(dio).purchaseTicket(7, 'purchase-key');
        expect(result.ticket.id, 42);
        expect(adapter.requests.single.path, '/api/v1/sessions/7/tickets');
        expect(
          adapter.requests.single.headers['Idempotency-Key'],
          'purchase-key',
        );
      },
    );

    test(
      'treats malformed successful ticket purchase as unknown outcome',
      () async {
        adapter.response = {'tickets': []};
        await expectLater(
          GameApi(dio).purchaseTickets(7, 1, 'purchase-key'),
          throwsA(
            isA<ApiError>().having(
              (error) => error.outcomeUnknown,
              'outcomeUnknown',
              isTrue,
            ),
          ),
        );
      },
    );

    test(
      'treats an invalid bingo grid in a successful purchase as unknown',
      () async {
        final invalidCenter = _validTicketGrid();
        invalidCenter[2][2] = 1;
        final invalidColumnValue = _validTicketGrid();
        invalidColumnValue[0][0] = 16;
        final invalidShape = _validTicketGrid();
        invalidShape[0].removeLast();

        for (final grid in [invalidCenter, invalidColumnValue, invalidShape]) {
          adapter.response = {
            'ticket': {
              'id': 42,
              'sessionId': 7,
              'ownerId': 3,
              'publicTicketCode': 'T-42',
              'operationId': 'purchase-op',
              'grid': grid,
              'purchasedAt': '2026-05-01T10:00:00Z',
            },
          };

          await expectLater(
            GameApi(dio).purchaseTicket(7, 'purchase-key'),
            throwsA(
              isA<ApiError>()
                  .having(
                    (error) => error.code,
                    'code',
                    'TRANSACTION_RESPONSE_INVALID',
                  )
                  .having(
                    (error) => error.outcomeUnknown,
                    'outcomeUnknown',
                    isTrue,
                  ),
            ),
          );
          expect(
            adapter.requests.last.headers['Idempotency-Key'],
            'purchase-key',
          );
        }
      },
    );

    test(
      'routes a single-ticket quantity through the compatible endpoint',
      () async {
        adapter.response = {
          'ticket': {
            'id': 43,
            'sessionId': 7,
            'ownerId': 3,
            'publicTicketCode': 'T-43',
            'operationId': 'purchase-op-43',
            'grid': _validTicketGrid(),
            'purchasedAt': '2026-05-01T10:00:00Z',
          },
        };
        final result = await GameApi(dio).purchaseTickets(
          7,
          1,
          'single-key',
          expectedTicketPrice: '5.25',
          expectedCurrency: 'ETB',
        );
        expect(result.tickets.single.id, 43);
        expect(adapter.requests.single.path, '/api/v1/sessions/7/tickets');
        expect(
          adapter.requests.single.headers['Idempotency-Key'],
          'single-key',
        );
        expect(
          adapter.requests.single.headers['X-Expected-Ticket-Price'],
          '5.25',
        );
        expect(adapter.requests.single.headers['X-Expected-Currency'], 'ETB');
      },
    );

    test(
      'replays a legacy bulk purchase after single-route key conflict',
      () async {
        adapter.statusCodes.addAll([409, 201]);
        adapter.responses.addAll([
          {'code': 'IDEMPOTENCY_KEY_REUSED'},
          {
            'tickets': [
              {
                'id': 44,
                'sessionId': 7,
                'ownerId': 3,
                'publicTicketCode': 'T-44',
                'operationId': 'legacy-op',
                'grid': _validTicketGrid(),
                'purchasedAt': '2026-05-01T10:00:00Z',
              },
            ],
          },
        ]);

        final result = await GameApi(dio).purchaseTickets(7, 1, 'legacy-key');

        expect(result.tickets.single.id, 44);
        expect(adapter.requests.map((request) => request.path), [
          '/api/v1/sessions/7/tickets',
          '/api/v1/sessions/7/tickets/bulk',
        ]);
        expect(
          adapter.requests.every(
            (request) => request.headers['Idempotency-Key'] == 'legacy-key',
          ),
          isTrue,
        );
      },
    );

    test(
      'replays persisted sequential purchase keys during recovery',
      () async {
        adapter.statusCodes.addAll([201, 201]);
        adapter.responses.addAll([
          {
            'ticket': {
              'id': 54,
              'sessionId': 7,
              'ownerId': 3,
              'publicTicketCode': 'T-54',
              'operationId': 'purchase-op-54',
              'grid': _validTicketGrid(),
              'purchasedAt': '2026-05-01T10:00:00Z',
            },
          },
          {
            'ticket': {
              'id': 55,
              'sessionId': 7,
              'ownerId': 3,
              'publicTicketCode': 'T-55',
              'operationId': 'purchase-op-55',
              'grid': _validTicketGrid(),
              'purchasedAt': '2026-05-01T10:00:00Z',
            },
          },
        ]);

        final result = await GameApi(
          dio,
        ).purchaseTickets(7, 2, 'stable-batch-key', strategy: 'sequential');

        expect(result.tickets.map((ticket) => ticket.id), [54, 55]);
        expect(
          adapter.requests.map((request) => request.headers['Idempotency-Key']),
          ['stable-batch-key-1', 'stable-batch-key-2'],
        );
      },
    );

    test(
      'does not split an atomic bulk purchase when the bulk endpoint is unavailable',
      () async {
        adapter.statusCodes.add(404);
        adapter.responses.add({'code': 'NOT_FOUND'});

        await expectLater(
          GameApi(dio).purchaseTickets(7, 2, 'batch-key'),
          throwsA(isA<ApiError>()),
        );

        expect(adapter.requests.map((request) => request.path), [
          '/api/v1/sessions/7/tickets/bulk',
        ]);
      },
    );

    test(
      'preserves the confirmed quote across sequential fallback requests',
      () async {
        adapter.statusCodes.addAll([201, 201]);
        adapter.responses.addAll([
          {
            'ticket': {
              'id': 56,
              'sessionId': 7,
              'ownerId': 3,
              'publicTicketCode': 'T-56',
              'operationId': 'purchase-op-56',
              'grid': _validTicketGrid(),
              'purchasedAt': '2026-05-01T10:00:00Z',
            },
          },
          {
            'ticket': {
              'id': 57,
              'sessionId': 7,
              'ownerId': 3,
              'publicTicketCode': 'T-57',
              'operationId': 'purchase-op-57',
              'grid': _validTicketGrid(),
              'purchasedAt': '2026-05-01T10:00:00Z',
            },
          },
        ]);

        await GameApi(dio).purchaseTickets(
          7,
          2,
          'quoted-batch',
          strategy: 'sequential',
          expectedTicketPrice: '7.50',
          expectedCurrency: 'ETB',
        );

        expect(adapter.requests, hasLength(2));
        expect(
          adapter.requests.map(
            (request) => request.headers['X-Expected-Ticket-Price'],
          ),
          ['7.50', '7.50'],
        );
        expect(
          adapter.requests.map(
            (request) => request.headers['X-Expected-Currency'],
          ),
          ['ETB', 'ETB'],
        );
      },
    );

    test('loads server-confirmed spectator winning patterns', () async {
      adapter.response = {
        'grid': const [],
        'winningPatterns': ['LINE'],
      };

      expect(await GameApi(dio).getSpectatorWinningPatterns(7), ['LINE']);
      expect(
        adapter.requests.single.path,
        '/api/v1/sessions/7/spectator-board',
      );
    });

    test('loads the completed spectator winning ticket grid', () async {
      adapter.response = {
        'grid': [
          [1, 16, 31, 46, 61],
          [2, 17, 32, 47, 62],
          [3, 18, 0, 48, 63],
          [4, 19, 33, 49, 64],
          [5, 20, 34, 50, 65],
        ],
        'winningPatterns': ['LINE'],
      };

      final result = await GameApi(dio).getSpectatorBoard(7);

      expect(result.grid, [
        [1, 16, 31, 46, 61],
        [2, 17, 32, 47, 62],
        [3, 18, 0, 48, 63],
        [4, 19, 33, 49, 64],
        [5, 20, 34, 50, 65],
      ]);
      expect(result.winningPatterns, ['LINE']);
      expect(
        adapter.requests.single.path,
        '/api/v1/sessions/7/spectator-board',
      );
    });

    test(
      'recovers a legacy sequential batch with confirmed tickets and its known failure',
      () async {
        adapter.statusCodes.addAll([201, 409]);
        adapter.responses.addAll([
          {
            'ticket': {
              'id': 53,
              'sessionId': 7,
              'ownerId': 3,
              'publicTicketCode': 'T-53',
              'operationId': 'purchase-op-53',
              'grid': _validTicketGrid(),
              'purchasedAt': '2026-05-01T10:00:00Z',
            },
          },
          {'code': 'SESSION_CAPACITY_REACHED'},
        ]);

        final result = await GameApi(
          dio,
        ).purchaseTickets(7, 2, 'partial-key', strategy: 'sequential');

        expect(result.tickets.map((ticket) => ticket.id), [53]);
        expect(result.failure?.code, 'SESSION_CAPACITY_REACHED');
      },
    );

    test('loads live draws after a sequence cursor', () async {
      adapter.response = [
        {
          'sessionId': 7,
          'sequenceNo': 5,
          'numberDrawn': 24,
          'drawnAt': '2026-05-01T10:00:00Z',
        },
      ];
      final draws = await GameApi(dio).getDraws(7, afterSequence: 4);
      expect(draws.single.numberDrawn, 24);
      expect(adapter.requests.single.queryParameters['afterSequence'], 4);
    });
  });

  group('AuthApi direct HTTP client contract', () {
    test(
      'sends login credentials and parses the returned session identity',
      () async {
        adapter.response = {
          'accessToken': 'token-value',
          'tokenType': 'Bearer',
          'expiresInSeconds': 300,
          'user': {
            'id': 3,
            'displayName': 'Player',
            'phoneNumber': '0911000000',
            'roles': ['PLAYER'],
            'status': 'ACTIVE',
            'createdAt': '2026-05-01T10:00:00Z',
            'updatedAt': '2026-05-01T10:00:00Z',
          },
        };
        final result = await AuthApi(
          dio,
        ).login(const LoginRequest(phoneNumber: '0911000000', password: 'pin'));
        expect(result.accessToken, 'token-value');
        expect(result.user.isPlayer, isTrue);
        expect(adapter.requests.single.path, '/api/v1/auth/login');
        expect(adapter.requests.single.data, {
          'phoneNumber': '0911000000',
          'password': 'pin',
        });
      },
    );

    test('logout calls the revocation endpoint', () async {
      adapter.response = <String, dynamic>{};
      await AuthApi(dio).logout();
      expect(adapter.requests.single.method, 'POST');
      expect(adapter.requests.single.path, '/api/v1/auth/logout');
    });
  });
}

List<List<int>> _validTicketGrid() => [
  [1, 16, 31, 46, 61],
  [2, 17, 32, 47, 62],
  [3, 18, 0, 48, 63],
  [4, 19, 34, 49, 64],
  [5, 20, 35, 50, 65],
];
