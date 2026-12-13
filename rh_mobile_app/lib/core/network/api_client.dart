import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../auth/auth_tokens.dart';
import '../auth/session_signal.dart';
import '../constants/api_constants.dart';
import '../storage/secure_token_storage.dart';

/// Identifiant collaborateur RH (renseigné après /collaborateurs/moi).
class CollaborateurSession {
  CollaborateurSession._();
  static String? id;
}

/// Intercepteur HTTP : injecte le JWT, rafraîchit de manière synchronisée sur 401
/// (hors `/api/auth/*`), réessaie une seule fois, et expire la session en cas d'échec.
class AuthInterceptor extends Interceptor {
  AuthInterceptor({
    required Dio dio,
    required SecureTokenStorage tokenStorage,
    Dio? refreshDio,
    VoidCallback? onSessionExpired,
  })  : _dio = dio,
        _tokenStorage = tokenStorage,
        _refreshDio = refreshDio ??
            Dio(
              BaseOptions(
                baseUrl: ApiConstants.baseUrl,
                connectTimeout: const Duration(seconds: 20),
                receiveTimeout: const Duration(seconds: 30),
                headers: {'Accept': 'application/json'},
              ),
            ),
        _onSessionExpired = onSessionExpired;

  static const _retryExtraKey = '_auth_retried';

  final Dio _dio;
  final SecureTokenStorage _tokenStorage;
  final Dio _refreshDio;
  final VoidCallback? _onSessionExpired;

  Completer<bool>? _refreshCompleter;

  static bool isAuthEndpoint(String path) =>
      path.startsWith('/api/auth/') || path.contains('/api/auth/');

  @override
  Future<void> onRequest(
    RequestOptions options,
    RequestInterceptorHandler handler,
  ) async {
    options.baseUrl = ApiConstants.baseUrl;
    final token = await _tokenStorage.readAccessToken();
    if (token != null && token.isNotEmpty) {
      options.headers['Authorization'] = 'Bearer $token';
    }
    final collabId = CollaborateurSession.id;
    if (collabId != null && collabId.isNotEmpty) {
      options.headers['X-Collaborateur-Id'] = collabId;
    }
    return handler.next(options);
  }

  @override
  Future<void> onError(
    DioException err,
    ErrorInterceptorHandler handler,
  ) async {
    final status = err.response?.statusCode;
    final options = err.requestOptions;

    if (status != 401 ||
        isAuthEndpoint(options.path) ||
        options.extra[_retryExtraKey] == true) {
      return handler.next(err);
    }

    final refreshed = await _refreshSynchronized();
    if (!refreshed) {
      await _expireSession();
      return handler.next(err);
    }

    final newToken = await _tokenStorage.readAccessToken();
    if (newToken == null || newToken.isEmpty) {
      await _expireSession();
      return handler.next(err);
    }

    options.headers['Authorization'] = 'Bearer $newToken';
    options.extra = Map<String, dynamic>.from(options.extra)
      ..[_retryExtraKey] = true;

    try {
      final response = await _dio.fetch<dynamic>(options);
      return handler.resolve(response);
    } on DioException catch (retryErr) {
      if (retryErr.response?.statusCode == 401) {
        await _expireSession();
      }
      return handler.next(retryErr);
    } catch (_) {
      return handler.next(err);
    }
  }

  Future<bool> _refreshSynchronized() async {
    final existing = _refreshCompleter;
    if (existing != null) {
      return existing.future;
    }

    final completer = Completer<bool>();
    _refreshCompleter = completer;

    try {
      final refreshToken = await _tokenStorage.readRefreshToken();
      if (refreshToken == null || refreshToken.isEmpty) {
        completer.complete(false);
        return false;
      }

      if (_refreshDio.options.baseUrl.isEmpty ||
          _refreshDio.options.baseUrl != ApiConstants.baseUrl) {
        _refreshDio.options.baseUrl = ApiConstants.baseUrl;
      }

      final response = await _refreshDio.post<dynamic>(
        '/api/auth/refresh',
        data: {'refresh_token': refreshToken},
      );

      final tokens = AuthTokens.tryParse(response.data);
      if (tokens == null) {
        completer.complete(false);
        return false;
      }

      await _tokenStorage.saveTokens(
        accessToken: tokens.accessToken,
        refreshToken: tokens.refreshToken,
      );
      completer.complete(true);
      return true;
    } catch (_) {
      completer.complete(false);
      return false;
    } finally {
      _refreshCompleter = null;
    }
  }

  Future<void> _expireSession() async {
    await _tokenStorage.clear();
    CollaborateurSession.id = null;
    _onSessionExpired?.call();
  }
}

final dioProvider = Provider<Dio>((ref) {
  final tokenStorage = ref.watch(secureTokenStorageProvider);
  final sessionSignal = ref.watch(sessionExpiredSignalProvider);

  final baseOptions = BaseOptions(
    baseUrl: ApiConstants.baseUrl,
    connectTimeout: const Duration(seconds: 20),
    receiveTimeout: const Duration(seconds: 30),
    headers: {'Accept': 'application/json'},
  );

  final dio = Dio(baseOptions);
  final refreshDio = Dio(baseOptions);

  dio.interceptors.add(
    AuthInterceptor(
      dio: dio,
      tokenStorage: tokenStorage,
      refreshDio: refreshDio,
      onSessionExpired: sessionSignal.notify,
    ),
  );

  return dio;
});

final secureTokenStorageProvider = Provider<SecureTokenStorage>((ref) {
  return SecureTokenStorage();
});
