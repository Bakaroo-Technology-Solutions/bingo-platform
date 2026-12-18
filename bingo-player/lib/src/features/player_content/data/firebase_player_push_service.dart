import 'dart:async';
import 'dart:io' show Platform;

import 'package:bingo_player/src/core/platform/player_notifications.dart';
import 'package:bingo_player/src/features/auth/data/auth_models.dart';
import 'package:bingo_player/src/features/player_content/data/player_content_api.dart';
import 'package:firebase_core/firebase_core.dart';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter/foundation.dart';

const _firebaseApiKey = String.fromEnvironment('FIREBASE_API_KEY');
const _firebaseAppId = String.fromEnvironment('FIREBASE_APP_ID');
const _firebaseProjectId = String.fromEnvironment('FIREBASE_PROJECT_ID');
const _firebaseSenderId = String.fromEnvironment(
  'FIREBASE_MESSAGING_SENDER_ID',
);

@pragma('vm:entry-point')
Future<void> firebasePlayerBackgroundHandler(RemoteMessage message) async {
  if (!_firebaseConfigured) return;
  try {
    if (Firebase.apps.isEmpty) {
      await Firebase.initializeApp(options: _firebaseOptions);
    }
  } catch (_) {
    // Background push must not affect application state or gameplay.
  }
}

bool get _firebaseConfigured =>
    _firebaseApiKey.isNotEmpty &&
    _firebaseAppId.isNotEmpty &&
    _firebaseProjectId.isNotEmpty &&
    _firebaseSenderId.isNotEmpty;

FirebaseOptions get _firebaseOptions => FirebaseOptions(
  apiKey: _firebaseApiKey,
  appId: _firebaseAppId,
  messagingSenderId: _firebaseSenderId,
  projectId: _firebaseProjectId,
);

/// Optional Android push integration. REST remains authoritative when Firebase
/// configuration, Play Services, permission, or network access is unavailable.
class FirebasePlayerPushService {
  FirebasePlayerPushService({
    required this.api,
    required this.onForeground,
    required this.onTap,
  });

  final PlayerContentApi api;
  final Future<bool> Function(RemoteMessage message) onForeground;
  final Future<void> Function(Map<String, dynamic> data) onTap;
  StreamSubscription<RemoteMessage>? _foregroundSubscription;
  StreamSubscription<RemoteMessage>? _tapSubscription;
  StreamSubscription<String>? _tokenSubscription;
  AuthSession? _session;
  Future<void> _registrationQueue = Future<void>.value();
  bool _initialized = false;
  bool _permissionGranted = false;

  bool get available => _initialized;

  Future<void> initialize() async {
    if (_initialized || kIsWeb || !Platform.isAndroid || !_firebaseConfigured) {
      return;
    }
    try {
      if (Firebase.apps.isEmpty) {
        await Firebase.initializeApp(options: _firebaseOptions);
      }
      FirebaseMessaging.onBackgroundMessage(firebasePlayerBackgroundHandler);
      final messaging = FirebaseMessaging.instance;
      if (!await messaging.isSupported()) return;
      final permission = await messaging.requestPermission(
        alert: true,
        badge: true,
        sound: true,
      );
      _permissionGranted =
          permission.authorizationStatus == AuthorizationStatus.authorized ||
          permission.authorizationStatus == AuthorizationStatus.provisional;
      _tapSubscription = FirebaseMessaging.onMessageOpenedApp.listen(
        (message) => onTap(_safeData(message.data)),
      );
      final initial = await messaging.getInitialMessage();
      if (initial != null) await onTap(_safeData(initial.data));
      PlayerNotifications.setNotificationTapHandler(onTap);
      final nativeTap = await PlayerNotifications.takePendingNotificationTap();
      if (nativeTap != null) await onTap(nativeTap);
      _initialized = true;
      if (_permissionGranted) {
        await _enableDeviceDelivery(messaging);
      } else {
        await _removeRegistration();
      }
    } catch (_) {
      // Optional remote delivery never blocks sign-in, ticket purchase, or play.
    }
  }

  Future<void> updateSession(AuthSession? session) async {
    _session = session;
    if (session == null) {
      // The backend normally disassociates the session during logout. Deleting
      // the local token also prevents delivery if logout completed offline.
      if (_initialized) {
        try {
          // Firebase Admin delivery uses FCM registration tokens; unregister()
          // switches the app to FID targeting and cannot replace this cleanup.
          // ignore: deprecated_member_use
          await FirebaseMessaging.instance.deleteToken();
        } catch (_) {}
      }
      return;
    }
    if (!session.user.isPlayer || session.isExpired) return;
    await initialize();
    if (_initialized && _permissionGranted) {
      try {
        // Firebase Admin sends registration tokens; the newer FID registration
        // API is not interchangeable with its message token field.
        // ignore: deprecated_member_use
        await _register(await FirebaseMessaging.instance.getToken());
      } catch (_) {}
    }
  }

  Future<void> refreshPermission() async {
    if (!_initialized) {
      await initialize();
      return;
    }
    try {
      final settings = await FirebaseMessaging.instance
          .getNotificationSettings();
      _permissionGranted =
          settings.authorizationStatus == AuthorizationStatus.authorized ||
          settings.authorizationStatus == AuthorizationStatus.provisional;
      if (_permissionGranted) {
        await _enableDeviceDelivery(FirebaseMessaging.instance);
      } else {
        await _removeRegistration();
      }
    } catch (_) {}
  }

  Future<void> _enableDeviceDelivery(FirebaseMessaging messaging) async {
    _foregroundSubscription ??= FirebaseMessaging.onMessage.listen(
      _handleForeground,
    );
    // Registration-token refresh is required by Firebase Admin token delivery.
    // ignore: deprecated_member_use
    _tokenSubscription ??= messaging.onTokenRefresh.listen(
      _register,
      onError: (_) {},
    );
    // ignore: deprecated_member_use
    await _register(await messaging.getToken());
  }

  Future<void> _register(String? token) {
    _registrationQueue = _registrationQueue.catchError((Object _) {}).then((_) async {
      final session = _session;
      if (token == null || token.isEmpty || session == null ||
          !session.user.isPlayer || session.isExpired) {
        return;
      }
      try {
        await api.registerAndroidPushToken(token);
      } catch (_) {
        // The app continues to use its durable REST notification inbox.
      }
    });
    return _registrationQueue;
  }

  Future<void> _removeRegistration() async {
    final session = _session;
    if (session == null || !session.user.isPlayer || session.isExpired) return;
    try {
      await api.removeAndroidPushToken();
    } catch (_) {}
  }

  Future<void> _handleForeground(RemoteMessage message) async {
    final accepted = await onForeground(message);
    if (!accepted || message.notification == null) return;
    final rawId = message.data['notificationId']?.toString();
    final id =
        int.tryParse(rawId ?? '') ??
        message.messageId?.hashCode ??
        DateTime.now().millisecondsSinceEpoch;
    await PlayerNotifications.showRemote(
      title: message.notification!.title ?? 'Sunset Bingo',
      body:
          message.notification!.body ??
          'You have a notification. Open the app to view it.',
      id: id,
      category: message.data['category']?.toString() ?? 'SYSTEM',
      deepLink: _safeData(message.data)['deepLink'] ?? '/messages',
    );
  }

  Map<String, dynamic> _safeData(Map<String, dynamic> data) {
    final link = data['deepLink']?.toString() ?? '/messages';
    final safe =
        link.startsWith('/') &&
            !link.startsWith('//') &&
            !link.contains('\\') &&
            !link.contains('\r') &&
            !link.contains('\n')
        ? link
        : '/messages';
    return {
      'deepLink': safe,
      'notificationId': data['notificationId']?.toString(),
    };
  }

  Future<void> dispose() async {
    await _foregroundSubscription?.cancel();
    await _tapSubscription?.cancel();
    await _tokenSubscription?.cancel();
    _foregroundSubscription = null;
    _tapSubscription = null;
    _tokenSubscription = null;
  }
}
