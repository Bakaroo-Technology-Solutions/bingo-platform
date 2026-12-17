import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('notification model parses UTC timestamps and optional navigation safely', () {
    final item = PlayerNotificationItem.fromJson({
      'id': 42,
      'category': 'WALLET',
      'priority': 'HIGH',
      'title': 'Deposit approved',
      'body': 'Your deposit was approved.',
      'createdAt': '2026-12-17T15:30:00Z',
      'read': false,
    });
    expect(item.id, 42);
    expect(item.category, 'WALLET');
    expect(item.createdAt.isUtc, isTrue);
    expect(item.deepLink, isNull);
    expect(item.read, isFalse);
  });

  test('notification model retains safe deep link, expiry and read state', () {
    final item = PlayerNotificationItem.fromJson({
      'id': 43,
      'category': 'GAME',
      'priority': 'NORMAL',
      'title': 'Game available',
      'body': 'A new game is open.',
      'deepLink': '/games/sessions/7',
      'createdAt': '2026-12-17T15:30:00Z',
      'expiresAt': '2026-12-18T15:30:00Z',
      'readAt': '2026-12-17T15:31:00Z',
      'read': true,
      'groupKey': 'game-7',
    });
    expect(item.read, isTrue);
    expect(item.deepLink, '/games/sessions/7');
    expect(item.expiresAt, isNotNull);
    expect(item.groupKey, 'game-7');
  });
}
