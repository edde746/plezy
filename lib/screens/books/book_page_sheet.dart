import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart' show ScrollCacheExtent;
import 'package:material_symbols_icons/symbols.dart';

import '../../i18n/strings.g.dart';
import '../../media/book.dart';
import '../../services/books/book_document.dart';
import '../../theme/mono_tokens.dart';
import '../../widgets/app_icon.dart';
import '../../widgets/bottom_sheet_page_scaffold.dart';
import '../../widgets/focusable_list_tile.dart';
import '../../widgets/loading_indicator_box.dart';
import '../../widgets/overlay_sheet.dart';
import '../libraries/state_messages.dart';

/// The picker is independent of the reading position. Only a selection
/// should move the reader (and publish progress to the server).
class BookPageSheet extends StatefulWidget {
  const BookPageSheet({super.key, required this.book, required this.selected});
  final BookDocument book;
  final int selected;

  @override
  State<BookPageSheet> createState() => _BookPageSheetState();
}

class _BookPageSheetState extends State<BookPageSheet> {
  static const _row = 164.0;
  static const _section = 64.0;
  ScrollController? _scroll;

  @override
  void dispose() {
    _scroll?.dispose();
    super.dispose();
  }

  void _pick(int i) => OverlaySheetController.closeAdaptive(context, i);

  @override
  Widget build(BuildContext context) {
    final text = widget.book.format == BookFormat.epub;
    return BottomSheetPageScaffold(
      title: text ? t.books.contents : t.books.browsePages,
      icon: text ? Symbols.list_rounded : Symbols.grid_view_rounded,
      onClose: () => OverlaySheetController.closeAdaptive(context),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final columns = (constraints.maxWidth / 115).floor().clamp(2, 6);
          final offset = text ? widget.selected * _section : widget.selected ~/ columns * _row;
          _scroll ??= ScrollController(initialScrollOffset: offset, keepScrollOffset: false);
          if (text) {
            return ListView.builder(
              controller: _scroll,
              itemCount: widget.book.length,
              itemExtent: _section,
              itemBuilder: (context, i) {
                final first = widget.book.textAt(i)?.firstOrNull;
                final excerpt = first?.spans.map((s) => s.text).join().trim();
                return FocusableListTile(
                  autofocus: i == widget.selected,
                  selected: i == widget.selected,
                  leading: Text('${i + 1}'),
                  title: Text(
                    excerpt ?? t.books.illustration,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: first?.heading == true ? const TextStyle(fontWeight: FontWeight.bold) : null,
                  ),
                  onTap: () => _pick(i),
                );
              },
            );
          }
          final theme = Theme.of(context);
          return GridView.builder(
            controller: _scroll,
            scrollCacheExtent: const ScrollCacheExtent.pixels(0),
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
            gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: columns,
              mainAxisExtent: _row,
              crossAxisSpacing: 6,
            ),
            itemCount: widget.book.length,
            itemBuilder: (context, i) {
              final selected = i == widget.selected;
              final radius = BorderRadius.circular(tokens(context).radiusSm);
              return Padding(
                padding: const EdgeInsets.only(bottom: 8),
                child: Material(
                  color: selected ? theme.colorScheme.primaryContainer : theme.colorScheme.surfaceContainer,
                  borderRadius: radius,
                  clipBehavior: Clip.antiAlias,
                  child: InkWell(
                    autofocus: selected,
                    onTap: () => _pick(i),
                    child: Semantics(
                      selected: selected,
                      label: t.books.page(page: i + 1, total: widget.book.length),
                      excludeSemantics: true,
                      child: Padding(
                        padding: const EdgeInsets.all(4),
                        child: Column(
                          children: [
                            Expanded(
                              child: BookPageImage(book: widget.book, index: i, thumbnail: true),
                            ),
                            const SizedBox(height: 4),
                            Text(
                              '${i + 1}',
                              style: theme.textTheme.labelLarge?.copyWith(
                                color: selected ? theme.colorScheme.onPrimaryContainer : theme.colorScheme.onSurface,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              );
            },
          );
        },
      ),
    );
  }
}

/// One decoded image per mounted page. Thumbnails use the same bounded
/// decoder at a much smaller target size and are released on scroll.
class BookPageImage extends StatefulWidget {
  const BookPageImage({
    super.key,
    required this.book,
    required this.index,
    this.thumbnail = false,
    this.alignment = Alignment.center,
  });
  final BookDocument book;
  final int index;
  final bool thumbnail;
  final Alignment alignment;

  @override
  State<BookPageImage> createState() => _BookPageImageState();
}

class _BookPageImageState extends State<BookPageImage> {
  ui.Image? _image;
  bool _failed = false;

  @override
  void initState() {
    super.initState();
    if (!widget.thumbnail) _image = widget.book.takePage(widget.index);
    if (_image == null) unawaited(_load());
  }

  Future<void> _load() async {
    try {
      final image = await widget.book.render(widget.index, thumbnail: widget.thumbnail, stillVisible: () => mounted);
      if (!mounted) {
        image.dispose();
        return;
      }
      setState(() => _image = image);
    } catch (_) {
      if (mounted) setState(() => _failed = true);
    }
  }

  @override
  void dispose() {
    final image = _image;
    if (image != null) {
      if (widget.thumbnail) {
        image.dispose();
      } else {
        widget.book.releasePage(widget.index, image);
      }
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (_failed) {
      if (widget.thumbnail) return const Center(child: AppIcon(Symbols.broken_image_rounded));
      return ErrorStateWidget(
        message: t.books.pageError,
        onRetry: () {
          setState(() => _failed = false);
          unawaited(_load());
        },
      );
    }
    if (_image == null) return Center(child: LoadingIndicatorBox(size: widget.thumbnail ? 16 : 32));
    return SizedBox.expand(
      child: RawImage(
        image: _image,
        fit: BoxFit.contain,
        alignment: widget.alignment,
        filterQuality: widget.thumbnail ? FilterQuality.medium : FilterQuality.low,
      ),
    );
  }
}
