import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

final dioProvider = Provider<Dio>((ref) {
  final appConfig = ref.watch(appConfigProvider);
  final apiBaseUri = appConfig.apiBaseUri;
  if (apiBaseUri == null) {
    throw StateError(
      'Cannot create the API client: ${appConfig.apiBaseUrlLabel} is invalid.',
    );
  }
  final dio = Dio(
    BaseOptions(
      baseUrl: apiBaseUri.toString(),
      connectTimeout: const Duration(seconds: 20),
      sendTimeout: const Duration(seconds: 20),
      receiveTimeout: const Duration(seconds: 20),
      headers: const {'Content-Type': 'application/json'},
    ),
  );
  String? expiringToken;

  dio.interceptors.add(
    InterceptorsWrapper(
      onRequest: (options, handler) async {
        final sessionState = ref.read(authSessionControllerProvider);
        final session = sessionState.session;
        if (session != null && session.isExpired) {
          await ref
              .read(authSessionControllerProvider.notifier)
              .clearSession(reason: 'SESSION_EXPIRED');
        } else if (session?.accessToken != null) {
          options.headers['Authorization'] = 'Bearer ${session!.accessToken}';
        }
        handler.next(options);
      },
      onError: (error, handler) async {
        String? sentToken;
        for (final entry in error.requestOptions.headers.entries) {
          if (entry.key.toLowerCase() != 'authorization') continue;
          final authorization = entry.value?.toString();
          if (authorization != null && authorization.startsWith('Bearer ')) {
            sentToken = authorization.substring('Bearer '.length);
          }
          break;
        }
        final currentToken = ref
            .read(authSessionControllerProvider)
            .session
            ?.accessToken;
        final apiError = mapDioApiError(error);
        final suspended = apiError.code == 'ACCOUNT_SUSPENDED';
        if ((error.response?.statusCode == 401 || suspended) &&
            sentToken != null &&
            sentToken == currentToken &&
            expiringToken != sentToken) {
          expiringToken = sentToken;
          try {
            await ref
                .read(authSessionControllerProvider.notifier)
                .clearSession(
                  reason: suspended
                      ? 'ACCOUNT_SUSPENDED'
                      : apiError.code == 'PLAYER_SESSION_REPLACED'
                      ? 'PLAYER_SESSION_REPLACED'
                      : 'SESSION_EXPIRED',
                );
          } finally {
            if (expiringToken == sentToken) expiringToken = null;
          }
        }
        handler.next(error);
      },
    ),
  );

  return dio;
});

ApiError mapDioError(DioException error) => mapDioApiError(error);
