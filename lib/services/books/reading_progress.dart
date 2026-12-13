import 'dart:async';

import '../../media/book.dart';
import '../../media/media_item.dart';
import '../../utils/watch_state_notifier.dart';

/// Coalesce rapid page turns and serialize requests. An untouched book
/// never writes user data, including when restoring a saved position.
class ReadingProgress {
  ReadingProgress(this.client, this.item, this.cacheServerId, this.format, this.length, this.onError);

  final BookClient client;
  final MediaItem item;
  final String cacheServerId;
  final BookFormat format;
  final int length;
  final void Function() onError;
  Timer? _timer;
  int? _pending;
  Future<void>? _saving;

  int get initialPage => format.pageForOffset(item.viewOffsetMs ?? 0, length);

  void movedTo(int index) {
    _pending = format.offsetForPage(index, length);
    _timer?.cancel();
    _timer = Timer(const Duration(milliseconds: 750), flush);
  }

  Future<void> flush() {
    _timer?.cancel();
    return _saving ??= _save().whenComplete(() => _saving = null);
  }

  Future<void> _save() async {
    while (_pending != null) {
      final offset = _pending!;
      _pending = null;
      try {
        await client.saveBookPosition(item.id, offset);
        WatchStateNotifier().notifyProgress(
          item: item,
          cacheServerId: cacheServerId,
          viewOffset: offset,
          duration: format == BookFormat.epub ? 1000 : length,
          watchedThreshold: 1,
          serverAcknowledged: true,
        );
      } catch (_) {
        if (_pending == null) {
          _pending = offset;
          onError();
          return;
        }
      }
    }
  }
}
