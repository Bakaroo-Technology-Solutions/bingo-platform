import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('requires a supported environment and explicit non-debug selection', () {
    expect(AppConfig.resolveEnvironment('', debugBuild: true), 'dev');
    for (final environment in ['dev', 'qa', 'prod']) {
      expect(
        AppConfig.resolveEnvironment(environment, debugBuild: false),
        environment,
      );
    }
    for (final environment in ['', 'test', 'local', 'production']) {
      expect(
        () => AppConfig.resolveEnvironment(environment, debugBuild: false),
        throwsStateError,
      );
    }
  });

  test(
    'keeps production and non-production API and WebSocket targets separate',
    () {
      expect(
        () => AppConfig.validateEnvironmentTargets(
          'qa',
          'https://api.bingo.bakaroo.com.',
          '',
        ),
        throwsStateError,
      );
      expect(
        () => AppConfig.validateEnvironmentTargets(
          'dev',
          'http://127.0.0.1:8080',
          'wss://api.bingo.bakaroo.com/ws',
        ),
        throwsStateError,
      );
      expect(
        () => AppConfig.validateEnvironmentTargets(
          'prod',
          'https://api.test.bingo.bakaroo.com',
          '',
        ),
        throwsStateError,
      );
    },
  );

  test('uses the local host bridge in debug Android when URL is omitted', () {
    debugDefaultTargetPlatformOverride = TargetPlatform.android;
    addTearDown(() => debugDefaultTargetPlatformOverride = null);

    final config = AppConfig.fromEnvironment();

    expect(config.apiBaseUrl, 'http://10.0.2.2:8080');
    expect(config.isValid, isTrue);
  });

  test('does not default QA or production to the DEV emulator URL', () {
    for (final environment in ['qa', 'prod']) {
      expect(
        AppConfig.resolveApiBaseUrl(
          '',
          environment: environment,
          debugBuild: true,
          platform: TargetPlatform.android,
        ),
        isEmpty,
      );
    }
  });

  test('does not default a missing URL on other platforms', () {
    debugDefaultTargetPlatformOverride = TargetPlatform.iOS;
    addTearDown(() => debugDefaultTargetPlatformOverride = null);

    final config = AppConfig.fromEnvironment();

    expect(config.problem, ApiBaseUrlProblem.missing);
  });

  test('requires an explicitly supplied API base URL', () {
    const config = AppConfig(apiBaseUrl: '', apiBaseUrlLabel: 'API_BASE_URL');

    expect(config.problem, ApiBaseUrlProblem.missing);
    expect(config.apiBaseUri, isNull);
    expect(config.liveGameWebSocketUri, isNull);
  });

  test('rejects relative, malformed, and unsupported API URLs', () {
    for (final value in [
      'localhost:8080',
      'https://',
      'ftp://api.example.com',
    ]) {
      final config = AppConfig(
        apiBaseUrl: value,
        apiBaseUrlLabel: 'API_BASE_URL',
      );
      expect(config.isValid, isFalse, reason: value);
      expect(config.apiBaseUri, isNull, reason: value);
    }
  });

  test('permits explicitly configured local HTTP endpoints in development', () {
    const config = AppConfig(
      apiBaseUrl: 'http://10.0.2.2:8080',
      apiBaseUrlLabel: 'API_BASE_URL',
    );

    expect(config.isValid, isTrue);
    expect(config.liveGameWebSocketUri, Uri.parse('ws://10.0.2.2:8080/ws'));
  });

  test('uses an explicitly configured WebSocket URL in development', () {
    const config = AppConfig(
      apiBaseUrl: 'http://localhost:8080',
      apiBaseUrlLabel: 'API_BASE_URL',
      webSocketBaseUrl: 'ws://localhost:8080/ws',
    );

    expect(config.isValid, isTrue);
    expect(config.liveGameWebSocketUri, Uri.parse('ws://localhost:8080/ws'));
  });

  test('rejects invalid and insecure production WebSocket URLs', () {
    for (final value in [
      'localhost:8080/ws',
      'http://localhost:8080/ws',
      'ws://api.example.com/ws',
      'wss://localhost:8080/ws',
    ]) {
      final config = AppConfig(
        apiBaseUrl: 'https://api.example.com',
        apiBaseUrlLabel: 'API_BASE_URL',
        webSocketBaseUrl: value,
        isProduction: true,
      );
      expect(config.isValid, isFalse, reason: value);
      expect(config.liveGameWebSocketUri, isNull, reason: value);
    }
  });

  test('requires HTTPS and rejects loopback hosts in production', () {
    for (final value in [
      'http://api.example.com',
      'http://api.test.bingo.bakaroo.com',
      'https://localhost:8080',
      'https://127.0.0.1:8080',
      'https://[::1]:8080',
      'https://localhost.:8080',
      'https://10.0.2.2:8080',
    ]) {
      final config = AppConfig(
        apiBaseUrl: value,
        apiBaseUrlLabel: 'API_BASE_URL',
        isProduction: true,
      );
      expect(config.isValid, isFalse, reason: value);
    }
  });

  test('allows release HTTP only for the explicitly enabled test API', () {
    const config = AppConfig(
      apiBaseUrl: 'http://api.test.bingo.bakaroo.com',
      apiBaseUrlLabel: 'API_BASE_URL',
      isProduction: true,
      allowInsecureTestApi: true,
    );

    expect(config.isValid, isTrue);
    expect(
      config.liveGameWebSocketUri,
      Uri.parse('ws://api.test.bingo.bakaroo.com/ws'),
    );
  });

  test('does not allow release HTTP for other hosts even with test flag', () {
    const config = AppConfig(
      apiBaseUrl: 'http://api.example.com',
      apiBaseUrlLabel: 'API_BASE_URL',
      isProduction: true,
      allowInsecureTestApi: true,
    );

    expect(config.problem, ApiBaseUrlProblem.productionRequiresHttps);
  });

  test('derives a secure WebSocket URI for production HTTPS', () {
    const config = AppConfig(
      apiBaseUrl: 'https://api.example.com:8443/api',
      apiBaseUrlLabel: 'API_BASE_URL',
      isProduction: true,
    );

    expect(config.isValid, isTrue);
    expect(
      config.liveGameWebSocketUri,
      Uri.parse('wss://api.example.com:8443/ws'),
    );
  });
}
