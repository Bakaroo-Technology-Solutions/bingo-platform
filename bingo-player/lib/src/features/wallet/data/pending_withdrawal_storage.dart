import 'dart:convert';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';

final pendingWithdrawalStorageProvider = Provider<PendingWithdrawalStorage>(
  (ref) => SecurePendingWithdrawalStorage(),
);

class PendingWithdrawal {
  const PendingWithdrawal({required this.request, required this.idempotencyKey});

  final WithdrawalRequest request;
  final String idempotencyKey;

  String encode() => jsonEncode({
    'request': request.toJson(),
    'idempotencyKey': idempotencyKey,
  });

  factory PendingWithdrawal.decode(String value) {
    final json = Map<String, dynamic>.from(jsonDecode(value) as Map);
    return PendingWithdrawal(
      request: WithdrawalRequest.fromJson(
        Map<String, dynamic>.from(json['request'] as Map),
      ),
      idempotencyKey: json['idempotencyKey']?.toString() ?? '',
    );
  }
}

abstract interface class PendingWithdrawalStorage {
  Future<PendingWithdrawal?> read(int userId);
  Future<void> write(int userId, PendingWithdrawal pending);
  Future<void> clear(int userId);
}

class SecurePendingWithdrawalStorage implements PendingWithdrawalStorage {
  SecurePendingWithdrawalStorage({FlutterSecureStorage? storage})
    : _storage = storage ?? const FlutterSecureStorage();

  final FlutterSecureStorage _storage;
  String _key(int userId) => 'wallet.withdrawal.pending.$userId';

  @override
  Future<PendingWithdrawal?> read(int userId) async {
    final value = await _storage.read(key: _key(userId));
    return value == null ? null : PendingWithdrawal.decode(value);
  }

  @override
  Future<void> write(int userId, PendingWithdrawal pending) =>
      _storage.write(key: _key(userId), value: pending.encode());

  @override
  Future<void> clear(int userId) => _storage.delete(key: _key(userId));
}
