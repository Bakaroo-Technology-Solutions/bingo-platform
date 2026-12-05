import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/lobby/data/lobby_api.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

final lobbyRepositoryProvider = Provider<LobbyRepository>((ref) {
  return LobbyRepository(ref.watch(lobbyApiProvider));
});

class LobbyRepository {
  LobbyRepository(this._api);

  final LobbyApi _api;

  Future<List<BingoRoom>> getRooms() => _api.getRooms();

  Future<List<GameSession>> getSessions() => _api.getSessions();

  Future<List<GameSession>> getActiveSessions() => _api.getActiveSessions();

  Future<BingoRoom> getRoom(int roomId) => _api.getRoom(roomId);

  Future<List<GameSession>> getRoomSessions(int roomId) =>
      _api.getRoomSessions(roomId);

  Future<GameSession> getSession(int sessionId) => _api.getSession(sessionId);
}
