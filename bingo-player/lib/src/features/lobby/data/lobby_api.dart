import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:dio/dio.dart';

class LobbyApi {
  LobbyApi(this._dio);

  final Dio _dio;

  T? _parseItem<T>(Object? item, T Function(Map<String, dynamic>) parse) {
    if (item is! Map) return null;
    try {
      return parse(Map<String, dynamic>.from(item));
    } on Object {
      // A malformed lobby entry should not hide valid sessions from the list.
      return null;
    }
  }

  List<T> _parseItems<T>(
    List<dynamic>? items,
    T Function(Map<String, dynamic>) parse,
  ) => (items ?? const [])
      .map((item) => _parseItem(item, parse))
      .whereType<T>()
      .toList();

  Future<List<BingoRoom>> getRooms() async {
    final response = await _dio.get<List<dynamic>>('/api/v1/rooms');
    return _parseItems(response.data, BingoRoom.fromJson);
  }

  Future<List<GameSession>> getSessions() async {
    final response = await _dio.get<List<dynamic>>('/api/v1/sessions');
    return _parseItems(response.data, GameSession.fromJson);
  }

  Future<List<GameSession>> getActiveSessions() async {
    final response = await _dio.get<List<dynamic>>('/api/v1/sessions/active');
    return _parseItems(response.data, GameSession.fromJson);
  }

  Future<BingoRoom> getRoom(int roomId) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/rooms/$roomId',
    );
    return BingoRoom.fromJson(response.data ?? const <String, dynamic>{});
  }

  Future<List<GameSession>> getRoomSessions(int roomId) async {
    final response = await _dio.get<List<dynamic>>(
      '/api/v1/rooms/$roomId/sessions',
    );
    return _parseItems(response.data, GameSession.fromJson);
  }

  Future<GameSession> getSession(int sessionId) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/sessions/$sessionId',
    );
    return GameSession.fromJson(response.data ?? const <String, dynamic>{});
  }
}
