import 'package:bingo_player/src/core/date_time/api_instant.dart';
import 'package:bingo_player/src/core/parsing/json_bool.dart';

class PlayerAppContent {
  const PlayerAppContent({
    this.bannerTitleEn,
    this.bannerTitleAm,
    this.bannerBodyEn,
    this.bannerBodyAm,
    this.bannerImageUrl,
    this.termsUrl,
    this.telegramUrl,
    this.tiktokUrl,
    this.supportPhoneNumbers,
  });

  final String? bannerTitleEn;
  final String? bannerTitleAm;
  final String? bannerBodyEn;
  final String? bannerBodyAm;
  final String? bannerImageUrl;
  final String? termsUrl;
  final String? telegramUrl;
  final String? tiktokUrl;
  final String? supportPhoneNumbers;

  factory PlayerAppContent.fromJson(Map<String, dynamic> json) =>
      PlayerAppContent(
        bannerTitleEn: json['bannerTitleEn']?.toString(),
        bannerTitleAm: json['bannerTitleAm']?.toString(),
        bannerBodyEn: json['bannerBodyEn']?.toString(),
        bannerBodyAm: json['bannerBodyAm']?.toString(),
        bannerImageUrl: json['bannerImageUrl']?.toString(),
        termsUrl: json['termsUrl']?.toString(),
        telegramUrl: json['telegramUrl']?.toString(),
        tiktokUrl: json['tiktokUrl']?.toString(),
        supportPhoneNumbers: json['supportPhoneNumbers']?.toString(),
      );
}

class PlayerAnnouncement {
  const PlayerAnnouncement({
    required this.id,
    required this.titleEn,
    required this.titleAm,
    required this.bodyEn,
    required this.bodyAm,
    required this.imageUrl,
    required this.published,
    required this.read,
    required this.createdAt,
  });

  final int id;
  final String titleEn;
  final String? titleAm;
  final String bodyEn;
  final String? bodyAm;
  final String? imageUrl;
  final bool published;
  final bool read;
  final DateTime createdAt;

  factory PlayerAnnouncement.fromJson(Map<String, dynamic> json) =>
      PlayerAnnouncement(
        id: (json['id'] as num?)?.toInt() ?? 0,
        titleEn: json['titleEn']?.toString() ?? '',
        titleAm: json['titleAm']?.toString(),
        bodyEn: json['bodyEn']?.toString() ?? '',
        bodyAm: json['bodyAm']?.toString(),
        imageUrl: json['imageUrl']?.toString(),
        published: jsonBool(json['published']),
        read: jsonBool(json['read']),
        createdAt:
            tryParseApiInstant(json['createdAt']?.toString() ?? '') ??
            DateTime.fromMillisecondsSinceEpoch(0),
      );
}

class PlayerNotificationItem {
  const PlayerNotificationItem({required this.id, required this.category,
    required this.priority, required this.title, required this.body,
    required this.actionLabel, required this.deepLink, required this.createdAt,
    required this.read, this.expiresAt, this.groupKey});
  final int id;
  final String category;
  final String priority;
  final String title;
  final String body;
  final String? actionLabel;
  final String? deepLink;
  final DateTime createdAt;
  final DateTime? expiresAt;
  final bool read;
  final String? groupKey;

  factory PlayerNotificationItem.fromJson(Map<String, dynamic> json) => PlayerNotificationItem(
    id: (json['id'] as num?)?.toInt() ?? 0,
    category: json['category']?.toString() ?? 'SYSTEM',
    priority: json['priority']?.toString() ?? 'NORMAL',
    title: json['title']?.toString() ?? '', body: json['body']?.toString() ?? '',
    actionLabel: json['actionLabel']?.toString(), deepLink: json['deepLink']?.toString(),
    createdAt: tryParseApiInstant(json['createdAt']?.toString() ?? '') ?? DateTime.fromMillisecondsSinceEpoch(0),
    expiresAt: tryParseApiInstant(json['expiresAt']?.toString() ?? ''),
    read: jsonBool(json['read']), groupKey: json['groupKey']?.toString(),
  );
}

class PlayerGameHistoryItem {
  const PlayerGameHistoryItem({
    required this.ticketId,
    required this.sessionId,
    required this.roomName,
    required this.sessionName,
    required this.sessionState,
    required this.ticketCode,
    required this.purchasedAt,
    this.endedAt,
  });

  final int ticketId;
  final int sessionId;
  final String roomName;
  final String sessionName;
  final String sessionState;
  final String ticketCode;
  final DateTime purchasedAt;
  final DateTime? endedAt;

  factory PlayerGameHistoryItem.fromJson(Map<String, dynamic> json) =>
      PlayerGameHistoryItem(
        ticketId: (json['ticketId'] as num?)?.toInt() ?? 0,
        sessionId: (json['sessionId'] as num?)?.toInt() ?? 0,
        roomName: json['roomName']?.toString() ?? '',
        sessionName: json['sessionName']?.toString() ?? '',
        sessionState: json['sessionState']?.toString() ?? '',
        ticketCode: json['ticketCode']?.toString() ?? '',
        endedAt: tryParseApiInstant(json['endedAt']?.toString() ?? ''),
        purchasedAt:
            tryParseApiInstant(json['purchasedAt']?.toString() ?? '') ??
            DateTime.fromMillisecondsSinceEpoch(0),
      );
}

class PlayerPrizeEntitlement {
  const PlayerPrizeEntitlement({
    required this.id,
    required this.sessionName,
    required this.ticketCode,
    required this.prizeType,
    required this.status,
    required this.claimStatus,
    required this.amount,
    required this.currency,
    this.settlementPath,
  });
  final int id;
  final String sessionName;
  final String ticketCode;
  final String prizeType;
  final String status;
  final String claimStatus;
  final String amount;
  final String currency;
  final String? settlementPath;

  factory PlayerPrizeEntitlement.fromJson(Map<String, dynamic> json) =>
      PlayerPrizeEntitlement(
        id: (json['id'] as num?)?.toInt() ?? 0,
        sessionName: json['sessionName']?.toString() ?? '',
        ticketCode: json['ticketCode']?.toString() ?? '',
        prizeType: json['prizeType']?.toString() ?? '',
        status: json['status']?.toString() ?? '',
        claimStatus: json['claimStatus']?.toString() ?? '',
        amount: (json['amountExact'] ?? json['amount'])?.toString() ?? '0',
        currency: json['currency']?.toString() ?? '',
        settlementPath: json['settlementPath']?.toString(),
      );
}

class PlayerNotificationPreferences {
  const PlayerNotificationPreferences({
    required this.pushEnabled,
    required this.timezone,
    required this.quietHoursEnabled,
    required this.quietStart,
    required this.quietEnd,
    required this.frequencyLimitHours,
    required this.publicGamePushEnabled,
    required this.emailSupported,
    required this.categories,
  });
  final bool pushEnabled;
  final String timezone;
  final bool quietHoursEnabled;
  final String? quietStart;
  final String? quietEnd;
  final int frequencyLimitHours;
  final bool publicGamePushEnabled;
  final bool emailSupported;
  final Map<String, bool> categories;

  factory PlayerNotificationPreferences.fromJson(Map<String, dynamic> json) {
    final categoryJson = (json['categories'] as List<dynamic>? ?? const [])
        .whereType<Map>()
        .map((value) => Map<String, dynamic>.from(value));
    return PlayerNotificationPreferences(
      pushEnabled: json['pushEnabled'] == true,
      timezone: json['timezone']?.toString() ?? 'UTC',
      quietHoursEnabled: json['quietHoursEnabled'] == true,
      quietStart: json['quietStart']?.toString(),
      quietEnd: json['quietEnd']?.toString(),
      frequencyLimitHours: (json['frequencyLimitHours'] as num?)?.toInt() ?? 0,
      publicGamePushEnabled: json['publicGamePushEnabled'] == true,
      emailSupported: json['emailSupported'] == true,
      categories: {
        for (final category in categoryJson)
          category['key'].toString(): category['pushEnabled'] == true,
      },
    );
  }

  Map<String, dynamic> toJson() => {
    'pushEnabled': pushEnabled,
    'timezone': timezone,
    'quietHoursEnabled': quietHoursEnabled,
    'quietStart': quietStart,
    'quietEnd': quietEnd,
    'frequencyLimitHours': frequencyLimitHours,
    'publicGamePushEnabled': publicGamePushEnabled,
    'emailSupported': emailSupported,
    'categories': [
      for (final entry in categories.entries)
        {
          'key': entry.key,
          'pushEnabled': entry.value,
          'emailEnabled': false,
        },
    ],
  };

  PlayerNotificationPreferences copyWith({
    bool? pushEnabled,
    String? timezone,
    bool? quietHoursEnabled,
    String? quietStart,
    String? quietEnd,
    int? frequencyLimitHours,
    Map<String, bool>? categories,
  }) => PlayerNotificationPreferences(
    pushEnabled: pushEnabled ?? this.pushEnabled,
    timezone: timezone ?? this.timezone,
    quietHoursEnabled: quietHoursEnabled ?? this.quietHoursEnabled,
    quietStart: quietStart ?? this.quietStart,
    quietEnd: quietEnd ?? this.quietEnd,
    frequencyLimitHours: frequencyLimitHours ?? this.frequencyLimitHours,
    publicGamePushEnabled: categories?['PUBLIC_GAME_ANNOUNCEMENTS'] ?? publicGamePushEnabled,
    emailSupported: emailSupported,
    categories: categories ?? this.categories,
  );
}
