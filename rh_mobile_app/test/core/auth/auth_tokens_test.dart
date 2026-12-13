import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:rh_mobile_app/core/auth/auth_tokens.dart';
import 'package:rh_mobile_app/core/network/api_client.dart';
import 'package:rh_mobile_app/core/storage/secure_token_storage.dart';

class _MemoryTokenStorage implements SecureTokenStorage {
  String? _access;
  String? _refresh;
  bool cleared = false;

  @override
  Future<void> saveAccessToken(String token) async => _access = token;

  @override
  Future<String?> readAccessToken() async => _access;

  @override
  Future<void> saveRefreshToken(String token) async => _refresh = token;

  @override
  Future<String?> readRefreshToken() async => _refresh;

  @override
  Future<void> saveTokens({
    required String accessToken,
    String? refreshToken,
  }) async {
    _access = accessToken;
    if (refreshToken != null && refreshToken.isNotEmpty) {
      _refresh = refreshToken;
    }
  }

  @override
  Future<void> clear() async {
    _access = null;
    _refresh = null;
    cleared = true;
  }
}

typedef _AdapterHandler = Future<ResponseBody> Function(RequestOptions options);

class _FakeAdapter implements HttpClientAdapter {
  _FakeAdapter(this._handler);

  final _AdapterHandler _handler;

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) =>
      _handler(options);

  @override
  void close({bool force = false}) {}
}

ResponseBody _jsonResponse(int statusCode, Map<String, dynamic> body) {
  return ResponseBody.fromString(
    jsonEncode(body),
    statusCode,
    headers: {
      Headers.contentTypeHeader: [Headers.jsonContentType],
    },
  );
}

void main() {
  group('AuthTokens.tryParse', () {
    test('lit jeton_acces et jeton_rafraichissement', () {
      final tokens = AuthTokens.tryParse({
        'jeton_acces': 'acc-1',
        'jeton_rafraichissement': 'ref-1',
      });
      expect(tokens, isNotNull);
      expect(tokens!.accessToken, 'acc-1');
      expect(tokens.refreshToken, 'ref-1');
    });

    test('lit access_token et refresh_token', () {
      final tokens = AuthTokens.tryParse({
        'access_token': 'acc-2',
        'refresh_token': 'ref-2',
      });
      expect(tokens, isNotNull);
      expect(tokens!.accessToken, 'acc-2');
      expect(tokens.refreshToken, 'ref-2');
    });

    test('retourne null si le jeton d’accès est absent ou vide', () {
      expect(AuthTokens.tryParse(null), isNull);
      expect(AuthTokens.tryParse({'jeton_acces': '  '}), isNull);
      expect(AuthTokens.tryParse({'refresh_token': 'ref-only'}), isNull);
    });
  });

  group('AuthInterceptor', () {
    test('isAuthEndpoint exclut /api/auth/*', () {
      expect(AuthInterceptor.isAuthEndpoint('/api/auth/signin'), isTrue);
      expect(AuthInterceptor.isAuthEndpoint('/api/auth/refresh'), isTrue);
      expect(AuthInterceptor.isAuthEndpoint('/api/auth/logout'), isTrue);
      expect(AuthInterceptor.isAuthEndpoint('/api/rh/v1/presence/regimes-travail'), isFalse);
    });

    test('synchronise un seul refresh sur 401 concurrents et réessaie les requêtes', () async {
      final storage = _MemoryTokenStorage();
      await storage.saveTokens(accessToken: 'expired-jwt', refreshToken: 'refresh-1');

      var refreshCalls = 0;
      var expiredCount = 0;

      final dio = Dio(BaseOptions(baseUrl: 'http://localhost:8080'));
      final refreshDio = Dio(BaseOptions(baseUrl: 'http://localhost:8080'));

      dio.httpClientAdapter = _FakeAdapter((options) async {
        final auth = options.headers['Authorization'];
        if (auth == 'Bearer fresh-jwt') {
          return _jsonResponse(200, {'ok': true});
        }
        return _jsonResponse(401, {'erreur': 'JWT expiré'});
      });

      refreshDio.httpClientAdapter = _FakeAdapter((options) async {
        refreshCalls++;
        expect(options.path, '/api/auth/refresh');
        await Future<void>.delayed(const Duration(milliseconds: 20));
        return _jsonResponse(200, {
          'jeton_acces': 'fresh-jwt',
          'refresh_token': 'refresh-2',
        });
      });

      dio.interceptors.add(
        AuthInterceptor(
          dio: dio,
          tokenStorage: storage,
          refreshDio: refreshDio,
          onSessionExpired: () => expiredCount++,
        ),
      );

      final results = await Future.wait([
        dio.get<Map<String, dynamic>>('/api/rh/v1/a'),
        dio.get<Map<String, dynamic>>('/api/rh/v1/b'),
      ]);

      expect(refreshCalls, 1);
      expect(expiredCount, 0);
      expect(results[0].statusCode, 200);
      expect(results[1].statusCode, 200);
      expect(await storage.readAccessToken(), 'fresh-jwt');
      expect(await storage.readRefreshToken(), 'refresh-2');
    });

    test('vide les jetons et déclenche l’expiration si le refresh échoue', () async {
      final storage = _MemoryTokenStorage();
      await storage.saveTokens(accessToken: 'expired-jwt', refreshToken: 'bad-refresh');

      var expiredCount = 0;
      final dio = Dio(BaseOptions(baseUrl: 'http://localhost:8080'));
      final refreshDio = Dio(BaseOptions(baseUrl: 'http://localhost:8080'));

      dio.httpClientAdapter = _FakeAdapter((_) async {
        return _jsonResponse(401, {'erreur': 'JWT expiré'});
      });
      refreshDio.httpClientAdapter = _FakeAdapter((_) async {
        return _jsonResponse(401, {'erreur': 'Refresh invalide'});
      });

      dio.interceptors.add(
        AuthInterceptor(
          dio: dio,
          tokenStorage: storage,
          refreshDio: refreshDio,
          onSessionExpired: () => expiredCount++,
        ),
      );

      await expectLater(
        dio.get<dynamic>('/api/rh/v1/test'),
        throwsA(isA<DioException>()),
      );

      expect(storage.cleared, isTrue);
      expect(await storage.readAccessToken(), isNull);
      expect(await storage.readRefreshToken(), isNull);
      expect(expiredCount, 1);
    });
  });
}
