import 'dart:math' as math;

import 'package:flutter/material.dart';
import '../../media/ids.dart';
import 'package:material_symbols_icons/symbols.dart';
import '../../focus/focusable_button.dart';
import '../../focus/input_mode_tracker.dart';
import '../../media/media_backend.dart';
import '../../media/media_item.dart';
import '../../media/media_kind.dart';
import '../../media/media_server_client.dart';
import '../../services/jellyfin_sequential_launcher.dart';
import '../../services/media_list_playback_launcher.dart';
import '../../services/play_queue_launcher.dart';
import '../../services/settings_service.dart';
import '../../theme/mono_tokens.dart';
import '../../utils/app_logger.dart';
import '../../utils/error_message_utils.dart';
import '../../utils/focus_utils.dart';
import '../../utils/media_navigation_helper.dart';
import '../../utils/provider_extensions.dart';
import '../../utils/snackbar_helper.dart';
import '../../widgets/app_icon.dart';
import '../../widgets/focusable_media_card.dart';
import '../../widgets/media_card_sliver_layout.dart';
import '../../widgets/settings_builder.dart';
import '../../i18n/strings.g.dart';
import 'folder_tree_item.dart';
import 'state_messages.dart';

/// One folder entered in the grid layout, with what going back up restores:
/// the index its card held in the parent listing and that listing's scroll
/// offset.
typedef _GridLevel = ({MediaItem folder, int parentIndex, double scrollOffset});

/// Expandable tree view for browsing library folders
/// Shows a hierarchical file/folder structure.
///
/// With [SettingsService.folderGridView] on, the same listings render as a
/// drill-down grid of cards instead: opening a folder replaces the grid with
/// its contents, and Back (or the Up button) returns to the parent.
class FolderTreeView extends StatefulWidget {
  final String libraryKey;
  final String? serverId; // Server this library belongs to
  final MediaKind? libraryKind;
  final void Function(MediaItem source)? onRefresh;
  final FocusNode? firstItemFocusNode;
  final VoidCallback? onNavigateUp;
  final VoidCallback? onNavigateLeft;
  final VoidCallback? onBack;

  const FolderTreeView({
    super.key,
    required this.libraryKey,
    this.serverId,
    this.libraryKind,
    this.onRefresh,
    this.firstItemFocusNode,
    this.onNavigateUp,
    this.onNavigateLeft,
    this.onBack,
  });

  @override
  State<FolderTreeView> createState() => FolderTreeViewState();
}

/// Public state so parents can trigger a refresh via GlobalKey.
class FolderTreeViewState extends State<FolderTreeView> {
  /// Reload the root folders. Exposed for parent-driven refreshes; resolves
  /// `true` only when the fresh root listing was applied under the current
  /// load epoch (not superseded, unmounted, or failed).
  Future<bool> refresh() => _trackRootLoad(_loadRootFolders());

  /// The root listing load already running — the one [initState] starts on
  /// mount — or a fresh reload when the tree is idle. Lets a parent that owns
  /// a load epoch credit the tree's own load instead of refetching it.
  Future<bool> ensureRootLoaded() => _rootLoad ?? refresh();

  /// The root listing load in flight, `null` when none is running.
  Future<bool>? _rootLoad;

  Future<bool> _trackRootLoad(Future<bool> load) {
    _rootLoad = load;
    return load.whenComplete(() {
      if (identical(_rootLoad, load)) _rootLoad = null;
    });
  }

  /// Folders/items returned by the backend's folder API and mapped to neutral
  /// [MediaItem]s. Plex folder URLs survive in [MediaItem.raw]['key'];
  /// MediaBrowser folders use the item id as their recursive parent id.
  List<MediaItem> _rootFolders = [];
  final Map<String, List<MediaItem>> _childrenCache = {};
  final Set<String> _expandedFolders = {};
  final Set<String> _loadingFolders = {};
  bool _isLoadingRoot = false;
  String? _errorMessage;

  /// Generation counter for in-flight loads. MediaBrowser folder fetches
  /// render page-by-page via `onPage`; a root reload or deletion refresh
  /// bumps the epoch so superseded pagination callbacks are dropped.
  int _loadEpoch = 0;

  /// Folders entered in the grid layout, outermost first. Empty at the root.
  final List<_GridLevel> _gridPath = [];

  /// Grid card focus nodes by index in the current listing. Index 0 uses
  /// [FolderTreeView.firstItemFocusNode] so the parent's focus requests land.
  final Map<int, FocusNode> _gridFocusNodes = {};
  final FocusNode _gridUpFocusNode = FocusNode(debugLabel: 'folder_grid_up');
  bool _gridLevelLoadScheduled = false;

  /// Stable expand/cache key for an expandable row: the backend folder key
  /// where one exists (Plex `/folder` rows), the item id otherwise.
  String? _folderIdentity(MediaItem item) {
    if (!_isExpandable(item)) return null;
    return item.backendFolderKey ?? item.id;
  }

  @override
  void initState() {
    super.initState();
    _trackRootLoad(_loadRootFolders());
  }

  @override
  void didUpdateWidget(covariant FolderTreeView oldWidget) {
    super.didUpdateWidget(oldWidget);
    // A tree reused for another library must not stay inside a folder of the
    // previous one.
    if (oldWidget.libraryKey != widget.libraryKey || oldWidget.serverId != widget.serverId) {
      _gridPath.clear();
      _resetGridFocusNodes();
    }
  }

  @override
  void dispose() {
    for (final node in _gridFocusNodes.values) {
      node.dispose();
    }
    _gridUpFocusNode.dispose();
    super.dispose();
  }

  /// Invalidate in-flight loads (epoch bump) and drop their partial results
  /// so superseded pagination can't leave truncated listings behind.
  int _supersedeInFlightLoads() {
    final epoch = ++_loadEpoch;
    for (final id in _loadingFolders) {
      _childrenCache.remove(id);
      _expandedFolders.remove(id);
    }
    _loadingFolders.clear();
    return epoch;
  }

  Future<bool> _loadRootFolders() async {
    final epoch = _supersedeInFlightLoads();
    setState(() {
      _isLoadingRoot = true;
      _errorMessage = null;
    });

    try {
      final client = context.getMediaClientForServer(ServerId(widget.serverId!));
      final folders = await _fetchRootFolders(
        client,
        onPage: (items) {
          if (!mounted || epoch != _loadEpoch) return;
          setState(() {
            _rootFolders = items;
            _isLoadingRoot = false;
          });
        },
      );

      if (!mounted || epoch != _loadEpoch) return false;

      setState(() {
        _rootFolders = folders;
        _isLoadingRoot = false;
      });

      appLogger.d('Loaded ${folders.length} root folders');
      // The grid shows the open folder rather than the root, so a reload
      // refetches that listing too.
      if (_gridPath.isNotEmpty && SettingsService.instance.read(SettingsService.folderGridView)) {
        _reloadOpenGridFolder();
      }
      return true;
    } catch (e, stackTrace) {
      if (!mounted || epoch != _loadEpoch) return false;

      final message = localizedLoadErrorMessage(e, stackTrace, context: t.libraries.folders);
      setState(() {
        _errorMessage = message;
        _isLoadingRoot = false;
      });
      return false;
    }
  }

  Future<void> _loadFolderChildren(MediaItem folder) async {
    final folderIdentity = _folderIdentity(folder);
    if (folderIdentity == null) return;

    // Already loading this folder — re-expand if partial pages are showing
    // (the user collapsed and re-expanded mid-pagination).
    if (_loadingFolders.contains(folderIdentity)) {
      if (_childrenCache.containsKey(folderIdentity)) {
        setState(() {
          _expandedFolders.add(folderIdentity);
        });
      }
      return;
    }

    // Already loaded and cached
    if (_childrenCache.containsKey(folderIdentity)) {
      setState(() {
        _expandedFolders.add(folderIdentity);
      });
      return;
    }

    final epoch = _loadEpoch;
    var pageDelivered = false;
    setState(() {
      _loadingFolders.add(folderIdentity);
    });

    try {
      final client = context.getMediaClientForServer(ServerId(widget.serverId!));
      final children = await _fetchFolderChildren(
        client,
        folder,
        onPage: (items) {
          if (!mounted || epoch != _loadEpoch) return;
          pageDelivered = true;
          setState(() {
            _childrenCache[folderIdentity] = items;
            _expandedFolders.add(folderIdentity);
          });
        },
      );

      if (!mounted || epoch != _loadEpoch) return;

      setState(() {
        _childrenCache[folderIdentity] = children;
        // Pages already expanded the folder; don't override a mid-load collapse.
        if (!pageDelivered) _expandedFolders.add(folderIdentity);
        _loadingFolders.remove(folderIdentity);
      });

      appLogger.d('Loaded ${children.length} children for folder: ${folder.title}');
    } catch (e, stackTrace) {
      if (!mounted || epoch != _loadEpoch) return;

      final message = localizedLoadErrorMessage(e, stackTrace, context: t.libraries.folders);
      setState(() {
        _loadingFolders.remove(folderIdentity);
        // Drop partial pages so a retry refetches instead of leaving a
        // truncated listing that looks complete.
        _childrenCache.remove(folderIdentity);
        _expandedFolders.remove(folderIdentity);
      });

      if (mounted) {
        showErrorSnackBar(context, message);
      }
    }
  }

  void _toggleFolder(MediaItem folder) {
    final folderIdentity = _folderIdentity(folder);
    if (folderIdentity == null) return;
    if (_expandedFolders.contains(folderIdentity)) {
      setState(() {
        _expandedFolders.remove(folderIdentity);
      });
    } else {
      _loadFolderChildren(folder);
    }
  }

  /// Refetch the listing containing a deleted item: the whole tree for root
  /// items, otherwise just the enclosing folder.
  void _refreshAfterDeletion(MediaItem? parent) {
    if (parent == null) {
      _loadRootFolders();
      return;
    }
    _supersedeInFlightLoads();
    final folderIdentity = _folderIdentity(parent);
    if (folderIdentity != null) {
      setState(() {
        _childrenCache.remove(folderIdentity);
      });
    }
    _loadFolderChildren(parent);
  }

  Future<void> _handleItemTap(MediaItem item, MediaItem? parent) async {
    final result = await navigateToMediaItem(context, item, onRefresh: widget.onRefresh);
    if (!mounted) return;
    switch (result) {
      case MediaNavigationResult.unsupported:
        showAppSnackBar(context, t.messages.musicNotSupported);
      case MediaNavigationResult.listRefreshNeeded:
        _refreshAfterDeletion(parent);
      case MediaNavigationResult.navigated:
      case MediaNavigationResult.librarySelected:
        break;
    }
  }

  /// The listing the grid shows: the root, or the open folder's children
  /// (null while they load).
  List<MediaItem>? get _gridItems {
    if (_gridPath.isEmpty) return _rootFolders;
    final folderIdentity = _folderIdentity(_gridPath.last.folder);
    return folderIdentity == null ? null : _childrenCache[folderIdentity];
  }

  FocusNode _gridFocusNode(int index) {
    final first = widget.firstItemFocusNode;
    if (index == 0 && first != null) return first;
    return _gridFocusNodes.putIfAbsent(index, () => FocusNode(debugLabel: 'folder_grid_item_$index'));
  }

  /// Hand the current listing's card nodes off for disposal once the frame
  /// that unmounts their cards has run.
  void _resetGridFocusNodes() {
    if (_gridFocusNodes.isEmpty) return;
    final stale = _gridFocusNodes.values.toList();
    _gridFocusNodes.clear();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      for (final node in stale) {
        node.dispose();
      }
    });
  }

  void _jumpGridScrollTo(double offset) {
    final position = Scrollable.maybeOf(context)?.position;
    if (position == null || !position.hasContentDimensions) return;
    position.jumpTo(clampDouble(offset, position.minScrollExtent, position.maxScrollExtent));
  }

  /// Open [folder] (the card at [index]) in place of the current listing.
  void _openGridFolder(MediaItem folder, int index) {
    final scrollOffset = Scrollable.maybeOf(context)?.position.pixels ?? 0.0;
    setState(() {
      _gridPath.add((folder: folder, parentIndex: index, scrollOffset: scrollOffset));
      _resetGridFocusNodes();
    });
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _jumpGridScrollTo(0);
      // Keep D-pad focus inside the grid: the first card when the listing is
      // already cached, otherwise the Up button until it arrives.
      final target = _gridItems == null ? _gridUpFocusNode : widget.firstItemFocusNode ?? _gridUpFocusNode;
      target.requestFocus();
    });
    _loadGridLevel(folder);
  }

  /// Return to the parent listing, restoring its scroll offset and focusing
  /// the card of the folder that was open.
  void _closeGridFolder() {
    if (_gridPath.isEmpty) return;
    final closed = _gridPath.last;
    setState(() {
      _gridPath.removeLast();
      _resetGridFocusNodes();
    });
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _jumpGridScrollTo(closed.scrollOffset);
      final items = _gridItems;
      if (items != null && items.isNotEmpty) {
        _gridFocusNode(math.min(closed.parentIndex, items.length - 1)).requestFocus();
      } else if (_gridPath.isNotEmpty) {
        (items == null ? _gridUpFocusNode : widget.firstItemFocusNode ?? _gridUpFocusNode).requestFocus();
      }
    });
  }

  /// Load the open folder's listing. A failed load already reported its
  /// error, so the grid steps back out to the parent instead of sitting on
  /// an empty level.
  Future<void> _loadGridLevel(MediaItem folder) async {
    final epoch = _loadEpoch;
    await _loadFolderChildren(folder);
    // Superseded by a reload, or the user already left this folder.
    if (!mounted || epoch != _loadEpoch || _gridPath.isEmpty || !identical(_gridPath.last.folder, folder)) return;
    final folderIdentity = _folderIdentity(folder);
    if (folderIdentity == null) return;
    if (_childrenCache.containsKey(folderIdentity)) {
      // Focus waited on the Up button while the listing loaded.
      if (_gridUpFocusNode.hasFocus) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted) widget.firstItemFocusNode?.requestFocus();
        });
      }
    } else if (!_loadingFolders.contains(folderIdentity)) {
      _closeGridFolder();
    }
  }

  void _reloadOpenGridFolder() {
    final folder = _gridPath.last.folder;
    final folderIdentity = _folderIdentity(folder);
    if (folderIdentity == null) return;
    setState(() {
      _childrenCache.remove(folderIdentity);
    });
    _loadGridLevel(folder);
  }

  /// The open folder's listing was dropped (a superseded load, or a failed
  /// refetch after a deletion) with nothing loading it: fetch it again.
  void _scheduleGridLevelLoad() {
    if (_gridLevelLoadScheduled) return;
    final folder = _gridPath.last.folder;
    final folderIdentity = _folderIdentity(folder);
    if (folderIdentity == null || _loadingFolders.contains(folderIdentity)) return;
    _gridLevelLoadScheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _gridLevelLoadScheduled = false;
      if (mounted && _gridPath.isNotEmpty && identical(_gridPath.last.folder, folder)) {
        _loadGridLevel(folder);
      }
    });
  }

  Future<void> _showGridFolderMenu(MediaItem folder, FocusNode cardNode) async {
    if (!_canPlayFolder(folder)) return;
    final renderObject = cardNode.context?.findRenderObject();
    final position = renderObject is RenderBox && renderObject.hasSize
        ? renderObject.localToGlobal(renderObject.size.center(Offset.zero))
        : Offset.zero;
    final chosen = await showFolderPlaybackMenu(
      context,
      title: folder.displayTitle,
      position: position,
      focusFirstItem: InputModeTracker.isKeyboardMode(context, listen: false),
      onPlayAll: () => _launchFolder(folder, shuffle: false),
      onShuffle: () => _launchFolder(folder, shuffle: true),
    );
    if (!mounted || chosen) return;
    FocusUtils.restoreFocusAfterBuild(this, cardNode);
  }

  /// Play (or shuffle) a folder row through the backend's launcher. Built
  /// here rather than via [MediaListPlaybackLauncher.forItem] because this
  /// tree is pinned to one server: the Plex client must be the one backing
  /// [widget.serverId], not `forItem`'s fall-back-to-any-online resolution.
  Future<void> _launchFolder(MediaItem folder, {required bool shuffle}) async {
    final MediaListPlaybackLauncher launcher;
    if (folder.backend.usesMediaBrowserApi) {
      launcher = JellyfinSequentialLauncher(context: context);
    } else {
      final client = context.getPlexClientForServer(ServerId(widget.serverId!));
      launcher = PlexPlayQueueLauncher(context: context, client: client, serverId: widget.serverId);
    }
    await launcher.launchFromFolder(folder: folder, shuffle: shuffle);
  }

  /// Expandable rows: directory rows plus MediaBrowser media containers whose
  /// direct children form the folder tree. Music libraries expose folder-
  /// backed artists and albums as MusicArtist/MusicAlbum rather than generic
  /// Folder DTOs, so those rows must expand instead of opening empty details.
  bool _isExpandable(MediaItem item) {
    return item.kind == MediaKind.folder || (item.backend.usesMediaBrowserApi && _isMediaBrowserMediaContainer(item));
  }

  bool _isMediaBrowserMediaContainer(MediaItem item) {
    if (item.kind == MediaKind.show || item.kind == MediaKind.season) return true;
    return widget.libraryKind?.isMusic == true && (item.kind == MediaKind.artist || item.kind == MediaKind.album);
  }

  bool _canPlayFolder(MediaItem item) {
    if (item.backend == MediaBackend.plex) return true;
    if (item.backend.usesMediaBrowserApi) return widget.libraryKind?.isMusic != true;
    return false;
  }

  Future<List<MediaItem>> _fetchRootFolders(
    MediaServerClient client, {
    void Function(List<MediaItem> itemsSoFar)? onPage,
  }) {
    return client.fetchLibraryFolders(widget.libraryKey, onPage: onPage);
  }

  Future<List<MediaItem>> _fetchFolderChildren(
    MediaServerClient client,
    MediaItem folder, {
    void Function(List<MediaItem> itemsSoFar)? onPage,
  }) {
    return client.fetchFolderChildren(folder, onPage: onPage);
  }

  /// Flatten the visible tree into a list of (item, depth, path, parent)
  /// tuples so `ListView.builder` can lazy-build only the rows currently on
  /// screen. [parent] is the enclosing folder (null for root items).
  void _flattenTreeItems(
    List<MediaItem> items,
    int depth,
    String parentPath,
    MediaItem? parent,
    List<({MediaItem item, int depth, String path, MediaItem? parent})> out,
  ) {
    for (int i = 0; i < items.length; i++) {
      final item = items[i];
      final itemPath = parentPath.isEmpty ? '$i' : '$parentPath-$i';
      out.add((item: item, depth: depth, path: itemPath, parent: parent));

      final folderKey = _folderIdentity(item);
      if (_isExpandable(item) &&
          folderKey != null &&
          _expandedFolders.contains(folderKey) &&
          _childrenCache.containsKey(folderKey)) {
        _flattenTreeItems(_childrenCache[folderKey]!, depth + 1, itemPath, item, out);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    if (_isLoadingRoot) {
      return const SliverFillRemaining(hasScrollBody: false, child: Center(child: CircularProgressIndicator()));
    }

    if (_errorMessage != null) {
      return SliverFillRemaining(
        hasScrollBody: false,
        child: ErrorStateWidget(
          message: _errorMessage!,
          icon: Symbols.error_outline_rounded,
          onRetry: _loadRootFolders,
          retryLabel: t.common.retry,
          actionFocusNode: widget.firstItemFocusNode,
          onActionNavigateUp: widget.onNavigateUp,
          onActionNavigateLeft: widget.onNavigateLeft,
          onActionBack: widget.onBack,
        ),
      );
    }

    return SettingsBuilder(
      prefs: const [SettingsService.folderGridView, SettingsService.libraryDensity],
      builder: (context) {
        final settings = SettingsService.instance;
        if (settings.read(SettingsService.folderGridView)) {
          return _buildGrid(context, density: settings.read(SettingsService.libraryDensity));
        }
        return _buildTree(context);
      },
    );
  }

  Widget _buildRootEmptyState() {
    return SliverFillRemaining(
      hasScrollBody: false,
      child: EmptyStateWidget(message: t.libraries.noFoldersFound, icon: Symbols.folder_open_rounded),
    );
  }

  Widget _buildTree(BuildContext context) {
    if (_rootFolders.isEmpty) return _buildRootEmptyState();

    final flattened = <({MediaItem item, int depth, String path, MediaItem? parent})>[];
    _flattenTreeItems(_rootFolders, 0, '', null, flattened);

    return SliverPadding(
      padding: const EdgeInsets.symmetric(horizontal: 8),
      sliver: SliverList.builder(
        itemCount: flattened.length,
        itemBuilder: (context, index) {
          final entry = flattened[index];
          final item = entry.item;
          final isExpandable = _isExpandable(item);
          final isPlainFolder = item.kind == MediaKind.folder;
          final folderKey = _folderIdentity(item);
          final isExpanded = folderKey != null && _expandedFolders.contains(folderKey);
          final isLoading = folderKey != null && _loadingFolders.contains(folderKey);
          final isFirstRootItem = index == 0;
          final canPlayFolder = isPlainFolder && _canPlayFolder(item);

          return FolderTreeItem(
            // Path alone isn't unique enough as identity (the same Plex item
            // can appear under two folders), so combine it with the item id.
            key: ValueKey('${entry.path}:${item.id}'),
            item: item,
            depth: entry.depth,
            isFolder: isPlainFolder,
            isExpandable: isExpandable,
            isExpanded: isExpanded,
            isLoading: isLoading,
            serverId: widget.serverId,
            onExpand: isExpandable ? () => _toggleFolder(item) : null,
            onTap: !isExpandable ? () => _handleItemTap(item, entry.parent) : null,
            onPlayAll: canPlayFolder ? () => _launchFolder(item, shuffle: false) : null,
            onShuffle: canPlayFolder ? () => _launchFolder(item, shuffle: true) : null,
            focusNode: isFirstRootItem ? widget.firstItemFocusNode : null,
            onNavigateUp: isFirstRootItem ? widget.onNavigateUp : null,
            onNavigateLeft: widget.onNavigateLeft,
            onRefresh: widget.onRefresh,
            onListRefresh: () => _refreshAfterDeletion(entry.parent),
          );
        },
      ),
    );
  }

  /// Card silhouette matching the library's flat grid: wide for clip (home
  /// video) libraries, square for music, posters otherwise.
  CardShape? get _gridCardShape => switch (widget.libraryKind) {
    MediaKind.clip => CardShape.wide,
    final kind? when kind.isMusic => CardShape.square,
    _ => null,
  };

  Widget _buildGrid(BuildContext context, {required int density}) {
    final items = _gridItems;
    if (_gridPath.isEmpty && (items == null || items.isEmpty)) return _buildRootEmptyState();

    final Widget content;
    if (items == null) {
      _scheduleGridLevelLoad();
      content = const SliverToBoxAdapter(
        child: Padding(
          padding: EdgeInsets.symmetric(vertical: 48),
          child: Center(child: CircularProgressIndicator()),
        ),
      );
    } else if (items.isEmpty) {
      content = SliverToBoxAdapter(
        child: EmptyStateWidget(
          message: t.messages.noItemsAvailable,
          icon: Symbols.folder_open_rounded,
          onAction: _closeGridFolder,
          actionLabel: t.common.back,
          actionIcon: Symbols.arrow_back_rounded,
          actionFocusNode: widget.firstItemFocusNode,
          onActionNavigateUp: () => _gridUpFocusNode.requestFocus(),
          onActionNavigateLeft: widget.onNavigateLeft,
          onActionBack: _closeGridFolder,
        ),
      );
    } else {
      final parent = _gridPath.isEmpty ? null : _gridPath.last.folder;
      content = MediaCardSliverLayout(
        viewMode: ViewMode.grid,
        itemCount: items.length,
        density: density,
        padding: const EdgeInsets.fromLTRB(8, 6, 8, 8),
        shape: _gridCardShape,
        itemBuilder: (context, position) => _buildGridCard(items, position, parent),
      );
    }

    if (_gridPath.isEmpty) return content;
    return SliverMainAxisGroup(slivers: [_buildGridHeader(context, items), content]);
  }

  /// Up button and the open folder's path, above its listing.
  Widget _buildGridHeader(BuildContext context, List<MediaItem>? items) {
    final theme = Theme.of(context);
    final parents = [for (final level in _gridPath.take(_gridPath.length - 1)) level.folder.displayTitle];
    return SliverToBoxAdapter(
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
        child: Row(
          children: [
            FocusableButton(
              focusNode: _gridUpFocusNode,
              useBackgroundFocus: true,
              onPressed: _closeGridFolder,
              onNavigateUp: widget.onNavigateUp,
              onNavigateDown: items == null ? null : () => widget.firstItemFocusNode?.requestFocus(),
              onNavigateLeft: widget.onNavigateLeft,
              onBack: _closeGridFolder,
              child: IconButton(
                onPressed: _closeGridFolder,
                icon: const AppIcon(Symbols.arrow_back_rounded, fill: 1),
                tooltip: t.common.back,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  if (parents.isNotEmpty)
                    Text(
                      parents.join(' / '),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: theme.textTheme.bodySmall?.copyWith(color: tokens(context).textMuted),
                    ),
                  Text(
                    _gridPath.last.folder.displayTitle,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.titleMedium,
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildGridCard(List<MediaItem> items, MediaCardSliverPosition position, MediaItem? parent) {
    final index = position.index;
    final item = items[index];
    final count = items.length;
    final columns = position.columnCount;
    final focusNode = _gridFocusNode(index);
    final hasRowBelow = index ~/ columns < (count - 1) ~/ columns;
    final isPlainFolder = item.kind == MediaKind.folder;

    return FocusableMediaCard(
      key: ValueKey('$index:${item.id}'),
      item: item,
      focusNode: focusNode,
      // Captioned cards whatever the TV layout: a folder card has no artwork
      // to identify it, only its name.
      viewModeOverride: ViewMode.grid,
      onRefresh: widget.onRefresh,
      onListRefresh: () => _refreshAfterDeletion(parent),
      // Expandable rows open in place, as the tree expands them; media keeps
      // the card's standard navigation.
      onTap: _isExpandable(item) ? () => _openGridFolder(item, index) : null,
      onLongPress: isPlainFolder ? () => _showGridFolderMenu(item, focusNode) : null,
      onNavigateUp: position.isFirstRow
          ? (_gridPath.isEmpty ? widget.onNavigateUp : () => _gridUpFocusNode.requestFocus())
          : () => _gridFocusNode(index - columns).requestFocus(),
      onNavigateDown: hasRowBelow ? () => _gridFocusNode(math.min(index + columns, count - 1)).requestFocus() : null,
      onNavigateLeft: position.isFirstColumn ? widget.onNavigateLeft : () => _gridFocusNode(index - 1).requestFocus(),
      onNavigateRight: !position.isLastColumn && index + 1 < count
          ? () => _gridFocusNode(index + 1).requestFocus()
          : null,
      onBack: _gridPath.isEmpty ? widget.onBack : _closeGridFolder,
    );
  }
}
