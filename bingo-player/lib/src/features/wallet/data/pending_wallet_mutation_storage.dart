import 'dart:convert';

import 'package:bingo_player/src/features/wallet/domain/wallet_models.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';

final pendingWalletMutationStorageProvider =
    Provider<PendingWalletMutationStorage>(
      (ref) => SecurePendingWalletMutationStorage(),
    );

class PendingDeposit {
  const PendingDeposit({required this.request, required this.idempotencyKey});

  final DepositRequest request;
  final String idempotencyKey;

  String encode() => jsonEncode({
    'request': request.toJson(),
    'idempotencyKey': idempotencyKey,
  });

  factory PendingDeposit.decode(String value) {
    final json = Map<String, dynamic>.from(jsonDecode(value) as Map);
    final request = Map<String, dynamic>.from(json['request'] as Map);
    return PendingDeposit(
      request: DepositRequest(
        receivingBankAccountId: (request['receivingBankAccountId'] as num?)
            ?.toInt(),
        submittedCashAmount: request['submittedCashAmount'].toString(),
        currency: request['currency'] as String,
        telebirrReference: request['telebirrReference'] as String,
        payerPhoneNumber: request['payerPhoneNumber'] as String?,
        recipientAccountSuffix: request['recipientAccountSuffix'] as String?,
        playerTransactionAt: DateTime.tryParse(
          request['playerTransactionAt'] as String? ?? '',
        ),
        submissionMethod: request['submissionMethod'] as String? ?? 'MANUAL',
      ),
      idempotencyKey: json['idempotencyKey'] as String,
    );
  }
}

class PendingWalletTransfer {
  const PendingWalletTransfer({
    required this.request,
    required this.recipient,
    required this.idempotencyKey,
  });

  final WalletTransferRequest request;
  final WalletRecipientLookup recipient;
  final String idempotencyKey;

  String encode() => jsonEncode({
    'request': request.toJson(),
    'recipient': {
      'userId': recipient.userId,
      'displayName': recipient.displayName,
      'normalizedPhone': recipient.normalizedPhone,
    },
    'idempotencyKey': idempotencyKey,
  });

  factory PendingWalletTransfer.decode(String value) {
    final json = Map<String, dynamic>.from(jsonDecode(value) as Map);
    return PendingWalletTransfer(
      request: WalletTransferRequest.fromJson(
        Map<String, dynamic>.from(json['request'] as Map),
      ),
      recipient: WalletRecipientLookup.fromJson(
        Map<String, dynamic>.from(json['recipient'] as Map),
      ),
      idempotencyKey: json['idempotencyKey'] as String,
    );
  }
}

abstract interface class PendingWalletMutationStorage {
  Future<PendingDeposit?> readDeposit(int userId);
  Future<void> writeDeposit(int userId, PendingDeposit pending);
  Future<void> clearDeposit(int userId);
  Future<PendingWalletTransfer?> readTransfer(int userId);
  Future<void> writeTransfer(int userId, PendingWalletTransfer pending);
  Future<void> clearTransfer(int userId);
}

class SecurePendingWalletMutationStorage
    implements PendingWalletMutationStorage {
  SecurePendingWalletMutationStorage({FlutterSecureStorage? storage})
    : _storage = storage ?? const FlutterSecureStorage();

  final FlutterSecureStorage _storage;

  String _key(String kind, int userId) => 'wallet.$kind.pending.$userId';

  @override
  Future<PendingDeposit?> readDeposit(int userId) async {
    final value = await _storage.read(key: _key('deposit', userId));
    return value == null ? null : PendingDeposit.decode(value);
  }

  @override
  Future<void> writeDeposit(int userId, PendingDeposit pending) =>
      _storage.write(key: _key('deposit', userId), value: pending.encode());

  @override
  Future<void> clearDeposit(int userId) =>
      _storage.delete(key: _key('deposit', userId));

  @override
  Future<PendingWalletTransfer?> readTransfer(int userId) async {
    final value = await _storage.read(key: _key('transfer', userId));
    return value == null ? null : PendingWalletTransfer.decode(value);
  }

  @override
  Future<void> writeTransfer(int userId, PendingWalletTransfer pending) =>
      _storage.write(key: _key('transfer', userId), value: pending.encode());

  @override
  Future<void> clearTransfer(int userId) =>
      _storage.delete(key: _key('transfer', userId));
}
