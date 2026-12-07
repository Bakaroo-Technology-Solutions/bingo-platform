import 'dart:convert';
import 'dart:typed_data';

import 'package:bingo_player/src/features/auth/data/auth_api.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';

class RecordingAdapter implements HttpClientAdapter {
  RequestOptions? request;

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    request = options;
    return ResponseBody.fromString(
      jsonEncode({
        'accessToken': 'test-token',
        'tokenType': 'Bearer',
        'expiresInSeconds': 3600,
        'user': {
          'id': 1,
          'displayName': 'Player',
          'phoneNumber': '251911000001',
          'roles': ['PLAYER'],
          'status': 'ACTIVE',
        },
      }),
      201,
      headers: {Headers.contentTypeHeader: [Headers.jsonContentType]},
    );
  }

  @override
  void close({bool force = false}) {}
}

void main() {
  test('sends the persistent installation ID with registration', () async {
    final dio = Dio(BaseOptions(baseUrl: 'https://example.test'));
    final adapter = RecordingAdapter();
    dio.httpClientAdapter = adapter;
    final api = AuthApi(
      dio,
      installationIdProvider: () async => '65a3b630-c3f9-4ee8-a675-490ceb579cb6',
    );

    await api.register(
      const RegisterRequest(
        displayName: 'Player',
        phoneNumber: '0911000001',
        password: '123456',
      ),
    );

    expect(
      (adapter.request?.data as Map)['installationId'],
      '65a3b630-c3f9-4ee8-a675-490ceb579cb6',
    );
    dio.close();
  });

  test('does not block registration when secure storage cannot provide an ID', () async {
    final dio = Dio(BaseOptions(baseUrl: 'https://example.test'));
    final adapter = RecordingAdapter();
    dio.httpClientAdapter = adapter;
    final api = AuthApi(dio, installationIdProvider: () async => null);

    await api.register(
      const RegisterRequest(
        displayName: 'Player',
        phoneNumber: '0911000001',
        password: '123456',
      ),
    );

    expect((adapter.request?.data as Map).containsKey('installationId'), isFalse);
    dio.close();
  });
}
