import SwiftUI
import PlezyKit

#if os(iOS)
/// The iOS and iPadOS controls (see `PlayerOverlay`). An iPad's pointer resting on them keeps them up
/// (`controlRegion`). A swipe up on the bottom bar opens the chapters (else the queue) as a tap on its button does
/// (`ContentStripSwipe`: past half its 150 pt reach or flung faster than 200 pt/s; a mostly sideways drag is none of it,
/// nor is any that began on the timeline, a scrub).
struct TouchControls: View {
    let playback: PlayerModel
    let state: PlayerUiState
    /// The text size asked for: the bottom bar's title and times grow to it.
    let textSize: DynamicTypeSize
    /// An error takes the middle (`PlayerOverlay`): no transport, no bottom bar.
    let centreAlone: Bool
    /// Picture in picture runs: close and its button alone, up all along; no menus, transport or bottom bar.
    let pictureInPicture: Bool
    /// A card takes the centre transport's place (`PlayerOverlay`): no transport.
    let transportHidden: Bool
    let onControlsTop: (CGFloat) -> Void
    /// The trailing edge of the title lines and the top of the timeline in global coordinates, as they lay out: the
    /// corner goes between the two where it fits (`PlayerOverlay`).
    let onTitleTrailing: (CGFloat) -> Void
    let onTimelineTop: (CGFloat) -> Void
    /// How far the top bar's leading group of buttons reaches from the overlay's leading side, and its trailing group
    /// from the trailing side, as they lay out: the messages at the top go between the two where they fit
    /// (`PlayerOverlay`).
    let onTopRowLeading: (CGFloat) -> Void
    let onTopRowTrailing: (CGFloat) -> Void
    /// The centre transport's frame in global coordinates, as it lays out; nil once it is gone.
    let onTransport: (CGRect?) -> Void

    /// The top of the bottom bar (the title lines'), global, as it last laid out: how far the scrim's bottom edge
    /// reaches (`PlayerScrim`).
    @State private var titleTop: CGFloat?
    /// The timeline's capsule in global coordinates, as it last laid out: a drag from it scrubs (`listSwipe`).
    @State private var timelineFrame = CGRect.zero
    @Environment(\.verticalSizeClass) private var heightClass
    @Environment(\.cornerHousing) private var housing

    /// An iPhone on its side: the system's menus (options, speed, the tracks) run down from the top bar as far as the
    /// screen goes, over the timeline's capsule, which steps aside while one is open.
    private var menuOverTimeline: Bool {
        heightClass == .compact && state.menu?.isNativeMenu == true
    }

    var body: some View {
        let store = playback.store
        let bottomBar = !centreAlone && !pictureInPicture && state.hasFirstFrame
        if state.controlsVisible || pictureInPicture {
            ZStack {
                PlayerScrim(titleTop: bottomBar ? titleTop : nil)
                VStack(spacing: 0) {
                    HStack(alignment: .top, spacing: 12) {
                        HStack(spacing: 0) {
                            PlayerIconButton(systemImage: "xmark", label: T.shared.nav.player.close, id: "player.back") {
                                store.dispatch(command: PlayerCommandClose.shared)
                            }
                            // Over the error, close alone (`showsPlaybackControls`): nothing to act on but the error.
                            if state.showsPlaybackControls {
                                PictureInPictureButton(pictureInPicture: playback.surface.pictureInPicture)
                                if !pictureInPicture {
                                    CastButton(look: .player, id: "player.cast")
                                }
                            }
                        }
                        .playerGlass(in: Capsule())
                        .onGeometryChange(for: CGFloat?.self) { proxy in
                            proxy.bounds(of: .named(PlayerOverlay.space)).map { proxy.size.width - $0.minX }
                        } action: { if let reach = $0 { onTopRowLeading(reach) } }
                        Spacer(minLength: 0)
                        HStack(alignment: .top, spacing: 12) {
                            if state.mode == .live && !pictureInPicture {
                                LiveBadge().frame(height: PlayerMetrics.button)
                            }
                            if state.showsPlaybackControls && !pictureInPicture {
                                PlayerWatchIndicator(state: state, store: store)
                                PlayerMenuBar(playback: playback, state: state)
                                    .playerGlass(in: Capsule())
                            }
                        }
                        .onGeometryChange(for: CGFloat?.self) { proxy in
                            proxy.bounds(of: .named(PlayerOverlay.space)).map(\.maxX)
                        } action: { if let reach = $0 { onTopRowTrailing(reach) } }
                    }
                    // The capsules' glass, one row of it.
                    .glassGroup(spacing: 12)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("player.bar.top")
                    .controlRegion(store)
                    .playbackInfoObstacle()
                    .padding(.leading, housing.topLeading)
                    .padding(.trailing, housing.topTrailing)
                    Spacer(minLength: 0)
                    if bottomBar {
                        VStack(alignment: .leading, spacing: 10) {
                            VStack(alignment: .leading, spacing: 10) {
                                PlayerTitle(state: state)
                            }
                            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).maxX } action: { onTitleTrailing($0) }
                            // Live without a window: no timeline row and no label in its place (the top bar's LIVE).
                            Group {
                                if !state.showsTimeline {
                                    Color.clear.frame(height: 0)
                                } else {
                                    TimelineRow(state: state, timeline: playback.timeline, store: store)
                                        .padding(.horizontal, 18)
                                        .frame(minHeight: 44)
                                        .playerGlass(in: Capsule())
                                        .scrubBubbleGlass()
                                        .opacity(menuOverTimeline ? 0 : 1)
                                        .animation(.easeOut(duration: 0.2), value: menuOverTimeline)
                                }
                            }
                            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: {
                                timelineFrame = $0
                                onTimelineTop($0.minY)
                            }
                        }
                        // The text size asked for, past the overlay's hold (`PlayerOverlay`): two lines of text and the
                        // timeline's, the times above it where they don't fit beside it (`TimelineRow`).
                        .dynamicTypeSize(textSize)
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("player.bar.bottom")
                        .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: {
                            titleTop = $0
                            onControlsTop($0)
                        }
                        .controlRegion(store)
                        .playbackInfoObstacle()
                        .padding(.leading, housing.bottomLeading)
                        .padding(.trailing, housing.bottomTrailing)
                        .contentShape(Rectangle())
                        .simultaneousGesture(listSwipe, including: listMenu == nil ? .subviews : .all)
                        // The timeline moves as the video plays: followed while this bar shows it.
                        .task { await playback.timeline.observe() }
                    }
                }
                .padding(.horizontal, PlayerMetrics.edge)
                .padding(.vertical, PlayerMetrics.barInset)
                if !centreAlone && !pictureInPicture && !transportHidden && state.hasFirstFrame {
                    CentreTransport(playback: playback, state: state, onFrame: onTransport)
                        .controlRegion(store)
                        .playbackInfoObstacle()
                }
            }
            // The timeline's preview over the centre transport too.
            .scrubBubble()
            .transition(.opacity)
        }
    }
}

/// A sensor housing in a corner of the screen that the safe area gives as a whole edge: iOS 27.1 gives the camera in a
/// corner of the iPhone Duo's cover, its vertical bar off for the player (`verticalBarDisabled`), as an 82 pt safe area
/// across the top or bottom edge, whichever the corner is on. The bar along that edge stays where it is without the
/// housing (`PlayerScreen`) and keeps clear of it at the corner's side instead, by the corner's width; the other bar
/// doesn't move. Each width is that of a corner (`containerCornerInsets`) reaching as far in as its edge's safe area,
/// zero elsewhere: the rounded corners of an iPad's screen reach less far than its safe area, an iPhone's none.
struct CornerHousing: Equatable {
    var topLeading: CGFloat = 0
    var topTrailing: CGFloat = 0
    var bottomLeading: CGFloat = 0
    var bottomTrailing: CGFloat = 0

    var onBottom: Bool { bottomLeading > 0 || bottomTrailing > 0 }

    init() {}

    init(_ proxy: GeometryProxy) {
        guard #available(iOS 26.0, *) else { return }
        let safeArea = proxy.safeAreaInsets
        let corners = proxy.containerCornerInsets
        func width(_ corner: CGSize, edge: CGFloat) -> CGFloat { edge > 0 && corner.height >= edge ? corner.width : 0 }
        topLeading = width(corners.topLeading, edge: safeArea.top)
        topTrailing = width(corners.topTrailing, edge: safeArea.top)
        bottomLeading = width(corners.bottomLeading, edge: safeArea.bottom)
        bottomTrailing = width(corners.bottomTrailing, edge: safeArea.bottom)
    }
}

extension EnvironmentValues {
    /// The player's corner housing (`CornerHousing`), as `PlayerScreen` last measured it.
    @Entry var cornerHousing = CornerHousing()
}

private extension TouchControls {
    /// What a swipe up on the bottom bar opens: the chapters, else the queue; nil without either.
    var listMenu: PlayerMenu? {
        !state.chapters.isEmpty ? .chapters : !state.queue.isEmpty ? .queue : nil
    }

    /// The swipe up that opens `listMenu` (`ContentStripSwipe`), from beside or above the timeline.
    var listSwipe: some Gesture {
        DragGesture(minimumDistance: 20, coordinateSpace: .global)
            .onEnded { drag in
                let dy = drag.translation.height
                guard let menu = listMenu, !timelineFrame.contains(drag.startLocation), abs(dy) > abs(drag.translation.width) * 1.5 else { return }
                // The velocity over the drag's last moment, as SwiftUI predicts the end a quarter second on.
                let velocity = Float((drag.predictedEndTranslation.height - dy) * 4)
                let rule = ContentStripSwipe.shared
                if rule.opens(progress: rule.drag(progress: 0, dy: Float(dy)), velocity: velocity) {
                    playback.store.dispatch(command: PlayerCommandOpenMenu(menu: menu))
                }
            }
    }
}

/// The transport (`PlayerTransport`) in the middle of the video, as the system player has it, each button on its own
/// glass, the episode buttons a size smaller than the seek buttons. While the store loads, the spinner is in
/// play/pause, where it would otherwise sit behind the button.
private struct CentreTransport: View {
    let playback: PlayerModel
    let state: PlayerUiState
    /// The row's frame in global coordinates, as it lays out, nil once it is gone: the up-next card and the messages at
    /// the top keep clear of it.
    let onFrame: (CGRect?) -> Void

    @Environment(\.horizontalSizeClass) private var widthClass
    @Environment(\.verticalSizeClass) private var heightClass

    var body: some View {
        PlayerTransport(playback: playback, state: state, spacing: spacing, loading: state.centre is PlayerCentreLoading)
            // The buttons' glass, one row of it.
            .glassGroup(spacing: spacing)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("player.transport")
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { onFrame($0) }
            .onDisappear { onFrame(nil) }
    }

    /// The system player's 36 pt between three buttons, and between five on an iPad's full screen (regular width and
    /// height); 16 pt between five elsewhere: 336 pt in all, within the 16 pt margins of a 375 pt iPhone in portrait,
    /// and in landscape leaving up next room beside them.
    private var spacing: CGFloat {
        state.episodes == nil || (widthClass == .regular && heightClass == .regular) ? 36 : 16
    }
}
#endif
