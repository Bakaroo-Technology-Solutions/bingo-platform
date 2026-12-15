import 'package:bingo_player/src/core/date_time/api_instant.dart';
import 'package:bingo_player/src/core/models/page_result.dart';

class SupportTicketSummary {
  const SupportTicketSummary({
    required this.id,
    required this.ticketNumber,
    required this.subject,
    required this.category,
    required this.priority,
    required this.status,
    required this.createdAt,
  });

  final int id;
  final String ticketNumber;
  final String subject;
  final String category;
  final String priority;
  final String status;
  final DateTime createdAt;

  factory SupportTicketSummary.fromJson(Map<String, dynamic> json) {
    return SupportTicketSummary(
      id: (json['id'] as num?)?.toInt() ?? 0,
      ticketNumber: json['ticketNumber']?.toString() ?? '',
      subject: json['subject']?.toString() ?? '',
      category: json['category']?.toString() ?? 'OTHER',
      priority: json['priority']?.toString() ?? 'NORMAL',
      status: json['status']?.toString() ?? 'OPEN',
      createdAt:
          tryParseApiInstant(json['createdAt']?.toString() ?? '') ??
          DateTime.now(),
    );
  }
}

class SupportTicketCreateRequest {
  const SupportTicketCreateRequest({
    required this.subject,
    required this.description,
    required this.category,
    required this.priority,
  });

  final String subject;
  final String description;
  final String category;
  final String priority;

  Map<String, dynamic> toJson() => {
    'subject': subject,
    'description': description,
    'category': category,
    'priority': priority,
  };

  factory SupportTicketCreateRequest.fromJson(Map<String, dynamic> json) =>
      SupportTicketCreateRequest(
        subject: json['subject']?.toString() ?? '',
        description: json['description']?.toString() ?? '',
        category: json['category']?.toString() ?? 'OTHER',
        priority: json['priority']?.toString() ?? 'NORMAL',
      );
}

class SupportTicketMessage {
  const SupportTicketMessage({
    required this.id,
    required this.authorId,
    required this.body,
    required this.createdAt,
  });
  final int id;
  final int authorId;
  final String body;
  final DateTime createdAt;
  factory SupportTicketMessage.fromJson(Map<String, dynamic> json) =>
      SupportTicketMessage(
        id: (json['id'] as num?)?.toInt() ?? 0,
        authorId:
            ((json['authorUserId'] ?? json['authorId']) as num?)?.toInt() ?? 0,
        body: json['body']?.toString() ?? '',
        createdAt:
            tryParseApiInstant(json['createdAt']?.toString() ?? '') ??
            DateTime.now(),
      );
}

class SupportTicketDetail {
  const SupportTicketDetail({
    required this.id,
    required this.ticketNumber,
    required this.subject,
    required this.description,
    required this.status,
    required this.messages,
  });
  final int id;
  final String ticketNumber;
  final String subject;
  final String description;
  final String status;
  final List<SupportTicketMessage> messages;
  factory SupportTicketDetail.fromJson(Map<String, dynamic> json) =>
      SupportTicketDetail(
        id: (json['id'] as num?)?.toInt() ?? 0,
        ticketNumber: json['ticketNumber']?.toString() ?? '',
        subject: json['subject']?.toString() ?? '',
        description: json['description']?.toString() ?? '',
        status: json['status']?.toString() ?? 'OPEN',
        messages: (json['messages'] as List? ?? const [])
            .map(
              (e) => SupportTicketMessage.fromJson(
                Map<String, dynamic>.from(e as Map),
              ),
            )
            .toList(),
      );
}

typedef SupportTicketPage = PageResult<SupportTicketSummary>;
