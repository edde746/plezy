import XCTest

/// What mpv takes from the device settings as the player starts, read back from mpv through the player's probe
/// `player.engine` (its `<property>=<value>` fields): `msg-level` and `volume-max` from the debug logging and maximum
/// volume settings, `avfoundation-osd-video-res` from the subtitle render resolution, `audio-exclusive` (on iOS and
/// tvOS, never the Mac's hog mode), the bundled subtitle font, styled subtitles on, the subtitle margins and style, the
/// hardware decoding setting, the read-ahead cache, deinterlacing, and the user's mpv.conf after all of them.
/// `PLEZY_MEDIA_URL` (TEST_ENV MEDIA_URL=…) is the video; else the test Jellyfin's `testVideo`.
final class EngineStartupTests: PlezyUITestCase {
    private var mediaUrl: String {
        ProcessInfo.processInfo.environment["PLEZY_MEDIA_URL"] ?? Self.testVideo
    }

    #if os(macOS)
    private let exclusive = "audio-exclusive=no"
    #else
    private let exclusive = "audio-exclusive=yes"
    #endif

    /// The ASS override setting's default, No, reaches mpv as `yes`: the file's styling as drawn under `no`, with
    /// `sub-pos` moving its bottom lines above the controls.
    func testDefaultSettings() {
        play(settings: [], shows: [
            "msg-level=all=error", "volume-max=100.", "avfoundation-osd-video-res=no", exclusive,
            "sub-use-margins=yes", "sub-font=Go Noto Current-Regular", "sub-ass=yes", "deinterlace=no",
            "sub-bold=no", "sub-ass-override=yes", "demuxer-max-bytes=157286400",
        ])
    }

    func testChangedSettings() {
        play(settings: [
            "enable_debug_logging=true", "subtitle_render_resolution=video", "max_volume=150", "subtitle_use_margins=false",
            "enable_hardware_decoding=false", "playback.cacheSizeMegabytes=64", "deinterlace_mode=video",
            "subtitle_font_size=55", "subtitle_text_color=#FFEE00", "subtitle_bold=true", "subtitle_italic=true",
            "sub_ass_override=strip",
        ], shows: [
            "msg-level=all=debug,ffmpeg/video=warn", "volume-max=150.", "avfoundation-osd-video-res=yes", exclusive,
            "sub-use-margins=no", "hwdec-option=no ", "deinterlace=auto", "sub-font-size=55", "sub-bold=yes", "sub-italic=yes",
            "sub-ass-override=strip", "sub-color=#FFFFEE00", "demuxer-max-bytes=67108864",
        ])
    }

    /// The platform's output options as mpv took them (the probe's `<name>-option=` fields): the AVFoundation video
    /// output with its own subtitle layer, hardware decoding for every codec with a software fallback, `keep-open`, and
    /// per platform the audio outputs (`ao`), the host clock (Apple TV, Mac), each file's `hwdec` (VideoToolbox, `no` in
    /// a simulator) and on the Mac `ytdl` off.
    func testPlatformOutputOptions() {
        var fields = [
            "vo-option=avfoundation", "hwdec-codecs-option=all", "hwdec-software-fallback-option=yes", "keep-open-option=yes",
        ]
        #if targetEnvironment(simulator)
        fields.append("hwdec-option=no ")
        #else
        fields.append("hwdec-option=videotoolbox ")
        #endif
        #if os(macOS)
        fields += ["ao-option=coreaudio,avfoundation ", "avfoundation-presentation-option=host", "ytdl-option=no"]
        #elseif os(tvOS)
        fields.append("avfoundation-presentation-option=host")
        if #available(tvOS 26, *) { fields.append("ao-option=spatial") }
        #else
        if #available(iOS 26, *) {
            fields.append("ao-option=spatial,avfoundation,audiounit ")
        } else {
            fields.append("ao-option=avfoundation,audiounit ")
        }
        #endif
        play(settings: [], shows: fields)
    }

    /// The user's mpv.conf comes after the app's own values: its line wins over the subtitle size setting the app writes
    /// as each video opens. The margins are on once that style is written.
    func testTheUsersMpvConfigComesLast() {
        play(settings: ["subtitle_font_size=55", "mpv_config_text=sub-font-size=70"], shows: ["sub-use-margins=yes", "sub-font-size=70"])
    }

    /// The user's mpv.conf as mpv reads a config file: a flag, an inline comment, repeated shader lines, and profiles
    /// whose options stay out of the global ones. On the Mac a profile applies while its `profile-cond` holds; iOS' and
    /// tvOS' libmpv has no Lua to evaluate one, so there it never applies.
    func testTheUsersMpvConfigIsReadAsMpvReadsIt() {
        let conf = [
            "deband=no",
            "deband-iterations=4 # strong",
            "no-sub-visibility",
            "glsl-shader=\"/nonexistent/conf shader.hook\"",
            "glsl-shader=/nonexistent/conf-shader.glsl",
            "",
            "[Video]",
            "profile-cond=get(\"video-format\", \"\") ~= \"\"",
            "profile-restore=copy",
            "deband=yes",
            "",
            "[Never]",
            "profile-cond=false",
            "deband-grain=7",
        ].joined(separator: "\\n") // The dev setting's line breaks: a launch argument loses real ones.
        #if os(macOS)
        let deband = "deband=yes"
        #else
        let deband = "deband=no"
        #endif
        play(settings: ["mpv_config_text=\(conf)"], shows: [
            deband, "deband-iterations=4", "sub-visibility=no", "deband-grain=32.000000",
            "glsl-shaders=/nonexistent/conf shader.hook:/nonexistent/conf-shader.glsl",
        ])
    }

    /// A line of the user's mpv.conf that mpv refuses leaves the app's value: here the volume's top, which the volume
    /// stays within.
    func testARefusedLineOfTheUsersMpvConfigLeavesTheAppsValue() {
        play(settings: ["max_volume=150", "mpv_config_text=volume-max=-1"], shows: ["volume-max=150."])
    }

    /// A link's own user:password reaches a server that asks for it: a load without headers of its own (a link's) sends
    /// no empty header line, which would end the request before the password.
    func testALinksPasswordReachesItsServer() throws {
        let video = try XCTUnwrap(URLComponents(string: Self.testVideo))
        guard let proxy = ServerProxy(upstream: try XCTUnwrap(URL(string: Self.testJellyfin))) else {
            return fail("no proxy in front of the server")
        }
        addTeardownBlock { proxy.stop() }
        proxy.requireAuthorization("Basic dXNlcjpzZWNyZXQ=")
        var link = try XCTUnwrap(URLComponents(string: proxy.url))
        link.user = "user"
        link.password = "secret"
        link.path = video.path
        link.query = video.query
        launchDev(arguments: ["--url", try XCTUnwrap(link.string)])
        let probe = require("player.engine", timeout: 60, "the player's engine probe")
        var value = ""
        let played = waitUntil(60) {
            value = text(probe)
            let position = value.split(separator: " ").first { $0.hasPrefix("position=") }
            return position.flatMap { Double($0.dropFirst("position=".count)) }.map { $0 >= 2 } ?? false
        }
        shot("link with a password")
        XCTAssertFalse(element("player.error").exists, "the player shows an error")
        XCTAssertTrue(played, "the link never played: \(value)")
    }

    /// Plays the video with `settings`: the engine probe shows each of `fields` once mpv has opened it and taken the
    /// values that come after (the playback's subtitle style, a profile's options). Read by the element's own label: a
    /// value, and on the Mac a snapshot's label too, ends at 512 characters.
    private func play(settings: [String], shows fields: [String]) {
        launchDev(settings: settings, arguments: ["--url", mediaUrl])
        let probe = require("player.engine", timeout: 60, "the player's engine probe")
        var value = ""
        let started = waitUntil(60) {
            value = text(probe)
            return value.contains("ao=") && !value.contains("ao=none") && !value.contains("sub-use-margins=none")
        }
        guard started else { return fail("the video never started: \(value)") }
        _ = waitUntil(20) {
            value = text(probe)
            return fields.allSatisfy(value.contains)
        }
        let report = XCTAttachment(string: value)
        report.name = "engine \(settings.joined(separator: " "))"
        report.lifetime = .keepAlways
        add(report)
        for field in fields {
            XCTAssertTrue(value.contains(field), "\(field) in \(value)")
        }
    }
}
