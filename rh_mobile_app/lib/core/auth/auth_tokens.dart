/// Paire de jetons retournée par `/api/auth/signin` et `/api/auth/refresh`.
class AuthTokens {
  const AuthTokens({
    required this.accessToken,
    this.refreshToken,
  });

  final String accessToken;
  final String? refreshToken;

  static String? _lireTexte(Map<String, dynamic> data, List<String> cles) {
    for (final cle in cles) {
      final brut = data[cle];
      if (brut is String) {
        final t = brut.trim();
        if (t.isNotEmpty) return t;
      }
    }
    return null;
  }

  /// Extrait `jeton_acces` (ou `access_token`/`accessToken`) et
  /// `jeton_rafraichissement` (ou `refresh_token`/`refreshToken`).
  /// Retourne `null` si aucun jeton d'accès valide n'est présent.
  static AuthTokens? tryParse(Object? data) {
    if (data is! Map) return null;
    final map = Map<String, dynamic>.from(data);
    final access = _lireTexte(map, const ['jeton_acces', 'access_token', 'accessToken']);
    if (access == null) return null;
    final refresh = _lireTexte(
      map,
      const ['jeton_rafraichissement', 'refresh_token', 'refreshToken'],
    );
    return AuthTokens(accessToken: access, refreshToken: refresh);
  }
}
