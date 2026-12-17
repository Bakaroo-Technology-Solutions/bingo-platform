import 'package:bingo_player/src/features/player_content/presentation/notification_providers.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('suppresses duplicate created events within its bounded window', () {
    final deduper = NotificationEventDeduper(capacity: 2);

    expect(deduper.accept('NOTIFICATION_CREATED', 10), isTrue);
    expect(deduper.accept('NOTIFICATION_CREATED', 10), isFalse);
    expect(deduper.accept('NOTIFICATION_READ', 10), isTrue);
    expect(deduper.accept('NOTIFICATION_CREATED', 11), isTrue);
    expect(deduper.accept('NOTIFICATION_CREATED', 12), isTrue);
    expect(deduper.accept('NOTIFICATION_CREATED', 10), isTrue);
  });

  test('clears account-scoped ids when the authenticated account changes', () {
    final deduper = NotificationEventDeduper();
    expect(deduper.accept('NOTIFICATION_CREATED', 10), isTrue);
    deduper.clear();
    expect(deduper.accept('NOTIFICATION_CREATED', 10), isTrue);
  });
}
