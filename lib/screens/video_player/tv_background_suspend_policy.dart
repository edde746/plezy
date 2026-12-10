import '../../media/live_tv_support.dart';

/// Whether backgrounding may release the native video pipeline after its
/// grace period.
///
/// Retained live sessions stay paused with their player open because stopping
/// one would discard its capture buffer and time-shift position.
bool shouldSuspendPlayerForTvBackground({
  required bool isAndroid,
  required bool isTv,
  required bool isLive,
  required bool alreadySuspended,
}) {
  return isAndroid && isTv && !isLive && !alreadySuspended;
}

/// Whether returning to the app should leave the player instead of reopening
/// the item in place.
///
/// Only a standing suspend qualifies: it has already released the stream and
/// reported the session stopped, so leaving writes no further progress. A
/// return inside the grace period finds the player still paused in place and
/// resumes as usual, whatever the setting says.
bool shouldExitPlayerAfterTvBackgroundSuspend({required bool suspended, required bool exitAfterStandby}) {
  return suspended && exitAfterStandby;
}

/// Whether the current TV live session must be closed before suspension.
bool shouldStopLiveSessionForTvBackground({required bool isTv, required LiveTvBackgroundPolicy? policy}) {
  return isTv && policy == LiveTvBackgroundPolicy.stopAndExit;
}
