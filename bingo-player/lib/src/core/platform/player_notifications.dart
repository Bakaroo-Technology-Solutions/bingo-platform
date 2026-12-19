import 'package:flutter/services.dart';

class PlayerNotifications {
  PlayerNotifications._();

  static const _channel = MethodChannel('bingo_player/notifications');

  static Future<void> playSound({required bool win}) async {
    try {
      await _channel.invokeMethod<void>('playSound', {'win': win});
    } on PlatformException {
      await _playSystemFallback(win);
    } on MissingPluginException {
      await _playSystemFallback(win);
    }
  }

  static Future<void> _playSystemFallback(bool win) async {
    try {
      await SystemSound.play(
        win ? SystemSoundType.alert : SystemSoundType.click,
      );
    } catch (_) {
      // Browser and desktop audio may be unavailable until a user gesture.
    }
  }

  static Future<void> stopSound() async {
    try {
      await _channel.invokeMethod<void>('stopSound');
    } on PlatformException {
      // Stopping is best-effort on platforms without a native tone player.
    } on MissingPluginException {
      // Unsupported platforms have no ongoing native tone to stop.
    }
  }

  static Future<bool> requestPermission() async {
    try {
      return await _channel.invokeMethod<bool>('requestPermission') ?? false;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  static Future<String> getTimeZoneId() async {
    try {
      return await _channel.invokeMethod<String>('getTimeZoneId') ?? 'UTC';
    } on PlatformException {
      return 'UTC';
    } on MissingPluginException {
      return 'UTC';
    }
  }

  static Future<bool> notificationPermissionGranted() async {
    try {
      return await _channel.invokeMethod<bool>('notificationPermissionGranted') ?? false;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  static Future<void> show({
    required String title,
    required String body,
    required int id,
  }) async {
    try {
      await _channel.invokeMethod<void>('show', {
        'title': title,
        'body': body,
        'id': id,
      });
    } on PlatformException {
      // Notification permission may be denied or unavailable on this device.
    } on MissingPluginException {
      // Keep the live game usable on unsupported platforms.
    }
  }

  static Future<void> showRemote({
    required String title,
    required String body,
    required int id,
    required String category,
    required String deepLink,
  }) async {
    try {
      await _channel.invokeMethod<void>('showRemote', {
        'title': title,
        'body': body,
        'id': id,
        'category': category,
        'deepLink': deepLink,
      });
    } on PlatformException {
      // Remote push is optional; durable in-app notifications remain available.
    } on MissingPluginException {
      // Non-Android targets do not provide this native implementation.
    }
  }

  static Future<Map<String, String>?> takePendingNotificationTap() async {
    try {
      final result = await _channel.invokeMapMethod<String, String>(
        'getPendingNotificationTap',
      );
      return result;
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  static void setNotificationTapHandler(
    Future<void> Function(Map<String, dynamic>) handler,
  ) {
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'notificationTap' && call.arguments is Map) {
        await handler(Map<String, dynamic>.from(call.arguments as Map));
      }
    });
  }
}
