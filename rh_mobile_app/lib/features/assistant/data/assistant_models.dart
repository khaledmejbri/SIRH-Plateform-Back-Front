/// Suggestion rapide du chatbot (`GET /api/rh/v1/chatbot/suggestions?canal=MOBILE`).
class ChatbotSuggestion {
  const ChatbotSuggestion({
    required this.id,
    required this.libelle,
    required this.question,
    this.categorie,
  });

  final String id;
  final String libelle;
  final String question;
  final String? categorie;

  factory ChatbotSuggestion.fromJson(Map<String, dynamic> j) {
    final libelle = _str(j, ['libelle', 'titre', 'label', 'title']) ??
        _str(j, ['question', 'prompt']) ??
        '';
    final question = _str(j, ['question', 'prompt', 'texte']) ?? libelle;
    return ChatbotSuggestion(
      id: _str(j, ['id']) ?? libelle,
      libelle: libelle,
      question: question,
      categorie: _str(j, ['categorie', 'category']),
    );
  }
}

/// Action guidée / deep-link renvoyée par le chatbot.
class ChatbotAction {
  const ChatbotAction({
    required this.libelle,
    required this.route,
    this.type,
  });

  final String libelle;
  final String route;
  final String? type;

  factory ChatbotAction.fromJson(Map<String, dynamic> j) {
    return ChatbotAction(
      libelle: _str(j, ['libelle', 'label', 'titre', 'title']) ?? 'Ouvrir',
      route: _str(j, ['route', 'chemin', 'url', 'path']) ?? '/home',
      type: _str(j, ['type']),
    );
  }
}

/// Message d'une conversation chatbot.
class ChatbotMessage {
  const ChatbotMessage({
    required this.id,
    required this.estUtilisateur,
    required this.contenu,
    this.actions = const [],
    this.feedback,
    this.enStreaming = false,
    required this.creeLe,
  });

  final String id;
  final bool estUtilisateur;
  final String contenu;
  final List<ChatbotAction> actions;

  /// `UTILE` | `INUTILE` | `null`.
  final String? feedback;
  final bool enStreaming;
  final DateTime creeLe;

  ChatbotMessage copyWith({
    String? id,
    String? contenu,
    List<ChatbotAction>? actions,
    String? feedback,
    bool? enStreaming,
  }) {
    return ChatbotMessage(
      id: id ?? this.id,
      estUtilisateur: estUtilisateur,
      contenu: contenu ?? this.contenu,
      actions: actions ?? this.actions,
      feedback: feedback ?? this.feedback,
      enStreaming: enStreaming ?? this.enStreaming,
      creeLe: creeLe,
    );
  }

  factory ChatbotMessage.fromJson(Map<String, dynamic> j) {
    final role = (_str(j, ['role', 'emetteur', 'sender']) ?? '').toUpperCase();
    final estUser = role == 'UTILISATEUR' || role == 'USER';

    final rawActions = j['actions'];
    final actions = rawActions is List
        ? rawActions
            .whereType<Map>()
            .map((a) => ChatbotAction.fromJson(Map<String, dynamic>.from(a)))
            .toList()
        : const <ChatbotAction>[];

    final dateBrute = _str(j, ['creeLe', 'cree_le', 'createdAt', 'created_at']);
    final parsedDate = dateBrute != null ? DateTime.tryParse(dateBrute) : null;

    return ChatbotMessage(
      id: _str(j, ['id', 'messageId', 'message_id']) ?? '',
      estUtilisateur: estUser,
      contenu: _str(j, ['contenu', 'content', 'texte']) ?? '',
      actions: actions,
      feedback: _str(j, ['feedback'])?.toUpperCase(),
      creeLe: parsedDate != null
          ? (parsedDate.isUtc ? parsedDate.toLocal() : parsedDate)
          : DateTime.now(),
    );
  }
}

String? _str(Map<String, dynamic> j, List<String> keys) {
  for (final k in keys) {
    final v = j[k];
    if (v != null) {
      final s = v.toString().trim();
      if (s.isNotEmpty) return s;
    }
  }
  return null;
}
