<script lang="ts">
  import Logo from '$lib/components/Logo.svelte';
  import PageMetadata from '$lib/components/PageMetadata.svelte';

  const title = 'Privacy Policy - Plezy';
  const description = 'How Plezy stores data on your device and shares data when you use connected services.';
  const url = 'https://plezy.app/privacy';
</script>

<PageMetadata {title} {description} {url} />

<main class="policy">
<article class="privacy-article">
  <a href="/" class="back-link">
    <span class="back-logo"><Logo /></span>
    <span>Back to Plezy</span>
  </a>

  <h1>Privacy Policy</h1>
  <p class="last-updated">Last updated: December 25, 2026</p>

  <div class="prose">
    <section aria-labelledby="overview">
      <h2 id="overview">Overview</h2>
      <p>
        Plezy is a third-party Plex, Jellyfin, and Emby client. Most account, library, playback, streaming, and
        download traffic travels directly between your device and the services or media servers you choose.
        Plezy servers are not in the normal media-streaming path.
      </p>
      <p>
        We do not sell personal data or use it for advertising. The Plezy website does not use analytics or
        advertising trackers.
      </p>
    </section>

    <section aria-labelledby="device-data">
      <h2 id="device-data">Data on your device</h2>
      <p>
        To provide its features, Plezy saves server addresses, access tokens and other sign-in data, profiles,
        settings, integration sessions, playback state, downloads, and cached artwork on your device. Sensitive
        credentials use platform-provided protected storage where available. TV versions may also publish
        Continue Watching titles, progress, and artwork to the system home screen.
      </p>
      <p>
        Downloads in a custom folder and copies kept by the operating system or a backup provider may remain
        outside storage controlled by Plezy.
      </p>
    </section>

    <section aria-labelledby="connections">
      <h2 id="connections">Connections and third parties</h2>
      <p>
        When you use a connected feature, Plezy sends the data needed for it to the relevant provider. This can
        include authentication data, searches, library requests, media identifiers, playback state, and changes
        you make. Providers can include Plex, the Jellyfin, Emby, or Seerr server you select, TMDB, Trakt, Simkl,
        MDBList, MyAnimeList, AniList, Discord, GitHub, jsDelivr, and artwork hosts returned by those services.
        They also receive ordinary network information such as your IP address and user agent, and handle data under their
        own privacy terms.
      </p>
      <p>
        Jellyfin, Emby, and casting can send discovery traffic on your local network. When you cast to another
        device running Plezy, it receives, encrypted, your media server's addresses, an access credential for that
        server and, on Jellyfin and Emby, your user name, and keeps them in memory only. If you use an external
        player, that app receives the media URL, which may contain a server access credential, together with
        playback details. TV home-screen features can automatically fetch artwork from your media server. A
        server or relay you configure may use HTTP instead of HTTPS.
      </p>
      <p>
        Watch Together rooms run on Open Watch Party relays: by default the public relays operated by
        <a href="https://openwatch.party" target="_blank" rel="noopener noreferrer">openwatch.party</a>, or a
        self-hosted relay you set in Settings. The relay and everyone in your room receive your display name, the
        app and its version, playback state, and a description of the shared title: its title, year, catalogue
        IDs, season and episode, duration, file size and name hints, and the server and item IDs that let someone
        on the same server open the same file. Watch Together does not carry the media stream or your
        media-server credentials; each participant plays their own copy. Anyone with the room code can join until
        the host locks the room, and rooms expire after 24 hours at most. The public relays follow the
        <a href="https://openwatch.party/privacy" target="_blank" rel="noopener noreferrer">Open Watch Party privacy notice</a>;
        a self-hosted relay is controlled by its operator.
      </p>
    </section>

    <section aria-labelledby="plezy-services">
      <h2 id="plezy-services">Plezy services</h2>
      <p>
        Plezy-hosted services are used for MyAnimeList and AniList sign-in handoff, temporary Discord artwork,
        crash reporting, and support logs you explicitly upload. Watch Together runs on Open Watch Party relays,
        described above, not on Plezy's services.
      </p>
      <p>
        Crash reporting is on by default and can be turned off in Settings under Crash Reporting. While it is
        on, the app sends a report when it crashes or stops responding and when it recovers from an error. A
        report holds the error and where in the app it happened, the app's version and build, the device model and
        hardware, operating system and its version, the state of memory, storage, screen, and network connection,
        and recent app events leading up to it. On Android, the app also reports when the system ended it
        unexpectedly, with its memory use and playback state at the time. Before a report leaves the device,
        your home folder name, web addresses beyond their server name, and access tokens and keys are removed;
        reports carry no account, device name or identifier, language, time zone, battery level, or IP address
        field.
      </p>
      <p>
        Support logs are sent only when you tap Upload. They may still contain sensitive details
        after automatic redaction, such as server names, file paths, and what you played, and anyone with the
        retrieval ID can access an uploaded log while it is available.
      </p>
      <p>
        While Discord Rich Presence is on, the artwork of the movie, series, or album you play (as your media
        server has it; an episode's or clip's own still is never sent) is copied to Plezy's server, which makes
        it available to Discord through a temporary public URL. Plezy-hosted services also keep limited
        operational logs for security and reliability. They record the IP address each support log and artwork
        upload came from, and the oldest entries are deleted as new ones fill the logs.
      </p>
    </section>

    <section aria-labelledby="choices">
      <h2 id="choices">Your choices</h2>
      <p>
        You can remove media-server and tracker connections, disable crash reporting, update checks, scrobbling,
        Discord Rich Presence, and external-player routing, or leave a Watch Together room,
        which removes you and your details from it. You can
        delete downloads, clear the artwork cache, remove profiles, or delete app data. Support-log uploads are
        always explicit. Removing local data does not remove copies already held by a connected service, custom
        storage provider, external app, system home screen, or backup.
      </p>
    </section>

    <section aria-labelledby="retention-security">
      <h2 id="retention-security">Retention and security</h2>
      <p>
        Local connection and profile data remains until you remove it or delete app data. Downloads have no
        automatic expiry. Cached artwork is removed through cache maintenance or the Clear Cache action, and TV
        home-screen data remains until a later update or clear succeeds. Plezy-hosted crash events are configured
        for up to 90 days, support logs can be retrieved for three days, and Discord artwork is available for no
        more than three hours. OAuth handoffs and inactive Watch Together rooms are short-lived. Other providers
        set their own retention periods.
      </p>
      <p>
        Plezy uses HTTPS for its hosted services and supported cloud providers, limits sensitive uploads, and
        redacts known secrets from diagnostics. No system is completely secure, and user-configured servers,
        relays, the public Watch Together relays, external players, storage locations, and platform backups
        remain under their respective operators’ control. Watch Together rooms are not end-to-end encrypted, so
        a relay’s operator can read what a room watches.
      </p>
    </section>

    <section aria-labelledby="contact">
      <h2 id="contact">Contact and changes</h2>
      <p>
        For privacy questions or requests, such as deleting an uploaded support log, write to
        <a href="mailto:contact@plezy.app">contact@plezy.app</a>, or contact us through the
        <a href="https://github.com/edde746/plezy" target="_blank" rel="noopener noreferrer">Plezy GitHub project</a>.
        GitHub activity is public, so do not include passwords, access tokens, support-log IDs, or other sensitive
        information. Material changes to this policy will be posted here with a new date.
      </p>
    </section>
  </div>
</article>
</main>

<style>
  .policy {
    background: linear-gradient(transparent, var(--color-bg) 36rem), var(--sky);
  }
  .privacy-article {
    width: min(100%, 48rem);
    margin-inline: auto;
    padding: clamp(2rem, 7vw, 6rem) var(--page-gutter) clamp(5rem, 10vw, 9rem);
  }

  .back-link {
    display: inline-flex;
    min-height: 2.75rem;
    align-items: center;
    gap: 0.625rem;
    margin-bottom: clamp(3rem, 8vw, 6rem);
    border-radius: var(--radius-full);
    padding-inline: 0.875rem;
    color: var(--color-text-muted);
    background: var(--color-surface);
    box-shadow: var(--shadow-card);
    border: 1px solid var(--color-border);
    font-size: 0.8125rem;
    font-weight: 700;
    transition:
      color var(--motion-fast) var(--ease-standard),
      background-color var(--motion-fast) var(--ease-standard);
  }

  .back-link:hover,
  .back-link:focus-visible {
    color: var(--color-text);
    background: var(--color-surface-highest);
  }

  .back-logo :global(img) {
    width: 1.375rem;
    height: 1.375rem;
  }

  h1 {
    margin-bottom: 0.75rem;
    font-family: var(--font-display);
    font-size: clamp(2.75rem, 9vw, 5rem);
    font-weight: 700;
    letter-spacing: -0.05em;
    line-height: 1;
  }

  .last-updated {
    margin-bottom: clamp(3rem, 7vw, 5rem);
    color: var(--color-text-muted);
    font-family: var(--font-utility);
    font-size: 0.75rem;
  }

  .prose {
    color: var(--color-text-muted);
    font-size: 1rem;
    line-height: 1.8;
  }

  .prose > section + section {
    margin-top: 2.25rem;
    padding-top: 2.25rem;
    border-top: 1px solid var(--color-border);
  }

  .prose h2 {
    margin-bottom: 1rem;
    color: var(--color-text);
    font-family: var(--font-display);
    font-size: clamp(1.5rem, 4vw, 2rem);
    font-weight: 700;
    letter-spacing: -0.025em;
    line-height: 1.2;
  }

  .prose p + p {
    margin-top: 1.125rem;
  }

  .prose a {
    color: var(--color-brand);
    text-decoration: underline;
    text-decoration-color: var(--color-text-subtle);
    text-underline-offset: 0.2em;
  }

  .prose a:hover,
  .prose a:focus-visible {
    text-decoration-color: var(--color-text);
  }
</style>
