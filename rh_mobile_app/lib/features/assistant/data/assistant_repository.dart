import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/constants/api_constants.dart';
import '../../../core/network/api_client.dart';
import '../../../core/network/sse_client.dart';
import '../../workflow/data/uuid_v4.dart';
import 'assistant_models.dart';

/// Accès API M11 Chatbot RH guidé (`svc-engagement` via gateway).
class AssistantRepository {
  AssistantRepository(this._dio);

  final Dio _dio;

  Future<List<ChatbotSuggestion>> listerSuggestions() async {
    final response = await _dio.get<dynamic>(
      '${ApiConstants.chatbot}/suggestions',
      queryParameters: const {'canal': 'MOBILE'},
    );
    final raw = response.data;
    final List<dynamic> items;
    if (raw is List) {
      items = raw;
    } else if (raw is Map<String, dynamic>) {
      items = (raw['suggestions'] as List<dynamic>?) ??
          (raw['contenu'] as List<dynamic>?) ??
          (raw['items'] as List<dynamic>?) ??
          (raw['content'] as List<dynamic>?) ??
          const [];
    } else {
      items = const [];
    }
    return items
        .whereType<Map>()
        .map((e) => ChatbotSuggestion.fromJson(Map<String, dynamic>.from(e)))
        .toList();
  }

  Future<List<ChatbotMessage>> listerMessages(String conversationId) async {
    final response = await _dio.get<dynamic>(
      '${ApiConstants.chatbot}/conversations/$conversationId/messages',
    );
    final raw = response.data;
    final List<dynamic> items = raw is List
        ? raw
        : (raw is Map<String, dynamic>
            ? (raw['contenu'] as List<dynamic>?) ??
                (raw['content'] as List<dynamic>?) ??
                (raw['messages'] as List<dynamic>?) ??
                const []
            : const []);
    return items
        .whereType<Map>()
        .map((e) => ChatbotMessage.fromJson(Map<String, dynamic>.from(e)))
        .toList();
  }

  /// Envoie une question en streaming SSE (`meta`, `delta`, `actions`, `done`).
  Stream<SseEvent> envoyerMessageStream({
    String? conversationId,
    required String message,
    String? idempotencyKey,
    CancelToken? cancelToken,
  }) {
    final cle = idempotencyKey ?? genererUuidV4();
    return ouvrirFluxSse(
      dio: _dio,
      path: '${ApiConstants.chatbot}/messages/stream',
      method: 'POST',
      data: {
        if (conversationId != null && conversationId.isNotEmpty)
          'conversationId': conversationId,
        'message': message,
        'canal': 'MOBILE',
      },
      headers: {'Idempotency-Key': cle},
      cancelToken: cancelToken,
    );
  }

  Future<void> envoyerFeedback(String messageId, String feedback) async {
    await _dio.put<void>(
      '${ApiConstants.chatbot}/messages/$messageId/feedback',
      data: {'feedback': feedback},
    );
  }
}

final assistantRepositoryProvider = Provider<AssistantRepository>((ref) {
  return AssistantRepository(ref.watch(dioProvider));
});
