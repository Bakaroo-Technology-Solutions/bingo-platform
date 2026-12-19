import 'dart:collection';

import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
final notificationUnreadCountProvider = FutureProvider.autoDispose.family<int, int>((ref, userId) async {
  // Keying by authenticated player prevents one account's result from being reused for another.
  return ref.watch(playerContentApiProvider).getUnreadNotificationCount();
});

class NotificationRealtimeEvent {
  const NotificationRealtimeEvent({required this.userId, required this.type,
    this.notificationId, required this.unreadCount, required this.sequence});
  final int userId;
  final String type;
  final int? notificationId;
  final int unreadCount;
  final int sequence;
}

final notificationRealtimeEventProvider = StateProvider<NotificationRealtimeEvent?>((ref) => null);

class NotificationEventDeduper {
  NotificationEventDeduper({this.capacity = 512});
  final int capacity;
  final LinkedHashSet<int> _seen = LinkedHashSet<int>();

  bool accept(String type, int? notificationId) {
    if (type != 'NOTIFICATION_CREATED' || notificationId == null) return true;
    if (!_seen.add(notificationId)) return false;
    if (_seen.length > capacity) _seen.remove(_seen.first);
    return true;
  }

  void clear() => _seen.clear();
}
