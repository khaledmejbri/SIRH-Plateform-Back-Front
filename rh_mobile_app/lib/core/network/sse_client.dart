import 'dart:async';
import 'dart:convert';

import 'package:dio/dio.dart';

/// Événement Server-Sent Events (SSE) décodé depuis un flux HTTP.
class SseEvent {
  const SseEvent({
    this.id,
    required this.event,
    required this.data,
  });

  final String? id;
  final String event;
  final String data;

  /// Décode [data] en objet JSON si possible, sinon `null`.
  Map<String, dynamic>? get jsonData {
    if (data.isEmpty) return null;
    try {
      final decoded = jsonDecode(data);
      if (decoded is Map<String, dynamic>) return decoded;
      if (decoded is Map) return Map<String, dynamic>.from(decoded);
    } catch (_) {}
    return null;
  }

  @override
  String toString() => 'SseEvent(id: $id, event: $event, data: $data)';
}

/// Transformateur incrémental d'un flux d'octets UTF-8 en [SseEvent].
///
/// Gère les découpages arbitraires de paquets TCP, les fins de ligne `\n` ou
/// `\r\n`, les lignes de commentaire (`: ping`), ainsi que les champs multi-lignes
/// `data:`.
class SseParser {
  String _buffer = '';
  String? _currentId;
  String _currentEvent = 'message';
  final List<String> _dataLines = [];

  /// Consomme un morceau de texte UTF-8 et retourne les événements complets.
  List<SseEvent> addChunk(String chunk) {
    final events = <SseEvent>[];
    _buffer += chunk.replaceAll('\r\n', '\n').replaceAll('\r', '\n');

    int nlIndex;
    while ((nlIndex = _buffer.indexOf('\n')) != -1) {
      final line = _buffer.substring(0, nlIndex);
      _buffer = _buffer.substring(nlIndex + 1);
      final event = _processLine(line);
      if (event != null) {
        events.add(event);
      }
    }
    return events;
  }

  /// Vide le tampon résiduel en fin de flux.
  List<SseEvent> close() {
    final events = <SseEvent>[];
    if (_buffer.isNotEmpty) {
      final event = _processLine(_buffer);
      if (event != null) events.add(event);
      _buffer = '';
    }
    final trailing = _flushEvent();
    if (trailing != null) events.add(trailing);
    return events;
  }

  SseEvent? _processLine(String line) {
    if (line.isEmpty) {
      return _flushEvent();
    }
    if (line.startsWith(':')) {
      // Commentaire / heartbeat (: ping) ignoré.
      return null;
    }
    final colonIndex = line.indexOf(':');
    final String field;
    String value;
    if (colonIndex == -1) {
      field = line;
      value = '';
    } else {
      field = line.substring(0, colonIndex);
      value = line.substring(colonIndex + 1);
      if (value.startsWith(' ')) {
        value = value.substring(1);
      }
    }

    switch (field) {
      case 'event':
        _currentEvent = value.isEmpty ? 'message' : value;
        break;
      case 'data':
        _dataLines.add(value);
        break;
      case 'id':
        _currentId = value;
        break;
      default:
        break;
    }
    return null;
  }

  SseEvent? _flushEvent() {
    if (_dataLines.isEmpty && _currentId == null && _currentEvent == 'message') {
      return null;
    }
    final data = _dataLines.join('\n');
    final ev = SseEvent(
      id: _currentId,
      event: _currentEvent,
      data: data,
    );
    _currentId = null;
    _currentEvent = 'message';
    _dataLines.clear();
    return ev;
  }
}

/// Ouvre un flux SSE authentifié via [Dio] (`ResponseType.stream`).
///
/// L'en-tête `Authorization: Bearer` est injecté par l'intercepteur Dio
/// (aucun jeton dans l'URL).
Stream<SseEvent> ouvrirFluxSse({
  required Dio dio,
  required String path,
  String method = 'GET',
  Object? data,
  Map<String, dynamic>? queryParameters,
  Map<String, dynamic>? headers,
  CancelToken? cancelToken,
}) async* {
  final response = await dio.request<ResponseBody>(
    path,
    data: data,
    queryParameters: queryParameters,
    cancelToken: cancelToken,
    options: Options(
      method: method,
      responseType: ResponseType.stream,
      receiveTimeout: const Duration(minutes: 30),
      headers: {
        'Accept': 'text/event-stream',
        'Cache-Control': 'no-cache',
        if (headers != null) ...headers,
      },
    ),
  );

  final body = response.data;
  if (body == null) return;

  final parser = SseParser();
  await for (final chunk in utf8.decoder.bind(body.stream)) {
    for (final event in parser.addChunk(chunk)) {
      yield event;
    }
  }
  for (final event in parser.close()) {
    yield event;
  }
}
