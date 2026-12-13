import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart' show ScrollCacheExtent;
import 'package:flutter/services.dart';
import 'package:material_symbols_icons/symbols.dart';

import '../../exceptions/media_server_exceptions.dart';
import '../../focus/dpad_navigator.dart';
import '../../focus/focusable_button.dart';
import '../../focus/focusable_slider.dart';
import '../../focus/key_event_utils.dart';
import '../../i18n/strings.g.dart';
import '../../media/book.dart';
import '../../media/media_item.dart';
import '../../services/books/book_archive.dart';
import '../../services/books/book_document.dart';
import '../../services/books/reading_progress.dart';
import '../../services/settings_service.dart';
import '../../theme/mono_motion.dart';
import '../../utils/media_server_http_client.dart';
import '../../utils/snackbar_helper.dart';
import '../../widgets/app_icon.dart';
import '../../widgets/desktop_app_bar.dart';
import '../../widgets/overlay_sheet.dart';
import '../../widgets/optimized_media_image.dart';
import '../../media/media_server_client.dart';
import '../../services/device_performance.dart';
import '../../theme/mono_tokens.dart';
import 'book_page_sheet.dart';
import '../libraries/state_messages.dart';

class BookReaderScreen extends StatefulWidget {
  const BookReaderScreen({super.key, required this.item, required this.client, required this.cacheServerId});

  final MediaItem item;
  final BookClient client;
  final String cacheServerId;

  @override
  State<BookReaderScreen> createState() => _BookReaderScreenState();
}

class _BookReaderScreenState extends State<BookReaderScreen> with WidgetsBindingObserver {
  final _abort = AbortController();
  final _settings = SettingsService.instanceOrNull;
  final _pageFocus = FocusNode(debugLabel: 'Book page');
  late int _fontSize = (_settings?.read(SettingsService.bookTextSize) ?? 19).clamp(14, 36);
  late bool _rtl = _settings?.read(SettingsService.bookRightToLeft) ?? false;
  late bool _spread = _settings?.read(SettingsService.bookSpread) ?? false;
  late bool _serif = _settings?.read(SettingsService.bookSerif) ?? false;
  BookDocument? _book;
  PageController? _controller;
  ReadingProgress? _progress;
  int _index = 0;
  int? _preview;
  int? _requestedPage;
  bool _controls = true;
  bool _zoomed = false;
  double? _download;
  String? _error;

  bool get _reverse => _book?.format == BookFormat.cbz && _rtl;

  bool get _paired => _book?.format != BookFormat.epub && _spread;
  // Slot zero is the cover. The remaining slots hold 2–3, 4–5, ...
  // Only actual page numbers ever leave the reader or go into a bookmark.
  int _slot(int page) => _paired ? (page + 1) ~/ 2 : page;
  int _first(int slot) => !_paired || slot == 0 ? slot : slot * 2 - 1;
  int get _lastSlot => _slot(_book!.length - 1);

  void _toggleSpread() {
    final old = _controller;
    _requestedPage = null;
    setState(() {
      _spread = !_spread;
      _zoomed = false;
      _controller = PageController(initialPage: _slot(_index), keepPage: false);
    });
    WidgetsBinding.instance.addPostFrameCallback((_) => old?.dispose());
    unawaited(_settings?.write(SettingsService.bookSpread, _spread));
    _pageFocus.requestFocus();
  }

  Future<void> _browsePages() async {
    final page = await OverlaySheetController.showAdaptive<int>(
      _pageFocus.context ?? context,
      isScrollControlled: true,
      constraints: BoxConstraints(maxWidth: 680, maxHeight: MediaQuery.sizeOf(context).height * .8),
      builder: (context) => BookPageSheet(book: _book!, selected: _index),
    );
    if (!mounted) return;
    if (page != null) _go(page);
    _pageFocus.requestFocus();
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(_open());
  }

  Future<void> _open() async {
    try {
      final book = await BookDocument.open(widget.client, widget.item.id, _abort, (received, total) {
        if (!mounted || total == null || total <= 0) return;
        final fraction = (received / total).clamp(0.0, 1.0);
        if (fraction - (_download ?? 0) >= .01 || fraction == 1) setState(() => _download = fraction);
      }, format: widget.item.bookFormat);
      if (!mounted) {
        await book.close();
        return;
      }
      final progress = ReadingProgress(widget.client, widget.item, widget.cacheServerId, book.format, book.length, () {
        if (mounted) showErrorSnackBar(context, t.books.saveError);
      });
      setState(() {
        _book = book;
        _progress = progress;
        _index = progress.initialPage;
        _controller = PageController(initialPage: _slot(_index), keepPage: false);
      });
    } catch (error) {
      if (!mounted || _abort.isAborted) return;
      setState(
        () => _error = switch (error) {
          UnsupportedError() => t.books.unsupported,
          MediaServerHttpException(statusCode: 403) => t.books.denied,
          _ => t.books.openError,
        },
      );
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state != AppLifecycleState.resumed) unawaited(_progress?.flush());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _abort.abort();
    unawaited(_progress?.flush());
    _controller?.dispose();
    _pageFocus.dispose();
    unawaited(_book?.close());
    super.dispose();
  }

  @override
  void didHaveMemoryPressure() => _book?.clearPageCache();

  void _step(int delta) {
    final slot = _slot(_requestedPage ?? _index) + delta;
    if (slot >= 0 && slot <= _lastSlot) _go(_first(slot));
  }

  // Wait until the horizontal snap finishes. Updating the whole toolbar at
  // the halfway point also published positions for cancelled drags.
  bool _onScrollEnd(ScrollEndNotification event) {
    if (event.depth != 0 || event.metrics.axis != Axis.horizontal) return false;
    final page = _controller?.page;
    if (page == null) return false;
    final slot = page.round().clamp(0, _lastSlot);
    final target = _requestedPage;
    _requestedPage = null;
    if (target != null && _slot(target) == slot) {
      _moved(target);
    } else if (slot != _slot(_index)) {
      _moved(_first(slot));
    }
    return false;
  }

  void _moved(int index) {
    if (_index == index) return;
    setState(() {
      _index = index;
      _zoomed = false;
    });
    _progress!.movedTo(index);
  }

  void _go(int index) {
    final controller = _controller;
    if (controller == null || !controller.hasClients || index < 0 || index >= _book!.length) return;
    final target = _slot(index);
    if (controller.page == target.toDouble()) {
      _requestedPage = null;
      _moved(index);
      return;
    }
    _requestedPage = index;
    final duration = MonoMotion.fill(context);
    if (duration == Duration.zero || MediaQuery.disableAnimationsOf(context) || (target - _slot(_index)).abs() != 1) {
      controller.jumpToPage(target);
    } else {
      unawaited(controller.animateToPage(target, duration: duration, curve: MonoMotion.standard));
    }
  }

  void _toggleControls() {
    if (_book == null) return;
    setState(() => _controls = !_controls);
    _pageFocus.requestFocus();
  }

  KeyEventResult _key(FocusNode _, KeyEvent event) {
    final key = event.logicalKey;
    if (key.isBackKey) return handleBackKeyNavigation(context, event);
    if (_book == null || !event.isActionable) return KeyEventResult.ignored;
    if (key.isLeftKey || key.isRightKey) {
      _step(key.isRightKey != _reverse ? 1 : -1);
    } else if (key == LogicalKeyboardKey.pageDown || key == LogicalKeyboardKey.space) {
      _step(1);
    } else if (key == LogicalKeyboardKey.pageUp) {
      _step(-1);
    } else if (key == LogicalKeyboardKey.home) {
      _go(0);
    } else if (key == LogicalKeyboardKey.end) {
      _go(_book!.length - 1);
    } else if (key.isSelectKey && event is KeyDownEvent) {
      _toggleControls();
    } else {
      return KeyEventResult.ignored;
    }
    return KeyEventResult.handled;
  }

  void _resize(int delta) {
    setState(() => _fontSize = (_fontSize + delta).clamp(14, 36));
    unawaited(_settings?.write(SettingsService.bookTextSize, _fontSize));
  }

  Widget _button(IconData icon, String label, VoidCallback? action, {bool selected = false}) {
    final button = IconButton(
      tooltip: label,
      onPressed: action,
      isSelected: selected,
      icon: AppIcon(icon, color: selected ? Theme.of(context).colorScheme.primary : null),
    );
    if (action == null) return button;
    return FocusableButton(onPressed: action, useBackgroundFocus: true, child: button);
  }

  @override
  Widget build(BuildContext context) {
    final book = _book;
    return Focus(
      canRequestFocus: false,
      onKeyEvent: _key,
      child: OverlaySheetHost(
        canPop: true,
        child: Scaffold(
          body: CustomScrollView(
            physics: const NeverScrollableScrollPhysics(),
            slivers: [
              if (_controls)
                DesktopSliverAppBar(
                  pinned: true,
                  title: Text(widget.item.displayTitle, maxLines: 1, overflow: TextOverflow.ellipsis),
                  actions: [
                    if (book != null && book.format != BookFormat.epub && book.length > 1)
                      _button(
                        _paired ? Symbols.description_rounded : Symbols.menu_book_rounded,
                        _paired ? t.books.single : t.books.spread,
                        _toggleSpread,
                        selected: _paired,
                      ),
                    if (book?.format == BookFormat.cbz)
                      _button(Symbols.format_textdirection_r_to_l_rounded, t.books.rtl, () {
                        setState(() => _rtl = !_rtl);
                        unawaited(_settings?.write(SettingsService.bookRightToLeft, _rtl));
                      }, selected: _rtl),
                    if (book?.format == BookFormat.epub) ...[
                      _button(Symbols.font_download_rounded, t.books.serif, () {
                        setState(() => _serif = !_serif);
                        unawaited(_settings?.write(SettingsService.bookSerif, _serif));
                      }, selected: _serif),
                      _button(
                        Symbols.text_decrease_rounded,
                        t.accessibility.decreaseValue(label: t.books.textSize),
                        _fontSize > 14 ? () => _resize(-2) : null,
                      ),
                      _button(
                        Symbols.text_increase_rounded,
                        t.accessibility.increaseValue(label: t.books.textSize),
                        _fontSize < 36 ? () => _resize(2) : null,
                      ),
                    ],
                  ],
                ),
              SliverFillRemaining(
                key: const ValueKey('reader'),
                child: SafeArea(
                  top: !_controls,
                  child: book == null
                      ? _loading()
                      : Column(
                          children: [
                            Expanded(
                              child: Focus(focusNode: _pageFocus, autofocus: true, child: _pages(book)),
                            ),
                            if (_controls) _toolbar(book),
                          ],
                        ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _loading() {
    if (_error case final message?) {
      return ErrorStateWidget(
        message: message,
        actionAutofocus: true,
        onRetry: () {
          setState(() {
            _error = null;
            _download = null;
          });
          unawaited(_open());
        },
      );
    }
    final client = widget.client;
    return Center(
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            if (client is MediaServerClient && widget.item.thumbPath != null) ...[
              ClipRRect(
                borderRadius: BorderRadius.circular(tokens(context).radiusSm),
                child: OptimizedMediaImage(
                  client: client as MediaServerClient,
                  imagePath: widget.item.thumbPath,
                  width: 124,
                  height: 186,
                  fallbackIcon: Symbols.menu_book_rounded,
                ),
              ),
              const SizedBox(height: 18),
            ],
            Text(t.books.loading, style: Theme.of(context).textTheme.titleMedium),
            const SizedBox(height: 12),
            SizedBox(
              width: 188,
              child: LinearProgressIndicator(
                value: _download,
                semanticsLabel: t.common.loading,
                borderRadius: BorderRadius.circular(4),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _pages(BookDocument book) {
    final preload = !DevicePerformance.isLowEndHardware;
    return NotificationListener<ScrollEndNotification>(
      onNotification: _onScrollEnd,
      child: PageView.builder(
        key: ValueKey(_paired),
        controller: _controller,
        itemCount: _lastSlot + 1,
        reverse: _reverse,
        // A little over half a page keeps one neighbor on each side at rest.
        // On reversal, the returning page can reclaim its cached image before
        // the outgoing widget is disposed and pushes it out of the cache.
        allowImplicitScrolling: preload,
        scrollCacheExtent: ScrollCacheExtent.viewport(preload ? .55 : 0),
        physics: _zoomed ? const NeverScrollableScrollPhysics() : const _ReaderScrollPhysics(),
        itemBuilder: (context, slot) {
          final index = _first(slot);
          final paragraphs = book.textAt(index);
          final spread = _paired && slot > 0 && index + 1 < book.length;
          return GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTapUp: (details) {
              if (_controller?.hasClients != true) return;
              final width = _controller!.position.viewportDimension;
              final x = details.localPosition.dx;
              if (!_zoomed && (x < width * .22 || x > width * .78)) {
                _step((x > width / 2) != _reverse ? 1 : -1);
              } else {
                _toggleControls();
              }
            },
            child: paragraphs == null
                ? _ImagePage(
                    book: book,
                    index: index,
                    spread: spread,
                    reverse: _reverse,
                    active: slot == _slot(_index),
                    onZoom: (zoomed) {
                      if (_slot(_index) == slot && _zoomed != zoomed) setState(() => _zoomed = zoomed);
                    },
                  )
                : _TextPage(paragraphs: paragraphs, fontSize: _fontSize, serif: _serif),
          );
        },
      ),
    );
  }

  Widget _toolbar(BookDocument book) {
    final page = (_preview ?? _index) + 1;
    final start = _first(_slot(_index));
    final pair = _preview == null && _paired && start > 0 && start + 1 < book.length;
    final text = book.format == BookFormat.epub;
    final label = text
        ? t.books.section(page: page, total: book.length)
        : pair
        ? t.books.spreadPages(first: start + 1, last: start + 2, total: book.length)
        : t.books.page(page: page, total: book.length);
    final back = _button(
      _reverse ? Symbols.chevron_right_rounded : Symbols.chevron_left_rounded,
      t.books.previous,
      _slot(_index) > 0 ? () => _step(-1) : null,
    );
    final next = _button(
      _reverse ? Symbols.chevron_left_rounded : Symbols.chevron_right_rounded,
      t.books.next,
      _slot(_index) < _lastSlot ? () => _step(1) : null,
    );
    final last = book.length - 1;
    final theme = Theme.of(context);
    return Center(
      child: Container(
        constraints: const BoxConstraints(maxWidth: 780),
        margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
        padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 4),
        decoration: BoxDecoration(
          color: theme.colorScheme.surfaceContainer,
          borderRadius: BorderRadius.circular(tokens(context).radiusLg),
        ),
        child: Row(
          children: [
            _button(
              text ? Symbols.list_rounded : Symbols.grid_view_rounded,
              text ? t.books.contents : t.books.browsePages,
              _browsePages,
            ),
            _reverse ? next : back,
            Expanded(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(label, style: theme.textTheme.labelLarge, maxLines: 1, overflow: TextOverflow.ellipsis),
                  if (last > 0)
                    Semantics(
                      label: t.books.progress,
                      child: FocusableSlider(
                        value: (_reverse ? last + 1 - page : page - 1).toDouble(),
                        max: last.toDouble(),
                        divisions: last,
                        onChanged: (value) =>
                            setState(() => _preview = _reverse ? last - value.round() : value.round()),
                        onChangeEnd: (value) {
                          setState(() => _preview = null);
                          _go(_reverse ? last - value.round() : value.round());
                        },
                      ),
                    ),
                ],
              ),
            ),
            _reverse ? back : next,
            if (MediaQuery.sizeOf(context).width > 420)
              SizedBox(
                width: 52,
                child: Text(
                  '${(page * 100 / book.length).round()}%',
                  textAlign: TextAlign.center,
                  style: theme.textTheme.labelMedium?.copyWith(color: tokens(context).textMuted),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

/// Keep the native drag and fling thresholds, with a shorter, critically
/// damped settle so rapid turns do not catch a long trailing animation.
class _ReaderScrollPhysics extends ScrollPhysics {
  const _ReaderScrollPhysics({super.parent});

  @override
  _ReaderScrollPhysics applyTo(ScrollPhysics? ancestor) => _ReaderScrollPhysics(parent: buildParent(ancestor));

  static final _snap = SpringDescription.withDurationAndBounce(duration: const Duration(milliseconds: 260));
  @override
  SpringDescription get spring => _snap;
}

class _TextPage extends StatelessWidget {
  const _TextPage({required this.paragraphs, required this.fontSize, required this.serif});

  final List<BookParagraph> paragraphs;
  final int fontSize;
  final bool serif;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Align(
      alignment: Alignment.topCenter,
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 740),
        child: ListView.builder(
          primary: false,
          padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 24),
          itemCount: paragraphs.length,
          itemBuilder: (context, index) {
            final paragraph = paragraphs[index];
            final style = paragraph.heading ? theme.textTheme.headlineSmall : theme.textTheme.bodyLarge;
            return Padding(
              padding: const EdgeInsets.only(bottom: 14),
              child: Text.rich(
                TextSpan(
                  children: [
                    for (final span in paragraph.spans)
                      TextSpan(
                        text: span.text,
                        style: TextStyle(
                          fontWeight: span.bold || paragraph.heading ? FontWeight.bold : null,
                          fontStyle: span.italic ? FontStyle.italic : null,
                        ),
                      ),
                  ],
                ),
                style: style?.copyWith(
                  fontFamily: serif ? 'serif' : null,
                  fontSize: fontSize * (paragraph.heading ? 1.4 : 1.0),
                  height: 1.6,
                ),
              ),
            );
          },
        ),
      ),
    );
  }
}

class _ImagePage extends StatefulWidget {
  const _ImagePage({
    required this.book,
    required this.index,
    required this.spread,
    required this.reverse,
    required this.active,
    required this.onZoom,
  });
  final BookDocument book;
  final int index;
  final bool spread;
  final bool reverse;
  final bool active;
  final ValueChanged<bool> onZoom;

  @override
  State<_ImagePage> createState() => _ImagePageState();
}

class _ImagePageState extends State<_ImagePage> {
  final _transform = TransformationController();
  Offset _tap = Offset.zero;
  bool _zoomed = false;

  @override
  void initState() {
    super.initState();
    _transform.addListener(_onTransform);
  }

  @override
  void didUpdateWidget(_ImagePage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (!widget.active && _zoomed) _transform.value = Matrix4.identity();
  }

  void _onTransform() {
    final zoomed = _transform.value.getMaxScaleOnAxis() > 1.01;
    if (_zoomed == zoomed) return;
    _zoomed = zoomed;
    if (widget.active) widget.onZoom(zoomed);
  }

  @override
  void dispose() {
    _transform.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final first = widget.index;
    return GestureDetector(
      onDoubleTapDown: (details) => _tap = details.localPosition,
      onDoubleTap: () {
        _transform.value = _zoomed
            ? Matrix4.identity()
            : (Matrix4.identity()
                ..translateByDouble(-_tap.dx, -_tap.dy, 0, 1)
                ..scaleByDouble(2, 2, 1, 1));
      },
      child: InteractiveViewer(
        transformationController: _transform,
        minScale: 1,
        maxScale: 5,
        panEnabled: _zoomed,
        child: widget.spread
            ? Row(
                textDirection: TextDirection.ltr,
                children: [
                  for (final side in [0, 1])
                    Expanded(
                      child: BookPageImage(
                        key: ValueKey(widget.reverse ? 1 - side : side),
                        book: widget.book,
                        index: first + (widget.reverse ? 1 - side : side),
                        alignment: side == 0 ? Alignment.centerRight : Alignment.centerLeft,
                      ),
                    ),
                ],
              )
            : BookPageImage(book: widget.book, index: first),
      ),
    );
  }
}
