import '../../media/media_kind.dart';
import '../../media/media_library.dart';

const browseGroupingAll = 'all';
const browseGroupingMovies = 'movies';
const browseGroupingShows = 'shows';
const browseGroupingSeasons = 'seasons';
const browseGroupingEpisodes = 'episodes';
const browseGroupingArtists = 'artists';
const browseGroupingAlbums = 'albums';
const browseGroupingTracks = 'tracks';
const browseGroupingFolders = 'folders';
const browseGroupingLibrary = 'library';
const browseGroupingCollections = 'collections';

List<String> libraryBrowseGroupingOptions(MediaLibrary library, {required bool canGroupByFolders}) {
  if (library.isShared) {
    return const [
      browseGroupingAll,
      browseGroupingMovies,
      browseGroupingShows,
      browseGroupingSeasons,
      browseGroupingEpisodes,
    ];
  }

  return switch (library.kind) {
    MediaKind.show => [
      browseGroupingShows,
      browseGroupingSeasons,
      browseGroupingEpisodes,
      if (canGroupByFolders) browseGroupingFolders,
    ],
    MediaKind.movie => [browseGroupingMovies, if (canGroupByFolders) browseGroupingFolders],
    MediaKind.artist => [
      browseGroupingArtists,
      browseGroupingAlbums,
      browseGroupingTracks,
      if (canGroupByFolders) browseGroupingFolders,
    ],
    _ => [browseGroupingAll, if (canGroupByFolders) browseGroupingFolders],
  };
}

String defaultLibraryBrowseGrouping(MediaLibrary library, {required bool canGroupByFolders}) {
  if (library.isShared) return browseGroupingAll;
  return switch (library.kind) {
    MediaKind.show => browseGroupingShows,
    MediaKind.movie => browseGroupingMovies,
    MediaKind.artist => browseGroupingArtists,
    // Home-video libraries are folder-organized on the server, so open them
    // grouped by folders like the official clients do (#966). An explicitly
    // saved grouping still wins — this is only the unset-preference fallback.
    MediaKind.clip || MediaKind.book when canGroupByFolders => browseGroupingFolders,
    _ => browseGroupingAll,
  };
}

String normalizeLibraryBrowseGrouping(MediaLibrary library, String? grouping, {required bool canGroupByFolders}) {
  final options = libraryBrowseGroupingOptions(library, canGroupByFolders: canGroupByFolders);
  if (grouping != null && options.contains(grouping)) return grouping;

  final fallback = defaultLibraryBrowseGrouping(library, canGroupByFolders: canGroupByFolders);
  return options.contains(fallback) ? fallback : options.first;
}
