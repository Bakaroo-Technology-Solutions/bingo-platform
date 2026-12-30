import 'package:bingo_player/src/core/date_time/api_instant.dart';
import 'package:bingo_player/src/core/parsing/json_bool.dart';

class SpectatorWinningTicket {
  const SpectatorWinningTicket({
    required this.grid,
    required this.winningPatterns,
    this.ticketCode = '',
  });

  final List<List<int>> grid;
  final List<String> winningPatterns;
  final String ticketCode;

  factory SpectatorWinningTicket.fromJson(Map<String, dynamic> json) {
    return SpectatorWinningTicket(
      grid: _spectatorGridFromJson(json['grid']),
      winningPatterns: _spectatorPatternsFromJson(json['winningPatterns']),
      ticketCode: json['ticketCode']?.toString() ?? '',
    );
  }
}

class SpectatorBoardResponse {
  const SpectatorBoardResponse({
    required this.grid,
    required this.winningPatterns,
    this.winningTickets = const [],
    this.playerClaimSubmitted = false,
  });

  final List<List<int>> grid;
  final List<String> winningPatterns;
  final List<SpectatorWinningTicket> winningTickets;
  final bool playerClaimSubmitted;

  factory SpectatorBoardResponse.fromJson(Map<String, dynamic> json) {
    final grid = _spectatorGridFromJson(json['grid']);
    final winningPatterns = _spectatorPatternsFromJson(json['winningPatterns']);
    final winningTickets = (json['winningTickets'] as List? ?? const [])
        .whereType<Map>()
        .map(
          (ticket) => SpectatorWinningTicket.fromJson(
            Map<String, dynamic>.from(ticket),
          ),
        )
        .toList(growable: false);
    return SpectatorBoardResponse(
      grid: grid,
      winningPatterns: winningPatterns,
      winningTickets: winningTickets.isEmpty && winningPatterns.isNotEmpty
          ? [
              SpectatorWinningTicket(
                grid: grid,
                winningPatterns: winningPatterns,
              ),
            ]
          : winningTickets,
      playerClaimSubmitted: jsonBool(json['playerClaimSubmitted']),
    );
  }
}

List<List<int>> _spectatorGridFromJson(Object? value) =>
    (value as List? ?? const [])
        .map(
          (row) => (row as List? ?? const [])
              .map((cell) => (cell as num?)?.toInt() ?? 0)
              .toList(growable: false),
        )
        .toList(growable: false);

List<String> _spectatorPatternsFromJson(Object? value) =>
    (value as List? ?? const []).whereType<String>().toList(growable: false);

class LiveDrawEvent {
  const LiveDrawEvent({
    required this.sessionId,
    required this.sequenceNo,
    required this.numberDrawn,
    required this.drawnAt,
    this.id,
    this.operationId,
  });

  final int? id;
  final int sessionId;
  final int sequenceNo;
  final int numberDrawn;
  final String? operationId;
  final DateTime drawnAt;

  factory LiveDrawEvent.fromJson(Map<String, dynamic> json) {
    return LiveDrawEvent(
      id: (json['id'] as num?)?.toInt(),
      sessionId: (json['sessionId'] as num?)?.toInt() ?? 0,
      sequenceNo: (json['sequenceNo'] as num?)?.toInt() ?? 0,
      numberDrawn: (json['numberDrawn'] as num?)?.toInt() ?? 0,
      operationId: json['operationId']?.toString(),
      drawnAt: tryParseApiInstant(json['drawnAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
    );
  }
}

class WinClaimRecord {
  const WinClaimRecord({
    required this.id,
    required this.ticketId,
    required this.sessionId,
    required this.claimantId,
    required this.claimedPattern,
    required this.status,
    required this.serverValidationPassed,
    this.playerInitiated = false,
    this.winningDrawSequence,
    required this.drawSequenceSnapshot,
    required this.calledNumbersSnapshot,
    required this.operationId,
    required this.createdAt,
    required this.updatedAt,
    this.serverValidationCode,
    this.serverValidationMessage,
    this.publicTicketCode,
    this.evidenceJson,
    this.reviewNote,
    this.reviewedBy,
    this.reviewedAt,
    this.entitlementId,
    this.prizeAmount,
    this.prizeCurrency,
    this.prizeStatus,
    this.settlementPath,
    this.claimDeadline,
    this.nextAction,
    this.prizeCreditEnabled = true,
  });

  final int id;
  final int ticketId;
  final int sessionId;
  final int claimantId;
  final String claimedPattern;
  final String status;
  final bool serverValidationPassed;
  final bool playerInitiated;
  final int? winningDrawSequence;
  final String? serverValidationCode;
  final String? serverValidationMessage;
  final String? publicTicketCode;
  final int drawSequenceSnapshot;
  final List<int> calledNumbersSnapshot;
  final String? evidenceJson;
  final String operationId;
  final String? reviewNote;
  final int? reviewedBy;
  final DateTime? reviewedAt;
  final int? entitlementId;
  final String? prizeAmount;
  final String? prizeCurrency;
  final String? prizeStatus;
  final String? settlementPath;
  final DateTime? claimDeadline;
  final String? nextAction;
  final bool prizeCreditEnabled;
  final DateTime createdAt;
  final DateTime updatedAt;

  factory WinClaimRecord.fromJson(Map<String, dynamic> json) {
    return WinClaimRecord(
      id: (json['id'] as num?)?.toInt() ?? 0,
      ticketId: (json['ticketId'] as num?)?.toInt() ?? 0,
      sessionId: (json['sessionId'] as num?)?.toInt() ?? 0,
      claimantId: (json['claimantId'] as num?)?.toInt() ?? 0,
      claimedPattern: json['claimedPattern']?.toString() ?? '',
      status: json['status']?.toString() ?? '',
      serverValidationPassed: jsonBool(json['serverValidationPassed']),
      playerInitiated: jsonBool(json['playerInitiated']),
      winningDrawSequence: (json['winningDrawSequence'] as num?)?.toInt(),
      serverValidationCode: json['serverValidationCode']?.toString(),
      serverValidationMessage: json['serverValidationMessage']?.toString(),
      publicTicketCode: json['publicTicketCode']?.toString(),
      drawSequenceSnapshot:
          (json['drawSequenceSnapshot'] as num?)?.toInt() ?? 0,
      calledNumbersSnapshot:
          (json['calledNumbersSnapshot'] as List? ?? const [])
              .map((item) => (item as num?)?.toInt() ?? 0)
              .toList(),
      evidenceJson: json['evidenceJson']?.toString(),
      operationId: json['operationId']?.toString() ?? '',
      reviewNote: json['reviewNote']?.toString(),
      reviewedBy: (json['reviewedBy'] as num?)?.toInt(),
      reviewedAt: tryParseApiInstant(json['reviewedAt']?.toString() ?? ''),
      entitlementId: (json['entitlementId'] as num?)?.toInt(),
      prizeAmount:
          (json['prizeAmountExact'] ?? json['prizeAmount'])?.toString(),
      prizeCurrency: json['prizeCurrency']?.toString(),
      prizeStatus: json['prizeStatus']?.toString(),
      settlementPath: json['settlementPath']?.toString(),
      claimDeadline: tryParseApiInstant(
        json['claimDeadline']?.toString() ?? '',
      ),
      nextAction: json['nextAction']?.toString(),
      prizeCreditEnabled: jsonBool(json['prizeCreditEnabled']),
      createdAt: tryParseApiInstant(json['createdAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
      updatedAt: tryParseApiInstant(json['updatedAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
    );
  }

  bool get isFinalStatus =>
      status == 'APPROVED' ||
      status == 'REJECTED' ||
      status == 'FAILED_SERVER_VALIDATION' ||
      status == 'DISQUALIFIED' ||
      status == 'EXPIRED' ||
      status == 'VOID';

  bool get hasSettlementRecord => entitlementId != null;
}
