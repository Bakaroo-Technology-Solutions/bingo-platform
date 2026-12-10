import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

final sessionStorageProvider = Provider<SessionStorage>((ref) {
  final apiOrigin = ref.watch(appConfigProvider).apiBaseUri?.origin ?? '';
  return SessionStorage(apiOrigin: apiOrigin);
});

class SessionStorage {
  const SessionStorage({this.apiOrigin = ''});

  static const _secureStorage = FlutterSecureStorage();
  static const _tokenKey = 'auth.token';
  static const _expiresAtKey = 'auth.expiresAt';
  static const _userJsonKey = 'auth.userJson';
  static const _apiOriginKey = 'auth.apiOrigin';

  final String apiOrigin;

  Future<void> saveSession({
    required String accessToken,
    required String expiresAtIso,
    required String userJson,
  }) async {
    await _secureStorage.write(key: _tokenKey, value: accessToken);
    await _secureStorage.write(key: _expiresAtKey, value: expiresAtIso);
    await _secureStorage.write(key: _userJsonKey, value: userJson);
    await _secureStorage.write(key: _apiOriginKey, value: apiOrigin);
  }

  Future<Map<String, String?>> readSession() async {
    return {
      'token': await _secureStorage.read(key: _tokenKey),
      'expiresAt': await _secureStorage.read(key: _expiresAtKey),
      'userJson': await _secureStorage.read(key: _userJsonKey),
      'apiOrigin': await _secureStorage.read(key: _apiOriginKey),
    };
  }

  Future<void> clear() async {
    await _secureStorage.delete(key: _tokenKey);
    await _secureStorage.delete(key: _expiresAtKey);
    await _secureStorage.delete(key: _userJsonKey);
    await _secureStorage.delete(key: _apiOriginKey);
  }
}
