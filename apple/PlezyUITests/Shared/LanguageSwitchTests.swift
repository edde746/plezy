import XCTest

/// The interface language follows the Language setting (`app_locale`) while the app runs: picked, every screen redraws
/// in it at once, without a restart. With `PLEZY_DEV_SERVER` the session signs into that server, so Home shows its rows
/// in both languages and, on iPhone, iPad and the Mac, Settings then titles itself and its rows in German; without it
/// the session has no profile, and Home nothing to load.
final class LanguageSwitchTests: PlezyUITestCase {
    func testTheRunningAppRedrawsInTheLanguagePicked() {
        let server = ProcessInfo.processInfo.environment["PLEZY_DEV_SERVER"] ?? ""
        // German is stored 25 s into the session, as a pick in Settings stores it.
        launchDev(settings: ["app_locale=de@25"], arguments: server.isEmpty ? [] : ["--dev-server", server])
        #if os(macOS)
        // The Mac's sidebar has no Libraries row online, its libraries standing for it, nor a Settings row: Home's row.
        let (id, english, german) = ("nav.home", "Home", "Start")
        #elseif os(tvOS)
        // Apple TV's sidebar has no Libraries row, its libraries standing for it: Home's row, the sidebar open.
        require("home.screen", timeout: 60, "Home")
        openSidebar()
        let (id, english, german) = ("nav.home", "Home", "Start")
        #else
        let (id, english, german) = ("nav.libraries", "Libraries", "Mediatheken")
        #endif
        let destination = require(id, timeout: 60, "the \(english) destination")
        if name(of: destination) != english { fail("before the pick \(english) reads '\(name(of: destination))'") }
        if !server.isEmpty, !text(beginningWith: "Recently Added in ").exists(within: 20) {
            fail("Home shows no 'Recently Added in …' row before the pick")
        }
        shot("english")
        if !waitUntil(60, { self.name(of: destination) == german }) {
            fail("after the pick \(english) reads '\(name(of: destination))', not '\(german)'")
        }
        guard !server.isEmpty else { return shot("german") }
        // Home's rows load again, titled in German.
        if !text(beginningWith: "Kürzlich hinzugefügt in ").exists(within: 30) {
            fail("Home shows no 'Kürzlich hinzugefügt in …' row after the pick")
        }
        if text(beginningWith: "Recently Added in ").exists { fail("Home still shows an English 'Recently Added in …' row") }
        shot("german")
        #if !os(tvOS)
        pickSettings("Einstellungen")
        require("settings.screen", timeout: 20, "Settings")
        #if os(macOS)
        // The Mac titles the window: the toolbar shows no title of its own.
        if !waitUntil(10, { self.app.windows["main"].title == "Einstellungen" }) {
            fail("Settings' window is titled '\(app.windows["main"].title)', not 'Einstellungen'")
        }
        #else
        if !app.staticTexts["Einstellungen"].exists(within: 10) { fail("Settings isn't titled 'Einstellungen'") }
        #endif
        let general = require("settings.row.general", "the hub's General row")
        if !general.label.contains("Allgemein") { fail("the General row reads '\(general.label)'") }
        let services = require("settings.row.services", "the hub's Services row")
        if !services.label.contains("Trakt, MyAnimeList, Seerr und mehr verbinden") {
            fail("the Services row reads '\(services.label)', not its German description")
        }
        shot("settings german")
        #endif
    }

    #if !os(tvOS)
    /// The Language menu names both Portuguese, Brazil's first; the second run shows Settings' hub, its General page and
    /// its menu in European Portuguese. The hub names itself (the Mac's General page doesn't: its window and toolbar
    /// read General, its Back no page).
    func testTheLanguageMenuNamesBothPortuguese() {
        // "Definições" is Portugal's word for Settings, Brazil's "Configurações".
        for (stored, title) in [("en", "Settings"), ("ptPt", "Definições")] {
            launchDev(settings: ["app_locale=\(stored)"], arguments: ["--dev-open", "settings"])
            let general = require("settings.row.general", timeout: 60, "the hub's General row")
            let titled = app.descendants(matching: .any)
                .matching(NSPredicate(format: "label == %@ OR title == %@ OR value == %@", title, title, title)).firstMatch
            if !titled.exists(within: 10) { fail("nothing reads '\(title)'") }
            press(general)
            require("settings.page.general", "the General page")
            let language = require("settings.row.language", "the Language row")
            shot("general \(stored)")
            press(language)
            guard let portugal = menuItem("Português (Portugal)"), let brazil = menuItem("Português (Brasil)") else {
                return fail("the Language menu lacks a Portuguese")
            }
            if portugal.frame.minY <= brazil.frame.minY { fail("Português (Portugal) comes before Português (Brasil)") }
            shot("language menu \(stored)")
            app.terminate()
        }
    }

    /// The Language menu offers System first, over the language the device's languages give; picked after German, the
    /// interface is in the device's English again and the row reads System.
    func testSystemComesFirstInTheLanguageMenuAndReturnsToTheDevicesLanguage() {
        launchDev(settings: ["app_locale=de"], arguments: ["--dev-open", "settings"])
        press(require("settings.row.general", timeout: 60, "the hub's General row"))
        require("settings.page.general", "the General page")
        press(require("settings.row.language", "the Language row"))
        // A menu item on the Mac titled System; elsewhere a button whose label goes on with the language under it.
        #if os(macOS)
        let system = app.menuItems["System"].firstMatch
        #else
        let system = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "System")).firstMatch
        #endif
        _ = system.waitForExistence(timeout: 5)
        shotOfMenu("language menu system")
        guard system.exists else { return fail("the Language menu has no System entry") }
        press(system)
        let language = require("settings.row.language", "the Language row")
        if !waitUntil(10, { language.label == "Language" && (language.value as? String) == "System" }) {
            fail("after System the row reads '\(language.label)': '\(language.value ?? "")'")
        }
        shot("general system")
    }

    /// The open menu's item `label`, nil unless it shows: a menu item on the Mac; on iPhone and iPad a button, brought
    /// into the menu's view where the menu holds more than it shows (`scrolledMenuEntry`: the Duo's Language menu shows the
    /// Portuguese only scrolled down).
    private func menuItem(_ label: String) -> XCUIElement? {
        #if os(macOS)
        let item = app.menuItems[label].firstMatch
        return item.exists(within: 5) ? item : nil
        #else
        return scrolledMenuEntry(label)
        #endif
    }

    #endif

    /// English picked on a British device keeps the British formats: an episode's air date reads 2 Feb 2026, not
    /// Feb 2, 2026.
    func testEnglishPickedOnABritishDeviceKeepsBritishDates() {
        #if os(macOS)
        let host = "127.0.0.1"
        #else
        let host = "192.168.0.15"
        #endif
        launchDev(
            settings: ["app_locale=en"],
            languages: ["en-GB"],
            arguments: ["--dev-server", "jellyfin=maestro:maestro@http://\(host):28096", "--dev-open-item", "Maestro_Show/Season_1/Maestro_Episode_2"]
        )
        require("detail.play", timeout: 60, "Maestro Episode 2's detail")
        let date = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@ OR value CONTAINS %@", "Feb", "Feb")).firstMatch
        _ = date.waitForExistence(timeout: 10)
        shot("episode date en on en-GB")
        let british = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@ OR value CONTAINS %@", "2 Feb 2026", "2 Feb 2026")).firstMatch
        if !british.exists { fail("no '2 Feb 2026' on the detail; its date reads '\(date.exists ? date.label : "nothing")'") }
    }

    /// The first element whose text starts with `prefix`: its label, or on the Mac a text's value.
    private func text(beginningWith prefix: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@ OR value BEGINSWITH %@", prefix, prefix)).firstMatch
    }

    /// What a destination reads as: on the Mac a sidebar row's text is its value (what VoiceOver reads there), its
    /// label empty; elsewhere the tab's label.
    private func name(of destination: XCUIElement) -> String {
        #if os(macOS)
        destination.label.isEmpty ? (destination.value as? String) ?? "" : destination.label
        #elseif os(tvOS)
        // A sidebar row's cell: its button carries the name.
        destination.label.isEmpty ? destination.buttons.firstMatch.label : destination.label
        #else
        destination.label
        #endif
    }
}
