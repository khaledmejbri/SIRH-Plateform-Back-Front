import 'package:flutter_test/flutter_test.dart';

import 'package:rh_mobile_app/features/pointage/data/presence_errors.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_models.dart';

void main() {
  group('formatDistancePointage', () {
    test('formate en metres avec virgule sous 1 km', () {
      expect(formatDistancePointage(0), '0,0 m');
      expect(formatDistancePointage(10), '10,0 m');
      expect(formatDistancePointage(49.6), '49,6 m');
    });

    test('formate en kilometres a partir de 1000 m', () {
      expect(formatDistancePointage(1000), '1,0 km');
      expect(formatDistancePointage(2500), '2,5 km');
    });

    test('renvoie un tiret si valeur invalide', () {
      expect(formatDistancePointage(-5), '—');
      expect(formatDistancePointage(double.nan), '—');
      expect(formatDistancePointage(double.infinity), '—');
    });
  });

  group('messageMotifPointage', () {
    test('priorise le message precis du serveur pour hors perimetre proche et trop loin', () {
      const proche =
          'Vous êtes hors du périmètre de pointage (10,0 m pour une zone de 5 m). Rapprochez-vous du point de pointage et réessayez.';
      const tropLoin =
          'Vous êtes trop loin du point de pointage (2,5 km pour une zone de 5 m).';

      expect(
        messageMotifPointage(PointageStatut.rejeteHorsZone, motifServeur: proche),
        proche,
      );
      expect(
        messageMotifPointage(PointageStatut.rejeteHorsZone, motifServeur: tropLoin),
        tropLoin,
      );
    });
  });
}
