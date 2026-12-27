import 'package:flutter/widgets.dart';
import 'package:provider/provider.dart';

import '../media/ids.dart';
import '../media/media_item.dart';
import '../media/media_kind.dart';
import '../profiles/active_profile_provider.dart';
import '../profiles/profile.dart';
import '../services/settings_service.dart';
import 'global_key_utils.dart';

/// A show and its library can independently opt into starting episodes at zero.
/// Keep missing identities unscoped: a download may only know its show.
class EpisodeRestartPreferences {
  final BoolPref? show;
  final BoolPref? library;

  const EpisodeRestartPreferences._(this.show, this.library);

  static EpisodeRestartPreferences? forItem(MediaItem item, String? profileId) {
    final server = serverIdOrNull(item.serverId);
    if (profileId == null || profileId.trim().isEmpty || server == null) return null;
    if (item.kind != MediaKind.show && item.kind != MediaKind.season && item.kind != MediaKind.episode) return null;

    final showId = switch (item.kind) {
      MediaKind.show => item.id,
      MediaKind.season => item.grandparentId ?? item.parentId,
      _ => item.grandparentId,
    };
    BoolPref? pref(String scope, String? id) {
      if (id == null || id.trim().isEmpty) return null;
      return BoolPref(profileScopedPrefsKey(profileId, 'restart_episodes_${scope}_${buildGlobalKey(server, id)}'));
    }

    final show = pref('show', showId);
    final library = pref('library', item.libraryId);
    return show == null && library == null ? null : EpisodeRestartPreferences._(show, library);
  }

  static EpisodeRestartPreferences? of(BuildContext context, MediaItem item) =>
      forItem(item, context.read<ActiveProfileProvider?>()?.activeId);

  bool enabled(SettingsService settings) =>
      (show != null && settings.read(show!)) || (library != null && settings.read(library!));
}
