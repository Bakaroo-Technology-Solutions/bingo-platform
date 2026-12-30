import 'package:bingo_player/src/features/wallet/data/pending_withdrawal_storage.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test(
    'round-trips the original request and idempotency key per player',
    () async {
      final storage = _MemoryPendingWithdrawalStorage();
      const request = WithdrawalRequest(
        amount: '25.50',
        currency: 'ETB',
        destinationType: 'BANK',
        accountName: 'Player Name',
        bankName: 'Fixture Bank',
        accountNumber: '00123456',
      );
      const pending = PendingWithdrawal(
        request: request,
        idempotencyKey: 'withdraw-key',
      );

      await storage.write(7, pending);

      expect((await storage.read(7))?.idempotencyKey, 'withdraw-key');
      expect((await storage.read(7))?.request.toJson(), request.toJson());
      expect(await storage.read(8), isNull);
      await storage.clear(7);
      expect(await storage.read(7), isNull);
    },
  );
}

class _MemoryPendingWithdrawalStorage implements PendingWithdrawalStorage {
  final Map<int, String> values = {};

  @override
  Future<PendingWithdrawal?> read(int userId) async {
    final value = values[userId];
    return value == null ? null : PendingWithdrawal.decode(value);
  }

  @override
  Future<void> write(int userId, PendingWithdrawal pending) async {
    values[userId] = pending.encode();
  }

  @override
  Future<void> clear(int userId) async {
    values.remove(userId);
  }
}
