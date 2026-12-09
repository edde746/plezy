import XCTest

/// What mpv takes from the device settings as the player starts, read back from mpv through the player's probe
/// `player.engine` (its `<property>=<value>` fields): `msg-level` and `volume-max` from the debug logging and maximum
/// volume settings, `avfoundation-osd-video-res` from the subtitle render resolution, `audio-exclusive` (on iOS and
/// tvOS, never the Mac's hog mode), the bundled subtitle font, styled subtitles on, the subtitle margins and style, the
/// hardware decoding setting, the read-ahead cache, deinterlacing, and the user's mpv.conf after all of them.
/// `PLEZY_MEDIA_URL` (TEST_ENV MEDIA_URL=…) is the video; else Apple's public HLS sample.
final class EngineStartupTests: PlezyUITestCase {
    private var mediaUrl: String {
        ProcessInfo.processInfo.environment["PLEZY_MEDIA_URL"]
            ?? "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
    }

    #if os(macOS)
    private let exclusive = "audio-exclusive=no"
    #else
    private let exclusive = "audio-exclusive=yes"
    #endif

    /// The ASS override setting's default, No, reaches mpv as `yes`: the file's styling as drawn under `no`, with
    /// `sub-pos` moving its bottom lines above the controls.
    func testDefaultSettings() {
        let engine = play(settings: [])
        for field in [
            "msg-level=all=error", "volume-max=100.", "avfoundation-osd-video-res=no", exclusive,
            "sub-use-margins=yes", "sub-font=Go Noto Current-Regular", "sub-ass=yes", "deinterlace=no",
            "sub-bold=no", "sub-ass-override=yes", "demuxer-max-bytes=157286400",
        ] {
            XCTAssertTrue(engine.contains(field), "\(field) in \(engine)")
        }
    }

    func testChangedSettings() {
        let engine = play(settings: [
            "enable_debug_logging=true", "subtitle_render_resolution=video", "max_volume=150", "subtitle_use_margins=false",
            "enable_hardware_decoding=false", "playback.cacheSizeMegabytes=64", "deinterlace_mode=video",
            "subtitle_font_size=55", "subtitle_text_color=#FFEE00", "subtitle_bold=true", "subtitle_italic=true",
            "sub_ass_override=strip",
        ])
        for field in [
            "msg-level=all=debug,ffmpeg/video=warn", "volume-max=150.", "avfoundation-osd-video-res=yes", exclusive,
            "sub-use-margins=no", "hwdec-option=no ", "deinterlace=auto", "sub-font-size=55", "sub-bold=yes", "sub-italic=yes",
            "sub-ass-override=strip", "sub-color=#FFFFEE00", "demuxer-max-bytes=67108864",
        ] {
            XCTAssertTrue(engine.contains(field), "\(field) in \(engine)")
        }
    }

    /// The platform's output options as mpv took them (the probe's `<name>-option=` fields): the AVFoundation video
    /// output with its own subtitle layer, hardware decoding for every codec with a software fallback, `keep-open`, and
    /// per platform the audio outputs (`ao`), the host clock (Apple TV, Mac), each file's `hwdec` (VideoToolbox, `no` in
    /// a simulator) and on the Mac `ytdl` off.
    func testPlatformOutputOptions() {
        let engine = play(settings: [])
        var fields = [
            "vo-option=avfoundation", "avfoundation-composite-osd-option=no", "hwdec-codecs-option=all",
            "hwdec-software-fallback-option=yes", "keep-open-option=yes",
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
        for field in fields {
            XCTAssertTrue(engine.contains(field), "\(field) in \(engine)")
        }
    }

    /// The user's mpv.conf comes after the app's own values: its line wins over the subtitle size setting the app writes
    /// as each video opens.
    func testTheUsersMpvConfigComesLast() {
        let engine = play(settings: ["subtitle_font_size=55", "mpv_config_text=sub-font-size=70"])
        XCTAssertTrue(engine.contains("sub-font-size=70"), "sub-font-size=70 in \(engine)")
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
        var engine = play(settings: ["mpv_config_text=\(conf)"])
        #if os(macOS)
        let probe = require("player.engine", "the player's engine probe")
        let applied = waitUntil(20) {
            engine = Self.reading(probe)
            return engine.contains("deband=yes")
        }
        XCTAssertTrue(applied, "deband=yes, the Video profile's, in \(engine)")
        #else
        XCTAssertTrue(engine.contains("deband=no"), "deband=no in \(engine)")
        #endif
        for field in [
            "deband-iterations=4", "sub-visibility=no", "deband-grain=32.000000",
            "glsl-shaders=/nonexistent/conf shader.hook:/nonexistent/conf-shader.glsl",
        ] {
            XCTAssertTrue(engine.contains(field), "\(field) in \(engine)")
        }
    }

    /// Plays the video with `settings` and returns the engine probe's reading once mpv has opened it and reported the
    /// subtitle margins, the last of the values to arrive (the playback's subtitle style).
    private func play(settings: [String]) -> String {
        launchDev(settings: settings, arguments: ["--url", mediaUrl])
        let probe = require("player.engine", timeout: 60, "the player's engine probe")
        var value = ""
        let started = waitUntil(60) {
            value = Self.reading(probe)
            return value.contains("ao=") && !value.contains("ao=none") && !value.contains("sub-use-margins=none")
        }
        guard started else {
            fail("the video never started: \(value)")
            return ""
        }
        let report = XCTAttachment(string: value)
        report.name = "engine \(settings.joined(separator: " "))"
        report.lifetime = .keepAlways
        add(report)
        return value
    }

    /// The probe's reading: the Mac's accessibility gives its label, the others its value.
    private static func reading(_ probe: XCUIElement) -> String {
        probe.label.isEmpty ? (probe.value as? String ?? "") : probe.label
    }
}
