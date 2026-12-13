import 'package:flutter_secure_storage/flutter_secure_storage.dart';

class SecureTokenStorage {
  SecureTokenStorage({FlutterSecureStorage? storage})
      : _storage = storage ??
            const FlutterSecureStorage(
              aOptions: AndroidOptions(
                encryptedSharedPreferences: true,
                resetOnError: true,
              ),
            );

  static const _keyAccess = 'access_token';
  static const _keyRefresh = 'refresh_token';

  final FlutterSecureStorage _storage;

  Future<void> saveAccessToken(String token) =>
      _storage.write(key: _keyAccess, value: token);

  Future<String?> readAccessToken() => _storage.read(key: _keyAccess);

  Future<void> saveRefreshToken(String token) =>
      _storage.write(key: _keyRefresh, value: token);

  Future<String?> readRefreshToken() => _storage.read(key: _keyRefresh);

  Future<void> saveTokens({
    required String accessToken,
    String? refreshToken,
  }) async {
    await saveAccessToken(accessToken);
    if (refreshToken != null && refreshToken.isNotEmpty) {
      await saveRefreshToken(refreshToken);
    }
  }

  Future<void> clear() => Future.wait([
        _storage.delete(key: _keyAccess),
        _storage.delete(key: _keyRefresh),
      ]);
}
