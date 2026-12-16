import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:rh_mobile_app/core/network/sse_client.dart';
import 'package:rh_mobile_app/core/notifications/notification_model.dart';
import 'package:rh_mobile_app/core/notifications/notification_navigation.dart';
import 'package:rh_mobile_app/features/feed/data/feed_repository.dart';
import 'package:rh_mobile_app/features/feed/data/note_models.dart';
import 'package:rh_mobile_app/features/feed/presentation/feed_screen.dart';
import 'package:rh_mobile_app/features/feed/providers/feed_provider.dart';

class _FakeFeedRepository extends FeedRepository {
  _FakeFeedRepository({
    this.notesToReturn = const [],
    this.failLike = false,
  }) : super(Dio());

  final List<NoteService> notesToReturn;
  final bool failLike;
  int likeCalls = 0;
  int unlikeCalls = 0;
  int lectureCalls = 0;

  @override
  Future<List<NoteService>> listerNotes({
    String? categorie,
    String? recherche,
    int page = 0,
    int size = 20,
  }) async {
    return notesToReturn.where((n) {
      if (categorie != null && n.categorie.code != categorie) return false;
      if (recherche != null &&
          recherche.isNotEmpty &&
          !n.titre.toLowerCase().contains(recherche.toLowerCase()) &&
          !n.contenu.toLowerCase().contains(recherche.toLowerCase())) {
        return false;
      }
      return true;
    }).toList();
  }

  @override
  Future<NoteService?> aimerNote(String noteId) async {
    likeCalls++;
    if (failLike) {
      throw DioException(requestOptions: RequestOptions(path: '/notes'));
    }
    return null;
  }

  @override
  Future<NoteService?> retirerLikeNote(String noteId) async {
    unlikeCalls++;
    if (failLike) {
      throw DioException(requestOptions: RequestOptions(path: '/notes'));
    }
    return null;
  }

  @override
  Future<NoteService?> accuserLecture(String noteId) async {
    lectureCalls++;
    return null;
  }

  @override
  Stream<SseEvent> ecouterFluxNotes({CancelToken? cancelToken}) {
    return const Stream<SseEvent>.empty();
  }
}

void main() {
  group('NoteService & NoteCommentaire', () {
    test('parse camelCase et snake_case correctement', () {
      final n1 = NoteService.fromJson({
        'id': 'n-1',
        'numero': 'NDS-202612-0001',
        'titre': 'Fermeture annuelle',
        'contenu': 'Les bureaux seront fermés le 1er janvier.',
        'categorie': 'RH',
        'epinglee': true,
        'accuseLectureRequis': true,
        'auteurNom': 'Nadia Ben Ali',
        'auteurRole': 'Directrice RH',
        'nbLikes': 4,
        'nbCommentaires': 2,
        'aimeParMoi': true,
        'luParMoi': false,
        'publieeLe': DateTime.now().toIso8601String(),
      });

      expect(n1.id, 'n-1');
      expect(n1.categorie, CategorieNote.rh);
      expect(n1.epinglee, isTrue);
      expect(n1.accuseLectureRequis, isTrue);
      expect(n1.initialeAuteur, 'N');
      expect(n1.nbLikes, 4);
      expect(n1.aimeParMoi, isTrue);

      final c1 = NoteCommentaire.fromJson({
        'id': 'c-1',
        'note_id': 'n-1',
        'auteur_nom': 'Karim',
        'auteur_role': 'COLLABORATEUR',
        'contenu': 'Merci pour l’info !',
        'supprimable_par_moi': true,
        'cree_le': DateTime.now().toIso8601String(),
      });
      expect(c1.id, 'c-1');
      expect(c1.noteId, 'n-1');
      expect(c1.supprimableParMoi, isTrue);
    });
  });

  group('SseParser (flux notes)', () {
    test('gère les paquets fragmentés et ignore : ping', () {
      final parser = SseParser();
      final e1 = parser.addChunk(': ping\n\nevent: NOTE_LIKE_MAJ\n');
      expect(e1, isEmpty);

      final e2 = parser.addChunk('data: {"noteId":"n-1","nbLikes":7}\n\n');
      expect(e2, hasLength(1));
      expect(e2.first.event, 'NOTE_LIKE_MAJ');
      expect(e2.first.jsonData?['nbLikes'], 7);
    });
  });

  group('FeedNotifier & enveloppe SSE donnees', () {
    test('toggleLike optimiste puis rollback en cas d’erreur', () async {
      final repo = _FakeFeedRepository(
        failLike: true,
        notesToReturn: [
          NoteService(
            id: 'n-1',
            titre: 'Titre',
            contenu: 'Contenu',
            categorie: CategorieNote.generale,
            auteurNom: 'RH',
            auteurRole: 'RH',
            nbLikes: 3,
            aimeParMoi: false,
            creeLe: DateTime.now(),
          ),
        ],
      );
      final notifier = FeedNotifier(repo, autoInit: false);
      await notifier.chargerNotes();

      await notifier.toggleLike('n-1');
      expect(repo.likeCalls, 1);
      // Rollback effectué suite à l'erreur
      expect(notifier.state.notes.first.aimeParMoi, isFalse);
      expect(notifier.state.notes.first.nbLikes, 3);
      expect(notifier.state.actionError, isNotNull);
    });

    test('déplie donnees sur NOTE_LIKE_MAJ SSE', () async {
      final controller = StreamController<SseEvent>();
      final repo = _StreamFeedRepository(
        controller.stream,
        notesToReturn: [
          NoteService(
            id: 'n-1',
            titre: 'Titre',
            contenu: 'Contenu',
            categorie: CategorieNote.generale,
            auteurNom: 'RH',
            auteurRole: 'RH',
            nbLikes: 1,
            creeLe: DateTime.now(),
          ),
        ],
      );
      final notifier = FeedNotifier(repo, autoInit: false);
      await notifier.chargerNotes();
      notifier.demarrerStreamSse();

      controller.add(const SseEvent(
        event: 'message',
        data: '{"type":"NOTE_LIKE_MAJ","donnees":{"noteId":"n-1","nbLikes":9}}',
      ));
      await Future<void>.delayed(Duration.zero);

      expect(notifier.state.notes.first.nbLikes, 9);
      notifier.dispose();
      await controller.close();
    });
  });

  group('FeedScreen widget', () {
    testWidgets('affiche les notes, le bouton J ai lu et la recherche',
        (tester) async {
      final repo = _FakeFeedRepository(
        notesToReturn: [
          NoteService(
            id: 'n-1',
            titre: 'Consignes sécurité',
            contenu: 'Port du badge obligatoire.',
            categorie: CategorieNote.securite,
            epinglee: true,
            accuseLectureRequis: true,
            auteurNom: 'Sami',
            auteurRole: 'ADMIN',
            nbLikes: 2,
            nbCommentaires: 1,
            creeLe: DateTime.now(),
          ),
        ],
      );

      await tester.pumpWidget(
        ProviderScope(
          overrides: [
            feedRepositoryProvider.overrideWithValue(repo),
            feedProvider.overrideWith(
              (ref) => FeedNotifier(repo, autoInit: false)..chargerNotes(),
            ),
          ],
          child: const MaterialApp(home: FeedScreen()),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('Actualités RH'), findsOneWidget);
      expect(find.text('Consignes sécurité'), findsOneWidget);
      expect(find.text('Épinglée'), findsOneWidget);
      expect(find.text("J'ai lu"), findsOneWidget);

      await tester.tap(find.text("J'ai lu"));
      await tester.pumpAndSettle();
      expect(repo.lectureCalls, 1);
      expect(find.text('Lu'), findsOneWidget);

      // Ouvre la recherche dans l'AppBar
      await tester.tap(find.byIcon(Icons.search_rounded));
      await tester.pumpAndSettle();
      expect(find.byType(TextField), findsOneWidget);
    });
  });

  group('Notifications notes de service', () {
    test('NOTE_SERVICE_PUBLIEE et NOTE_SERVICE_COMMENTAIRE ouvrent /feed', () {
      final nPub = AppNotification(
        id: '1',
        subject: 'Nouvelle note',
        content: 'Note publiée',
        receivedAt: DateTime.now(),
        evenement: 'NOTE_SERVICE_PUBLIEE',
      );
      final nCom = AppNotification(
        id: '2',
        subject: 'Nouveau commentaire',
        content: 'Un commentaire',
        receivedAt: DateTime.now(),
        evenement: 'NOTE_SERVICE_COMMENTAIRE',
      );
      expect(routePourNotification(nPub), '/feed');
      expect(routePourNotification(nCom), '/feed');
    });
  });
}

class _StreamFeedRepository extends _FakeFeedRepository {
  _StreamFeedRepository(this._stream, {super.notesToReturn});

  final Stream<SseEvent> _stream;

  @override
  Stream<SseEvent> ecouterFluxNotes({CancelToken? cancelToken}) => _stream;
}
