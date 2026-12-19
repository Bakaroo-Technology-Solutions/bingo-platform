import 'package:bingo_player/src/features/player_content/data/firebase_player_push_service.dart';
import 'package:bingo_player/src/features/player_content/data/player_content_api.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test(
    'push setup safely remains disabled when Firebase build configuration is absent',
    () async {
      final service = FirebasePlayerPushService(
        api: PlayerContentApi(Dio()),
        onForeground: (_) async => true,
        onTap: (_) async {},
      );
      await service.initialize();
      expect(service.available, isFalse);
      await service.dispose();
    },
  );

  test(
    'account lifecycle stays non-blocking when FCM is unavailable',
    () async {
      final api = _PushLifecycleApi();
      final service = FirebasePlayerPushService(
        api: api,
        onForeground: (_) async => true,
        onTap: (_) async {},
      );
      final session = AuthSession(
        accessToken: 'test-token',
        expiresAt: DateTime.now().toUtc().add(const Duration(hours: 1)),
        user: UserProfile(
          id: 9,
          displayName: 'Player',
          phoneNumber: '251900000000',
          roles: const ['PLAYER'],
          status: 'ACTIVE',
          createdAt: DateTime.now().toUtc(),
          updatedAt: DateTime.now().toUtc(),
        ),
      );

      await service.updateSession(session);
      await service.updateSession(null);

      expect(api.registerCalls, 0);
      expect(api.removeCalls, 0);
      expect(service.available, isFalse);
      await service.dispose();
    },
  );
}

class _PushLifecycleApi extends PlayerContentApi {
  _PushLifecycleApi() : super(Dio());

  int registerCalls = 0;
  int removeCalls = 0;

  @override
  Future<void> registerAndroidPushToken(String token) async => registerCalls++;

  @override
  Future<void> removeAndroidPushToken() async => removeCalls++;
}
