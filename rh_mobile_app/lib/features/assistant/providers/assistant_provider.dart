import 'dart:async';
import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/network/sse_client.dart';
import '../data/assistant_models.dart';
import '../data/assistant_repository.dart';

class AssistantState {
  const AssistantState({
    this.conversationId,
    this.suggestions = const [],
    this.messages = const [],
    this.isLoadingSuggestions = false,
    this.isStreaming = false,
    this.errorMessage,
  });

  final String? conversationId;
  final List<ChatbotSuggestion> suggestions;
  final List<ChatbotMessage> messages;
  final bool isLoadingSuggestions;
  final bool isStreaming;
  final String? errorMessage;

  AssistantState copyWith({
    String? conversationId,
    bool clearConversation = false,
    List<ChatbotSuggestion>? suggestions,
    List<ChatbotMessage>? messages,
    bool? isLoadingSuggestions,
    bool? isStreaming,
    String? errorMessage,
    bool clearError = false,
  }) {
    return AssistantState(
      conversationId:
          clearConversation ? null : (conversationId ?? this.conversationId),
      suggestions: suggestions ?? this.suggestions,
      messages: messages ?? this.messages,
      isLoadingSuggestions: isLoadingSuggestions ?? this.isLoadingSuggestions,
      isStreaming: isStreaming ?? this.isStreaming,
      errorMessage: clearError ? null : (errorMessage ?? this.errorMessage),
    );
  }
}

class AssistantNotifier extends StateNotifier<AssistantState> {
  AssistantNotifier(this._repo, {bool autoInit = true})
      : super(const AssistantState()) {
    if (autoInit) {
      chargerSuggestions();
    }
  }

  final AssistantRepository _repo;
  StreamSubscription<SseEvent>? _streamSub;
  CancelToken? _cancelToken;

  Future<void> chargerSuggestions() async {
    state = state.copyWith(isLoadingSuggestions: true);
    try {
      final list = await _repo.listerSuggestions();
      if (!mounted) return;
      state = state.copyWith(suggestions: list, isLoadingSuggestions: false);
    } catch (_) {
      if (!mounted) return;
      state = state.copyWith(isLoadingSuggestions: false);
    }
  }

  void nouvelleConversation() {
    _streamSub?.cancel();
    _cancelToken?.cancel('Nouvelle conversation');
    state = state.copyWith(
      clearConversation: true,
      messages: const [],
      isStreaming: false,
      clearError: true,
    );
  }

  Future<void> envoyerMessage(String texte) async {
    final question = texte.trim();
    if (question.isEmpty || state.isStreaming) return;

    final now = DateTime.now();
    final userMsg = ChatbotMessage(
      id: 'local-u-${now.microsecondsSinceEpoch}',
      estUtilisateur: true,
      contenu: question,
      creeLe: now,
    );
    final assistantLocalId = 'local-a-${now.microsecondsSinceEpoch}';
    final assistantMsg = ChatbotMessage(
      id: assistantLocalId,
      estUtilisateur: false,
      contenu: '',
      enStreaming: true,
      creeLe: now,
    );

    state = state.copyWith(
      messages: [...state.messages, userMsg, assistantMsg],
      isStreaming: true,
      clearError: true,
    );

    _streamSub?.cancel();
    _cancelToken?.cancel();
    _cancelToken = CancelToken();

    final stream = _repo.envoyerMessageStream(
      conversationId: state.conversationId,
      message: question,
      cancelToken: _cancelToken,
    );

    _streamSub = stream.listen(
      (ev) => _traiterEvenement(ev, assistantLocalId),
      onError: (_) {
        if (!mounted) return;
        _finaliserMessage(
          assistantLocalId,
          contenuSecours:
              'Désolé, une erreur est survenue. Veuillez réessayer.',
        );
        state = state.copyWith(
          isStreaming: false,
          errorMessage: 'Erreur de communication avec l’assistant.',
        );
      },
      onDone: () {
        if (!mounted) return;
        _finaliserMessage(assistantLocalId);
        state = state.copyWith(isStreaming: false);
      },
      cancelOnError: true,
    );
  }

  void _traiterEvenement(SseEvent ev, String localId) {
    if (!mounted) return;
    final eventName = ev.event.toLowerCase();

    switch (eventName) {
      case 'meta':
        final json = ev.jsonData;
        if (json != null) {
          final convId =
              (json['conversationId'] ?? json['conversation_id'])?.toString();
          final msgId = (json['messageId'] ?? json['message_id'])?.toString();
          if (convId != null && convId.isNotEmpty) {
            state = state.copyWith(conversationId: convId);
          }
          if (msgId != null && msgId.isNotEmpty) {
            _majMessage(localId, (m) => m.copyWith(id: msgId));
          }
        }
        break;
      case 'delta':
        final json = ev.jsonData;
        final chunk = json != null
            ? (json['delta'] ??
                    json['texte'] ??
                    json['content'] ??
                    json['chunk'] ??
                    '')
                .toString()
            : ev.data;
        if (chunk.isNotEmpty) {
          _majMessage(
            localId,
            (m) => m.copyWith(contenu: '${m.contenu}$chunk'),
          );
        }
        break;
      case 'actions':
        final actions = _parserActions(ev.data);
        if (actions.isNotEmpty) {
          _majMessage(localId, (m) => m.copyWith(actions: actions));
        }
        break;
      case 'done':
        final json = ev.jsonData;
        final msgId = json != null
            ? (json['messageId'] ?? json['message_id'])?.toString()
            : null;
        _majMessage(
          localId,
          (m) => m.copyWith(
            id: (msgId != null && msgId.isNotEmpty) ? msgId : m.id,
            enStreaming: false,
          ),
        );
        state = state.copyWith(isStreaming: false);
        break;
      default:
        // Tolère un message sans event: explicite contenant du texte delta
        final json = ev.jsonData;
        if (json != null && json['delta'] != null) {
          _majMessage(
            localId,
            (m) => m.copyWith(contenu: '${m.contenu}${json['delta']}'),
          );
        }
        break;
    }
  }

  List<ChatbotAction> _parserActions(String raw) {
    if (raw.isEmpty) return const [];
    try {
      final decoded = jsonDecode(raw);
      final List<dynamic> list;
      if (decoded is List) {
        list = decoded;
      } else if (decoded is Map && decoded['actions'] is List) {
        list = decoded['actions'] as List<dynamic>;
      } else {
        return const [];
      }
      return list
          .whereType<Map>()
          .map((e) => ChatbotAction.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    } catch (_) {
      return const [];
    }
  }

  void _majMessage(
    String idOuLocal,
    ChatbotMessage Function(ChatbotMessage) transform,
  ) {
    final liste = List<ChatbotMessage>.from(state.messages);
    final idx = liste.lastIndexWhere(
      (m) => !m.estUtilisateur && (m.id == idOuLocal || m.enStreaming),
    );
    if (idx != -1) {
      liste[idx] = transform(liste[idx]);
      state = state.copyWith(messages: liste);
    }
  }

  void _finaliserMessage(String localId, {String? contenuSecours}) {
    _majMessage(
      localId,
      (m) => m.copyWith(
        contenu: m.contenu.isEmpty && contenuSecours != null
            ? contenuSecours
            : m.contenu,
        enStreaming: false,
      ),
    );
  }

  Future<void> donnerFeedback(String messageId, String feedback) async {
    final liste = List<ChatbotMessage>.from(state.messages);
    final idx = liste.indexWhere((m) => m.id == messageId);
    if (idx == -1) return;
    final precedent = liste[idx];
    liste[idx] = precedent.copyWith(feedback: feedback);
    state = state.copyWith(messages: liste);

    if (messageId.startsWith('local-')) return;
    try {
      await _repo.envoyerFeedback(messageId, feedback);
    } catch (_) {
      if (!mounted) return;
      final rollback = List<ChatbotMessage>.from(state.messages);
      final rIdx = rollback.indexWhere((m) => m.id == messageId);
      if (rIdx != -1) {
        rollback[rIdx] = precedent;
        state = state.copyWith(messages: rollback);
      }
    }
  }

  @override
  void dispose() {
    _streamSub?.cancel();
    _cancelToken?.cancel('AssistantNotifier disposed');
    super.dispose();
  }
}

final assistantProvider =
    StateNotifierProvider<AssistantNotifier, AssistantState>((ref) {
  return AssistantNotifier(ref.watch(assistantRepositoryProvider));
});
