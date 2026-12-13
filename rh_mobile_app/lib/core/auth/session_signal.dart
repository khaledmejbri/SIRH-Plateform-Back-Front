import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

/// Signal diffusé lorsqu'un rafraîchissement de jeton échoue et que la session expire.
class SessionExpiredSignal {
  final StreamController<void> _controller = StreamController<void>.broadcast();

  Stream<void> get stream => _controller.stream;

  void notify() {
    if (!_controller.isClosed) {
      _controller.add(null);
    }
  }

  void dispose() {
    _controller.close();
  }
}

final sessionExpiredSignalProvider = Provider<SessionExpiredSignal>((ref) {
  final signal = SessionExpiredSignal();
  ref.onDispose(signal.dispose);
  return signal;
});
