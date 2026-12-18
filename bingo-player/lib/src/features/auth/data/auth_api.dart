import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/core/network/api_client.dart';
import 'package:dio/dio.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:uuid/uuid.dart';

const _installationIdKey = 'player.installation_id';
const _installationIdPattern =
    r'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$';

Future<String?> _loadOrCreateInstallationId() async {
  try {
    const storage = FlutterSecureStorage();
    final saved = await storage.read(key: _installationIdKey);
    if (saved != null && RegExp(_installationIdPattern).hasMatch(saved)) {
      return saved;
    }
    final generated = const Uuid().v4();
    await storage.write(key: _installationIdKey, value: generated);
    return generated;
  } catch (_) {
    // Registration remains available if secure storage is unavailable. The
    // backend will withhold the signup reward when it cannot identify a device.
    return null;
  }
}

class AuthApi {
  AuthApi(this._dio, {Future<String?> Function()? installationIdProvider})
    : _installationIdProvider =
          installationIdProvider ?? _loadOrCreateInstallationId;

  final Dio _dio;
  final Future<String?> Function() _installationIdProvider;

  Future<AuthResponse> login(LoginRequest request) async {
    try {
      final response = await _dio.post<Map<String, dynamic>>(
        '/api/v1/auth/login',
        data: request.toJson(),
      );
      return AuthResponse.fromJson(response.data ?? const <String, dynamic>{});
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }

  Future<AuthResponse> replacePlayerSession(LoginRequest request) async {
    try {
      final response = await _dio.post<Map<String, dynamic>>(
        '/api/v1/auth/login/replace-session',
        data: request.toJson(),
      );
      return AuthResponse.fromJson(response.data ?? const <String, dynamic>{});
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }

  Future<void> logout() async {
    try {
      await _dio.post<void>('/api/v1/auth/logout');
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }

  Future<AuthResponse> register(RegisterRequest request) async {
    try {
      final installationId = await _installationIdProvider();
      final response = await _dio.post<Map<String, dynamic>>(
        '/api/v1/auth/register',
        data: {
          ...request.toJson(),
          if (installationId != null) 'installationId': installationId,
        },
      );
      return AuthResponse.fromJson(response.data ?? const <String, dynamic>{});
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }

  Future<UserProfile> me() async {
    try {
      final response = await _dio.get<Map<String, dynamic>>('/api/v1/me');
      final data = response.data ?? const <String, dynamic>{};
      final userJson = data['user'] is Map
          ? Map<String, dynamic>.from(data['user'] as Map)
          : data;
      return UserProfile.fromJson(userJson);
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }

  Future<void> changePin(ChangePlayerPinRequest request) async {
    try {
      await _dio.put<void>('/api/v1/me/pin', data: request.toJson());
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }

  Future<UserProfile> updatePreferences({
    String? preferredLanguage,
    String? preferredCalendar,
    bool? autoMarkCalledNumbers,
  }) async {
    try {
      final response = await _dio.put<Map<String, dynamic>>(
        '/api/v1/me/preferences',
        data: {
          if (preferredLanguage != null) 'preferredLanguage': preferredLanguage,
          if (preferredCalendar != null) 'preferredCalendar': preferredCalendar,
          if (autoMarkCalledNumbers != null)
            'autoMarkCalledNumbers': autoMarkCalledNumbers,
        },
      );
      return UserProfile.fromJson(
        Map<String, dynamic>.from(response.data?['user'] as Map),
      );
    } on DioException catch (error) {
      throw mapDioError(error);
    }
  }
}
