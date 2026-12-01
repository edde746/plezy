part of '../../jellyfin_client.dart';

mixin _JellyfinLiveTvMethods on _JellyfinClientInternals {
  /// Returns `true` when this server has Live TV configured (channels
  /// available). Probes `/LiveTv/Channels?limit=1`. Used by [MultiServerProvider]
  /// to gate the Live TV menu.
  Future<bool> hasLiveTv() async {
    try {
      final response = await _http.get(
        '/LiveTv/Channels',
        queryParameters: {'limit': '1', 'userId': connection.userId},
      );
      if (response.statusCode != 200) return false;
      final data = response.data;
      if (data is Map<String, dynamic>) {
        final total = data['TotalRecordCount'];
        if (total is int) return total > 0;
        final items = data['Items'];
        if (items is List) return items.isNotEmpty;
      }
      return false;
    } catch (e) {
      appLogger.d('${dialect.productName} Live TV probe failed', error: e);
      return false;
    }
  }

  /// Fetch the user's Live TV channel list. Each `BaseItemDto` of type
  /// `TvChannel` is mapped to a [LiveTvChannel].
  Future<List<LiveTvChannel>> fetchLiveTvChannels() async {
    final items = await _safeFetchItemsArray('/LiveTv/Channels', {
      'userId': connection.userId,
      'enableImages': 'true',
      'enableUserData': 'true',
      'sortBy': 'SortName',
      'sortOrder': 'Ascending',
    });
    return items.map(_channelFromJson).toList();
  }

  /// EPG / programs grid. [channelIds] scopes to specific channels (when
  /// empty, the server returns programs across all channels). [beginsAt] /
  /// [endsAt] are epoch seconds and bound the time window — both MediaBrowser
  /// dialects use ISO 8601 strings on the wire. The lower bound is sent as
  /// `minEndDate` (programme still running at window start), not
  /// `minStartDate` (started inside the window), so a currently-airing
  /// programme that began before the window still overlaps it.
  ///
  /// Both dialects omit `Overview` unless `fields` names it; the program
  /// details sheet and the show schedule render [LiveTvProgram.summary]
  /// from this response without a per-item fetch.
  Future<List<LiveTvProgram>> fetchLiveTvPrograms({
    List<String> channelIds = const [],
    int? beginsAt,
    int? endsAt,
  }) async {
    DateTime? toDt(int? epoch) => epoch == null ? null : DateTime.fromMillisecondsSinceEpoch(epoch * 1000, isUtc: true);
    final params = <String, dynamic>{
      'userId': connection.userId,
      'enableImages': 'true',
      'fields': 'Overview',
      'sortBy': 'StartDate',
      'sortOrder': 'Ascending',
      if (channelIds.isNotEmpty) 'channelIds': channelIds.join(','),
      if (beginsAt != null) 'minEndDate': toDt(beginsAt)!.toIso8601String(),
      if (endsAt != null) 'maxStartDate': toDt(endsAt)!.toIso8601String(),
    };
    final items = await _safeFetchItemsArray('/LiveTv/Programs', params);
    return items.map(_programFromJson).toList();
  }

  LiveTvProgram _programFromJson(Map<String, dynamic> json) {
    final id = json['Id'] as String?;

    final tags = json['ImageTags'];
    String? primaryTag;
    if (tags is Map<String, dynamic>) {
      primaryTag = tags['Primary'] as String?;
    }
    final thumbPath = (id != null && primaryTag != null)
        ? _absolutizeImagePath('/Items/${_segment(id)}/Images/Primary?tag=${Uri.encodeComponent(primaryTag)}')
        : null;
    // TimerId is only present while a recording is actually scheduled/running
    // (the server omits it for cancelled timers). SeriesTimerId alone means a
    // series rule exists but skips this airing, so the series key is only
    // stamped when the airing really records — recordingRuleKey drives both
    // the guide's red dot and the Manage action.
    final timerId = json['TimerId'] as String?;
    final seriesTimerId = json['SeriesTimerId'] as String?;
    final recording = timerId != null && timerId.isNotEmpty;
    return LiveTvProgram(
      key: id,
      ratingKey: id,
      // The program id doubles as the recording seed: getSubscriptionTemplate
      // feeds it to /LiveTv/Timers/Defaults?programId=.
      guid: id,
      title: json['Name'] as String? ?? t.liveTv.unknownProgram,
      summary: json['Overview'] as String?,
      type: 'episode',
      year: (json['ProductionYear'] as num?)?.toInt(),
      beginsAt: jellyfinIsoToEpochSeconds(json['StartDate'] as String?),
      endsAt: jellyfinIsoToEpochSeconds(json['EndDate'] as String?),
      grandparentTitle: json['SeriesName'] as String?,
      parentTitle: json['SeasonName'] as String?,
      index: (json['IndexNumber'] as num?)?.toInt(),
      parentIndex: (json['ParentIndexNumber'] as num?)?.toInt(),
      thumb: thumbPath,
      art: null,
      channelIdentifier: json['ChannelId'] as String?,
      channelCallSign: json['ChannelCallSign'] as String? ?? json['ChannelName'] as String?,
      live: json['IsLive'] as bool?,
      premiere: json['IsPremiere'] as bool?,
      subscriptionId: recording ? '$_jfTimerRuleKeyPrefix$timerId' : null,
      grandparentSubscriptionId: recording && seriesTimerId != null && seriesTimerId.isNotEmpty
          ? '$_jfSeriesRuleKeyPrefix$seriesTimerId'
          : null,
      serverId: serverId,
      serverName: serverName,
    );
  }

  LiveTvChannel _channelFromJson(Map<String, dynamic> json) {
    final id = json['Id'] as String? ?? '';
    final name = json['Name'] as String?;
    final number = json['Number'] as String? ?? json['ChannelNumber'] as String?;
    final tags = json['ImageTags'];
    String? primaryTag;
    if (tags is Map<String, dynamic>) {
      primaryTag = tags['Primary'] as String?;
    }
    final thumbPath = primaryTag != null
        ? _absolutizeImagePath('/Items/${_segment(id)}/Images/Primary?tag=${Uri.encodeComponent(primaryTag)}')
        : null;
    return LiveTvChannel(
      key: id,
      identifier: id,
      callSign: json['CallSign'] as String?,
      title: name,
      thumb: thumbPath,
      art: null,
      number: number,
      hd: false,
      lineup: null,
      slug: null,
      drm: null,
      serverId: serverId,
      serverName: serverName,
    );
  }

  /// Release a live stream that the PlaybackInfo negotiation opened
  /// (`AutoOpenLiveStream`) but no playback session will ever stop-report.
  /// Without it the server's consumer count never drops and the tuner slot
  /// leaks until an idle timeout (#2198). The server wants `liveStreamId` in
  /// the query string (400 when in the body) and answers 204. The close
  /// queues behind every open on the server's live-stream lock, hence the
  /// tune budget. Best-effort: a failure only defers to the server's own
  /// reclaim.
  Future<void> _closeLiveStream(String liveStreamId) async {
    try {
      final response = await _http.post(
        '/LiveStreams/Close',
        queryParameters: {'liveStreamId': liveStreamId},
        timeout: MediaServerTimeouts.tuneTransport,
      );
      throwIfHttpError(response);
    } catch (error, stackTrace) {
      appLogger.w('Failed to close a ${dialect.productName} live stream', error: error, stackTrace: stackTrace);
    }
  }

  /// Kill the transcode a never-adopted live session may already have
  /// started, leaving its live stream to [_closeLiveStream]. The server's
  /// `KillTranscodingJobs` does not touch the stream, whereas a job left to
  /// its idle timer closes the stream on its own — a second release once the
  /// caller closes it too. Best-effort, like the close.
  Future<void> _stopActiveEncodings(String playSessionId) async {
    try {
      final response = await _http.delete(
        '/Videos/ActiveEncodings',
        queryParameters: {'deviceId': connection.deviceId, 'playSessionId': playSessionId},
      );
      throwIfHttpError(response);
    } catch (error, stackTrace) {
      appLogger.w('Failed to stop a ${dialect.productName} live transcode', error: error, stackTrace: stackTrace);
    }
  }

  @override
  LiveTvSupport get liveTv => _JellyfinLiveTvSupport(this as JellyfinClient);
}

/// Adapter from [LiveTvSupport] to MediaBrowser channel/program helpers.
class _JellyfinLiveTvSupport implements LiveTvSupport {
  final JellyfinClient _client;
  _JellyfinLiveTvSupport(this._client);

  @override
  LiveTvDvrSupport? get dvr => _JellyfinLiveTvDvrSupport(_client);

  @override
  Future<bool> isAvailable() => _client.hasLiveTv();

  @override
  Future<List<LiveTvChannel>> fetchChannels({String? lineup}) => _client.fetchLiveTvChannels();

  @override
  Future<List<LiveTvProgram>> fetchSchedule({DateTime? from, DateTime? to}) {
    int? toEpoch(DateTime? dt) => dt == null ? null : dt.millisecondsSinceEpoch ~/ 1000;
    return _client.fetchLiveTvPrograms(beginsAt: toEpoch(from), endsAt: toEpoch(to));
  }

  /// Negotiate a stream URL + session identity for [channelKey].
  /// Jellyfin-only: Plex live URLs are only valid after a tune, so the shared
  /// entry point is [startPlayback].
  ///
  /// The server yields one of three outcomes, taken in this order:
  ///
  /// - **DirectPlay**: no `TranscodingUrl`; the client streams the source
  ///   through `/Videos/{id}/stream.{container}?Static=true`. Granted when the
  ///   source matches a `DirectPlayProfiles` entry and fits under the ceiling
  ///   this negotiation sends, which the server checks itself — a capped preset
  ///   is a ceiling, not a request to re-encode, so direct play is asked for on
  ///   every preset and the server makes the call (#2306).
  /// - **Transcode**: an HLS `TranscodingUrl`, capped by the preset's
  ///   bitrate when one is set. That is what a source above the ceiling comes
  ///   back with, and what [forceTranscode] recovery asks for outright.
  ///   Jellyfin answers every non-direct-play decision this way, its
  ///   direct-stream (remux) decisions included.
  /// - **DirectStream**: Emby's answer for a source it will only direct
  ///   stream — every HDHomeRun tuner, tvheadend's emulation included
  ///   (#2411): `SupportsDirectStream` without `SupportsDirectPlay`, and no
  ///   `TranscodingUrl`. It is served by the same static URL as direct play,
  ///   which is what Emby's own web client builds for it.
  ///
  /// The caller waits [MediaServerTimeouts.tune] for the negotiation; the
  /// request itself runs on. The server opens the tuner whether or not the
  /// client is still connected, so an answer that arrives after the caller
  /// gave up is closed here instead of being dropped (#2394).
  Future<LiveTvStreamResolution?> _resolveStreamUrl(
    String channelKey, {
    required TranscodeQualityPreset quality,
    bool forceTranscode = false,
  }) async {
    final wantsDirect = !forceTranscode;
    final Map<String, dynamic> info;
    try {
      info = await _client
          .getPlaybackInfo(
            channelKey,
            isLiveTv: true,
            // A posted MediaBrowser DeviceProfile defaults an omitted
            // MaxStreamingBitrate to 8 Mbps. Keep Original on Plezy's normal
            // 100 Mbps negotiation ceiling: it stays above the server's 40 Mbps
            // unknown-live estimate without inheriting that implicit 8 Mbps cap.
            maxStreamingBitrate: quality.isOriginal ? 100_000_000 : (quality.videoBitrateKbps ?? 100_000) * 1000,
            autoOpenLiveStream: true,
            enableDirectPlay: wantsDirect,
            enableDirectStream: wantsDirect,
            enableTranscoding: true,
            allowVideoStreamCopy: true,
            allowAudioStreamCopy: true,
          )
          .timeoutReleasingLate(
            MediaServerTimeouts.tune,
            operation: '${_client.dialect.productName} Live TV tune',
            releaseLate: _releaseLateNegotiation,
          );
    } on TimeoutException catch (error) {
      // The failure the transport used to raise at this deadline, so the
      // player's handling is unchanged.
      throw MediaServerHttpException.from(error);
    }
    final sources = info['MediaSources'] as List;
    if (sources.isEmpty) return null;
    final firstSource = sources.first;
    if (firstSource is! Map<String, dynamic>) {
      throw PlaybackException(
        t.liveTv.invalidPlaybackData(product: _client.dialect.productName),
        reason: PlaybackFailureReason.invalidPlaybackData,
      );
    }
    final source = firstSource;

    String? nonEmptyString(dynamic raw) => raw is String && raw.isNotEmpty ? raw : null;

    var playSessionId = nonEmptyString(info['PlaySessionId']);
    var mediaSourceId = nonEmptyString(source['Id']);
    final liveStreamId = _openedLiveStreamId(source);

    final container = nonEmptyString(source['Container']);
    LiveTvStreamResolution directResolution(String container, String playMethod) {
      // The server-proxied direct URL jellyfin-web builds (raw tuner `Path`
      // needs client-side reachability probing, so it is deliberately not
      // used). No PlaySessionId in the URL — it travels in the heartbeats.
      final query = <String, String>{
        'Static': 'true',
        'MediaSourceId': ?mediaSourceId,
        'LiveStreamId': ?liveStreamId,
        'DeviceId': _client.connection.deviceId,
      };
      final directPath = Uri(
        path: '/Videos/${_segment(channelKey)}/stream.$container',
        queryParameters: query,
      ).toString();
      return LiveTvStreamResolution(
        url: _client._withApiKey(directPath),
        playSessionId: playSessionId,
        mediaSourceId: mediaSourceId,
        liveStreamId: liveStreamId,
        playMethod: playMethod,
      );
    }

    if (wantsDirect && container != null && source['SupportsDirectPlay'] == true) {
      return directResolution(container, 'DirectPlay');
    }

    final rawUrl = nonEmptyString(source['TranscodingUrl']);
    final rawUri = rawUrl == null ? null : Uri.tryParse(rawUrl);
    if (rawUrl != null && rawUri != null && rawUri.path.toLowerCase().endsWith('.m3u8')) {
      final url = _client._withApiKey(rawUrl);
      final query = Uri.tryParse(url)?.queryParameters;
      playSessionId ??= query?['PlaySessionId'];
      mediaSourceId ??= query?['MediaSourceId'];
      return LiveTvStreamResolution(
        url: url,
        playSessionId: playSessionId,
        mediaSourceId: mediaSourceId,
        liveStreamId: liveStreamId,
        playMethod: 'Transcode',
      );
    }

    if (wantsDirect && container != null && source['SupportsDirectStream'] == true) {
      return directResolution(container, 'DirectStream');
    }

    appLogger.w('${_client.dialect.productName} Live TV negotiation returned neither a direct nor an HLS stream');
    // AutoOpenLiveStream already opened the tuner; bailing without a
    // session means no stop report will ever release it.
    if (liveStreamId != null) {
      unawaited(_client._closeLiveStream(liveStreamId));
    }
    return null;
  }

  /// The live stream a negotiation opened: named on the source, or failing
  /// that in its transcode URL.
  static String? _openedLiveStreamId(Map<String, dynamic> source) {
    final named = source['LiveStreamId'];
    if (named is String && named.isNotEmpty) return named;
    final transcodingUrl = source['TranscodingUrl'];
    if (transcodingUrl is! String) return null;
    final fromUrl = Uri.tryParse(transcodingUrl)?.queryParameters['LiveStreamId'];
    return fromUrl == null || fromUrl.isEmpty ? null : fromUrl;
  }

  /// Close what a negotiation opened after its caller stopped waiting:
  /// nothing will ever play or stop-report it.
  Future<void> _releaseLateNegotiation(Map<String, dynamic> info) async {
    final source = (info['MediaSources'] as List).firstOrNull;
    final liveStreamId = source is Map<String, dynamic> ? _openedLiveStreamId(source) : null;
    if (liveStreamId == null) return;
    appLogger.i('${_client.dialect.productName} Live TV tune answered after its caller gave up; closing its stream');
    await _client._closeLiveStream(liveStreamId);
  }

  @override
  Future<LiveTvPlaybackSession?> startPlayback(
    String channelKey, {
    String? dvrKey,
    TranscodeQualityPreset quality = TranscodeQualityPreset.original,
    bool forceTranscode = false,
  }) async {
    final resolution = await _resolveStreamUrl(channelKey, quality: quality, forceTranscode: forceTranscode);
    if (resolution == null) return null;
    return _JellyfinLiveTvPlaybackSession(_client, channelKey, quality, resolution);
  }

  /// SharedPreferences key for the locally-persisted favorite-channel list.
  /// Keyed by the compound connection id (`{machineId}/{userId}`) so users on
  /// the same MediaBrowser server don't share favorites.
  // Keep the legacy prefix: the connection id isolates both dialects, and changing it would lose Jellyfin ordering.
  String get _favoritesPrefsKey => 'jellyfin_fav_channels:${_client.connection.id}';

  /// Legacy bare-machineId key, kept for one-shot migration.
  String get _legacyFavoritesPrefsKey => 'jellyfin_fav_channels:${_client.serverId}';

  @override
  Future<String> buildFavoriteChannelSource({String? lineup}) async => 'server://${_client.serverId}/jellyfin';

  @override
  String get favoriteStoreKey => 'jellyfin:${_client.connection.id}';

  @override
  FavoriteChannelPersistenceMode get favoritePersistenceMode => FavoriteChannelPersistenceMode.serverSlice;

  Future<List<FavoriteChannel>> _readPersistedFavoriteChannels({bool migrate = true, void Function()? checkCurrent}) =>
      _client._favoritesRepository.read(
        key: _favoritesPrefsKey,
        legacyKey: _legacyFavoritesPrefsKey,
        migrate: migrate,
        checkCurrent: checkCurrent,
      );

  /// Local list is the source of truth (preserves order + display fields).
  /// Server-side `IsFavorite` is mirrored on writes via [setFavoriteChannels].
  @override
  Future<List<FavoriteChannel>> fetchFavoriteChannels({bool migrate = true, void Function()? checkCurrent}) =>
      _readPersistedFavoriteChannels(migrate: migrate, checkCurrent: checkCurrent);

  @override
  Future<void> setFavoriteChannels(List<FavoriteChannel> channels, {void Function()? checkCurrent}) async {
    checkCurrent?.call();
    final previous = await _readPersistedFavoriteChannels(checkCurrent: checkCurrent);
    final previousIds = previous.map((channel) => channel.id).toSet();
    final requestedIds = channels.map((channel) => channel.id).toSet();
    final confirmedIds = {...previousIds};
    Object? firstError;
    StackTrace? firstStackTrace;

    Future<void> applyMutation(String id, bool isFavorite) async {
      checkCurrent?.call();
      try {
        await _client._setItemFavorite(id, isFavorite);
        if (isFavorite) {
          confirmedIds.add(id);
        } else {
          confirmedIds.remove(id);
        }
      } catch (error, stackTrace) {
        firstError ??= error;
        firstStackTrace ??= stackTrace;
        appLogger.w(
          'Failed to update a ${_client.dialect.productName} favorite channel',
          error: error,
          stackTrace: stackTrace,
        );
      }
    }

    for (final id in requestedIds.difference(previousIds)) {
      await applyMutation(id, true);
    }
    for (final id in previousIds.difference(requestedIds)) {
      await applyMutation(id, false);
    }

    final confirmed = <FavoriteChannel>[
      for (final channel in channels)
        if (confirmedIds.contains(channel.id)) channel,
      for (final channel in previous)
        if (!requestedIds.contains(channel.id) && confirmedIds.contains(channel.id)) channel,
    ];
    checkCurrent?.call();
    await _client._favoritesRepository.write(_favoritesPrefsKey, confirmed, checkCurrent: checkCurrent);

    if (firstError != null) {
      Error.throwWithStackTrace(firstError!, firstStackTrace!);
    }
  }
}

/// A MediaBrowser live playback session: one negotiated stream URL — direct
/// play, direct stream, or HLS transcode — plus `/Sessions/Playing*`
/// heartbeats via [JellyfinLiveSessionTracker]. No program-scoped session and
/// no time-shift.
class _JellyfinLiveTvPlaybackSession implements LiveTvPlaybackSession {
  final JellyfinClient _client;
  final String _channelKey;
  final TranscodeQualityPreset _quality;
  final String _url;
  final String? _playMethod;
  final String? _playSessionId;
  final String? _liveStreamId;
  final JellyfinLiveSessionTracker _tracker;

  _JellyfinLiveTvPlaybackSession(this._client, this._channelKey, this._quality, LiveTvStreamResolution resolution)
    : _url = resolution.url,
      _playMethod = resolution.playMethod,
      _playSessionId = resolution.playSessionId,
      _liveStreamId = resolution.liveStreamId,
      _tracker = JellyfinLiveSessionTracker(
        playSessionId: resolution.playSessionId,
        mediaSourceId: resolution.mediaSourceId,
        liveStreamId: resolution.liveStreamId,
        playMethod: resolution.playMethod,
      );

  @override
  LiveProgramInfo get program => LiveProgramInfo.none;

  @override
  LiveTvBackgroundPolicy get backgroundPolicy => LiveTvBackgroundPolicy.stopAndExit;

  @override
  CaptureBuffer? get captureBuffer => null;

  /// Intentionally unsupported: the session plays one URL negotiated at
  /// start, so there is no rebuild through which a server-side subtitle
  /// selection could be delivered. Jellyfin's live transcode profile decides
  /// subtitle handling on its own.
  @override
  List<MediaSubtitleTrack> get subtitleTracks => const [];

  @override
  bool get canTimeShift => false;

  @override
  Future<String?> streamUrlAt({int? offsetSeconds, MediaSubtitleTrack? subtitleTrack}) async =>
      offsetSeconds == null && subtitleTrack == null ? _url : null;

  @override
  Future<LiveTimelineUpdate?> reportTimeline({
    required String state,
    required int positionMs,
    required int durationMs,
  }) async {
    await _tracker.report(
      client: _client,
      itemId: _channelKey,
      state: state,
      position: Duration(milliseconds: positionMs),
      duration: Duration(milliseconds: durationMs),
    );
    return null;
  }

  /// Stops the transcode the player may already have started, then closes the
  /// live stream — never a stop report. The server only lets a stop report
  /// close a stream no other session is playing (10.11+), so on a tuner shared
  /// with another viewer it released nothing (#2394); it also cleared the
  /// device's now-playing entry while the previous channel was still playing.
  @override
  Future<void> discard() async {
    final playSessionId = _playSessionId;
    if (_playMethod == 'Transcode' && playSessionId != null) {
      await _client._stopActiveEncodings(playSessionId);
    }
    final liveStreamId = _liveStreamId;
    if (liveStreamId != null) await _client._closeLiveStream(liveStreamId);
  }

  /// A transcode session returns itself so its negotiated HLS URL is
  /// re-opened — the server rebuilds the transcode job for the same
  /// PlaySessionId. A direct session (direct play or direct stream) asked to
  /// drop [directStream] re-negotiates a forced transcode instead: that
  /// negotiation opens its own live stream, and the player adopts the
  /// replacement without ever stop-reporting this session, so the old stream
  /// is released here. On a failed re-negotiation this session stays current
  /// and is stop-reported by the normal teardown, which also closes its
  /// stream. [directStreamAudio] has no server-side lever beyond the transcode
  /// fallback and is ignored.
  @override
  Future<LiveTvPlaybackSession?> recover({required bool directStream, required bool directStreamAudio}) async {
    if (_playMethod == 'Transcode' || directStream) return this;
    final replacement = await _JellyfinLiveTvSupport(
      _client,
    )._resolveStreamUrl(_channelKey, quality: _quality, forceTranscode: true);
    if (replacement == null) return null;
    final liveStreamId = _liveStreamId;
    if (liveStreamId != null) {
      unawaited(_client._closeLiveStream(liveStreamId));
    }
    return _JellyfinLiveTvPlaybackSession(_client, _channelKey, _quality, replacement);
  }
}
