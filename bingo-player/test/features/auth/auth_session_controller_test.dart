import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/storage/session_storage.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('session storage is bound to the configured API origin', () {
    final container = ProviderContainer(
      overrides: [
        appConfigProvider.overrideWithValue(
          const AppConfig(
            apiBaseUrl: 'https://api.test.bingo.bakaroo.com/api',
            apiBaseUrlLabel: 'API_BASE_URL',
            isProduction: true,
          ),
        ),
      ],
    );
    addTearDown(container.dispose);

    expect(
      container.read(sessionStorageProvider).apiOrigin,
      'https://api.test.bingo.bakaroo.com',
    );
  });

  test('clears the local session when server logout fails', () async {
    final storage = _MemorySessionStorage();
    final controller = AuthSessionController(storage, restoreOnInit: false);
    await controller.logout(() async {
      throw StateError('Network unavailable');
    }).catchError((_) {});

    expect(storage.cleared, isTrue);
    expect(controller.state.isAuthenticated, isFalse);
    controller.dispose();
  });

  test('does not restore a session saved for another API origin', () async {
    final storage = _MemorySessionStorage(
      storedSession: {
        'token': 'production-token',
        'expiresAt': DateTime.utc(2099).toIso8601String(),
        'userJson': '{}',
        'apiOrigin': 'https://api.bingo.bakaroo.com',
      },
    );
    final controller = AuthSessionController(storage, restoreOnInit: false);

    await controller.restore();

    expect(storage.cleared, isTrue);
    expect(controller.state.isAuthenticated, isFalse);
    expect(controller.state.session, isNull);
    controller.dispose();
  });

  test('restores a session saved for the current API origin', () async {
    final storage = _MemorySessionStorage(
      storedSession: {
        'token': 'test-token',
        'expiresAt': DateTime.utc(2099).toIso8601String(),
        'userJson': '{"id":1,"roles":["PLAYER"],"status":"ACTIVE"}',
        'apiOrigin': 'https://api.test.bingo.bakaroo.com',
      },
    );
    final controller = AuthSessionController(storage, restoreOnInit: false);

    await controller.restore();

    expect(storage.cleared, isFalse);
    expect(controller.state.session?.accessToken, 'test-token');
    controller.dispose();
  });

  test('shows a recoverable sign-in state when secure storage cannot be read',
      () async {
    final originalOnError = FlutterError.onError;
    addTearDown(() => FlutterError.onError = originalOnError);
    FlutterError.onError = (_) {};
    final controller = AuthSessionController(
      _FailingReadSessionStorage(),
      restoreOnInit: false,
    );

    await controller.restore();

    expect(controller.state.isLoading, isFalse);
    expect(controller.state.isAuthenticated, isFalse);
    expect(controller.state.errorMessage, 'SESSION_STORAGE_UNAVAILABLE');
    controller.dispose();
  });
}

class _MemorySessionStorage extends SessionStorage {
  _MemorySessionStorage({
    this.storedSession = const {},
  }) : super(apiOrigin: 'https://api.test.bingo.bakaroo.com');

  final Map<String, String?> storedSession;
  bool cleared = false;

  @override
  Future<Map<String, String?>> readSession() async => storedSession;

  @override
  Future<void> clear() async {
    cleared = true;
  }
}

class _FailingReadSessionStorage extends SessionStorage {
  @override
  Future<Map<String, String?>> readSession() {
    throw StateError('Secure storage is unavailable');
  }
}
