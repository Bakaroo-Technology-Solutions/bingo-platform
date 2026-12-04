import 'package:bingo_player/src/core/models/page_result.dart';
import 'package:bingo_player/src/features/support/domain/support_models.dart';
import 'package:dio/dio.dart';
import 'package:uuid/uuid.dart';

class SupportApi {
  SupportApi(this._dio);

  final Dio _dio;

  Future<PageResult<SupportTicketSummary>> getMyTickets({
    required int page,
    required int size,
  }) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/support/tickets',
      queryParameters: {'page': page, 'size': size},
    );
    return PageResult.fromJson(
      response.data ?? const <String, dynamic>{},
      SupportTicketSummary.fromJson,
    );
  }

  Future<SupportTicketSummary> createTicket(
    SupportTicketCreateRequest request, {
    String? idempotencyKey,
  }) async {
    final response = await _dio.post<Map<String, dynamic>>(
      '/api/v1/support/tickets',
      data: request.toJson(),
      options: Options(
        headers: {'Idempotency-Key': idempotencyKey ?? const Uuid().v4()},
      ),
    );
    return SupportTicketSummary.fromJson(
      response.data ?? const <String, dynamic>{},
    );
  }

  Future<SupportTicketDetail> getMyTicket(int id) async {
    final response = await _dio.get<Map<String, dynamic>>(
      '/api/v1/support/tickets/$id',
    );
    return SupportTicketDetail.fromJson(response.data ?? const {});
  }

  Future<SupportTicketDetail> reply(
    int id,
    String body, {
    required String idempotencyKey,
  }) async {
    final response = await _dio.post<Map<String, dynamic>>(
      '/api/v1/support/tickets/$id/messages',
      data: {'body': body},
      options: Options(headers: {'Idempotency-Key': idempotencyKey}),
    );
    return SupportTicketDetail.fromJson(response.data ?? const {});
  }
}
