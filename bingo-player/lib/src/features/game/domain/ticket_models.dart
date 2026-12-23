import 'package:bingo_player/src/core/date_time/api_instant.dart';
import 'package:bingo_player/src/core/network/api_error.dart';

String formatTicketDisplayCode(String publicTicketCode, {int? fallbackId}) {
  final digits = publicTicketCode.replaceAll(RegExp(r'[^0-9]'), '');
  if (digits.isEmpty && fallbackId == null) return publicTicketCode;
  final normalized = (digits.isEmpty ? '$fallbackId' : digits).padLeft(6, '0');
  final suffix = normalized.substring(normalized.length - 6);
  return '${suffix.substring(0, 3)}-${suffix.substring(3)}';
}

class TicketResponse {
  const TicketResponse({
    required this.id,
    required this.sessionId,
    required this.ownerId,
    required this.publicTicketCode,
    required this.operationId,
    required this.grid,
    required this.purchasedAt,
    this.eligibleClaimPatterns = const [],
    this.winningPrizeAmounts = const {},
    this.prizeCurrency = '',
    this.disqualified = false,
  });

  final int id;
  final int sessionId;
  final int ownerId;
  final String publicTicketCode;
  final String operationId;
  final List<List<int>> grid;
  final DateTime purchasedAt;
  final List<String> eligibleClaimPatterns;
  final Map<String, num> winningPrizeAmounts;
  final String prizeCurrency;
  final bool disqualified;

  Map<String, num> get confirmedPrizes => Map.fromEntries(
    winningPrizeAmounts.entries.where(
      (entry) =>
          eligibleClaimPatterns.contains(entry.key) &&
          entry.value.isFinite &&
          entry.value >= 0,
    ),
  );
  int get totalWinningMinor => confirmedPrizes.values.fold(
    0,
    (sum, amount) => sum + (amount * 100).round(),
  );

  factory TicketResponse.fromJson(Map<String, dynamic> json) {
    return TicketResponse(
      winningPrizeAmounts: Map<String, num>.fromEntries(
        (json['winningPrizeAmounts'] as Map? ?? const {}).entries
            .where((entry) => entry.value is num)
            .map((entry) => MapEntry(entry.key.toString(), entry.value as num)),
      ),
      prizeCurrency: json['prizeCurrency']?.toString() ?? '',
      disqualified: json['disqualified'] == true,
      eligibleClaimPatterns:
          (json['eligibleClaimPatterns'] as List? ?? const [])
              .map((value) => value.toString())
              .toList(),
      id: (json['id'] as num?)?.toInt() ?? 0,
      sessionId: (json['sessionId'] as num?)?.toInt() ?? 0,
      ownerId: (json['ownerId'] as num?)?.toInt() ?? 0,
      publicTicketCode: json['publicTicketCode']?.toString() ?? '',
      operationId: json['operationId']?.toString() ?? '',
      grid: (json['grid'] as List? ?? const [])
          .map(
            (row) => (row as List? ?? const [])
                .map((cell) => (cell as num?)?.toInt() ?? 0)
                .toList(),
          )
          .toList(),
      purchasedAt:
          tryParseApiInstant(json['purchasedAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
    );
  }
}

class TicketPurchaseResponse {
  const TicketPurchaseResponse({required this.ticket});

  final TicketResponse ticket;

  factory TicketPurchaseResponse.fromJson(Map<String, dynamic> json) {
    return TicketPurchaseResponse(
      ticket: TicketResponse.fromJson(
        Map<String, dynamic>.from(json['ticket'] as Map),
      ),
    );
  }
}

class TicketBulkPurchaseResponse {
  const TicketBulkPurchaseResponse({
    required this.tickets,
    this.chargedAmountMinor,
    this.currency,
    this.failure,
  });

  final List<TicketResponse> tickets;
  final int? chargedAmountMinor;
  final String? currency;

  /// Set only when a compatibility fallback confirmed some tickets but a
  /// later per-ticket request failed.
  final ApiError? failure;

  factory TicketBulkPurchaseResponse.fromJson(Map<String, dynamic> json) {
    return TicketBulkPurchaseResponse(
      tickets: (json['tickets'] as List? ?? const [])
          .whereType<Map>()
          .map(
            (ticket) =>
                TicketResponse.fromJson(Map<String, dynamic>.from(ticket)),
          )
          .toList(growable: false),
      chargedAmountMinor: json['chargedAmount'] == null
          ? null
          : ((double.tryParse(json['chargedAmount'].toString()) ?? 0) * 100)
                .round(),
      currency: json['currency']?.toString(),
    );
  }
}
