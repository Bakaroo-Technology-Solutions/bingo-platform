import 'package:bingo_player/src/features/game/data/game_api.dart';
import 'package:bingo_player/src/features/game/data/game_api_provider.dart';
import 'package:bingo_player/src/features/game/domain/live_game_models.dart';
import 'package:bingo_player/src/features/game/domain/ticket_models.dart';
import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

final gameRepositoryProvider = Provider<GameRepository>((ref) {
  return GameRepository(ref.watch(gameApiProvider));
});

final spectatorBoardProvider =
    FutureProvider.family<SpectatorBoardResponse, int>((ref, sessionId) {
      return ref.watch(gameRepositoryProvider).getSpectatorBoard(sessionId);
    });

final completedDrawHistoryProvider =
    FutureProvider.family<List<LiveDrawEvent>, int>((ref, sessionId) {
      return ref.watch(gameRepositoryProvider).getDraws(sessionId);
    });

final spectatorWinningPatternsProvider =
    FutureProvider.family<List<String>, int>((ref, sessionId) {
      return ref
          .watch(gameRepositoryProvider)
          .getSpectatorWinningPatterns(sessionId);
    });

abstract class LiveGameRepository {
  Future<TicketPurchaseResponse> purchaseTicket(
    int sessionId,
    String idempotencyKey, {
    String? expectedTicketPrice,
    String? expectedCurrency,
  });
  Future<TicketBulkPurchaseResponse> purchaseTickets(
    int sessionId,
    int count,
    String idempotencyKey, {
    String? expectedTicketPrice,
    String? expectedCurrency,
  });

  Future<TicketBulkPurchaseResponse> purchaseTicketsWithStrategy(
    int sessionId,
    int count,
    String idempotencyKey, {
    String strategy = 'auto',
    String? expectedTicketPrice,
    String? expectedCurrency,
  }) async => purchaseTickets(
    sessionId,
    count,
    idempotencyKey,
    expectedTicketPrice: expectedTicketPrice,
    expectedCurrency: expectedCurrency,
  );

  Future<GameSession> getSession(int sessionId);

  Future<PageResult<TicketResponse>> getMyTickets(
    int sessionId, {
    required int page,
    required int size,
  });

  Future<List<LiveDrawEvent>> getDraws(int sessionId, {int? afterSequence});

  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  });

  Future<WinClaimRecord> submitWinClaim(
    int ticketId,
    String pattern,
    String idempotencyKey,
  ) => throw UnimplementedError('Win claim submission is not available');
}

class GameRepository implements LiveGameRepository {
  GameRepository(this._api);

  final GameApi _api;

  @override
  Future<TicketPurchaseResponse> purchaseTicket(
    int sessionId,
    String idempotencyKey, {
    String? expectedTicketPrice,
    String? expectedCurrency,
  }) {
    return _api.purchaseTicket(
      sessionId,
      idempotencyKey,
      expectedTicketPrice: expectedTicketPrice,
      expectedCurrency: expectedCurrency,
    );
  }

  @override
  Future<TicketBulkPurchaseResponse> purchaseTickets(
    int sessionId,
    int count,
    String idempotencyKey, {
    String? expectedTicketPrice,
    String? expectedCurrency,
  }) {
    return _api.purchaseTickets(
      sessionId,
      count,
      idempotencyKey,
      expectedTicketPrice: expectedTicketPrice,
      expectedCurrency: expectedCurrency,
    );
  }

  @override
  Future<TicketBulkPurchaseResponse> purchaseTicketsWithStrategy(
    int sessionId,
    int count,
    String idempotencyKey, {
    String strategy = 'auto',
    String? expectedTicketPrice,
    String? expectedCurrency,
  }) => _api.purchaseTickets(
    sessionId,
    count,
    idempotencyKey,
    strategy: strategy,
    expectedTicketPrice: expectedTicketPrice,
    expectedCurrency: expectedCurrency,
  );

  @override
  Future<GameSession> getSession(int sessionId) => _api.getSession(sessionId);

  @override
  Future<PageResult<TicketResponse>> getMyTickets(
    int sessionId, {
    required int page,
    required int size,
  }) {
    return _api.getMyTickets(sessionId, page: page, size: size);
  }

  @override
  Future<List<LiveDrawEvent>> getDraws(int sessionId, {int? afterSequence}) {
    return _api.getDraws(sessionId, afterSequence: afterSequence);
  }

  Future<List<String>> getSpectatorWinningPatterns(int sessionId) {
    return _api.getSpectatorWinningPatterns(sessionId);
  }

  Future<SpectatorBoardResponse> getSpectatorBoard(int sessionId) {
    return _api.getSpectatorBoard(sessionId);
  }

  @override
  Future<PageResult<WinClaimRecord>> getMyWinClaims({
    required int page,
    required int size,
  }) {
    return _api.getMyWinClaims(page: page, size: size);
  }

  @override
  Future<WinClaimRecord> submitWinClaim(
    int ticketId,
    String pattern,
    String idempotencyKey,
  ) => _api.submitWinClaim(ticketId, pattern, idempotencyKey);
}
