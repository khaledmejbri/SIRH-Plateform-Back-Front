import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/auth/auth_tokens.dart';
import '../../../core/constants/api_constants.dart';
import '../../../core/network/api_client.dart';
import '../../../core/storage/secure_token_storage.dart';

final authRepositoryProvider = Provider<AuthRepository>((ref) {
  return AuthRepository(ref.watch(dioProvider), ref.watch(secureTokenStorageProvider));
});

class AuthRepository {
  AuthRepository(this._dio, this._storage);

  final Dio _dio;
  final SecureTokenStorage _storage;

  Future<void> signIn({required String email, required String password}) async {
    await ApiConstants.init();
    try {
      final response = await _dio.post<Map<String, dynamic>>(
        '/api/auth/signin',
        data: {
          'nom_utilisateur': email.trim(),
          'mot_de_passe': password,
        },
      );
      final tokens = AuthTokens.tryParse(response.data);
      if (tokens == null) {
        throw const AuthException('Réponse serveur sans jeton d’accès.');
      }
      await _storage.saveTokens(
        accessToken: tokens.accessToken,
        refreshToken: tokens.refreshToken,
      );
    } on DioException catch (e) {
      throw AuthException(_messageFromDio(e));
    }
  }

  Future<void> signInDemo() async {
    await _storage.saveAccessToken('demo_token_${DateTime.now().millisecondsSinceEpoch}');
  }

  Future<void> signOut() async {
    try {
      final accessToken = await _storage.readAccessToken();
      final refreshToken = await _storage.readRefreshToken();
      final isDemo = accessToken != null && accessToken.startsWith('demo_token_');
      final hasSession = (accessToken != null && accessToken.isNotEmpty) ||
          (refreshToken != null && refreshToken.isNotEmpty);
      if (hasSession && !isDemo) {
        try {
          await _dio.post<dynamic>(
            '/api/auth/logout',
            data: (refreshToken != null && refreshToken.isNotEmpty)
                ? {'refresh_token': refreshToken}
                : <String, dynamic>{},
          );
        } catch (_) {
          // Meilleur effort : le nettoyage local reste garanti.
        }
      }
    } finally {
      await _storage.clear();
      CollaborateurSession.id = null;
    }
  }

  Future<bool> hasSession() async {
    final t = await _storage.readAccessToken();
    return t != null && t.isNotEmpty;
  }

  String _messageFromDio(DioException e) {
    final data = e.response?.data;
    if (data is Map && data['erreur'] is String) return data['erreur'] as String;
    if (data is Map && data['message'] is String) return data['message'] as String;
    if (e.type == DioExceptionType.connectionTimeout ||
        e.type == DioExceptionType.connectionError ||
        e.type == DioExceptionType.receiveTimeout) {
      return 'Impossible de joindre ${ApiConstants.baseUrl}. '
          'Sur un téléphone réel, relancez :\n'
          'flutter run --dart-define=API_BASE_URL=http://<IP-PC>:8080';
    }
    return e.message ?? 'Erreur réseau';
  }
}

class AuthException implements Exception {
  const AuthException(this.message);
  final String message;

  @override
  String toString() => message;
}
