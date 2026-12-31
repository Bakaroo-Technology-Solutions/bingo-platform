import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

final appConfigProvider = Provider<AppConfig>((ref) {
  return AppConfig.fromEnvironment();
});

class AppConfig {
  const AppConfig({
    required String apiBaseUrl,
    required this.apiBaseUrlLabel,
    String webSocketBaseUrl = '',
    this.isProduction = false,
    this.isLocalDevelopment = false,
    this.allowInsecureTestApi = false,
    this.playerTicketPurchasesEnabled = false,
  }) : _apiBaseUrl = apiBaseUrl,
       _webSocketBaseUrl = webSocketBaseUrl;

  factory AppConfig.fromEnvironment() {
    final environment = resolveEnvironment(
      const String.fromEnvironment('BINGO_ENVIRONMENT'),
      debugBuild: kDebugMode,
    );
    final apiUrl = resolveApiBaseUrl(
      const String.fromEnvironment('API_BASE_URL'),
      environment: environment,
      debugBuild: kDebugMode,
      platform: defaultTargetPlatform,
    );
    const webSocketUrl = String.fromEnvironment('WS_BASE_URL');
    const localDevelopment = bool.fromEnvironment('BINGO_LOCAL_DEVELOPMENT');
    const allowInsecureTestApi = bool.fromEnvironment(
      'BINGO_TEST_ALLOW_INSECURE_HTTP',
    );
    if (localDevelopment && environment != 'dev') {
      throw StateError(
        'Local development overrides require BINGO_ENVIRONMENT=dev.',
      );
    }
    if (allowInsecureTestApi && environment != 'qa') {
      throw StateError('Test HTTP overrides require BINGO_ENVIRONMENT=qa.');
    }
    validateEnvironmentTargets(environment, apiUrl, webSocketUrl);
    return AppConfig(
      apiBaseUrl: apiUrl,
      apiBaseUrlLabel: 'API_BASE_URL',
      webSocketBaseUrl: webSocketUrl,
      // Hosted release builds always retain production URL validation.
      isProduction:
          environment == 'prod' ||
          (!kDebugMode && !(kProfileMode && localDevelopment)),
      isLocalDevelopment: localDevelopment,
      allowInsecureTestApi: allowInsecureTestApi,
      playerTicketPurchasesEnabled: const bool.fromEnvironment(
        'BINGO_PLAYER_PURCHASES_ENABLED',
        defaultValue: true,
      ),
    );
  }

  static String resolveEnvironment(
    String configured, {
    required bool debugBuild,
  }) {
    final environment = configured.isEmpty && debugBuild ? 'dev' : configured;
    if (!const {'dev', 'qa', 'prod'}.contains(environment)) {
      throw StateError(
        'BINGO_ENVIRONMENT must be dev, qa, or prod and explicitly set outside debug builds.',
      );
    }
    return environment;
  }

  static String resolveApiBaseUrl(
    String configuredUrl, {
    required String environment,
    required bool debugBuild,
    required TargetPlatform platform,
  }) {
    final trimmedUrl = configuredUrl.trim();
    if (trimmedUrl.isNotEmpty) return trimmedUrl;
    if (environment == 'dev' &&
        debugBuild &&
        platform == TargetPlatform.android) {
      return 'http://10.0.2.2:8080';
    }
    return trimmedUrl;
  }

  static void validateEnvironmentTargets(
    String environment,
    String apiUrl,
    String webSocketUrl,
  ) {
    for (final url in [apiUrl, webSocketUrl]) {
      final host = Uri.tryParse(
        url,
      )?.host.toLowerCase().replaceFirst(RegExp(r'\.$'), '');
      if (host == 'api.bingo.bakaroo.com' && environment != 'prod') {
        throw StateError('The production API requires BINGO_ENVIRONMENT=prod.');
      }
      if (host == 'api.test.bingo.bakaroo.com' && environment == 'prod') {
        throw StateError('Production cannot use the test API.');
      }
    }
  }

  final String _apiBaseUrl;
  final String _webSocketBaseUrl;
  final String apiBaseUrlLabel;
  final bool isProduction;
  final bool isLocalDevelopment;
  final bool allowInsecureTestApi;
  final bool playerTicketPurchasesEnabled;

  String get apiBaseUrl => _apiBaseUrl.trim();

  ApiBaseUrlProblem? get problem {
    final baseUrl = apiBaseUrl;
    if (baseUrl.isEmpty) {
      return ApiBaseUrlProblem.missing;
    }

    final uri = Uri.tryParse(baseUrl);
    if (uri == null || !uri.hasAuthority || uri.host.isEmpty) {
      return ApiBaseUrlProblem.invalid;
    }

    if (uri.scheme != 'http' && uri.scheme != 'https') {
      return ApiBaseUrlProblem.unsupportedScheme;
    }

    if (isProduction && _isLoopback(uri.host)) {
      return ApiBaseUrlProblem.productionLoopback;
    }
    if (isProduction && uri.scheme != 'https' && !_isTestApiHttp(uri)) {
      return ApiBaseUrlProblem.productionRequiresHttps;
    }

    final webSocketUrl = _webSocketBaseUrl.trim();
    if (webSocketUrl.isNotEmpty) {
      final webSocketUri = Uri.tryParse(webSocketUrl);
      if (webSocketUri == null ||
          !webSocketUri.hasAuthority ||
          webSocketUri.host.isEmpty ||
          (webSocketUri.scheme != 'ws' && webSocketUri.scheme != 'wss')) {
        return ApiBaseUrlProblem.invalidWebSocket;
      }
      if (isProduction && _isLoopback(webSocketUri.host)) {
        return ApiBaseUrlProblem.productionLoopback;
      }
      if (isProduction &&
          webSocketUri.scheme != 'wss' &&
          !_isTestApiWebSocket(webSocketUri)) {
        return ApiBaseUrlProblem.productionRequiresHttps;
      }
    }
    return null;
  }

  bool get isValid => problem == null;

  bool get isLocalOrTestEnvironment {
    if (isLocalDevelopment) return true;
    final uri = Uri.tryParse(apiBaseUrl);
    if (uri == null) return false;
    final host = uri.host.toLowerCase();
    return host == 'api.test.bingo.bakaroo.com' ||
        host.endsWith('.localhost') ||
        host.endsWith('.local') ||
        _isLoopback(host) ||
        _isPrivateNetworkHost(host);
  }

  Uri? get apiBaseUri {
    if (!isValid) {
      return null;
    }
    return Uri.parse(apiBaseUrl);
  }

  Uri? get liveGameWebSocketUri {
    final explicitUrl = _webSocketBaseUrl.trim();
    if (explicitUrl.isNotEmpty) {
      return isValid ? Uri.parse(explicitUrl) : null;
    }
    final baseUri = apiBaseUri;
    if (baseUri == null) {
      return null;
    }

    final websocketScheme = baseUri.scheme == 'https' ? 'wss' : 'ws';
    return baseUri.replace(
      scheme: websocketScheme,
      path: '/ws',
      queryParameters: null,
    );
  }

  static bool _isLoopback(String host) {
    final normalizedHost = host
        .toLowerCase()
        .replaceAll(RegExp(r'^\[|\]$'), '')
        .replaceFirst(RegExp(r'\.$'), '');
    return normalizedHost == 'localhost' ||
        normalizedHost.endsWith('.localhost') ||
        normalizedHost == '127.0.0.1' ||
        normalizedHost.startsWith('127.') ||
        normalizedHost == '::1' ||
        normalizedHost == '0.0.0.0' ||
        normalizedHost == '10.0.2.2';
  }

  static bool _isPrivateNetworkHost(String host) {
    final segments = host.split('.');
    if (segments.length != 4) return false;
    final octets = segments.map(int.tryParse).toList();
    if (octets.any((value) => value == null || value < 0 || value > 255)) {
      return false;
    }
    final first = octets[0]!;
    final second = octets[1]!;
    return first == 10 ||
        (first == 192 && second == 168) ||
        (first == 172 && second >= 16 && second <= 31) ||
        (first == 169 && second == 254);
  }

  bool _isTestApiHttp(Uri uri) =>
      allowInsecureTestApi &&
      uri.scheme == 'http' &&
      uri.host.toLowerCase() == 'api.test.bingo.bakaroo.com';

  bool _isTestApiWebSocket(Uri uri) =>
      allowInsecureTestApi &&
      uri.scheme == 'ws' &&
      uri.host.toLowerCase() == 'api.test.bingo.bakaroo.com';
}

enum ApiBaseUrlProblem {
  missing,
  invalid,
  unsupportedScheme,
  productionLoopback,
  productionRequiresHttps,
  invalidWebSocket,
}
