<script lang="ts">
  import AppleIcon from '~icons/simple-icons/apple';
  import GooglePlayIcon from '~icons/simple-icons/googleplay';
  import LinuxIcon from '~icons/devicon-plain/linux';
  import AmazonIcon from '~icons/cib/amazon';
  import ChevronDown from '~icons/lucide/chevron-down';
  import WindowsIcon from './WindowsIcon.svelte';
  import {
    AMAZON_URL,
    linuxArchitectures,
    MICROSOFT_STORE_URL,
    releaseAsset,
    storeOptions,
  } from '$lib/content/downloads';

  const downloads = [
    { ...storeOptions.ios, icon: AppleIcon, detail: 'iOS, iPadOS, tvOS' },
    { ...storeOptions.android, icon: GooglePlayIcon, detail: 'Android & TV' },
    { label: 'Fire TV', url: AMAZON_URL, icon: AmazonIcon, detail: 'Amazon Appstore' },
    { label: 'Windows', url: MICROSOFT_STORE_URL, icon: WindowsIcon, detail: 'Microsoft Store' },
    { label: 'macOS', url: releaseAsset('plezy-macos.dmg'), icon: AppleIcon, detail: 'Download .dmg', direct: true },
  ];

  let linuxControl: HTMLDivElement;
  let linuxButton: HTMLButtonElement;
  let pinned = $state(false);
  let hovered = $state(false);
  const open = $derived(pinned || hovered);

  function close() {
    pinned = false;
    hovered = false;
  }

  function closeOutside(event: Event) {
    if (open && event.target instanceof Node && !linuxControl.contains(event.target)) close();
  }
</script>

<svelte:window
  onclick={closeOutside}
  onfocusin={closeOutside}
  onkeydown={(event) => {
    if (open && event.key === 'Escape') {
      if (linuxControl.contains(document.activeElement)) linuxButton.focus();
      close();
    }
  }}
/>

<section class="page-section" id="download" aria-labelledby="download-title">
  <h2 id="download-title">Download Plezy</h2>
  <div class="downloads">
    {#each downloads as download}
      {@const Icon = download.icon}
      <a class="platform" href={download.url} target={download.direct ? undefined : '_blank'} rel="noopener noreferrer">
        <Icon />
        <strong>{download.label}</strong>
        <span>{download.detail}</span>
      </a>
    {/each}
    <div class="linux" role="group" aria-label="Linux packages" bind:this={linuxControl}
      onpointerenter={(event) => { hovered = event.pointerType === 'mouse'; }}
      onpointerleave={() => { hovered = false; }}
    >
      <button
        type="button"
        class="platform"
        bind:this={linuxButton}
        aria-expanded={open}
        aria-controls="linux-downloads"
        onclick={() => { if (pinned) close(); else pinned = true; }}
      >
        <LinuxIcon />
        <strong>Linux <ChevronDown aria-hidden="true" /></strong>
        <span>x64 &amp; ARM64</span>
      </button>
      <div id="linux-downloads" hidden={!open}>
        <div class="packages">
          {#each linuxArchitectures as arch}
            <div>
              <h3>{arch.label}</h3>
              {#each arch.formats as format}
                <a href={format.url} onclick={close}>{format.label}</a>
              {/each}
            </div>
          {/each}
          <p class="requirements">Needs a Wayland session. All but the Flatpak need glibc 2.38: Ubuntu 24.04, Debian 13, Fedora 39, or later.</p>
        </div>
      </div>
    </div>
  </div>
  <p>One-time purchase on the App Store, Google Play, and Microsoft Store. Free on <a href="https://github.com/edde746/plezy/releases/latest" target="_blank" rel="noopener noreferrer">GitHub</a>, also as a <a href={releaseAsset('plezy-windows-installer.exe')}>Windows installer</a>.</p>
</section>

<style>
  #download {
    text-align: center;
    padding-block: 1.5rem clamp(3rem, 7vw, 6rem);
  }

  h2 {
    margin-bottom: 1.75rem;
    font-size: clamp(1.7rem, 3vw, 2.45rem);
    font-weight: 670;
    letter-spacing: -.055em;
  }

  .downloads {
    display: grid;
    grid-template-columns: repeat(6, minmax(0, 1fr));
    gap: clamp(.55rem, 1vw, 1rem);
  }

  .platform {
    display: flex;
    flex-direction: column;
    width: 100%;
    align-items: center;
    justify-content: center;
    background: radial-gradient(ellipse at 50% 0, #ffffff09, transparent 70%),
      var(--raised-surface), var(--color-surface-high);
    box-shadow: var(--raised-shadow);
    padding: 1.5rem .3rem;
    border-radius: 1.25rem;
    transition: color .2s, background-color .2s;
  }

  .platform:hover, .platform:focus-visible, .platform[aria-expanded='true'] {
    color: var(--color-brand);
    background-color: var(--color-surface-hover);
  }

  .platform > :global(svg) {
    width: 1.7rem;
    height: 1.7rem;
    margin-bottom: .8rem;
    filter: drop-shadow(0 2px 3px #0006);
  }
  strong { display: flex; align-items: center; gap: .35rem; font-size: 1rem; font-weight: 630; }
  strong :global(svg) { width: .9rem; height: .9rem; }
  .platform span { margin-top: .15rem; color: var(--color-text-muted); font-size: .79rem; }

  .linux { position: relative; }
  #linux-downloads {
    position: absolute;
    top: 100%;
    right: 0;
    z-index: 2;
    width: min(27rem, calc(100vw - 2 * var(--page-gutter)));
    padding-top: .5rem;
  }

  .packages {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: .5rem;
    border-radius: 1.2rem;
    background: var(--color-surface-high);
    border: 1px solid var(--color-border);
    padding: .8rem;
    font-size: .85rem;
    text-align: left;
    box-shadow: var(--shadow-card);
  }

  h3 { font-size: .875rem; padding: .5rem; }
  .packages a { display: block; padding: .65rem .5rem; border-radius: .6rem; color: var(--color-text-muted); }
  .packages a:hover, .packages a:focus-visible { background: var(--color-surface-hover); color: var(--color-brand); }

  p { color: var(--color-text-subtle); margin: 1.5rem auto 0; font-size: .875rem; text-wrap: balance; }
  .packages .requirements { grid-column: 1 / -1; margin: 0; padding: .5rem; font-size: .8rem; }
  p a { color: var(--color-brand); text-decoration: underline; text-underline-offset: .15em; }

  @media (max-width: 860px) {
    .downloads { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  }

  @media (max-width: 510px) {
    .downloads { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .platform { padding-block: 1.15rem; }
    .packages { font-size: .8rem; padding: .4rem; }
    .packages a { padding-inline: .35rem; }
  }
</style>
