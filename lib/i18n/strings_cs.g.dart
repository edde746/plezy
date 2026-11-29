///
/// Generated file. Do not edit.
///
// coverage:ignore-file
// ignore_for_file: type=lint, unused_import
// dart format off

import 'package:flutter/widgets.dart';
import 'package:intl/intl.dart';
import 'package:slang/generated.dart';
import 'strings.g.dart';

// Path: <root>
class TranslationsCs extends Translations with BaseTranslations<AppLocale, Translations> {
	/// You can call this constructor and build your own translation instance of this locale.
	/// Constructing via the enum [AppLocale.build] is preferred.
	TranslationsCs({Map<String, Node>? overrides, PluralResolver? cardinalResolver, PluralResolver? ordinalResolver, TranslationMetadata<AppLocale, Translations>? meta})
		: assert(overrides == null, 'Set "translation_overrides: true" in order to enable this feature.'),
		  $meta = meta ?? TranslationMetadata(
		    locale: AppLocale.cs,
		    overrides: overrides ?? {},
		    cardinalResolver: cardinalResolver,
		    ordinalResolver: ordinalResolver,
		  ),
		  super(cardinalResolver: cardinalResolver, ordinalResolver: ordinalResolver) {
		super.$meta.setFlatMapFunction($meta.getTranslation); // copy base translations to super.$meta
		$meta.setFlatMapFunction(_flatMapFunction);
	}

	/// Metadata for the translations of <cs>.
	@override final TranslationMetadata<AppLocale, Translations> $meta;

	/// Access flat map
	@override dynamic operator[](String key) => $meta.getTranslation(key) ?? super.$meta.getTranslation(key);

	late final TranslationsCs _root = this; // ignore: unused_field

	@override 
	TranslationsCs $copyWith({TranslationMetadata<AppLocale, Translations>? meta}) => TranslationsCs(meta: meta ?? this.$meta);

	// Translations
	@override late final _Translations$app$cs app = _Translations$app$cs._(_root);
	@override late final _Translations$appIcon$cs appIcon = _Translations$appIcon$cs._(_root);
	@override late final _Translations$auth$cs auth = _Translations$auth$cs._(_root);
	@override late final _Translations$common$cs common = _Translations$common$cs._(_root);
	@override late final _Translations$screens$cs screens = _Translations$screens$cs._(_root);
	@override late final _Translations$update$cs update = _Translations$update$cs._(_root);
	@override late final _Translations$supporter$cs supporter = _Translations$supporter$cs._(_root);
	@override late final _Translations$settings$cs settings = _Translations$settings$cs._(_root);
	@override late final _Translations$themeEditor$cs themeEditor = _Translations$themeEditor$cs._(_root);
	@override late final _Translations$search$cs search = _Translations$search$cs._(_root);
	@override late final _Translations$hotkeys$cs hotkeys = _Translations$hotkeys$cs._(_root);
	@override late final _Translations$fileInfo$cs fileInfo = _Translations$fileInfo$cs._(_root);
	@override late final _Translations$mediaMenu$cs mediaMenu = _Translations$mediaMenu$cs._(_root);
	@override late final _Translations$rateSheet$cs rateSheet = _Translations$rateSheet$cs._(_root);
	@override late final _Translations$accessibility$cs accessibility = _Translations$accessibility$cs._(_root);
	@override late final _Translations$tooltips$cs tooltips = _Translations$tooltips$cs._(_root);
	@override late final _Translations$audioTracks$cs audioTracks = _Translations$audioTracks$cs._(_root);
	@override late final _Translations$videoControls$cs videoControls = _Translations$videoControls$cs._(_root);
	@override late final _Translations$messages$cs messages = _Translations$messages$cs._(_root);
	@override late final _Translations$subtitlingStyling$cs subtitlingStyling = _Translations$subtitlingStyling$cs._(_root);
	@override late final _Translations$mpvConfig$cs mpvConfig = _Translations$mpvConfig$cs._(_root);
	@override late final _Translations$dialog$cs dialog = _Translations$dialog$cs._(_root);
	@override late final _Translations$profiles$cs profiles = _Translations$profiles$cs._(_root);
	@override late final _Translations$connections$cs connections = _Translations$connections$cs._(_root);
	@override late final _Translations$accountPreferences$cs accountPreferences = _Translations$accountPreferences$cs._(_root);
	@override late final _Translations$discover$cs discover = _Translations$discover$cs._(_root);
	@override late final _Translations$errors$cs errors = _Translations$errors$cs._(_root);
	@override late final _Translations$libraries$cs libraries = _Translations$libraries$cs._(_root);
	@override late final _Translations$about$cs about = _Translations$about$cs._(_root);
	@override late final _Translations$serverSelection$cs serverSelection = _Translations$serverSelection$cs._(_root);
	@override late final _Translations$hubDetail$cs hubDetail = _Translations$hubDetail$cs._(_root);
	@override late final _Translations$logs$cs logs = _Translations$logs$cs._(_root);
	@override late final _Translations$startup$cs startup = _Translations$startup$cs._(_root);
	@override late final _Translations$licenses$cs licenses = _Translations$licenses$cs._(_root);
	@override late final _Translations$navigation$cs navigation = _Translations$navigation$cs._(_root);
	@override late final _Translations$explore$cs explore = _Translations$explore$cs._(_root);
	@override late final _Translations$liveTv$cs liveTv = _Translations$liveTv$cs._(_root);
	@override late final _Translations$collections$cs collections = _Translations$collections$cs._(_root);
	@override late final _Translations$playlists$cs playlists = _Translations$playlists$cs._(_root);
	@override late final _Translations$music$cs music = _Translations$music$cs._(_root);
	@override late final _Translations$watchTogether$cs watchTogether = _Translations$watchTogether$cs._(_root);
	@override late final _Translations$downloads$cs downloads = _Translations$downloads$cs._(_root);
	@override late final _Translations$shaders$cs shaders = _Translations$shaders$cs._(_root);
	@override late final _Translations$companionRemote$cs companionRemote = _Translations$companionRemote$cs._(_root);
	@override late final _Translations$videoSettings$cs videoSettings = _Translations$videoSettings$cs._(_root);
	@override late final _Translations$performanceOverlay$cs performanceOverlay = _Translations$performanceOverlay$cs._(_root);
	@override late final _Translations$externalPlayer$cs externalPlayer = _Translations$externalPlayer$cs._(_root);
	@override late final _Translations$metadataEdit$cs metadataEdit = _Translations$metadataEdit$cs._(_root);
	@override late final _Translations$matchScreen$cs matchScreen = _Translations$matchScreen$cs._(_root);
	@override late final _Translations$serverTasks$cs serverTasks = _Translations$serverTasks$cs._(_root);
	@override late final _Translations$trakt$cs trakt = _Translations$trakt$cs._(_root);
	@override late final _Translations$seerr$cs seerr = _Translations$seerr$cs._(_root);
	@override late final _Translations$services$cs services = _Translations$services$cs._(_root);
	@override late final _Translations$addServer$cs addServer = _Translations$addServer$cs._(_root);
	@override late final _Translations$deepLinks$cs deepLinks = _Translations$deepLinks$cs._(_root);
}

// Path: app
class _Translations$app$cs extends Translations$app$en {
	_Translations$app$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Plezy';
}

// Path: appIcon
class _Translations$appIcon$cs extends Translations$appIcon$en {
	_Translations$appIcon$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Ikona aplikace';
	@override String get defaultIcon => 'Výchozí';
	@override String get current => 'Aktuální ikona';
	@override String get locked => 'Součást Balíčku motivů a ikon';
	@override String get lockedHint => 'Alternativní ikony jsou součástí Balíčku motivů a ikon.';
	@override String get changeFailed => 'Ikonu aplikace se nepodařilo změnit';
	@override String get launcherHint => 'Nová ikona se na domovské obrazovce objeví po opuštění Plezy.';
	@override String get tvLauncherHint => 'Nový banner se objeví po opuštění Plezy. Android TV může starý banner zobrazovat, dokud se televizor nerestartuje.';
	@override late final _Translations$appIcon$names$cs names = _Translations$appIcon$names$cs._(_root);
}

// Path: auth
class _Translations$auth$cs extends Translations$auth$en {
	_Translations$auth$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get signInWithPlex => 'Přihlásit se přes Plex';
	@override String get showQRCode => 'Zobrazit QR kód';
	@override String get authenticate => 'Ověřit';
	@override String get authenticationTimeout => 'Časový limit ověření vypršel. Zkuste to prosím znovu.';
	@override String get scanQRToSignIn => 'Naskenujte tento QR kód a přihlaste se';
	@override String get waitingForAuth => 'Čekání na ověření...\nPřihlaste se ve svém prohlížeči.';
	@override String get useBrowser => 'Použít prohlížeč';
	@override String get or => 'nebo';
	@override String connectToMediaBrowser({required Object product}) => 'Připojit k ${product}';
	@override String get quickConnect => 'Quick Connect';
	@override String get useQuickConnect => 'Použít Quick Connect';
	@override String get quickConnectInstructions => 'Otevřete Quick Connect v Jellyfinu a zadejte tento kód.';
	@override String get quickConnectWaiting => 'Čekání na schválení…';
	@override String get quickConnectCancel => 'Zrušit';
	@override String get quickConnectExpired => 'Platnost Quick Connect vypršela. Zkuste to znovu.';
	@override String get localDataRecoveryRequired => 'Plezy se nepodařilo bezpečně obnovit místní přihlašovací údaje a čekající data o přehrávání. Přihlaste se prosím znovu.';
	@override String get pinCheckRejected => 'Kontrola PINu Plex byla zamítnuta';
}

// Path: common
class _Translations$common$cs extends Translations$common$en {
	_Translations$common$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get cancel => 'Zrušit';
	@override String get save => 'Uložit';
	@override String get close => 'Zavřít';
	@override String get clear => 'Vymazat';
	@override String get reset => 'Obnovit výchozí';
	@override String get later => 'Později';
	@override String get submit => 'Odeslat';
	@override String get confirm => 'Potvrdit';
	@override String get retry => 'Zkusit znovu';
	@override String get logout => 'Odhlásit se';
	@override String get unknown => 'Neznámé';
	@override String get refresh => 'Obnovit';
	@override String get yes => 'Ano';
	@override String get no => 'Ne';
	@override String get delete => 'Smazat';
	@override String get edit => 'Upravit';
	@override String get shuffle => 'Náhodně';
	@override String get addTo => 'Přidat do...';
	@override String get createNew => 'Vytvořit';
	@override String get connect => 'Připojit';
	@override String get disconnect => 'Odpojit';
	@override String get play => 'Přehrát';
	@override String get pause => 'Pozastavit';
	@override String get resume => 'Pokračovat';
	@override String get error => 'Chyba';
	@override String get search => 'Hledat';
	@override String get home => 'Domů';
	@override String get back => 'Zpět';
	@override String get settings => 'Nastavení';
	@override String get mute => 'Ztlumit';
	@override String get ok => 'OK';
	@override String get off => 'Vypnuto';
	@override String get options => 'Možnosti';
	@override String seasonNumber({required Object number}) => 'Sezóna ${number}';
	@override String episodeNumberTitle({required Object number, required Object title}) => 'Epizoda ${number} – ${title}';
	@override String chapterNumber({required Object number}) => 'Kapitola ${number}';
	@override String get reconnect => 'Znovu připojit';
	@override String get viewAll => 'Zobrazit vše';
	@override String get checkingNetwork => 'Kontrola sítě...';
	@override String get loadingServers => 'Načítání serverů...';
	@override String get connectingToServers => 'Připojování k serverům...';
	@override String get startingOfflineMode => 'Spouštění offline režimu...';
	@override String get loading => 'Načítání...';
	@override String get fullscreen => 'Celá obrazovka';
	@override String get exitFullscreen => 'Ukončit celou obrazovku';
	@override String get pressBackAgainToExit => 'Dalším stisknutím tlačítka Zpět aplikaci ukončíte';
	@override late final _Translations$common$ratingSource$cs ratingSource = _Translations$common$ratingSource$cs._(_root);
	@override String get notAvailable => 'N/A';
	@override String get url => 'URL';
	@override String get letterKeys => 'ABC';
	@override late final _Translations$common$mediaKind$cs mediaKind = _Translations$common$mediaKind$cs._(_root);
}

// Path: screens
class _Translations$screens$cs extends Translations$screens$en {
	_Translations$screens$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get licenses => 'Licence';
	@override String get switchProfile => 'Přepnout profil';
	@override String get subtitleStyling => 'Styl titulků';
	@override String get mpvConfig => 'mpv.conf';
	@override String get logs => 'Protokoly';
}

// Path: update
class _Translations$update$cs extends Translations$update$en {
	_Translations$update$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get available => 'Je dostupná aktualizace';
	@override String versionAvailable({required Object version}) => 'Je dostupná verze ${version}';
	@override String currentVersion({required Object version}) => 'Aktuální: ${version}';
	@override String get skipVersion => 'Přeskočit tuto verzi';
	@override String get viewRelease => 'Zobrazit vydání';
	@override String get latestVersion => 'Používáte nejnovější verzi';
	@override String get checkFailed => 'Kontrola aktualizací se nezdařila';
}

// Path: supporter
class _Translations$supporter$cs extends Translations$supporter$en {
	_Translations$supporter$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Balíček motivů a ikon';
	@override String get intro => 'Nepovinný jednorázový nákup, který přidává vzhledová vylepšení:';
	@override String get presetThemes => 'Přednastavené motivy';
	@override String get presetThemesDescription => 'Žhavé uhlíky, Ledovec, Les, Švestka a Papír';
	@override String get customTheme => 'Vlastní motiv';
	@override String get customThemeDescription => 'Vyberte si každou barvu sami';
	@override String get appIcons => 'Ikony aplikace';
	@override String get appIconsDescription => 'Vyberte si alternativní ikonu Plezy';
	@override String buy({required Object price}) => 'Koupit za ${price}';
	@override String get loadingPrice => 'Načítání ceny...';
	@override String get restore => 'Obnovit nákupy';
	@override String get pending => 'Váš nákup čeká na zaplacení nebo schválení. Vylepšení se odemknou, jakmile jej obchod dokončí.';
	@override String get thankYouTitle => 'Děkujeme za nákup';
	@override String get thankYouBody => 'Balíček motivů a ikon je odemčen.';
	@override String get tileSubtitle => 'Odemkněte motivy a ikony aplikace jednorázovým nákupem';
	@override String get tileSubtitleThemesOnly => 'Odemkněte motivy jednorázovým nákupem';
	@override String get tileUnlocked => 'Odemčeno — děkujeme za nákup';
	@override late final _Translations$supporter$errors$cs errors = _Translations$supporter$errors$cs._(_root);
}

// Path: settings
class _Translations$settings$cs extends Translations$settings$en {
	_Translations$settings$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Nastavení';
	@override String get supportDeveloper => 'Podpořit Plezy';
	@override String get supportDeveloperDescription => 'Přispějte přes Liberapay na financování vývoje';
	@override String get language => 'Jazyk';
	@override String get theme => 'Motiv';
	@override String get appearance => 'Vzhled';
	@override String get videoPlayback => 'Přehrávání videa';
	@override String get videoPlaybackDescription => 'Nastavení chování přehrávání';
	@override String get advanced => 'Pokročilé';
	@override String get episodePosterMode => 'Styl plakátu epizody';
	@override String get seriesPoster => 'Plakát seriálu';
	@override String get seasonPoster => 'Plakát sezóny';
	@override String get episodeThumbnail => 'Náhled';
	@override String get showHeroSectionDescription => 'Zobrazit na domovské obrazovce karusel s doporučeným obsahem';
	@override String get secondsLabel => 'Sekundy';
	@override String get minutesLabel => 'Minuty';
	@override String get secondsShort => 's';
	@override String get minutesShort => 'min';
	@override String durationHint({required Object min, required Object max}) => 'Zadejte délku (${min}–${max})';
	@override String get systemTheme => 'Systémový';
	@override String get lightTheme => 'Světlý';
	@override String get darkTheme => 'Tmavý';
	@override String get oledTheme => 'OLED';
	@override String get emberTheme => 'Žhavé uhlíky';
	@override String get glacierTheme => 'Ledovec';
	@override String get forestTheme => 'Les';
	@override String get plumTheme => 'Švestka';
	@override String get paperTheme => 'Papír';
	@override String get libraryDensity => 'Hustota knihovny';
	@override String get displayScale => 'Měřítko zobrazení';
	@override String get compact => 'Kompaktní';
	@override String get comfortable => 'Pohodlná';
	@override String get gridSpacing => 'Rozestupy v mřížce';
	@override String get gridSpacingTight => 'Úzké';
	@override String get gridSpacingNormal => 'Normální';
	@override String get gridSpacingSpacious => 'Široké';
	@override String get tvCornerSpotlightBackdrop => 'Pozadí s rohovým reflektorem';
	@override String get tvCornerSpotlightBackdropDescription => 'Zobrazit grafiku reflektoru v pravém horním rohu místo vyplnění celé obrazovky';
	@override String get viewMode => 'Režim zobrazení';
	@override String get gridView => 'Mřížka';
	@override String get listView => 'Seznam';
	@override String get showHeroSection => 'Zobrazit úvodní banner';
	@override String get continueWatchingAction => 'Akce pro Pokračovat ve sledování';
	@override String get continueWatchingPlay => 'Přehrát';
	@override String get continueWatchingDetails => 'Otevřít podrobnosti';
	@override String get episodeAction => 'Akce epizody';
	@override String get episodePlay => 'Přehrát';
	@override String get episodeDetails => 'Otevřít podrobnosti';
	@override String get useGlobalHubs => 'Použít rozvržení domovské obrazovky';
	@override String get useGlobalHubsDescription => 'Zobrazí sjednocené sekce na domovské obrazovce. Jinak se použijí doporučení knihovny.';
	@override String get showServerNameOnHubs => 'Zobrazit název serveru v sekcích';
	@override String get showServerNameOnHubsDescription => 'Vždy zobrazovat názvy serverů v nadpisech sekcí.';
	@override String get groupLibrariesByServer => 'Seskupit knihovny podle serveru';
	@override String get groupLibrariesByServerDescription => 'Seskupí knihovny v postranním panelu pod jednotlivé mediální servery.';
	@override String get alwaysKeepSidebarOpen => 'Mít postranní panel vždy otevřený';
	@override String get alwaysKeepSidebarOpenDescription => 'Postranní panel zůstane rozbalený a oblast obsahu se mu přizpůsobí';
	@override String get showUnwatchedCount => 'Zobrazit počet nezhlédnutých';
	@override String get showUnwatchedCountDescription => 'Zobrazí počet nezhlédnutých epizod u seriálů a sezón';
	@override String get showWatchedIndicators => 'Zobrazit indikátory zhlédnutí';
	@override String get showWatchedIndicatorsDescription => 'Zobrazí zaškrtnutí u zhlédnutých filmů, seriálů a epizod';
	@override String get showEpisodeNumberOnCards => 'Zobrazit číslo epizody na kartách';
	@override String get showEpisodeNumberOnCardsDescription => 'Zobrazí na kartách epizod číslo sezóny a epizody';
	@override String get showSeasonPostersOnTabs => 'Zobrazit plakáty sezón na záložkách';
	@override String get showSeasonPostersOnTabsDescription => 'Zobrazí plakát každé sezóny nad její záložkou';
	@override String get tvFullCardLayout => 'Plné karty pro TV';
	@override String get tvFullCardLayoutDescription => 'Použije karty pro TV pouze s obrázkem a překrytými jmény herců';
	@override String get focusGlow => 'Záře zvýraznění';
	@override String get focusGlowDescription => 'Kolem zvýrazněné karty vykreslí jemnou záři';
	@override String get visualEffects => 'Vizuální efekty';
	@override String get visualEffectsAuto => 'Automaticky';
	@override String get visualEffectsAutoDescription => 'Na zařízeních s nízkým výkonem automaticky omezí efekty';
	@override String get visualEffectsFull => 'Plné';
	@override String get visualEffectsReduced => 'Omezené';
	@override String get visualEffectsReducedDescription => 'Méně animací a grafika v nižším rozlišení';
	@override String get hideSpoilers => 'Skrýt spoilery u nezhlédnutých epizod';
	@override String get hideSpoilersDescription => 'Rozmaže náhledy a popisy nezhlédnutých epizod';
	@override String get playerBackend => 'Přehrávací jádro';
	@override String get exoPlayer => 'ExoPlayer';
	@override String get mpv => 'mpv';
	@override String get hardwareDecoding => 'Hardwarové dekódování';
	@override String get hardwareDecodingDescription => 'Použít hardwarovou akceleraci, je-li dostupná';
	@override String get playbackBuffer => 'Vyrovnávací paměť přehrávání';
	@override String get playbackBufferAuto => 'Automaticky (doporučeno)';
	@override String get playbackBufferLarge => 'Velká';
	@override String get playbackBufferExtraLarge => 'Extra velká';
	@override String get playbackBufferDescription => 'Větší rezerva proti nestabilnímu připojení. Omezuje ji také velikost vyrovnávací paměti.';
	@override String get defaultQualityTitle => 'Výchozí kvalita';
	@override String get cellularQualityTitle => 'Výchozí kvalita při mobilních datech';
	@override String get cellularQualitySameAsDefault => 'Stejná jako výchozí kvalita';
	@override String get directPlayCoveredQuality => 'Menší videa přehrávat v původní kvalitě';
	@override String get directPlayCoveredQualityDescription => 'Videa, která se vejdou do limitu kvality, přehrát přímo místo překódování';
	@override String get videoCodecs => 'Video kodeky';
	@override String get videoCodecsDescription => 'Nezaškrtnuté kodeky server překóduje';
	@override String get videoCodecsAlwaysAccepted => 'Vždy přijímáno';
	@override String get musicQualityTitle => 'Kvalita hudby';
	@override String get subtitleStyling => 'Styl titulků';
	@override String get subtitleStylingDescription => 'Přizpůsobení vzhledu titulků';
	@override String get smallSkipDuration => 'Délka malého přeskoku';
	@override String get largeSkipDuration => 'Délka velkého přeskoku';
	@override String get rewindOnResume => 'Přetočit zpět při obnovení přehrávání';
	@override String secondsUnit({required Object seconds}) => '${seconds} s';
	@override String get defaultSleepTimer => 'Výchozí časovač vypnutí';
	@override String minutesUnit({required Object minutes}) => '${minutes} min';
	@override String get rememberTrackSelections => 'Pamatovat si výběr stop pro každý seriál/film';
	@override String get rememberTrackSelectionsDescription => 'Pamatuje si výběr zvuku a titulků pro každý titul';
	@override String get rememberTrackSelectionsBackendRule => 'Plex ukládá každou volbu na serveru pro každý soubor; Jellyfin navíc zapne v účtu volbu Pamatovat si výběr; Emby není podporován';
	@override String get followServerTrackSelections => 'Použít výběr stop podle epizod ze serveru';
	@override String get followServerTrackSelectionsDescription => 'Při změně epizody použije zvuk a titulky vybrané na serveru místo přenesení aktuální volby';
	@override String get resumeMusicOnLaunch => 'Pamatovat si hudební relaci';
	@override String get resumeMusicOnLaunchDescription => 'Po spuštění aplikace znovu otevře poslední skladbu pozastavenou tam, kde skončila';
	@override String get showChapterMarkersOnTimeline => 'Zobrazit značky kapitol na posuvníku';
	@override String get showChapterMarkersOnTimelineDescription => 'Rozdělí posuvník na hranicích kapitol';
	@override String get specialsOrdering => 'Speciály v pořadí epizod';
	@override String get specialsOrderingDescription => 'Kde se v pořadí sledování seriálu přehrají speciály';
	@override String get specialsOrderingServer => 'Podle pořadí na serveru';
	@override String get specialsOrderingAirDate => 'Prokládat podle data vysílání';
	@override String get specialsOrderingLast => 'Za běžnými sezónami';
	@override String get clickVideoTogglesPlayback => 'Kliknutí na video přepíná přehrávání/pauzu';
	@override String get clickVideoTogglesPlaybackDescription => 'Kliknutím na video přehrajete/pozastavíte místo zobrazení ovládacích prvků.';
	@override String get videoPlayerControls => 'Ovládání přehrávače videa';
	@override String get keyboardShortcuts => 'Klávesové zkratky';
	@override String get keyboardShortcutsDescription => 'Přizpůsobení klávesových zkratek';
	@override String get videoPlayerNavigation => 'Navigace v přehrávači videa';
	@override String get videoPlayerNavigationDescription => 'Ovládací prvky přehrávače videa ovládejte šipkami';
	@override String get watchTogetherRelay => 'Relay pro Společné sledování';
	@override String get watchTogetherRelayDescription => 'Veřejné relay Open Watch Party, pokud nenastavíte vlastní';
	@override String get watchTogetherRelayHint => 'https://muj-relay.example.com';
	@override String get watchTogetherRelayInvalid => 'Zadejte platnou základní URL relay s protokolem HTTP nebo HTTPS.';
	@override String get crashReporting => 'Hlášení pádů';
	@override String get crashReportingDescription => 'Odesílat zprávy o pádech, které pomáhají zlepšovat aplikaci';
	@override String get debugLogging => 'Ladicí protokolování';
	@override String get debugLoggingDescription => 'Zapne podrobné protokolování pro řešení potíží';
	@override String get viewLogs => 'Zobrazit protokoly';
	@override String get viewLogsDescription => 'Zobrazí protokoly aplikace';
	@override String get clearImageCache => 'Vymazat mezipaměť obrázků';
	@override String get clearImageCacheDescription => 'Vymaže uloženou grafiku a náhledy. Než se obrázky znovu stáhnou, mohou se načítat pomaleji.';
	@override String get clearImageCacheSuccess => 'Mezipaměť obrázků byla vymazána';
	@override String get resetSettings => 'Obnovit nastavení';
	@override String get resetSettingsDescription => 'Obnoví výchozí nastavení. Tuto akci nelze vrátit zpět.';
	@override String get resetSettingsSuccess => 'Nastavení bylo obnoveno';
	@override String get backup => 'Záloha';
	@override String get exportSettings => 'Exportovat nastavení';
	@override String get exportSettingsDescription => 'Uloží vaše předvolby do souboru';
	@override String get exportSettingsSuccess => 'Nastavení bylo exportováno';
	@override String get importSettings => 'Importovat nastavení';
	@override String get importSettingsDescription => 'Obnoví předvolby ze souboru';
	@override String get importSettingsConfirm => 'Tím nahradíte své aktuální nastavení. Pokračovat?';
	@override String get importSettingsSuccess => 'Nastavení bylo importováno';
	@override String get importSettingsInvalidFile => 'Tento soubor není platný export nastavení Plezy';
	@override String get importSettingsNoUser => 'Před importem nastavení se přihlaste';
	@override String get shortcutsReset => 'Zkratky byly obnoveny na výchozí';
	@override String get resetShortcutsConfirm => 'Tím nahradíte své vlastní zkratky výchozími. Pokračovat?';
	@override String get about => 'O aplikaci';
	@override String get aboutDescription => 'Informace o aplikaci a licence';
	@override String get updates => 'Aktualizace';
	@override String get updateAvailable => 'Je dostupná aktualizace';
	@override String get checkForUpdates => 'Zkontrolovat aktualizace';
	@override String get autoCheckUpdatesOnStartup => 'Automaticky kontrolovat aktualizace při spuštění';
	@override String get autoCheckUpdatesOnStartupDescription => 'Upozorní, když je při spuštění dostupná aktualizace';
	@override String get validationErrorEnterNumber => 'Zadejte prosím platné číslo';
	@override String validationErrorDuration({required Object min, required Object max, required Object unit}) => 'Hodnota musí být mezi ${min} a ${max} (${unit})';
	@override String shortcutAlreadyAssigned({required Object action}) => 'Zkratka je již přiřazena k akci ${action}';
	@override String shortcutUpdated({required Object action}) => 'Zkratka pro akci ${action} byla aktualizována';
	@override String get saveFailed => 'Změny se nepodařilo uložit. Zkuste to znovu.';
	@override String get autoPlayAndSkip => 'Automatické přehrávání a přeskakování';
	@override String get autoPlayNextEpisode => 'Automaticky přehrát další epizodu';
	@override String get autoPlayNextEpisodeDescription => 'Po skončení epizody automaticky spustí další';
	@override String get shuffleStartsFromBeginning => 'Náhodné pořadí začíná od začátku';
	@override String get shuffleStartsFromBeginningDescription => 'Při náhodném pořadí spustí každou epizodu od začátku místo pokračování';
	@override String get playNextCountdown => 'Odpočet do další epizody';
	@override String get playNextCountdownImmediate => 'Přehrát okamžitě';
	@override String get skipIntroMode => 'Přeskočit úvod';
	@override String get skipIntroModeOffDescription => 'Úvody se přehrají normálně bez tlačítka pro přeskočení';
	@override String get skipIntroModeButtonDescription => 'Při začátku úvodu zobrazí tlačítko pro přeskočení';
	@override String get skipIntroModeAutoDescription => 'Úvody automaticky přeskočí po prodlevě uvedené níže';
	@override String get skipCreditsMode => 'Přeskočit titulky';
	@override String get skipCreditsModeOffDescription => 'Závěrečné titulky se přehrají normálně bez tlačítka pro přeskočení';
	@override String get skipCreditsModeButtonDescription => 'Při začátku závěrečných titulků zobrazí tlačítko pro přeskočení';
	@override String get skipCreditsModeAutoDescription => 'Závěrečné titulky automaticky přeskočí a přehraje se další epizoda';
	@override String get skipMarkerModeOff => 'Vypnuto';
	@override String get skipMarkerModeButton => 'Zobrazit tlačítko';
	@override String get skipMarkerModeAuto => 'Automaticky';
	@override String get forceSkipMarkerFallback => 'Vynutit záložní značky';
	@override String get forceSkipMarkerFallbackDescription => 'Použije vzory názvů kapitol i tehdy, když Plex značky má';
	@override String get autoSkipDelay => 'Prodleva automatického přeskoku';
	@override String autoSkipDelayDescription({required Object seconds}) => 'Před automatickým přeskočením počkat ${seconds} s';
	@override String get introPattern => 'Vzor značky úvodu';
	@override String get introPatternDescription => 'Regulární výraz pro rozpoznání značek úvodu v názvech kapitol';
	@override String get creditsPattern => 'Vzor značky závěrečných titulků';
	@override String get creditsPatternDescription => 'Regulární výraz pro rozpoznání značek závěrečných titulků v názvech kapitol';
	@override String get invalidRegex => 'Neplatný regulární výraz';
	@override String get regex => 'Regulární výraz';
	@override String get downloads => 'Stažené';
	@override String get downloadLocationDescription => 'Vyberte, kam se bude ukládat stažený obsah';
	@override String get downloadLocationDefault => 'Výchozí (úložiště aplikace)';
	@override String get downloadLocationCustom => 'Vlastní umístění';
	@override String get selectFolder => 'Vybrat složku';
	@override String get resetToDefault => 'Obnovit výchozí';
	@override String currentPath({required Object path}) => 'Aktuální: ${path}';
	@override String get downloadLocationChanged => 'Umístění stahování bylo změněno';
	@override String get downloadLocationReset => 'Umístění stahování bylo obnoveno na výchozí';
	@override String get downloadLocationInvalid => 'Do vybrané složky nelze zapisovat';
	@override String get downloadLocationPickerUnavailable => 'Výběr složky není na tomto zařízení dostupný';
	@override String get downloadOnWifiOnly => 'Stahovat pouze přes Wi-Fi';
	@override String get downloadOnWifiOnlyDescription => 'Zakáže stahování přes mobilní data';
	@override String get autoRemoveWatchedDownloads => 'Automaticky odebírat zhlédnutá stažení';
	@override String get autoRemoveWatchedDownloadsDescription => 'Automaticky smaže zhlédnutá stažení';
	@override String get cellularDownloadBlocked => 'Stahování přes mobilní data je zablokované. Použijte Wi-Fi nebo změňte nastavení.';
	@override String get maxVolume => 'Maximální hlasitost';
	@override String get maxVolumeDescription => 'Umožní zesílení hlasitosti nad 100 % u tichých médií';
	@override String maxVolumePercent({required Object percent}) => '${percent} %';
	@override String get discordRichPresence => 'Discord Rich Presence';
	@override String get discordRichPresenceDescription => 'Zobrazí na Discordu, co sledujete';
	@override String get services => 'Služby';
	@override String get servicesDescription => 'Připojení Trakt, MyAnimeList, Seerr a dalších';
	@override String get manageLibrariesDescription => 'Změna pořadí a skrytí knihoven';
	@override String get companionRemoteServer => 'Vzdálený ovladač';
	@override String get companionRemoteServerDescription => 'Povolí mobilním zařízením ve vaší síti ovládat tuto aplikaci';
	@override String get companionRemoteServerStartFailed => 'Server vzdáleného ovladače se nepodařilo spustit';
	@override String get companionRemoteServerStopFailed => 'Server vzdáleného ovladače se nepodařilo zastavit';
	@override String get autoPip => 'Automatický obraz v obraze';
	@override String get autoPipDescription => 'Při opuštění aplikace během přehrávání automaticky přejde do režimu obraz v obraze';
	@override String get matchContentFrameRate => 'Přizpůsobit snímkovou frekvenci obsahu';
	@override String get matchContentFrameRateDescription => 'Přizpůsobí obnovovací frekvenci displeje videu';
	@override String get matchContentResolution => 'Přizpůsobit rozlišení obsahu';
	@override String get matchContentResolutionDescription => 'Přepne displej na nativní rozlišení videa, aby zvětšení obrazu zajistil váš televizor. Nabídky a titulky se během přehrávání zvětšují také';
	@override String get matchRefreshRate => 'Přizpůsobit obnovovací frekvenci';
	@override String get matchRefreshRateDescription => 'Přizpůsobí obnovovací frekvenci displeje na celé obrazovce';
	@override String get matchDynamicRange => 'Přizpůsobit dynamický rozsah';
	@override String get matchDynamicRangeDescription => 'U obsahu HDR zapne HDR a poté se vrátí na SDR';
	@override String get displaySwitchDelay => 'Prodleva přepnutí displeje';
	@override String get tunneledPlayback => 'Tunelované přehrávání';
	@override String get tunneledPlaybackDescription => 'Použije tunelování videa. Vypněte, pokud se při přehrávání HDR zobrazuje černé video nebo obraz sekává.';
	@override String get audioPassthrough => 'Průchozí zvuk';
	@override String get audioPassthroughDescription => 'Odesílá zvuk Dolby/DTS do přijímače nebo televizoru bez překódování a zachová prostorový zvuk. Pokud neslyšíte zvuk, vypněte.';
	@override String get audioPassthroughDescriptionApple => 'Použije nativní dekodér Dolby od Applu pro Dolby Digital Plus včetně Atmos. DTS a TrueHD se stále přehrávají jako vícekanálové PCM. Pokud neslyšíte zvuk, vypněte.';
	@override String get audioPassthroughDescriptionAppleSpatial => 'Použije nativní dekodér Dolby od Applu pro Dolby Digital Plus včetně Atmos. V iOS, iPadOS a tvOS 26 nebo novějších se TrueHD Atmos a DTS:X přehrávají jako prostorový zvuk. Ostatní stopy DTS a TrueHD se přehrávají jako vícekanálové PCM. Pokud neslyšíte zvuk, vypněte.';
	@override String get audioPassthroughOverriddenByNormalization => 'Vypnuto, dokud je zapnuté vyrovnání hlasitosti';
	@override String get audioChannelLimit => 'Zvukové kanály';
	@override String get audioChannelLimitDescription => 'Smíchá dekódovaný zvuk pro reproduktory, sluchátka nebo HDMI sestavy, které nepřehrají všechny kanály';
	@override String get audioChannelLimitOriginal => 'Původní';
	@override String get audioChannelLimitOriginalDescription => 'Přehraje všechny kanály ve stopě';
	@override String get audioChannelLimitSurround51 => 'Až 5.1';
	@override String get audioChannelLimitSurround51Description => 'Smíchá 7.1 na 5.1 pro televizory a přijímače, které přijímají pouze 5.1 PCM. Průchozí zvuk tím není dotčen.';
	@override String get audioChannelLimitStereo => 'Stereo';
	@override String get audioChannelLimitStereoDescription => 'Smíchá na dva kanály pro stereo reproduktory nebo sluchátka. Vypne průchozí zvuk.';
	@override String get downmixCenterBoost => 'Zesílení středového kanálu';
	@override String downmixCenterBoostValue({required Object db}) => '${db} dB';
	@override String get downmixCenterBoostLabel => 'Zesílení (dB)';
	@override String get downmixCenterBoostShort => 'dB';
	@override String get audioDownmixNormalize => 'Normalizovat hlasitost při downmixu';
	@override String get audioDownmixNormalizeDescription => 'Sníží úroveň mixu, aby nedošlo k přebuzení. Vypněte pro zachování původní hlasitosti (hlasité scény se mohou zkreslit).';
	@override String get dvConversionMode => 'Převod Dolby Vision';
	@override String get dvConversionModeDescription => 'Vyberte, jak se zpracují soubory Dolby Vision Profile 7.';
	@override String get dvConversionAuto => 'Automaticky';
	@override String get dvConversionNative => 'Nativní / vypnuto';
	@override String get dvConversionDv81 => 'P7 → P8.1';
	@override String get dvConversionHevcStrip => 'P7 → HEVC';
	@override String get dvConversionAutoDescription => 'Použije detekci možností zařízení a běžné záložní chování';
	@override String get dvConversionNativeDescription => 'Vynutí nativní DV7 a potlačí opakování s převodem DV';
	@override String get dvConversionDv81Description => 'Vynutí průběžný převod RPU na Dolby Vision profil 8.1';
	@override String get dvConversionHevcStripDescription => 'Odstraní vrstvy Dolby Vision RPU/EL a zobrazí čisté HEVC';
	@override String get disableDolbyVision => 'Vypnout Dolby Vision';
	@override String get disableDolbyVisionDescription => 'Pokud soubor obsahuje vrstvu HDR10 nebo HLG, přehraje ji místo Dolby Vision';
	@override String get hdrSdrConversion => 'Převod HDR na SDR';
	@override String get hdrSdrConversionDescription => 'Vyberte, co převádí video HDR, když displej HDR nezobrazí.';
	@override String get hdrSdrConversionAuto => 'Automaticky';
	@override String get hdrSdrConversionAutoDescription => 'Zařízení na Androidu 9 a novějším, přehrávač na starších verzích';
	@override String get hdrSdrConversionDevice => 'Zařízení';
	@override String get hdrSdrConversionDeviceDescription => 'Převádí videohardware vašeho zařízení. Nejrychlejší, ale barvy závisejí na zařízení';
	@override String get hdrSdrConversionPlayer => 'Přehrávač';
	@override String get hdrSdrConversionPlayerDescription => 'Převádí přehrávač. Konzistentní barvy, ale 4K se může sekat na slabších TV boxech';
	@override String get deinterlace => 'Odstranění prokládání';
	@override String get deinterlaceDescription => 'Odstraní artefakty „hřebenů“ z prokládaného videa (pouze přehrávač mpv)';
	@override String get deinterlaceOff => 'Vypnuto';
	@override String get deinterlaceOffDescription => 'Zobrazí prokládané video tak, jak je dekódováno';
	@override String get deinterlaceVideo => 'Video';
	@override String get deinterlaceVideoDescription => 'Změní každé půlsnímek na celý snímek. Pro video natočené pro televizi, například sport, zprávy a koncerty';
	@override String get deinterlaceFilm => 'Film';
	@override String get deinterlaceFilmDescription => 'Obnoví původní snímky filmu a animace převedených telecine na 29,97 sn./s, což je běžné u DVD ve formátu NTSC. Video natočené pro televizi se sekává. Živá TV používá Video';
	@override String get requireProfileSelectionOnOpen => 'Při otevření aplikace se ptát na profil';
	@override String get requireProfileSelectionOnOpenDescription => 'Zobrazí výběr profilu při každém otevření aplikace';
	@override String get forceTvMode => 'Vynutit režim TV';
	@override String get forceTvModeDescription => 'Vynutí rozvržení pro TV. Pro zařízení, která se nerozpoznají automaticky. Vyžaduje restart.';
	@override String get startInFullscreen => 'Spouštět na celou obrazovku';
	@override String get startInFullscreenDescription => 'Otevře Plezy po spuštění na celou obrazovku';
	@override String get exitFullscreenOnPlayerClose => 'Po zavření přehrávače ukončit celou obrazovku';
	@override String get exitFullscreenOnPlayerCloseDescription => 'Po zavření přehrávače videa automaticky ukončí režim celé obrazovky';
	@override String get autoHidePerformanceOverlay => 'Automaticky skrývat překryv s výkonem';
	@override String get autoHidePerformanceOverlayDescription => 'Překryv s výkonem zmizí spolu s ovládacími prvky přehrávání';
	@override String get showNavBarLabels => 'Zobrazit popisky navigační lišty';
	@override String get showNavBarLabelsDescription => 'Zobrazí textové popisky pod ikonami navigační lišty';
	@override String get startupSection => 'Úvodní sekce';
	@override String get showExploreTab => 'Zobrazit kartu Prozkoumat';
	@override String get showExploreTabDescription => 'Zobrazí kartu Prozkoumat s obsahem z Plex Discover a připojených trackerů';
	@override String get liveTvDefaultFavorites => 'Ve výchozím stavu oblíbené kanály';
	@override String get liveTvDefaultFavoritesDescription => 'Po otevření Živé TV zobrazí pouze oblíbené kanály';
	@override String get general => 'Obecné';
	@override String get generalDescription => 'Jazyk, spuštění a chování okna';
	@override String get languageAndRegion => 'Jazyk a region';
	@override String get startup => 'Spuštění';
	@override String get display => 'Zobrazení';
	@override String get libraryAndCards => 'Knihovna a karty';
	@override String get homeScreen => 'Domovská obrazovka';
	@override String get navigation => 'Navigace';
	@override String get window => 'Okno';
	@override String get liveTv => 'Živá TV';
	@override String get player => 'Přehrávač';
	@override String get videoAndDisplay => 'Video a displej';
	@override String get audio => 'Zvuk';
	@override String get quality => 'Kvalita';
	@override String get subtitles => 'Titulky';
	@override String get seekAndTiming => 'Přetáčení a časování';
	@override String get behavior => 'Chování';
	@override String get gestures => 'Gesta';
	@override String get gestureBrightnessSwipe => 'Jas přejetím';
	@override String get gestureBrightnessSwipeDescription => 'Přejetím nahoru nebo dolů po levém okraji upravíte jas';
	@override String get gestureVolumeSwipe => 'Hlasitost přejetím';
	@override String get gestureVolumeSwipeDescription => 'Přejetím nahoru nebo dolů po pravém okraji upravíte hlasitost';
	@override String get gesturePinchToZoom => 'Přiblížení štípnutím';
	@override String get gesturePinchToZoomDescription => 'Štípnutím na videu je přiblížíte nebo oddálíte';
	@override String get rememberBrightnessLevel => 'Pamatovat si úroveň jasu';
	@override String get rememberBrightnessLevelDescription => 'Spustí přehrávání s jasem nastaveným posledním přejetím';
	@override String get controls => 'Ovládání';
	@override String get rememberPlayerChanges => 'Pamatovat si změny v přehrávači';
	@override String get rememberPlayerChangesDescription => 'Kde se změna provedená během přehrávání uloží a odkud se znovu použije';
	@override String get scopePlaybackSpeed => 'Rychlost přehrávání';
	@override String get scopeShaderPreset => 'Předvolba shaderů';
	@override String get scopeAspectRatio => 'Poměr stran';
	@override String get scopeZoom => 'Přiblížení';
	@override String get scopeSyncOffsets => 'Synchronizace zvuku a titulků';
	@override String get playerScopeOff => 'Neukládat';
	@override String get playerScopeGlobal => 'Všude';
	@override String get playerScopeLibrary => 'Pro každou knihovnu';
	@override String get playerScopeTitle => 'Pro každý seriál nebo film';
	@override String get exportDialogTitle => 'Exportovat nastavení Plezy';
}

// Path: themeEditor
class _Translations$themeEditor$cs extends Translations$themeEditor$en {
	_Translations$themeEditor$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get builtIn => 'Vestavěné';
	@override String get presets => 'Předvolby';
	@override String get custom => 'Vlastní';
	@override String get customEmpty => 'Zatím nevytvořeno';
	@override String get editCustom => 'Upravit vlastní motiv';
	@override String get editCustomDescription => 'Vyberte si každou barvu sami';
	@override String get locked => 'Odemkněte s Balíčkem motivů a ikon';
	@override String get savedLocked => 'Uloženo — odemkne se s Balíčkem motivů a ikon';
	@override String get title => 'Vlastní motiv';
	@override String get startFrom => 'Vycházet z';
	@override String get startFromDescription => 'Zkopíruje všechny barvy z jiného motivu';
	@override String get colors => 'Barvy';
	@override String get preview => 'Náhled';
	@override late final _Translations$themeEditor$slots$cs slots = _Translations$themeEditor$slots$cs._(_root);
	@override String get opacity => 'Průhlednost';
	@override String get hexHint => '#RRGGBB nebo #AARRGGBB';
	@override String get fromOtherThemes => 'Z jiných motivů';
	@override String swatchLabel({required Object theme, required Object color}) => '${theme} ${color}';
	@override late final _Translations$themeEditor$contrast$cs contrast = _Translations$themeEditor$contrast$cs._(_root);
	@override String lowContrast({required Object pair, required Object ratio, required Object minimum}) => '${pair}: ${ratio}:1, pod doporučenou hodnotou ${minimum}:1';
	@override String get discardTitle => 'Zahodit změny?';
	@override String get discardMessage => 'Neuložené změny barev budou ztraceny.';
	@override String get discard => 'Zahodit';
	@override String previewCardTitle({required Object number}) => 'Epizoda ${number}';
	@override String previewCardSubtitle({required Object minutes}) => 'Zbývá ${minutes} min';
	@override String get previewSwitch => 'Automatické přehrávání';
	@override String get previewMutedText => 'Takto vypadá sekundární text';
}

// Path: search
class _Translations$search$cs extends Translations$search$en {
	_Translations$search$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get hint => 'Hledejte filmy, seriály, hudbu...';
	@override String get tryDifferentTerm => 'Zkuste jiný hledaný výraz';
	@override String get searchYourMedia => 'Prohledejte svá média';
	@override String get enterTitleActorOrKeyword => 'Zadejte název, herce nebo klíčové slovo';
	@override String get people => 'Lidé';
}

// Path: hotkeys
class _Translations$hotkeys$cs extends Translations$hotkeys$en {
	_Translations$hotkeys$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String setShortcutFor({required Object actionName}) => 'Nastavit zkratku pro akci ${actionName}';
	@override String get clearShortcut => 'Vymazat zkratku';
	@override String get noShortcutSet => 'Zkratka není nastavena';
	@override String get currentShortcut => 'Aktuální zkratka:';
	@override String get pressToRecord => 'Výběrem zahájíte záznam zkratky';
	@override String get recordingShortcut => 'Stiskněte nyní zkratku';
	@override late final _Translations$hotkeys$actions$cs actions = _Translations$hotkeys$actions$cs._(_root);
}

// Path: fileInfo
class _Translations$fileInfo$cs extends Translations$fileInfo$en {
	_Translations$fileInfo$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Informace o souboru';
	@override String get overview => 'Přehled';
	@override String get video => 'Video';
	@override String get audio => 'Zvuk';
	@override String get subtitles => 'Titulky';
	@override String get images => 'Vložené obrázky';
	@override String get dataStreams => 'Datové proudy';
	@override String get lyrics => 'Texty písní';
	@override String get file => 'Soubor';
	@override String get attachments => 'Přílohy';
	@override String get delivery => 'Doručení';
	@override String versionCounter({required Object index, required Object count}) => 'Verze ${index} z ${count}';
	@override String fileCounter({required Object index, required Object count}) => 'Soubor ${index} z ${count}';
	@override String get noStreams => 'Server pro tento soubor nehlásí žádné proudy.';
	@override String get copyPath => 'Kopírovat cestu';
	@override String get pathCopied => 'Cesta k souboru byla zkopírována';
	@override String get codec => 'Kodek';
	@override String get codecTag => 'Značka kodeku';
	@override String get resolution => 'Rozlišení';
	@override String get codedResolution => 'Kódované rozlišení';
	@override String get bitrate => 'Datový tok';
	@override String get frameRate => 'Snímková frekvence';
	@override String get rotation => 'Rotace';
	@override String get comment => 'Komentář';
	@override String get audioDescription => 'Zvukový popis';
	@override String get headerCompression => 'Komprese hlavičky';
	@override String get sidecarFile => 'Doprovodný soubor';
	@override String get transportTimestamp => 'Časová značka přenosu';
	@override String get displayOffset => 'Posun zobrazení';
	@override String get previewFailureCode => 'Kód selhání náhledu';
	@override String get previewRetries => 'Opakování náhledu';
	@override String get aspectRatio => 'Poměr stran';
	@override String get pixelAspectRatio => 'Poměr stran pixelu';
	@override String get profile => 'Profil';
	@override String get level => 'Úroveň';
	@override String get bitDepth => 'Bitová hloubka';
	@override String get pixelFormat => 'Formát pixelů';
	@override String get colorSpace => 'Barevný prostor';
	@override String get colorRange => 'Barevný rozsah';
	@override String get colorPrimaries => 'Barevné primárky';
	@override String get colorTransfer => 'Barevný přenos';
	@override String get chromaSubsampling => 'Podvzorkování chromatičnosti';
	@override String get chromaLocation => 'Umístění chromatičnosti';
	@override String get scanType => 'Typ řádkování';
	@override String get interlaced => 'Prokládané';
	@override String get anamorphic => 'Anamorfní';
	@override String get referenceFrames => 'Referenční snímky';
	@override String get dynamicRange => 'Dynamický rozsah';
	@override String get dolbyVision => 'Dolby Vision';
	@override String get dolbyVisionLevel => 'Úroveň Dolby Vision';
	@override String get dolbyVisionVersion => 'Verze Dolby Vision';
	@override String get dolbyVisionLayers => 'Vrstvy Dolby Vision';
	@override String get baseLayerCompatibility => 'Kompatibilita základní vrstvy';
	@override String get avcBitstream => 'Bitový proud AVC';
	@override String get nalLengthSize => 'Velikost délky NAL';
	@override String get scalingMatrix => 'Vlastní matice škálování';
	@override String get streamIdentifier => 'Identifikátor proudu';
	@override String get streamIndex => 'Index proudu';
	@override String get streamId => 'ID proudu';
	@override String get language => 'Jazyk';
	@override String get languageCode => 'Kód jazyka';
	@override String get streamTitle => 'Název stopy';
	@override String get channels => 'Kanály';
	@override String get sampleRate => 'Vzorkovací frekvence';
	@override String get spatialAudio => 'Prostorový zvuk';
	@override String get textBased => 'Textové';
	@override String get subtitleFormat => 'Formát doprovodného souboru';
	@override String get provider => 'Poskytovatel';
	@override String get matchScore => 'Skóre shody';
	@override String get externalDelivery => 'Lze poskytnout samostatně';
	@override String get sidecarPath => 'Cesta doprovodného souboru';
	@override String get sourceStream => 'Zkopírováno z';
	@override String get temporary => 'Dočasné';
	@override String get timeBase => 'Časová základna';
	@override String get overallBitrate => 'Celkový datový tok';
	@override String get path => 'Cesta';
	@override String get fileName => 'Název souboru';
	@override String get size => 'Velikost';
	@override String get totalSize => 'Celková velikost';
	@override String get container => 'Kontejner';
	@override String get duration => 'Délka';
	@override String get previewThumbnails => 'Náhledové miniatury';
	@override String get previewIndex => 'Index náhledů';
	@override String get packetLength => 'Délka paketu';
	@override String get filePresent => 'Soubor existuje';
	@override String get fileReadable => 'Čitelný pro server';
	@override String get streamPath => 'Cesta proudu';
	@override String get optimizedForStreaming => 'Optimalizováno pro streamování';
	@override String get has64bitOffsets => '64bitové offsety';
	@override String get protocol => 'Protokol';
	@override String get mediaType => 'Typ média';
	@override String get sourceKind => 'Typ zdroje';
	@override String get optimizedVersion => 'Optimalizovaná verze';
	@override String get optimizationTarget => 'Cíl optimalizace';
	@override String get deletedAt => 'Smazáno';
	@override String get remoteSource => 'Vzdálený zdroj';
	@override String get infiniteStream => 'Nekonečný proud';
	@override String get directPlay => 'Přímé přehrávání';
	@override String get directStream => 'Přímý proud';
	@override String get transcoding => 'Překódování';
	@override String get etag => 'ETag';
	@override String get versionId => 'ID verze';
	@override String get fileId => 'ID souboru';
	@override String get defaultAudioTrack => 'Výchozí zvuková stopa';
	@override String get defaultSubtitleTrack => 'Výchozí stopa titulků';
	@override String get subtitlesOff => 'Vypnuto';
	@override String get flagDefault => 'Výchozí';
	@override String get flagForced => 'Vynucené';
	@override String get flagSelected => 'Vybrané';
	@override String get flagExternal => 'Externí';
	@override String get flagHearingImpaired => 'Pro neslyšící';
	@override String get flagDub => 'Dabing';
	@override String get flagOriginal => 'Původní';
	@override String get channelsMono => 'Mono';
	@override String dolbyVisionProfile({required Object profile}) => 'Profil ${profile}';
}

// Path: mediaMenu
class _Translations$mediaMenu$cs extends Translations$mediaMenu$en {
	_Translations$mediaMenu$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get markAsWatched => 'Označit jako zhlédnuté';
	@override String get markAsUnwatched => 'Označit jako nezhlédnuté';
	@override String get removeFromContinueWatching => 'Odebrat z Pokračovat ve sledování';
	@override String get viewDetails => 'Zobrazit podrobnosti';
	@override String get goToSeries => 'Přejít na seriál';
	@override String get shufflePlay => 'Přehrát náhodně';
	@override String get shuffleNotAvailableOffline => 'Náhodné pořadí není offline dostupné';
	@override String get fileInfo => 'Informace o souboru';
	@override String get deleteEpisodeFromServer => 'Smazat epizodu ze serveru';
	@override String get deleteSeasonFromServer => 'Smazat sezónu ze serveru';
	@override String get deleteShowFromServer => 'Smazat seriál ze serveru';
	@override String get deleteMovieFromServer => 'Smazat film ze serveru';
	@override String get deleteEpisodeTitle => 'Smazat tuto epizodu?';
	@override String get deleteSeasonTitle => 'Smazat tuto sezónu?';
	@override String get deleteShowTitle => 'Smazat tento seriál?';
	@override String get deleteMovieTitle => 'Smazat tento film?';
	@override String get deleteEpisodeConfirm => 'Smazat epizodu';
	@override String get deleteSeasonConfirm => 'Smazat sezónu';
	@override String get deleteShowConfirm => 'Smazat seriál';
	@override String get deleteMovieConfirm => 'Smazat film';
	@override String get deleteAnyway => 'Přesto smazat';
	@override String confirmDeleteTarget({required Object title}) => 'Trvale smazat ${title} z vašeho serveru?';
	@override String get deleteMultipleWarning => 'Zahrnuje všechny epizody a jejich soubory.';
	@override String deleteEpisodeCountWarning({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: 'Tím se smaže ${n} epizoda a její soubor.',
		few: 'Tím se smažou všechny ${n} epizody a jejich soubory.',
		many: 'Tím se smaže všech ${n} epizod a jejich soubory.',
		other: 'Tím se smaže všech ${n} epizod a jejich soubory.',
	);
	@override String deleteMultiPartWarning({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: 'Tato položka je uložena jako ${n} soubor, který bude smazán.',
		few: 'Tato položka je uložena ve ${n} souborech a všechny budou smazány.',
		many: 'Tato položka je uložena ve ${n} souborech a všechny budou smazány.',
		other: 'Tato položka je uložena ve ${n} souborech a všechny budou smazány.',
	);
	@override String deleteSharedFileHeading({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: 'Další ${n} epizoda je uložena ve stejném souboru a bude také smazána:',
		few: 'Další ${n} epizody jsou uloženy ve stejném souboru a budou také smazány:',
		many: 'Dalších ${n} epizod je uloženo ve stejném souboru a bude také smazáno:',
		other: 'Dalších ${n} epizod je uloženo ve stejném souboru a bude také smazáno:',
	);
	@override String get deleteScopeUnverifiedProbeFailed => 'Plezy nemohlo zkontrolovat, které soubory se tím odstraní, takže může smazat víc než výše uvedenou položku. Zrušte akci a zkuste to znovu, nebo přesto smažte.';
	@override String get deleteScopeUnverifiedNoFileInfo => 'Server k této položce neposkytl informace o souborech, takže Plezy nemůže zkontrolovat, které soubory se tím odstraní. Může smazat víc než výše uvedenou položku.';
	@override String get mediaDeletedSuccessfully => 'Mediální položka byla smazána';
	@override String get mediaFailedToDelete => 'Mediální položku se nepodařilo smazat';
	@override String get mediaDeletionDisabledOnServer => 'Mazání médií je na tomto serveru vypnuto. Zapněte „Povolit mazání médií“ v nastavení Knihovny serveru.';
	@override String get rate => 'Ohodnotit';
	@override String get playFromBeginning => 'Přehrát od začátku';
	@override String get playVersion => 'Přehrát verzi...';
}

// Path: rateSheet
class _Translations$rateSheet$cs extends Translations$rateSheet$en {
	_Translations$rateSheet$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Ohodnotit';
	@override String get server => 'Server';
	@override String get favorite => 'Oblíbené';
	@override String get favorited => 'V oblíbených';
	@override String get saved => 'Uloženo';
	@override String get notAvailable => 'Nenalezena žádná shoda';
	@override String get noConnectedServices => 'Chcete-li hodnotit tam, připojte službu v Nastavení.';
}

// Path: accessibility
class _Translations$accessibility$cs extends Translations$accessibility$en {
	_Translations$accessibility$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String mediaCardMovie({required Object title}) => '${title}, film';
	@override String mediaCardShow({required Object title}) => '${title}, seriál';
	@override String mediaCardEpisode({required Object title, required Object episodeInfo}) => '${title}, ${episodeInfo}';
	@override String mediaCardSeason({required Object title, required Object seasonInfo}) => '${title}, ${seasonInfo}';
	@override String get mediaCardWatched => 'zhlédnuto';
	@override String mediaCardPartiallyWatched({required Object percent}) => 'zhlédnuto ${percent} procent';
	@override String get mediaCardUnwatched => 'nezhlédnuto';
	@override String get tapToPlay => 'Klepnutím přehrajete';
	@override String get decrease => 'Snížit';
	@override String get increase => 'Zvýšit';
	@override String decreaseValue({required Object label}) => 'Snížit: ${label}';
	@override String increaseValue({required Object label}) => 'Zvýšit: ${label}';
	@override String get hue => 'Odstín';
	@override String get saturation => 'Sytost';
	@override String get brightness => 'Jas';
	@override String get hexColor => 'Hex barva';
	@override String get expandText => 'Rozbalit text';
	@override String get collapseText => 'Sbalit text';
	@override String get alphabetNavigation => 'Navigace podle abecedy';
	@override String get alphabetScrollHint => 'Přejetím nahoru nebo dolů se posunete po písmenech';
	@override String rowColumnPosition({required Object row, required Object rowCount, required Object column, required Object columnCount}) => 'Řádek ${row} z ${rowCount}, sloupec ${column} z ${columnCount}';
	@override String rowPosition({required Object row, required Object rowCount}) => 'Řádek ${row} z ${rowCount}';
	@override String get autoScrollPlay => 'Spustit automatické posouvání';
	@override String get autoScrollPause => 'Pozastavit automatické posouvání';
	@override String get hueShort => 'O';
	@override String get saturationShort => 'S';
	@override String get valueShort => 'H';
}

// Path: tooltips
class _Translations$tooltips$cs extends Translations$tooltips$en {
	_Translations$tooltips$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get shufflePlay => 'Přehrát náhodně';
	@override String get playTrailer => 'Přehrát upoutávku';
	@override String get markAsWatched => 'Označit jako zhlédnuté';
	@override String get markAsUnwatched => 'Označit jako nezhlédnuté';
}

// Path: audioTracks
class _Translations$audioTracks$cs extends Translations$audioTracks$en {
	_Translations$audioTracks$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String track({required Object n}) => 'Zvuková stopa ${n}';
}

// Path: videoControls
class _Translations$videoControls$cs extends Translations$videoControls$en {
	_Translations$videoControls$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get audioLabel => 'Zvuk';
	@override String get subtitlesLabel => 'Titulky';
	@override String addTime({required Object amount, required Object unit}) => '+${amount}${unit}';
	@override String get letterbox => 'Letterbox';
	@override String get fillScreen => 'Vyplnit obrazovku';
	@override String get stretch => 'Roztáhnout';
	@override String get lockRotation => 'Zamknout otáčení';
	@override String get unlockRotation => 'Odemknout otáčení';
	@override String get timerActive => 'Časovač je aktivní';
	@override String playbackWillPauseIn({required Object duration}) => 'Přehrávání se pozastaví za ${duration}';
	@override String get sleepTimerEndOfVideo => 'Konec aktuálního videa';
	@override String get sleepTimerStopAtHeader => 'Zastavit v';
	@override String get sleepTimerDurationHeader => 'Časovač';
	@override String get playbackWillPauseAtEnd => 'Přehrávání se pozastaví na konci tohoto videa';
	@override String get stillWatching => 'Stále se díváte?';
	@override String pausingIn({required Object seconds}) => 'Pozastavení za ${seconds} s';
	@override String get continueWatching => 'Pokračovat';
	@override String get autoPlayNext => 'Automaticky přehrát další';
	@override String get playNext => 'Přehrát další';
	@override String get playButton => 'Přehrát';
	@override String get pauseButton => 'Pozastavit';
	@override String get playbackPaused => 'Pozastaveno';
	@override String get playbackResumed => 'Přehrává se';
	@override String get loadingVideo => 'Načítání videa';
	@override String get showPlaybackControls => 'Zobrazit ovládací prvky přehrávání';
	@override String get hidePlaybackControls => 'Skrýt ovládací prvky přehrávání';
	@override String seekBackwardButton({required Object seconds}) => 'Přetočit zpět o ${seconds} s';
	@override String seekForwardButton({required Object seconds}) => 'Přetočit vpřed o ${seconds} s';
	@override String get previousButton => 'Předchozí epizoda';
	@override String get nextButton => 'Další epizoda';
	@override String get previousChapterButton => 'Předchozí kapitola';
	@override String get nextChapterButton => 'Další kapitola';
	@override String get muteButton => 'Ztlumit';
	@override String get unmuteButton => 'Zrušit ztlumení';
	@override String get settingsButton => 'Nastavení přehrávání';
	@override String get tracksButton => 'Zvuk a titulky';
	@override String get chaptersButton => 'Kapitoly';
	@override String get versionQualityButton => 'Verze a kvalita';
	@override String get versionColumnHeader => 'Verze';
	@override String get qualityColumnHeader => 'Kvalita';
	@override String get qualityOriginal => 'Původní';
	@override String qualityPresetLabel({required Object resolution, required Object bitrate}) => '${resolution}p ${bitrate} Mb/s';
	@override String get transcodeUnavailableFallback => 'Překódování není dostupné — přehrává se původní kvalita';
	@override String get subtitleUnavailableFallback => 'Vybrané titulky se nepodařilo načíst — pokračuje se bez titulků';
	@override String get pipButton => 'Režim obraz v obraze';
	@override String get aspectRatioButton => 'Poměr stran';
	@override String get ambientLighting => 'Ambientní osvětlení';
	@override String get fullscreenButton => 'Přejít na celou obrazovku';
	@override String get exitFullscreenButton => 'Ukončit celou obrazovku';
	@override String get alwaysOnTopButton => 'Vždy nahoře';
	@override String get rotationLockButton => 'Zámek otáčení';
	@override String get lockScreen => 'Zamknout obrazovku';
	@override String get screenLockButton => 'Zámek obrazovky';
	@override String get tapToUnlock => 'Klepnutím odemknete';
	@override String get tapAgainToUnlock => 'Klepněte znovu pro odemknutí';
	@override String get timelineSlider => 'Časová osa videa';
	@override String get volumeSlider => 'Úroveň hlasitosti';
	@override String endsAt({required Object time}) => 'Skončí v ${time}';
	@override String get pipActive => 'Přehrává se v režimu obraz v obraze';
	@override String get pipFailed => 'Režim obraz v obraze se nepodařilo spustit';
	@override String get screenshotSaved => 'Snímek obrazovky byl uložen';
	@override String get screenshotFailed => 'Snímek obrazovky se nepodařilo pořídit';
	@override String zoomPercent({required Object percent}) => 'Přiblížení ${percent} %';
	@override String volumePercent({required Object percent}) => 'Hlasitost ${percent} %';
	@override late final _Translations$videoControls$pipErrors$cs pipErrors = _Translations$videoControls$pipErrors$cs._(_root);
	@override String get chapters => 'Kapitoly';
	@override String get noChaptersAvailable => 'Žádné kapitoly nejsou k dispozici';
	@override String get queue => 'Fronta';
	@override String get noQueueItems => 'Ve frontě nejsou žádné položky';
	@override String get noAudioDevicesAvailable => 'Žádná zvuková zařízení nejsou k dispozici';
	@override String get searchSubtitles => 'Hledat titulky';
	@override String get language => 'Jazyk';
	@override String get noSubtitlesFound => 'Nebyly nalezeny žádné titulky';
	@override String get subtitleDownloaded => 'Titulky byly staženy';
	@override String get subtitleDownloadedNotApplied => 'Titulky byly staženy, ale nepodařilo se je vybrat';
	@override String get subtitleDownloadFailed => 'Titulky se nepodařilo stáhnout';
	@override String get subtitleDownloadTimedOut => 'Titulky se včas neobjevily. Stahování se možná nezdařilo';
	@override String get searchLanguages => 'Hledat jazyky...';
	@override String get skipIntro => 'Přeskočit úvod';
	@override String get skipCredits => 'Přeskočit závěrečné titulky';
	@override String get nextEpisode => 'Další epizoda';
	@override String subtitleTrack({required Object n}) => 'Stopa ${n}';
	@override String subtitleFile({required Object name}) => 'Titulky ${name}';
	@override String forcedTrack({required Object label}) => '${label} (vynucené)';
	@override String get osdSubtitlesOff => 'Titulky: vypnuto';
	@override String osdSubtitles({required Object track}) => 'Titulky: ${track}';
	@override String osdAudio({required Object track}) => 'Zvuk: ${track}';
}

// Path: messages
class _Translations$messages$cs extends Translations$messages$en {
	_Translations$messages$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get markedAsWatched => 'Označeno jako zhlédnuté';
	@override String get markedAsUnwatched => 'Označeno jako nezhlédnuté';
	@override String get markedAsWatchedOffline => 'Označeno jako zhlédnuté (po připojení se synchronizuje)';
	@override String get markedAsUnwatchedOffline => 'Označeno jako nezhlédnuté (po připojení se synchronizuje)';
	@override String autoRemovedWatchedDownload({required Object title}) => 'Automaticky odebráno: ${title}';
	@override String autoRemovedWatchedDownloads({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: 'Automaticky odebráno ${n} zhlédnuté stažení',
		few: 'Automaticky odebrána ${n} zhlédnutá stažení',
		many: 'Automaticky odebráno ${n} zhlédnutých stažení',
		other: 'Automaticky odebráno ${n} zhlédnutých stažení',
	);
	@override String get removedFromContinueWatching => 'Odebráno z Pokračovat ve sledování';
	@override String errorLoading({required Object error}) => 'Chyba: ${error}';
	@override String get searchPartialResults => 'Některé mediální servery se nepodařilo prohledat. Zobrazují se dostupné výsledky.';
	@override String get streamInterrupted => 'Přenos byl přerušen. Stisknutím přehrávání nebo přetočením to zkuste znovu.';
	@override String get liveStreamInterrupted => 'Živý přenos byl přerušen. Stisknutím přehrávání to zkuste znovu.';
	@override String get fileInfoNotAvailable => 'Informace o souboru nejsou k dispozici';
	@override String get playbackAuthenticationRequired => 'Pro přehrání této položky se znovu přihlaste k mediálnímu serveru.';
	@override String get playbackServerUnavailable => 'Mediální server není dostupný. Zkuste to později.';
	@override String get playbackDataInvalid => 'Server vrátil neplatné informace o přehrávání.';
	@override String get playbackCancelled => 'Přehrávání bylo zrušeno.';
	@override String get playbackFailed => 'Přehrávání se nepodařilo spustit.';
	@override String playbackFailedDetail({required Object error}) => 'Přehrávání se nepodařilo spustit: ${error}';
	@override String get audioOutputFailed => 'Zvukový výstup přestal reagovat. Zkontrolujte zvukové připojení televizoru nebo přijímače; pokud nemají zvuk ani jiné aplikace, restartujte zařízení.';
	@override String get mediaUnavailable => 'Tento obsah již není dostupný.';
	@override String errorLoadingFileInfo({required Object error}) => 'Chyba při načítání informací o souboru: ${error}';
	@override String get errorLoadingSeries => 'Chyba při načítání seriálu';
	@override String get musicNotSupported => 'Přehrávání hudby zatím není podporováno';
	@override String get noDescriptionAvailable => 'Popis není k dispozici';
	@override String get noProfilesAvailable => 'Žádné profily nejsou k dispozici';
	@override String get contactAdminForProfiles => 'Pro přidání profilů kontaktujte správce serveru';
	@override String get unableToDetermineLibrarySection => 'Nepodařilo se určit sekci knihovny pro tuto položku';
	@override String get logsCleared => 'Protokoly byly vymazány';
	@override String get logsCopied => 'Protokoly byly zkopírovány do schránky';
	@override String get noLogsAvailable => 'Žádné protokoly nejsou k dispozici';
	@override String libraryScanning({required Object title}) => 'Prohledávání „${title}“...';
	@override String libraryScanStarted({required Object title}) => 'Prohledávání knihovny „${title}“ bylo zahájeno';
	@override String libraryScanFailed({required Object error}) => 'Knihovnu se nepodařilo prohledat: ${error}';
	@override String metadataRefreshing({required Object title}) => 'Obnovování metadat pro „${title}“...';
	@override String metadataRefreshStarted({required Object title}) => 'Obnovení metadat pro „${title}“ bylo zahájeno';
	@override String metadataRefreshFailed({required Object error}) => 'Metadata se nepodařilo obnovit: ${error}';
	@override String get logoutConfirm => 'Opravdu se chcete odhlásit?';
	@override String get noSeasonsFound => 'Nebyly nalezeny žádné sezóny';
	@override String get seasonsLoadFailed => 'Sezóny se nepodařilo načíst';
	@override String get noEpisodesFound => 'V první sezóně nebyly nalezeny žádné epizody';
	@override String get noEpisodesFoundGeneral => 'Nebyly nalezeny žádné epizody';
	@override String get episodesLoadFailed => 'Epizody se nepodařilo načíst';
	@override String get noResultsFound => 'Nebyly nalezeny žádné výsledky';
	@override String sleepTimerSet({required Object label}) => 'Časovač vypnutí nastaven na ${label}';
	@override String get noItemsAvailable => 'Žádné položky nejsou k dispozici';
	@override String get failedToCreatePlayQueueNoItems => 'Frontu přehrávání se nepodařilo vytvořit — žádné položky';
	@override String failedPlayback({required Object action, required Object error}) => 'Akce „${action}“ se nezdařila: ${error}';
	@override String get switchingToCompatiblePlayer => 'Přepínání na kompatibilní přehrávač...';
	@override String get serverLimitTitle => 'Přehrávání se nezdařilo';
	@override String get serverLimitBody => 'Chyba serveru (HTTP 500). Toto sezení pravděpodobně odmítl limit přenosové kapacity nebo překódování. Požádejte vlastníka o jeho úpravu.';
	@override String get serverLimitTranscode => 'Zkusit překódování';
	@override String get mediaUnreadableTitle => 'Soubor není dostupný';
	@override String get mediaUnreadableBody => 'Server tuto položku našel, ale nepodařilo se mu přečíst její soubor (HTTP 404). Soubor byl pravděpodobně přesunut, smazán nebo je jeho úložiště offline. Požádejte vlastníka serveru, aby soubor zkontroloval a znovu prohledal knihovnu.';
	@override String get serverBusyTitle => 'Přenos není dostupný';
	@override String get serverBusyBody => 'Server opakovaně odmítal tento soubor streamovat (HTTP 503). Možná se restartuje, je vytížený nebo je úložiště souboru offline. Zkuste to za chvíli znovu — pokud potíže přetrvávají, požádejte vlastníka serveru, aby zkontroloval server a úložiště souboru.';
	@override String get playbackNotAllowedTitle => 'Přehrávání není povoleno';
	@override String get playbackNotAllowedBody => 'Server odmítl tuto položku streamovat (HTTP 403). Váš účet možná nemá oprávnění ji přehrát, nebo server povoluje přehrávání pouze v místní síti.';
	@override String get logsUploaded => 'Protokoly byly nahrány';
	@override String get logsUploadFailed => 'Protokoly se nepodařilo nahrát';
	@override String get logId => 'ID protokolu';
	@override String get burnedSubtitlesUseMenu => 'Titulky jsou vpáleny do tohoto proudu. Změňte je v nabídce titulků.';
	@override String get noVideoUrl => 'Adresa URL videa není k dispozici';
	@override String get playbackNoMediaSources => 'Server nevrátil žádné přehratelné zdroje médií';
	@override String get playbackDataNotPrepared => 'Přehrávání bylo spuštěno dříve, než byla data připravena';
	@override String get streamSelectionUnavailable => 'Výběr proudů není pro tento zdroj dostupný';
	@override String get streamSelectionFailed => 'Vybrané proudy se nepodařilo použít';
	@override String get trackSelectionNotRemembered => 'Tato volba stopy platí pouze pro aktuální přehrávání.';
	@override String get serverUnavailableForProfile => 'Pro aktivní profil není dostupný žádný server';
}

// Path: subtitlingStyling
class _Translations$subtitlingStyling$cs extends Translations$subtitlingStyling$en {
	_Translations$subtitlingStyling$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get text => 'Text';
	@override String get border => 'Okraj';
	@override String get background => 'Pozadí';
	@override String get fontSize => 'Velikost písma';
	@override String get textColor => 'Barva textu';
	@override String get borderSize => 'Velikost okraje';
	@override String get borderColor => 'Barva okraje';
	@override String get backgroundOpacity => 'Průhlednost pozadí';
	@override String get backgroundColor => 'Barva pozadí';
	@override String get position => 'Pozice';
	@override String get assOverride => 'Přepsání ASS';
	@override String get overrideScale => 'Měřítko';
	@override String get overrideForce => 'Vynutit';
	@override String get overrideStrip => 'Odstranit styl';
	@override String get positionTop => 'Nahoře';
	@override String get positionBottom => 'Dole';
	@override String get useMargins => 'Použít okraje';
	@override String get useMarginsDescription => 'Povolí textové titulky i v prostoru mimo video. Stylizované titulky mohou zachovat své původní umístění.';
	@override String get anchorToScreen => 'Ukotvit k obrazovce';
	@override String get anchorToScreenDescription => 'Zobrazí textové titulky v černých pruzích pod širokoúhlým videem';
	@override String get bold => 'Tučné';
	@override String get italic => 'Kurzíva';
	@override String get renderResolution => 'Rozlišení vykreslování';
	@override String get renderResolutionScreen => 'Rozlišení obrazovky';
	@override String get renderResolutionVideo => 'Rozlišení videa';
}

// Path: mpvConfig
class _Translations$mpvConfig$cs extends Translations$mpvConfig$en {
	_Translations$mpvConfig$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'mpv.conf';
	@override String get description => 'Pokročilá nastavení přehrávače videa';
	@override String get presets => 'Předvolby';
	@override String get noPresets => 'Žádné uložené předvolby';
	@override String get saveAsPreset => 'Uložit jako předvolbu...';
	@override String get presetName => 'Název předvolby';
	@override String get presetNameHint => 'Zadejte název této předvolby';
	@override String get loadPreset => 'Načíst';
	@override String get deletePreset => 'Smazat';
	@override String get presetSaved => 'Předvolba byla uložena';
	@override String get presetLoaded => 'Předvolba byla načtena';
	@override String get presetDeleted => 'Předvolba byla smazána';
	@override String get confirmDeletePreset => 'Opravdu chcete tuto předvolbu smazat?';
	@override String get configPlaceholder => 'gpu-api=vulkan\nhwdec=auto\n# komentář';
	@override String get lineHint => 'volba=hodnota';
	@override String get addLine => 'Přidat řádek';
	@override String get removeLine => 'Odebrat řádek';
	@override String get embeddedVoHint => 'vo, gpu-context a gpu-api se v Linuxu ignorují: vložené video se vždy vykresluje přes vo=libmpv na video plane a gpu-next (který vyžadují výpočetní shadery jako ArtCNN) se vloženě spustit nedá.';
}

// Path: dialog
class _Translations$dialog$cs extends Translations$dialog$en {
	_Translations$dialog$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get confirmAction => 'Potvrdit akci';
}

// Path: profiles
class _Translations$profiles$cs extends Translations$profiles$en {
	_Translations$profiles$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get addPlezyProfile => 'Přidat profil Plezy';
	@override String get switchingProfile => 'Přepínání profilu…';
	@override String get deleteThisProfileTitle => 'Smazat tento profil?';
	@override String deleteThisProfileMessage({required Object displayName}) => 'Odebere profil ${displayName}. Připojení to neovlivní.';
	@override String get active => 'Aktivní';
	@override String get manage => 'Spravovat';
	@override String get delete => 'Smazat';
	@override String get signOut => 'Odhlásit se';
	@override String get signOutPlexTitle => 'Odhlásit se z Plexu?';
	@override String signOutPlexMessage({required Object displayName}) => 'Odebrat ${displayName} a všechny uživatele Plex Home? Kdykoli se můžete znovu přihlásit.';
	@override String get signOutPlexDeleteDownloads => 'Smazat také stažené položky';
	@override String get signOutPlexDeleteDownloadsDescription => 'Jinak zůstanou na tomto zařízení a vrátí se, když se k tomuto účtu znovu přihlásíte.';
	@override String get signedOutPlex => 'Odhlášení z Plexu proběhlo.';
	@override String get signOutFailed => 'Odhlášení se nezdařilo.';
	@override String get sectionTitle => 'Profily';
	@override String get summarySingle => 'Přidejte profily a kombinujte spravované uživatele a místní identity';
	@override String summaryMultipleWithActive({required Object count, required Object activeName}) => 'Počet profilů: ${count} · aktivní: ${activeName}';
	@override String summaryMultiple({required Object count}) => 'Počet profilů: ${count}';
	@override String get removeConnectionTitle => 'Odebrat připojení?';
	@override String removeConnectionMessage({required Object displayName, required Object connectionLabel}) => 'Odebere profilu ${displayName} přístup k ${connectionLabel}. Ostatní profily jej zachovají.';
	@override String get deleteProfileTitle => 'Smazat profil?';
	@override String deleteProfileMessage({required Object displayName}) => 'Odebere profil ${displayName} a jeho připojení. Servery zůstanou dostupné.';
	@override String get profileNameLabel => 'Název profilu';
	@override String get pinProtectionLabel => 'Ochrana PINem';
	@override String get pinManagedByPlex => 'PIN spravuje Plex. Upravte jej na plex.tv.';
	@override String get noPinSetEditOnPlex => 'PIN není nastaven. Chcete-li jej vyžadovat, upravte uživatele domácnosti na plex.tv.';
	@override String get setPin => 'Nastavit PIN';
	@override String get setPinTitle => 'Nastavit PIN';
	@override String get confirmPinTitle => 'Potvrdit PIN';
	@override String get pinSet => 'PIN byl nastaven';
	@override String get changePin => 'Změnit';
	@override String get removePin => 'Odebrat';
	@override String get connectionsLabel => 'Připojení';
	@override String get add => 'Přidat';
	@override String get deleteProfileButton => 'Smazat profil';
	@override String get noConnectionsHint => 'Žádná připojení — přidejte jedno, abyste mohli tento profil používat.';
	@override String get noConnections => 'Žádná připojení';
	@override String get plexHomeAccount => 'Účet Plex Home';
	@override String plexAccountChip({required Object account}) => 'Účet Plex: ${account}';
	@override String plexAccountUserChip({required Object user, required Object account}) => '${user} přes ${account}';
	@override String get connectionDefault => 'Výchozí';
	@override String connectionAs({required Object displayName}) => 'jako ${displayName}';
	@override String get makeDefault => 'Nastavit jako výchozí';
	@override String get removeConnection => 'Odebrat';
	@override String get profileRenamed => 'Profil byl přejmenován.';
	@override String borrowAddTo({required Object displayName}) => 'Přidat k profilu ${displayName}';
	@override String get borrowExplain => 'Půjčte si připojení z jiného profilu. Profily chráněné PINem vyžadují PIN.';
	@override String get borrowEmpty => 'Zatím není co půjčit.';
	@override String get borrowEmptySubtitle => 'Nejprve připojte Plex, Jellyfin nebo Emby k jinému profilu.';
	@override String get borrowLoadFailed => 'Dostupná připojení se nepodařilo načíst. Zkuste to znovu.';
	@override String borrowFromProfile({required Object displayName}) => 'Z profilu ${displayName}';
	@override String get borrowConnectionBorrowed => 'Připojení bylo půjčeno.';
	@override String get borrowFailed => 'Připojení se nepodařilo půjčit.';
	@override String get incorrectPin => 'Nesprávný PIN.';
	@override String get incorrectPinTryAgain => 'Nesprávný PIN. Zkuste to prosím znovu.';
	@override String get sourceProfileMissingParentAccount => 'Zdrojovému profilu chybí nadřazený účet.';
	@override String get failedToLoadHomeUsers => 'Uživatele Plex Home se nepodařilo načíst. Zkontrolujte připojení a zkuste to znovu.';
	@override String get failedToVerifyPin => 'PIN se nepodařilo ověřit.';
	@override String get newProfile => 'Nový profil';
	@override String get profileNameHint => 'např. Hosté, Děti, Obývák';
	@override String get pinProtectionOptional => 'Ochrana PINem (volitelné)';
	@override String get pinExplain => 'K přepnutí profilů je potřeba čtyřmístný PIN.';
	@override String get continueButton => 'Pokračovat';
	@override String get pinsDontMatch => 'PINy se neshodují';
	@override String get tokenIdentityMismatch => 'Token profilu Plex odkazoval na neočekávaný server';
}

// Path: connections
class _Translations$connections$cs extends Translations$connections$en {
	_Translations$connections$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get sectionTitle => 'Připojení';
	@override String get addConnection => 'Přidat připojení';
	@override String get addConnectionSubtitleNoProfile => 'Přihlaste se přes Plex nebo připojte server Jellyfin či Emby';
	@override String addConnectionSubtitleScoped({required Object displayName}) => 'Přidat k profilu ${displayName}: Plex, Jellyfin, Emby nebo připojení jiného profilu';
	@override String sessionExpiredOne({required Object name}) => 'Platnost přihlášení k serveru ${name} vypršela';
	@override String sessionExpiredMany({required Object count}) => 'Platnost přihlášení vypršela u serverů: ${count}';
	@override String accessDeniedOne({required Object name}) => 'Server ${name} odepřel přístup pro tento účet';
	@override String accessDeniedMany({required Object count}) => 'Servery, které odepřely přístup pro tento účet: ${count}';
	@override String get signInAgain => 'Přihlásit se znovu';
	@override String editMediaBrowserTitle({required Object product}) => 'Upravit připojení ${product}';
	@override String editMediaBrowserIntro({required Object serverName}) => 'Přidejte nebo odeberte adresy URL serveru ${serverName}. Plezy použije dostupnou adresu s nejnižší latencí.';
}

// Path: accountPreferences
class _Translations$accountPreferences$cs extends Translations$accountPreferences$en {
	_Translations$accountPreferences$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get sectionTitle => 'Předvolby účtu';
	@override String hubSubtitleSingle({required Object account}) => 'Možnosti zvuku, titulků a knihovny uložené v účtu ${account}';
	@override String hubSubtitleMultiple({required Object count}) => 'Možnosti zvuku, titulků a knihovny uložené v účtech: ${count}';
	@override String get pickAccount => 'Každý účet ukládá vlastní předvolby. Vyberte ten, který chcete upravit.';
	@override String get storedOnAccount => 'Tyto možnosti jsou uloženy přímo v účtu, takže je používá každá aplikace přihlášená k tomuto účtu — včetně Plezy na vašich ostatních zařízeních.';
	@override String get noAccounts => 'Žádné účty k nastavení';
	@override String get noAccountsHint => 'Přihlaste se k Plexu nebo připojte server Jellyfin či Emby a předvolby uložené v tomto účtu se zobrazí zde.';
	@override String get unavailable => 'Tento účet je nedostupný';
	@override String get loadFailed => 'Tyto předvolby se nepodařilo načíst';
	@override String get noPreference => 'Bez preference';
	@override String get notSet => 'Nenastaveno';
	@override late final _Translations$accountPreferences$groups$cs groups = _Translations$accountPreferences$groups$cs._(_root);
	@override String get preferredAudioLanguage => 'Preferovaný jazyk zvuku';
	@override String get autoSelectAudio => 'Vybírat zvuk podle jazyka';
	@override String get autoSelectAudioDescription => 'Při vypnutí se ponechá zvuková stopa, kterou soubor označuje jako výchozí.';
	@override String get preferredSubtitleLanguage => 'Preferovaný jazyk titulků';
	@override String get subtitleMode => 'Zapnout titulky';
	@override late final _Translations$accountPreferences$subtitleModes$cs subtitleModes = _Translations$accountPreferences$subtitleModes$cs._(_root);
	@override String get subtitleAccessibility => 'Titulky pro neslyšící (SDH)';
	@override late final _Translations$accountPreferences$subtitleAccessibilityOptions$cs subtitleAccessibilityOptions = _Translations$accountPreferences$subtitleAccessibilityOptions$cs._(_root);
	@override String get forcedSubtitles => 'Vynucené titulky';
	@override late final _Translations$accountPreferences$forcedSubtitleOptions$cs forcedSubtitleOptions = _Translations$accountPreferences$forcedSubtitleOptions$cs._(_root);
	@override String get displayMissingEpisodes => 'Zobrazit chybějící epizody';
	@override String get displayMissingEpisodesDescription => 'Zobrazí epizody, o kterých server ví, ale nemá pro ně soubor.';
	@override String get hidePlayedInLatest => 'Skrýt zhlédnuté položky v Nejnovější';
	@override String get hidePlayedInLatestDescription => 'Vynechá již zhlédnuté položky z řad Nejnovější na serveru.';
	@override String get displayCollectionsView => 'Zobrazit pohled Kolekce';
	@override String get displayCollectionsViewDescription => 'Nabídne pohled Kolekce serveru vedle vašich knihoven.';
	@override String get rewatchingInNextUp => 'Ponechat znovu sledované seriály v Další na řadě';
	@override String get rewatchingInNextUpDescription => 'Když seriál dokoukáte a začnete jej znovu, Další na řadě bude sledovat opakované zhlédnutí místo vyřazení seriálu.';
	@override String get watchedIndicator => 'Indikátory zhlédnutí';
	@override late final _Translations$accountPreferences$watchedIndicatorOptions$cs watchedIndicatorOptions = _Translations$accountPreferences$watchedIndicatorOptions$cs._(_root);
	@override String get mediaReviewsVisibility => 'Hodnocení a recenze';
	@override late final _Translations$accountPreferences$mediaReviewsOptions$cs mediaReviewsOptions = _Translations$accountPreferences$mediaReviewsOptions$cs._(_root);
}

// Path: discover
class _Translations$discover$cs extends Translations$discover$en {
	_Translations$discover$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Objevovat';
	@override String get noContentAvailable => 'Žádný obsah není k dispozici';
	@override String get addMediaToLibraries => 'Přidejte do svých knihoven nějaká média';
	@override String get continueWatching => 'Pokračovat ve sledování';
	@override String continueWatchingIn({required Object library}) => 'Pokračovat ve sledování v knihovně ${library}';
	@override String get selectVersion => 'Vybrat verzi';
	@override String get nextUp => 'Další na řadě';
	@override String nextUpIn({required Object library}) => 'Další na řadě v knihovně ${library}';
	@override String get recentlyAdded => 'Nedávno přidané';
	@override String recentlyAddedIn({required Object library}) => 'Nedávno přidané v knihovně ${library}';
	@override String latestAlbumsIn({required Object library}) => 'Nejnovější alba v knihovně ${library}';
	@override String recentlyPlayedIn({required Object library}) => 'Nedávno přehrávané v knihovně ${library}';
	@override String mostPlayedIn({required Object library}) => 'Nejpřehrávanější v knihovně ${library}';
	@override String playEpisode({required Object season, required Object episode}) => 'S${season}E${episode}';
	@override String get overview => 'Přehled';
	@override String get cast => 'Herci';
	@override String get extras => 'Upoutávky a bonusy';
	@override String get studio => 'Studio';
	@override String get rating => 'Hodnocení';
	@override String get director => 'Režisér';
	@override String get directors => 'Režiséři';
	@override String get movie => 'Film';
	@override String get tvShow => 'Seriál';
	@override String minutesLeft({required Object minutes}) => 'Zbývá ${minutes} min';
	@override String get moreLikeThis => 'Podobné tituly';
	@override String titleCount({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: '${n} titul',
		few: '${n} tituly',
		many: '${n} titulu',
		other: '${n} titulů',
	);
	@override late final _Translations$discover$person$cs person = _Translations$discover$person$cs._(_root);
}

// Path: errors
class _Translations$errors$cs extends Translations$errors$en {
	_Translations$errors$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String searchFailed({required Object error}) => 'Hledání se nezdařilo: ${error}';
	@override String get searchUnavailable => 'Hledání nemohlo kontaktovat žádný mediální server.';
	@override String connectionTimeout({required Object context}) => 'Vypršel časový limit připojení při načítání: ${context}';
	@override String get connectionFailed => 'Nepodařilo se připojit k mediálnímu serveru';
	@override String unableToLoad({required Object context}) => 'Nepodařilo se načíst: ${context}. Zkuste to prosím znovu.';
	@override String get noClientAvailable => 'Není dostupný žádný klient';
	@override String get pleaseEnterToken => 'Zadejte prosím token';
	@override String get invalidToken => 'Neplatný token';
	@override String failedToVerifyToken({required Object error}) => 'Token se nepodařilo ověřit: ${error}';
	@override String failedToSwitchProfile({required Object displayName}) => 'Nepodařilo se přepnout na profil ${displayName}';
	@override String failedToDeleteProfile({required Object displayName}) => 'Nepodařilo se smazat profil ${displayName}';
	@override String get failedToRate => 'Hodnocení se nepodařilo aktualizovat';
	@override String get reasonTimedOut => 'vypršel časový limit připojení';
	@override String get reasonUnreachable => 'server se nepodařilo kontaktovat';
	@override String get reasonRefused => 'server požadavek odmítl';
	@override String get reasonNotFound => 'položka již na serveru není';
	@override String get reasonServerError => 'server nahlásil chybu';
	@override String get reasonCancelled => 'požadavek byl zrušen';
	@override String get reasonUnexpected => 'došlo k neočekávané chybě';
}

// Path: libraries
class _Translations$libraries$cs extends Translations$libraries$en {
	_Translations$libraries$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Knihovny';
	@override String get fallbackTitle => 'Knihovna';
	@override String get scanLibraryFiles => 'Prohledat soubory knihovny';
	@override String get scanLibrary => 'Prohledat knihovnu';
	@override String get analyze => 'Analyzovat';
	@override String get analyzeLibrary => 'Analyzovat knihovnu';
	@override String get refreshMetadata => 'Obnovit metadata';
	@override String get emptyTrash => 'Vysypat koš';
	@override String emptyingTrash({required Object title}) => 'Vysypávání koše pro „${title}“...';
	@override String trashEmptied({required Object title}) => 'Koš pro „${title}“ byl vysypán';
	@override String failedToEmptyTrash({required Object error}) => 'Koš se nepodařilo vysypat: ${error}';
	@override String analyzing({required Object title}) => 'Analyzování knihovny „${title}“...';
	@override String analysisStarted({required Object title}) => 'Analýza knihovny „${title}“ byla zahájena';
	@override String failedToAnalyze({required Object error}) => 'Knihovnu se nepodařilo analyzovat: ${error}';
	@override String get noLibrariesFound => 'Nebyly nalezeny žádné knihovny';
	@override String get allLibrariesHidden => 'Všechny knihovny jsou skryté';
	@override String hiddenLibrariesCount({required Object count}) => 'Skryté knihovny (${count})';
	@override String get thisLibraryIsEmpty => 'Tato knihovna je prázdná';
	@override String get noItemsMatchFilters => 'Aktivním filtrům neodpovídá žádná položka';
	@override String get resetFilters => 'Obnovit filtry';
	@override String get all => 'Vše';
	@override String get clearAll => 'Vymazat vše';
	@override String scanLibraryConfirm({required Object title}) => 'Opravdu chcete prohledat knihovnu „${title}“?';
	@override String analyzeLibraryConfirm({required Object title}) => 'Opravdu chcete analyzovat knihovnu „${title}“?';
	@override String refreshMetadataConfirm({required Object title}) => 'Opravdu chcete obnovit metadata knihovny „${title}“?';
	@override String emptyTrashConfirm({required Object title}) => 'Opravdu chcete vysypat koš knihovny „${title}“?';
	@override String get manageLibraries => 'Spravovat knihovny';
	@override String get sort => 'Řadit';
	@override String get sortBy => 'Řadit podle';
	@override String get filters => 'Filtry';
	@override String get confirmActionMessage => 'Opravdu chcete tuto akci provést?';
	@override String get showLibrary => 'Zobrazit knihovnu';
	@override String get hideLibrary => 'Skrýt knihovnu';
	@override String get libraryOptions => 'Možnosti knihovny';
	@override String get shuffleLibrary => 'Náhodně přehrát knihovnu';
	@override String get content => 'obsah knihovny';
	@override String get selectLibrary => 'Vybrat knihovnu';
	@override String filtersWithCount({required Object count}) => 'Filtry (${count})';
	@override String get noRecommendations => 'Žádná doporučení nejsou k dispozici';
	@override String get noCollections => 'V této knihovně nejsou žádné kolekce';
	@override String get noGenres => 'V této knihovně nejsou žádné žánry';
	@override String get noFoldersFound => 'Nebyly nalezeny žádné složky';
	@override String get folders => 'složky';
	@override late final _Translations$libraries$tabs$cs tabs = _Translations$libraries$tabs$cs._(_root);
	@override late final _Translations$libraries$groupings$cs groupings = _Translations$libraries$groupings$cs._(_root);
	@override late final _Translations$libraries$filterCategories$cs filterCategories = _Translations$libraries$filterCategories$cs._(_root);
	@override late final _Translations$libraries$sortLabels$cs sortLabels = _Translations$libraries$sortLabels$cs._(_root);
	@override late final _Translations$libraries$advancedFilters$cs advancedFilters = _Translations$libraries$advancedFilters$cs._(_root);
}

// Path: about
class _Translations$about$cs extends Translations$about$en {
	_Translations$about$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'O aplikaci';
	@override String get openSourceLicenses => 'Licence open source';
	@override String versionLabel({required Object version}) => 'Verze ${version}';
	@override String get appDescription => 'Moderní klient pro Plex, Jellyfin a Emby ve Flutteru';
	@override String get viewLicensesDescription => 'Zobrazit licence knihoven třetích stran';
}

// Path: serverSelection
class _Translations$serverSelection$cs extends Translations$serverSelection$en {
	_Translations$serverSelection$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String noServersFoundForAccount({required Object username, required Object email}) => 'Pro uživatele ${username} (${email}) nebyly nalezeny žádné servery';
	@override String failedToLoadServers({required Object error}) => 'Servery se nepodařilo načíst: ${error}';
	@override String get noValidServers => 'V tomto účtu nebyly nalezeny žádné použitelné servery';
}

// Path: hubDetail
class _Translations$hubDetail$cs extends Translations$hubDetail$en {
	_Translations$hubDetail$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Název';
	@override String get releaseYear => 'Rok vydání';
	@override String get dateAdded => 'Datum přidání';
	@override String get rating => 'Hodnocení';
	@override String get noItemsFound => 'Nebyly nalezeny žádné položky';
}

// Path: logs
class _Translations$logs$cs extends Translations$logs$en {
	_Translations$logs$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get clearLogs => 'Vymazat protokoly';
	@override String get copyLogs => 'Kopírovat protokoly';
	@override String get uploadLogs => 'Nahrát protokoly';
}

// Path: startup
class _Translations$startup$cs extends Translations$startup$en {
	_Translations$startup$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get failedTitle => 'Plezy se nepodařilo spustit';
	@override String get failedBody => 'Při spouštění se něco pokazilo. Podrobnosti níže ukazují, co selhalo.';
	@override String get failedBodyRepairable => 'Soubor s uloženým nastavením Plezy je poškozený a je třeba jej znovu vytvořit, aby se Plezy mohlo spustit. Opakování nepomůže — zvolte Opravit úložiště.';
	@override String get phaseLabel => 'Krok';
	@override String get showDetails => 'Zobrazit podrobnosti';
	@override String get hideDetails => 'Skrýt podrobnosti';
	@override String get copyDetails => 'Kopírovat podrobnosti';
	@override String get detailsCopied => 'Podrobnosti byly zkopírovány do schránky';
	@override String get uploadDetails => 'Nahrát podrobnosti';
	@override String get repairStorage => 'Opravit úložiště';
	@override String get repairTitle => 'Opravit uložená data?';
	@override String get repairBodyCommon => 'Soubor s nastavením Plezy je poškozený a nelze jej přečíst. Opravou se každé nastavení vrátí na výchozí hodnotu.';
	@override String get repairBodyOneCredential => 'Jedno uložené přihlášení je poškozené a nelze je přečíst. Oprava odebere pouze to jedno; ostatní nastavení zůstanou beze změny.';
	@override String get repairBodySignInsKept => 'Vaše servery a profily by měly zůstat přihlášené.';
	@override String get repairBodySignInsLost => 'Klíč chránící vaše uložená přihlášení nelze z tohoto souboru obnovit, takže se budete muset ke všem serverům a profilům přihlásit znovu. Na vašem mediálním serveru se nic nezmění.';
	@override String get repairBodySessionsUncertain => 'Trackery (MAL, AniList, Simkl, Trakt) a Seerr jsou uloženy odděleně a mohou, ale nemusí zůstat zachovány. Plezy vám přesně sdělí, co zachovalo.';
	@override String get repairConfirm => 'Opravit';
	@override String get repairSucceeded => 'Úložiště bylo opraveno';
	@override String get repairNeedsRestart => 'Úložiště bylo opraveno — je nutný restart';
	@override String get restartRequiredBody => 'Vaše data byla opravena, ale Plezy se musí spustit znovu, aby je mohlo používat. Zavřete Plezy a otevřete je znovu.';
	@override String get quitPlezy => 'Ukončit Plezy';
	@override String get repairFailed => 'Oprava se nezdařila';
	@override String get repairKeptSignIns => 'Vaše servery a profily jsou stále přihlášené.';
	@override String get repairLostSignIns => 'Klíč chránící vaše uložená přihlášení se nepodařilo obnovit. Budete se muset ke všem serverům a profilům přihlásit znovu.';
	@override String get repairLostSessions => 'Alespoň jedno připojení trackeru nebo Seerr bylo ztraceno a je třeba jej znovu připojit.';
	@override String get backupTitle => 'Kopie poškozeného souboru byla zachována';
	@override String get backupWarning => 'Obsahuje vaše přihlašovací údaje. Nenahrávejte ji ani nesdílejte.';
	@override String get deleteBackup => 'Smazat kopii';
	@override String get backupDeleted => 'Kopie byla smazána.';
	@override String get previousFailureTitle => 'Plezy se minule nepodařilo spustit';
}

// Path: licenses
class _Translations$licenses$cs extends Translations$licenses$en {
	_Translations$licenses$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get relatedPackages => 'Související balíčky';
	@override String get license => 'Licence';
	@override String licenseNumber({required Object number}) => 'Licence ${number}';
	@override String licensesCount({required Object count}) => 'Počet licencí: ${count}';
}

// Path: navigation
class _Translations$navigation$cs extends Translations$navigation$en {
	_Translations$navigation$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get libraries => 'Knihovny';
	@override String get downloads => 'Stažené';
	@override String get liveTv => 'Živá TV';
	@override String get explore => 'Prozkoumat';
}

// Path: explore
class _Translations$explore$cs extends Translations$explore$en {
	_Translations$explore$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Prozkoumat';
	@override String get selectSource => 'Vybrat zdroj';
	@override late final _Translations$explore$rows$cs rows = _Translations$explore$rows$cs._(_root);
	@override late final _Translations$explore$status$cs status = _Translations$explore$status$cs._(_root);
	@override String episodeCount({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: '${n} epizoda',
		few: '${n} epizody',
		many: '${n} epizody',
		other: '${n} epizod',
	);
	@override String get cast => 'Herci';
	@override String get characters => 'Postavy';
	@override String get addToWatchlist => 'Přidat do seznamu k zhlédnutí';
	@override String get removeFromWatchlist => 'Odebrat ze seznamu k zhlédnutí';
	@override String get addedToWatchlist => 'Přidáno do seznamu k zhlédnutí';
	@override String get removedFromWatchlist => 'Odebráno ze seznamu k zhlédnutí';
	@override String get watchlistUpdateFailed => 'Seznam k zhlédnutí se nepodařilo aktualizovat';
	@override String get watchlistNoMatch => 'Tuto položku se nepodařilo přiřadit k seznamu k zhlédnutí';
	@override String get notInLibrary => 'Není ve vaší knihovně';
	@override String get inTheseLibraries => 'V těchto knihovnách';
	@override String get checkingLibrary => 'Kontrola vaší knihovny...';
	@override String libraryCheckFailed({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: 'Nepodařilo se zkontrolovat ${n} server',
		few: 'Nepodařilo se zkontrolovat ${n} servery',
		many: 'Nepodařilo se zkontrolovat ${n} serveru',
		other: 'Nepodařilo se zkontrolovat ${n} serverů',
	);
	@override String get emptyTitle => 'Zatím tu nic není';
	@override String emptyMessage({required Object source}) => 'Řady ze zdroje ${source} se zde zobrazí, jakmile budou mít obsah.';
	@override String searchHint({required Object source}) => 'Hledat v ${source}';
	@override String searchEmpty({required Object query}) => 'Žádné výsledky pro „${query}“';
	@override String searchPrompt({required Object source}) => 'Hledejte filmy a seriály na ${source}.';
	@override String get searchFailed => 'Hledání se nezdařilo. Zkontrolujte připojení a zkuste to znovu.';
	@override late final _Translations$explore$badge$cs badge = _Translations$explore$badge$cs._(_root);
	@override late final _Translations$explore$stats$cs stats = _Translations$explore$stats$cs._(_root);
	@override late final _Translations$explore$season$cs season = _Translations$explore$season$cs._(_root);
	@override late final _Translations$explore$format$cs format = _Translations$explore$format$cs._(_root);
	@override late final _Translations$explore$sourceMaterial$cs sourceMaterial = _Translations$explore$sourceMaterial$cs._(_root);
	@override late final _Translations$explore$creditRole$cs creditRole = _Translations$explore$creditRole$cs._(_root);
	@override late final _Translations$explore$relation$cs relation = _Translations$explore$relation$cs._(_root);
	@override String broadcast({required Object day, required Object time}) => 'Vysílá se: ${day} v ${time}';
	@override String broadcastWithZone({required Object day, required Object time, required Object timezone}) => 'Vysílá se: ${day} v ${time} ${timezone}';
	@override late final _Translations$explore$detail$cs detail = _Translations$explore$detail$cs._(_root);
	@override String totalResults({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: '${n} výsledek',
		few: '${n} výsledky',
		many: '${n} výsledku',
		other: '${n} výsledků',
	);
}

// Path: liveTv
class _Translations$liveTv$cs extends Translations$liveTv$en {
	_Translations$liveTv$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Živá TV';
	@override String get guide => 'Program';
	@override String get noChannels => 'Žádné kanály nejsou k dispozici';
	@override String get noDvr => 'Na žádném serveru není nastaven DVR';
	@override String get serverUnavailable => 'Server živé TV není dostupný.';
	@override String get serverNotConnected => 'Server živé TV není připojen.';
	@override String get noPrograms => 'Data o programu nejsou k dispozici';
	@override String get liveStreamFailed => 'Živý přenos selhal';
	@override String get unknownProgram => 'Neznámý pořad';
	@override String get unknownHub => 'Neznámé';
	@override String get unknownError => 'Neznámá chyba';
	@override String channelNumber({required Object number}) => 'Kanál ${number}';
	@override String get unknownChannel => 'Neznámý kanál';
	@override String get live => 'ŽIVĚ';
	@override String get premiereBadge => 'NOVÉ';
	@override String get reloadGuide => 'Znovu načíst program';
	@override String get searchGuide => 'Hledat v programu';
	@override String get searchHint => 'Hledat kanály a pořady';
	@override String searchNoResults({required Object query}) => 'Žádné shody pro „${query}“';
	@override String get channelsSection => 'Kanály';
	@override String get programsSection => 'Pořady';
	@override String get now => 'Nyní';
	@override String get today => 'Dnes';
	@override String get tomorrow => 'Zítra';
	@override String get midnight => 'Půlnoc';
	@override String get overnight => 'Přes noc';
	@override String get morning => 'Ráno';
	@override String get daytime => 'Přes den';
	@override String get evening => 'Večer';
	@override String get lateNight => 'Pozdě v noci';
	@override String get whatsOn => 'Co se vysílá';
	@override String get watchChannel => 'Sledovat kanál';
	@override String get favorites => 'Oblíbené';
	@override String get reorderFavorites => 'Změnit pořadí oblíbených';
	@override String get noFavoriteChannels => 'Žádné oblíbené kanály';
	@override String get noFavoriteChannelsHint => 'Zobrazte všechny kanály a dlouhým stisknutím kanálu jej přidejte do oblíbených.';
	@override String get showAllChannels => 'Zobrazit všechny kanály';
	@override String get favoritesLoadFailed => 'Oblíbené se nepodařilo načíst. Zkontrolujte připojení a zkuste to znovu.';
	@override String get favoritesUpdateFailed => 'Oblíbené se nepodařilo aktualizovat. Zkontrolujte připojení a zkuste to znovu.';
	@override String get joinSession => 'Připojit se k probíhajícímu sezení';
	@override String watchFromStart({required Object minutes}) => 'Sledovat od začátku (před ${minutes} min)';
	@override String get watchLive => 'Sledovat živě';
	@override String get goToLive => 'Přejít na živé vysílání';
	@override String get record => 'Nahrát';
	@override String get recordEpisode => 'Nahrát epizodu';
	@override String get recordSeries => 'Nahrát seriál';
	@override String get recordOptions => 'Možnosti nahrávání';
	@override String get saveTo => 'Uložit do';
	@override String get recordings => 'Nahrávky';
	@override String get scheduledRecordings => 'Naplánované';
	@override String get recordingRules => 'Pravidla nahrávání';
	@override String get noScheduledRecordings => 'Nic není naplánováno k nahrání';
	@override String get manageRecording => 'Spravovat nahrávání';
	@override String get cancelRecording => 'Zrušit nahrávání';
	@override String get cancelRecordingTitle => 'Zrušit toto nahrávání?';
	@override String cancelRecordingMessage({required Object title}) => 'Pořad ${title} se již nebude nahrávat.';
	@override String get deleteRule => 'Smazat pravidlo';
	@override String get deleteRuleTitle => 'Smazat pravidlo nahrávání?';
	@override String deleteRuleMessage({required Object title}) => 'Budoucí epizody pořadu ${title} se nebudou nahrávat.';
	@override String get recordingScheduled => 'Nahrávání bylo naplánováno';
	@override String get alreadyScheduled => 'Tento pořad je již naplánován';
	@override String get dvrAdminRequired => 'Nastavení DVR vyžaduje účet správce';
	@override String get recordingFailed => 'Nahrávání se nepodařilo naplánovat';
	@override String get recordingTargetMissing => 'Nepodařilo se určit knihovnu pro nahrávání';
	@override String get recordNotAvailable => 'Nahrávání tohoto pořadu není dostupné';
	@override String get recordingCancelled => 'Nahrávání bylo zrušeno';
	@override String get recordingRuleDeleted => 'Pravidlo nahrávání bylo smazáno';
	@override String get processRecordingRules => 'Znovu vyhodnotit pravidla';
	@override String get recordingInProgress => 'Právě se nahrává';
	@override String recordingsCount({required Object count}) => 'Naplánováno: ${count}';
	@override String get editRule => 'Upravit pravidlo';
	@override String get editRuleAction => 'Upravit';
	@override String get recordingRuleUpdated => 'Pravidlo nahrávání bylo aktualizováno';
	@override String get guideReloadRequested => 'Obnovení programu bylo vyžádáno';
	@override String get guideReloadFailed => 'Program se nepodařilo obnovit';
	@override String get rulesProcessRequested => 'Opětovné vyhodnocení pravidel bylo vyžádáno';
	@override String get rulesProcessFailed => 'Pravidla nahrávání se nepodařilo znovu vyhodnotit';
	@override String get recordShow => 'Nahrát seriál';
	@override late final _Translations$liveTv$recordSettings$cs recordSettings = _Translations$liveTv$recordSettings$cs._(_root);
	@override String startingInMinutes({required Object minutes}) => 'Začíná za ${minutes} min';
	@override String dayAtTime({required Object day, required Object time}) => '${day} v ${time}';
	@override String invalidPlaybackData({required Object product}) => '${product} vrátil neplatná data pro přehrávání živé TV';
	@override String get failedToStartChannel => 'Živý kanál se nepodařilo spustit';
	@override String get failedToBuildStreamUrl => 'Adresu URL streamu se nepodařilo sestavit';
	@override String playbackStartFailed({required Object reason}) => 'Kanál se nepodařilo spustit: ${reason}';
	@override String channelSwitchFailed({required Object reason}) => 'Kanál se nepodařilo přepnout: ${reason}';
}

// Path: collections
class _Translations$collections$cs extends Translations$collections$en {
	_Translations$collections$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Kolekce';
	@override String get collection => 'Kolekce';
	@override String get empty => 'Kolekce je prázdná';
	@override String get deleteCollection => 'Smazat kolekci';
	@override String deleteConfirm({required Object title}) => 'Smazat „${title}“? Tuto akci nelze vrátit zpět.';
	@override String get deleted => 'Kolekce byla smazána';
	@override String get deleteFailed => 'Kolekci se nepodařilo smazat';
	@override String deleteFailedWithError({required Object error}) => 'Kolekci se nepodařilo smazat: ${error}';
	@override String get selectCollection => 'Vybrat kolekci';
	@override String get collectionName => 'Název kolekce';
	@override String get enterCollectionName => 'Zadejte název kolekce';
	@override String get addedToCollection => 'Přidáno do kolekce';
	@override String get errorAddingToCollection => 'Do kolekce se nepodařilo přidat';
	@override String get created => 'Kolekce byla vytvořena';
	@override String get removeFromCollection => 'Odebrat z kolekce';
	@override String removeFromCollectionConfirm({required Object title}) => 'Odebrat „${title}“ z této kolekce?';
	@override String get removedFromCollection => 'Odebráno z kolekce';
	@override String get removeFromCollectionFailed => 'Z kolekce se nepodařilo odebrat';
	@override String removeFromCollectionError({required Object error}) => 'Chyba při odebírání z kolekce: ${error}';
	@override String get searchCollections => 'Hledat kolekce...';
}

// Path: playlists
class _Translations$playlists$cs extends Translations$playlists$en {
	_Translations$playlists$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Playlisty';
	@override String get playlist => 'Playlist';
	@override String get noPlaylists => 'Nebyly nalezeny žádné playlisty';
	@override String get create => 'Vytvořit playlist';
	@override String get playlistName => 'Název playlistu';
	@override String get enterPlaylistName => 'Zadejte název playlistu';
	@override String get delete => 'Smazat playlist';
	@override String get removeItem => 'Odebrat z playlistu';
	@override String get smartPlaylist => 'Chytrý playlist';
	@override String itemCount({required Object count}) => 'Položek: ${count}';
	@override String get oneItem => '1 položka';
	@override String get emptyPlaylist => 'Tento playlist je prázdný';
	@override String get deleteConfirm => 'Smazat playlist?';
	@override String deleteMessage({required Object name}) => 'Opravdu chcete smazat „${name}“?';
	@override String get created => 'Playlist byl vytvořen';
	@override String get deleted => 'Playlist byl smazán';
	@override String get itemAdded => 'Přidáno do playlistu';
	@override String get itemRemoved => 'Odebráno z playlistu';
	@override String get selectPlaylist => 'Vybrat playlist';
	@override String get searchPlaylists => 'Hledat playlisty...';
	@override String get errorCreating => 'Playlist se nepodařilo vytvořit';
	@override String get errorDeleting => 'Playlist se nepodařilo smazat';
	@override String get errorLoading => 'Playlisty se nepodařilo načíst';
	@override String get errorAdding => 'Do playlistu se nepodařilo přidat';
	@override String get errorReordering => 'Položku playlistu se nepodařilo přeřadit';
	@override String get errorRemoving => 'Z playlistu se nepodařilo odebrat';
}

// Path: music
class _Translations$music$cs extends Translations$music$en {
	_Translations$music$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get goToAlbum => 'Přejít na album';
	@override String get goToArtist => 'Přejít na interpreta';
	@override String get instantMix => 'Okamžitý mix';
	@override String get playNext => 'Přehrát jako další';
	@override String get addToQueue => 'Přidat do fronty';
	@override String discNumber({required Object n}) => 'Disk ${n}';
	@override String trackCount({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: '${n} skladba',
		few: '${n} skladby',
		many: '${n} skladby',
		other: '${n} skladeb',
	);
	@override String get nowPlaying => 'Právě hraje';
	@override String playingFrom({required Object title}) => 'Přehrává se z: ${title}';
	@override String get queue => 'Fronta';
	@override String get clearQueue => 'Vymazat frontu';
	@override String get lyrics => 'Texty písní';
	@override String get noLyrics => 'Text písně není k dispozici';
	@override String get sleepTimer => 'Časovač vypnutí';
	@override String get sleepTimerEndOfTrack => 'Konec skladby';
	@override String sleepTimerMinutes({required Object n}) => '${n} min';
	@override String get stopPlayback => 'Zastavit přehrávání';
	@override String get previousTrack => 'Předchozí skladba';
	@override String get nextTrack => 'Další skladba';
	@override String get repeat => 'Opakovat';
	@override String get repeatAll => 'Opakovat vše';
	@override String get repeatOne => 'Opakovat jednu';
	@override String get instantMixNoServer => 'Pro okamžitý mix není dostupný žádný server';
	@override String get instantMixFailed => 'Okamžitý mix se nepodařilo načíst';
	@override String get instantMixEmpty => 'Okamžitý mix neobsahoval žádné skladby';
	@override String noAudioUrl({required Object track}) => 'Pro skladbu ${track} není dostupná žádná adresa URL zvuku';
	@override late final _Translations$music$discography$cs discography = _Translations$music$discography$cs._(_root);
}

// Path: watchTogether
class _Translations$watchTogether$cs extends Translations$watchTogether$en {
	_Translations$watchTogether$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Společné sledování';
	@override String get description => 'Sledujte obsah synchronizovaně s přáteli a rodinou';
	@override String get createRoom => 'Vytvořit místnost';
	@override String get creatingRoom => 'Vytváření místnosti...';
	@override String get joinRoom => 'Připojit se k místnosti';
	@override String get joiningRoom => 'Připojování k místnosti...';
	@override String get connecting => 'Připojování...';
	@override String get relayPublic => 'Místnosti používají veřejná relay Open Watch Party.';
	@override String relayCustom({required Object url}) => 'Místnosti používají vaše relay na ${url}.';
	@override String get recentRooms => 'Nedávné místnosti';
	@override String get roomActions => 'Akce místnosti';
	@override String get renameRoom => 'Přejmenovat místnost';
	@override String get removeRoom => 'Odebrat';
	@override String get enterRoomCode => 'Zadejte šestimístný kód od hostitele.';
	@override String get roomCode => 'Kód místnosti';
	@override String get paste => 'Vložit';
	@override String get noCodeInClipboard => 'Schránka neobsahuje kód místnosti';
	@override String get copyCode => 'Kopírovat kód';
	@override String get codeCopied => 'Kód místnosti byl zkopírován';
	@override String get shareInvite => 'Sdílet pozvánku';
	@override String get inviteCopied => 'Pozvánka byla zkopírována. Vložte ji do zprávy.';
	@override String inviteMessage({required Object code}) => 'Připojte se k mé místnosti Společného sledování v Plezy: otevřete Společné sledování, zvolte Připojit se k místnosti a zadejte ${code}.';
	@override String get openSessionControls => 'Otevřít ovládání relace Společného sledování';
	@override String get reconnecting => 'Opětovné připojování...';
	@override String get reconnectingDescription => 'Připojení bylo přerušeno. K místnosti se znovu připojíte automaticky.';
	@override String get connected => 'Připojeno';
	@override String get disconnected => 'Odpojeno';
	@override String get youAreHost => 'Jste hostitel';
	@override String hostedBy({required Object name}) => 'Hostitel: ${name}';
	@override String get hostControlsPlayback => 'Přehrávání ovládá hostitel';
	@override String get anyoneCanControl => 'Přehrávání může ovládat kdokoli';
	@override String get roomLocked => 'Místnost je zamčená';
	@override String get nowPlaying => 'Právě se přehrává';
	@override String get nothingPlaying => 'Nic se nepřehrává';
	@override String get nothingPlayingHost => 'Přehrajte cokoli z libovolné knihovny a sdílejte to s místností.';
	@override String get nothingPlayingGuest => 'Když hostitel něco přehraje, otevře se to zde.';
	@override String get notShareable => 'Toto video nemá shodu v katalogu, takže jej mohou přehrát jen lidé s přístupem ke stejnému serveru.';
	@override String get searching => 'Hledání tohoto videa ve vašich knihovnách...';
	@override String get yourCopy => 'Vaše kopie';
	@override String get sharingYourCopy => 'Sdílíte svou kopii';
	@override String playingOtherLength({required Object difference}) => 'Přehrává se vaše kopie, ${difference}';
	@override String get mismatchTitle => 'Vaše kopie má jinou délku';
	@override String mismatchDescription({required Object difference}) => 'Vaše nejbližší kopie je ${difference} než video v místnosti. Může jít o jiný střih nebo verzi.';
	@override String get playAnyway => 'Přesto přehrát';
	@override String get chooseAnotherCopy => 'Vybrat jinou kopii';
	@override String get dontPlay => 'Nepřehrávat';
	@override String get unavailableTitle => 'Toto video nemáte';
	@override String get unavailableDescription => 'Plezy je ve vašich knihovnách nenašlo. Vyberte kopii sami nebo hledejte znovu.';
	@override String get chooseCopy => 'Vybrat kopii';
	@override String get searchAgain => 'Hledat znovu';
	@override String get noCandidates => 'Ve vašich knihovnách nebyly nalezeny žádné kopie.';
	@override String get choiceFailed => 'Tuto kopii se nepodařilo přehrát pro místnost';
	@override String lengthLonger({required Object duration}) => 'o ${duration} delší';
	@override String lengthShorter({required Object duration}) => 'o ${duration} kratší';
	@override String get lengthSame => 'Stejná délka';
	@override String get lengthUnknown => 'Neznámá délka';
	@override String get joinCurrentPlayback => 'Připojit se k aktuálnímu přehrávání';
	@override String get joinCurrentPlaybackDescription => 'Vrátíte se k tomu, co hostitel právě sleduje';
	@override String get stopMedia => 'Zastavit video pro všechny';
	@override String get syncOffset => 'Posun synchronizace';
	@override String get syncOffsetDescription => 'Posuňte své video, pokud předbíhá nebo zaostává za místností.';
	@override String offsetHint({required Object difference}) => 'Vaše kopie je ${difference} než video v místnosti.';
	@override String applyDifference({required Object offset}) => 'Použít ${offset}';
	@override String get offsetMinusSecond => '−1 s';
	@override String get offsetMinusTenth => '−100 ms';
	@override String get offsetPlusTenth => '+100 ms';
	@override String get offsetPlusSecond => '+1 s';
	@override String get participants => 'Účastníci';
	@override String participantCount({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: '${n} účastník',
		few: '${n} účastníci',
		many: '${n} účastníka',
		other: '${n} účastníků',
	);
	@override String get hostBadge => 'HOSTITEL';
	@override String nameYou({required Object name}) => '${name} (vy)';
	@override String get playerIdle => 'Nečinný';
	@override String get playerLoading => 'Načítání';
	@override String get playerReady => 'Připraven';
	@override String get playerBuffering => 'Ukládání do vyrovnávací paměti';
	@override String get matchSearching => 'Hledání';
	@override String get matchMatched => 'Má video';
	@override String get matchMismatched => 'Jiná délka';
	@override String get matchUnavailable => 'Nemá video';
	@override String participantOffset({required Object offset}) => 'Posun ${offset}';
	@override String get makeHost => 'Nastavit jako hostitele';
	@override String get makeHostQuestion => 'Předat roli hostitele?';
	@override String makeHostConfirm({required Object name}) => 'Uživatel ${name} bude ovládat přehrávání a řídit relaci pro všechny.';
	@override String get transfer => 'Předat';
	@override String get removeParticipant => 'Odebrat z místnosti';
	@override String removeParticipantQuestion({required Object name}) => 'Odebrat uživatele ${name}?';
	@override String removeParticipantConfirm({required Object name}) => 'Uživatel ${name} opustí místnost. Pokud místnost nezamknete, může se znovu připojit pomocí kódu.';
	@override String get remove => 'Odebrat';
	@override String get roomSettings => 'Nastavení místnosti';
	@override String get letEveryoneControl => 'Nechat přehrávání ovládat všechny';
	@override String get lockRoom => 'Zamknout místnost';
	@override String get lockRoomDescription => 'Nikdo další se nemůže připojit';
	@override String get leaveRoom => 'Opustit místnost';
	@override String get leaveRoomQuestion => 'Opustit místnost?';
	@override String get leaveRoomConfirm => 'Můžete se znovu připojit pomocí kódu místnosti.';
	@override String get leave => 'Opustit';
	@override String get endRoom => 'Ukončit místnost';
	@override String get endRoomQuestion => 'Ukončit místnost?';
	@override String get endRoomConfirm => 'Tím se místnost ukončí pro všechny.';
	@override String get end => 'Ukončit';
	@override String get playBlockedTitle => 'Přehrávání se nespustilo';
	@override String get playBlockedDescription => 'Stisknutím přehrávání začněte sledovat s místností.';
	@override late final _Translations$watchTogether$notices$cs notices = _Translations$watchTogether$notices$cs._(_root);
	@override late final _Translations$watchTogether$ended$cs ended = _Translations$watchTogether$ended$cs._(_root);
	@override late final _Translations$watchTogether$errors$cs errors = _Translations$watchTogether$errors$cs._(_root);
	@override String untitledEpisode({required Object number}) => 'Epizoda ${number}';
}

// Path: downloads
class _Translations$downloads$cs extends Translations$downloads$en {
	_Translations$downloads$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Stažené';
	@override String get manage => 'Spravovat';
	@override String get tvShows => 'Seriály';
	@override String get movies => 'Filmy';
	@override String get music => 'Hudba';
	@override String tracksQueued({required Object count}) => 'Skladeb ve frontě ke stažení: ${count}';
	@override String get noDownloads => 'Zatím žádná stažení';
	@override String get noDownloadsDescription => 'Stažený obsah se zde zobrazí pro sledování offline';
	@override String get downloadNow => 'Stáhnout';
	@override String get deleteDownload => 'Smazat stažení';
	@override String get retryDownload => 'Zkusit stažení znovu';
	@override String get downloadQueued => 'Stažení bylo zařazeno do fronty';
	@override String get downloadResumed => 'Stahování bylo obnoveno';
	@override String get serverErrorBitrate => 'Chyba serveru: soubor může překračovat limit datového toku pro vzdálený přístup';
	@override String get storageFull => 'Stahování bylo zastaveno na ochranu dostupného úložiště. Uvolněte místo nebo zvolte jiné umístění stahování a zkuste to znovu.';
	@override String get storageUnavailable => 'Stahování bylo zastaveno, protože se nepodařilo zkontrolovat dostupné úložiště. Zkontrolujte umístění stahování a zkuste to znovu.';
	@override String episodesQueued({required Object count}) => 'Epizod ve frontě ke stažení: ${count}';
	@override String get downloadDeleted => 'Stažení bylo smazáno';
	@override String deleteConfirm({required Object title}) => 'Smazat „${title}“ z tohoto zařízení?';
	@override String get deleteCollectionDownloads => 'Smazat stažené položky';
	@override String deleteCollectionDownloadsConfirm({required Object title}) => 'Smazat všechna stažení z „${title}“ z tohoto zařízení?';
	@override String get collectionDownloadsDeleted => 'Stažené položky byly smazány';
	@override String get cancelledDownloadTitle => 'Zrušené stahování';
	@override String get cancelledDownloadMessage => 'Toto stahování bylo zrušeno. Co chcete udělat?';
	@override String get allEpisodesAlreadyDownloaded => 'Všechny epizody jsou již staženy';
	@override String get resumeDownload => 'Obnovit stahování';
	@override String get cancelledDownload => 'Zrušené stahování';
	@override String syncingFile({required Object file, required Object status}) => '${file} (synchronizace: ${status})';
	@override String downloadedFileClickToComplete({required Object file}) => 'Staženo: ${file} – klepnutím dokončíte';
	@override String get partialDownloadClickToComplete => 'Částečně staženo – klepnutím dokončíte';
	@override String get deleting => 'Mazání...';
	@override String deletingWithProgress({required Object title, required Object current, required Object total}) => 'Mazání: ${title}... (${current} z ${total})';
	@override String get queuedTooltip => 'Ve frontě';
	@override String queuedFilesTooltip({required Object files}) => 'Ve frontě: ${files}';
	@override String get downloadingTooltip => 'Stahování...';
	@override String downloadingFilesTooltip({required Object files}) => 'Stahování: ${files}';
	@override String get noDownloadsTree => 'Žádná stažení';
	@override String get pauseAll => 'Pozastavit vše';
	@override String get resumeAll => 'Obnovit vše';
	@override String get retryAll => 'Zkusit vše znovu';
	@override String get retryFailed => 'Zkusit neúspěšná stažení znovu';
	@override String get deleteAll => 'Smazat vše';
	@override String get selectVersion => 'Vybrat verzi';
	@override String get allEpisodes => 'Všechny epizody';
	@override String get unwatchedOnly => 'Pouze nezhlédnuté';
	@override String nextNUnwatched({required Object count}) => 'Dalších nezhlédnutých: ${count}';
	@override String get customAmount => 'Vlastní počet...';
	@override String get includeSpecials => 'Zahrnout speciály';
	@override String get howManyEpisodes => 'Kolik epizod?';
	@override String get invalidEpisodeCount => 'Zadejte platný počet epizod.';
	@override String get keepSynced => 'Udržovat synchronizované';
	@override String get downloadOnce => 'Stáhnout jednou';
	@override String keepNUnwatched({required Object count}) => 'Ponechat nezhlédnutých: ${count}';
	@override String get editSyncRule => 'Upravit pravidlo synchronizace';
	@override String get removeSyncRule => 'Odebrat pravidlo synchronizace';
	@override String removeSyncRuleConfirm({required Object title}) => 'Přestat synchronizovat „${title}“? Stažené epizody zůstanou zachovány.';
	@override String removeListSyncRuleConfirm({required Object title}) => 'Přestat synchronizovat „${title}“?';
	@override String get deleteSyncRuleDownloads => 'Smazat také související stažené položky';
	@override String get deleteSyncRuleDownloadsDescription => 'Stažené položky používané jiným pravidlem synchronizace nebo profilem zůstanou zachovány.';
	@override String syncRuleCreated({required Object count}) => 'Pravidlo synchronizace bylo vytvořeno — zachová se nezhlédnutých epizod: ${count}';
	@override String get syncRuleUpdated => 'Pravidlo synchronizace bylo aktualizováno';
	@override String get syncRuleRemoved => 'Pravidlo synchronizace bylo odebráno';
	@override String get syncRuleAndDownloadsRemoved => 'Pravidlo synchronizace a související stažené položky byly odebrány';
	@override String get syncRuleCleanupBusy => 'Pravidla synchronizace se právě aktualizují. Zkuste to za chvíli znovu.';
	@override String get syncRuleCleanupUnavailable => 'Související stažené položky se nepodařilo bezpečně určit. Znovu připojte server a zkuste to znovu, nebo odeberte pravidlo bez mazání stažených položek.';
	@override String syncedNewEpisodes({required Object count, required Object title}) => 'Synchronizováno nových epizod: ${count} (${title})';
	@override String get activeSyncRules => 'Pravidla synchronizace';
	@override String get noSyncRules => 'Žádná pravidla synchronizace';
	@override String get manageSyncRule => 'Spravovat synchronizaci';
	@override String get editEpisodeCount => 'Počet epizod';
	@override String get editSyncFilter => 'Filtr synchronizace';
	@override String get syncAllItems => 'Synchronizují se všechny položky';
	@override String get syncUnwatchedItems => 'Synchronizují se nezhlédnuté položky';
	@override String syncRuleServerContext({required Object server, required Object status}) => 'Server: ${server} • ${status}';
	@override String get syncRuleAvailable => 'Dostupné';
	@override String get syncRuleOffline => 'Offline';
	@override String get syncRuleSignInRequired => 'Vyžaduje přihlášení';
	@override String get syncRuleAccessDenied => 'Přístup odepřen';
	@override String get syncRuleNotAvailableForProfile => 'Pro aktuální profil není dostupné';
	@override String get syncRuleUnknownServer => 'Neznámý server';
	@override String get syncRuleListCreated => 'Pravidlo synchronizace bylo vytvořeno';
	@override late final _Translations$downloads$backgroundWarning$cs backgroundWarning = _Translations$downloads$backgroundWarning$cs._(_root);
	@override String get options => 'Možnosti stažených položek';
	@override late final _Translations$downloads$groupings$cs groupings = _Translations$downloads$groupings$cs._(_root);
	@override String get unknownLibrary => 'Neznámá knihovna';
	@override String get unknownShow => 'Neznámý seriál';
	@override String get unknownSeason => 'Neznámá sezóna';
	@override String get unknownAlbum => 'Neznámé album';
	@override String completedOfTotal({required Object completed, required Object total}) => 'Dokončeno: ${completed}/${total}';
	@override String get errorFileNotFound => 'Soubor nenalezen (404)';
	@override String get errorDownloadNotAllowed => 'Server stažení nepovolil (403)';
	@override String get errorDownloadFailed => 'Stahování se nezdařilo';
	@override String errorDownloadFailedWithReason({required Object reason}) => 'Stahování se nezdařilo: ${reason}';
	@override String errorHttpStatus({required Object status}) => 'Stahování se nezdařilo (HTTP ${status})';
	@override String errorPostProcessing({required Object reason}) => 'Následné zpracování se nezdařilo: ${reason}';
	@override String get reasonFileNotSaved => 'soubor se nepodařilo uložit na tomto zařízení';
	@override String get reasonCannotResume => 'částečné stahování se nepodařilo obnovit';
	@override String get reasonDeviceStorageFull => 'na tomto zařízení došlo místo v úložišti';
	@override String get notificationDownloading => 'Stahování...';
	@override String get notificationComplete => 'Stahování dokončeno';
	@override String get notificationPaused => 'Stahování pozastaveno';
}

// Path: shaders
class _Translations$shaders$cs extends Translations$shaders$en {
	_Translations$shaders$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Shadery';
	@override String get noShaderDescription => 'Bez vylepšení videa';
	@override String get nvscalerDescription => 'Škálování obrazu NVIDIA pro ostřejší video';
	@override String get artcnnVariantNeutral => 'Neutrální';
	@override String get artcnnVariantDenoise => 'Redukce šumu';
	@override String get artcnnVariantDenoiseSharpen => 'Redukce šumu + doostření';
	@override String get qualityFast => 'Rychlá';
	@override String get qualityHQ => 'Vysoká kvalita';
	@override String get mode => 'Režim';
	@override String get importShader => 'Importovat shader';
	@override String get customShaderDescription => 'Vlastní shader GLSL';
	@override String get shaderImported => 'Shader byl importován';
	@override String get shaderImportFailed => 'Shader se nepodařilo importovat';
	@override String get deleteShader => 'Smazat shader';
	@override String deleteShaderConfirm({required Object name}) => 'Smazat „${name}“?';
}

// Path: companionRemote
class _Translations$companionRemote$cs extends Translations$companionRemote$en {
	_Translations$companionRemote$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Vzdálený ovladač';
	@override String connectedTo({required Object name}) => 'Připojeno k zařízení ${name}';
	@override String get unknownDevice => 'Neznámé zařízení';
	@override late final _Translations$companionRemote$session$cs session = _Translations$companionRemote$session$cs._(_root);
	@override late final _Translations$companionRemote$pairing$cs pairing = _Translations$companionRemote$pairing$cs._(_root);
	@override late final _Translations$companionRemote$remote$cs remote = _Translations$companionRemote$remote$cs._(_root);
	@override late final _Translations$companionRemote$errors$cs errors = _Translations$companionRemote$errors$cs._(_root);
	@override String get closedBeforeAuth => 'Připojení bylo ukončeno před ověřením';
}

// Path: videoSettings
class _Translations$videoSettings$cs extends Translations$videoSettings$en {
	_Translations$videoSettings$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get playbackSpeed => 'Rychlost přehrávání';
	@override String get normalSpeed => 'Normální';
	@override String sleepTimerActive({required Object duration}) => 'Aktivní (${duration})';
	@override String get zoom => 'Přiblížení';
	@override String get sleepTimer => 'Časovač vypnutí';
	@override String get audioSync => 'Synchronizace zvuku';
	@override String get subtitleSync => 'Synchronizace titulků';
	@override String get hdr => 'HDR';
	@override String get hdrUnsupported => 'HDR zde není dostupné — tento desktopový kompozitor nebo video výstup jej nepřenese.';
	@override String get hdrToneMapping => 'Mapování tónů HDR';
	@override String get hdrToneMappingCompositor => 'Kompozitor';
	@override String get hdrToneMappingCompositorDescription => 'Předá metadata HDR zdroje dál a mapování nechá na desktopovém kompozitoru.';
	@override String get hdrToneMappingPlayer => 'Přehrávač';
	@override String get hdrToneMappingPlayerDescription => 'Mapuje na špičkový jas displeje v přehrávači a výsledek sdělí kompozitoru.';
	@override String get hdrToneMappingFailed => 'Mapování tónů HDR se nepodařilo změnit — dosavadní režim zůstává aktivní.';
	@override String get audioOutput => 'Zvukový výstup';
	@override String get performanceOverlay => 'Výkonnostní překryv';
	@override String get audioOutputDolbyAtmos => 'Dolby Atmos';
	@override String get audioOutputDolbyAudio => 'Dolby Audio';
	@override String get audioOutputSurround => 'Surround';
	@override String get audioOutputSpatial => 'Prostorový zvuk';
	@override String get audioOutputStereo => 'Stereo';
	@override String get audioNormalization => 'Normalizovat hlasitost';
	@override String get audioNormalizationDisablesPassthrough => 'Dekóduje zvuk do PCM; při zapnutí je průchozí zvuk vypnutý';
}

// Path: performanceOverlay
class _Translations$performanceOverlay$cs extends Translations$performanceOverlay$en {
	_Translations$performanceOverlay$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get color => 'Barva';
	@override String get performance => 'Výkon';
	@override String get buffer => 'Vyrovnávací paměť';
	@override String get app => 'Aplikace';
	@override String get decoder => 'Dekodér';
	@override String get rawDecoder => 'Surový dekodér';
	@override String get tunneling => 'Tunelování';
	@override String get passthrough => 'Průchozí zvuk';
	@override String get aspect => 'Poměr stran';
	@override String get rotation => 'Rotace';
	@override String get dvSource => 'Zdroj DV';
	@override String get dvPath => 'Cesta DV';
	@override String get dvRouteDecoder => 'Dekodér Dolby Vision';
	@override String get dvRouteDecoderP81 => 'Dekodér Dolby Vision (P7→8.1)';
	@override String get dvRouteBaseLayer => 'Základní vrstva';
	@override String get dvRouteBaseLayerHdr10 => 'Základní vrstva HDR10';
	@override String get dvRouteBaseLayerHlg => 'Základní vrstva HLG';
	@override String get dvRouteBaseLayerSdr => 'Základní vrstva SDR';
	@override String get dvRouteReshaped => 'RPU přetvarováno (gpu-next)';
	@override String get p7Conversion => 'Převod P7';
	@override String get sampleRate => 'Vzorkovací frekvence';
	@override String get pixelFormat => 'Form. pixelů';
	@override String get hwFormat => 'Form. HW';
	@override String get matrix => 'Matice';
	@override String get primaries => 'Primárky';
	@override String get transfer => 'Přenos';
	@override String get renderFps => 'Render FPS';
	@override String get displayFps => 'FPS displeje';
	@override String get avSync => 'Synchronizace A/V';
	@override String get dropped => 'Zahozeno';
	@override String get dvRpus => 'DV RPU';
	@override String get dvRpuAverage => 'Prům. DV RPU';
	@override String get dvSampleAverage => 'Prům. vzorek DV';
	@override String get maxLuma => 'Max. luma';
	@override String get minLuma => 'Min. luma';
	@override String get maxCll => 'MaxCLL';
	@override String get maxFall => 'MaxFALL';
	@override String get cacheUsed => 'Využitá mezipaměť';
	@override String get cacheLimit => 'Limit mezipaměti';
	@override String get speed => 'Rychlost';
	@override String get player => 'Přehrávač';
	@override String get playMethod => 'Způsob přehrávání';
	@override String get memory => 'Paměť';
	@override String get uiFps => 'FPS rozhraní';
	@override String get fps => 'FPS';
	@override String get decoderAndroidHw => 'Android HW';
	@override String get decoderNvidiaHw => 'NVIDIA HW';
	@override String get decoderQualcommHw => 'Qualcomm HW';
	@override String get decoderMediatekHw => 'MediaTek HW';
	@override String get decoderExynosHw => 'Exynos HW';
	@override String get decoderSoftware => 'Softwarový';
	@override String get decoderHardware => 'Hardwarový';
	@override String get tunnelingActive => 'Aktivní';
	@override String dvRpuFailed({required Object converted, required Object failures}) => '${converted} (neúspěšných: ${failures})';
}

// Path: externalPlayer
class _Translations$externalPlayer$cs extends Translations$externalPlayer$en {
	_Translations$externalPlayer$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Externí přehrávač';
	@override String get useExternalPlayer => 'Použít externí přehrávač';
	@override String get useExternalPlayerDescription => 'Otevře videa v jiné aplikaci';
	@override String get selectPlayer => 'Vybrat přehrávač';
	@override String get customPlayers => 'Vlastní přehrávače';
	@override String get systemDefault => 'Výchozí v systému';
	@override String get addCustomPlayer => 'Přidat vlastní přehrávač';
	@override String get playerName => 'Název přehrávače';
	@override String get playerNameHint => 'Můj přehrávač';
	@override String get playerCommand => 'Příkaz';
	@override String get playerPackage => 'Název balíčku';
	@override String get playerUrlScheme => 'Schéma URL';
	@override String get off => 'Vypnuto';
	@override String get launchFailed => 'Externí přehrávač se nepodařilo otevřít';
	@override String appNotInstalled({required Object name}) => 'Aplikace ${name} není nainstalována';
	@override String get playInExternalPlayer => 'Přehrát v externím přehrávači';
}

// Path: metadataEdit
class _Translations$metadataEdit$cs extends Translations$metadataEdit$en {
	_Translations$metadataEdit$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get editMetadata => 'Upravit...';
	@override String get screenTitle => 'Upravit metadata';
	@override String get basicInfo => 'Základní údaje';
	@override String get artwork => 'Grafika';
	@override String get advancedSettings => 'Pokročilá nastavení';
	@override String get title => 'Název';
	@override String get sortTitle => 'Název pro řazení';
	@override String get originalTitle => 'Původní název';
	@override String get releaseDate => 'Datum vydání';
	@override String get contentRating => 'Věkové hodnocení';
	@override String get studio => 'Studio';
	@override String get tagline => 'Slogan';
	@override String get summary => 'Shrnutí';
	@override String get poster => 'Plakát';
	@override String get background => 'Pozadí';
	@override String get logo => 'Logo';
	@override String get squareArt => 'Čtvercová grafika';
	@override String get selectPoster => 'Vybrat plakát';
	@override String get selectBackground => 'Vybrat pozadí';
	@override String get selectLogo => 'Vybrat logo';
	@override String get selectSquareArt => 'Vybrat čtvercovou grafiku';
	@override String get fromUrl => 'Z adresy URL';
	@override String get uploadFile => 'Nahrát soubor';
	@override String get enterImageUrl => 'Zadejte adresu URL obrázku';
	@override String get imageUrl => 'Adresa URL obrázku';
	@override String get metadataUpdated => 'Metadata byla aktualizována';
	@override String get metadataUpdateFailed => 'Metadata se nepodařilo aktualizovat';
	@override String get artworkUpdated => 'Grafika byla aktualizována';
	@override String get artworkUpdateFailed => 'Grafiku se nepodařilo aktualizovat';
	@override String get noArtworkAvailable => 'Žádná grafika není k dispozici';
	@override String artworkOption({required Object index}) => 'Možnost grafiky ${index}';
	@override String selectedArtworkOption({required Object index}) => 'Možnost grafiky ${index}, vybráno';
	@override String get notSet => 'Nenastaveno';
	@override String get libraryDefault => 'Výchozí pro knihovnu';
	@override String get accountDefault => 'Výchozí pro účet';
	@override String get seriesDefault => 'Výchozí pro seriál';
	@override String get episodeSorting => 'Řazení epizod';
	@override String get oldestFirst => 'Od nejstarších';
	@override String get newestFirst => 'Od nejnovějších';
	@override String get keep => 'Ponechat';
	@override String get allEpisodes => 'Všechny epizody';
	@override String latestEpisodes({required Object count}) => 'Nejnovějších epizod: ${count}';
	@override String get latestEpisode => 'Nejnovější epizoda';
	@override String episodesAddedPastDays({required Object count}) => 'Epizody přidané za posledních ${count} dní';
	@override String get deleteAfterPlaying => 'Mazat epizody po přehrání';
	@override String get never => 'Nikdy';
	@override String get afterADay => 'Po jednom dni';
	@override String get afterAWeek => 'Po týdnu';
	@override String get afterAMonth => 'Po měsíci';
	@override String get onNextRefresh => 'Při dalším obnovení';
	@override String get seasons => 'Sezóny';
	@override String get show => 'Zobrazit';
	@override String get hide => 'Skrýt';
	@override String get episodeOrdering => 'Pořadí epizod';
	@override String get tmdbAiring => 'The Movie Database (podle vysílání)';
	@override String get tvdbAiring => 'TheTVDB (podle vysílání)';
	@override String get tvdbAbsolute => 'TheTVDB (absolutní)';
	@override String get metadataLanguage => 'Jazyk metadat';
	@override String get useOriginalTitle => 'Použít původní název';
	@override String get preferredAudioLanguage => 'Preferovaný jazyk zvuku';
	@override String get preferredSubtitleLanguage => 'Preferovaný jazyk titulků';
	@override String get subtitleMode => 'Režim automatického výběru titulků';
	@override String get manuallySelected => 'Vybráno ručně';
	@override String get shownWithForeignAudio => 'Zobrazit při cizím zvuku';
	@override String get alwaysEnabled => 'Vždy zapnuto';
	@override String get tags => 'Štítky';
	@override String get addTag => 'Přidat štítek';
	@override String get genre => 'Žánr';
	@override String get director => 'Režisér';
	@override String get writer => 'Scenárista';
	@override String get producer => 'Producent';
	@override String get country => 'Země';
	@override String get collection => 'Kolekce';
	@override String get label => 'Označení';
	@override String get quickTag => 'Rychlý štítek...';
}

// Path: matchScreen
class _Translations$matchScreen$cs extends Translations$matchScreen$en {
	_Translations$matchScreen$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get match => 'Přiřadit...';
	@override String get fixMatch => 'Opravit přiřazení...';
	@override String get unmatch => 'Zrušit přiřazení';
	@override String get unmatchConfirm => 'Zrušit toto přiřazení? Plex bude položku považovat za nepřiřazenou, dokud ji znovu nepřiřadíte.';
	@override String get unmatchSuccess => 'Přiřazení položky bylo zrušeno';
	@override String get unmatchFailed => 'Přiřazení položky se nepodařilo zrušit';
	@override String get matchApplied => 'Přiřazení bylo použito';
	@override String get matchFailed => 'Přiřazení se nepodařilo použít';
	@override String get titleHint => 'Název';
	@override String get yearHint => 'Rok';
	@override String get search => 'Hledat';
	@override String get noMatchesFound => 'Nebyly nalezeny žádné shody';
}

// Path: serverTasks
class _Translations$serverTasks$cs extends Translations$serverTasks$en {
	_Translations$serverTasks$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Úlohy serveru';
	@override String get failedToLoad => 'Úlohy se nepodařilo načíst';
	@override String get noTasks => 'Neběží žádné úlohy';
}

// Path: trakt
class _Translations$trakt$cs extends Translations$trakt$en {
	_Translations$trakt$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Trakt';
	@override String get connected => 'Připojeno';
	@override String connectedAs({required Object username}) => 'Připojeno jako @${username}';
	@override String get disconnectConfirm => 'Odpojit účet Trakt?';
	@override String get disconnectConfirmBody => 'Plezy přestane odesílat události do Traktu. Kdykoli se můžete znovu připojit.';
	@override String get scrobble => 'Scrobblování v reálném čase';
	@override String get scrobbleDescription => 'Během přehrávání odesílá do Traktu události přehrání, pozastavení a zastavení.';
	@override String get watchedSync => 'Synchronizovat stav zhlédnutí';
	@override String get watchedSyncDescription => 'Když v Plezy označíte položky jako zhlédnuté, označí se jako zhlédnuté i v Traktu.';
}

// Path: seerr
class _Translations$seerr$cs extends Translations$seerr$en {
	_Translations$seerr$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Seerr';
	@override String get connectTitle => 'Připojit Seerr';
	@override String get serverUrl => 'Adresa serveru';
	@override String get serverUrlHelper => 'Adresa vaší instance Seerr';
	@override String get checkServer => 'Pokračovat';
	@override String get signInWithJellyfin => 'Přihlásit se přes Jellyfin';
	@override String get signInWithEmby => 'Přihlásit se přes Emby';
	@override String get signInWithLocal => 'Použít místní účet';
	@override String get email => 'E-mail';
	@override String get noSignInMethods => 'Tato instance Seerr nenabízí žádný způsob přihlášení, který Plezy podporuje.';
	@override String get instance => 'Instance';
	@override String get disconnectConfirm => 'Odpojit Seerr?';
	@override String get disconnectConfirmBody => 'Plezy zapomene tuto instanci Seerr. Kdykoli se můžete znovu připojit.';
	@override String get request => 'Požádat';
	@override String get request4k => 'Požádat ve 4K';
	@override String get seasons => 'Sezóny';
	@override String get allSeasons => 'Všechny sezóny';
	@override String get advancedOptions => 'Pokročilé';
	@override String get destinationServer => 'Cílový server';
	@override String get qualityProfile => 'Profil kvality';
	@override String get rootFolder => 'Kořenová složka';
	@override String get languageProfile => 'Jazykový profil';
	@override String get tags => 'Štítky';
	@override String get noTags => 'Žádné štítky';
	@override String defaultOption({required Object name}) => '${name} (výchozí)';
	@override String get animeNote => 'Tento seriál je anime.';
	@override String get requestSubmitted => 'Žádost byla odeslána';
	@override String requestFailed({required Object error}) => 'Žádost se nezdařila: ${error}';
	@override String get requestsLoadFailed => 'Možnosti žádosti se nepodařilo načíst';
	@override String get nothingToRequest => 'Vše je již dostupné nebo vyžádané.';
	@override String get statusAvailable => 'Dostupné';
	@override String get statusPartiallyAvailable => 'Částečně dostupné';
	@override String get statusRequested => 'Vyžádáno';
	@override String get statusProcessing => 'Zpracovává se';
	@override String get statusBlocklisted => 'Na seznamu zablokovaných';
	@override String couldNotReach({required Object url, required Object error}) => 'Adresu ${url} se nepodařilo kontaktovat: ${error}';
	@override String noInstanceAtUrl({required Object url, required Object status}) => 'Na adrese ${url} není žádná instance Seerr (HTTP ${status})';
	@override String get behindAuthProxy => 'Místo Seerr odpověděl ověřující reverzní proxy (SSO nebo HTTP auth). Plezy se přes něj přihlásit nemůže: nechte cestu /api/v1 Seerr pro tuto aplikaci obejít proxy, nebo použijte adresu, která Seerr zpřístupňuje přímo.';
	@override String get invalidUrl => 'Zadejte adresu serveru ve tvaru https://seerr.example.com';
	@override String get quickConnectUnsupported => 'Tato instance Seerr nepodporuje Quick Connect. Vyžaduje Seerr 3.4 nebo novější.';
	@override String get notInitialized => 'Tato instance Seerr nedokončila úvodní nastavení';
	@override String get noPlexTokenForReauth => 'Pro opětovné přihlášení není dostupný žádný token Plex';
	@override String get noStoredCredentials => 'Pro opětovné přihlášení nejsou dostupné žádné uložené přihlašovací údaje';
	@override String get signInRejected => 'Přihlášení bylo odmítnuto';
	@override String get noSessionCookie => 'Seerr nevystavil relační cookie';
	@override String get freshCookieRejected => 'Seerr odmítl novou relační cookie';
	@override String get noUserInformation => 'Seerr nevrátil informace o uživateli';
	@override String get sessionRejectedAfterReauth => 'Relace byla po opětovném přihlášení odmítnuta';
	@override String get permissionDenied => 'Seerr tuto akci zamítl: váš účet již nemá potřebné oprávnění';
	@override String get permissionRevoked => 'K podání této žádosti již nemáte oprávnění';
}

// Path: services
class _Translations$services$cs extends Translations$services$en {
	_Translations$services$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Služby';
	@override String get hubSubtitle => 'Synchronizujte průběh sledování a žádejte nové tituly.';
	@override String get integrations => 'Integrace';
	@override String get notConnected => 'Nepřipojeno';
	@override String connectedAs({required Object username}) => 'Připojeno jako @${username}';
	@override String get scrobble => 'Sledovat průběh automaticky';
	@override String get scrobbleDescription => 'Po dokončení epizody nebo filmu aktualizuje váš seznam.';
	@override String disconnectConfirm({required Object service}) => 'Odpojit službu ${service}?';
	@override String disconnectConfirmBody({required Object service}) => 'Plezy přestane aktualizovat službu ${service}. Kdykoli se můžete znovu připojit.';
	@override String connectFailed({required Object service}) => 'K službě ${service} se nepodařilo připojit. Zkuste to znovu.';
	@override late final _Translations$services$names$cs names = _Translations$services$names$cs._(_root);
	@override late final _Translations$services$simklReconnect$cs simklReconnect = _Translations$services$simklReconnect$cs._(_root);
	@override late final _Translations$services$deviceCode$cs deviceCode = _Translations$services$deviceCode$cs._(_root);
	@override late final _Translations$services$oauthProxy$cs oauthProxy = _Translations$services$oauthProxy$cs._(_root);
	@override late final _Translations$services$pendingAuth$cs pendingAuth = _Translations$services$pendingAuth$cs._(_root);
	@override late final _Translations$services$libraryFilter$cs libraryFilter = _Translations$services$libraryFilter$cs._(_root);
}

// Path: addServer
class _Translations$addServer$cs extends Translations$addServer$en {
	_Translations$addServer$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String addMediaBrowserTitle({required Object product}) => 'Přidat server ${product}';
	@override String get serverUrls => 'Adresy serveru';
	@override String get serverUrlsHelper => 'Je možné zadat více adres oddělených čárkami.';
	@override String get findServer => 'Najít server';
	@override String searchingLocalMediaBrowserServers({required Object product}) => 'Hledání místních serverů ${product}...';
	@override String localMediaBrowserServers({required Object product}) => 'Místní servery ${product}';
	@override String get username => 'Uživatelské jméno';
	@override String get password => 'Heslo';
	@override String get signIn => 'Přihlásit se';
	@override String get change => 'Změnit';
	@override String get required => 'Povinné';
	@override String couldNotReachServer({required Object error}) => 'Server se nepodařilo kontaktovat: ${error}';
	@override String signInFailed({required Object error}) => 'Přihlášení se nezdařilo: ${error}';
	@override String quickConnectFailed({required Object error}) => 'Quick Connect se nezdařil: ${error}';
	@override String get addPlexTitle => 'Přihlásit se přes Plex';
	@override String get pinExpired => 'Platnost PINu vypršela před přihlášením. Zkuste to prosím znovu.';
	@override String failedToRegisterAccount({required Object error}) => 'Účet se nepodařilo zaregistrovat: ${error}';
	@override String enterMediaBrowserUrlError({required Object product}) => 'Zadejte adresu svého serveru ${product}';
	@override String get addConnectionTitle => 'Přidat připojení';
	@override String addConnectionTitleScoped({required Object name}) => 'Přidat k profilu ${name}';
	@override String get signInWithPlexCard => 'Přihlásit se přes Plex';
	@override String get signInWithPlexCardSubtitle => 'Autorizujte toto zařízení. Sdílené servery se přidají.';
	@override String get signInWithPlexCardSubtitleScoped => 'Autorizujte účet Plex. Uživatelé Home se stanou profily.';
	@override String connectToMediaBrowserCard({required Object product}) => 'Připojit k ${product}';
	@override String get connectToMediaBrowserCardSubtitle => 'Zadejte adresu serveru, uživatelské jméno a heslo.';
	@override String connectToMediaBrowserCardSubtitleScoped({required Object product, required Object name}) => 'Přihlaste se ke svému serveru ${product}. Naváže se na profil ${name}.';
	@override String get borrowFromAnotherProfile => 'Půjčit z jiného profilu';
	@override String get borrowFromAnotherProfileSubtitle => 'Použije znovu připojení jiného profilu. Profily chráněné PINem vyžadují PIN.';
	@override String get invalidCredentials => 'Neplatné uživatelské jméno nebo heslo';
	@override String get authResponseNotJson => 'Odpověď na ověření nebyla platný JSON';
	@override String get authResponseIncomplete => 'Odpověď serveru na přihlášení byla neúplná';
	@override String get quickConnectRejected => 'Server Quick Connect odmítl';
	@override String get quickConnectNotJson => 'Odpověď Quick Connect nebyla platný JSON';
	@override String get quickConnectMissingFields => 'V odpovědi Quick Connect chybí kód nebo tajný klíč';
	@override String get quickConnectPollRejected => 'Server odmítl dotazování Quick Connect';
	@override String get serverTimedOut => 'Server neodpověděl včas';
	@override String get responseNotJson => 'Odpověď serveru nebyla platný JSON';
	@override String responseMissingIdentity({required Object product}) => 'V odpovědi chybí ID nebo název serveru — je to server ${product}?';
	@override String probeFailed({required Object error}) => 'Server se nepodařilo kontaktovat: ${error}';
	@override String enterAtLeastOneUrl({required Object product}) => 'Zadejte alespoň jednu adresu serveru ${product}';
	@override String noReachableServer({required Object product}) => 'Nebyl nalezen žádný dostupný server ${product}';
	@override String urlsPointToDifferentServers({required Object product}) => 'Tyto adresy ukazují na různé servery ${product}';
	@override String urlDoesNotMatchServer({required Object product}) => 'Tato adresa neodpovídá serveru ${product}';
	@override String get redirectUnsupported => 'Server přesměroval na nepodporovanou adresu';
	@override String redirectDifferentHost({required Object product}) => 'Server přesměroval na jiného hostitele. Zadejte přímo konečnou adresu ${product}.';
	@override String get redirectInsecure => 'Server přesměroval z HTTPS na nezabezpečenou adresu';
	@override String redirectUnsupportedEnterFinal({required Object product}) => 'Server přesměroval na nepodporovanou adresu. Zadejte přímo konečnou adresu ${product}.';
}

// Path: deepLinks
class _Translations$deepLinks$cs extends Translations$deepLinks$en {
	_Translations$deepLinks$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get invalid => 'Tento odkaz na Plezy není platný.';
	@override String profileNotFound({required Object profile}) => 'Žádný profil neodpovídá „${profile}“.';
	@override String get serverUnavailable => 'Server pro tento odkaz se nepodařilo kontaktovat.';
	@override String get notFound => 'Tento titul se ve vašich knihovnách nepodařilo najít.';
	@override String get unsupportedItem => 'Tento odkaz nelze přehrát.';
	@override String get noLiveTv => 'Pro tento odkaz není dostupný žádný server živé TV.';
	@override String channelNotFound({required Object channel}) => 'Kanál „${channel}“ se nepodařilo najít.';
	@override String get showLink => 'Zobrazit odkaz';
	@override String get showProfileLink => 'Zobrazit odkaz na profil';
	@override String get dialogTitle => 'Odkaz';
	@override String get showHint => 'Otevřením tohoto odkazu se přehraje další epizoda. Přidejte &mode=shuffle, chcete-li seriál přehrát v náhodném pořadí.';
	@override String get movieHint => 'Otevřením tohoto odkazu se přehraje film.';
	@override String get episodeHint => 'Otevřením tohoto odkazu se přehraje tato epizoda.';
	@override String get profileHint => 'Otevřením tohoto odkazu se přepnete na tento profil.';
	@override String openAsProfile({required Object name}) => 'Otevřít jako ${name}';
	@override String get copy => 'Kopírovat';
	@override String get copied => 'Odkaz byl zkopírován';
}

// Path: appIcon.names
class _Translations$appIcon$names$cs extends Translations$appIcon$names$en {
	_Translations$appIcon$names$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get midnight => 'Půlnoc';
	@override String get ember => 'Žhavé uhlíky';
	@override String get paper => 'Papír';
	@override String get oled => 'OLED';
	@override String get line => 'Linka';
	@override String get ocean => 'Oceán';
	@override String get ultraviolet => 'Ultrafialová';
	@override String get matcha => 'Matcha';
	@override String get sunset => 'Západ slunce';
	@override String get gold => 'Zlatá';
	@override String get titanium => 'Titan';
	@override String get glass => 'Sklo';
	@override String get crt => 'CRT';
	@override String get vhs => 'VHS';
	@override String get synthwave => 'Synthwave';
	@override String get pixel => 'Pixel';
	@override String get neon => 'Neon';
	@override String get sticker => 'Nálepka';
	@override String get ticket => 'Vstupenka';
	@override String get pop => 'Pop';
	@override String get strata => 'Vrstvy';
	@override String get facet => 'Fasety';
	@override String get tilde => 'Vlnovka';
}

// Path: common.ratingSource
class _Translations$common$ratingSource$cs extends Translations$common$ratingSource$en {
	_Translations$common$ratingSource$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get critic => 'Kritici';
	@override String get audience => 'Diváci';
	@override String get imdb => 'IMDb';
	@override String get tmdb => 'TMDB';
	@override String get rottenTomatoes => 'Rotten Tomatoes';
	@override String get simkl => 'Simkl';
	@override String get mal => 'MyAnimeList';
	@override String get anilist => 'AniList';
	@override String get trakt => 'Trakt';
	@override String get rottenTomatoesCritic => 'Kritici na Rotten Tomatoes';
	@override String get rottenTomatoesAudience => 'Diváci na Rotten Tomatoes';
	@override String get metacritic => 'Metacritic';
	@override String get letterboxd => 'Letterboxd';
}

// Path: common.mediaKind
class _Translations$common$mediaKind$cs extends Translations$common$mediaKind$en {
	_Translations$common$mediaKind$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get movie => 'Film';
	@override String get show => 'Seriál';
	@override String get season => 'Sezóna';
	@override String get episode => 'Epizoda';
	@override String get artist => 'Interpret';
	@override String get album => 'Album';
	@override String get track => 'Skladba';
	@override String get collection => 'Kolekce';
	@override String get playlist => 'Playlist';
	@override String get clip => 'Klip';
	@override String get photo => 'Fotka';
	@override String get folder => 'Složka';
}

// Path: supporter.errors
class _Translations$supporter$errors$cs extends Translations$supporter$errors$en {
	_Translations$supporter$errors$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get storeUnavailable => 'Nákupy nejsou dostupné. Zkontrolujte, zda jste přihlášeni do obchodu a zda jsou na tomto zařízení nákupy povoleny.';
	@override String get productNotFound => 'Balíček motivů a ikon momentálně není ve vašem obchodě dostupný.';
	@override String get productQueryFailed => 'Cenu se nepodařilo načíst. Zkontrolujte připojení a zkuste to znovu.';
	@override String get purchaseFailed => 'Nákup se nepodařilo dokončit. Zkuste to znovu.';
	@override String get restoreFailed => 'Obchod se nepodařilo kontaktovat kvůli obnovení nákupu. Zkuste to znovu.';
	@override String get nothingToRestore => 'Pro tento účet v obchodě nebyl nalezen žádný nákup Balíčku motivů a ikon.';
}

// Path: themeEditor.slots
class _Translations$themeEditor$slots$cs extends Translations$themeEditor$slots$en {
	_Translations$themeEditor$slots$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get bg => 'Pozadí';
	@override String get surface => 'Povrch';
	@override String get outline => 'Obrys';
	@override String get text => 'Text';
	@override String get textMuted => 'Sekundární text';
	@override String get accent => 'Zvýraznění';
}

// Path: themeEditor.contrast
class _Translations$themeEditor$contrast$cs extends Translations$themeEditor$contrast$en {
	_Translations$themeEditor$contrast$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get textOnBg => 'Text na pozadí';
	@override String get textOnSurface => 'Text na povrchu';
	@override String get textMutedOnBg => 'Sekundární text na pozadí';
	@override String get textMutedOnSurface => 'Sekundární text na povrchu';
	@override String get accentOnBg => 'Zvýraznění na pozadí';
	@override String get accentOnSurface => 'Zvýraznění na povrchu';
	@override String get labelOnAccent => 'Popisek tlačítka na zvýraznění';
}

// Path: hotkeys.actions
class _Translations$hotkeys$actions$cs extends Translations$hotkeys$actions$en {
	_Translations$hotkeys$actions$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get playPause => 'Přehrát/Pozastavit';
	@override String get volumeUp => 'Zvýšit hlasitost';
	@override String get volumeDown => 'Snížit hlasitost';
	@override String seekForward({required Object seconds}) => 'Přetočit vpřed (${seconds} s)';
	@override String seekBackward({required Object seconds}) => 'Přetočit zpět (${seconds} s)';
	@override String get fullscreenToggle => 'Přepnout celou obrazovku';
	@override String get muteToggle => 'Přepnout ztlumení';
	@override String get subtitleToggle => 'Přepnout titulky';
	@override String get audioTrackNext => 'Další zvuková stopa';
	@override String get subtitleTrackNext => 'Další stopa titulků';
	@override String get chapterNext => 'Další kapitola';
	@override String get chapterPrevious => 'Předchozí kapitola';
	@override String get episodeNext => 'Další epizoda';
	@override String get episodePrevious => 'Předchozí epizoda';
	@override String get speedIncrease => 'Zvýšit rychlost';
	@override String get speedDecrease => 'Snížit rychlost';
	@override String get speedReset => 'Obnovit rychlost';
	@override String get zoomIn => 'Přiblížit';
	@override String get zoomOut => 'Oddálit';
	@override String get zoomReset => 'Obnovit přiblížení';
	@override String get subSeekNext => 'Přeskočit na další titulek';
	@override String get subSeekPrev => 'Přeskočit na předchozí titulek';
	@override String get shaderToggle => 'Přepnout shadery';
	@override String get skipMarker => 'Přeskočit úvod/závěrečné titulky';
	@override String get screenshot => 'Pořídit snímek obrazovky';
}

// Path: videoControls.pipErrors
class _Translations$videoControls$pipErrors$cs extends Translations$videoControls$pipErrors$en {
	_Translations$videoControls$pipErrors$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get androidVersion => 'Vyžaduje Android 8.0 nebo novější';
	@override String get iosVersion => 'Vyžaduje iOS 15.0 nebo novější';
	@override String get permissionDisabled => 'Obraz v obraze je vypnutý. Zapněte jej v nastavení systému.';
	@override String get notSupported => 'Zařízení nepodporuje režim obraz v obraze';
	@override String get voSwitchFailed => 'Nepodařilo se přepnout video výstup pro obraz v obraze';
	@override String get failed => 'Režim obraz v obraze se nepodařilo spustit';
	@override String get prepareFailed => 'Režim obraz v obraze se nepodařilo připravit';
	@override String unknown({required Object error}) => 'Došlo k chybě: ${error}';
}

// Path: accountPreferences.groups
class _Translations$accountPreferences$groups$cs extends Translations$accountPreferences$groups$en {
	_Translations$accountPreferences$groups$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get audioAndSubtitles => 'Zvuk a titulky';
	@override String get libraryDisplay => 'Knihovna';
	@override String get personalMedia => 'Osobní média';
}

// Path: accountPreferences.subtitleModes
class _Translations$accountPreferences$subtitleModes$cs extends Translations$accountPreferences$subtitleModes$en {
	_Translations$accountPreferences$subtitleModes$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get none => 'Vybráno ručně';
	@override String get noneDescription => 'Titulky se nikdy nezapnou samy.';
	@override String get defaultMode => 'Podle příznaků stopy';
	@override String get defaultModeDescription => 'Použijí se příznaky výchozí a vynucené uložené u každé stopy titulků.';
	@override String get always => 'Vždy zapnuto';
	@override String get alwaysDescription => 'Pokud existuje stopa titulků v preferovaném jazyce, zapne se.';
	@override String get onlyForced => 'Pouze vynucené titulky';
	@override String get onlyForcedDescription => 'Načtou se pouze stopy označené jako vynucené.';
	@override String get smart => 'Zobrazit při cizím zvuku';
	@override String get smartDescription => 'Titulky se zapnou pouze tehdy, když je zvuk v jiném jazyce.';
}

// Path: accountPreferences.subtitleAccessibilityOptions
class _Translations$accountPreferences$subtitleAccessibilityOptions$cs extends Translations$accountPreferences$subtitleAccessibilityOptions$en {
	_Translations$accountPreferences$subtitleAccessibilityOptions$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get preferNonSdh => 'Preferovat titulky bez SDH';
	@override String get preferSdh => 'Preferovat titulky SDH';
	@override String get onlySdh => 'Pouze titulky SDH';
	@override String get onlyNonSdh => 'Pouze titulky bez SDH';
}

// Path: accountPreferences.forcedSubtitleOptions
class _Translations$accountPreferences$forcedSubtitleOptions$cs extends Translations$accountPreferences$forcedSubtitleOptions$en {
	_Translations$accountPreferences$forcedSubtitleOptions$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get preferNonForced => 'Preferovat nevynucené titulky';
	@override String get preferForced => 'Preferovat vynucené titulky';
	@override String get onlyForced => 'Pouze vynucené titulky';
	@override String get onlyNonForced => 'Pouze nevynucené titulky';
}

// Path: accountPreferences.watchedIndicatorOptions
class _Translations$accountPreferences$watchedIndicatorOptions$cs extends Translations$accountPreferences$watchedIndicatorOptions$en {
	_Translations$accountPreferences$watchedIndicatorOptions$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get none => 'Nikdy';
	@override String get moviesAndShows => 'Filmy a seriály';
	@override String get movies => 'Pouze filmy';
	@override String get shows => 'Pouze seriály';
}

// Path: accountPreferences.mediaReviewsOptions
class _Translations$accountPreferences$mediaReviewsOptions$cs extends Translations$accountPreferences$mediaReviewsOptions$en {
	_Translations$accountPreferences$mediaReviewsOptions$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get usersAndCritics => 'Uživatelé a kritici';
	@override String get usersOnly => 'Pouze uživatelé';
	@override String get criticsOnly => 'Pouze kritici';
	@override String get nobody => 'Skryté';
}

// Path: discover.person
class _Translations$discover$person$cs extends Translations$discover$person$en {
	_Translations$discover$person$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get born => 'Narození';
	@override String get died => 'Úmrtí';
	@override String get birthplace => 'Místo narození';
	@override String dateWithAge({required Object date, required Object age}) => '${date} (věk ${age})';
	@override String dateWithAgeAtDeath({required Object date, required Object age}) => '${date} (ve věku ${age})';
}

// Path: libraries.tabs
class _Translations$libraries$tabs$cs extends Translations$libraries$tabs$en {
	_Translations$libraries$tabs$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get recommended => 'Doporučené';
	@override String get browse => 'Procházet';
	@override String get collections => 'Kolekce';
	@override String get genres => 'Žánry';
	@override String get playlists => 'Playlisty';
}

// Path: libraries.groupings
class _Translations$libraries$groupings$cs extends Translations$libraries$groupings$en {
	_Translations$libraries$groupings$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Seskupení';
	@override String get all => 'Vše';
	@override String get movies => 'Filmy';
	@override String get shows => 'Seriály';
	@override String get seasons => 'Sezóny';
	@override String get episodes => 'Epizody';
	@override String get artists => 'Interpreti';
	@override String get albums => 'Alba';
	@override String get tracks => 'Skladby';
	@override String get folders => 'Složky';
}

// Path: libraries.filterCategories
class _Translations$libraries$filterCategories$cs extends Translations$libraries$filterCategories$en {
	_Translations$libraries$filterCategories$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get genre => 'Žánr';
	@override String get year => 'Rok';
	@override String get contentRating => 'Věkové hodnocení';
	@override String get tag => 'Štítek';
	@override String get unwatched => 'Nezhlédnuté';
	@override String get unplayed => 'Nepřehrané';
	@override String get favorites => 'Oblíbené';
	@override String get filePath => 'Cesta k souboru';
}

// Path: libraries.sortLabels
class _Translations$libraries$sortLabels$cs extends Translations$libraries$sortLabels$en {
	_Translations$libraries$sortLabels$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Název';
	@override String get dateAdded => 'Datum přidání';
	@override String get releaseDate => 'Datum vydání';
	@override String get rating => 'Hodnocení';
	@override String get communityRating => 'Hodnocení komunity';
	@override String get criticRating => 'Hodnocení kritiků';
	@override String get userRating => 'Hodnocení uživatelů';
	@override String get datePlayed => 'Datum přehrání';
	@override String get playCount => 'Počet přehrání';
	@override String get productionYear => 'Rok produkce';
	@override String get runtime => 'Délka';
	@override String get officialRating => 'Oficiální hodnocení';
	@override String get premiereDate => 'Datum premiéry';
	@override String get startDate => 'Datum zahájení';
	@override String get airTime => 'Čas vysílání';
	@override String get studio => 'Studio';
	@override String get random => 'Náhodně';
	@override String get dateShared => 'Datum sdílení';
	@override String get latestEpisodeAirDate => 'Datum vysílání nejnovější epizody';
	@override String get lastEpisodeDateAdded => 'Datum přidání poslední epizody';
	@override String get dateDownloaded => 'Datum stažení';
	@override String get size => 'Velikost';
	@override String get library => 'Knihovna';
}

// Path: libraries.advancedFilters
class _Translations$libraries$advancedFilters$cs extends Translations$libraries$advancedFilters$en {
	_Translations$libraries$advancedFilters$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get include => 'Zahrnout';
	@override String get exclude => 'Vyloučit';
	@override String get any => 'Jakýkoli';
	@override String get yes => 'Ano';
	@override String get no => 'Ne';
	@override String not({required Object value}) => 'Ne ${value}';
	@override String valueCount({required Object count}) => 'Vybráno: ${count}';
	@override String valueCountExcluded({required Object count}) => 'Vyloučeno: ${count}';
	@override String get searchValues => 'Hledat hodnoty';
	@override String get noValues => 'Žádné hodnoty';
	@override String get matchContains => 'Obsahuje';
	@override String get matchNotContains => 'Neobsahuje';
	@override String get matchIs => 'Je';
	@override String get matchIsNot => 'Není';
	@override String get matchBeginsWith => 'Začíná na';
	@override String get matchEndsWith => 'Končí na';
	@override String get textHint => 'Zadejte hledaný text';
	@override String get from => 'Od';
	@override String get to => 'Do';
	@override String range({required Object from, required Object to}) => '${from} až ${to}';
	@override String atLeast({required Object value}) => '${value} a více';
	@override String atMost({required Object value}) => 'Až ${value}';
	@override String dateLastDays({required Object count}) => 'Posledních ${count} dní';
	@override String get dateLastYear => 'Poslední rok';
	@override String dateOlderThanDays({required Object count}) => 'Starší než ${count} dní';
	@override String get dateOlderThanYear => 'Starší než rok';
}

// Path: explore.rows
class _Translations$explore$rows$cs extends Translations$explore$rows$en {
	_Translations$explore$rows$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get watchlist => 'Seznam k zhlédnutí';
	@override String get recommendedMovies => 'Doporučené filmy';
	@override String get recommendedShows => 'Doporučené seriály';
	@override String get trendingMovies => 'Trendy filmy';
	@override String get trendingShows => 'Trendy seriály';
	@override String get popularMovies => 'Populární filmy';
	@override String get popularShows => 'Populární seriály';
	@override String get trendingAnime => 'Trendy anime';
	@override String get suggestedAnime => 'Navrhovaná anime';
	@override String get airingAnime => 'Nejlepší aktuálně vysílaná anime';
	@override String get popularAnime => 'Nejoblíbenější anime';
	@override String get trending => 'Trendy';
	@override String get upcomingMovies => 'Připravované filmy';
	@override String get upcomingShows => 'Připravované seriály';
}

// Path: explore.status
class _Translations$explore$status$cs extends Translations$explore$status$en {
	_Translations$explore$status$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get airing => 'Vysílá se';
	@override String get ended => 'Ukončeno';
	@override String get canceled => 'Zrušeno';
	@override String get upcoming => 'Připravuje se';
}

// Path: explore.badge
class _Translations$explore$badge$cs extends Translations$explore$badge$en {
	_Translations$explore$badge$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String rankPopular({required Object n}) => '${n}. nejpopulárnější';
	@override String rankAiring({required Object n}) => '${n}. nejvysílanější';
	@override String rankRated({required Object n}) => '${n}. nejlépe hodnocené';
	@override String rankTrending({required Object n}) => '${n}. v trendech';
	@override String rankSeasonal({required Object n, required Object season}) => '${n}. v období ${season}';
	@override String watchingNow({required Object n}) => 'Sleduje: ${n}';
	@override String get available => 'Dostupné';
	@override String get partiallyAvailable => 'Částečně dostupné';
	@override String get availableIn4k => 'Dostupné ve 4K';
	@override String get requested => 'Vyžádáno';
	@override String get pendingApproval => 'Čeká na schválení';
	@override String get processing => 'Zpracovává se';
	@override String get declined => 'Zamítnuto';
	@override String get requestFailed => 'Požadavek se nezdařil';
	@override String get requested4k => 'Vyžádáno ve 4K';
	@override String seasonsAvailable({required Object available, required Object total}) => '${available}/${total} sezón';
	@override String nextEpisodeIn({required Object episode, required Object duration}) => 'Ep. ${episode} za ${duration}';
	@override String nextAiringIn({required Object duration}) => 'Další za ${duration}';
	@override String episodesShort({required Object n}) => '${n} ep.';
	@override String minutesPerEpisode({required Object n}) => '${n} min/ep.';
	@override String get adult => '18+';
}

// Path: explore.stats
class _Translations$explore$stats$cs extends Translations$explore$stats$en {
	_Translations$explore$stats$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String listed({required Object n}) => 'V seznamech: ${n}';
	@override String viewersDay({required Object n}) => 'Dnes zhlédlo: ${n}';
	@override String viewersWeek({required Object n}) => 'Tento týden zhlédlo: ${n}';
	@override String viewersMonth({required Object n}) => 'Tento měsíc zhlédlo: ${n}';
	@override String viewersYear({required Object n}) => 'Letos zhlédlo: ${n}';
	@override String viewersAllTime({required Object n}) => 'Diváků: ${n}';
	@override String planning({required Object n}) => 'Plánuje zhlédnout: ${n}';
	@override String favorited({required Object n}) => 'V oblíbených: ${n}';
	@override String dropRate({required Object percent}) => 'Přestalo sledovat: ${percent}';
	@override String comments({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: '${n} komentář',
		few: '${n} komentáře',
		many: '${n} komentáře',
		other: '${n} komentářů',
	);
	@override String votes({required Object n}) => 'Hlasů: ${n}';
	@override String watching({required Object n}) => 'Právě sleduje: ${n}';
	@override String completed({required Object n}) => 'Dokončilo: ${n}';
	@override String onHold({required Object n}) => 'Pozastaveno: ${n}';
	@override String dropped({required Object n}) => 'Přestalo sledovat: ${n}';
}

// Path: explore.season
class _Translations$explore$season$cs extends Translations$explore$season$en {
	_Translations$explore$season$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get winter => 'Zima';
	@override String get spring => 'Jaro';
	@override String get summer => 'Léto';
	@override String get fall => 'Podzim';
	@override String withYear({required Object season, required Object year}) => '${season} ${year}';
}

// Path: explore.format
class _Translations$explore$format$cs extends Translations$explore$format$en {
	_Translations$explore$format$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get tv => 'TV';
	@override String get tvShort => 'Krátký TV';
	@override String get movie => 'Film';
	@override String get special => 'Speciál';
	@override String get ova => 'OVA';
	@override String get ona => 'ONA';
	@override String get music => 'Hudba';
	@override String get other => 'Jiné';
}

// Path: explore.sourceMaterial
class _Translations$explore$sourceMaterial$cs extends Translations$explore$sourceMaterial$en {
	_Translations$explore$sourceMaterial$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get original => 'Původní';
	@override String get manga => 'Manga';
	@override String get lightNovel => 'Light novel';
	@override String get novel => 'Román';
	@override String get visualNovel => 'Vizuální novela';
	@override String get game => 'Hra';
	@override String get webComic => 'Webový komiks';
	@override String get musicRelease => 'Hudba';
	@override String get otherMedia => 'Jiné';
}

// Path: explore.creditRole
class _Translations$explore$creditRole$cs extends Translations$explore$creditRole$en {
	_Translations$explore$creditRole$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get actor => 'Herec';
	@override String get director => 'Režisér';
	@override String get writer => 'Scenárista';
	@override String get producer => 'Producent';
	@override String get creator => 'Tvůrce';
	@override String get composer => 'Skladatel';
}

// Path: explore.relation
class _Translations$explore$relation$cs extends Translations$explore$relation$en {
	_Translations$explore$relation$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get prequel => 'Prequel';
	@override String get sequel => 'Sequel';
	@override String get sideStory => 'Vedlejší příběh';
	@override String get spinOff => 'Spin-off';
	@override String get alternativeVersion => 'Alternativní verze';
	@override String get summary => 'Shrnutí';
	@override String get parentStory => 'Nadřazený příběh';
	@override String get adaptation => 'Adaptace';
	@override String get other => 'Související';
}

// Path: explore.detail
class _Translations$explore$detail$cs extends Translations$explore$detail$en {
	_Translations$explore$detail$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get originalTitle => 'Původní název';
	@override String get alsoKnownAs => 'Také známé jako';
	@override String get studios => 'Studia';
	@override String get country => 'Země';
	@override String get language => 'Jazyk';
	@override String get released => 'Vydáno';
	@override String get physicalRelease => 'Na disku';
	@override String get ended => 'Skončilo';
	@override String addedOn({required Object date}) => 'Přidáno ${date}';
	@override String get yourRating => 'Vaše hodnocení';
	@override String get budget => 'Rozpočet';
	@override String get revenue => 'Tržby';
	@override String get contentAdvisory => 'Věkové doporučení';
	@override String get tags => 'Štítky';
	@override String get revealSpoilerTags => 'Zobrazit štítky se spoilery';
	@override String get links => 'Odkazy';
	@override String get watchOn => 'Sledovat na';
	@override String get watchTrailer => 'Sledovat upoutávku';
	@override String openOn({required Object site}) => 'Otevřít na ${site}';
	@override String get trailerUnavailable => 'Upoutávku se na tomto zařízení nepodařilo otevřít';
	@override String get linkUnavailable => 'Tento odkaz se na tomto zařízení nepodařilo otevřít';
	@override String get crew => 'Štáb';
	@override String get ratings => 'Hodnocení';
	@override String get schedule => 'Program';
	@override String recommendedByUsers({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n,
		one: 'Doporučuje ${n} uživatel',
		few: 'Doporučují ${n} uživatelé',
		many: 'Doporučuje ${n} uživatele',
		other: 'Doporučuje ${n} uživatelů',
	);
	@override String recommendedBy({required Object who}) => 'Doporučuje: ${who}';
	@override String favoritedBy({required Object who}) => 'V oblíbených u: ${who}';
	@override String unairedEpisodes({required Object n}) => 'Dosud nevysíláno: ${n}';
	@override String recommendedByPercent({required Object percent}) => 'Doporučuje ${percent} diváků';
	@override String get relatedTitles => 'Související tituly';
	@override String get background => 'Pozadí';
}

// Path: liveTv.recordSettings
class _Translations$liveTv$recordSettings$cs extends Translations$liveTv$recordSettings$en {
	_Translations$liveTv$recordSettings$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get startEarly => 'Začít dříve (sekundy)';
	@override String get endLate => 'Skončit později (sekundy)';
	@override String get newOnly => 'Pouze nové epizody';
	@override String get anyChannel => 'Nahrávat na jakémkoli kanálu';
	@override String get anyTime => 'Nahrávat v jakýkoli čas';
	@override String get skipInLibrary => 'Přeskočit epizody, které již jsou v knihovně';
	@override String get keepUpTo => 'Počet uchovávaných epizod';
	@override String get keepUpToHint => '0 uchová každou epizodu';
}

// Path: music.discography
class _Translations$music$discography$cs extends Translations$music$discography$en {
	_Translations$music$discography$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get singlesAndEps => 'Singly a EP';
	@override String get live => 'Živá alba';
	@override String get compilations => 'Kompilace';
}

// Path: watchTogether.notices
class _Translations$watchTogether$notices$cs extends Translations$watchTogether$notices$en {
	_Translations$watchTogether$notices$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String pressedPlay({required Object name}) => 'Uživatel ${name} stiskl přehrávání';
	@override String get playbackStarted => 'Přehrávání bylo spuštěno';
	@override String paused({required Object name}) => 'Uživatel ${name} pozastavil přehrávání';
	@override String get playbackPaused => 'Přehrávání bylo pozastaveno';
	@override String jumpedTo({required Object name, required Object position}) => 'Uživatel ${name} přeskočil na ${position}';
	@override String roomJumpedTo({required Object position}) => 'Přeskočeno na ${position}';
	@override String changedSpeed({required Object name, required Object speed}) => 'Uživatel ${name} nastavil rychlost na ${speed}';
	@override String speedChanged({required Object speed}) => 'Rychlost nastavena na ${speed}';
	@override String startedMedia({required Object name, required Object title}) => 'Uživatel ${name} spustil ${title}';
	@override String mediaStarted({required Object title}) => 'Právě se přehrává ${title}';
	@override String stoppedMedia({required Object name}) => 'Uživatel ${name} zastavil video';
	@override String get mediaStopped => 'Video bylo zastaveno';
	@override String waitingFor({required Object name}) => 'Čeká se na uživatele ${name}...';
	@override String get waitingForSomeone => 'Čeká se, až někdo dožene ostatní...';
	@override String get finished => 'Dokončeno';
	@override String hostChangedTo({required Object name}) => 'Hostitelem je nyní ${name}';
	@override String get youAreNowHost => 'Nyní jste hostitel';
	@override String joined({required Object name}) => 'Uživatel ${name} se připojil';
	@override String left({required Object name}) => 'Uživatel ${name} odešel';
	@override String get controlRefused => 'Přehrávání může ovládat pouze hostitel';
	@override String get searchFailed => 'Některé servery se nepodařilo prohledat kvůli videu z místnosti';
	@override String get playBlocked => 'Stisknutím přehrávání spustíte';
	@override String get shareFailed => 'Toto video se nepodařilo sdílet s místností';
	@override String get downloadNotShared => 'Stažené položky se s místností nesdílejí, dokud je jejich server offline';
	@override String get openFailed => 'Video z místnosti se nepodařilo otevřít';
}

// Path: watchTogether.ended
class _Translations$watchTogether$ended$cs extends Translations$watchTogether$ended$en {
	_Translations$watchTogether$ended$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get ended => 'Hostitel ukončil místnost';
	@override String get kicked => 'Byli jste odebráni z místnosti';
	@override String get expired => 'Platnost místnosti vypršela';
	@override String get replaced => 'K této místnosti jste se připojili na jiném zařízení';
	@override String get lost => 'Připojení k místnosti bylo ztraceno';
}

// Path: watchTogether.errors
class _Translations$watchTogether$errors$cs extends Translations$watchTogether$errors$en {
	_Translations$watchTogether$errors$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get invalidCode => 'To není kód místnosti. Kódy mají 6 písmen a číslic, bez 0, 1, I, L a O.';
	@override String get roomNotFound => 'Žádná místnost s tímto kódem neexistuje. Možná už skončila.';
	@override String get roomFull => 'Tato místnost je plná.';
	@override String get roomLocked => 'Hostitel tuto místnost zamkl.';
	@override String get relayFull => 'Společné sledování je teď vytížené. Zkuste to později.';
	@override String get unreachable => 'Relay Společného sledování se nepodařilo kontaktovat. Zkontrolujte připojení.';
	@override String get rateLimited => 'Příliš mnoho pokusů. Chvíli počkejte a zkuste to znovu.';
	@override String get clientBlocked => 'Tato verze Plezy nemůže relay používat. Aktualizujte aplikaci.';
	@override String get forbidden => 'To může udělat pouze hostitel.';
	@override String get notInRoom => 'Nejste v žádné místnosti.';
	@override String get alreadyInRoom => 'V místnosti již jste.';
	@override String get resumeFailed => 'K místnosti se nepodařilo znovu připojit.';
	@override String get unsupported => 'Relay to nepodporuje.';
	@override String get generic => 'Něco se pokazilo. Zkuste to znovu.';
}

// Path: downloads.backgroundWarning
class _Translations$downloads$backgroundWarning$cs extends Translations$downloads$backgroundWarning$en {
	_Translations$downloads$backgroundWarning$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get bannerBlocked => 'Stahování se zastaví, jakmile opustíte aplikaci';
	@override String get bannerDegraded => 'Stahování na pozadí může být omezeno';
	@override String get bannerAction => 'Podrobnosti';
	@override String get sheetTitle => 'Stahování na pozadí je blokováno';
	@override String get sheetTitleDegraded => 'Stahování na pozadí může být omezeno';
	@override String get sheetIntro => 'Android brání Plezy ve spolehlivém stahování na pozadí.';
	@override String get sheetIntroDegraded => 'Vaše zařízení omezuje, kdy může Plezy stahovat na pozadí.';
	@override String get reasonBackgroundRestricted => 'Využití Plezy na pozadí je omezeno. Nastavte jeho využití baterie nebo pozadí na „Bez omezení“.';
	@override String get reasonStandbyRestricted => 'Android přepnul Plezy do omezeného pohotovostního stavu. Nastavte jeho využití baterie na „Bez omezení“.';
	@override String get reasonDownloadChannelBlocked => 'Oznámení o stahování jsou vypnutá, takže průběh a ovládací prvky nemusí být dostupné.';
	@override String get reasonNotificationsDisabled => 'Oznámení jsou vypnutá. V Androidu 13 nebo novějším jsou pro dlouhá stahování na pozadí nutná.';
	@override String get reasonDataSaver => 'Spořič dat je zapnutý, což blokuje stahování na pozadí přes mobilní data. Přes Wi-Fi by stahování mělo stále fungovat.';
	@override String get reasonOemUnknown => 'Stahování se opakovaně zastavilo, když bylo Plezy na pozadí. Zkontrolujte nastavení baterie nebo využití pozadí pro Plezy.';
	@override String get openSettings => 'Otevřít nastavení';
	@override String get stillNotWorking => 'Nápověda pro vaše zařízení';
	@override String get stillNotWorkingDescription => 'Postupy pro vaše zařízení najdete zde. Pokud potíže přetrvávají, odešlete protokol z Nastavení › Zobrazit protokoly.';
	@override String get dialogTitle => 'Stahování se nemusí dokončit';
	@override String get dialogDownloadAnyway => 'Přesto stáhnout';
	@override String get dialogFixFirst => 'Nejprve to opravit';
	@override String get statusTile => 'Stahování na pozadí';
	@override String get statusOk => 'Může běžet na pozadí';
	@override String get statusBlocked => 'Blokováno nastavením systému';
	@override String get statusDegraded => 'Omezeno nastavením systému';
	@override String get statusUnknown => 'Zatím nezkontrolováno';
	@override String get settingsUnavailable => 'Nastavení systému se na tomto zařízení nepodařilo otevřít';
	@override String get linkUnavailable => 'Web dontkillmyapp.com se na tomto zařízení nepodařilo otevřít';
}

// Path: downloads.groupings
class _Translations$downloads$groupings$cs extends Translations$downloads$groupings$en {
	_Translations$downloads$groupings$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get library => 'Knihovna';
	@override String get collections => 'Kolekce';
}

// Path: companionRemote.session
class _Translations$companionRemote$session$cs extends Translations$companionRemote$session$en {
	_Translations$companionRemote$session$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get startingServer => 'Spouštění vzdáleného serveru...';
	@override String get hostAddress => 'Adresa hostitele';
	@override String get connected => 'Připojeno';
	@override String get serverRunning => 'Vzdálený server je aktivní';
	@override String get serverStopped => 'Vzdálený server je zastaven';
	@override String get serverRunningDescription => 'Mobilní zařízení ve vaší síti se mohou k této aplikaci připojit';
	@override String get serverStoppedDescription => 'Spusťte server, aby se mohla připojit mobilní zařízení';
	@override String get usePhoneToControl => 'Tuto aplikaci ovládejte mobilním zařízením';
	@override String get startServer => 'Spustit server';
	@override String get stopServer => 'Zastavit server';
	@override String get minimize => 'Minimalizovat';
	@override String get manualAddressHint => 'Adresa pro ruční připojení:';
}

// Path: companionRemote.pairing
class _Translations$companionRemote$pairing$cs extends Translations$companionRemote$pairing$en {
	_Translations$companionRemote$pairing$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get discoveryDescription => 'Zařízení s Plezy a stejným účtem Plex se zobrazí zde';
	@override String get hostAddressHint => '192.168.1.100:48632';
	@override String get connecting => 'Připojování...';
	@override String get searchingForDevices => 'Hledání zařízení...';
	@override String get noDevicesFound => 'Ve vaší síti nebyla nalezena žádná zařízení';
	@override String get noDevicesHint => 'Otevřete Plezy na počítači a použijte stejnou síť Wi-Fi';
	@override String get availableDevices => 'Dostupná zařízení';
	@override String get manualConnection => 'Ruční připojení';
	@override String get cryptoInitFailed => 'Zabezpečené připojení se nepodařilo spustit. Nejprve se přihlaste k Plexu.';
	@override String get validationHostRequired => 'Zadejte prosím adresu hostitele';
	@override String get validationHostFormat => 'Formát musí být IP:port (např. 192.168.1.100:48632)';
	@override String get connectionTimedOut => 'Vypršel časový limit připojení. Použijte na obou zařízeních stejnou síť.';
	@override String get sessionNotFound => 'Zařízení nebylo nalezeno. Ujistěte se, že na hostiteli běží Plezy.';
	@override String get authFailed => 'Ověření se nezdařilo. Obě zařízení musí mít stejný účet Plex.';
	@override String failedToConnect({required Object error}) => 'Připojení se nezdařilo: ${error}';
}

// Path: companionRemote.remote
class _Translations$companionRemote$remote$cs extends Translations$companionRemote$remote$en {
	_Translations$companionRemote$remote$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get disconnectConfirm => 'Chcete se odpojit od vzdálené relace?';
	@override String get reconnecting => 'Opětovné připojování...';
	@override String attemptOf({required Object current}) => 'Pokus ${current} z 5';
	@override String get retryNow => 'Zkusit hned';
	@override String get tabRemote => 'Ovladač';
	@override String get tabPlay => 'Přehrát';
	@override String get tabMore => 'Více';
	@override String get menu => 'Nabídka';
	@override String get tabNavigation => 'Navigace po kartách';
	@override String get tabDiscover => 'Objevovat';
	@override String get tabLibraries => 'Knihovny';
	@override String get tabSearch => 'Hledat';
	@override String get tabDownloads => 'Stažené';
	@override String get tabSettings => 'Nastavení';
	@override String get previous => 'Předchozí';
	@override String get playPause => 'Přehrát/Pozastavit';
	@override String get next => 'Další';
	@override String get seekBack => 'Zpět';
	@override String get stop => 'Stop';
	@override String get seekForward => 'Vpřed';
	@override String get volume => 'Hlasitost';
	@override String get volumeDown => 'Ztišit';
	@override String get volumeUp => 'Zesílit';
	@override String get fullscreen => 'Celá obrazovka';
	@override String get subtitles => 'Titulky';
	@override String get audio => 'Zvuk';
	@override String get searchHint => 'Hledat na počítači...';
}

// Path: companionRemote.errors
class _Translations$companionRemote$errors$cs extends Translations$companionRemote$errors$en {
	_Translations$companionRemote$errors$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get noNetworkInterface => 'Nebylo nalezeno žádné síťové rozhraní';
	@override String get authenticationFailed => 'Ověření se nezdařilo';
	@override String serverStartFailed({required Object error}) => 'Vzdálený server se nepodařilo spustit: ${error}';
	@override String commandFailed({required Object error}) => 'Vzdálený příkaz se nepodařilo odeslat: ${error}';
	@override String get joinTimedOut => 'Vypršel časový limit připojení k relaci';
	@override String get failedToConnectAnyAddress => 'Nepodařilo se připojit k žádné adrese';
	@override String connectionLostAfterAttempts({required Object attempts}) => 'Připojení bylo ztraceno po ${attempts} pokusech';
	@override String get connectionLost => 'Připojení bylo ztraceno';
}

// Path: services.names
class _Translations$services$names$cs extends Translations$services$names$en {
	_Translations$services$names$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get mal => 'MyAnimeList';
	@override String get anilist => 'AniList';
	@override String get simkl => 'Simkl';
	@override String get seerr => 'Seerr';
	@override String get mdblist => 'MDBList';
}

// Path: services.simklReconnect
class _Translations$services$simklReconnect$cs extends Translations$services$simklReconnect$en {
	_Translations$services$simklReconnect$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Znovu připojit Simkl';
	@override String get subtitle => 'Simkl ruší způsob přihlášení, který toto připojení používá. Opětovné připojení otevře simkl.com ke schválení Plezy — Plezy nikdy nevidí vaše heslo. Vaše historie sledování na Simklu zůstane zachována.';
}

// Path: services.deviceCode
class _Translations$services$deviceCode$cs extends Translations$services$deviceCode$en {
	_Translations$services$deviceCode$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String title({required Object service}) => 'Aktivovat Plezy ve službě ${service}';
	@override String get instructions => 'Naskenujte QR kód, nebo přejděte na níže uvedenou adresu a zadejte tento kód:';
	@override String openToActivate({required Object service}) => 'Otevřít ${service} a aktivovat';
	@override String get copyCode => 'Kopírovat aktivační kód';
	@override String get waitingForAuthorization => 'Čekání na autorizaci…';
	@override String get codeCopied => 'Kód byl zkopírován';
}

// Path: services.oauthProxy
class _Translations$services$oauthProxy$cs extends Translations$services$oauthProxy$en {
	_Translations$services$oauthProxy$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String title({required Object service}) => 'Přihlásit se ke službě ${service}';
	@override String get body => 'Naskenujte tento QR kód nebo otevřete adresu na libovolném zařízení.';
	@override String openToSignIn({required Object service}) => 'Otevřít ${service} a přihlásit se';
}

// Path: services.pendingAuth
class _Translations$services$pendingAuth$cs extends Translations$services$pendingAuth$en {
	_Translations$services$pendingAuth$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get copyUrl => 'Kopírovat přihlašovací adresu';
	@override String get urlCopied => 'Adresa byla zkopírována';
}

// Path: services.libraryFilter
class _Translations$services$libraryFilter$cs extends Translations$services$libraryFilter$en {
	_Translations$services$libraryFilter$cs._(TranslationsCs root) : this._root = root, super.internal(root);

	final TranslationsCs _root; // ignore: unused_field

	// Translations
	@override String get title => 'Filtr knihoven';
	@override String get subtitleAllSyncing => 'Synchronizují se všechny knihovny';
	@override String get subtitleNoneSyncing => 'Nic se nesynchronizuje';
	@override String subtitleBlocked({required Object count}) => 'Blokováno: ${count}';
	@override String subtitleAllowed({required Object count}) => 'Povoleno: ${count}';
	@override String get mode => 'Režim filtru';
	@override String get modeBlacklist => 'Seznam blokovaných';
	@override String get modeWhitelist => 'Seznam povolených';
	@override String get modeHintBlacklist => 'Synchronizovat všechny knihovny kromě těch, které jsou níže zaškrtnuty.';
	@override String get modeHintWhitelist => 'Synchronizovat pouze knihovny zaškrtnuté níže.';
	@override String get libraries => 'Knihovny';
	@override String get noLibraries => 'Žádné knihovny nejsou k dispozici';
}

/// The flat map containing all translations for locale <cs>.
/// Only for edge cases! For simple maps, use the map function of this library.
///
/// The Dart AOT compiler has issues with very large switch statements,
/// so the map is split into smaller functions (512 entries each).
extension on TranslationsCs {
	dynamic _flatMapFunction(String path) {
		return switch (path) {
			'app.title' => 'Plezy',
			'appIcon.title' => 'Ikona aplikace',
			'appIcon.defaultIcon' => 'Výchozí',
			'appIcon.current' => 'Aktuální ikona',
			'appIcon.locked' => 'Součást Balíčku motivů a ikon',
			'appIcon.lockedHint' => 'Alternativní ikony jsou součástí Balíčku motivů a ikon.',
			'appIcon.changeFailed' => 'Ikonu aplikace se nepodařilo změnit',
			'appIcon.launcherHint' => 'Nová ikona se na domovské obrazovce objeví po opuštění Plezy.',
			'appIcon.tvLauncherHint' => 'Nový banner se objeví po opuštění Plezy. Android TV může starý banner zobrazovat, dokud se televizor nerestartuje.',
			'appIcon.names.midnight' => 'Půlnoc',
			'appIcon.names.ember' => 'Žhavé uhlíky',
			'appIcon.names.paper' => 'Papír',
			'appIcon.names.oled' => 'OLED',
			'appIcon.names.line' => 'Linka',
			'appIcon.names.ocean' => 'Oceán',
			'appIcon.names.ultraviolet' => 'Ultrafialová',
			'appIcon.names.matcha' => 'Matcha',
			'appIcon.names.sunset' => 'Západ slunce',
			'appIcon.names.gold' => 'Zlatá',
			'appIcon.names.titanium' => 'Titan',
			'appIcon.names.glass' => 'Sklo',
			'appIcon.names.crt' => 'CRT',
			'appIcon.names.vhs' => 'VHS',
			'appIcon.names.synthwave' => 'Synthwave',
			'appIcon.names.pixel' => 'Pixel',
			'appIcon.names.neon' => 'Neon',
			'appIcon.names.sticker' => 'Nálepka',
			'appIcon.names.ticket' => 'Vstupenka',
			'appIcon.names.pop' => 'Pop',
			'appIcon.names.strata' => 'Vrstvy',
			'appIcon.names.facet' => 'Fasety',
			'appIcon.names.tilde' => 'Vlnovka',
			'auth.signInWithPlex' => 'Přihlásit se přes Plex',
			'auth.showQRCode' => 'Zobrazit QR kód',
			'auth.authenticate' => 'Ověřit',
			'auth.authenticationTimeout' => 'Časový limit ověření vypršel. Zkuste to prosím znovu.',
			'auth.scanQRToSignIn' => 'Naskenujte tento QR kód a přihlaste se',
			'auth.waitingForAuth' => 'Čekání na ověření...\nPřihlaste se ve svém prohlížeči.',
			'auth.useBrowser' => 'Použít prohlížeč',
			'auth.or' => 'nebo',
			'auth.connectToMediaBrowser' => ({required Object product}) => 'Připojit k ${product}',
			'auth.quickConnect' => 'Quick Connect',
			'auth.useQuickConnect' => 'Použít Quick Connect',
			'auth.quickConnectInstructions' => 'Otevřete Quick Connect v Jellyfinu a zadejte tento kód.',
			'auth.quickConnectWaiting' => 'Čekání na schválení…',
			'auth.quickConnectCancel' => 'Zrušit',
			'auth.quickConnectExpired' => 'Platnost Quick Connect vypršela. Zkuste to znovu.',
			'auth.localDataRecoveryRequired' => 'Plezy se nepodařilo bezpečně obnovit místní přihlašovací údaje a čekající data o přehrávání. Přihlaste se prosím znovu.',
			'auth.pinCheckRejected' => 'Kontrola PINu Plex byla zamítnuta',
			'common.cancel' => 'Zrušit',
			'common.save' => 'Uložit',
			'common.close' => 'Zavřít',
			'common.clear' => 'Vymazat',
			'common.reset' => 'Obnovit výchozí',
			'common.later' => 'Později',
			'common.submit' => 'Odeslat',
			'common.confirm' => 'Potvrdit',
			'common.retry' => 'Zkusit znovu',
			'common.logout' => 'Odhlásit se',
			'common.unknown' => 'Neznámé',
			'common.refresh' => 'Obnovit',
			'common.yes' => 'Ano',
			'common.no' => 'Ne',
			'common.delete' => 'Smazat',
			'common.edit' => 'Upravit',
			'common.shuffle' => 'Náhodně',
			'common.addTo' => 'Přidat do...',
			'common.createNew' => 'Vytvořit',
			'common.connect' => 'Připojit',
			'common.disconnect' => 'Odpojit',
			'common.play' => 'Přehrát',
			'common.pause' => 'Pozastavit',
			'common.resume' => 'Pokračovat',
			'common.error' => 'Chyba',
			'common.search' => 'Hledat',
			'common.home' => 'Domů',
			'common.back' => 'Zpět',
			'common.settings' => 'Nastavení',
			'common.mute' => 'Ztlumit',
			'common.ok' => 'OK',
			'common.off' => 'Vypnuto',
			'common.options' => 'Možnosti',
			'common.seasonNumber' => ({required Object number}) => 'Sezóna ${number}',
			'common.episodeNumberTitle' => ({required Object number, required Object title}) => 'Epizoda ${number} – ${title}',
			'common.chapterNumber' => ({required Object number}) => 'Kapitola ${number}',
			'common.reconnect' => 'Znovu připojit',
			'common.viewAll' => 'Zobrazit vše',
			'common.checkingNetwork' => 'Kontrola sítě...',
			'common.loadingServers' => 'Načítání serverů...',
			'common.connectingToServers' => 'Připojování k serverům...',
			'common.startingOfflineMode' => 'Spouštění offline režimu...',
			'common.loading' => 'Načítání...',
			'common.fullscreen' => 'Celá obrazovka',
			'common.exitFullscreen' => 'Ukončit celou obrazovku',
			'common.pressBackAgainToExit' => 'Dalším stisknutím tlačítka Zpět aplikaci ukončíte',
			'common.ratingSource.critic' => 'Kritici',
			'common.ratingSource.audience' => 'Diváci',
			'common.ratingSource.imdb' => 'IMDb',
			'common.ratingSource.tmdb' => 'TMDB',
			'common.ratingSource.rottenTomatoes' => 'Rotten Tomatoes',
			'common.ratingSource.simkl' => 'Simkl',
			'common.ratingSource.mal' => 'MyAnimeList',
			'common.ratingSource.anilist' => 'AniList',
			'common.ratingSource.trakt' => 'Trakt',
			'common.ratingSource.rottenTomatoesCritic' => 'Kritici na Rotten Tomatoes',
			'common.ratingSource.rottenTomatoesAudience' => 'Diváci na Rotten Tomatoes',
			'common.ratingSource.metacritic' => 'Metacritic',
			'common.ratingSource.letterboxd' => 'Letterboxd',
			'common.notAvailable' => 'N/A',
			'common.url' => 'URL',
			'common.letterKeys' => 'ABC',
			'common.mediaKind.movie' => 'Film',
			'common.mediaKind.show' => 'Seriál',
			'common.mediaKind.season' => 'Sezóna',
			'common.mediaKind.episode' => 'Epizoda',
			'common.mediaKind.artist' => 'Interpret',
			'common.mediaKind.album' => 'Album',
			'common.mediaKind.track' => 'Skladba',
			'common.mediaKind.collection' => 'Kolekce',
			'common.mediaKind.playlist' => 'Playlist',
			'common.mediaKind.clip' => 'Klip',
			'common.mediaKind.photo' => 'Fotka',
			'common.mediaKind.folder' => 'Složka',
			'screens.licenses' => 'Licence',
			'screens.switchProfile' => 'Přepnout profil',
			'screens.subtitleStyling' => 'Styl titulků',
			'screens.mpvConfig' => 'mpv.conf',
			'screens.logs' => 'Protokoly',
			'update.available' => 'Je dostupná aktualizace',
			'update.versionAvailable' => ({required Object version}) => 'Je dostupná verze ${version}',
			'update.currentVersion' => ({required Object version}) => 'Aktuální: ${version}',
			'update.skipVersion' => 'Přeskočit tuto verzi',
			'update.viewRelease' => 'Zobrazit vydání',
			'update.latestVersion' => 'Používáte nejnovější verzi',
			'update.checkFailed' => 'Kontrola aktualizací se nezdařila',
			'supporter.title' => 'Balíček motivů a ikon',
			'supporter.intro' => 'Nepovinný jednorázový nákup, který přidává vzhledová vylepšení:',
			'supporter.presetThemes' => 'Přednastavené motivy',
			'supporter.presetThemesDescription' => 'Žhavé uhlíky, Ledovec, Les, Švestka a Papír',
			'supporter.customTheme' => 'Vlastní motiv',
			'supporter.customThemeDescription' => 'Vyberte si každou barvu sami',
			'supporter.appIcons' => 'Ikony aplikace',
			'supporter.appIconsDescription' => 'Vyberte si alternativní ikonu Plezy',
			'supporter.buy' => ({required Object price}) => 'Koupit za ${price}',
			'supporter.loadingPrice' => 'Načítání ceny...',
			'supporter.restore' => 'Obnovit nákupy',
			'supporter.pending' => 'Váš nákup čeká na zaplacení nebo schválení. Vylepšení se odemknou, jakmile jej obchod dokončí.',
			'supporter.thankYouTitle' => 'Děkujeme za nákup',
			'supporter.thankYouBody' => 'Balíček motivů a ikon je odemčen.',
			'supporter.tileSubtitle' => 'Odemkněte motivy a ikony aplikace jednorázovým nákupem',
			'supporter.tileSubtitleThemesOnly' => 'Odemkněte motivy jednorázovým nákupem',
			'supporter.tileUnlocked' => 'Odemčeno — děkujeme za nákup',
			'supporter.errors.storeUnavailable' => 'Nákupy nejsou dostupné. Zkontrolujte, zda jste přihlášeni do obchodu a zda jsou na tomto zařízení nákupy povoleny.',
			'supporter.errors.productNotFound' => 'Balíček motivů a ikon momentálně není ve vašem obchodě dostupný.',
			'supporter.errors.productQueryFailed' => 'Cenu se nepodařilo načíst. Zkontrolujte připojení a zkuste to znovu.',
			'supporter.errors.purchaseFailed' => 'Nákup se nepodařilo dokončit. Zkuste to znovu.',
			'supporter.errors.restoreFailed' => 'Obchod se nepodařilo kontaktovat kvůli obnovení nákupu. Zkuste to znovu.',
			'supporter.errors.nothingToRestore' => 'Pro tento účet v obchodě nebyl nalezen žádný nákup Balíčku motivů a ikon.',
			'settings.title' => 'Nastavení',
			'settings.supportDeveloper' => 'Podpořit Plezy',
			'settings.supportDeveloperDescription' => 'Přispějte přes Liberapay na financování vývoje',
			'settings.language' => 'Jazyk',
			'settings.theme' => 'Motiv',
			'settings.appearance' => 'Vzhled',
			'settings.videoPlayback' => 'Přehrávání videa',
			'settings.videoPlaybackDescription' => 'Nastavení chování přehrávání',
			'settings.advanced' => 'Pokročilé',
			'settings.episodePosterMode' => 'Styl plakátu epizody',
			'settings.seriesPoster' => 'Plakát seriálu',
			'settings.seasonPoster' => 'Plakát sezóny',
			'settings.episodeThumbnail' => 'Náhled',
			'settings.showHeroSectionDescription' => 'Zobrazit na domovské obrazovce karusel s doporučeným obsahem',
			'settings.secondsLabel' => 'Sekundy',
			'settings.minutesLabel' => 'Minuty',
			'settings.secondsShort' => 's',
			'settings.minutesShort' => 'min',
			'settings.durationHint' => ({required Object min, required Object max}) => 'Zadejte délku (${min}–${max})',
			'settings.systemTheme' => 'Systémový',
			'settings.lightTheme' => 'Světlý',
			'settings.darkTheme' => 'Tmavý',
			'settings.oledTheme' => 'OLED',
			'settings.emberTheme' => 'Žhavé uhlíky',
			'settings.glacierTheme' => 'Ledovec',
			'settings.forestTheme' => 'Les',
			'settings.plumTheme' => 'Švestka',
			'settings.paperTheme' => 'Papír',
			'settings.libraryDensity' => 'Hustota knihovny',
			'settings.displayScale' => 'Měřítko zobrazení',
			'settings.compact' => 'Kompaktní',
			'settings.comfortable' => 'Pohodlná',
			'settings.gridSpacing' => 'Rozestupy v mřížce',
			'settings.gridSpacingTight' => 'Úzké',
			'settings.gridSpacingNormal' => 'Normální',
			'settings.gridSpacingSpacious' => 'Široké',
			'settings.tvCornerSpotlightBackdrop' => 'Pozadí s rohovým reflektorem',
			'settings.tvCornerSpotlightBackdropDescription' => 'Zobrazit grafiku reflektoru v pravém horním rohu místo vyplnění celé obrazovky',
			'settings.viewMode' => 'Režim zobrazení',
			'settings.gridView' => 'Mřížka',
			'settings.listView' => 'Seznam',
			'settings.showHeroSection' => 'Zobrazit úvodní banner',
			'settings.continueWatchingAction' => 'Akce pro Pokračovat ve sledování',
			'settings.continueWatchingPlay' => 'Přehrát',
			'settings.continueWatchingDetails' => 'Otevřít podrobnosti',
			'settings.episodeAction' => 'Akce epizody',
			'settings.episodePlay' => 'Přehrát',
			'settings.episodeDetails' => 'Otevřít podrobnosti',
			'settings.useGlobalHubs' => 'Použít rozvržení domovské obrazovky',
			'settings.useGlobalHubsDescription' => 'Zobrazí sjednocené sekce na domovské obrazovce. Jinak se použijí doporučení knihovny.',
			'settings.showServerNameOnHubs' => 'Zobrazit název serveru v sekcích',
			'settings.showServerNameOnHubsDescription' => 'Vždy zobrazovat názvy serverů v nadpisech sekcí.',
			'settings.groupLibrariesByServer' => 'Seskupit knihovny podle serveru',
			'settings.groupLibrariesByServerDescription' => 'Seskupí knihovny v postranním panelu pod jednotlivé mediální servery.',
			'settings.alwaysKeepSidebarOpen' => 'Mít postranní panel vždy otevřený',
			'settings.alwaysKeepSidebarOpenDescription' => 'Postranní panel zůstane rozbalený a oblast obsahu se mu přizpůsobí',
			'settings.showUnwatchedCount' => 'Zobrazit počet nezhlédnutých',
			'settings.showUnwatchedCountDescription' => 'Zobrazí počet nezhlédnutých epizod u seriálů a sezón',
			'settings.showWatchedIndicators' => 'Zobrazit indikátory zhlédnutí',
			'settings.showWatchedIndicatorsDescription' => 'Zobrazí zaškrtnutí u zhlédnutých filmů, seriálů a epizod',
			'settings.showEpisodeNumberOnCards' => 'Zobrazit číslo epizody na kartách',
			'settings.showEpisodeNumberOnCardsDescription' => 'Zobrazí na kartách epizod číslo sezóny a epizody',
			'settings.showSeasonPostersOnTabs' => 'Zobrazit plakáty sezón na záložkách',
			'settings.showSeasonPostersOnTabsDescription' => 'Zobrazí plakát každé sezóny nad její záložkou',
			'settings.tvFullCardLayout' => 'Plné karty pro TV',
			'settings.tvFullCardLayoutDescription' => 'Použije karty pro TV pouze s obrázkem a překrytými jmény herců',
			'settings.focusGlow' => 'Záře zvýraznění',
			'settings.focusGlowDescription' => 'Kolem zvýrazněné karty vykreslí jemnou záři',
			'settings.visualEffects' => 'Vizuální efekty',
			'settings.visualEffectsAuto' => 'Automaticky',
			'settings.visualEffectsAutoDescription' => 'Na zařízeních s nízkým výkonem automaticky omezí efekty',
			'settings.visualEffectsFull' => 'Plné',
			'settings.visualEffectsReduced' => 'Omezené',
			'settings.visualEffectsReducedDescription' => 'Méně animací a grafika v nižším rozlišení',
			'settings.hideSpoilers' => 'Skrýt spoilery u nezhlédnutých epizod',
			'settings.hideSpoilersDescription' => 'Rozmaže náhledy a popisy nezhlédnutých epizod',
			'settings.playerBackend' => 'Přehrávací jádro',
			'settings.exoPlayer' => 'ExoPlayer',
			'settings.mpv' => 'mpv',
			'settings.hardwareDecoding' => 'Hardwarové dekódování',
			'settings.hardwareDecodingDescription' => 'Použít hardwarovou akceleraci, je-li dostupná',
			'settings.playbackBuffer' => 'Vyrovnávací paměť přehrávání',
			'settings.playbackBufferAuto' => 'Automaticky (doporučeno)',
			'settings.playbackBufferLarge' => 'Velká',
			'settings.playbackBufferExtraLarge' => 'Extra velká',
			'settings.playbackBufferDescription' => 'Větší rezerva proti nestabilnímu připojení. Omezuje ji také velikost vyrovnávací paměti.',
			'settings.defaultQualityTitle' => 'Výchozí kvalita',
			'settings.cellularQualityTitle' => 'Výchozí kvalita při mobilních datech',
			'settings.cellularQualitySameAsDefault' => 'Stejná jako výchozí kvalita',
			'settings.directPlayCoveredQuality' => 'Menší videa přehrávat v původní kvalitě',
			'settings.directPlayCoveredQualityDescription' => 'Videa, která se vejdou do limitu kvality, přehrát přímo místo překódování',
			'settings.videoCodecs' => 'Video kodeky',
			'settings.videoCodecsDescription' => 'Nezaškrtnuté kodeky server překóduje',
			'settings.videoCodecsAlwaysAccepted' => 'Vždy přijímáno',
			'settings.musicQualityTitle' => 'Kvalita hudby',
			'settings.subtitleStyling' => 'Styl titulků',
			'settings.subtitleStylingDescription' => 'Přizpůsobení vzhledu titulků',
			'settings.smallSkipDuration' => 'Délka malého přeskoku',
			'settings.largeSkipDuration' => 'Délka velkého přeskoku',
			'settings.rewindOnResume' => 'Přetočit zpět při obnovení přehrávání',
			'settings.secondsUnit' => ({required Object seconds}) => '${seconds} s',
			'settings.defaultSleepTimer' => 'Výchozí časovač vypnutí',
			'settings.minutesUnit' => ({required Object minutes}) => '${minutes} min',
			'settings.rememberTrackSelections' => 'Pamatovat si výběr stop pro každý seriál/film',
			'settings.rememberTrackSelectionsDescription' => 'Pamatuje si výběr zvuku a titulků pro každý titul',
			'settings.rememberTrackSelectionsBackendRule' => 'Plex ukládá každou volbu na serveru pro každý soubor; Jellyfin navíc zapne v účtu volbu Pamatovat si výběr; Emby není podporován',
			'settings.followServerTrackSelections' => 'Použít výběr stop podle epizod ze serveru',
			'settings.followServerTrackSelectionsDescription' => 'Při změně epizody použije zvuk a titulky vybrané na serveru místo přenesení aktuální volby',
			'settings.resumeMusicOnLaunch' => 'Pamatovat si hudební relaci',
			'settings.resumeMusicOnLaunchDescription' => 'Po spuštění aplikace znovu otevře poslední skladbu pozastavenou tam, kde skončila',
			'settings.showChapterMarkersOnTimeline' => 'Zobrazit značky kapitol na posuvníku',
			'settings.showChapterMarkersOnTimelineDescription' => 'Rozdělí posuvník na hranicích kapitol',
			'settings.specialsOrdering' => 'Speciály v pořadí epizod',
			'settings.specialsOrderingDescription' => 'Kde se v pořadí sledování seriálu přehrají speciály',
			'settings.specialsOrderingServer' => 'Podle pořadí na serveru',
			'settings.specialsOrderingAirDate' => 'Prokládat podle data vysílání',
			'settings.specialsOrderingLast' => 'Za běžnými sezónami',
			'settings.clickVideoTogglesPlayback' => 'Kliknutí na video přepíná přehrávání/pauzu',
			'settings.clickVideoTogglesPlaybackDescription' => 'Kliknutím na video přehrajete/pozastavíte místo zobrazení ovládacích prvků.',
			'settings.videoPlayerControls' => 'Ovládání přehrávače videa',
			'settings.keyboardShortcuts' => 'Klávesové zkratky',
			'settings.keyboardShortcutsDescription' => 'Přizpůsobení klávesových zkratek',
			'settings.videoPlayerNavigation' => 'Navigace v přehrávači videa',
			'settings.videoPlayerNavigationDescription' => 'Ovládací prvky přehrávače videa ovládejte šipkami',
			'settings.watchTogetherRelay' => 'Relay pro Společné sledování',
			'settings.watchTogetherRelayDescription' => 'Veřejné relay Open Watch Party, pokud nenastavíte vlastní',
			'settings.watchTogetherRelayHint' => 'https://muj-relay.example.com',
			'settings.watchTogetherRelayInvalid' => 'Zadejte platnou základní URL relay s protokolem HTTP nebo HTTPS.',
			'settings.crashReporting' => 'Hlášení pádů',
			'settings.crashReportingDescription' => 'Odesílat zprávy o pádech, které pomáhají zlepšovat aplikaci',
			'settings.debugLogging' => 'Ladicí protokolování',
			'settings.debugLoggingDescription' => 'Zapne podrobné protokolování pro řešení potíží',
			'settings.viewLogs' => 'Zobrazit protokoly',
			'settings.viewLogsDescription' => 'Zobrazí protokoly aplikace',
			'settings.clearImageCache' => 'Vymazat mezipaměť obrázků',
			'settings.clearImageCacheDescription' => 'Vymaže uloženou grafiku a náhledy. Než se obrázky znovu stáhnou, mohou se načítat pomaleji.',
			'settings.clearImageCacheSuccess' => 'Mezipaměť obrázků byla vymazána',
			'settings.resetSettings' => 'Obnovit nastavení',
			'settings.resetSettingsDescription' => 'Obnoví výchozí nastavení. Tuto akci nelze vrátit zpět.',
			'settings.resetSettingsSuccess' => 'Nastavení bylo obnoveno',
			'settings.backup' => 'Záloha',
			'settings.exportSettings' => 'Exportovat nastavení',
			'settings.exportSettingsDescription' => 'Uloží vaše předvolby do souboru',
			'settings.exportSettingsSuccess' => 'Nastavení bylo exportováno',
			'settings.importSettings' => 'Importovat nastavení',
			'settings.importSettingsDescription' => 'Obnoví předvolby ze souboru',
			'settings.importSettingsConfirm' => 'Tím nahradíte své aktuální nastavení. Pokračovat?',
			'settings.importSettingsSuccess' => 'Nastavení bylo importováno',
			'settings.importSettingsInvalidFile' => 'Tento soubor není platný export nastavení Plezy',
			'settings.importSettingsNoUser' => 'Před importem nastavení se přihlaste',
			'settings.shortcutsReset' => 'Zkratky byly obnoveny na výchozí',
			'settings.resetShortcutsConfirm' => 'Tím nahradíte své vlastní zkratky výchozími. Pokračovat?',
			'settings.about' => 'O aplikaci',
			'settings.aboutDescription' => 'Informace o aplikaci a licence',
			'settings.updates' => 'Aktualizace',
			'settings.updateAvailable' => 'Je dostupná aktualizace',
			'settings.checkForUpdates' => 'Zkontrolovat aktualizace',
			'settings.autoCheckUpdatesOnStartup' => 'Automaticky kontrolovat aktualizace při spuštění',
			'settings.autoCheckUpdatesOnStartupDescription' => 'Upozorní, když je při spuštění dostupná aktualizace',
			'settings.validationErrorEnterNumber' => 'Zadejte prosím platné číslo',
			'settings.validationErrorDuration' => ({required Object min, required Object max, required Object unit}) => 'Hodnota musí být mezi ${min} a ${max} (${unit})',
			'settings.shortcutAlreadyAssigned' => ({required Object action}) => 'Zkratka je již přiřazena k akci ${action}',
			'settings.shortcutUpdated' => ({required Object action}) => 'Zkratka pro akci ${action} byla aktualizována',
			'settings.saveFailed' => 'Změny se nepodařilo uložit. Zkuste to znovu.',
			'settings.autoPlayAndSkip' => 'Automatické přehrávání a přeskakování',
			'settings.autoPlayNextEpisode' => 'Automaticky přehrát další epizodu',
			'settings.autoPlayNextEpisodeDescription' => 'Po skončení epizody automaticky spustí další',
			'settings.shuffleStartsFromBeginning' => 'Náhodné pořadí začíná od začátku',
			'settings.shuffleStartsFromBeginningDescription' => 'Při náhodném pořadí spustí každou epizodu od začátku místo pokračování',
			'settings.playNextCountdown' => 'Odpočet do další epizody',
			'settings.playNextCountdownImmediate' => 'Přehrát okamžitě',
			'settings.skipIntroMode' => 'Přeskočit úvod',
			'settings.skipIntroModeOffDescription' => 'Úvody se přehrají normálně bez tlačítka pro přeskočení',
			'settings.skipIntroModeButtonDescription' => 'Při začátku úvodu zobrazí tlačítko pro přeskočení',
			'settings.skipIntroModeAutoDescription' => 'Úvody automaticky přeskočí po prodlevě uvedené níže',
			'settings.skipCreditsMode' => 'Přeskočit titulky',
			'settings.skipCreditsModeOffDescription' => 'Závěrečné titulky se přehrají normálně bez tlačítka pro přeskočení',
			'settings.skipCreditsModeButtonDescription' => 'Při začátku závěrečných titulků zobrazí tlačítko pro přeskočení',
			'settings.skipCreditsModeAutoDescription' => 'Závěrečné titulky automaticky přeskočí a přehraje se další epizoda',
			'settings.skipMarkerModeOff' => 'Vypnuto',
			'settings.skipMarkerModeButton' => 'Zobrazit tlačítko',
			'settings.skipMarkerModeAuto' => 'Automaticky',
			'settings.forceSkipMarkerFallback' => 'Vynutit záložní značky',
			'settings.forceSkipMarkerFallbackDescription' => 'Použije vzory názvů kapitol i tehdy, když Plex značky má',
			'settings.autoSkipDelay' => 'Prodleva automatického přeskoku',
			'settings.autoSkipDelayDescription' => ({required Object seconds}) => 'Před automatickým přeskočením počkat ${seconds} s',
			'settings.introPattern' => 'Vzor značky úvodu',
			'settings.introPatternDescription' => 'Regulární výraz pro rozpoznání značek úvodu v názvech kapitol',
			'settings.creditsPattern' => 'Vzor značky závěrečných titulků',
			'settings.creditsPatternDescription' => 'Regulární výraz pro rozpoznání značek závěrečných titulků v názvech kapitol',
			'settings.invalidRegex' => 'Neplatný regulární výraz',
			'settings.regex' => 'Regulární výraz',
			'settings.downloads' => 'Stažené',
			'settings.downloadLocationDescription' => 'Vyberte, kam se bude ukládat stažený obsah',
			'settings.downloadLocationDefault' => 'Výchozí (úložiště aplikace)',
			'settings.downloadLocationCustom' => 'Vlastní umístění',
			'settings.selectFolder' => 'Vybrat složku',
			'settings.resetToDefault' => 'Obnovit výchozí',
			'settings.currentPath' => ({required Object path}) => 'Aktuální: ${path}',
			'settings.downloadLocationChanged' => 'Umístění stahování bylo změněno',
			'settings.downloadLocationReset' => 'Umístění stahování bylo obnoveno na výchozí',
			'settings.downloadLocationInvalid' => 'Do vybrané složky nelze zapisovat',
			'settings.downloadLocationPickerUnavailable' => 'Výběr složky není na tomto zařízení dostupný',
			'settings.downloadOnWifiOnly' => 'Stahovat pouze přes Wi-Fi',
			'settings.downloadOnWifiOnlyDescription' => 'Zakáže stahování přes mobilní data',
			'settings.autoRemoveWatchedDownloads' => 'Automaticky odebírat zhlédnutá stažení',
			'settings.autoRemoveWatchedDownloadsDescription' => 'Automaticky smaže zhlédnutá stažení',
			'settings.cellularDownloadBlocked' => 'Stahování přes mobilní data je zablokované. Použijte Wi-Fi nebo změňte nastavení.',
			'settings.maxVolume' => 'Maximální hlasitost',
			'settings.maxVolumeDescription' => 'Umožní zesílení hlasitosti nad 100 % u tichých médií',
			'settings.maxVolumePercent' => ({required Object percent}) => '${percent} %',
			'settings.discordRichPresence' => 'Discord Rich Presence',
			'settings.discordRichPresenceDescription' => 'Zobrazí na Discordu, co sledujete',
			'settings.services' => 'Služby',
			'settings.servicesDescription' => 'Připojení Trakt, MyAnimeList, Seerr a dalších',
			'settings.manageLibrariesDescription' => 'Změna pořadí a skrytí knihoven',
			'settings.companionRemoteServer' => 'Vzdálený ovladač',
			'settings.companionRemoteServerDescription' => 'Povolí mobilním zařízením ve vaší síti ovládat tuto aplikaci',
			'settings.companionRemoteServerStartFailed' => 'Server vzdáleného ovladače se nepodařilo spustit',
			'settings.companionRemoteServerStopFailed' => 'Server vzdáleného ovladače se nepodařilo zastavit',
			'settings.autoPip' => 'Automatický obraz v obraze',
			'settings.autoPipDescription' => 'Při opuštění aplikace během přehrávání automaticky přejde do režimu obraz v obraze',
			'settings.matchContentFrameRate' => 'Přizpůsobit snímkovou frekvenci obsahu',
			'settings.matchContentFrameRateDescription' => 'Přizpůsobí obnovovací frekvenci displeje videu',
			'settings.matchContentResolution' => 'Přizpůsobit rozlišení obsahu',
			'settings.matchContentResolutionDescription' => 'Přepne displej na nativní rozlišení videa, aby zvětšení obrazu zajistil váš televizor. Nabídky a titulky se během přehrávání zvětšují také',
			'settings.matchRefreshRate' => 'Přizpůsobit obnovovací frekvenci',
			'settings.matchRefreshRateDescription' => 'Přizpůsobí obnovovací frekvenci displeje na celé obrazovce',
			'settings.matchDynamicRange' => 'Přizpůsobit dynamický rozsah',
			'settings.matchDynamicRangeDescription' => 'U obsahu HDR zapne HDR a poté se vrátí na SDR',
			'settings.displaySwitchDelay' => 'Prodleva přepnutí displeje',
			'settings.tunneledPlayback' => 'Tunelované přehrávání',
			'settings.tunneledPlaybackDescription' => 'Použije tunelování videa. Vypněte, pokud se při přehrávání HDR zobrazuje černé video nebo obraz sekává.',
			'settings.audioPassthrough' => 'Průchozí zvuk',
			'settings.audioPassthroughDescription' => 'Odesílá zvuk Dolby/DTS do přijímače nebo televizoru bez překódování a zachová prostorový zvuk. Pokud neslyšíte zvuk, vypněte.',
			'settings.audioPassthroughDescriptionApple' => 'Použije nativní dekodér Dolby od Applu pro Dolby Digital Plus včetně Atmos. DTS a TrueHD se stále přehrávají jako vícekanálové PCM. Pokud neslyšíte zvuk, vypněte.',
			'settings.audioPassthroughDescriptionAppleSpatial' => 'Použije nativní dekodér Dolby od Applu pro Dolby Digital Plus včetně Atmos. V iOS, iPadOS a tvOS 26 nebo novějších se TrueHD Atmos a DTS:X přehrávají jako prostorový zvuk. Ostatní stopy DTS a TrueHD se přehrávají jako vícekanálové PCM. Pokud neslyšíte zvuk, vypněte.',
			'settings.audioPassthroughOverriddenByNormalization' => 'Vypnuto, dokud je zapnuté vyrovnání hlasitosti',
			'settings.audioChannelLimit' => 'Zvukové kanály',
			'settings.audioChannelLimitDescription' => 'Smíchá dekódovaný zvuk pro reproduktory, sluchátka nebo HDMI sestavy, které nepřehrají všechny kanály',
			'settings.audioChannelLimitOriginal' => 'Původní',
			'settings.audioChannelLimitOriginalDescription' => 'Přehraje všechny kanály ve stopě',
			'settings.audioChannelLimitSurround51' => 'Až 5.1',
			'settings.audioChannelLimitSurround51Description' => 'Smíchá 7.1 na 5.1 pro televizory a přijímače, které přijímají pouze 5.1 PCM. Průchozí zvuk tím není dotčen.',
			'settings.audioChannelLimitStereo' => 'Stereo',
			'settings.audioChannelLimitStereoDescription' => 'Smíchá na dva kanály pro stereo reproduktory nebo sluchátka. Vypne průchozí zvuk.',
			'settings.downmixCenterBoost' => 'Zesílení středového kanálu',
			'settings.downmixCenterBoostValue' => ({required Object db}) => '${db} dB',
			'settings.downmixCenterBoostLabel' => 'Zesílení (dB)',
			'settings.downmixCenterBoostShort' => 'dB',
			'settings.audioDownmixNormalize' => 'Normalizovat hlasitost při downmixu',
			'settings.audioDownmixNormalizeDescription' => 'Sníží úroveň mixu, aby nedošlo k přebuzení. Vypněte pro zachování původní hlasitosti (hlasité scény se mohou zkreslit).',
			'settings.dvConversionMode' => 'Převod Dolby Vision',
			'settings.dvConversionModeDescription' => 'Vyberte, jak se zpracují soubory Dolby Vision Profile 7.',
			'settings.dvConversionAuto' => 'Automaticky',
			'settings.dvConversionNative' => 'Nativní / vypnuto',
			'settings.dvConversionDv81' => 'P7 → P8.1',
			'settings.dvConversionHevcStrip' => 'P7 → HEVC',
			'settings.dvConversionAutoDescription' => 'Použije detekci možností zařízení a běžné záložní chování',
			'settings.dvConversionNativeDescription' => 'Vynutí nativní DV7 a potlačí opakování s převodem DV',
			'settings.dvConversionDv81Description' => 'Vynutí průběžný převod RPU na Dolby Vision profil 8.1',
			'settings.dvConversionHevcStripDescription' => 'Odstraní vrstvy Dolby Vision RPU/EL a zobrazí čisté HEVC',
			'settings.disableDolbyVision' => 'Vypnout Dolby Vision',
			'settings.disableDolbyVisionDescription' => 'Pokud soubor obsahuje vrstvu HDR10 nebo HLG, přehraje ji místo Dolby Vision',
			'settings.hdrSdrConversion' => 'Převod HDR na SDR',
			'settings.hdrSdrConversionDescription' => 'Vyberte, co převádí video HDR, když displej HDR nezobrazí.',
			'settings.hdrSdrConversionAuto' => 'Automaticky',
			'settings.hdrSdrConversionAutoDescription' => 'Zařízení na Androidu 9 a novějším, přehrávač na starších verzích',
			'settings.hdrSdrConversionDevice' => 'Zařízení',
			'settings.hdrSdrConversionDeviceDescription' => 'Převádí videohardware vašeho zařízení. Nejrychlejší, ale barvy závisejí na zařízení',
			'settings.hdrSdrConversionPlayer' => 'Přehrávač',
			'settings.hdrSdrConversionPlayerDescription' => 'Převádí přehrávač. Konzistentní barvy, ale 4K se může sekat na slabších TV boxech',
			'settings.deinterlace' => 'Odstranění prokládání',
			'settings.deinterlaceDescription' => 'Odstraní artefakty „hřebenů“ z prokládaného videa (pouze přehrávač mpv)',
			'settings.deinterlaceOff' => 'Vypnuto',
			'settings.deinterlaceOffDescription' => 'Zobrazí prokládané video tak, jak je dekódováno',
			'settings.deinterlaceVideo' => 'Video',
			'settings.deinterlaceVideoDescription' => 'Změní každé půlsnímek na celý snímek. Pro video natočené pro televizi, například sport, zprávy a koncerty',
			'settings.deinterlaceFilm' => 'Film',
			'settings.deinterlaceFilmDescription' => 'Obnoví původní snímky filmu a animace převedených telecine na 29,97 sn./s, což je běžné u DVD ve formátu NTSC. Video natočené pro televizi se sekává. Živá TV používá Video',
			'settings.requireProfileSelectionOnOpen' => 'Při otevření aplikace se ptát na profil',
			'settings.requireProfileSelectionOnOpenDescription' => 'Zobrazí výběr profilu při každém otevření aplikace',
			'settings.forceTvMode' => 'Vynutit režim TV',
			'settings.forceTvModeDescription' => 'Vynutí rozvržení pro TV. Pro zařízení, která se nerozpoznají automaticky. Vyžaduje restart.',
			'settings.startInFullscreen' => 'Spouštět na celou obrazovku',
			'settings.startInFullscreenDescription' => 'Otevře Plezy po spuštění na celou obrazovku',
			'settings.exitFullscreenOnPlayerClose' => 'Po zavření přehrávače ukončit celou obrazovku',
			'settings.exitFullscreenOnPlayerCloseDescription' => 'Po zavření přehrávače videa automaticky ukončí režim celé obrazovky',
			'settings.autoHidePerformanceOverlay' => 'Automaticky skrývat překryv s výkonem',
			'settings.autoHidePerformanceOverlayDescription' => 'Překryv s výkonem zmizí spolu s ovládacími prvky přehrávání',
			'settings.showNavBarLabels' => 'Zobrazit popisky navigační lišty',
			'settings.showNavBarLabelsDescription' => 'Zobrazí textové popisky pod ikonami navigační lišty',
			'settings.startupSection' => 'Úvodní sekce',
			'settings.showExploreTab' => 'Zobrazit kartu Prozkoumat',
			'settings.showExploreTabDescription' => 'Zobrazí kartu Prozkoumat s obsahem z Plex Discover a připojených trackerů',
			'settings.liveTvDefaultFavorites' => 'Ve výchozím stavu oblíbené kanály',
			'settings.liveTvDefaultFavoritesDescription' => 'Po otevření Živé TV zobrazí pouze oblíbené kanály',
			'settings.general' => 'Obecné',
			'settings.generalDescription' => 'Jazyk, spuštění a chování okna',
			'settings.languageAndRegion' => 'Jazyk a region',
			'settings.startup' => 'Spuštění',
			'settings.display' => 'Zobrazení',
			'settings.libraryAndCards' => 'Knihovna a karty',
			'settings.homeScreen' => 'Domovská obrazovka',
			'settings.navigation' => 'Navigace',
			'settings.window' => 'Okno',
			'settings.liveTv' => 'Živá TV',
			'settings.player' => 'Přehrávač',
			'settings.videoAndDisplay' => 'Video a displej',
			'settings.audio' => 'Zvuk',
			'settings.quality' => 'Kvalita',
			'settings.subtitles' => 'Titulky',
			'settings.seekAndTiming' => 'Přetáčení a časování',
			'settings.behavior' => 'Chování',
			'settings.gestures' => 'Gesta',
			'settings.gestureBrightnessSwipe' => 'Jas přejetím',
			'settings.gestureBrightnessSwipeDescription' => 'Přejetím nahoru nebo dolů po levém okraji upravíte jas',
			'settings.gestureVolumeSwipe' => 'Hlasitost přejetím',
			'settings.gestureVolumeSwipeDescription' => 'Přejetím nahoru nebo dolů po pravém okraji upravíte hlasitost',
			'settings.gesturePinchToZoom' => 'Přiblížení štípnutím',
			'settings.gesturePinchToZoomDescription' => 'Štípnutím na videu je přiblížíte nebo oddálíte',
			'settings.rememberBrightnessLevel' => 'Pamatovat si úroveň jasu',
			'settings.rememberBrightnessLevelDescription' => 'Spustí přehrávání s jasem nastaveným posledním přejetím',
			'settings.controls' => 'Ovládání',
			'settings.rememberPlayerChanges' => 'Pamatovat si změny v přehrávači',
			'settings.rememberPlayerChangesDescription' => 'Kde se změna provedená během přehrávání uloží a odkud se znovu použije',
			'settings.scopePlaybackSpeed' => 'Rychlost přehrávání',
			'settings.scopeShaderPreset' => 'Předvolba shaderů',
			'settings.scopeAspectRatio' => 'Poměr stran',
			'settings.scopeZoom' => 'Přiblížení',
			'settings.scopeSyncOffsets' => 'Synchronizace zvuku a titulků',
			'settings.playerScopeOff' => 'Neukládat',
			'settings.playerScopeGlobal' => 'Všude',
			'settings.playerScopeLibrary' => 'Pro každou knihovnu',
			'settings.playerScopeTitle' => 'Pro každý seriál nebo film',
			'settings.exportDialogTitle' => 'Exportovat nastavení Plezy',
			'themeEditor.builtIn' => 'Vestavěné',
			'themeEditor.presets' => 'Předvolby',
			'themeEditor.custom' => 'Vlastní',
			'themeEditor.customEmpty' => 'Zatím nevytvořeno',
			'themeEditor.editCustom' => 'Upravit vlastní motiv',
			'themeEditor.editCustomDescription' => 'Vyberte si každou barvu sami',
			'themeEditor.locked' => 'Odemkněte s Balíčkem motivů a ikon',
			'themeEditor.savedLocked' => 'Uloženo — odemkne se s Balíčkem motivů a ikon',
			'themeEditor.title' => 'Vlastní motiv',
			'themeEditor.startFrom' => 'Vycházet z',
			'themeEditor.startFromDescription' => 'Zkopíruje všechny barvy z jiného motivu',
			'themeEditor.colors' => 'Barvy',
			'themeEditor.preview' => 'Náhled',
			'themeEditor.slots.bg' => 'Pozadí',
			'themeEditor.slots.surface' => 'Povrch',
			'themeEditor.slots.outline' => 'Obrys',
			'themeEditor.slots.text' => 'Text',
			'themeEditor.slots.textMuted' => 'Sekundární text',
			_ => null,
		} ?? switch (path) {
			'themeEditor.slots.accent' => 'Zvýraznění',
			'themeEditor.opacity' => 'Průhlednost',
			'themeEditor.hexHint' => '#RRGGBB nebo #AARRGGBB',
			'themeEditor.fromOtherThemes' => 'Z jiných motivů',
			'themeEditor.swatchLabel' => ({required Object theme, required Object color}) => '${theme} ${color}',
			'themeEditor.contrast.textOnBg' => 'Text na pozadí',
			'themeEditor.contrast.textOnSurface' => 'Text na povrchu',
			'themeEditor.contrast.textMutedOnBg' => 'Sekundární text na pozadí',
			'themeEditor.contrast.textMutedOnSurface' => 'Sekundární text na povrchu',
			'themeEditor.contrast.accentOnBg' => 'Zvýraznění na pozadí',
			'themeEditor.contrast.accentOnSurface' => 'Zvýraznění na povrchu',
			'themeEditor.contrast.labelOnAccent' => 'Popisek tlačítka na zvýraznění',
			'themeEditor.lowContrast' => ({required Object pair, required Object ratio, required Object minimum}) => '${pair}: ${ratio}:1, pod doporučenou hodnotou ${minimum}:1',
			'themeEditor.discardTitle' => 'Zahodit změny?',
			'themeEditor.discardMessage' => 'Neuložené změny barev budou ztraceny.',
			'themeEditor.discard' => 'Zahodit',
			'themeEditor.previewCardTitle' => ({required Object number}) => 'Epizoda ${number}',
			'themeEditor.previewCardSubtitle' => ({required Object minutes}) => 'Zbývá ${minutes} min',
			'themeEditor.previewSwitch' => 'Automatické přehrávání',
			'themeEditor.previewMutedText' => 'Takto vypadá sekundární text',
			'search.hint' => 'Hledejte filmy, seriály, hudbu...',
			'search.tryDifferentTerm' => 'Zkuste jiný hledaný výraz',
			'search.searchYourMedia' => 'Prohledejte svá média',
			'search.enterTitleActorOrKeyword' => 'Zadejte název, herce nebo klíčové slovo',
			'search.people' => 'Lidé',
			'hotkeys.setShortcutFor' => ({required Object actionName}) => 'Nastavit zkratku pro akci ${actionName}',
			'hotkeys.clearShortcut' => 'Vymazat zkratku',
			'hotkeys.noShortcutSet' => 'Zkratka není nastavena',
			'hotkeys.currentShortcut' => 'Aktuální zkratka:',
			'hotkeys.pressToRecord' => 'Výběrem zahájíte záznam zkratky',
			'hotkeys.recordingShortcut' => 'Stiskněte nyní zkratku',
			'hotkeys.actions.playPause' => 'Přehrát/Pozastavit',
			'hotkeys.actions.volumeUp' => 'Zvýšit hlasitost',
			'hotkeys.actions.volumeDown' => 'Snížit hlasitost',
			'hotkeys.actions.seekForward' => ({required Object seconds}) => 'Přetočit vpřed (${seconds} s)',
			'hotkeys.actions.seekBackward' => ({required Object seconds}) => 'Přetočit zpět (${seconds} s)',
			'hotkeys.actions.fullscreenToggle' => 'Přepnout celou obrazovku',
			'hotkeys.actions.muteToggle' => 'Přepnout ztlumení',
			'hotkeys.actions.subtitleToggle' => 'Přepnout titulky',
			'hotkeys.actions.audioTrackNext' => 'Další zvuková stopa',
			'hotkeys.actions.subtitleTrackNext' => 'Další stopa titulků',
			'hotkeys.actions.chapterNext' => 'Další kapitola',
			'hotkeys.actions.chapterPrevious' => 'Předchozí kapitola',
			'hotkeys.actions.episodeNext' => 'Další epizoda',
			'hotkeys.actions.episodePrevious' => 'Předchozí epizoda',
			'hotkeys.actions.speedIncrease' => 'Zvýšit rychlost',
			'hotkeys.actions.speedDecrease' => 'Snížit rychlost',
			'hotkeys.actions.speedReset' => 'Obnovit rychlost',
			'hotkeys.actions.zoomIn' => 'Přiblížit',
			'hotkeys.actions.zoomOut' => 'Oddálit',
			'hotkeys.actions.zoomReset' => 'Obnovit přiblížení',
			'hotkeys.actions.subSeekNext' => 'Přeskočit na další titulek',
			'hotkeys.actions.subSeekPrev' => 'Přeskočit na předchozí titulek',
			'hotkeys.actions.shaderToggle' => 'Přepnout shadery',
			'hotkeys.actions.skipMarker' => 'Přeskočit úvod/závěrečné titulky',
			'hotkeys.actions.screenshot' => 'Pořídit snímek obrazovky',
			'fileInfo.title' => 'Informace o souboru',
			'fileInfo.overview' => 'Přehled',
			'fileInfo.video' => 'Video',
			'fileInfo.audio' => 'Zvuk',
			'fileInfo.subtitles' => 'Titulky',
			'fileInfo.images' => 'Vložené obrázky',
			'fileInfo.dataStreams' => 'Datové proudy',
			'fileInfo.lyrics' => 'Texty písní',
			'fileInfo.file' => 'Soubor',
			'fileInfo.attachments' => 'Přílohy',
			'fileInfo.delivery' => 'Doručení',
			'fileInfo.versionCounter' => ({required Object index, required Object count}) => 'Verze ${index} z ${count}',
			'fileInfo.fileCounter' => ({required Object index, required Object count}) => 'Soubor ${index} z ${count}',
			'fileInfo.noStreams' => 'Server pro tento soubor nehlásí žádné proudy.',
			'fileInfo.copyPath' => 'Kopírovat cestu',
			'fileInfo.pathCopied' => 'Cesta k souboru byla zkopírována',
			'fileInfo.codec' => 'Kodek',
			'fileInfo.codecTag' => 'Značka kodeku',
			'fileInfo.resolution' => 'Rozlišení',
			'fileInfo.codedResolution' => 'Kódované rozlišení',
			'fileInfo.bitrate' => 'Datový tok',
			'fileInfo.frameRate' => 'Snímková frekvence',
			'fileInfo.rotation' => 'Rotace',
			'fileInfo.comment' => 'Komentář',
			'fileInfo.audioDescription' => 'Zvukový popis',
			'fileInfo.headerCompression' => 'Komprese hlavičky',
			'fileInfo.sidecarFile' => 'Doprovodný soubor',
			'fileInfo.transportTimestamp' => 'Časová značka přenosu',
			'fileInfo.displayOffset' => 'Posun zobrazení',
			'fileInfo.previewFailureCode' => 'Kód selhání náhledu',
			'fileInfo.previewRetries' => 'Opakování náhledu',
			'fileInfo.aspectRatio' => 'Poměr stran',
			'fileInfo.pixelAspectRatio' => 'Poměr stran pixelu',
			'fileInfo.profile' => 'Profil',
			'fileInfo.level' => 'Úroveň',
			'fileInfo.bitDepth' => 'Bitová hloubka',
			'fileInfo.pixelFormat' => 'Formát pixelů',
			'fileInfo.colorSpace' => 'Barevný prostor',
			'fileInfo.colorRange' => 'Barevný rozsah',
			'fileInfo.colorPrimaries' => 'Barevné primárky',
			'fileInfo.colorTransfer' => 'Barevný přenos',
			'fileInfo.chromaSubsampling' => 'Podvzorkování chromatičnosti',
			'fileInfo.chromaLocation' => 'Umístění chromatičnosti',
			'fileInfo.scanType' => 'Typ řádkování',
			'fileInfo.interlaced' => 'Prokládané',
			'fileInfo.anamorphic' => 'Anamorfní',
			'fileInfo.referenceFrames' => 'Referenční snímky',
			'fileInfo.dynamicRange' => 'Dynamický rozsah',
			'fileInfo.dolbyVision' => 'Dolby Vision',
			'fileInfo.dolbyVisionLevel' => 'Úroveň Dolby Vision',
			'fileInfo.dolbyVisionVersion' => 'Verze Dolby Vision',
			'fileInfo.dolbyVisionLayers' => 'Vrstvy Dolby Vision',
			'fileInfo.baseLayerCompatibility' => 'Kompatibilita základní vrstvy',
			'fileInfo.avcBitstream' => 'Bitový proud AVC',
			'fileInfo.nalLengthSize' => 'Velikost délky NAL',
			'fileInfo.scalingMatrix' => 'Vlastní matice škálování',
			'fileInfo.streamIdentifier' => 'Identifikátor proudu',
			'fileInfo.streamIndex' => 'Index proudu',
			'fileInfo.streamId' => 'ID proudu',
			'fileInfo.language' => 'Jazyk',
			'fileInfo.languageCode' => 'Kód jazyka',
			'fileInfo.streamTitle' => 'Název stopy',
			'fileInfo.channels' => 'Kanály',
			'fileInfo.sampleRate' => 'Vzorkovací frekvence',
			'fileInfo.spatialAudio' => 'Prostorový zvuk',
			'fileInfo.textBased' => 'Textové',
			'fileInfo.subtitleFormat' => 'Formát doprovodného souboru',
			'fileInfo.provider' => 'Poskytovatel',
			'fileInfo.matchScore' => 'Skóre shody',
			'fileInfo.externalDelivery' => 'Lze poskytnout samostatně',
			'fileInfo.sidecarPath' => 'Cesta doprovodného souboru',
			'fileInfo.sourceStream' => 'Zkopírováno z',
			'fileInfo.temporary' => 'Dočasné',
			'fileInfo.timeBase' => 'Časová základna',
			'fileInfo.overallBitrate' => 'Celkový datový tok',
			'fileInfo.path' => 'Cesta',
			'fileInfo.fileName' => 'Název souboru',
			'fileInfo.size' => 'Velikost',
			'fileInfo.totalSize' => 'Celková velikost',
			'fileInfo.container' => 'Kontejner',
			'fileInfo.duration' => 'Délka',
			'fileInfo.previewThumbnails' => 'Náhledové miniatury',
			'fileInfo.previewIndex' => 'Index náhledů',
			'fileInfo.packetLength' => 'Délka paketu',
			'fileInfo.filePresent' => 'Soubor existuje',
			'fileInfo.fileReadable' => 'Čitelný pro server',
			'fileInfo.streamPath' => 'Cesta proudu',
			'fileInfo.optimizedForStreaming' => 'Optimalizováno pro streamování',
			'fileInfo.has64bitOffsets' => '64bitové offsety',
			'fileInfo.protocol' => 'Protokol',
			'fileInfo.mediaType' => 'Typ média',
			'fileInfo.sourceKind' => 'Typ zdroje',
			'fileInfo.optimizedVersion' => 'Optimalizovaná verze',
			'fileInfo.optimizationTarget' => 'Cíl optimalizace',
			'fileInfo.deletedAt' => 'Smazáno',
			'fileInfo.remoteSource' => 'Vzdálený zdroj',
			'fileInfo.infiniteStream' => 'Nekonečný proud',
			'fileInfo.directPlay' => 'Přímé přehrávání',
			'fileInfo.directStream' => 'Přímý proud',
			'fileInfo.transcoding' => 'Překódování',
			'fileInfo.etag' => 'ETag',
			'fileInfo.versionId' => 'ID verze',
			'fileInfo.fileId' => 'ID souboru',
			'fileInfo.defaultAudioTrack' => 'Výchozí zvuková stopa',
			'fileInfo.defaultSubtitleTrack' => 'Výchozí stopa titulků',
			'fileInfo.subtitlesOff' => 'Vypnuto',
			'fileInfo.flagDefault' => 'Výchozí',
			'fileInfo.flagForced' => 'Vynucené',
			'fileInfo.flagSelected' => 'Vybrané',
			'fileInfo.flagExternal' => 'Externí',
			'fileInfo.flagHearingImpaired' => 'Pro neslyšící',
			'fileInfo.flagDub' => 'Dabing',
			'fileInfo.flagOriginal' => 'Původní',
			'fileInfo.channelsMono' => 'Mono',
			'fileInfo.dolbyVisionProfile' => ({required Object profile}) => 'Profil ${profile}',
			'mediaMenu.markAsWatched' => 'Označit jako zhlédnuté',
			'mediaMenu.markAsUnwatched' => 'Označit jako nezhlédnuté',
			'mediaMenu.removeFromContinueWatching' => 'Odebrat z Pokračovat ve sledování',
			'mediaMenu.viewDetails' => 'Zobrazit podrobnosti',
			'mediaMenu.goToSeries' => 'Přejít na seriál',
			'mediaMenu.shufflePlay' => 'Přehrát náhodně',
			'mediaMenu.shuffleNotAvailableOffline' => 'Náhodné pořadí není offline dostupné',
			'mediaMenu.fileInfo' => 'Informace o souboru',
			'mediaMenu.deleteEpisodeFromServer' => 'Smazat epizodu ze serveru',
			'mediaMenu.deleteSeasonFromServer' => 'Smazat sezónu ze serveru',
			'mediaMenu.deleteShowFromServer' => 'Smazat seriál ze serveru',
			'mediaMenu.deleteMovieFromServer' => 'Smazat film ze serveru',
			'mediaMenu.deleteEpisodeTitle' => 'Smazat tuto epizodu?',
			'mediaMenu.deleteSeasonTitle' => 'Smazat tuto sezónu?',
			'mediaMenu.deleteShowTitle' => 'Smazat tento seriál?',
			'mediaMenu.deleteMovieTitle' => 'Smazat tento film?',
			'mediaMenu.deleteEpisodeConfirm' => 'Smazat epizodu',
			'mediaMenu.deleteSeasonConfirm' => 'Smazat sezónu',
			'mediaMenu.deleteShowConfirm' => 'Smazat seriál',
			'mediaMenu.deleteMovieConfirm' => 'Smazat film',
			'mediaMenu.deleteAnyway' => 'Přesto smazat',
			'mediaMenu.confirmDeleteTarget' => ({required Object title}) => 'Trvale smazat ${title} z vašeho serveru?',
			'mediaMenu.deleteMultipleWarning' => 'Zahrnuje všechny epizody a jejich soubory.',
			'mediaMenu.deleteEpisodeCountWarning' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: 'Tím se smaže ${n} epizoda a její soubor.', few: 'Tím se smažou všechny ${n} epizody a jejich soubory.', many: 'Tím se smaže všech ${n} epizod a jejich soubory.', other: 'Tím se smaže všech ${n} epizod a jejich soubory.', ), 
			'mediaMenu.deleteMultiPartWarning' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: 'Tato položka je uložena jako ${n} soubor, který bude smazán.', few: 'Tato položka je uložena ve ${n} souborech a všechny budou smazány.', many: 'Tato položka je uložena ve ${n} souborech a všechny budou smazány.', other: 'Tato položka je uložena ve ${n} souborech a všechny budou smazány.', ), 
			'mediaMenu.deleteSharedFileHeading' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: 'Další ${n} epizoda je uložena ve stejném souboru a bude také smazána:', few: 'Další ${n} epizody jsou uloženy ve stejném souboru a budou také smazány:', many: 'Dalších ${n} epizod je uloženo ve stejném souboru a bude také smazáno:', other: 'Dalších ${n} epizod je uloženo ve stejném souboru a bude také smazáno:', ), 
			'mediaMenu.deleteScopeUnverifiedProbeFailed' => 'Plezy nemohlo zkontrolovat, které soubory se tím odstraní, takže může smazat víc než výše uvedenou položku. Zrušte akci a zkuste to znovu, nebo přesto smažte.',
			'mediaMenu.deleteScopeUnverifiedNoFileInfo' => 'Server k této položce neposkytl informace o souborech, takže Plezy nemůže zkontrolovat, které soubory se tím odstraní. Může smazat víc než výše uvedenou položku.',
			'mediaMenu.mediaDeletedSuccessfully' => 'Mediální položka byla smazána',
			'mediaMenu.mediaFailedToDelete' => 'Mediální položku se nepodařilo smazat',
			'mediaMenu.mediaDeletionDisabledOnServer' => 'Mazání médií je na tomto serveru vypnuto. Zapněte „Povolit mazání médií“ v nastavení Knihovny serveru.',
			'mediaMenu.rate' => 'Ohodnotit',
			'mediaMenu.playFromBeginning' => 'Přehrát od začátku',
			'mediaMenu.playVersion' => 'Přehrát verzi...',
			'rateSheet.title' => 'Ohodnotit',
			'rateSheet.server' => 'Server',
			'rateSheet.favorite' => 'Oblíbené',
			'rateSheet.favorited' => 'V oblíbených',
			'rateSheet.saved' => 'Uloženo',
			'rateSheet.notAvailable' => 'Nenalezena žádná shoda',
			'rateSheet.noConnectedServices' => 'Chcete-li hodnotit tam, připojte službu v Nastavení.',
			'accessibility.mediaCardMovie' => ({required Object title}) => '${title}, film',
			'accessibility.mediaCardShow' => ({required Object title}) => '${title}, seriál',
			'accessibility.mediaCardEpisode' => ({required Object title, required Object episodeInfo}) => '${title}, ${episodeInfo}',
			'accessibility.mediaCardSeason' => ({required Object title, required Object seasonInfo}) => '${title}, ${seasonInfo}',
			'accessibility.mediaCardWatched' => 'zhlédnuto',
			'accessibility.mediaCardPartiallyWatched' => ({required Object percent}) => 'zhlédnuto ${percent} procent',
			'accessibility.mediaCardUnwatched' => 'nezhlédnuto',
			'accessibility.tapToPlay' => 'Klepnutím přehrajete',
			'accessibility.decrease' => 'Snížit',
			'accessibility.increase' => 'Zvýšit',
			'accessibility.decreaseValue' => ({required Object label}) => 'Snížit: ${label}',
			'accessibility.increaseValue' => ({required Object label}) => 'Zvýšit: ${label}',
			'accessibility.hue' => 'Odstín',
			'accessibility.saturation' => 'Sytost',
			'accessibility.brightness' => 'Jas',
			'accessibility.hexColor' => 'Hex barva',
			'accessibility.expandText' => 'Rozbalit text',
			'accessibility.collapseText' => 'Sbalit text',
			'accessibility.alphabetNavigation' => 'Navigace podle abecedy',
			'accessibility.alphabetScrollHint' => 'Přejetím nahoru nebo dolů se posunete po písmenech',
			'accessibility.rowColumnPosition' => ({required Object row, required Object rowCount, required Object column, required Object columnCount}) => 'Řádek ${row} z ${rowCount}, sloupec ${column} z ${columnCount}',
			'accessibility.rowPosition' => ({required Object row, required Object rowCount}) => 'Řádek ${row} z ${rowCount}',
			'accessibility.autoScrollPlay' => 'Spustit automatické posouvání',
			'accessibility.autoScrollPause' => 'Pozastavit automatické posouvání',
			'accessibility.hueShort' => 'O',
			'accessibility.saturationShort' => 'S',
			'accessibility.valueShort' => 'H',
			'tooltips.shufflePlay' => 'Přehrát náhodně',
			'tooltips.playTrailer' => 'Přehrát upoutávku',
			'tooltips.markAsWatched' => 'Označit jako zhlédnuté',
			'tooltips.markAsUnwatched' => 'Označit jako nezhlédnuté',
			'audioTracks.track' => ({required Object n}) => 'Zvuková stopa ${n}',
			'videoControls.audioLabel' => 'Zvuk',
			'videoControls.subtitlesLabel' => 'Titulky',
			'videoControls.addTime' => ({required Object amount, required Object unit}) => '+${amount}${unit}',
			'videoControls.letterbox' => 'Letterbox',
			'videoControls.fillScreen' => 'Vyplnit obrazovku',
			'videoControls.stretch' => 'Roztáhnout',
			'videoControls.lockRotation' => 'Zamknout otáčení',
			'videoControls.unlockRotation' => 'Odemknout otáčení',
			'videoControls.timerActive' => 'Časovač je aktivní',
			'videoControls.playbackWillPauseIn' => ({required Object duration}) => 'Přehrávání se pozastaví za ${duration}',
			'videoControls.sleepTimerEndOfVideo' => 'Konec aktuálního videa',
			'videoControls.sleepTimerStopAtHeader' => 'Zastavit v',
			'videoControls.sleepTimerDurationHeader' => 'Časovač',
			'videoControls.playbackWillPauseAtEnd' => 'Přehrávání se pozastaví na konci tohoto videa',
			'videoControls.stillWatching' => 'Stále se díváte?',
			'videoControls.pausingIn' => ({required Object seconds}) => 'Pozastavení za ${seconds} s',
			'videoControls.continueWatching' => 'Pokračovat',
			'videoControls.autoPlayNext' => 'Automaticky přehrát další',
			'videoControls.playNext' => 'Přehrát další',
			'videoControls.playButton' => 'Přehrát',
			'videoControls.pauseButton' => 'Pozastavit',
			'videoControls.playbackPaused' => 'Pozastaveno',
			'videoControls.playbackResumed' => 'Přehrává se',
			'videoControls.loadingVideo' => 'Načítání videa',
			'videoControls.showPlaybackControls' => 'Zobrazit ovládací prvky přehrávání',
			'videoControls.hidePlaybackControls' => 'Skrýt ovládací prvky přehrávání',
			'videoControls.seekBackwardButton' => ({required Object seconds}) => 'Přetočit zpět o ${seconds} s',
			'videoControls.seekForwardButton' => ({required Object seconds}) => 'Přetočit vpřed o ${seconds} s',
			'videoControls.previousButton' => 'Předchozí epizoda',
			'videoControls.nextButton' => 'Další epizoda',
			'videoControls.previousChapterButton' => 'Předchozí kapitola',
			'videoControls.nextChapterButton' => 'Další kapitola',
			'videoControls.muteButton' => 'Ztlumit',
			'videoControls.unmuteButton' => 'Zrušit ztlumení',
			'videoControls.settingsButton' => 'Nastavení přehrávání',
			'videoControls.tracksButton' => 'Zvuk a titulky',
			'videoControls.chaptersButton' => 'Kapitoly',
			'videoControls.versionQualityButton' => 'Verze a kvalita',
			'videoControls.versionColumnHeader' => 'Verze',
			'videoControls.qualityColumnHeader' => 'Kvalita',
			'videoControls.qualityOriginal' => 'Původní',
			'videoControls.qualityPresetLabel' => ({required Object resolution, required Object bitrate}) => '${resolution}p ${bitrate} Mb/s',
			'videoControls.transcodeUnavailableFallback' => 'Překódování není dostupné — přehrává se původní kvalita',
			'videoControls.subtitleUnavailableFallback' => 'Vybrané titulky se nepodařilo načíst — pokračuje se bez titulků',
			'videoControls.pipButton' => 'Režim obraz v obraze',
			'videoControls.aspectRatioButton' => 'Poměr stran',
			'videoControls.ambientLighting' => 'Ambientní osvětlení',
			'videoControls.fullscreenButton' => 'Přejít na celou obrazovku',
			'videoControls.exitFullscreenButton' => 'Ukončit celou obrazovku',
			'videoControls.alwaysOnTopButton' => 'Vždy nahoře',
			'videoControls.rotationLockButton' => 'Zámek otáčení',
			'videoControls.lockScreen' => 'Zamknout obrazovku',
			'videoControls.screenLockButton' => 'Zámek obrazovky',
			'videoControls.tapToUnlock' => 'Klepnutím odemknete',
			'videoControls.tapAgainToUnlock' => 'Klepněte znovu pro odemknutí',
			'videoControls.timelineSlider' => 'Časová osa videa',
			'videoControls.volumeSlider' => 'Úroveň hlasitosti',
			'videoControls.endsAt' => ({required Object time}) => 'Skončí v ${time}',
			'videoControls.pipActive' => 'Přehrává se v režimu obraz v obraze',
			'videoControls.pipFailed' => 'Režim obraz v obraze se nepodařilo spustit',
			'videoControls.screenshotSaved' => 'Snímek obrazovky byl uložen',
			'videoControls.screenshotFailed' => 'Snímek obrazovky se nepodařilo pořídit',
			'videoControls.zoomPercent' => ({required Object percent}) => 'Přiblížení ${percent} %',
			'videoControls.volumePercent' => ({required Object percent}) => 'Hlasitost ${percent} %',
			'videoControls.pipErrors.androidVersion' => 'Vyžaduje Android 8.0 nebo novější',
			'videoControls.pipErrors.iosVersion' => 'Vyžaduje iOS 15.0 nebo novější',
			'videoControls.pipErrors.permissionDisabled' => 'Obraz v obraze je vypnutý. Zapněte jej v nastavení systému.',
			'videoControls.pipErrors.notSupported' => 'Zařízení nepodporuje režim obraz v obraze',
			'videoControls.pipErrors.voSwitchFailed' => 'Nepodařilo se přepnout video výstup pro obraz v obraze',
			'videoControls.pipErrors.failed' => 'Režim obraz v obraze se nepodařilo spustit',
			'videoControls.pipErrors.prepareFailed' => 'Režim obraz v obraze se nepodařilo připravit',
			'videoControls.pipErrors.unknown' => ({required Object error}) => 'Došlo k chybě: ${error}',
			'videoControls.chapters' => 'Kapitoly',
			'videoControls.noChaptersAvailable' => 'Žádné kapitoly nejsou k dispozici',
			'videoControls.queue' => 'Fronta',
			'videoControls.noQueueItems' => 'Ve frontě nejsou žádné položky',
			'videoControls.noAudioDevicesAvailable' => 'Žádná zvuková zařízení nejsou k dispozici',
			'videoControls.searchSubtitles' => 'Hledat titulky',
			'videoControls.language' => 'Jazyk',
			'videoControls.noSubtitlesFound' => 'Nebyly nalezeny žádné titulky',
			'videoControls.subtitleDownloaded' => 'Titulky byly staženy',
			'videoControls.subtitleDownloadedNotApplied' => 'Titulky byly staženy, ale nepodařilo se je vybrat',
			'videoControls.subtitleDownloadFailed' => 'Titulky se nepodařilo stáhnout',
			'videoControls.subtitleDownloadTimedOut' => 'Titulky se včas neobjevily. Stahování se možná nezdařilo',
			'videoControls.searchLanguages' => 'Hledat jazyky...',
			'videoControls.skipIntro' => 'Přeskočit úvod',
			'videoControls.skipCredits' => 'Přeskočit závěrečné titulky',
			'videoControls.nextEpisode' => 'Další epizoda',
			'videoControls.subtitleTrack' => ({required Object n}) => 'Stopa ${n}',
			'videoControls.subtitleFile' => ({required Object name}) => 'Titulky ${name}',
			'videoControls.forcedTrack' => ({required Object label}) => '${label} (vynucené)',
			'videoControls.osdSubtitlesOff' => 'Titulky: vypnuto',
			'videoControls.osdSubtitles' => ({required Object track}) => 'Titulky: ${track}',
			'videoControls.osdAudio' => ({required Object track}) => 'Zvuk: ${track}',
			'messages.markedAsWatched' => 'Označeno jako zhlédnuté',
			'messages.markedAsUnwatched' => 'Označeno jako nezhlédnuté',
			'messages.markedAsWatchedOffline' => 'Označeno jako zhlédnuté (po připojení se synchronizuje)',
			'messages.markedAsUnwatchedOffline' => 'Označeno jako nezhlédnuté (po připojení se synchronizuje)',
			'messages.autoRemovedWatchedDownload' => ({required Object title}) => 'Automaticky odebráno: ${title}',
			'messages.autoRemovedWatchedDownloads' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: 'Automaticky odebráno ${n} zhlédnuté stažení', few: 'Automaticky odebrána ${n} zhlédnutá stažení', many: 'Automaticky odebráno ${n} zhlédnutých stažení', other: 'Automaticky odebráno ${n} zhlédnutých stažení', ), 
			'messages.removedFromContinueWatching' => 'Odebráno z Pokračovat ve sledování',
			'messages.errorLoading' => ({required Object error}) => 'Chyba: ${error}',
			'messages.searchPartialResults' => 'Některé mediální servery se nepodařilo prohledat. Zobrazují se dostupné výsledky.',
			'messages.streamInterrupted' => 'Přenos byl přerušen. Stisknutím přehrávání nebo přetočením to zkuste znovu.',
			'messages.liveStreamInterrupted' => 'Živý přenos byl přerušen. Stisknutím přehrávání to zkuste znovu.',
			'messages.fileInfoNotAvailable' => 'Informace o souboru nejsou k dispozici',
			'messages.playbackAuthenticationRequired' => 'Pro přehrání této položky se znovu přihlaste k mediálnímu serveru.',
			'messages.playbackServerUnavailable' => 'Mediální server není dostupný. Zkuste to později.',
			'messages.playbackDataInvalid' => 'Server vrátil neplatné informace o přehrávání.',
			'messages.playbackCancelled' => 'Přehrávání bylo zrušeno.',
			'messages.playbackFailed' => 'Přehrávání se nepodařilo spustit.',
			'messages.playbackFailedDetail' => ({required Object error}) => 'Přehrávání se nepodařilo spustit: ${error}',
			'messages.audioOutputFailed' => 'Zvukový výstup přestal reagovat. Zkontrolujte zvukové připojení televizoru nebo přijímače; pokud nemají zvuk ani jiné aplikace, restartujte zařízení.',
			'messages.mediaUnavailable' => 'Tento obsah již není dostupný.',
			'messages.errorLoadingFileInfo' => ({required Object error}) => 'Chyba při načítání informací o souboru: ${error}',
			'messages.errorLoadingSeries' => 'Chyba při načítání seriálu',
			'messages.musicNotSupported' => 'Přehrávání hudby zatím není podporováno',
			'messages.noDescriptionAvailable' => 'Popis není k dispozici',
			'messages.noProfilesAvailable' => 'Žádné profily nejsou k dispozici',
			'messages.contactAdminForProfiles' => 'Pro přidání profilů kontaktujte správce serveru',
			'messages.unableToDetermineLibrarySection' => 'Nepodařilo se určit sekci knihovny pro tuto položku',
			'messages.logsCleared' => 'Protokoly byly vymazány',
			'messages.logsCopied' => 'Protokoly byly zkopírovány do schránky',
			'messages.noLogsAvailable' => 'Žádné protokoly nejsou k dispozici',
			'messages.libraryScanning' => ({required Object title}) => 'Prohledávání „${title}“...',
			'messages.libraryScanStarted' => ({required Object title}) => 'Prohledávání knihovny „${title}“ bylo zahájeno',
			'messages.libraryScanFailed' => ({required Object error}) => 'Knihovnu se nepodařilo prohledat: ${error}',
			'messages.metadataRefreshing' => ({required Object title}) => 'Obnovování metadat pro „${title}“...',
			'messages.metadataRefreshStarted' => ({required Object title}) => 'Obnovení metadat pro „${title}“ bylo zahájeno',
			'messages.metadataRefreshFailed' => ({required Object error}) => 'Metadata se nepodařilo obnovit: ${error}',
			'messages.logoutConfirm' => 'Opravdu se chcete odhlásit?',
			'messages.noSeasonsFound' => 'Nebyly nalezeny žádné sezóny',
			'messages.seasonsLoadFailed' => 'Sezóny se nepodařilo načíst',
			'messages.noEpisodesFound' => 'V první sezóně nebyly nalezeny žádné epizody',
			'messages.noEpisodesFoundGeneral' => 'Nebyly nalezeny žádné epizody',
			'messages.episodesLoadFailed' => 'Epizody se nepodařilo načíst',
			'messages.noResultsFound' => 'Nebyly nalezeny žádné výsledky',
			'messages.sleepTimerSet' => ({required Object label}) => 'Časovač vypnutí nastaven na ${label}',
			'messages.noItemsAvailable' => 'Žádné položky nejsou k dispozici',
			'messages.failedToCreatePlayQueueNoItems' => 'Frontu přehrávání se nepodařilo vytvořit — žádné položky',
			'messages.failedPlayback' => ({required Object action, required Object error}) => 'Akce „${action}“ se nezdařila: ${error}',
			'messages.switchingToCompatiblePlayer' => 'Přepínání na kompatibilní přehrávač...',
			'messages.serverLimitTitle' => 'Přehrávání se nezdařilo',
			'messages.serverLimitBody' => 'Chyba serveru (HTTP 500). Toto sezení pravděpodobně odmítl limit přenosové kapacity nebo překódování. Požádejte vlastníka o jeho úpravu.',
			'messages.serverLimitTranscode' => 'Zkusit překódování',
			'messages.mediaUnreadableTitle' => 'Soubor není dostupný',
			'messages.mediaUnreadableBody' => 'Server tuto položku našel, ale nepodařilo se mu přečíst její soubor (HTTP 404). Soubor byl pravděpodobně přesunut, smazán nebo je jeho úložiště offline. Požádejte vlastníka serveru, aby soubor zkontroloval a znovu prohledal knihovnu.',
			'messages.serverBusyTitle' => 'Přenos není dostupný',
			'messages.serverBusyBody' => 'Server opakovaně odmítal tento soubor streamovat (HTTP 503). Možná se restartuje, je vytížený nebo je úložiště souboru offline. Zkuste to za chvíli znovu — pokud potíže přetrvávají, požádejte vlastníka serveru, aby zkontroloval server a úložiště souboru.',
			'messages.playbackNotAllowedTitle' => 'Přehrávání není povoleno',
			'messages.playbackNotAllowedBody' => 'Server odmítl tuto položku streamovat (HTTP 403). Váš účet možná nemá oprávnění ji přehrát, nebo server povoluje přehrávání pouze v místní síti.',
			'messages.logsUploaded' => 'Protokoly byly nahrány',
			'messages.logsUploadFailed' => 'Protokoly se nepodařilo nahrát',
			'messages.logId' => 'ID protokolu',
			'messages.burnedSubtitlesUseMenu' => 'Titulky jsou vpáleny do tohoto proudu. Změňte je v nabídce titulků.',
			'messages.noVideoUrl' => 'Adresa URL videa není k dispozici',
			'messages.playbackNoMediaSources' => 'Server nevrátil žádné přehratelné zdroje médií',
			'messages.playbackDataNotPrepared' => 'Přehrávání bylo spuštěno dříve, než byla data připravena',
			'messages.streamSelectionUnavailable' => 'Výběr proudů není pro tento zdroj dostupný',
			'messages.streamSelectionFailed' => 'Vybrané proudy se nepodařilo použít',
			'messages.trackSelectionNotRemembered' => 'Tato volba stopy platí pouze pro aktuální přehrávání.',
			'messages.serverUnavailableForProfile' => 'Pro aktivní profil není dostupný žádný server',
			'subtitlingStyling.text' => 'Text',
			'subtitlingStyling.border' => 'Okraj',
			'subtitlingStyling.background' => 'Pozadí',
			'subtitlingStyling.fontSize' => 'Velikost písma',
			'subtitlingStyling.textColor' => 'Barva textu',
			'subtitlingStyling.borderSize' => 'Velikost okraje',
			'subtitlingStyling.borderColor' => 'Barva okraje',
			'subtitlingStyling.backgroundOpacity' => 'Průhlednost pozadí',
			'subtitlingStyling.backgroundColor' => 'Barva pozadí',
			'subtitlingStyling.position' => 'Pozice',
			'subtitlingStyling.assOverride' => 'Přepsání ASS',
			'subtitlingStyling.overrideScale' => 'Měřítko',
			'subtitlingStyling.overrideForce' => 'Vynutit',
			'subtitlingStyling.overrideStrip' => 'Odstranit styl',
			'subtitlingStyling.positionTop' => 'Nahoře',
			'subtitlingStyling.positionBottom' => 'Dole',
			'subtitlingStyling.useMargins' => 'Použít okraje',
			'subtitlingStyling.useMarginsDescription' => 'Povolí textové titulky i v prostoru mimo video. Stylizované titulky mohou zachovat své původní umístění.',
			'subtitlingStyling.anchorToScreen' => 'Ukotvit k obrazovce',
			'subtitlingStyling.anchorToScreenDescription' => 'Zobrazí textové titulky v černých pruzích pod širokoúhlým videem',
			'subtitlingStyling.bold' => 'Tučné',
			'subtitlingStyling.italic' => 'Kurzíva',
			'subtitlingStyling.renderResolution' => 'Rozlišení vykreslování',
			'subtitlingStyling.renderResolutionScreen' => 'Rozlišení obrazovky',
			'subtitlingStyling.renderResolutionVideo' => 'Rozlišení videa',
			'mpvConfig.title' => 'mpv.conf',
			'mpvConfig.description' => 'Pokročilá nastavení přehrávače videa',
			'mpvConfig.presets' => 'Předvolby',
			'mpvConfig.noPresets' => 'Žádné uložené předvolby',
			'mpvConfig.saveAsPreset' => 'Uložit jako předvolbu...',
			'mpvConfig.presetName' => 'Název předvolby',
			'mpvConfig.presetNameHint' => 'Zadejte název této předvolby',
			'mpvConfig.loadPreset' => 'Načíst',
			'mpvConfig.deletePreset' => 'Smazat',
			'mpvConfig.presetSaved' => 'Předvolba byla uložena',
			'mpvConfig.presetLoaded' => 'Předvolba byla načtena',
			'mpvConfig.presetDeleted' => 'Předvolba byla smazána',
			'mpvConfig.confirmDeletePreset' => 'Opravdu chcete tuto předvolbu smazat?',
			'mpvConfig.configPlaceholder' => 'gpu-api=vulkan\nhwdec=auto\n# komentář',
			'mpvConfig.lineHint' => 'volba=hodnota',
			'mpvConfig.addLine' => 'Přidat řádek',
			'mpvConfig.removeLine' => 'Odebrat řádek',
			'mpvConfig.embeddedVoHint' => 'vo, gpu-context a gpu-api se v Linuxu ignorují: vložené video se vždy vykresluje přes vo=libmpv na video plane a gpu-next (který vyžadují výpočetní shadery jako ArtCNN) se vloženě spustit nedá.',
			'dialog.confirmAction' => 'Potvrdit akci',
			'profiles.addPlezyProfile' => 'Přidat profil Plezy',
			'profiles.switchingProfile' => 'Přepínání profilu…',
			'profiles.deleteThisProfileTitle' => 'Smazat tento profil?',
			'profiles.deleteThisProfileMessage' => ({required Object displayName}) => 'Odebere profil ${displayName}. Připojení to neovlivní.',
			'profiles.active' => 'Aktivní',
			'profiles.manage' => 'Spravovat',
			'profiles.delete' => 'Smazat',
			'profiles.signOut' => 'Odhlásit se',
			'profiles.signOutPlexTitle' => 'Odhlásit se z Plexu?',
			'profiles.signOutPlexMessage' => ({required Object displayName}) => 'Odebrat ${displayName} a všechny uživatele Plex Home? Kdykoli se můžete znovu přihlásit.',
			'profiles.signOutPlexDeleteDownloads' => 'Smazat také stažené položky',
			'profiles.signOutPlexDeleteDownloadsDescription' => 'Jinak zůstanou na tomto zařízení a vrátí se, když se k tomuto účtu znovu přihlásíte.',
			'profiles.signedOutPlex' => 'Odhlášení z Plexu proběhlo.',
			'profiles.signOutFailed' => 'Odhlášení se nezdařilo.',
			'profiles.sectionTitle' => 'Profily',
			'profiles.summarySingle' => 'Přidejte profily a kombinujte spravované uživatele a místní identity',
			'profiles.summaryMultipleWithActive' => ({required Object count, required Object activeName}) => 'Počet profilů: ${count} · aktivní: ${activeName}',
			'profiles.summaryMultiple' => ({required Object count}) => 'Počet profilů: ${count}',
			'profiles.removeConnectionTitle' => 'Odebrat připojení?',
			'profiles.removeConnectionMessage' => ({required Object displayName, required Object connectionLabel}) => 'Odebere profilu ${displayName} přístup k ${connectionLabel}. Ostatní profily jej zachovají.',
			'profiles.deleteProfileTitle' => 'Smazat profil?',
			'profiles.deleteProfileMessage' => ({required Object displayName}) => 'Odebere profil ${displayName} a jeho připojení. Servery zůstanou dostupné.',
			'profiles.profileNameLabel' => 'Název profilu',
			'profiles.pinProtectionLabel' => 'Ochrana PINem',
			'profiles.pinManagedByPlex' => 'PIN spravuje Plex. Upravte jej na plex.tv.',
			'profiles.noPinSetEditOnPlex' => 'PIN není nastaven. Chcete-li jej vyžadovat, upravte uživatele domácnosti na plex.tv.',
			'profiles.setPin' => 'Nastavit PIN',
			'profiles.setPinTitle' => 'Nastavit PIN',
			'profiles.confirmPinTitle' => 'Potvrdit PIN',
			'profiles.pinSet' => 'PIN byl nastaven',
			'profiles.changePin' => 'Změnit',
			'profiles.removePin' => 'Odebrat',
			'profiles.connectionsLabel' => 'Připojení',
			'profiles.add' => 'Přidat',
			'profiles.deleteProfileButton' => 'Smazat profil',
			'profiles.noConnectionsHint' => 'Žádná připojení — přidejte jedno, abyste mohli tento profil používat.',
			'profiles.noConnections' => 'Žádná připojení',
			'profiles.plexHomeAccount' => 'Účet Plex Home',
			'profiles.plexAccountChip' => ({required Object account}) => 'Účet Plex: ${account}',
			'profiles.plexAccountUserChip' => ({required Object user, required Object account}) => '${user} přes ${account}',
			'profiles.connectionDefault' => 'Výchozí',
			'profiles.connectionAs' => ({required Object displayName}) => 'jako ${displayName}',
			'profiles.makeDefault' => 'Nastavit jako výchozí',
			'profiles.removeConnection' => 'Odebrat',
			'profiles.profileRenamed' => 'Profil byl přejmenován.',
			'profiles.borrowAddTo' => ({required Object displayName}) => 'Přidat k profilu ${displayName}',
			'profiles.borrowExplain' => 'Půjčte si připojení z jiného profilu. Profily chráněné PINem vyžadují PIN.',
			'profiles.borrowEmpty' => 'Zatím není co půjčit.',
			'profiles.borrowEmptySubtitle' => 'Nejprve připojte Plex, Jellyfin nebo Emby k jinému profilu.',
			'profiles.borrowLoadFailed' => 'Dostupná připojení se nepodařilo načíst. Zkuste to znovu.',
			'profiles.borrowFromProfile' => ({required Object displayName}) => 'Z profilu ${displayName}',
			'profiles.borrowConnectionBorrowed' => 'Připojení bylo půjčeno.',
			'profiles.borrowFailed' => 'Připojení se nepodařilo půjčit.',
			'profiles.incorrectPin' => 'Nesprávný PIN.',
			'profiles.incorrectPinTryAgain' => 'Nesprávný PIN. Zkuste to prosím znovu.',
			'profiles.sourceProfileMissingParentAccount' => 'Zdrojovému profilu chybí nadřazený účet.',
			'profiles.failedToLoadHomeUsers' => 'Uživatele Plex Home se nepodařilo načíst. Zkontrolujte připojení a zkuste to znovu.',
			'profiles.failedToVerifyPin' => 'PIN se nepodařilo ověřit.',
			'profiles.newProfile' => 'Nový profil',
			'profiles.profileNameHint' => 'např. Hosté, Děti, Obývák',
			'profiles.pinProtectionOptional' => 'Ochrana PINem (volitelné)',
			'profiles.pinExplain' => 'K přepnutí profilů je potřeba čtyřmístný PIN.',
			_ => null,
		} ?? switch (path) {
			'profiles.continueButton' => 'Pokračovat',
			'profiles.pinsDontMatch' => 'PINy se neshodují',
			'profiles.tokenIdentityMismatch' => 'Token profilu Plex odkazoval na neočekávaný server',
			'connections.sectionTitle' => 'Připojení',
			'connections.addConnection' => 'Přidat připojení',
			'connections.addConnectionSubtitleNoProfile' => 'Přihlaste se přes Plex nebo připojte server Jellyfin či Emby',
			'connections.addConnectionSubtitleScoped' => ({required Object displayName}) => 'Přidat k profilu ${displayName}: Plex, Jellyfin, Emby nebo připojení jiného profilu',
			'connections.sessionExpiredOne' => ({required Object name}) => 'Platnost přihlášení k serveru ${name} vypršela',
			'connections.sessionExpiredMany' => ({required Object count}) => 'Platnost přihlášení vypršela u serverů: ${count}',
			'connections.accessDeniedOne' => ({required Object name}) => 'Server ${name} odepřel přístup pro tento účet',
			'connections.accessDeniedMany' => ({required Object count}) => 'Servery, které odepřely přístup pro tento účet: ${count}',
			'connections.signInAgain' => 'Přihlásit se znovu',
			'connections.editMediaBrowserTitle' => ({required Object product}) => 'Upravit připojení ${product}',
			'connections.editMediaBrowserIntro' => ({required Object serverName}) => 'Přidejte nebo odeberte adresy URL serveru ${serverName}. Plezy použije dostupnou adresu s nejnižší latencí.',
			'accountPreferences.sectionTitle' => 'Předvolby účtu',
			'accountPreferences.hubSubtitleSingle' => ({required Object account}) => 'Možnosti zvuku, titulků a knihovny uložené v účtu ${account}',
			'accountPreferences.hubSubtitleMultiple' => ({required Object count}) => 'Možnosti zvuku, titulků a knihovny uložené v účtech: ${count}',
			'accountPreferences.pickAccount' => 'Každý účet ukládá vlastní předvolby. Vyberte ten, který chcete upravit.',
			'accountPreferences.storedOnAccount' => 'Tyto možnosti jsou uloženy přímo v účtu, takže je používá každá aplikace přihlášená k tomuto účtu — včetně Plezy na vašich ostatních zařízeních.',
			'accountPreferences.noAccounts' => 'Žádné účty k nastavení',
			'accountPreferences.noAccountsHint' => 'Přihlaste se k Plexu nebo připojte server Jellyfin či Emby a předvolby uložené v tomto účtu se zobrazí zde.',
			'accountPreferences.unavailable' => 'Tento účet je nedostupný',
			'accountPreferences.loadFailed' => 'Tyto předvolby se nepodařilo načíst',
			'accountPreferences.noPreference' => 'Bez preference',
			'accountPreferences.notSet' => 'Nenastaveno',
			'accountPreferences.groups.audioAndSubtitles' => 'Zvuk a titulky',
			'accountPreferences.groups.libraryDisplay' => 'Knihovna',
			'accountPreferences.groups.personalMedia' => 'Osobní média',
			'accountPreferences.preferredAudioLanguage' => 'Preferovaný jazyk zvuku',
			'accountPreferences.autoSelectAudio' => 'Vybírat zvuk podle jazyka',
			'accountPreferences.autoSelectAudioDescription' => 'Při vypnutí se ponechá zvuková stopa, kterou soubor označuje jako výchozí.',
			'accountPreferences.preferredSubtitleLanguage' => 'Preferovaný jazyk titulků',
			'accountPreferences.subtitleMode' => 'Zapnout titulky',
			'accountPreferences.subtitleModes.none' => 'Vybráno ručně',
			'accountPreferences.subtitleModes.noneDescription' => 'Titulky se nikdy nezapnou samy.',
			'accountPreferences.subtitleModes.defaultMode' => 'Podle příznaků stopy',
			'accountPreferences.subtitleModes.defaultModeDescription' => 'Použijí se příznaky výchozí a vynucené uložené u každé stopy titulků.',
			'accountPreferences.subtitleModes.always' => 'Vždy zapnuto',
			'accountPreferences.subtitleModes.alwaysDescription' => 'Pokud existuje stopa titulků v preferovaném jazyce, zapne se.',
			'accountPreferences.subtitleModes.onlyForced' => 'Pouze vynucené titulky',
			'accountPreferences.subtitleModes.onlyForcedDescription' => 'Načtou se pouze stopy označené jako vynucené.',
			'accountPreferences.subtitleModes.smart' => 'Zobrazit při cizím zvuku',
			'accountPreferences.subtitleModes.smartDescription' => 'Titulky se zapnou pouze tehdy, když je zvuk v jiném jazyce.',
			'accountPreferences.subtitleAccessibility' => 'Titulky pro neslyšící (SDH)',
			'accountPreferences.subtitleAccessibilityOptions.preferNonSdh' => 'Preferovat titulky bez SDH',
			'accountPreferences.subtitleAccessibilityOptions.preferSdh' => 'Preferovat titulky SDH',
			'accountPreferences.subtitleAccessibilityOptions.onlySdh' => 'Pouze titulky SDH',
			'accountPreferences.subtitleAccessibilityOptions.onlyNonSdh' => 'Pouze titulky bez SDH',
			'accountPreferences.forcedSubtitles' => 'Vynucené titulky',
			'accountPreferences.forcedSubtitleOptions.preferNonForced' => 'Preferovat nevynucené titulky',
			'accountPreferences.forcedSubtitleOptions.preferForced' => 'Preferovat vynucené titulky',
			'accountPreferences.forcedSubtitleOptions.onlyForced' => 'Pouze vynucené titulky',
			'accountPreferences.forcedSubtitleOptions.onlyNonForced' => 'Pouze nevynucené titulky',
			'accountPreferences.displayMissingEpisodes' => 'Zobrazit chybějící epizody',
			'accountPreferences.displayMissingEpisodesDescription' => 'Zobrazí epizody, o kterých server ví, ale nemá pro ně soubor.',
			'accountPreferences.hidePlayedInLatest' => 'Skrýt zhlédnuté položky v Nejnovější',
			'accountPreferences.hidePlayedInLatestDescription' => 'Vynechá již zhlédnuté položky z řad Nejnovější na serveru.',
			'accountPreferences.displayCollectionsView' => 'Zobrazit pohled Kolekce',
			'accountPreferences.displayCollectionsViewDescription' => 'Nabídne pohled Kolekce serveru vedle vašich knihoven.',
			'accountPreferences.rewatchingInNextUp' => 'Ponechat znovu sledované seriály v Další na řadě',
			'accountPreferences.rewatchingInNextUpDescription' => 'Když seriál dokoukáte a začnete jej znovu, Další na řadě bude sledovat opakované zhlédnutí místo vyřazení seriálu.',
			'accountPreferences.watchedIndicator' => 'Indikátory zhlédnutí',
			'accountPreferences.watchedIndicatorOptions.none' => 'Nikdy',
			'accountPreferences.watchedIndicatorOptions.moviesAndShows' => 'Filmy a seriály',
			'accountPreferences.watchedIndicatorOptions.movies' => 'Pouze filmy',
			'accountPreferences.watchedIndicatorOptions.shows' => 'Pouze seriály',
			'accountPreferences.mediaReviewsVisibility' => 'Hodnocení a recenze',
			'accountPreferences.mediaReviewsOptions.usersAndCritics' => 'Uživatelé a kritici',
			'accountPreferences.mediaReviewsOptions.usersOnly' => 'Pouze uživatelé',
			'accountPreferences.mediaReviewsOptions.criticsOnly' => 'Pouze kritici',
			'accountPreferences.mediaReviewsOptions.nobody' => 'Skryté',
			'discover.title' => 'Objevovat',
			'discover.noContentAvailable' => 'Žádný obsah není k dispozici',
			'discover.addMediaToLibraries' => 'Přidejte do svých knihoven nějaká média',
			'discover.continueWatching' => 'Pokračovat ve sledování',
			'discover.continueWatchingIn' => ({required Object library}) => 'Pokračovat ve sledování v knihovně ${library}',
			'discover.selectVersion' => 'Vybrat verzi',
			'discover.nextUp' => 'Další na řadě',
			'discover.nextUpIn' => ({required Object library}) => 'Další na řadě v knihovně ${library}',
			'discover.recentlyAdded' => 'Nedávno přidané',
			'discover.recentlyAddedIn' => ({required Object library}) => 'Nedávno přidané v knihovně ${library}',
			'discover.latestAlbumsIn' => ({required Object library}) => 'Nejnovější alba v knihovně ${library}',
			'discover.recentlyPlayedIn' => ({required Object library}) => 'Nedávno přehrávané v knihovně ${library}',
			'discover.mostPlayedIn' => ({required Object library}) => 'Nejpřehrávanější v knihovně ${library}',
			'discover.playEpisode' => ({required Object season, required Object episode}) => 'S${season}E${episode}',
			'discover.overview' => 'Přehled',
			'discover.cast' => 'Herci',
			'discover.extras' => 'Upoutávky a bonusy',
			'discover.studio' => 'Studio',
			'discover.rating' => 'Hodnocení',
			'discover.director' => 'Režisér',
			'discover.directors' => 'Režiséři',
			'discover.movie' => 'Film',
			'discover.tvShow' => 'Seriál',
			'discover.minutesLeft' => ({required Object minutes}) => 'Zbývá ${minutes} min',
			'discover.moreLikeThis' => 'Podobné tituly',
			'discover.titleCount' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: '${n} titul', few: '${n} tituly', many: '${n} titulu', other: '${n} titulů', ), 
			'discover.person.born' => 'Narození',
			'discover.person.died' => 'Úmrtí',
			'discover.person.birthplace' => 'Místo narození',
			'discover.person.dateWithAge' => ({required Object date, required Object age}) => '${date} (věk ${age})',
			'discover.person.dateWithAgeAtDeath' => ({required Object date, required Object age}) => '${date} (ve věku ${age})',
			'errors.searchFailed' => ({required Object error}) => 'Hledání se nezdařilo: ${error}',
			'errors.searchUnavailable' => 'Hledání nemohlo kontaktovat žádný mediální server.',
			'errors.connectionTimeout' => ({required Object context}) => 'Vypršel časový limit připojení při načítání: ${context}',
			'errors.connectionFailed' => 'Nepodařilo se připojit k mediálnímu serveru',
			'errors.unableToLoad' => ({required Object context}) => 'Nepodařilo se načíst: ${context}. Zkuste to prosím znovu.',
			'errors.noClientAvailable' => 'Není dostupný žádný klient',
			'errors.pleaseEnterToken' => 'Zadejte prosím token',
			'errors.invalidToken' => 'Neplatný token',
			'errors.failedToVerifyToken' => ({required Object error}) => 'Token se nepodařilo ověřit: ${error}',
			'errors.failedToSwitchProfile' => ({required Object displayName}) => 'Nepodařilo se přepnout na profil ${displayName}',
			'errors.failedToDeleteProfile' => ({required Object displayName}) => 'Nepodařilo se smazat profil ${displayName}',
			'errors.failedToRate' => 'Hodnocení se nepodařilo aktualizovat',
			'errors.reasonTimedOut' => 'vypršel časový limit připojení',
			'errors.reasonUnreachable' => 'server se nepodařilo kontaktovat',
			'errors.reasonRefused' => 'server požadavek odmítl',
			'errors.reasonNotFound' => 'položka již na serveru není',
			'errors.reasonServerError' => 'server nahlásil chybu',
			'errors.reasonCancelled' => 'požadavek byl zrušen',
			'errors.reasonUnexpected' => 'došlo k neočekávané chybě',
			'libraries.title' => 'Knihovny',
			'libraries.fallbackTitle' => 'Knihovna',
			'libraries.scanLibraryFiles' => 'Prohledat soubory knihovny',
			'libraries.scanLibrary' => 'Prohledat knihovnu',
			'libraries.analyze' => 'Analyzovat',
			'libraries.analyzeLibrary' => 'Analyzovat knihovnu',
			'libraries.refreshMetadata' => 'Obnovit metadata',
			'libraries.emptyTrash' => 'Vysypat koš',
			'libraries.emptyingTrash' => ({required Object title}) => 'Vysypávání koše pro „${title}“...',
			'libraries.trashEmptied' => ({required Object title}) => 'Koš pro „${title}“ byl vysypán',
			'libraries.failedToEmptyTrash' => ({required Object error}) => 'Koš se nepodařilo vysypat: ${error}',
			'libraries.analyzing' => ({required Object title}) => 'Analyzování knihovny „${title}“...',
			'libraries.analysisStarted' => ({required Object title}) => 'Analýza knihovny „${title}“ byla zahájena',
			'libraries.failedToAnalyze' => ({required Object error}) => 'Knihovnu se nepodařilo analyzovat: ${error}',
			'libraries.noLibrariesFound' => 'Nebyly nalezeny žádné knihovny',
			'libraries.allLibrariesHidden' => 'Všechny knihovny jsou skryté',
			'libraries.hiddenLibrariesCount' => ({required Object count}) => 'Skryté knihovny (${count})',
			'libraries.thisLibraryIsEmpty' => 'Tato knihovna je prázdná',
			'libraries.noItemsMatchFilters' => 'Aktivním filtrům neodpovídá žádná položka',
			'libraries.resetFilters' => 'Obnovit filtry',
			'libraries.all' => 'Vše',
			'libraries.clearAll' => 'Vymazat vše',
			'libraries.scanLibraryConfirm' => ({required Object title}) => 'Opravdu chcete prohledat knihovnu „${title}“?',
			'libraries.analyzeLibraryConfirm' => ({required Object title}) => 'Opravdu chcete analyzovat knihovnu „${title}“?',
			'libraries.refreshMetadataConfirm' => ({required Object title}) => 'Opravdu chcete obnovit metadata knihovny „${title}“?',
			'libraries.emptyTrashConfirm' => ({required Object title}) => 'Opravdu chcete vysypat koš knihovny „${title}“?',
			'libraries.manageLibraries' => 'Spravovat knihovny',
			'libraries.sort' => 'Řadit',
			'libraries.sortBy' => 'Řadit podle',
			'libraries.filters' => 'Filtry',
			'libraries.confirmActionMessage' => 'Opravdu chcete tuto akci provést?',
			'libraries.showLibrary' => 'Zobrazit knihovnu',
			'libraries.hideLibrary' => 'Skrýt knihovnu',
			'libraries.libraryOptions' => 'Možnosti knihovny',
			'libraries.shuffleLibrary' => 'Náhodně přehrát knihovnu',
			'libraries.content' => 'obsah knihovny',
			'libraries.selectLibrary' => 'Vybrat knihovnu',
			'libraries.filtersWithCount' => ({required Object count}) => 'Filtry (${count})',
			'libraries.noRecommendations' => 'Žádná doporučení nejsou k dispozici',
			'libraries.noCollections' => 'V této knihovně nejsou žádné kolekce',
			'libraries.noGenres' => 'V této knihovně nejsou žádné žánry',
			'libraries.noFoldersFound' => 'Nebyly nalezeny žádné složky',
			'libraries.folders' => 'složky',
			'libraries.tabs.recommended' => 'Doporučené',
			'libraries.tabs.browse' => 'Procházet',
			'libraries.tabs.collections' => 'Kolekce',
			'libraries.tabs.genres' => 'Žánry',
			'libraries.tabs.playlists' => 'Playlisty',
			'libraries.groupings.title' => 'Seskupení',
			'libraries.groupings.all' => 'Vše',
			'libraries.groupings.movies' => 'Filmy',
			'libraries.groupings.shows' => 'Seriály',
			'libraries.groupings.seasons' => 'Sezóny',
			'libraries.groupings.episodes' => 'Epizody',
			'libraries.groupings.artists' => 'Interpreti',
			'libraries.groupings.albums' => 'Alba',
			'libraries.groupings.tracks' => 'Skladby',
			'libraries.groupings.folders' => 'Složky',
			'libraries.filterCategories.genre' => 'Žánr',
			'libraries.filterCategories.year' => 'Rok',
			'libraries.filterCategories.contentRating' => 'Věkové hodnocení',
			'libraries.filterCategories.tag' => 'Štítek',
			'libraries.filterCategories.unwatched' => 'Nezhlédnuté',
			'libraries.filterCategories.unplayed' => 'Nepřehrané',
			'libraries.filterCategories.favorites' => 'Oblíbené',
			'libraries.filterCategories.filePath' => 'Cesta k souboru',
			'libraries.sortLabels.title' => 'Název',
			'libraries.sortLabels.dateAdded' => 'Datum přidání',
			'libraries.sortLabels.releaseDate' => 'Datum vydání',
			'libraries.sortLabels.rating' => 'Hodnocení',
			'libraries.sortLabels.communityRating' => 'Hodnocení komunity',
			'libraries.sortLabels.criticRating' => 'Hodnocení kritiků',
			'libraries.sortLabels.userRating' => 'Hodnocení uživatelů',
			'libraries.sortLabels.datePlayed' => 'Datum přehrání',
			'libraries.sortLabels.playCount' => 'Počet přehrání',
			'libraries.sortLabels.productionYear' => 'Rok produkce',
			'libraries.sortLabels.runtime' => 'Délka',
			'libraries.sortLabels.officialRating' => 'Oficiální hodnocení',
			'libraries.sortLabels.premiereDate' => 'Datum premiéry',
			'libraries.sortLabels.startDate' => 'Datum zahájení',
			'libraries.sortLabels.airTime' => 'Čas vysílání',
			'libraries.sortLabels.studio' => 'Studio',
			'libraries.sortLabels.random' => 'Náhodně',
			'libraries.sortLabels.dateShared' => 'Datum sdílení',
			'libraries.sortLabels.latestEpisodeAirDate' => 'Datum vysílání nejnovější epizody',
			'libraries.sortLabels.lastEpisodeDateAdded' => 'Datum přidání poslední epizody',
			'libraries.sortLabels.dateDownloaded' => 'Datum stažení',
			'libraries.sortLabels.size' => 'Velikost',
			'libraries.sortLabels.library' => 'Knihovna',
			'libraries.advancedFilters.include' => 'Zahrnout',
			'libraries.advancedFilters.exclude' => 'Vyloučit',
			'libraries.advancedFilters.any' => 'Jakýkoli',
			'libraries.advancedFilters.yes' => 'Ano',
			'libraries.advancedFilters.no' => 'Ne',
			'libraries.advancedFilters.not' => ({required Object value}) => 'Ne ${value}',
			'libraries.advancedFilters.valueCount' => ({required Object count}) => 'Vybráno: ${count}',
			'libraries.advancedFilters.valueCountExcluded' => ({required Object count}) => 'Vyloučeno: ${count}',
			'libraries.advancedFilters.searchValues' => 'Hledat hodnoty',
			'libraries.advancedFilters.noValues' => 'Žádné hodnoty',
			'libraries.advancedFilters.matchContains' => 'Obsahuje',
			'libraries.advancedFilters.matchNotContains' => 'Neobsahuje',
			'libraries.advancedFilters.matchIs' => 'Je',
			'libraries.advancedFilters.matchIsNot' => 'Není',
			'libraries.advancedFilters.matchBeginsWith' => 'Začíná na',
			'libraries.advancedFilters.matchEndsWith' => 'Končí na',
			'libraries.advancedFilters.textHint' => 'Zadejte hledaný text',
			'libraries.advancedFilters.from' => 'Od',
			'libraries.advancedFilters.to' => 'Do',
			'libraries.advancedFilters.range' => ({required Object from, required Object to}) => '${from} až ${to}',
			'libraries.advancedFilters.atLeast' => ({required Object value}) => '${value} a více',
			'libraries.advancedFilters.atMost' => ({required Object value}) => 'Až ${value}',
			'libraries.advancedFilters.dateLastDays' => ({required Object count}) => 'Posledních ${count} dní',
			'libraries.advancedFilters.dateLastYear' => 'Poslední rok',
			'libraries.advancedFilters.dateOlderThanDays' => ({required Object count}) => 'Starší než ${count} dní',
			'libraries.advancedFilters.dateOlderThanYear' => 'Starší než rok',
			'about.title' => 'O aplikaci',
			'about.openSourceLicenses' => 'Licence open source',
			'about.versionLabel' => ({required Object version}) => 'Verze ${version}',
			'about.appDescription' => 'Moderní klient pro Plex, Jellyfin a Emby ve Flutteru',
			'about.viewLicensesDescription' => 'Zobrazit licence knihoven třetích stran',
			'serverSelection.noServersFoundForAccount' => ({required Object username, required Object email}) => 'Pro uživatele ${username} (${email}) nebyly nalezeny žádné servery',
			'serverSelection.failedToLoadServers' => ({required Object error}) => 'Servery se nepodařilo načíst: ${error}',
			'serverSelection.noValidServers' => 'V tomto účtu nebyly nalezeny žádné použitelné servery',
			'hubDetail.title' => 'Název',
			'hubDetail.releaseYear' => 'Rok vydání',
			'hubDetail.dateAdded' => 'Datum přidání',
			'hubDetail.rating' => 'Hodnocení',
			'hubDetail.noItemsFound' => 'Nebyly nalezeny žádné položky',
			'logs.clearLogs' => 'Vymazat protokoly',
			'logs.copyLogs' => 'Kopírovat protokoly',
			'logs.uploadLogs' => 'Nahrát protokoly',
			'startup.failedTitle' => 'Plezy se nepodařilo spustit',
			'startup.failedBody' => 'Při spouštění se něco pokazilo. Podrobnosti níže ukazují, co selhalo.',
			'startup.failedBodyRepairable' => 'Soubor s uloženým nastavením Plezy je poškozený a je třeba jej znovu vytvořit, aby se Plezy mohlo spustit. Opakování nepomůže — zvolte Opravit úložiště.',
			'startup.phaseLabel' => 'Krok',
			'startup.showDetails' => 'Zobrazit podrobnosti',
			'startup.hideDetails' => 'Skrýt podrobnosti',
			'startup.copyDetails' => 'Kopírovat podrobnosti',
			'startup.detailsCopied' => 'Podrobnosti byly zkopírovány do schránky',
			'startup.uploadDetails' => 'Nahrát podrobnosti',
			'startup.repairStorage' => 'Opravit úložiště',
			'startup.repairTitle' => 'Opravit uložená data?',
			'startup.repairBodyCommon' => 'Soubor s nastavením Plezy je poškozený a nelze jej přečíst. Opravou se každé nastavení vrátí na výchozí hodnotu.',
			'startup.repairBodyOneCredential' => 'Jedno uložené přihlášení je poškozené a nelze je přečíst. Oprava odebere pouze to jedno; ostatní nastavení zůstanou beze změny.',
			'startup.repairBodySignInsKept' => 'Vaše servery a profily by měly zůstat přihlášené.',
			'startup.repairBodySignInsLost' => 'Klíč chránící vaše uložená přihlášení nelze z tohoto souboru obnovit, takže se budete muset ke všem serverům a profilům přihlásit znovu. Na vašem mediálním serveru se nic nezmění.',
			'startup.repairBodySessionsUncertain' => 'Trackery (MAL, AniList, Simkl, Trakt) a Seerr jsou uloženy odděleně a mohou, ale nemusí zůstat zachovány. Plezy vám přesně sdělí, co zachovalo.',
			'startup.repairConfirm' => 'Opravit',
			'startup.repairSucceeded' => 'Úložiště bylo opraveno',
			'startup.repairNeedsRestart' => 'Úložiště bylo opraveno — je nutný restart',
			'startup.restartRequiredBody' => 'Vaše data byla opravena, ale Plezy se musí spustit znovu, aby je mohlo používat. Zavřete Plezy a otevřete je znovu.',
			'startup.quitPlezy' => 'Ukončit Plezy',
			'startup.repairFailed' => 'Oprava se nezdařila',
			'startup.repairKeptSignIns' => 'Vaše servery a profily jsou stále přihlášené.',
			'startup.repairLostSignIns' => 'Klíč chránící vaše uložená přihlášení se nepodařilo obnovit. Budete se muset ke všem serverům a profilům přihlásit znovu.',
			'startup.repairLostSessions' => 'Alespoň jedno připojení trackeru nebo Seerr bylo ztraceno a je třeba jej znovu připojit.',
			'startup.backupTitle' => 'Kopie poškozeného souboru byla zachována',
			'startup.backupWarning' => 'Obsahuje vaše přihlašovací údaje. Nenahrávejte ji ani nesdílejte.',
			'startup.deleteBackup' => 'Smazat kopii',
			'startup.backupDeleted' => 'Kopie byla smazána.',
			'startup.previousFailureTitle' => 'Plezy se minule nepodařilo spustit',
			'licenses.relatedPackages' => 'Související balíčky',
			'licenses.license' => 'Licence',
			'licenses.licenseNumber' => ({required Object number}) => 'Licence ${number}',
			'licenses.licensesCount' => ({required Object count}) => 'Počet licencí: ${count}',
			'navigation.libraries' => 'Knihovny',
			'navigation.downloads' => 'Stažené',
			'navigation.liveTv' => 'Živá TV',
			'navigation.explore' => 'Prozkoumat',
			'explore.title' => 'Prozkoumat',
			'explore.selectSource' => 'Vybrat zdroj',
			'explore.rows.watchlist' => 'Seznam k zhlédnutí',
			'explore.rows.recommendedMovies' => 'Doporučené filmy',
			'explore.rows.recommendedShows' => 'Doporučené seriály',
			'explore.rows.trendingMovies' => 'Trendy filmy',
			'explore.rows.trendingShows' => 'Trendy seriály',
			'explore.rows.popularMovies' => 'Populární filmy',
			'explore.rows.popularShows' => 'Populární seriály',
			'explore.rows.trendingAnime' => 'Trendy anime',
			'explore.rows.suggestedAnime' => 'Navrhovaná anime',
			'explore.rows.airingAnime' => 'Nejlepší aktuálně vysílaná anime',
			'explore.rows.popularAnime' => 'Nejoblíbenější anime',
			'explore.rows.trending' => 'Trendy',
			'explore.rows.upcomingMovies' => 'Připravované filmy',
			'explore.rows.upcomingShows' => 'Připravované seriály',
			'explore.status.airing' => 'Vysílá se',
			'explore.status.ended' => 'Ukončeno',
			'explore.status.canceled' => 'Zrušeno',
			'explore.status.upcoming' => 'Připravuje se',
			'explore.episodeCount' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: '${n} epizoda', few: '${n} epizody', many: '${n} epizody', other: '${n} epizod', ), 
			'explore.cast' => 'Herci',
			'explore.characters' => 'Postavy',
			'explore.addToWatchlist' => 'Přidat do seznamu k zhlédnutí',
			'explore.removeFromWatchlist' => 'Odebrat ze seznamu k zhlédnutí',
			'explore.addedToWatchlist' => 'Přidáno do seznamu k zhlédnutí',
			'explore.removedFromWatchlist' => 'Odebráno ze seznamu k zhlédnutí',
			'explore.watchlistUpdateFailed' => 'Seznam k zhlédnutí se nepodařilo aktualizovat',
			'explore.watchlistNoMatch' => 'Tuto položku se nepodařilo přiřadit k seznamu k zhlédnutí',
			'explore.notInLibrary' => 'Není ve vaší knihovně',
			'explore.inTheseLibraries' => 'V těchto knihovnách',
			'explore.checkingLibrary' => 'Kontrola vaší knihovny...',
			'explore.libraryCheckFailed' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: 'Nepodařilo se zkontrolovat ${n} server', few: 'Nepodařilo se zkontrolovat ${n} servery', many: 'Nepodařilo se zkontrolovat ${n} serveru', other: 'Nepodařilo se zkontrolovat ${n} serverů', ), 
			'explore.emptyTitle' => 'Zatím tu nic není',
			'explore.emptyMessage' => ({required Object source}) => 'Řady ze zdroje ${source} se zde zobrazí, jakmile budou mít obsah.',
			'explore.searchHint' => ({required Object source}) => 'Hledat v ${source}',
			'explore.searchEmpty' => ({required Object query}) => 'Žádné výsledky pro „${query}“',
			'explore.searchPrompt' => ({required Object source}) => 'Hledejte filmy a seriály na ${source}.',
			'explore.searchFailed' => 'Hledání se nezdařilo. Zkontrolujte připojení a zkuste to znovu.',
			'explore.badge.rankPopular' => ({required Object n}) => '${n}. nejpopulárnější',
			'explore.badge.rankAiring' => ({required Object n}) => '${n}. nejvysílanější',
			'explore.badge.rankRated' => ({required Object n}) => '${n}. nejlépe hodnocené',
			'explore.badge.rankTrending' => ({required Object n}) => '${n}. v trendech',
			'explore.badge.rankSeasonal' => ({required Object n, required Object season}) => '${n}. v období ${season}',
			'explore.badge.watchingNow' => ({required Object n}) => 'Sleduje: ${n}',
			'explore.badge.available' => 'Dostupné',
			'explore.badge.partiallyAvailable' => 'Částečně dostupné',
			'explore.badge.availableIn4k' => 'Dostupné ve 4K',
			'explore.badge.requested' => 'Vyžádáno',
			'explore.badge.pendingApproval' => 'Čeká na schválení',
			'explore.badge.processing' => 'Zpracovává se',
			'explore.badge.declined' => 'Zamítnuto',
			'explore.badge.requestFailed' => 'Požadavek se nezdařil',
			'explore.badge.requested4k' => 'Vyžádáno ve 4K',
			'explore.badge.seasonsAvailable' => ({required Object available, required Object total}) => '${available}/${total} sezón',
			'explore.badge.nextEpisodeIn' => ({required Object episode, required Object duration}) => 'Ep. ${episode} za ${duration}',
			'explore.badge.nextAiringIn' => ({required Object duration}) => 'Další za ${duration}',
			'explore.badge.episodesShort' => ({required Object n}) => '${n} ep.',
			'explore.badge.minutesPerEpisode' => ({required Object n}) => '${n} min/ep.',
			'explore.badge.adult' => '18+',
			'explore.stats.listed' => ({required Object n}) => 'V seznamech: ${n}',
			'explore.stats.viewersDay' => ({required Object n}) => 'Dnes zhlédlo: ${n}',
			'explore.stats.viewersWeek' => ({required Object n}) => 'Tento týden zhlédlo: ${n}',
			'explore.stats.viewersMonth' => ({required Object n}) => 'Tento měsíc zhlédlo: ${n}',
			'explore.stats.viewersYear' => ({required Object n}) => 'Letos zhlédlo: ${n}',
			'explore.stats.viewersAllTime' => ({required Object n}) => 'Diváků: ${n}',
			'explore.stats.planning' => ({required Object n}) => 'Plánuje zhlédnout: ${n}',
			'explore.stats.favorited' => ({required Object n}) => 'V oblíbených: ${n}',
			'explore.stats.dropRate' => ({required Object percent}) => 'Přestalo sledovat: ${percent}',
			'explore.stats.comments' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: '${n} komentář', few: '${n} komentáře', many: '${n} komentáře', other: '${n} komentářů', ), 
			'explore.stats.votes' => ({required Object n}) => 'Hlasů: ${n}',
			'explore.stats.watching' => ({required Object n}) => 'Právě sleduje: ${n}',
			'explore.stats.completed' => ({required Object n}) => 'Dokončilo: ${n}',
			'explore.stats.onHold' => ({required Object n}) => 'Pozastaveno: ${n}',
			'explore.stats.dropped' => ({required Object n}) => 'Přestalo sledovat: ${n}',
			'explore.season.winter' => 'Zima',
			'explore.season.spring' => 'Jaro',
			'explore.season.summer' => 'Léto',
			'explore.season.fall' => 'Podzim',
			'explore.season.withYear' => ({required Object season, required Object year}) => '${season} ${year}',
			'explore.format.tv' => 'TV',
			'explore.format.tvShort' => 'Krátký TV',
			'explore.format.movie' => 'Film',
			'explore.format.special' => 'Speciál',
			'explore.format.ova' => 'OVA',
			'explore.format.ona' => 'ONA',
			'explore.format.music' => 'Hudba',
			'explore.format.other' => 'Jiné',
			'explore.sourceMaterial.original' => 'Původní',
			'explore.sourceMaterial.manga' => 'Manga',
			'explore.sourceMaterial.lightNovel' => 'Light novel',
			'explore.sourceMaterial.novel' => 'Román',
			'explore.sourceMaterial.visualNovel' => 'Vizuální novela',
			'explore.sourceMaterial.game' => 'Hra',
			'explore.sourceMaterial.webComic' => 'Webový komiks',
			'explore.sourceMaterial.musicRelease' => 'Hudba',
			'explore.sourceMaterial.otherMedia' => 'Jiné',
			'explore.creditRole.actor' => 'Herec',
			'explore.creditRole.director' => 'Režisér',
			'explore.creditRole.writer' => 'Scenárista',
			'explore.creditRole.producer' => 'Producent',
			'explore.creditRole.creator' => 'Tvůrce',
			'explore.creditRole.composer' => 'Skladatel',
			'explore.relation.prequel' => 'Prequel',
			'explore.relation.sequel' => 'Sequel',
			'explore.relation.sideStory' => 'Vedlejší příběh',
			'explore.relation.spinOff' => 'Spin-off',
			'explore.relation.alternativeVersion' => 'Alternativní verze',
			'explore.relation.summary' => 'Shrnutí',
			'explore.relation.parentStory' => 'Nadřazený příběh',
			'explore.relation.adaptation' => 'Adaptace',
			'explore.relation.other' => 'Související',
			'explore.broadcast' => ({required Object day, required Object time}) => 'Vysílá se: ${day} v ${time}',
			'explore.broadcastWithZone' => ({required Object day, required Object time, required Object timezone}) => 'Vysílá se: ${day} v ${time} ${timezone}',
			'explore.detail.originalTitle' => 'Původní název',
			'explore.detail.alsoKnownAs' => 'Také známé jako',
			'explore.detail.studios' => 'Studia',
			'explore.detail.country' => 'Země',
			'explore.detail.language' => 'Jazyk',
			'explore.detail.released' => 'Vydáno',
			'explore.detail.physicalRelease' => 'Na disku',
			'explore.detail.ended' => 'Skončilo',
			'explore.detail.addedOn' => ({required Object date}) => 'Přidáno ${date}',
			'explore.detail.yourRating' => 'Vaše hodnocení',
			'explore.detail.budget' => 'Rozpočet',
			'explore.detail.revenue' => 'Tržby',
			'explore.detail.contentAdvisory' => 'Věkové doporučení',
			'explore.detail.tags' => 'Štítky',
			'explore.detail.revealSpoilerTags' => 'Zobrazit štítky se spoilery',
			'explore.detail.links' => 'Odkazy',
			'explore.detail.watchOn' => 'Sledovat na',
			'explore.detail.watchTrailer' => 'Sledovat upoutávku',
			'explore.detail.openOn' => ({required Object site}) => 'Otevřít na ${site}',
			'explore.detail.trailerUnavailable' => 'Upoutávku se na tomto zařízení nepodařilo otevřít',
			'explore.detail.linkUnavailable' => 'Tento odkaz se na tomto zařízení nepodařilo otevřít',
			'explore.detail.crew' => 'Štáb',
			'explore.detail.ratings' => 'Hodnocení',
			'explore.detail.schedule' => 'Program',
			'explore.detail.recommendedByUsers' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: 'Doporučuje ${n} uživatel', few: 'Doporučují ${n} uživatelé', many: 'Doporučuje ${n} uživatele', other: 'Doporučuje ${n} uživatelů', ), 
			'explore.detail.recommendedBy' => ({required Object who}) => 'Doporučuje: ${who}',
			'explore.detail.favoritedBy' => ({required Object who}) => 'V oblíbených u: ${who}',
			'explore.detail.unairedEpisodes' => ({required Object n}) => 'Dosud nevysíláno: ${n}',
			'explore.detail.recommendedByPercent' => ({required Object percent}) => 'Doporučuje ${percent} diváků',
			'explore.detail.relatedTitles' => 'Související tituly',
			'explore.detail.background' => 'Pozadí',
			'explore.totalResults' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: '${n} výsledek', few: '${n} výsledky', many: '${n} výsledku', other: '${n} výsledků', ), 
			'liveTv.title' => 'Živá TV',
			'liveTv.guide' => 'Program',
			'liveTv.noChannels' => 'Žádné kanály nejsou k dispozici',
			'liveTv.noDvr' => 'Na žádném serveru není nastaven DVR',
			'liveTv.serverUnavailable' => 'Server živé TV není dostupný.',
			'liveTv.serverNotConnected' => 'Server živé TV není připojen.',
			'liveTv.noPrograms' => 'Data o programu nejsou k dispozici',
			'liveTv.liveStreamFailed' => 'Živý přenos selhal',
			'liveTv.unknownProgram' => 'Neznámý pořad',
			'liveTv.unknownHub' => 'Neznámé',
			'liveTv.unknownError' => 'Neznámá chyba',
			'liveTv.channelNumber' => ({required Object number}) => 'Kanál ${number}',
			'liveTv.unknownChannel' => 'Neznámý kanál',
			'liveTv.live' => 'ŽIVĚ',
			'liveTv.premiereBadge' => 'NOVÉ',
			'liveTv.reloadGuide' => 'Znovu načíst program',
			'liveTv.searchGuide' => 'Hledat v programu',
			'liveTv.searchHint' => 'Hledat kanály a pořady',
			'liveTv.searchNoResults' => ({required Object query}) => 'Žádné shody pro „${query}“',
			'liveTv.channelsSection' => 'Kanály',
			'liveTv.programsSection' => 'Pořady',
			'liveTv.now' => 'Nyní',
			'liveTv.today' => 'Dnes',
			'liveTv.tomorrow' => 'Zítra',
			'liveTv.midnight' => 'Půlnoc',
			'liveTv.overnight' => 'Přes noc',
			'liveTv.morning' => 'Ráno',
			'liveTv.daytime' => 'Přes den',
			'liveTv.evening' => 'Večer',
			'liveTv.lateNight' => 'Pozdě v noci',
			'liveTv.whatsOn' => 'Co se vysílá',
			'liveTv.watchChannel' => 'Sledovat kanál',
			'liveTv.favorites' => 'Oblíbené',
			'liveTv.reorderFavorites' => 'Změnit pořadí oblíbených',
			'liveTv.noFavoriteChannels' => 'Žádné oblíbené kanály',
			'liveTv.noFavoriteChannelsHint' => 'Zobrazte všechny kanály a dlouhým stisknutím kanálu jej přidejte do oblíbených.',
			'liveTv.showAllChannels' => 'Zobrazit všechny kanály',
			'liveTv.favoritesLoadFailed' => 'Oblíbené se nepodařilo načíst. Zkontrolujte připojení a zkuste to znovu.',
			'liveTv.favoritesUpdateFailed' => 'Oblíbené se nepodařilo aktualizovat. Zkontrolujte připojení a zkuste to znovu.',
			'liveTv.joinSession' => 'Připojit se k probíhajícímu sezení',
			'liveTv.watchFromStart' => ({required Object minutes}) => 'Sledovat od začátku (před ${minutes} min)',
			'liveTv.watchLive' => 'Sledovat živě',
			'liveTv.goToLive' => 'Přejít na živé vysílání',
			'liveTv.record' => 'Nahrát',
			'liveTv.recordEpisode' => 'Nahrát epizodu',
			'liveTv.recordSeries' => 'Nahrát seriál',
			'liveTv.recordOptions' => 'Možnosti nahrávání',
			'liveTv.saveTo' => 'Uložit do',
			'liveTv.recordings' => 'Nahrávky',
			'liveTv.scheduledRecordings' => 'Naplánované',
			'liveTv.recordingRules' => 'Pravidla nahrávání',
			'liveTv.noScheduledRecordings' => 'Nic není naplánováno k nahrání',
			'liveTv.manageRecording' => 'Spravovat nahrávání',
			'liveTv.cancelRecording' => 'Zrušit nahrávání',
			'liveTv.cancelRecordingTitle' => 'Zrušit toto nahrávání?',
			'liveTv.cancelRecordingMessage' => ({required Object title}) => 'Pořad ${title} se již nebude nahrávat.',
			'liveTv.deleteRule' => 'Smazat pravidlo',
			'liveTv.deleteRuleTitle' => 'Smazat pravidlo nahrávání?',
			'liveTv.deleteRuleMessage' => ({required Object title}) => 'Budoucí epizody pořadu ${title} se nebudou nahrávat.',
			'liveTv.recordingScheduled' => 'Nahrávání bylo naplánováno',
			'liveTv.alreadyScheduled' => 'Tento pořad je již naplánován',
			'liveTv.dvrAdminRequired' => 'Nastavení DVR vyžaduje účet správce',
			'liveTv.recordingFailed' => 'Nahrávání se nepodařilo naplánovat',
			'liveTv.recordingTargetMissing' => 'Nepodařilo se určit knihovnu pro nahrávání',
			'liveTv.recordNotAvailable' => 'Nahrávání tohoto pořadu není dostupné',
			'liveTv.recordingCancelled' => 'Nahrávání bylo zrušeno',
			'liveTv.recordingRuleDeleted' => 'Pravidlo nahrávání bylo smazáno',
			'liveTv.processRecordingRules' => 'Znovu vyhodnotit pravidla',
			'liveTv.recordingInProgress' => 'Právě se nahrává',
			'liveTv.recordingsCount' => ({required Object count}) => 'Naplánováno: ${count}',
			'liveTv.editRule' => 'Upravit pravidlo',
			'liveTv.editRuleAction' => 'Upravit',
			'liveTv.recordingRuleUpdated' => 'Pravidlo nahrávání bylo aktualizováno',
			'liveTv.guideReloadRequested' => 'Obnovení programu bylo vyžádáno',
			'liveTv.guideReloadFailed' => 'Program se nepodařilo obnovit',
			'liveTv.rulesProcessRequested' => 'Opětovné vyhodnocení pravidel bylo vyžádáno',
			_ => null,
		} ?? switch (path) {
			'liveTv.rulesProcessFailed' => 'Pravidla nahrávání se nepodařilo znovu vyhodnotit',
			'liveTv.recordShow' => 'Nahrát seriál',
			'liveTv.recordSettings.startEarly' => 'Začít dříve (sekundy)',
			'liveTv.recordSettings.endLate' => 'Skončit později (sekundy)',
			'liveTv.recordSettings.newOnly' => 'Pouze nové epizody',
			'liveTv.recordSettings.anyChannel' => 'Nahrávat na jakémkoli kanálu',
			'liveTv.recordSettings.anyTime' => 'Nahrávat v jakýkoli čas',
			'liveTv.recordSettings.skipInLibrary' => 'Přeskočit epizody, které již jsou v knihovně',
			'liveTv.recordSettings.keepUpTo' => 'Počet uchovávaných epizod',
			'liveTv.recordSettings.keepUpToHint' => '0 uchová každou epizodu',
			'liveTv.startingInMinutes' => ({required Object minutes}) => 'Začíná za ${minutes} min',
			'liveTv.dayAtTime' => ({required Object day, required Object time}) => '${day} v ${time}',
			'liveTv.invalidPlaybackData' => ({required Object product}) => '${product} vrátil neplatná data pro přehrávání živé TV',
			'liveTv.failedToStartChannel' => 'Živý kanál se nepodařilo spustit',
			'liveTv.failedToBuildStreamUrl' => 'Adresu URL streamu se nepodařilo sestavit',
			'liveTv.playbackStartFailed' => ({required Object reason}) => 'Kanál se nepodařilo spustit: ${reason}',
			'liveTv.channelSwitchFailed' => ({required Object reason}) => 'Kanál se nepodařilo přepnout: ${reason}',
			'collections.title' => 'Kolekce',
			'collections.collection' => 'Kolekce',
			'collections.empty' => 'Kolekce je prázdná',
			'collections.deleteCollection' => 'Smazat kolekci',
			'collections.deleteConfirm' => ({required Object title}) => 'Smazat „${title}“? Tuto akci nelze vrátit zpět.',
			'collections.deleted' => 'Kolekce byla smazána',
			'collections.deleteFailed' => 'Kolekci se nepodařilo smazat',
			'collections.deleteFailedWithError' => ({required Object error}) => 'Kolekci se nepodařilo smazat: ${error}',
			'collections.selectCollection' => 'Vybrat kolekci',
			'collections.collectionName' => 'Název kolekce',
			'collections.enterCollectionName' => 'Zadejte název kolekce',
			'collections.addedToCollection' => 'Přidáno do kolekce',
			'collections.errorAddingToCollection' => 'Do kolekce se nepodařilo přidat',
			'collections.created' => 'Kolekce byla vytvořena',
			'collections.removeFromCollection' => 'Odebrat z kolekce',
			'collections.removeFromCollectionConfirm' => ({required Object title}) => 'Odebrat „${title}“ z této kolekce?',
			'collections.removedFromCollection' => 'Odebráno z kolekce',
			'collections.removeFromCollectionFailed' => 'Z kolekce se nepodařilo odebrat',
			'collections.removeFromCollectionError' => ({required Object error}) => 'Chyba při odebírání z kolekce: ${error}',
			'collections.searchCollections' => 'Hledat kolekce...',
			'playlists.title' => 'Playlisty',
			'playlists.playlist' => 'Playlist',
			'playlists.noPlaylists' => 'Nebyly nalezeny žádné playlisty',
			'playlists.create' => 'Vytvořit playlist',
			'playlists.playlistName' => 'Název playlistu',
			'playlists.enterPlaylistName' => 'Zadejte název playlistu',
			'playlists.delete' => 'Smazat playlist',
			'playlists.removeItem' => 'Odebrat z playlistu',
			'playlists.smartPlaylist' => 'Chytrý playlist',
			'playlists.itemCount' => ({required Object count}) => 'Položek: ${count}',
			'playlists.oneItem' => '1 položka',
			'playlists.emptyPlaylist' => 'Tento playlist je prázdný',
			'playlists.deleteConfirm' => 'Smazat playlist?',
			'playlists.deleteMessage' => ({required Object name}) => 'Opravdu chcete smazat „${name}“?',
			'playlists.created' => 'Playlist byl vytvořen',
			'playlists.deleted' => 'Playlist byl smazán',
			'playlists.itemAdded' => 'Přidáno do playlistu',
			'playlists.itemRemoved' => 'Odebráno z playlistu',
			'playlists.selectPlaylist' => 'Vybrat playlist',
			'playlists.searchPlaylists' => 'Hledat playlisty...',
			'playlists.errorCreating' => 'Playlist se nepodařilo vytvořit',
			'playlists.errorDeleting' => 'Playlist se nepodařilo smazat',
			'playlists.errorLoading' => 'Playlisty se nepodařilo načíst',
			'playlists.errorAdding' => 'Do playlistu se nepodařilo přidat',
			'playlists.errorReordering' => 'Položku playlistu se nepodařilo přeřadit',
			'playlists.errorRemoving' => 'Z playlistu se nepodařilo odebrat',
			'music.goToAlbum' => 'Přejít na album',
			'music.goToArtist' => 'Přejít na interpreta',
			'music.instantMix' => 'Okamžitý mix',
			'music.playNext' => 'Přehrát jako další',
			'music.addToQueue' => 'Přidat do fronty',
			'music.discNumber' => ({required Object n}) => 'Disk ${n}',
			'music.trackCount' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: '${n} skladba', few: '${n} skladby', many: '${n} skladby', other: '${n} skladeb', ), 
			'music.nowPlaying' => 'Právě hraje',
			'music.playingFrom' => ({required Object title}) => 'Přehrává se z: ${title}',
			'music.queue' => 'Fronta',
			'music.clearQueue' => 'Vymazat frontu',
			'music.lyrics' => 'Texty písní',
			'music.noLyrics' => 'Text písně není k dispozici',
			'music.sleepTimer' => 'Časovač vypnutí',
			'music.sleepTimerEndOfTrack' => 'Konec skladby',
			'music.sleepTimerMinutes' => ({required Object n}) => '${n} min',
			'music.stopPlayback' => 'Zastavit přehrávání',
			'music.previousTrack' => 'Předchozí skladba',
			'music.nextTrack' => 'Další skladba',
			'music.repeat' => 'Opakovat',
			'music.repeatAll' => 'Opakovat vše',
			'music.repeatOne' => 'Opakovat jednu',
			'music.instantMixNoServer' => 'Pro okamžitý mix není dostupný žádný server',
			'music.instantMixFailed' => 'Okamžitý mix se nepodařilo načíst',
			'music.instantMixEmpty' => 'Okamžitý mix neobsahoval žádné skladby',
			'music.noAudioUrl' => ({required Object track}) => 'Pro skladbu ${track} není dostupná žádná adresa URL zvuku',
			'music.discography.singlesAndEps' => 'Singly a EP',
			'music.discography.live' => 'Živá alba',
			'music.discography.compilations' => 'Kompilace',
			'watchTogether.title' => 'Společné sledování',
			'watchTogether.description' => 'Sledujte obsah synchronizovaně s přáteli a rodinou',
			'watchTogether.createRoom' => 'Vytvořit místnost',
			'watchTogether.creatingRoom' => 'Vytváření místnosti...',
			'watchTogether.joinRoom' => 'Připojit se k místnosti',
			'watchTogether.joiningRoom' => 'Připojování k místnosti...',
			'watchTogether.connecting' => 'Připojování...',
			'watchTogether.relayPublic' => 'Místnosti používají veřejná relay Open Watch Party.',
			'watchTogether.relayCustom' => ({required Object url}) => 'Místnosti používají vaše relay na ${url}.',
			'watchTogether.recentRooms' => 'Nedávné místnosti',
			'watchTogether.roomActions' => 'Akce místnosti',
			'watchTogether.renameRoom' => 'Přejmenovat místnost',
			'watchTogether.removeRoom' => 'Odebrat',
			'watchTogether.enterRoomCode' => 'Zadejte šestimístný kód od hostitele.',
			'watchTogether.roomCode' => 'Kód místnosti',
			'watchTogether.paste' => 'Vložit',
			'watchTogether.noCodeInClipboard' => 'Schránka neobsahuje kód místnosti',
			'watchTogether.copyCode' => 'Kopírovat kód',
			'watchTogether.codeCopied' => 'Kód místnosti byl zkopírován',
			'watchTogether.shareInvite' => 'Sdílet pozvánku',
			'watchTogether.inviteCopied' => 'Pozvánka byla zkopírována. Vložte ji do zprávy.',
			'watchTogether.inviteMessage' => ({required Object code}) => 'Připojte se k mé místnosti Společného sledování v Plezy: otevřete Společné sledování, zvolte Připojit se k místnosti a zadejte ${code}.',
			'watchTogether.openSessionControls' => 'Otevřít ovládání relace Společného sledování',
			'watchTogether.reconnecting' => 'Opětovné připojování...',
			'watchTogether.reconnectingDescription' => 'Připojení bylo přerušeno. K místnosti se znovu připojíte automaticky.',
			'watchTogether.connected' => 'Připojeno',
			'watchTogether.disconnected' => 'Odpojeno',
			'watchTogether.youAreHost' => 'Jste hostitel',
			'watchTogether.hostedBy' => ({required Object name}) => 'Hostitel: ${name}',
			'watchTogether.hostControlsPlayback' => 'Přehrávání ovládá hostitel',
			'watchTogether.anyoneCanControl' => 'Přehrávání může ovládat kdokoli',
			'watchTogether.roomLocked' => 'Místnost je zamčená',
			'watchTogether.nowPlaying' => 'Právě se přehrává',
			'watchTogether.nothingPlaying' => 'Nic se nepřehrává',
			'watchTogether.nothingPlayingHost' => 'Přehrajte cokoli z libovolné knihovny a sdílejte to s místností.',
			'watchTogether.nothingPlayingGuest' => 'Když hostitel něco přehraje, otevře se to zde.',
			'watchTogether.notShareable' => 'Toto video nemá shodu v katalogu, takže jej mohou přehrát jen lidé s přístupem ke stejnému serveru.',
			'watchTogether.searching' => 'Hledání tohoto videa ve vašich knihovnách...',
			'watchTogether.yourCopy' => 'Vaše kopie',
			'watchTogether.sharingYourCopy' => 'Sdílíte svou kopii',
			'watchTogether.playingOtherLength' => ({required Object difference}) => 'Přehrává se vaše kopie, ${difference}',
			'watchTogether.mismatchTitle' => 'Vaše kopie má jinou délku',
			'watchTogether.mismatchDescription' => ({required Object difference}) => 'Vaše nejbližší kopie je ${difference} než video v místnosti. Může jít o jiný střih nebo verzi.',
			'watchTogether.playAnyway' => 'Přesto přehrát',
			'watchTogether.chooseAnotherCopy' => 'Vybrat jinou kopii',
			'watchTogether.dontPlay' => 'Nepřehrávat',
			'watchTogether.unavailableTitle' => 'Toto video nemáte',
			'watchTogether.unavailableDescription' => 'Plezy je ve vašich knihovnách nenašlo. Vyberte kopii sami nebo hledejte znovu.',
			'watchTogether.chooseCopy' => 'Vybrat kopii',
			'watchTogether.searchAgain' => 'Hledat znovu',
			'watchTogether.noCandidates' => 'Ve vašich knihovnách nebyly nalezeny žádné kopie.',
			'watchTogether.choiceFailed' => 'Tuto kopii se nepodařilo přehrát pro místnost',
			'watchTogether.lengthLonger' => ({required Object duration}) => 'o ${duration} delší',
			'watchTogether.lengthShorter' => ({required Object duration}) => 'o ${duration} kratší',
			'watchTogether.lengthSame' => 'Stejná délka',
			'watchTogether.lengthUnknown' => 'Neznámá délka',
			'watchTogether.joinCurrentPlayback' => 'Připojit se k aktuálnímu přehrávání',
			'watchTogether.joinCurrentPlaybackDescription' => 'Vrátíte se k tomu, co hostitel právě sleduje',
			'watchTogether.stopMedia' => 'Zastavit video pro všechny',
			'watchTogether.syncOffset' => 'Posun synchronizace',
			'watchTogether.syncOffsetDescription' => 'Posuňte své video, pokud předbíhá nebo zaostává za místností.',
			'watchTogether.offsetHint' => ({required Object difference}) => 'Vaše kopie je ${difference} než video v místnosti.',
			'watchTogether.applyDifference' => ({required Object offset}) => 'Použít ${offset}',
			'watchTogether.offsetMinusSecond' => '−1 s',
			'watchTogether.offsetMinusTenth' => '−100 ms',
			'watchTogether.offsetPlusTenth' => '+100 ms',
			'watchTogether.offsetPlusSecond' => '+1 s',
			'watchTogether.participants' => 'Účastníci',
			'watchTogether.participantCount' => ({required num n}) => (_root.$meta.cardinalResolver ?? PluralResolvers.cardinal('cs'))(n, one: '${n} účastník', few: '${n} účastníci', many: '${n} účastníka', other: '${n} účastníků', ), 
			'watchTogether.hostBadge' => 'HOSTITEL',
			'watchTogether.nameYou' => ({required Object name}) => '${name} (vy)',
			'watchTogether.playerIdle' => 'Nečinný',
			'watchTogether.playerLoading' => 'Načítání',
			'watchTogether.playerReady' => 'Připraven',
			'watchTogether.playerBuffering' => 'Ukládání do vyrovnávací paměti',
			'watchTogether.matchSearching' => 'Hledání',
			'watchTogether.matchMatched' => 'Má video',
			'watchTogether.matchMismatched' => 'Jiná délka',
			'watchTogether.matchUnavailable' => 'Nemá video',
			'watchTogether.participantOffset' => ({required Object offset}) => 'Posun ${offset}',
			'watchTogether.makeHost' => 'Nastavit jako hostitele',
			'watchTogether.makeHostQuestion' => 'Předat roli hostitele?',
			'watchTogether.makeHostConfirm' => ({required Object name}) => 'Uživatel ${name} bude ovládat přehrávání a řídit relaci pro všechny.',
			'watchTogether.transfer' => 'Předat',
			'watchTogether.removeParticipant' => 'Odebrat z místnosti',
			'watchTogether.removeParticipantQuestion' => ({required Object name}) => 'Odebrat uživatele ${name}?',
			'watchTogether.removeParticipantConfirm' => ({required Object name}) => 'Uživatel ${name} opustí místnost. Pokud místnost nezamknete, může se znovu připojit pomocí kódu.',
			'watchTogether.remove' => 'Odebrat',
			'watchTogether.roomSettings' => 'Nastavení místnosti',
			'watchTogether.letEveryoneControl' => 'Nechat přehrávání ovládat všechny',
			'watchTogether.lockRoom' => 'Zamknout místnost',
			'watchTogether.lockRoomDescription' => 'Nikdo další se nemůže připojit',
			'watchTogether.leaveRoom' => 'Opustit místnost',
			'watchTogether.leaveRoomQuestion' => 'Opustit místnost?',
			'watchTogether.leaveRoomConfirm' => 'Můžete se znovu připojit pomocí kódu místnosti.',
			'watchTogether.leave' => 'Opustit',
			'watchTogether.endRoom' => 'Ukončit místnost',
			'watchTogether.endRoomQuestion' => 'Ukončit místnost?',
			'watchTogether.endRoomConfirm' => 'Tím se místnost ukončí pro všechny.',
			'watchTogether.end' => 'Ukončit',
			'watchTogether.playBlockedTitle' => 'Přehrávání se nespustilo',
			'watchTogether.playBlockedDescription' => 'Stisknutím přehrávání začněte sledovat s místností.',
			'watchTogether.notices.pressedPlay' => ({required Object name}) => 'Uživatel ${name} stiskl přehrávání',
			'watchTogether.notices.playbackStarted' => 'Přehrávání bylo spuštěno',
			'watchTogether.notices.paused' => ({required Object name}) => 'Uživatel ${name} pozastavil přehrávání',
			'watchTogether.notices.playbackPaused' => 'Přehrávání bylo pozastaveno',
			'watchTogether.notices.jumpedTo' => ({required Object name, required Object position}) => 'Uživatel ${name} přeskočil na ${position}',
			'watchTogether.notices.roomJumpedTo' => ({required Object position}) => 'Přeskočeno na ${position}',
			'watchTogether.notices.changedSpeed' => ({required Object name, required Object speed}) => 'Uživatel ${name} nastavil rychlost na ${speed}',
			'watchTogether.notices.speedChanged' => ({required Object speed}) => 'Rychlost nastavena na ${speed}',
			'watchTogether.notices.startedMedia' => ({required Object name, required Object title}) => 'Uživatel ${name} spustil ${title}',
			'watchTogether.notices.mediaStarted' => ({required Object title}) => 'Právě se přehrává ${title}',
			'watchTogether.notices.stoppedMedia' => ({required Object name}) => 'Uživatel ${name} zastavil video',
			'watchTogether.notices.mediaStopped' => 'Video bylo zastaveno',
			'watchTogether.notices.waitingFor' => ({required Object name}) => 'Čeká se na uživatele ${name}...',
			'watchTogether.notices.waitingForSomeone' => 'Čeká se, až někdo dožene ostatní...',
			'watchTogether.notices.finished' => 'Dokončeno',
			'watchTogether.notices.hostChangedTo' => ({required Object name}) => 'Hostitelem je nyní ${name}',
			'watchTogether.notices.youAreNowHost' => 'Nyní jste hostitel',
			'watchTogether.notices.joined' => ({required Object name}) => 'Uživatel ${name} se připojil',
			'watchTogether.notices.left' => ({required Object name}) => 'Uživatel ${name} odešel',
			'watchTogether.notices.controlRefused' => 'Přehrávání může ovládat pouze hostitel',
			'watchTogether.notices.searchFailed' => 'Některé servery se nepodařilo prohledat kvůli videu z místnosti',
			'watchTogether.notices.playBlocked' => 'Stisknutím přehrávání spustíte',
			'watchTogether.notices.shareFailed' => 'Toto video se nepodařilo sdílet s místností',
			'watchTogether.notices.downloadNotShared' => 'Stažené položky se s místností nesdílejí, dokud je jejich server offline',
			'watchTogether.notices.openFailed' => 'Video z místnosti se nepodařilo otevřít',
			'watchTogether.ended.ended' => 'Hostitel ukončil místnost',
			'watchTogether.ended.kicked' => 'Byli jste odebráni z místnosti',
			'watchTogether.ended.expired' => 'Platnost místnosti vypršela',
			'watchTogether.ended.replaced' => 'K této místnosti jste se připojili na jiném zařízení',
			'watchTogether.ended.lost' => 'Připojení k místnosti bylo ztraceno',
			'watchTogether.errors.invalidCode' => 'To není kód místnosti. Kódy mají 6 písmen a číslic, bez 0, 1, I, L a O.',
			'watchTogether.errors.roomNotFound' => 'Žádná místnost s tímto kódem neexistuje. Možná už skončila.',
			'watchTogether.errors.roomFull' => 'Tato místnost je plná.',
			'watchTogether.errors.roomLocked' => 'Hostitel tuto místnost zamkl.',
			'watchTogether.errors.relayFull' => 'Společné sledování je teď vytížené. Zkuste to později.',
			'watchTogether.errors.unreachable' => 'Relay Společného sledování se nepodařilo kontaktovat. Zkontrolujte připojení.',
			'watchTogether.errors.rateLimited' => 'Příliš mnoho pokusů. Chvíli počkejte a zkuste to znovu.',
			'watchTogether.errors.clientBlocked' => 'Tato verze Plezy nemůže relay používat. Aktualizujte aplikaci.',
			'watchTogether.errors.forbidden' => 'To může udělat pouze hostitel.',
			'watchTogether.errors.notInRoom' => 'Nejste v žádné místnosti.',
			'watchTogether.errors.alreadyInRoom' => 'V místnosti již jste.',
			'watchTogether.errors.resumeFailed' => 'K místnosti se nepodařilo znovu připojit.',
			'watchTogether.errors.unsupported' => 'Relay to nepodporuje.',
			'watchTogether.errors.generic' => 'Něco se pokazilo. Zkuste to znovu.',
			'watchTogether.untitledEpisode' => ({required Object number}) => 'Epizoda ${number}',
			'downloads.title' => 'Stažené',
			'downloads.manage' => 'Spravovat',
			'downloads.tvShows' => 'Seriály',
			'downloads.movies' => 'Filmy',
			'downloads.music' => 'Hudba',
			'downloads.tracksQueued' => ({required Object count}) => 'Skladeb ve frontě ke stažení: ${count}',
			'downloads.noDownloads' => 'Zatím žádná stažení',
			'downloads.noDownloadsDescription' => 'Stažený obsah se zde zobrazí pro sledování offline',
			'downloads.downloadNow' => 'Stáhnout',
			'downloads.deleteDownload' => 'Smazat stažení',
			'downloads.retryDownload' => 'Zkusit stažení znovu',
			'downloads.downloadQueued' => 'Stažení bylo zařazeno do fronty',
			'downloads.downloadResumed' => 'Stahování bylo obnoveno',
			'downloads.serverErrorBitrate' => 'Chyba serveru: soubor může překračovat limit datového toku pro vzdálený přístup',
			'downloads.storageFull' => 'Stahování bylo zastaveno na ochranu dostupného úložiště. Uvolněte místo nebo zvolte jiné umístění stahování a zkuste to znovu.',
			'downloads.storageUnavailable' => 'Stahování bylo zastaveno, protože se nepodařilo zkontrolovat dostupné úložiště. Zkontrolujte umístění stahování a zkuste to znovu.',
			'downloads.episodesQueued' => ({required Object count}) => 'Epizod ve frontě ke stažení: ${count}',
			'downloads.downloadDeleted' => 'Stažení bylo smazáno',
			'downloads.deleteConfirm' => ({required Object title}) => 'Smazat „${title}“ z tohoto zařízení?',
			'downloads.deleteCollectionDownloads' => 'Smazat stažené položky',
			'downloads.deleteCollectionDownloadsConfirm' => ({required Object title}) => 'Smazat všechna stažení z „${title}“ z tohoto zařízení?',
			'downloads.collectionDownloadsDeleted' => 'Stažené položky byly smazány',
			'downloads.cancelledDownloadTitle' => 'Zrušené stahování',
			'downloads.cancelledDownloadMessage' => 'Toto stahování bylo zrušeno. Co chcete udělat?',
			'downloads.allEpisodesAlreadyDownloaded' => 'Všechny epizody jsou již staženy',
			'downloads.resumeDownload' => 'Obnovit stahování',
			'downloads.cancelledDownload' => 'Zrušené stahování',
			'downloads.syncingFile' => ({required Object file, required Object status}) => '${file} (synchronizace: ${status})',
			'downloads.downloadedFileClickToComplete' => ({required Object file}) => 'Staženo: ${file} – klepnutím dokončíte',
			'downloads.partialDownloadClickToComplete' => 'Částečně staženo – klepnutím dokončíte',
			'downloads.deleting' => 'Mazání...',
			'downloads.deletingWithProgress' => ({required Object title, required Object current, required Object total}) => 'Mazání: ${title}... (${current} z ${total})',
			'downloads.queuedTooltip' => 'Ve frontě',
			'downloads.queuedFilesTooltip' => ({required Object files}) => 'Ve frontě: ${files}',
			'downloads.downloadingTooltip' => 'Stahování...',
			'downloads.downloadingFilesTooltip' => ({required Object files}) => 'Stahování: ${files}',
			'downloads.noDownloadsTree' => 'Žádná stažení',
			'downloads.pauseAll' => 'Pozastavit vše',
			'downloads.resumeAll' => 'Obnovit vše',
			'downloads.retryAll' => 'Zkusit vše znovu',
			'downloads.retryFailed' => 'Zkusit neúspěšná stažení znovu',
			'downloads.deleteAll' => 'Smazat vše',
			'downloads.selectVersion' => 'Vybrat verzi',
			'downloads.allEpisodes' => 'Všechny epizody',
			'downloads.unwatchedOnly' => 'Pouze nezhlédnuté',
			'downloads.nextNUnwatched' => ({required Object count}) => 'Dalších nezhlédnutých: ${count}',
			'downloads.customAmount' => 'Vlastní počet...',
			'downloads.includeSpecials' => 'Zahrnout speciály',
			'downloads.howManyEpisodes' => 'Kolik epizod?',
			'downloads.invalidEpisodeCount' => 'Zadejte platný počet epizod.',
			'downloads.keepSynced' => 'Udržovat synchronizované',
			'downloads.downloadOnce' => 'Stáhnout jednou',
			'downloads.keepNUnwatched' => ({required Object count}) => 'Ponechat nezhlédnutých: ${count}',
			'downloads.editSyncRule' => 'Upravit pravidlo synchronizace',
			'downloads.removeSyncRule' => 'Odebrat pravidlo synchronizace',
			'downloads.removeSyncRuleConfirm' => ({required Object title}) => 'Přestat synchronizovat „${title}“? Stažené epizody zůstanou zachovány.',
			'downloads.removeListSyncRuleConfirm' => ({required Object title}) => 'Přestat synchronizovat „${title}“?',
			'downloads.deleteSyncRuleDownloads' => 'Smazat také související stažené položky',
			'downloads.deleteSyncRuleDownloadsDescription' => 'Stažené položky používané jiným pravidlem synchronizace nebo profilem zůstanou zachovány.',
			'downloads.syncRuleCreated' => ({required Object count}) => 'Pravidlo synchronizace bylo vytvořeno — zachová se nezhlédnutých epizod: ${count}',
			'downloads.syncRuleUpdated' => 'Pravidlo synchronizace bylo aktualizováno',
			'downloads.syncRuleRemoved' => 'Pravidlo synchronizace bylo odebráno',
			'downloads.syncRuleAndDownloadsRemoved' => 'Pravidlo synchronizace a související stažené položky byly odebrány',
			'downloads.syncRuleCleanupBusy' => 'Pravidla synchronizace se právě aktualizují. Zkuste to za chvíli znovu.',
			'downloads.syncRuleCleanupUnavailable' => 'Související stažené položky se nepodařilo bezpečně určit. Znovu připojte server a zkuste to znovu, nebo odeberte pravidlo bez mazání stažených položek.',
			'downloads.syncedNewEpisodes' => ({required Object count, required Object title}) => 'Synchronizováno nových epizod: ${count} (${title})',
			'downloads.activeSyncRules' => 'Pravidla synchronizace',
			'downloads.noSyncRules' => 'Žádná pravidla synchronizace',
			'downloads.manageSyncRule' => 'Spravovat synchronizaci',
			'downloads.editEpisodeCount' => 'Počet epizod',
			'downloads.editSyncFilter' => 'Filtr synchronizace',
			'downloads.syncAllItems' => 'Synchronizují se všechny položky',
			'downloads.syncUnwatchedItems' => 'Synchronizují se nezhlédnuté položky',
			'downloads.syncRuleServerContext' => ({required Object server, required Object status}) => 'Server: ${server} • ${status}',
			'downloads.syncRuleAvailable' => 'Dostupné',
			'downloads.syncRuleOffline' => 'Offline',
			'downloads.syncRuleSignInRequired' => 'Vyžaduje přihlášení',
			'downloads.syncRuleAccessDenied' => 'Přístup odepřen',
			'downloads.syncRuleNotAvailableForProfile' => 'Pro aktuální profil není dostupné',
			'downloads.syncRuleUnknownServer' => 'Neznámý server',
			'downloads.syncRuleListCreated' => 'Pravidlo synchronizace bylo vytvořeno',
			'downloads.backgroundWarning.bannerBlocked' => 'Stahování se zastaví, jakmile opustíte aplikaci',
			'downloads.backgroundWarning.bannerDegraded' => 'Stahování na pozadí může být omezeno',
			'downloads.backgroundWarning.bannerAction' => 'Podrobnosti',
			'downloads.backgroundWarning.sheetTitle' => 'Stahování na pozadí je blokováno',
			'downloads.backgroundWarning.sheetTitleDegraded' => 'Stahování na pozadí může být omezeno',
			'downloads.backgroundWarning.sheetIntro' => 'Android brání Plezy ve spolehlivém stahování na pozadí.',
			'downloads.backgroundWarning.sheetIntroDegraded' => 'Vaše zařízení omezuje, kdy může Plezy stahovat na pozadí.',
			'downloads.backgroundWarning.reasonBackgroundRestricted' => 'Využití Plezy na pozadí je omezeno. Nastavte jeho využití baterie nebo pozadí na „Bez omezení“.',
			'downloads.backgroundWarning.reasonStandbyRestricted' => 'Android přepnul Plezy do omezeného pohotovostního stavu. Nastavte jeho využití baterie na „Bez omezení“.',
			'downloads.backgroundWarning.reasonDownloadChannelBlocked' => 'Oznámení o stahování jsou vypnutá, takže průběh a ovládací prvky nemusí být dostupné.',
			'downloads.backgroundWarning.reasonNotificationsDisabled' => 'Oznámení jsou vypnutá. V Androidu 13 nebo novějším jsou pro dlouhá stahování na pozadí nutná.',
			'downloads.backgroundWarning.reasonDataSaver' => 'Spořič dat je zapnutý, což blokuje stahování na pozadí přes mobilní data. Přes Wi-Fi by stahování mělo stále fungovat.',
			'downloads.backgroundWarning.reasonOemUnknown' => 'Stahování se opakovaně zastavilo, když bylo Plezy na pozadí. Zkontrolujte nastavení baterie nebo využití pozadí pro Plezy.',
			'downloads.backgroundWarning.openSettings' => 'Otevřít nastavení',
			'downloads.backgroundWarning.stillNotWorking' => 'Nápověda pro vaše zařízení',
			'downloads.backgroundWarning.stillNotWorkingDescription' => 'Postupy pro vaše zařízení najdete zde. Pokud potíže přetrvávají, odešlete protokol z Nastavení › Zobrazit protokoly.',
			'downloads.backgroundWarning.dialogTitle' => 'Stahování se nemusí dokončit',
			'downloads.backgroundWarning.dialogDownloadAnyway' => 'Přesto stáhnout',
			'downloads.backgroundWarning.dialogFixFirst' => 'Nejprve to opravit',
			'downloads.backgroundWarning.statusTile' => 'Stahování na pozadí',
			'downloads.backgroundWarning.statusOk' => 'Může běžet na pozadí',
			'downloads.backgroundWarning.statusBlocked' => 'Blokováno nastavením systému',
			'downloads.backgroundWarning.statusDegraded' => 'Omezeno nastavením systému',
			'downloads.backgroundWarning.statusUnknown' => 'Zatím nezkontrolováno',
			'downloads.backgroundWarning.settingsUnavailable' => 'Nastavení systému se na tomto zařízení nepodařilo otevřít',
			'downloads.backgroundWarning.linkUnavailable' => 'Web dontkillmyapp.com se na tomto zařízení nepodařilo otevřít',
			'downloads.options' => 'Možnosti stažených položek',
			'downloads.groupings.library' => 'Knihovna',
			'downloads.groupings.collections' => 'Kolekce',
			'downloads.unknownLibrary' => 'Neznámá knihovna',
			'downloads.unknownShow' => 'Neznámý seriál',
			'downloads.unknownSeason' => 'Neznámá sezóna',
			'downloads.unknownAlbum' => 'Neznámé album',
			'downloads.completedOfTotal' => ({required Object completed, required Object total}) => 'Dokončeno: ${completed}/${total}',
			'downloads.errorFileNotFound' => 'Soubor nenalezen (404)',
			'downloads.errorDownloadNotAllowed' => 'Server stažení nepovolil (403)',
			'downloads.errorDownloadFailed' => 'Stahování se nezdařilo',
			'downloads.errorDownloadFailedWithReason' => ({required Object reason}) => 'Stahování se nezdařilo: ${reason}',
			'downloads.errorHttpStatus' => ({required Object status}) => 'Stahování se nezdařilo (HTTP ${status})',
			'downloads.errorPostProcessing' => ({required Object reason}) => 'Následné zpracování se nezdařilo: ${reason}',
			'downloads.reasonFileNotSaved' => 'soubor se nepodařilo uložit na tomto zařízení',
			'downloads.reasonCannotResume' => 'částečné stahování se nepodařilo obnovit',
			'downloads.reasonDeviceStorageFull' => 'na tomto zařízení došlo místo v úložišti',
			'downloads.notificationDownloading' => 'Stahování...',
			'downloads.notificationComplete' => 'Stahování dokončeno',
			'downloads.notificationPaused' => 'Stahování pozastaveno',
			'shaders.title' => 'Shadery',
			'shaders.noShaderDescription' => 'Bez vylepšení videa',
			'shaders.nvscalerDescription' => 'Škálování obrazu NVIDIA pro ostřejší video',
			'shaders.artcnnVariantNeutral' => 'Neutrální',
			'shaders.artcnnVariantDenoise' => 'Redukce šumu',
			'shaders.artcnnVariantDenoiseSharpen' => 'Redukce šumu + doostření',
			'shaders.qualityFast' => 'Rychlá',
			'shaders.qualityHQ' => 'Vysoká kvalita',
			'shaders.mode' => 'Režim',
			'shaders.importShader' => 'Importovat shader',
			'shaders.customShaderDescription' => 'Vlastní shader GLSL',
			'shaders.shaderImported' => 'Shader byl importován',
			'shaders.shaderImportFailed' => 'Shader se nepodařilo importovat',
			'shaders.deleteShader' => 'Smazat shader',
			'shaders.deleteShaderConfirm' => ({required Object name}) => 'Smazat „${name}“?',
			'companionRemote.title' => 'Vzdálený ovladač',
			'companionRemote.connectedTo' => ({required Object name}) => 'Připojeno k zařízení ${name}',
			'companionRemote.unknownDevice' => 'Neznámé zařízení',
			'companionRemote.session.startingServer' => 'Spouštění vzdáleného serveru...',
			'companionRemote.session.hostAddress' => 'Adresa hostitele',
			'companionRemote.session.connected' => 'Připojeno',
			'companionRemote.session.serverRunning' => 'Vzdálený server je aktivní',
			'companionRemote.session.serverStopped' => 'Vzdálený server je zastaven',
			'companionRemote.session.serverRunningDescription' => 'Mobilní zařízení ve vaší síti se mohou k této aplikaci připojit',
			'companionRemote.session.serverStoppedDescription' => 'Spusťte server, aby se mohla připojit mobilní zařízení',
			'companionRemote.session.usePhoneToControl' => 'Tuto aplikaci ovládejte mobilním zařízením',
			'companionRemote.session.startServer' => 'Spustit server',
			'companionRemote.session.stopServer' => 'Zastavit server',
			'companionRemote.session.minimize' => 'Minimalizovat',
			'companionRemote.session.manualAddressHint' => 'Adresa pro ruční připojení:',
			'companionRemote.pairing.discoveryDescription' => 'Zařízení s Plezy a stejným účtem Plex se zobrazí zde',
			'companionRemote.pairing.hostAddressHint' => '192.168.1.100:48632',
			'companionRemote.pairing.connecting' => 'Připojování...',
			'companionRemote.pairing.searchingForDevices' => 'Hledání zařízení...',
			'companionRemote.pairing.noDevicesFound' => 'Ve vaší síti nebyla nalezena žádná zařízení',
			'companionRemote.pairing.noDevicesHint' => 'Otevřete Plezy na počítači a použijte stejnou síť Wi-Fi',
			'companionRemote.pairing.availableDevices' => 'Dostupná zařízení',
			'companionRemote.pairing.manualConnection' => 'Ruční připojení',
			'companionRemote.pairing.cryptoInitFailed' => 'Zabezpečené připojení se nepodařilo spustit. Nejprve se přihlaste k Plexu.',
			'companionRemote.pairing.validationHostRequired' => 'Zadejte prosím adresu hostitele',
			'companionRemote.pairing.validationHostFormat' => 'Formát musí být IP:port (např. 192.168.1.100:48632)',
			'companionRemote.pairing.connectionTimedOut' => 'Vypršel časový limit připojení. Použijte na obou zařízeních stejnou síť.',
			'companionRemote.pairing.sessionNotFound' => 'Zařízení nebylo nalezeno. Ujistěte se, že na hostiteli běží Plezy.',
			'companionRemote.pairing.authFailed' => 'Ověření se nezdařilo. Obě zařízení musí mít stejný účet Plex.',
			'companionRemote.pairing.failedToConnect' => ({required Object error}) => 'Připojení se nezdařilo: ${error}',
			'companionRemote.remote.disconnectConfirm' => 'Chcete se odpojit od vzdálené relace?',
			'companionRemote.remote.reconnecting' => 'Opětovné připojování...',
			'companionRemote.remote.attemptOf' => ({required Object current}) => 'Pokus ${current} z 5',
			'companionRemote.remote.retryNow' => 'Zkusit hned',
			'companionRemote.remote.tabRemote' => 'Ovladač',
			'companionRemote.remote.tabPlay' => 'Přehrát',
			'companionRemote.remote.tabMore' => 'Více',
			'companionRemote.remote.menu' => 'Nabídka',
			'companionRemote.remote.tabNavigation' => 'Navigace po kartách',
			'companionRemote.remote.tabDiscover' => 'Objevovat',
			'companionRemote.remote.tabLibraries' => 'Knihovny',
			'companionRemote.remote.tabSearch' => 'Hledat',
			'companionRemote.remote.tabDownloads' => 'Stažené',
			'companionRemote.remote.tabSettings' => 'Nastavení',
			'companionRemote.remote.previous' => 'Předchozí',
			'companionRemote.remote.playPause' => 'Přehrát/Pozastavit',
			'companionRemote.remote.next' => 'Další',
			'companionRemote.remote.seekBack' => 'Zpět',
			'companionRemote.remote.stop' => 'Stop',
			'companionRemote.remote.seekForward' => 'Vpřed',
			'companionRemote.remote.volume' => 'Hlasitost',
			'companionRemote.remote.volumeDown' => 'Ztišit',
			'companionRemote.remote.volumeUp' => 'Zesílit',
			'companionRemote.remote.fullscreen' => 'Celá obrazovka',
			'companionRemote.remote.subtitles' => 'Titulky',
			'companionRemote.remote.audio' => 'Zvuk',
			'companionRemote.remote.searchHint' => 'Hledat na počítači...',
			'companionRemote.errors.noNetworkInterface' => 'Nebylo nalezeno žádné síťové rozhraní',
			'companionRemote.errors.authenticationFailed' => 'Ověření se nezdařilo',
			'companionRemote.errors.serverStartFailed' => ({required Object error}) => 'Vzdálený server se nepodařilo spustit: ${error}',
			'companionRemote.errors.commandFailed' => ({required Object error}) => 'Vzdálený příkaz se nepodařilo odeslat: ${error}',
			'companionRemote.errors.joinTimedOut' => 'Vypršel časový limit připojení k relaci',
			'companionRemote.errors.failedToConnectAnyAddress' => 'Nepodařilo se připojit k žádné adrese',
			'companionRemote.errors.connectionLostAfterAttempts' => ({required Object attempts}) => 'Připojení bylo ztraceno po ${attempts} pokusech',
			'companionRemote.errors.connectionLost' => 'Připojení bylo ztraceno',
			'companionRemote.closedBeforeAuth' => 'Připojení bylo ukončeno před ověřením',
			'videoSettings.playbackSpeed' => 'Rychlost přehrávání',
			'videoSettings.normalSpeed' => 'Normální',
			'videoSettings.sleepTimerActive' => ({required Object duration}) => 'Aktivní (${duration})',
			'videoSettings.zoom' => 'Přiblížení',
			'videoSettings.sleepTimer' => 'Časovač vypnutí',
			'videoSettings.audioSync' => 'Synchronizace zvuku',
			'videoSettings.subtitleSync' => 'Synchronizace titulků',
			'videoSettings.hdr' => 'HDR',
			'videoSettings.hdrUnsupported' => 'HDR zde není dostupné — tento desktopový kompozitor nebo video výstup jej nepřenese.',
			'videoSettings.hdrToneMapping' => 'Mapování tónů HDR',
			'videoSettings.hdrToneMappingCompositor' => 'Kompozitor',
			'videoSettings.hdrToneMappingCompositorDescription' => 'Předá metadata HDR zdroje dál a mapování nechá na desktopovém kompozitoru.',
			'videoSettings.hdrToneMappingPlayer' => 'Přehrávač',
			'videoSettings.hdrToneMappingPlayerDescription' => 'Mapuje na špičkový jas displeje v přehrávači a výsledek sdělí kompozitoru.',
			'videoSettings.hdrToneMappingFailed' => 'Mapování tónů HDR se nepodařilo změnit — dosavadní režim zůstává aktivní.',
			'videoSettings.audioOutput' => 'Zvukový výstup',
			'videoSettings.performanceOverlay' => 'Výkonnostní překryv',
			'videoSettings.audioOutputDolbyAtmos' => 'Dolby Atmos',
			'videoSettings.audioOutputDolbyAudio' => 'Dolby Audio',
			'videoSettings.audioOutputSurround' => 'Surround',
			'videoSettings.audioOutputSpatial' => 'Prostorový zvuk',
			'videoSettings.audioOutputStereo' => 'Stereo',
			'videoSettings.audioNormalization' => 'Normalizovat hlasitost',
			'videoSettings.audioNormalizationDisablesPassthrough' => 'Dekóduje zvuk do PCM; při zapnutí je průchozí zvuk vypnutý',
			'performanceOverlay.color' => 'Barva',
			'performanceOverlay.performance' => 'Výkon',
			'performanceOverlay.buffer' => 'Vyrovnávací paměť',
			'performanceOverlay.app' => 'Aplikace',
			'performanceOverlay.decoder' => 'Dekodér',
			'performanceOverlay.rawDecoder' => 'Surový dekodér',
			'performanceOverlay.tunneling' => 'Tunelování',
			'performanceOverlay.passthrough' => 'Průchozí zvuk',
			'performanceOverlay.aspect' => 'Poměr stran',
			'performanceOverlay.rotation' => 'Rotace',
			'performanceOverlay.dvSource' => 'Zdroj DV',
			'performanceOverlay.dvPath' => 'Cesta DV',
			'performanceOverlay.dvRouteDecoder' => 'Dekodér Dolby Vision',
			'performanceOverlay.dvRouteDecoderP81' => 'Dekodér Dolby Vision (P7→8.1)',
			'performanceOverlay.dvRouteBaseLayer' => 'Základní vrstva',
			'performanceOverlay.dvRouteBaseLayerHdr10' => 'Základní vrstva HDR10',
			'performanceOverlay.dvRouteBaseLayerHlg' => 'Základní vrstva HLG',
			'performanceOverlay.dvRouteBaseLayerSdr' => 'Základní vrstva SDR',
			'performanceOverlay.dvRouteReshaped' => 'RPU přetvarováno (gpu-next)',
			'performanceOverlay.p7Conversion' => 'Převod P7',
			'performanceOverlay.sampleRate' => 'Vzorkovací frekvence',
			'performanceOverlay.pixelFormat' => 'Form. pixelů',
			'performanceOverlay.hwFormat' => 'Form. HW',
			'performanceOverlay.matrix' => 'Matice',
			'performanceOverlay.primaries' => 'Primárky',
			'performanceOverlay.transfer' => 'Přenos',
			'performanceOverlay.renderFps' => 'Render FPS',
			'performanceOverlay.displayFps' => 'FPS displeje',
			'performanceOverlay.avSync' => 'Synchronizace A/V',
			'performanceOverlay.dropped' => 'Zahozeno',
			'performanceOverlay.dvRpus' => 'DV RPU',
			'performanceOverlay.dvRpuAverage' => 'Prům. DV RPU',
			'performanceOverlay.dvSampleAverage' => 'Prům. vzorek DV',
			'performanceOverlay.maxLuma' => 'Max. luma',
			'performanceOverlay.minLuma' => 'Min. luma',
			'performanceOverlay.maxCll' => 'MaxCLL',
			'performanceOverlay.maxFall' => 'MaxFALL',
			'performanceOverlay.cacheUsed' => 'Využitá mezipaměť',
			'performanceOverlay.cacheLimit' => 'Limit mezipaměti',
			'performanceOverlay.speed' => 'Rychlost',
			'performanceOverlay.player' => 'Přehrávač',
			_ => null,
		} ?? switch (path) {
			'performanceOverlay.playMethod' => 'Způsob přehrávání',
			'performanceOverlay.memory' => 'Paměť',
			'performanceOverlay.uiFps' => 'FPS rozhraní',
			'performanceOverlay.fps' => 'FPS',
			'performanceOverlay.decoderAndroidHw' => 'Android HW',
			'performanceOverlay.decoderNvidiaHw' => 'NVIDIA HW',
			'performanceOverlay.decoderQualcommHw' => 'Qualcomm HW',
			'performanceOverlay.decoderMediatekHw' => 'MediaTek HW',
			'performanceOverlay.decoderExynosHw' => 'Exynos HW',
			'performanceOverlay.decoderSoftware' => 'Softwarový',
			'performanceOverlay.decoderHardware' => 'Hardwarový',
			'performanceOverlay.tunnelingActive' => 'Aktivní',
			'performanceOverlay.dvRpuFailed' => ({required Object converted, required Object failures}) => '${converted} (neúspěšných: ${failures})',
			'externalPlayer.title' => 'Externí přehrávač',
			'externalPlayer.useExternalPlayer' => 'Použít externí přehrávač',
			'externalPlayer.useExternalPlayerDescription' => 'Otevře videa v jiné aplikaci',
			'externalPlayer.selectPlayer' => 'Vybrat přehrávač',
			'externalPlayer.customPlayers' => 'Vlastní přehrávače',
			'externalPlayer.systemDefault' => 'Výchozí v systému',
			'externalPlayer.addCustomPlayer' => 'Přidat vlastní přehrávač',
			'externalPlayer.playerName' => 'Název přehrávače',
			'externalPlayer.playerNameHint' => 'Můj přehrávač',
			'externalPlayer.playerCommand' => 'Příkaz',
			'externalPlayer.playerPackage' => 'Název balíčku',
			'externalPlayer.playerUrlScheme' => 'Schéma URL',
			'externalPlayer.off' => 'Vypnuto',
			'externalPlayer.launchFailed' => 'Externí přehrávač se nepodařilo otevřít',
			'externalPlayer.appNotInstalled' => ({required Object name}) => 'Aplikace ${name} není nainstalována',
			'externalPlayer.playInExternalPlayer' => 'Přehrát v externím přehrávači',
			'metadataEdit.editMetadata' => 'Upravit...',
			'metadataEdit.screenTitle' => 'Upravit metadata',
			'metadataEdit.basicInfo' => 'Základní údaje',
			'metadataEdit.artwork' => 'Grafika',
			'metadataEdit.advancedSettings' => 'Pokročilá nastavení',
			'metadataEdit.title' => 'Název',
			'metadataEdit.sortTitle' => 'Název pro řazení',
			'metadataEdit.originalTitle' => 'Původní název',
			'metadataEdit.releaseDate' => 'Datum vydání',
			'metadataEdit.contentRating' => 'Věkové hodnocení',
			'metadataEdit.studio' => 'Studio',
			'metadataEdit.tagline' => 'Slogan',
			'metadataEdit.summary' => 'Shrnutí',
			'metadataEdit.poster' => 'Plakát',
			'metadataEdit.background' => 'Pozadí',
			'metadataEdit.logo' => 'Logo',
			'metadataEdit.squareArt' => 'Čtvercová grafika',
			'metadataEdit.selectPoster' => 'Vybrat plakát',
			'metadataEdit.selectBackground' => 'Vybrat pozadí',
			'metadataEdit.selectLogo' => 'Vybrat logo',
			'metadataEdit.selectSquareArt' => 'Vybrat čtvercovou grafiku',
			'metadataEdit.fromUrl' => 'Z adresy URL',
			'metadataEdit.uploadFile' => 'Nahrát soubor',
			'metadataEdit.enterImageUrl' => 'Zadejte adresu URL obrázku',
			'metadataEdit.imageUrl' => 'Adresa URL obrázku',
			'metadataEdit.metadataUpdated' => 'Metadata byla aktualizována',
			'metadataEdit.metadataUpdateFailed' => 'Metadata se nepodařilo aktualizovat',
			'metadataEdit.artworkUpdated' => 'Grafika byla aktualizována',
			'metadataEdit.artworkUpdateFailed' => 'Grafiku se nepodařilo aktualizovat',
			'metadataEdit.noArtworkAvailable' => 'Žádná grafika není k dispozici',
			'metadataEdit.artworkOption' => ({required Object index}) => 'Možnost grafiky ${index}',
			'metadataEdit.selectedArtworkOption' => ({required Object index}) => 'Možnost grafiky ${index}, vybráno',
			'metadataEdit.notSet' => 'Nenastaveno',
			'metadataEdit.libraryDefault' => 'Výchozí pro knihovnu',
			'metadataEdit.accountDefault' => 'Výchozí pro účet',
			'metadataEdit.seriesDefault' => 'Výchozí pro seriál',
			'metadataEdit.episodeSorting' => 'Řazení epizod',
			'metadataEdit.oldestFirst' => 'Od nejstarších',
			'metadataEdit.newestFirst' => 'Od nejnovějších',
			'metadataEdit.keep' => 'Ponechat',
			'metadataEdit.allEpisodes' => 'Všechny epizody',
			'metadataEdit.latestEpisodes' => ({required Object count}) => 'Nejnovějších epizod: ${count}',
			'metadataEdit.latestEpisode' => 'Nejnovější epizoda',
			'metadataEdit.episodesAddedPastDays' => ({required Object count}) => 'Epizody přidané za posledních ${count} dní',
			'metadataEdit.deleteAfterPlaying' => 'Mazat epizody po přehrání',
			'metadataEdit.never' => 'Nikdy',
			'metadataEdit.afterADay' => 'Po jednom dni',
			'metadataEdit.afterAWeek' => 'Po týdnu',
			'metadataEdit.afterAMonth' => 'Po měsíci',
			'metadataEdit.onNextRefresh' => 'Při dalším obnovení',
			'metadataEdit.seasons' => 'Sezóny',
			'metadataEdit.show' => 'Zobrazit',
			'metadataEdit.hide' => 'Skrýt',
			'metadataEdit.episodeOrdering' => 'Pořadí epizod',
			'metadataEdit.tmdbAiring' => 'The Movie Database (podle vysílání)',
			'metadataEdit.tvdbAiring' => 'TheTVDB (podle vysílání)',
			'metadataEdit.tvdbAbsolute' => 'TheTVDB (absolutní)',
			'metadataEdit.metadataLanguage' => 'Jazyk metadat',
			'metadataEdit.useOriginalTitle' => 'Použít původní název',
			'metadataEdit.preferredAudioLanguage' => 'Preferovaný jazyk zvuku',
			'metadataEdit.preferredSubtitleLanguage' => 'Preferovaný jazyk titulků',
			'metadataEdit.subtitleMode' => 'Režim automatického výběru titulků',
			'metadataEdit.manuallySelected' => 'Vybráno ručně',
			'metadataEdit.shownWithForeignAudio' => 'Zobrazit při cizím zvuku',
			'metadataEdit.alwaysEnabled' => 'Vždy zapnuto',
			'metadataEdit.tags' => 'Štítky',
			'metadataEdit.addTag' => 'Přidat štítek',
			'metadataEdit.genre' => 'Žánr',
			'metadataEdit.director' => 'Režisér',
			'metadataEdit.writer' => 'Scenárista',
			'metadataEdit.producer' => 'Producent',
			'metadataEdit.country' => 'Země',
			'metadataEdit.collection' => 'Kolekce',
			'metadataEdit.label' => 'Označení',
			'metadataEdit.quickTag' => 'Rychlý štítek...',
			'matchScreen.match' => 'Přiřadit...',
			'matchScreen.fixMatch' => 'Opravit přiřazení...',
			'matchScreen.unmatch' => 'Zrušit přiřazení',
			'matchScreen.unmatchConfirm' => 'Zrušit toto přiřazení? Plex bude položku považovat za nepřiřazenou, dokud ji znovu nepřiřadíte.',
			'matchScreen.unmatchSuccess' => 'Přiřazení položky bylo zrušeno',
			'matchScreen.unmatchFailed' => 'Přiřazení položky se nepodařilo zrušit',
			'matchScreen.matchApplied' => 'Přiřazení bylo použito',
			'matchScreen.matchFailed' => 'Přiřazení se nepodařilo použít',
			'matchScreen.titleHint' => 'Název',
			'matchScreen.yearHint' => 'Rok',
			'matchScreen.search' => 'Hledat',
			'matchScreen.noMatchesFound' => 'Nebyly nalezeny žádné shody',
			'serverTasks.title' => 'Úlohy serveru',
			'serverTasks.failedToLoad' => 'Úlohy se nepodařilo načíst',
			'serverTasks.noTasks' => 'Neběží žádné úlohy',
			'trakt.title' => 'Trakt',
			'trakt.connected' => 'Připojeno',
			'trakt.connectedAs' => ({required Object username}) => 'Připojeno jako @${username}',
			'trakt.disconnectConfirm' => 'Odpojit účet Trakt?',
			'trakt.disconnectConfirmBody' => 'Plezy přestane odesílat události do Traktu. Kdykoli se můžete znovu připojit.',
			'trakt.scrobble' => 'Scrobblování v reálném čase',
			'trakt.scrobbleDescription' => 'Během přehrávání odesílá do Traktu události přehrání, pozastavení a zastavení.',
			'trakt.watchedSync' => 'Synchronizovat stav zhlédnutí',
			'trakt.watchedSyncDescription' => 'Když v Plezy označíte položky jako zhlédnuté, označí se jako zhlédnuté i v Traktu.',
			'seerr.title' => 'Seerr',
			'seerr.connectTitle' => 'Připojit Seerr',
			'seerr.serverUrl' => 'Adresa serveru',
			'seerr.serverUrlHelper' => 'Adresa vaší instance Seerr',
			'seerr.checkServer' => 'Pokračovat',
			'seerr.signInWithJellyfin' => 'Přihlásit se přes Jellyfin',
			'seerr.signInWithEmby' => 'Přihlásit se přes Emby',
			'seerr.signInWithLocal' => 'Použít místní účet',
			'seerr.email' => 'E-mail',
			'seerr.noSignInMethods' => 'Tato instance Seerr nenabízí žádný způsob přihlášení, který Plezy podporuje.',
			'seerr.instance' => 'Instance',
			'seerr.disconnectConfirm' => 'Odpojit Seerr?',
			'seerr.disconnectConfirmBody' => 'Plezy zapomene tuto instanci Seerr. Kdykoli se můžete znovu připojit.',
			'seerr.request' => 'Požádat',
			'seerr.request4k' => 'Požádat ve 4K',
			'seerr.seasons' => 'Sezóny',
			'seerr.allSeasons' => 'Všechny sezóny',
			'seerr.advancedOptions' => 'Pokročilé',
			'seerr.destinationServer' => 'Cílový server',
			'seerr.qualityProfile' => 'Profil kvality',
			'seerr.rootFolder' => 'Kořenová složka',
			'seerr.languageProfile' => 'Jazykový profil',
			'seerr.tags' => 'Štítky',
			'seerr.noTags' => 'Žádné štítky',
			'seerr.defaultOption' => ({required Object name}) => '${name} (výchozí)',
			'seerr.animeNote' => 'Tento seriál je anime.',
			'seerr.requestSubmitted' => 'Žádost byla odeslána',
			'seerr.requestFailed' => ({required Object error}) => 'Žádost se nezdařila: ${error}',
			'seerr.requestsLoadFailed' => 'Možnosti žádosti se nepodařilo načíst',
			'seerr.nothingToRequest' => 'Vše je již dostupné nebo vyžádané.',
			'seerr.statusAvailable' => 'Dostupné',
			'seerr.statusPartiallyAvailable' => 'Částečně dostupné',
			'seerr.statusRequested' => 'Vyžádáno',
			'seerr.statusProcessing' => 'Zpracovává se',
			'seerr.statusBlocklisted' => 'Na seznamu zablokovaných',
			'seerr.couldNotReach' => ({required Object url, required Object error}) => 'Adresu ${url} se nepodařilo kontaktovat: ${error}',
			'seerr.noInstanceAtUrl' => ({required Object url, required Object status}) => 'Na adrese ${url} není žádná instance Seerr (HTTP ${status})',
			'seerr.behindAuthProxy' => 'Místo Seerr odpověděl ověřující reverzní proxy (SSO nebo HTTP auth). Plezy se přes něj přihlásit nemůže: nechte cestu /api/v1 Seerr pro tuto aplikaci obejít proxy, nebo použijte adresu, která Seerr zpřístupňuje přímo.',
			'seerr.invalidUrl' => 'Zadejte adresu serveru ve tvaru https://seerr.example.com',
			'seerr.quickConnectUnsupported' => 'Tato instance Seerr nepodporuje Quick Connect. Vyžaduje Seerr 3.4 nebo novější.',
			'seerr.notInitialized' => 'Tato instance Seerr nedokončila úvodní nastavení',
			'seerr.noPlexTokenForReauth' => 'Pro opětovné přihlášení není dostupný žádný token Plex',
			'seerr.noStoredCredentials' => 'Pro opětovné přihlášení nejsou dostupné žádné uložené přihlašovací údaje',
			'seerr.signInRejected' => 'Přihlášení bylo odmítnuto',
			'seerr.noSessionCookie' => 'Seerr nevystavil relační cookie',
			'seerr.freshCookieRejected' => 'Seerr odmítl novou relační cookie',
			'seerr.noUserInformation' => 'Seerr nevrátil informace o uživateli',
			'seerr.sessionRejectedAfterReauth' => 'Relace byla po opětovném přihlášení odmítnuta',
			'seerr.permissionDenied' => 'Seerr tuto akci zamítl: váš účet již nemá potřebné oprávnění',
			'seerr.permissionRevoked' => 'K podání této žádosti již nemáte oprávnění',
			'services.title' => 'Služby',
			'services.hubSubtitle' => 'Synchronizujte průběh sledování a žádejte nové tituly.',
			'services.integrations' => 'Integrace',
			'services.notConnected' => 'Nepřipojeno',
			'services.connectedAs' => ({required Object username}) => 'Připojeno jako @${username}',
			'services.scrobble' => 'Sledovat průběh automaticky',
			'services.scrobbleDescription' => 'Po dokončení epizody nebo filmu aktualizuje váš seznam.',
			'services.disconnectConfirm' => ({required Object service}) => 'Odpojit službu ${service}?',
			'services.disconnectConfirmBody' => ({required Object service}) => 'Plezy přestane aktualizovat službu ${service}. Kdykoli se můžete znovu připojit.',
			'services.connectFailed' => ({required Object service}) => 'K službě ${service} se nepodařilo připojit. Zkuste to znovu.',
			'services.names.mal' => 'MyAnimeList',
			'services.names.anilist' => 'AniList',
			'services.names.simkl' => 'Simkl',
			'services.names.seerr' => 'Seerr',
			'services.names.mdblist' => 'MDBList',
			'services.simklReconnect.title' => 'Znovu připojit Simkl',
			'services.simklReconnect.subtitle' => 'Simkl ruší způsob přihlášení, který toto připojení používá. Opětovné připojení otevře simkl.com ke schválení Plezy — Plezy nikdy nevidí vaše heslo. Vaše historie sledování na Simklu zůstane zachována.',
			'services.deviceCode.title' => ({required Object service}) => 'Aktivovat Plezy ve službě ${service}',
			'services.deviceCode.instructions' => 'Naskenujte QR kód, nebo přejděte na níže uvedenou adresu a zadejte tento kód:',
			'services.deviceCode.openToActivate' => ({required Object service}) => 'Otevřít ${service} a aktivovat',
			'services.deviceCode.copyCode' => 'Kopírovat aktivační kód',
			'services.deviceCode.waitingForAuthorization' => 'Čekání na autorizaci…',
			'services.deviceCode.codeCopied' => 'Kód byl zkopírován',
			'services.oauthProxy.title' => ({required Object service}) => 'Přihlásit se ke službě ${service}',
			'services.oauthProxy.body' => 'Naskenujte tento QR kód nebo otevřete adresu na libovolném zařízení.',
			'services.oauthProxy.openToSignIn' => ({required Object service}) => 'Otevřít ${service} a přihlásit se',
			'services.pendingAuth.copyUrl' => 'Kopírovat přihlašovací adresu',
			'services.pendingAuth.urlCopied' => 'Adresa byla zkopírována',
			'services.libraryFilter.title' => 'Filtr knihoven',
			'services.libraryFilter.subtitleAllSyncing' => 'Synchronizují se všechny knihovny',
			'services.libraryFilter.subtitleNoneSyncing' => 'Nic se nesynchronizuje',
			'services.libraryFilter.subtitleBlocked' => ({required Object count}) => 'Blokováno: ${count}',
			'services.libraryFilter.subtitleAllowed' => ({required Object count}) => 'Povoleno: ${count}',
			'services.libraryFilter.mode' => 'Režim filtru',
			'services.libraryFilter.modeBlacklist' => 'Seznam blokovaných',
			'services.libraryFilter.modeWhitelist' => 'Seznam povolených',
			'services.libraryFilter.modeHintBlacklist' => 'Synchronizovat všechny knihovny kromě těch, které jsou níže zaškrtnuty.',
			'services.libraryFilter.modeHintWhitelist' => 'Synchronizovat pouze knihovny zaškrtnuté níže.',
			'services.libraryFilter.libraries' => 'Knihovny',
			'services.libraryFilter.noLibraries' => 'Žádné knihovny nejsou k dispozici',
			'addServer.addMediaBrowserTitle' => ({required Object product}) => 'Přidat server ${product}',
			'addServer.serverUrls' => 'Adresy serveru',
			'addServer.serverUrlsHelper' => 'Je možné zadat více adres oddělených čárkami.',
			'addServer.findServer' => 'Najít server',
			'addServer.searchingLocalMediaBrowserServers' => ({required Object product}) => 'Hledání místních serverů ${product}...',
			'addServer.localMediaBrowserServers' => ({required Object product}) => 'Místní servery ${product}',
			'addServer.username' => 'Uživatelské jméno',
			'addServer.password' => 'Heslo',
			'addServer.signIn' => 'Přihlásit se',
			'addServer.change' => 'Změnit',
			'addServer.required' => 'Povinné',
			'addServer.couldNotReachServer' => ({required Object error}) => 'Server se nepodařilo kontaktovat: ${error}',
			'addServer.signInFailed' => ({required Object error}) => 'Přihlášení se nezdařilo: ${error}',
			'addServer.quickConnectFailed' => ({required Object error}) => 'Quick Connect se nezdařil: ${error}',
			'addServer.addPlexTitle' => 'Přihlásit se přes Plex',
			'addServer.pinExpired' => 'Platnost PINu vypršela před přihlášením. Zkuste to prosím znovu.',
			'addServer.failedToRegisterAccount' => ({required Object error}) => 'Účet se nepodařilo zaregistrovat: ${error}',
			'addServer.enterMediaBrowserUrlError' => ({required Object product}) => 'Zadejte adresu svého serveru ${product}',
			'addServer.addConnectionTitle' => 'Přidat připojení',
			'addServer.addConnectionTitleScoped' => ({required Object name}) => 'Přidat k profilu ${name}',
			'addServer.signInWithPlexCard' => 'Přihlásit se přes Plex',
			'addServer.signInWithPlexCardSubtitle' => 'Autorizujte toto zařízení. Sdílené servery se přidají.',
			'addServer.signInWithPlexCardSubtitleScoped' => 'Autorizujte účet Plex. Uživatelé Home se stanou profily.',
			'addServer.connectToMediaBrowserCard' => ({required Object product}) => 'Připojit k ${product}',
			'addServer.connectToMediaBrowserCardSubtitle' => 'Zadejte adresu serveru, uživatelské jméno a heslo.',
			'addServer.connectToMediaBrowserCardSubtitleScoped' => ({required Object product, required Object name}) => 'Přihlaste se ke svému serveru ${product}. Naváže se na profil ${name}.',
			'addServer.borrowFromAnotherProfile' => 'Půjčit z jiného profilu',
			'addServer.borrowFromAnotherProfileSubtitle' => 'Použije znovu připojení jiného profilu. Profily chráněné PINem vyžadují PIN.',
			'addServer.invalidCredentials' => 'Neplatné uživatelské jméno nebo heslo',
			'addServer.authResponseNotJson' => 'Odpověď na ověření nebyla platný JSON',
			'addServer.authResponseIncomplete' => 'Odpověď serveru na přihlášení byla neúplná',
			'addServer.quickConnectRejected' => 'Server Quick Connect odmítl',
			'addServer.quickConnectNotJson' => 'Odpověď Quick Connect nebyla platný JSON',
			'addServer.quickConnectMissingFields' => 'V odpovědi Quick Connect chybí kód nebo tajný klíč',
			'addServer.quickConnectPollRejected' => 'Server odmítl dotazování Quick Connect',
			'addServer.serverTimedOut' => 'Server neodpověděl včas',
			'addServer.responseNotJson' => 'Odpověď serveru nebyla platný JSON',
			'addServer.responseMissingIdentity' => ({required Object product}) => 'V odpovědi chybí ID nebo název serveru — je to server ${product}?',
			'addServer.probeFailed' => ({required Object error}) => 'Server se nepodařilo kontaktovat: ${error}',
			'addServer.enterAtLeastOneUrl' => ({required Object product}) => 'Zadejte alespoň jednu adresu serveru ${product}',
			'addServer.noReachableServer' => ({required Object product}) => 'Nebyl nalezen žádný dostupný server ${product}',
			'addServer.urlsPointToDifferentServers' => ({required Object product}) => 'Tyto adresy ukazují na různé servery ${product}',
			'addServer.urlDoesNotMatchServer' => ({required Object product}) => 'Tato adresa neodpovídá serveru ${product}',
			'addServer.redirectUnsupported' => 'Server přesměroval na nepodporovanou adresu',
			'addServer.redirectDifferentHost' => ({required Object product}) => 'Server přesměroval na jiného hostitele. Zadejte přímo konečnou adresu ${product}.',
			'addServer.redirectInsecure' => 'Server přesměroval z HTTPS na nezabezpečenou adresu',
			'addServer.redirectUnsupportedEnterFinal' => ({required Object product}) => 'Server přesměroval na nepodporovanou adresu. Zadejte přímo konečnou adresu ${product}.',
			'deepLinks.invalid' => 'Tento odkaz na Plezy není platný.',
			'deepLinks.profileNotFound' => ({required Object profile}) => 'Žádný profil neodpovídá „${profile}“.',
			'deepLinks.serverUnavailable' => 'Server pro tento odkaz se nepodařilo kontaktovat.',
			'deepLinks.notFound' => 'Tento titul se ve vašich knihovnách nepodařilo najít.',
			'deepLinks.unsupportedItem' => 'Tento odkaz nelze přehrát.',
			'deepLinks.noLiveTv' => 'Pro tento odkaz není dostupný žádný server živé TV.',
			'deepLinks.channelNotFound' => ({required Object channel}) => 'Kanál „${channel}“ se nepodařilo najít.',
			'deepLinks.showLink' => 'Zobrazit odkaz',
			'deepLinks.showProfileLink' => 'Zobrazit odkaz na profil',
			'deepLinks.dialogTitle' => 'Odkaz',
			'deepLinks.showHint' => 'Otevřením tohoto odkazu se přehraje další epizoda. Přidejte &mode=shuffle, chcete-li seriál přehrát v náhodném pořadí.',
			'deepLinks.movieHint' => 'Otevřením tohoto odkazu se přehraje film.',
			'deepLinks.episodeHint' => 'Otevřením tohoto odkazu se přehraje tato epizoda.',
			'deepLinks.profileHint' => 'Otevřením tohoto odkazu se přepnete na tento profil.',
			'deepLinks.openAsProfile' => ({required Object name}) => 'Otevřít jako ${name}',
			'deepLinks.copy' => 'Kopírovat',
			'deepLinks.copied' => 'Odkaz byl zkopírován',
			_ => null,
		};
	}
}
