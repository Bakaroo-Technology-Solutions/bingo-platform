import 'package:bingo_player/src/core/date_time/api_instant.dart';
import 'package:bingo_player/src/core/parsing/json_bool.dart';

class PrivateGame {
  const PrivateGame({
    required this.roomId,
    required this.sessionId,
    required this.name,
    required this.state,
    required this.host,
    required this.active,
    required this.memberCount,
    required this.capacity,
    required this.startMode,
    required this.accessMode,
    required this.scheduledStartAt,
    required this.invitationPending,
  });
  final int roomId, sessionId, memberCount, capacity;
  final String name, state, startMode, accessMode;
  final bool host, active;
  final bool invitationPending;
  final DateTime? scheduledStartAt;
  bool get open => state == 'OPEN' && active;
  factory PrivateGame.fromJson(Map<String, dynamic> j) => PrivateGame(
    roomId: (j['roomId'] as num).toInt(),
    sessionId: (j['sessionId'] as num).toInt(),
    name: j['name'] as String,
    state: j['state'] as String,
    host: jsonBool(j['host']),
    active: jsonBool(j['active']),
    memberCount: (j['memberCount'] as num).toInt(),
    capacity: (j['capacity'] as num).toInt(),
    startMode: j['startMode'] as String? ?? 'SCHEDULED',
    accessMode: j['accessMode'] as String? ?? 'INVITE_CODE',
    scheduledStartAt: j['scheduledStartAt'] == null
        ? null
        : parseApiInstant(j['scheduledStartAt'] as String),
    invitationPending: jsonBool(j['invitationPending']),
  );
}

class PrivateGameInviteeStatus {
  const PrivateGameInviteeStatus({
    required this.playerId,
    required this.displayName,
    required this.normalizedPhone,
    required this.status,
  });

  final int playerId;
  final String displayName;
  final String normalizedPhone;
  final String status;

  factory PrivateGameInviteeStatus.fromJson(Map<String, dynamic> json) =>
      PrivateGameInviteeStatus(
        playerId: (json['playerId'] as num).toInt(),
        displayName: json['displayName'] as String? ?? '',
        normalizedPhone: json['normalizedPhone'] as String? ?? '',
        status: json['status'] as String,
      );
}

class PrivateGameInvitees {
  const PrivateGameInvitees({
    required this.players,
    required this.acceptedCount,
    required this.pendingCount,
    required this.declinedCount,
  });

  final List<PrivateGameInviteeStatus> players;
  final int acceptedCount;
  final int pendingCount;
  final int declinedCount;

  factory PrivateGameInvitees.fromJson(Map<String, dynamic> json) =>
      PrivateGameInvitees(
        players: (json['players'] as List? ?? const [])
            .map(
              (item) => PrivateGameInviteeStatus.fromJson(
                Map<String, dynamic>.from(item as Map),
              ),
            )
            .toList(),
        acceptedCount: (json['acceptedCount'] as num? ?? 0).toInt(),
        pendingCount: (json['pendingCount'] as num? ?? 0).toInt(),
        declinedCount: (json['declinedCount'] as num? ?? 0).toInt(),
      );
}

class PrivateGameInvitationDetails {
  const PrivateGameInvitationDetails({
    required this.game,
    required this.hostDisplayName,
    required this.ticketPrice,
    required this.currency,
    required this.maxTicketsPerPlayer,
    required this.winningPatterns,
  });

  final PrivateGame game;
  final String hostDisplayName;
  final String ticketPrice;
  final String currency;
  final int maxTicketsPerPlayer;
  final List<String> winningPatterns;

  factory PrivateGameInvitationDetails.fromJson(
    Map<String, dynamic> json,
  ) => PrivateGameInvitationDetails(
    game: PrivateGame.fromJson(Map<String, dynamic>.from(json['game'] as Map)),
    hostDisplayName: json['hostDisplayName'] as String? ?? '',
    ticketPrice:
        (json['ticketPriceExact'] ?? json['ticketPrice'])?.toString() ?? '0',
    currency: json['currency'] as String? ?? 'ETB',
    maxTicketsPerPlayer: (json['maxTicketsPerPlayer'] as num).toInt(),
    winningPatterns: (json['winningPatterns'] as List? ?? const [])
        .map((item) => item.toString())
        .toList(),
  );
}

class PrivateInvitee {
  const PrivateInvitee({
    required this.playerId,
    required this.displayName,
    required this.normalizedPhone,
  });

  final int playerId;
  final String displayName;
  final String normalizedPhone;

  factory PrivateInvitee.fromJson(Map<String, dynamic> json) => PrivateInvitee(
    playerId: (json['playerId'] as num).toInt(),
    displayName: json['displayName'] as String? ?? '',
    normalizedPhone: json['normalizedPhone'] as String? ?? '',
  );
}

class PrivateInviteeSearchResult {
  const PrivateInviteeSearchResult({
    required this.found,
    required this.notFound,
    required this.cannotInvite,
  });

  final List<PrivateInvitee> found;
  final List<String> notFound;
  final List<String> cannotInvite;

  factory PrivateInviteeSearchResult.fromJson(Map<String, dynamic> json) =>
      PrivateInviteeSearchResult(
        found: (json['found'] as List? ?? const [])
            .map(
              (item) => PrivateInvitee.fromJson(
                Map<String, dynamic>.from(item as Map),
              ),
            )
            .toList(),
        notFound: (json['notFound'] as List? ?? const [])
            .map((item) => item.toString())
            .toList(),
        cannotInvite: (json['cannotInvite'] as List? ?? const [])
            .map((item) => item.toString())
            .toList(),
      );
}

class PrivateInviteGroup {
  const PrivateInviteGroup({
    required this.id,
    required this.name,
    required this.members,
  });

  final int id;
  final String name;
  final List<PrivateInvitee> members;

  factory PrivateInviteGroup.fromJson(Map<String, dynamic> json) =>
      PrivateInviteGroup(
        id: (json['id'] as num).toInt(),
        name: json['name'] as String,
        members: (json['members'] as List? ?? const [])
            .map(
              (item) => PrivateInvitee.fromJson(
                Map<String, dynamic>.from(item as Map),
              ),
            )
            .toList(),
      );
}

class PrivateGamePolicy {
  const PrivateGamePolicy({
    required this.winnerPayoutPercentage,
    required this.minimumPlatformFee,
    required this.minimumTicketPrice,
  });

  final String winnerPayoutPercentage;
  final String minimumPlatformFee;
  final String minimumTicketPrice;

  factory PrivateGamePolicy.fromJson(
    Map<String, dynamic> j,
  ) => PrivateGamePolicy(
    winnerPayoutPercentage:
        (j['winnerPayoutPercentageExact'] ?? j['winnerPayoutPercentage'])
            ?.toString() ??
        '0',
    minimumPlatformFee:
        (j['minimumPlatformFeeExact'] ?? j['minimumPlatformFee'])?.toString() ??
        '0',
    // Older backend deployments do not return this field yet. Those
    // deployments also do not enforce the newer minimum-price rule.
    minimumTicketPrice:
        (j['minimumTicketPriceExact'] ?? j['minimumTicketPrice'])?.toString() ??
        '0.01',
  );
}

class DailyChallenge {
  const DailyChallenge({
    required this.code,
    required this.target,
    required this.progress,
    required this.points,
    required this.completed,
    required this.claimed,
  });
  final String code;
  final int target, progress, points;
  final bool completed, claimed;
  factory DailyChallenge.fromJson(Map<String, dynamic> j) => DailyChallenge(
    code: j['code'] as String,
    target: (j['target'] as num).toInt(),
    progress: (j['progress'] as num).toInt(),
    points: (j['points'] as num).toInt(),
    completed: jsonBool(j['completed']),
    claimed: jsonBool(j['claimed']),
  );
}

class DailyProgress {
  const DailyProgress({
    required this.businessDate,
    required this.timezone,
    required this.resetsAt,
    required this.totalPoints,
    required this.challenges,
  });
  final String businessDate, timezone;
  final DateTime resetsAt;
  final int totalPoints;
  final List<DailyChallenge> challenges;
  factory DailyProgress.fromJson(Map<String, dynamic> j) => DailyProgress(
    businessDate: j['businessDate'] as String,
    timezone: j['timezone'] as String,
    resetsAt: parseApiInstant(j['resetsAt'] as String),
    totalPoints: (j['totalPoints'] as num).toInt(),
    challenges: (j['challenges'] as List)
        .map(
          (v) => DailyChallenge.fromJson(Map<String, dynamic>.from(v as Map)),
        )
        .toList(),
  );
}

class RankingEntry {
  const RankingEntry({
    required this.rank,
    required this.alias,
    required this.points,
    required this.me,
  });
  final int rank, points;
  final String alias;
  final bool me;
  factory RankingEntry.fromJson(Map<String, dynamic> j) => RankingEntry(
    rank: (j['rank'] as num).toInt(),
    alias: j['alias'] as String,
    points: (j['points'] as num).toInt(),
    me: jsonBool(j['me']),
  );
}

class Ranking {
  const Ranking({
    required this.entries,
    required this.totalPlayers,
    required this.page,
    required this.size,
    required this.myPoints,
    required this.myRank,
    required this.alias,
    required this.visible,
    required this.timezone,
  });
  final List<RankingEntry> entries;
  final int totalPlayers, page, size, myPoints;
  final int? myRank;
  final String? alias;
  final bool visible;
  final String timezone;
  factory Ranking.fromJson(Map<String, dynamic> j) {
    final profile = Map<String, dynamic>.from(j['profile'] as Map);
    return Ranking(
      entries: (j['entries'] as List)
          .map(
            (v) => RankingEntry.fromJson(Map<String, dynamic>.from(v as Map)),
          )
          .toList(),
      totalPlayers: (j['totalPlayers'] as num).toInt(),
      page: (j['page'] as num).toInt(),
      size: (j['size'] as num).toInt(),
      myPoints: (j['myPoints'] as num).toInt(),
      myRank: (j['myRank'] as num?)?.toInt(),
      alias: profile['alias'] as String?,
      visible: jsonBool(profile['visible']),
      timezone: j['timezone'] as String,
    );
  }
}
