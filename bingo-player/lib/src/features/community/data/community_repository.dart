import 'package:bingo_player/src/core/network/api_client.dart';
import 'package:bingo_player/src/features/community/domain/community_models.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

final communityRepositoryProvider = Provider<CommunityRepository>(
  (ref) => CommunityRepository(ref.watch(dioProvider)),
);

class CommunityRepository {
  CommunityRepository(this._dio);
  final Dio _dio;
  Future<T> _guard<T>(Future<T> Function() action) async {
    try {
      return await action();
    } on DioException catch (e) {
      throw mapDioError(e);
    }
  }

  Future<List<PrivateGame>> privateGames() => _guard(() async {
    final r = await _dio.get<List<dynamic>>('/api/v1/private-games');
    return (r.data ?? [])
        .map((v) => PrivateGame.fromJson(Map<String, dynamic>.from(v as Map)))
        .toList();
  });
  Future<PrivateGamePolicy> privateGamePolicy() => _guard(() async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/private-games/policy',
    );
    return PrivateGamePolicy.fromJson(response.data!);
  });
  Future<PrivateInviteeSearchResult> searchInvitees(
    List<String> phoneNumbers,
  ) => _guard(() async {
    final response = await _dio.post<Map<String, dynamic>>(
      '/api/v1/private-games/invitees/search',
      data: {'phoneNumbers': phoneNumbers},
    );
    return PrivateInviteeSearchResult.fromJson(response.data!);
  });
  Future<List<PrivateInviteGroup>> privateInviteGroups() => _guard(() async {
    final response = await _dio.get<List<dynamic>>(
      '/api/v1/private-games/invite-groups',
    );
    return (response.data ?? [])
        .map(
          (item) => PrivateInviteGroup.fromJson(
            Map<String, dynamic>.from(item as Map),
          ),
        )
        .toList();
  });
  Future<PrivateInviteGroup> createPrivateInviteGroup({
    required String name,
    required List<int> playerIds,
  }) => _guard(() async {
    final response = await _dio.post<Map<String, dynamic>>(
      '/api/v1/private-games/invite-groups',
      data: {'name': name, 'playerIds': playerIds},
    );
    return PrivateInviteGroup.fromJson(response.data!);
  });
  Future<Map<String, dynamic>> create({
    required String name,
    required double ticketPrice,
    required int sessionCapacity,
    required int maxTicketsPerPlayer,
    required String winningPattern,
    required String startMode,
    required DateTime? scheduledStartAt,
    required String accessMode,
    required List<String> invitedPlayerPhoneNumbers,
    required String key,
  }) => _guard(() async {
    final r = await _dio.post<Map<String, dynamic>>(
      '/api/v1/private-games',
      data: {
        'name': name,
        'ticketPrice': ticketPrice,
        'sessionCapacity': sessionCapacity,
        'maxTicketsPerPlayer': maxTicketsPerPlayer,
        'winningPattern': winningPattern,
        'startMode': startMode,
        'scheduledStartAt': scheduledStartAt?.toUtc().toIso8601String(),
        'accessMode': accessMode,
        'invitedPlayerPhoneNumbers': invitedPlayerPhoneNumbers,
      },
      options: Options(headers: {'Idempotency-Key': key}),
    );
    return r.data!;
  });
  Future<PrivateGame> join(String code, String key) => _guard(() async {
    final r = await _dio.post<Map<String, dynamic>>(
      '/api/v1/private-games/join',
      data: {'code': code},
      options: Options(headers: {'Idempotency-Key': key}),
    );
    return PrivateGame.fromJson(r.data!);
  });
  Future<Map<String, dynamic>> details(int room) => _guard(
    () async => (await _dio.get<Map<String, dynamic>>(
      '/api/v1/private-games/$room',
    )).data!,
  );
  Future<PrivateGameInvitationDetails> invitationDetails(int room) =>
      _guard(() async {
        final response = await _dio.get<Map<String, dynamic>>(
          '/api/v1/private-games/$room/invitation',
        );
        return PrivateGameInvitationDetails.fromJson(response.data!);
      });
  Future<PrivateGame> acceptInvitation(int room) => _guard(() async {
    final response = await _dio.post<Map<String, dynamic>>(
      '/api/v1/private-games/$room/accept',
    );
    return PrivateGame.fromJson(response.data!);
  });
  Future<void> declineInvitation(int room) => _guard(() async {
    await _dio.post<void>('/api/v1/private-games/$room/decline');
  });
  Future<PrivateGameInvitees> invitees(int room) => _guard(() async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/private-games/$room/invitees',
    );
    return PrivateGameInvitees.fromJson(response.data!);
  });
  Future<PrivateGameInvitees> invitePlayers(int room, List<int> playerIds) =>
      _guard(() async {
        final response = await _dio.post<Map<String, dynamic>>(
          '/api/v1/private-games/$room/invitees',
          data: {'playerIds': playerIds},
        );
        return PrivateGameInvitees.fromJson(response.data!);
      });
  Future<Map<String, dynamic>> manage(int room, String action) => _guard(
    () async => (await _dio.post<Map<String, dynamic>>(
      '/api/v1/private-games/$room/$action',
    )).data!,
  );
  Future<DailyProgress> daily() => _guard(
    () async => DailyProgress.fromJson(
      (await _dio.get<Map<String, dynamic>>('/api/v1/challenges/daily')).data!,
    ),
  );
  Future<void> claim(String code, String day, String key) => _guard(() async {
    await _dio.post<dynamic>(
      '/api/v1/challenges/$code/claim',
      data: {'businessDate': day},
      options: Options(headers: {'Idempotency-Key': key}),
    );
  });
  Future<Ranking> leaderboard(String period, int page) => _guard(
    () async => Ranking.fromJson(
      (await _dio.get<Map<String, dynamic>>(
        '/api/v1/leaderboard',
        queryParameters: {'period': period, 'page': page, 'size': 25},
      )).data!,
    ),
  );
  Future<void> saveProfile(String? alias, bool visible) => _guard(() async {
    await _dio.put<dynamic>(
      '/api/v1/leaderboard/profile',
      data: {'alias': alias, 'visible': visible},
    );
  });
}
