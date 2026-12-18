import 'dart:convert';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import '../domain/support_models.dart';

final pendingSupportTicketStorageProvider =
    Provider<PendingSupportTicketStorage>(
      (ref) => PendingSupportTicketStorage(),
    );

class PendingSupportTicket {
  const PendingSupportTicket(this.request, this.key);
  final SupportTicketCreateRequest request;
  final String key;
  String encode() => jsonEncode({'request': request.toJson(), 'key': key});
  factory PendingSupportTicket.decode(String value) {
    final json = Map<String, dynamic>.from(jsonDecode(value) as Map);
    return PendingSupportTicket(
      SupportTicketCreateRequest.fromJson(
        Map<String, dynamic>.from(json['request'] as Map),
      ),
      json['key'] as String,
    );
  }
}

class PendingSupportTicketStorage {
  final FlutterSecureStorage _storage = const FlutterSecureStorage();
  String _key(int userId) => 'support.ticket.pending.$userId';
  Future<PendingSupportTicket?> read(int userId) async {
    final value = await _storage.read(key: _key(userId));
    return value == null ? null : PendingSupportTicket.decode(value);
  }

  Future<void> write(int userId, PendingSupportTicket value) =>
      _storage.write(key: _key(userId), value: value.encode());
  Future<void> clear(int userId) => _storage.delete(key: _key(userId));

  String _replyKey(int userId, int ticketId) =>
      'support.ticket.reply.pending.$userId.$ticketId';

  Future<PendingSupportReply?> readReply(int userId, int ticketId) async {
    final value = await _storage.read(key: _replyKey(userId, ticketId));
    return value == null ? null : PendingSupportReply.decode(value);
  }

  Future<void> writeReply(
    int userId,
    int ticketId,
    PendingSupportReply value,
  ) => _storage.write(key: _replyKey(userId, ticketId), value: value.encode());

  Future<void> clearReply(int userId, int ticketId) =>
      _storage.delete(key: _replyKey(userId, ticketId));
}

class PendingSupportReply {
  const PendingSupportReply(this.body, this.key);
  final String body;
  final String key;

  String encode() => jsonEncode({'body': body, 'key': key});
  factory PendingSupportReply.decode(String value) {
    final json = Map<String, dynamic>.from(jsonDecode(value) as Map);
    return PendingSupportReply(json['body'] as String, json['key'] as String);
  }
}
