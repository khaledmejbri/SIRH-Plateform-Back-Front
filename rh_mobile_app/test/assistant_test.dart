import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:rh_mobile_app/core/network/sse_client.dart';
import 'package:rh_mobile_app/features/assistant/data/assistant_models.dart';
import 'package:rh_mobile_app/features/assistant/data/assistant_repository.dart';
import 'package:rh_mobile_app/features/assistant/presentation/assistant_screen.dart';
import 'package:rh_mobile_app/features/assistant/providers/assistant_provider.dart';

class _FakeAssistantRepository extends AssistantRepository {
  _FakeAssistantRepository({this.suggestions = const []}) : super(Dio());

  final List<ChatbotSuggestion> suggestions;
  String? lastFeedback;

  @override
  Future<List<ChatbotSuggestion>> listerSuggestions() async => suggestions;

  @override
  Stream<SseEvent> envoyerMessageStream({
    String? conversationId,
    required String message,
    String? idempotencyKey,
    CancelToken? cancelToken,
  }) async* {
    yield const SseEvent(
      event: 'meta',
      data: '{"conversationId":"conv-1","messageId":"msg-1"}',
    );
    yield const SseEvent(
      event: 'delta',
      data: '{"texte":"Il vous reste "}',
    );
    yield const SseEvent(
      event: 'delta',
      data: '{"texte":"12 jours de congés."}',
    );
    yield const SseEvent(
      event: 'actions',
      data: '[{"libelle":"Voir mon solde","route":"/conges/solde"}]',
    );
    yield const SseEvent(
      event: 'done',
      data: '{"messageId":"msg-1"}',
    );
  }

  @override
  Future<void> envoyerFeedback(String messageId, String feedback) async {
    lastFeedback = '$messageId:$feedback';
  }
}

void main() {
  group('Modèles Chatbot', () {
    test('parse suggestion, action et message', () {
      final s = ChatbotSuggestion.fromJson({
        'id': 's1',
        'libelle': 'Mon solde de congés',
        'question': 'Quel est mon solde de congés ?',
      });
      expect(s.libelle, 'Mon solde de congés');

      final a = ChatbotAction.fromJson({
        'libelle': 'Poser un congé',
        'route': '/demandes-admin/conge/nouveau',
      });
      expect(a.route, '/demandes-admin/conge/nouveau');

      final m = ChatbotMessage.fromJson({
        'id': 'm1',
        'role': 'ASSISTANT',
        'contenu': 'Voici votre solde.',
        'actions': [
          {'libelle': 'Mon solde', 'route': '/conges/solde'},
        ],
      });
      expect(m.estUtilisateur, isFalse);
      expect(m.actions, hasLength(1));
    });
  });

  group('SseParser (chatbot)', () {
    test('parse meta, delta, actions et done', () {
      final parser = SseParser();
      final events = parser.addChunk(
        'event: meta\ndata: {"conversationId":"c1"}\n\n'
        'event: delta\ndata: {"delta":"Bonjour"}\n\n'
        'event: actions\ndata: [{"libelle":"Pointage","route":"/pointage"}]\n\n'
        'event: done\ndata: {}\n\n',
      );
      expect(events.map((e) => e.event).toList(), [
        'meta',
        'delta',
        'actions',
        'done',
      ]);
    });
  });

  group('AssistantScreen widget & navigation guidée', () {
    testWidgets('affiche suggestions, streame la réponse et navigue sur action',
        (tester) async {
      final repo = _FakeAssistantRepository(
        suggestions: const [
          ChatbotSuggestion(
            id: 's1',
            libelle: 'Mon solde de congés',
            question: 'Quel est mon solde ?',
          ),
        ],
      );

      final router = GoRouter(
        initialLocation: '/assistant',
        routes: [
          GoRoute(
            path: '/assistant',
            builder: (_, __) => const AssistantScreen(),
          ),
          GoRoute(
            path: '/conges/solde',
            builder: (_, __) => const Scaffold(
              body: Center(child: Text('Écran Solde')),
            ),
          ),
        ],
      );

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            assistantRepositoryProvider.overrideWithValue(repo),
            assistantProvider.overrideWith(
              (ref) => AssistantNotifier(repo, autoInit: false)
                ..chargerSuggestions(),
            ),
          ],
          child: MaterialApp.router(routerConfig: router),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('Mon solde de congés'), findsOneWidget);

      // Envoie via la suggestion rapide
      await tester.tap(find.text('Mon solde de congés'));
      await tester.pumpAndSettle();

      expect(find.text('Il vous reste 12 jours de congés.'), findsOneWidget);
      expect(find.text('Voir mon solde'), findsOneWidget);

      // Test feedback Utile
      await tester.tap(find.byIcon(Icons.thumb_up_outlined));
      await tester.pumpAndSettle();
      expect(repo.lastFeedback, 'msg-1:UTILE');

      // Test navigation guidée GoRouter
      await tester.tap(find.text('Voir mon solde'));
      await tester.pumpAndSettle();
      expect(find.text('Écran Solde'), findsOneWidget);
    });
  });
}
