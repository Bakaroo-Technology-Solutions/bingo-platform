import 'package:bingo_player/src/core/parsing/json_bool.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/network/api_client.dart' show mapDioError;
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/game/domain/ticket_models.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:dio/dio.dart';

class GameApi {
  GameApi(this._dio);

  final Dio _dio;

  Future<TicketPurchaseResponse> purchaseTicket(
    int sessionId,
    String idempotencyKey, {
    num? expectedTicketPrice,
    String? expectedCurrency,
  }) async {
    try {
      final response = await _dio.post<Map<String, dynamic>>(
        '/api/v1/sessions/$sessionId/tickets',
        options: Options(
          headers: _purchaseHeaders(
            idempotencyKey,
            expectedTicketPrice,
            expectedCurrency,
          ),
        ),
      );
      return await _parsePurchaseResponse(
        response.data,
        '/api/v1/sessions/$sessionId/tickets',
        TicketPurchaseResponse.fromJson,
        sessionId,
        1,
      );
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }

  Future<TicketBulkPurchaseResponse> purchaseTickets(
    int sessionId,
    int count,
    String idempotencyKey, {
    Future<void> Function()? onSequentialFallback,
    String strategy = 'auto',
    num? expectedTicketPrice,
    String? expectedCurrency,
  }) async {
    if (strategy == 'sequential') {
      return _purchaseSequentially(
        sessionId,
        count,
        idempotencyKey,
        expectedTicketPrice,
        expectedCurrency,
      );
    }
    if (count == 1) {
      try {
        final purchase = await purchaseTicket(
          sessionId,
          idempotencyKey,
          expectedTicketPrice: expectedTicketPrice,
          expectedCurrency: expectedCurrency,
        );
        return TicketBulkPurchaseResponse(tickets: [purchase.ticket]);
      } on ApiError catch (error) {
        // Support deployments that expose the bulk route but no longer expose
        // the original single-ticket route.
        if (error.statusCode != 404 && error.code != 'IDEMPOTENCY_KEY_REUSED') {
          rethrow;
        }
        return _purchaseBulkRequest(
          sessionId,
          count,
          idempotencyKey,
          expectedTicketPrice,
          expectedCurrency,
        );
      }
    }
    if (strategy == 'bulk') {
      return _purchaseBulkRequest(
        sessionId,
        count,
        idempotencyKey,
        expectedTicketPrice,
        expectedCurrency,
      );
    }
    try {
      return await _purchaseBulkRequest(
        sessionId,
        count,
        idempotencyKey,
        expectedTicketPrice,
        expectedCurrency,
      );
    } on ApiError catch (error) {
      if (error.statusCode != 404) rethrow;
      await onSequentialFallback?.call();
      return _purchaseSequentially(
        sessionId,
        count,
        idempotencyKey,
        expectedTicketPrice,
        expectedCurrency,
      );
    }
  }

  Future<TicketBulkPurchaseResponse> _purchaseBulkRequest(
    int sessionId,
    int count,
    String idempotencyKey,
    num? expectedTicketPrice,
    String? expectedCurrency,
  ) async {
    try {
      final response = await _dio.post<Map<String, dynamic>>(
        '/api/v1/sessions/$sessionId/tickets/bulk',
        data: {'count': count},
        options: Options(
          headers: _purchaseHeaders(
            idempotencyKey,
            expectedTicketPrice,
            expectedCurrency,
          ),
        ),
      );
      return await _parsePurchaseResponse(
        response.data,
        '/api/v1/sessions/$sessionId/tickets/bulk',
        TicketBulkPurchaseResponse.fromJson,
        sessionId,
        count,
      );
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }

  Future<TicketBulkPurchaseResponse> _purchaseSequentially(
    int sessionId,
    int count,
    String idempotencyKey,
    num? expectedTicketPrice,
    String? expectedCurrency,
  ) async {
    final tickets = <TicketResponse>[];
    for (var index = 0; index < count; index++) {
      try {
        final purchase = await purchaseTicket(
          sessionId,
          '$idempotencyKey-${index + 1}',
          expectedTicketPrice: expectedTicketPrice,
          expectedCurrency: expectedCurrency,
        );
        tickets.add(purchase.ticket);
      } on ApiError catch (error) {
        // A timeout may hide a committed debit. Keep the batch key so retrying
        // replays the same per-ticket keys and recovers the authoritative result.
        if (error.outcomeUnknown || tickets.isEmpty) rethrow;
        return TicketBulkPurchaseResponse(tickets: tickets, failure: error);
      }
    }
    return TicketBulkPurchaseResponse(tickets: tickets);
  }

  Map<String, String> _purchaseHeaders(
    String idempotencyKey,
    num? expectedTicketPrice,
    String? expectedCurrency,
  ) {
    final headers = <String, String>{'Idempotency-Key': idempotencyKey};
    if (expectedTicketPrice != null && expectedCurrency != null) {
      headers['X-Expected-Ticket-Price'] = expectedTicketPrice.toStringAsFixed(
        2,
      );
      headers['X-Expected-Currency'] = expectedCurrency;
    }
    return headers;
  }

  T _parsePurchaseResponse<T>(
    Map<String, dynamic>? data,
    String path,
    T Function(Map<String, dynamic>) parse,
    int sessionId,
    int expectedCount,
  ) {
    try {
      final result = parse(data ?? const <String, dynamic>{});
      final tickets = switch (result) {
        TicketPurchaseResponse single => [single.ticket],
        TicketResponse ticket => [ticket],
        TicketBulkPurchaseResponse bulk => bulk.tickets,
        _ => const <TicketResponse>[],
      };
      if (tickets.length == expectedCount &&
          tickets.every(
            (ticket) => _isValidPurchasedTicket(ticket, sessionId),
          )) {
        return result;
      }
    } on Object {
      // The server may have committed; preserve the idempotency key for recovery.
    }
    throw ApiError(
      code: 'TRANSACTION_RESPONSE_INVALID',
      requestPath: path,
      outcomeUnknown: true,
    );
  }

  bool _isValidPurchasedTicket(TicketResponse ticket, int sessionId) =>
      ticket.id > 0 &&
      ticket.sessionId == sessionId &&
      ticket.ownerId > 0 &&
      ticket.publicTicketCode.isNotEmpty &&
      ticket.operationId.isNotEmpty &&
      ticket.purchasedAt.millisecondsSinceEpoch > 0 &&
      ticket.grid.length == 5 &&
      ticket.grid.asMap().entries.every(
        (row) =>
            row.value.length == 5 &&
            row.value.asMap().entries.every(
              (cell) => row.key == 2 && cell.key == 2
                  ? cell.value == 0
                  : cell.value >= cell.key * 15 + 1 &&
                        cell.value <= (cell.key + 1) * 15,
            ),
      );

  Future<GameSession> getSession(int sessionId) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/sessions/$sessionId',
    );
    return GameSession.fromJson(response.data ?? const <String, dynamic>{});
  }

  Future<PageResult<TicketResponse>> getMyTickets(
    int sessionId, {
    required int page,
    required int size,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/sessions/$sessionId/my-tickets',
      queryParameters: {'page': page, 'size': size, 'sort': 'id,asc'},
    );
    return PageResult.fromJson(
      response.data ?? const <String, dynamic>{},
      TicketResponse.fromJson,
    );
  }

  Future<({bool initialized, List<int> ticketIds})> getMyTicketRegistration(
    int sessionId,
  ) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/sessions/$sessionId/my-ticket-registration',
    );
    final data = response.data ?? const <String, dynamic>{};
    return (
      initialized: jsonBool(data['initialized']),
      ticketIds: (data['ticketIds'] as List<dynamic>? ?? const [])
          .whereType<num>()
          .map((id) => id.toInt())
          .toList(),
    );
  }

  Future<List<int>> saveMyTicketRegistration(
    int sessionId,
    Iterable<int> ticketIds,
  ) async {
    final response = await _dio.put<Map<String, dynamic>>(
      '/api/v1/sessions/$sessionId/my-ticket-registration',
      data: {'ticketIds': ticketIds.toList()},
    );
    return (response.data?['ticketIds'] as List<dynamic>? ?? const [])
        .whereType<num>()
        .map((id) => id.toInt())
        .toList();
  }

  Future<List<LiveDrawEvent>> getDraws(
    int sessionId, {
    int? afterSequence,
  }) async {
    final response = await _dio.get<List<dynamic>>(
      '/api/v1/sessions/$sessionId/draws',
      queryParameters: afterSequence == null
          ? null
          : {'afterSequence': afterSequence},
    );
    return (response.data ?? const [])
        .whereType<Map>()
        .map((item) => LiveDrawEvent.fromJson(Map<String, dynamic>.from(item)))
        .toList();
  }

  Future<List<String>> getSpectatorWinningPatterns(int sessionId) async {
    return (await getSpectatorBoard(sessionId)).winningPatterns;
  }

  Future<SpectatorBoardResponse> getSpectatorBoard(int sessionId) async {
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '/api/v1/sessions/$sessionId/spectator-board',
      );
      return SpectatorBoardResponse.fromJson(response.data ?? const {});
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }

  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/me/win-claims',
      queryParameters: {'page': page, 'size': size},
    );
    return PageResult.fromJson(
      response.data ?? const <String, dynamic>{},
      WinClaimRecord.fromJson,
    );
  }

  Future<Set<int>> getMyUnclaimedWinSessionIds() async {
    final response = await _dio.get<List<dynamic>>('/api/v1/me/unclaimed-wins');
    return (response.data ?? const <dynamic>[])
        .whereType<Map>()
        .map((win) => (win['sessionId'] as num?)?.toInt())
        .whereType<int>()
        .toSet();
  }

  Future<WinClaimRecord> submitWinClaim(
    int ticketId,
    String claimedPattern,
    String idempotencyKey,
  ) async {
    final response = await _dio.post<Map<String, dynamic>>(
      '/api/v1/tickets/$ticketId/win-claims',
      data: {'claimedPattern': claimedPattern},
      options: Options(headers: {'Idempotency-Key': idempotencyKey}),
    );
    return WinClaimRecord.fromJson(response.data ?? const <String, dynamic>{});
  }
}
