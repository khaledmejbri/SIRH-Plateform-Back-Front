import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:rh_mobile_app/features/pointage/data/fenetre_du_jour.dart';
import 'package:rh_mobile_app/features/pointage/data/politique_pointage_mobile.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_errors.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_models.dart';

void main() {
  group('PolitiquePointageMobile.fromJson', () {
    test('parse un payload complet snake_case', () {
      final p = PolitiquePointageMobile.fromJson({
        'pauses_activees': false,
        'mode_calcul_journee': 'POINTAGE_UNIQUE_PRESENCE',
        'sortie_requise': false,
        'types_autorises': ['ENTREE'],
        'pause_auto_deduite_minutes': 45,
      });

      expect(p.pausesActivees, isFalse);
      expect(p.modeCalculJournee, ModeCalculJournee.pointageUniquePresence);
      expect(p.sortieRequise, isFalse);
      expect(p.typesAutorises, ['ENTREE']);
      expect(p.pauseAutoDeduiteMinutes, 45);
      expect(p.estPointageUnique, isTrue);
      expect(p.afficherNotePauseAuto, isTrue);
    });

    test('utilise les valeurs standard par défaut si champs absents ou invalides', () {
      final p = PolitiquePointageMobile.fromJson({
        'pauses_activees': 'invalide',
        'mode_calcul_journee': '  ',
        'types_autorises': [],
        'pause_auto_deduite_minutes': -10,
      });

      expect(p.pausesActivees, isTrue);
      expect(p.modeCalculJournee, ModeCalculJournee.pairesStrictes);
      expect(p.sortieRequise, isTrue);
      expect(p.typesAutorises, PolitiquePointageMobile.typesStandard);
      expect(p.pauseAutoDeduiteMinutes, 0);
      expect(p.estPointageUnique, isFalse);
      expect(p.afficherNotePauseAuto, isFalse);
    });

    test('normalise la casse et ignore les types vides', () {
      final p = PolitiquePointageMobile.fromJson({
        'mode_calcul_journee': 'paires_strictes',
        'types_autorises': [' entree ', '', null, 'sortie'],
        'pause_auto_deduite_minutes': 30.0,
      });

      expect(p.modeCalculJournee, 'PAIRES_STRICTES');
      expect(p.typesAutorises, ['ENTREE', 'SORTIE']);
      expect(p.pauseAutoDeduiteMinutes, 30);
    });
  });

  group('FenetreDuJour.politiquePointage', () {
    test('repli sur PolitiquePointageMobile.standard quand politique_pointage absent', () {
      final f = FenetreDuJour.fromJson({
        'site_id': 's1',
        'avec_horaire': true,
      });

      expect(f.politiquePointage.pausesActivees, isTrue);
      expect(f.politiquePointage.modeCalculJournee, ModeCalculJournee.pairesStrictes);
      expect(f.politiquePointage.sortieRequise, isTrue);
      expect(f.politiquePointage.typesAutorises, PolitiquePointageMobile.typesStandard);
      expect(f.politiquePointage.pauseAutoDeduiteMinutes, 0);
    });

    test('parse politique_pointage quand présent', () {
      final f = FenetreDuJour.fromJson({
        'site_id': 's1',
        'avec_horaire': true,
        'politique_pointage': {
          'pauses_activees': false,
          'mode_calcul_journee': 'PAIRES_STRICTES',
          'sortie_requise': true,
          'types_autorises': ['ENTREE', 'SORTIE'],
          'pause_auto_deduite_minutes': 60,
        },
      });

      expect(f.politiquePointage.pausesActivees, isFalse);
      expect(f.politiquePointage.typesAutorises, ['ENTREE', 'SORTIE']);
      expect(f.politiquePointage.pauseAutoDeduiteMinutes, 60);
      expect(f.politiquePointage.afficherNotePauseAuto, isTrue);
    });
  });

  group('Filtrage des types et suggestions', () {
    test('politique standard : 4 types et suggestions D-P39', () {
      const p = PolitiquePointageMobile.standard;

      expect(p.typesAffiches, [
        TypePointage.entree,
        TypePointage.debutPause,
        TypePointage.finPause,
        TypePointage.sortie,
      ]);
      expect(p.suggestionSelonPolitique(null), TypePointage.entree);
      expect(p.suggestionSelonPolitique(TypePointage.entree), TypePointage.sortie);
      expect(p.suggestionSelonPolitique(TypePointage.debutPause), TypePointage.finPause);
      expect(p.suggestionSelonPolitique(TypePointage.finPause), TypePointage.sortie);
      expect(p.suggestionSelonPolitique(TypePointage.sortie), TypePointage.entree);
    });

    test('pauses désactivées : masque DEBUT_PAUSE et FIN_PAUSE, alterne ENTREE/SORTIE', () {
      const p = PolitiquePointageMobile(
        pausesActivees: false,
        typesAutorises: ['ENTREE', 'DEBUT_PAUSE', 'FIN_PAUSE', 'SORTIE'],
        pauseAutoDeduiteMinutes: 30,
      );

      expect(p.typeAutorise(TypePointage.entree), isTrue);
      expect(p.typeAutorise(TypePointage.sortie), isTrue);
      expect(p.typeAutorise(TypePointage.debutPause), isFalse);
      expect(p.typeAutorise(TypePointage.finPause), isFalse);
      expect(p.typesAffiches, [TypePointage.entree, TypePointage.sortie]);
      expect(p.afficherNotePauseAuto, isTrue);

      expect(p.suggestionSelonPolitique(null), TypePointage.entree);
      expect(p.suggestionSelonPolitique(TypePointage.entree), TypePointage.sortie);
      expect(p.suggestionSelonPolitique(TypePointage.debutPause), TypePointage.sortie);
      expect(p.suggestionSelonPolitique(TypePointage.finPause), TypePointage.sortie);
      expect(p.suggestionSelonPolitique(TypePointage.sortie), TypePointage.entree);
    });

    test('POINTAGE_UNIQUE_PRESENCE : uniquement ENTREE', () {
      const p = PolitiquePointageMobile(
        modeCalculJournee: ModeCalculJournee.pointageUniquePresence,
        sortieRequise: true,
        typesAutorises: ['ENTREE', 'SORTIE'],
      );

      expect(p.estPointageUnique, isTrue);
      expect(p.typesAffiches, [TypePointage.entree]);
      expect(p.typeAutorise(TypePointage.sortie), isFalse);
      expect(p.suggestionSelonPolitique(TypePointage.entree), TypePointage.entree);
      expect(p.suggestionSelonPolitique(null), TypePointage.entree);
    });

    test('sortieRequise=false : déclenche aussi le mode présence journalière', () {
      const p = PolitiquePointageMobile(
        modeCalculJournee: ModeCalculJournee.pairesStrictes,
        sortieRequise: false,
      );

      expect(p.estPointageUnique, isTrue);
      expect(p.typesAffiches, [TypePointage.entree]);
      expect(p.suggestionSelonPolitique(TypePointage.entree), TypePointage.entree);
    });

    test('afficherNotePauseAuto est faux si pauses activées ou durée nulle', () {
      const actives = PolitiquePointageMobile(
        pausesActivees: true,
        pauseAutoDeduiteMinutes: 45,
      );
      const nulle = PolitiquePointageMobile(
        pausesActivees: false,
        pauseAutoDeduiteMinutes: 0,
      );
      expect(actives.afficherNotePauseAuto, isFalse);
      expect(nulle.afficherNotePauseAuto, isFalse);
    });
  });

  group('PAUSE_DESACTIVEE', () {
    test('messageParCodeErreur fournit un message français clair', () {
      expect(
        messageParCodeErreur('PAUSE_DESACTIVEE'),
        'Le pointage des pauses n’est pas activé pour votre profil ou ce site.',
      );
    });

    test('messageErreurPresence utilise le libellé de repli si message serveur absent', () {
      final err = DioException(
        requestOptions: RequestOptions(path: '/api/rh/v1/mobile/presence/pointages'),
        response: Response(
          requestOptions: RequestOptions(path: '/api/rh/v1/mobile/presence/pointages'),
          statusCode: 422,
          data: {'code': 'PAUSE_DESACTIVEE'},
        ),
        type: DioExceptionType.badResponse,
      );

      expect(codeErreurPresence(err), 'PAUSE_DESACTIVEE');
      expect(
        messageErreurPresence(err),
        'Le pointage des pauses n’est pas activé pour votre profil ou ce site.',
      );
    });
  });
}
