import 'package:bingo_player/src/core/date_time/api_instant.dart';
import 'package:bingo_player/src/core/parsing/json_bool.dart';

String _exactDecimal(Map<String, dynamic> json, String field) =>
    (json['${field}Exact'] ?? json[field])?.toString() ?? '0';

class BingoPrizeConfig {
  const BingoPrizeConfig({
    required this.prizeType,
    required this.amount,
    required this.settlementPath,
  });

  final String prizeType;
  final String amount;
  final String settlementPath;

  factory BingoPrizeConfig.fromJson(Map<String, dynamic> json) {
    return BingoPrizeConfig(
      prizeType: json['prizeType']?.toString() ?? '',
      amount: _exactDecimal(json, 'amount'),
      settlementPath: json['settlementPath']?.toString() ?? '',
    );
  }
}

class BingoRoom {
  const BingoRoom({
    required this.id,
    required this.name,
    required this.ticketPrice,
    required this.currency,
    required this.timezone,
    required this.scheduleRule,
    required this.sessionCapacity,
    required this.maxTicketsPerPlayer,
    required this.ticketSalesCloseOnSessionStart,
    required this.allowMultipleWinnersPerPrize,
    required this.active,
    required this.configuredPatterns,
    required this.configuredPrizes,
    required this.createdAt,
    required this.updatedAt,
    this.description,
  });

  final int id;
  final String name;
  final String? description;
  final String ticketPrice;
  final String currency;
  final String timezone;
  final String scheduleRule;
  final int sessionCapacity;
  final int maxTicketsPerPlayer;
  final bool ticketSalesCloseOnSessionStart;
  final bool allowMultipleWinnersPerPrize;
  final bool active;
  final List<String> configuredPatterns;
  final List<BingoPrizeConfig> configuredPrizes;
  final DateTime createdAt;
  final DateTime updatedAt;

  factory BingoRoom.fromJson(Map<String, dynamic> json) {
    return BingoRoom(
      id: (json['id'] as num?)?.toInt() ?? 0,
      name: json['name']?.toString() ?? '',
      description: json['description']?.toString(),
      ticketPrice: _exactDecimal(json, 'ticketPrice'),
      currency: json['currency']?.toString() ?? '',
      timezone: json['timezone']?.toString() ?? '',
      scheduleRule: json['scheduleRule']?.toString() ?? '',
      sessionCapacity: (json['sessionCapacity'] as num?)?.toInt() ?? 0,
      maxTicketsPerPlayer: (json['maxTicketsPerPlayer'] as num?)?.toInt() ?? 0,
      ticketSalesCloseOnSessionStart: jsonBool(
        json['ticketSalesCloseOnSessionStart'],
      ),
      allowMultipleWinnersPerPrize: jsonBool(
        json['allowMultipleWinnersPerPrize'],
      ),
      active: jsonBool(json['active']),
      configuredPatterns: (json['configuredPatterns'] as List? ?? const [])
          .map((item) => item.toString())
          .toList(),
      configuredPrizes: (json['configuredPrizes'] as List? ?? const [])
          .whereType<Map>()
          .map(
            (item) =>
                BingoPrizeConfig.fromJson(Map<String, dynamic>.from(item)),
          )
          .toList(),
      createdAt:
          tryParseApiInstant(json['createdAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
      updatedAt:
          tryParseApiInstant(json['updatedAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
    );
  }
}

class GameSession {
  const GameSession({
    required this.id,
    required this.roomId,
    required this.roomName,
    required this.sessionName,
    required this.state,
    required this.scheduledStartAt,
    this.ticketSalesCutoffAt,
    required this.ticketPrice,
    this.prizePercentage = '0',
    required this.currency,
    required this.sessionCapacity,
    required this.ticketCount,
    required this.drawCount,
    required this.createdAt,
    required this.updatedAt,
    this.startedAt,
    this.endedAt,
    this.maxTicketsPerPlayer,
    this.ticketSalesCloseOnSessionStart,
    this.allowMultipleWinnersPerPrize,
    this.claimWindowSeconds,
    this.finalClaimDeadline,
    this.privateGame = false,
    this.payoutsEnabled = false,
    this.configuredPatterns = const [],
    this.configuredPrizes = const [],
    this.drawPolicyVersion = 1,
    this.drawIntervalSeconds = 10,
    this.periodicPauseEnabled = true,
    this.callsBetweenPauses = 10,
    this.periodicPauseIntervalSeconds = 20,
  });

  final int? claimWindowSeconds;
  final DateTime? finalClaimDeadline;
  final bool privateGame;
  final bool payoutsEnabled;
  final int id;
  final int roomId;
  final String roomName;
  final String sessionName;
  final String state;
  final DateTime scheduledStartAt;
  final DateTime? ticketSalesCutoffAt;
  final DateTime? startedAt;
  final DateTime? endedAt;
  final String ticketPrice;
  final String prizePercentage;
  final String currency;
  final int sessionCapacity;
  final int? maxTicketsPerPlayer;
  final bool? ticketSalesCloseOnSessionStart;
  final bool? allowMultipleWinnersPerPrize;
  final List<String> configuredPatterns;
  final List<BingoPrizeConfig> configuredPrizes;
  final int drawPolicyVersion;
  final int drawIntervalSeconds;
  final bool periodicPauseEnabled;
  final int callsBetweenPauses;
  final int periodicPauseIntervalSeconds;
  final int ticketCount;
  final int drawCount;
  final DateTime createdAt;
  final DateTime updatedAt;

  int get availableSeats =>
      (sessionCapacity - ticketCount).clamp(0, sessionCapacity);

  factory GameSession.fromJson(Map<String, dynamic> json) {
    return GameSession(
      claimWindowSeconds: (json['claimWindowSeconds'] as num?)?.toInt(),
      finalClaimDeadline: tryParseApiInstant(
        json['finalClaimDeadline']?.toString() ?? '',
      ),
      privateGame: jsonBool(json['privateGame']),
      payoutsEnabled: jsonBool(json['payoutsEnabled']),
      drawPolicyVersion: (json['drawPolicyVersion'] as num?)?.toInt() ?? 1,
      drawIntervalSeconds: (json['drawIntervalSeconds'] as num?)?.toInt() ?? 10,
      periodicPauseEnabled: json['periodicPauseEnabled'] == null
          ? true
          : jsonBool(json['periodicPauseEnabled']),
      callsBetweenPauses: (json['callsBetweenPauses'] as num?)?.toInt() ?? 10,
      periodicPauseIntervalSeconds:
          (json['periodicPauseIntervalSeconds'] as num?)?.toInt() ?? 20,
      id: (json['id'] as num?)?.toInt() ?? 0,
      roomId: (json['roomId'] as num?)?.toInt() ?? 0,
      roomName: json['roomName']?.toString() ?? '',
      sessionName: json['sessionName']?.toString() ?? '',
      state: json['state']?.toString() ?? '',
      scheduledStartAt:
          tryParseApiInstant(json['scheduledStartAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
      ticketSalesCutoffAt: tryParseApiInstant(
        json['ticketSalesCutoffAt']?.toString() ?? '',
      ),
      startedAt: tryParseApiInstant(json['startedAt']?.toString() ?? ''),
      endedAt: tryParseApiInstant(json['endedAt']?.toString() ?? ''),
      ticketPrice: _exactDecimal(json, 'ticketPrice'),
      prizePercentage: _exactDecimal(json, 'prizePercentage'),
      currency: json['currency']?.toString() ?? '',
      sessionCapacity: (json['sessionCapacity'] as num?)?.toInt() ?? 0,
      maxTicketsPerPlayer: (json['maxTicketsPerPlayer'] as num?)?.toInt(),
      ticketSalesCloseOnSessionStart: jsonBoolOrNull(
        json['ticketSalesCloseOnSessionStart'],
      ),
      allowMultipleWinnersPerPrize: jsonBoolOrNull(
        json['allowMultipleWinnersPerPrize'],
      ),
      configuredPatterns: (json['configuredPatterns'] as List? ?? const [])
          .map((item) => item.toString())
          .toList(),
      configuredPrizes: (json['configuredPrizes'] as List? ?? const [])
          .whereType<Map>()
          .map(
            (item) =>
                BingoPrizeConfig.fromJson(Map<String, dynamic>.from(item)),
          )
          .toList(),
      ticketCount: (json['ticketCount'] as num?)?.toInt() ?? 0,
      drawCount: (json['drawCount'] as num?)?.toInt() ?? 0,
      createdAt:
          tryParseApiInstant(json['createdAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
      updatedAt:
          tryParseApiInstant(json['updatedAt']?.toString() ?? '') ??
          DateTime.fromMillisecondsSinceEpoch(0),
    );
  }
}
