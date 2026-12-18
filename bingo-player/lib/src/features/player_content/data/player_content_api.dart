import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:dio/dio.dart';

class PlayerContentApi {
  PlayerContentApi(this._dio);
  final Dio _dio;

  Future<PlayerAppContent> getContent() async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/player-app/content',
    );
    return PlayerAppContent.fromJson(response.data ?? const {});
  }

  Future<List<PlayerAnnouncement>> getMessages() async {
    final response = await _dio.get<List<dynamic>>(
      '/api/v1/player-app/messages',
    );
    return (response.data ?? const [])
        .whereType<Map>()
        .map(
          (json) =>
              PlayerAnnouncement.fromJson(Map<String, dynamic>.from(json)),
        )
        .toList();
  }

  Future<PageResult<PlayerNotificationItem>> getNotifications({
    required int page,
    int size = 20,
    String? category,
    bool? read,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/me/notifications',
      queryParameters: {
        'page': page,
        'size': size,
        if (category != null) 'category': category,
        if (read != null) 'read': read,
      },
    );
    return PageResult.fromJson(
      response.data ?? const {},
      PlayerNotificationItem.fromJson,
    );
  }

  Future<int> getUnreadNotificationCount() async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/me/notifications/unread-count',
    );
    return (response.data?['unreadCount'] as num?)?.toInt() ?? 0;
  }

  Future<void> registerAndroidPushToken(String token) => _dio
      .post<void>(
        '/api/v1/me/notifications/devices',
        data: {'token': token, 'platform': 'ANDROID'},
      )
      .then((_) {});

  Future<void> removeAndroidPushToken() =>
      _dio.delete<void>('/api/v1/me/notifications/devices').then((_) {});

  Future<PlayerNotificationItem> getNotification(int id) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/me/notifications/$id',
    );
    return PlayerNotificationItem.fromJson(response.data ?? const {});
  }

  Future<void> markNotificationRead(int id) =>
      _dio.patch<void>('/api/v1/me/notifications/$id/read').then((_) {});
  Future<void> markAllNotificationsRead() =>
      _dio.post<void>('/api/v1/me/notifications/read-all').then((_) {});

  Future<PlayerNotificationPreferences> getNotificationPreferences() async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/me/notification-preferences',
    );
    return PlayerNotificationPreferences.fromJson(response.data ?? const {});
  }

  Future<PlayerNotificationPreferences> updateNotificationPreferences(
    PlayerNotificationPreferences preferences,
  ) async {
    final response = await _dio.put<Map<String, dynamic>>(
      '/api/v1/me/notification-preferences',
      data: preferences.toJson(),
    );
    return PlayerNotificationPreferences.fromJson(response.data ?? const {});
  }

  Future<List<PlayerAnnouncement>> getBannerSlides() async {
    final response = await _dio.get<List<dynamic>>(
      '/api/v1/player-app/banners',
    );
    return (response.data ?? const [])
        .whereType<Map>()
        .map(
          (json) =>
              PlayerAnnouncement.fromJson(Map<String, dynamic>.from(json)),
        )
        .toList();
  }

  Future<void> markMessageRead(int id) =>
      _dio.post<void>('/api/v1/player-app/messages/$id/read').then((_) {});

  Future<PageResult<PlayerGameHistoryItem>> getGameHistory({
    required int page,
    required int size,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/me/game-history',
      queryParameters: {'page': page, 'size': size},
    );
    return PageResult.fromJson(
      response.data ?? const {},
      PlayerGameHistoryItem.fromJson,
    );
  }

  Future<PageResult<PlayerPrizeEntitlement>> getPrizeEntitlements({
    required int page,
    required int size,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/me/prize-entitlements',
      queryParameters: {'page': page, 'size': size},
    );
    return PageResult.fromJson(
      response.data ?? const {},
      PlayerPrizeEntitlement.fromJson,
    );
  }
}
