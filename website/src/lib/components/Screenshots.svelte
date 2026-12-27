<script lang="ts">
  import SectionHeader from './SectionHeader.svelte';
  import DevicePhoneIcon from '~icons/heroicons/device-phone-mobile-solid';
  import DeviceTabletIcon from '~icons/heroicons/device-tablet-solid';
  import DesktopIcon from '~icons/heroicons/computer-desktop-solid';
  import TvIcon from '~icons/heroicons/tv-solid';
  import ChevronLeftIcon from '~icons/heroicons/chevron-left-solid';
  import ChevronRightIcon from '~icons/heroicons/chevron-right-solid';
  import Close from '~icons/lucide/x';

  import phoneHomeImage from '$lib/assets/screenshots/phone-home.png?w=540;1080;1920;2752&enhanced';
  import phoneLibraryImage from '$lib/assets/screenshots/phone-library.png?w=540;1080;1920;2752&enhanced';
  import phoneMdImage from '$lib/assets/screenshots/phone-md.png?w=540;1080;1920;2752&enhanced';
  import phoneSearchImage from '$lib/assets/screenshots/phone-search.png?w=540;1080;1920;2752&enhanced';
  import tabletHomeImage from '$lib/assets/screenshots/tablet-home.png?w=540;1080;1920;2752&enhanced';
  import tabletLibraryImage from '$lib/assets/screenshots/tablet-library.png?w=540;1080;1920;2752&enhanced';
  import tabletMdImage from '$lib/assets/screenshots/tablet-md.png?w=540;1080;1920;2752&enhanced';
  import tabletPlayerImage from '$lib/assets/screenshots/tablet-player.png?w=540;1080;1920;2752&enhanced';
  import desktopHomeImage from '$lib/assets/screenshots/desktop-home.png?w=540;1080;1920;2752&enhanced';
  import desktopLibraryImage from '$lib/assets/screenshots/desktop-library.png?w=540;1080;1920;2752&enhanced';
  import desktopMdImage from '$lib/assets/screenshots/desktop-md.png?w=540;1080;1920;2752&enhanced';
  import desktopPlayerImage from '$lib/assets/screenshots/desktop-player.png?w=540;1080;1920;2752&enhanced';
  import tvHomeImage from '$lib/assets/screenshots/tv-home.png?w=540;1080;1920;2752&enhanced';
  import tvLibraryImage from '$lib/assets/screenshots/tv-library.png?w=540;1080;1920;2752&enhanced';
  import tvMdImage from '$lib/assets/screenshots/tv-md.png?w=540;1080;1920;2752&enhanced';
  import tvPlayerImage from '$lib/assets/screenshots/tv-player.png?w=540;1080;1920;2752&enhanced';
  import androidHome from '$lib/assets/screenshots/android-home.png?w=540;1080;1920;2752&enhanced';
  import androidLibrary from '$lib/assets/screenshots/android-library.png?w=540;1080;1920;2752&enhanced';
  import androidMd from '$lib/assets/screenshots/android-md.png?w=540;1080;1920;2752&enhanced';
  import androidSearch from '$lib/assets/screenshots/android-search.png?w=540;1080;1920;2752&enhanced';
  import windowsHome from '$lib/assets/screenshots/windows-home.png?w=540;1080;1920;2752&enhanced';
  import windowsLibrary from '$lib/assets/screenshots/windows-library.png?w=540;1080;1920;2752&enhanced';
  import windowsMd from '$lib/assets/screenshots/windows-md.png?w=540;1080;1920;2752&enhanced';
  import windowsPlayer from '$lib/assets/screenshots/windows-player.png?w=540;1080;1920;2752&enhanced';
  import androidTvHome from '$lib/assets/screenshots/android-tv-home.png?w=540;1080;1920;2752&enhanced';
  import androidTvLibrary from '$lib/assets/screenshots/android-tv-library.png?w=540;1080;1920;2752&enhanced';
  import androidTvMd from '$lib/assets/screenshots/android-tv-md.png?w=540;1080;1920;2752&enhanced';
  import androidTvPlayer from '$lib/assets/screenshots/android-tv-player.png?w=540;1080;1920;2752&enhanced';

  type DeviceType = 'phone' | 'tablet' | 'desktop' | 'tv';
  type DeviceIconComponent = typeof DevicePhoneIcon | typeof DeviceTabletIcon | typeof DesktopIcon | typeof TvIcon;

  type Shot = { image: typeof phoneHomeImage; alt: string };

  function platform(name: string, series: string, images: [Shot['image'], Shot['image'], Shot['image'], Shot['image']], lastView: string) {
    return {
      name,
      shots: [
        { image: images[0], alt: `Continue Watching and recently added titles on ${name}` },
        { image: images[1], alt: `Movie library on ${name}` },
        { image: images[2], alt: `${series} episodes and details on ${name}` },
        { image: images[3], alt: `${lastView} on ${name}` },
      ],
    };
  }

  const devices: {
    id: DeviceType;
    icon: DeviceIconComponent;
    label: string;
    sizes: string;
    platforms: { name: string; shots: Shot[] }[];
  }[] = [
    {
      id: 'phone',
      icon: DevicePhoneIcon,
      label: 'Phone',
      sizes: 'min(50vw, 214px)',
      platforms: [
        platform('iPhone', 'Severance', [phoneHomeImage, phoneLibraryImage, phoneMdImage, phoneSearchImage], 'Movie search results'),
        platform('Android', 'Severance', [androidHome, androidLibrary, androidMd, androidSearch], 'Movie search results'),
      ],
    },
    {
      id: 'tablet',
      icon: DeviceTabletIcon,
      label: 'Tablet',
      sizes: 'min(81vw, 768px)',
      platforms: [
        platform('iPad', 'Frieren', [tabletHomeImage, tabletLibraryImage, tabletMdImage, tabletPlayerImage], 'Video player'),
      ],
    },
    {
      id: 'desktop',
      icon: DesktopIcon,
      label: 'Desktop',
      sizes: 'min(81vw, 768px)',
      platforms: [
        platform('macOS', 'Chernobyl', [desktopHomeImage, desktopLibraryImage, desktopMdImage, desktopPlayerImage], 'Video player'),
        platform('Windows', 'Chernobyl', [windowsHome, windowsLibrary, windowsMd, windowsPlayer], 'Video player'),
      ],
    },
    {
      id: 'tv',
      icon: TvIcon,
      label: 'TV',
      sizes: 'min(81vw, 854px)',
      platforms: [
        platform('Apple TV', 'Curb Your Enthusiasm', [tvHomeImage, tvLibraryImage, tvMdImage, tvPlayerImage], 'Video player'),
        platform('Android TV', 'Curb Your Enthusiasm', [androidTvHome, androidTvLibrary, androidTvMd, androidTvPlayer], 'Video player'),
      ],
    },
  ];

  let active: DeviceType = $state('phone');
  const selected = $state({ phone: 0, tablet: 0, desktop: 0, tv: 0 });
  let loaded: Record<DeviceType, boolean> = $state({
    phone: true,
    tablet: false,
    desktop: false,
    tv: false,
  });
  let scrollContainer: HTMLElement | undefined = $state();
  let canScrollLeft = $state(false);
  let canScrollRight = $state(false);
  let intendedScrollLeft: number | undefined;
  let viewer: HTMLDialogElement;
  let previewIndex = $state<number | null>(null);
  const platforms = $derived(devices.find(device => device.id === active)!.platforms);
  const shots = $derived(platforms[selected[active]].shots);

  function changePreview(step: number) {
    if (previewIndex !== null) previewIndex = (previewIndex + step + shots.length) % shots.length;
  }

  function selectDevice(device: DeviceType) {
    loaded[device] = true;
    active = device;
  }
  function updateScrollState() {
    if (!scrollContainer) return;
    const { scrollLeft, scrollWidth, clientWidth } = scrollContainer;
    if (intendedScrollLeft !== undefined && Math.abs(scrollLeft - intendedScrollLeft) < 2) {
      intendedScrollLeft = undefined;
    }
    const position = intendedScrollLeft ?? scrollLeft;
    canScrollLeft = position > 1;
    canScrollRight = position < scrollWidth - clientWidth - 1;
  }

  function scroll(dir: 'left' | 'right') {
    if (!scrollContainer) return;

    const items = Array.from(scrollContainer.querySelectorAll<HTMLElement>('.screenshot-item'));
    const maxScroll = scrollContainer.scrollWidth - scrollContainer.clientWidth;

    if (!items.length || maxScroll <= 0) return;

    const tolerance = 2;
    const current = scrollContainer.scrollLeft;
    const base = intendedScrollLeft ?? current;
    const containerLeft = scrollContainer.getBoundingClientRect().left;
    const paddingLeft = parseFloat(getComputedStyle(scrollContainer).paddingLeft) || 0;
    const targets = items.map((item) => item.getBoundingClientRect().left - containerLeft + current - paddingLeft);
    const target = dir === 'right'
      ? Math.min(targets.find((left) => left > base + tolerance) ?? maxScroll, maxScroll)
      : targets.filter((left) => left < base - tolerance && left <= maxScroll + tolerance).at(-1) ?? 0;

    intendedScrollLeft = target;
    updateScrollState();
    scrollContainer.scrollTo({ left: target });
  }

  $effect(() => {
    // Re-check scroll state after the active tab changes.
    const currentActive = active;
    const el = document.getElementById(`screenshots-${currentActive}-panel`);

    intendedScrollLeft = undefined;
    scrollContainer = el ?? undefined;

    if (!el) return;
    function syncPosition() {
      intendedScrollLeft = undefined;
      updateScrollState();
    }
    const observer = new ResizeObserver(syncPosition);
    observer.observe(el);
    el.addEventListener('pointerdown', syncPosition);
    el.addEventListener('wheel', syncPosition, { passive: true });
    return () => {
      observer.disconnect();
      el.removeEventListener('pointerdown', syncPosition);
      el.removeEventListener('wheel', syncPosition);
    };
  });
</script>

<section id="screenshots" class="bleed-section">
  <div class="screenshots-header">
    <SectionHeader
      label="Preview"
      heading="A closer look."
      description="An experience that feels right at home on every device."
      descriptionGap="2rem"
    >
      <div class="screenshot-controls" class:fits={!canScrollLeft && !canScrollRight}>
        <button type="button" class="scroll-arrow" aria-label="Scroll screenshots left"
          onclick={() => scroll('left')} disabled={!canScrollLeft}>
          <ChevronLeftIcon />
        </button>
        <div class="device-tabs" role="group" aria-label="Screenshot device">
          {#each devices as device}
            {@const DeviceIcon = device.icon}
            <button
              type="button"
              onclick={() => selectDevice(device.id)}
              aria-pressed={active === device.id}
              aria-controls={`screenshots-${device.id}-panel`}
              aria-label={`Show ${device.label} screenshots`}
              class="device-button"
              class:active={active === device.id}
            >
              <DeviceIcon />
              <span class="device-label">{device.label}</span>
            </button>
          {/each}
        </div>

        <button type="button" class="scroll-arrow" aria-label="Scroll screenshots right"
          onclick={() => scroll('right')} disabled={!canScrollRight}>
          <ChevronRightIcon />
        </button>
      </div>
      <div class="platforms" role="group" aria-label="Screenshot platform">
        {#if platforms.length === 1}
          <span>{platforms[0].name}</span>
        {:else}
          {#each platforms as variant, index}
            <button type="button" aria-pressed={selected[active] === index}
              aria-controls={`screenshots-${active}-panel`}
              onclick={() => selected[active] = index}>
              {variant.name}
            </button>
          {/each}
        {/if}
      </div>
    </SectionHeader>
  </div>

  <div class="screenshot-panels">
    {#each devices as device (device.id)}
      <div
        id={`screenshots-${device.id}-panel`}
        role="region"
        aria-label={`${device.label} screenshots`}
        aria-hidden={active !== device.id}
        inert={active !== device.id}
        class="screenshot-strip {device.id}"
        class:panel-active={active === device.id}
        onscroll={() => {
          if (active === device.id) updateScrollState();
        }}
      >
        {#if loaded[device.id]}
          {#each device.platforms[selected[device.id]].shots as shot, index (shot.image)}
            <div class="screenshot-item">
              <button
                type="button"
                class="screenshot-frame"
                aria-label={`Enlarge ${shot.alt}`}
                onclick={() => {
                  previewIndex = index;
                  viewer.showModal();
                }}
              >
                <enhanced:img
                  src={shot.image}
                  alt={shot.alt}
                  loading="lazy"
                  sizes={device.sizes}
                />
              </button>
            </div>
          {/each}
        {/if}
      </div>
    {/each}
  </div>
</section>

<dialog bind:this={viewer} aria-label="Screenshot preview" onclose={() => previewIndex = null}
  onkeydown={(event) => {
    if (event.key === 'ArrowLeft') changePreview(-1);
    if (event.key === 'ArrowRight') changePreview(1);
  }}>
  <button class="close" aria-label="Close preview" onclick={() => viewer.close()}><Close /></button>
  {#if previewIndex !== null}
    {@const preview = shots[previewIndex]}
    <enhanced:img src={preview.image} alt={preview.alt} sizes="95vw" />
    <div class="viewer-controls">
      <button aria-label="Previous screenshot" onclick={() => changePreview(-1)}><ChevronLeftIcon /></button>
      <span aria-live="polite">{previewIndex + 1} / {shots.length}</span>
      <button aria-label="Next screenshot" onclick={() => changePreview(1)}><ChevronRightIcon /></button>
    </div>
  {/if}
</dialog>

<style>
  #screenshots {
    background: linear-gradient(var(--color-bg), transparent 42%, var(--color-bg)), var(--sky);
    padding-block: 2rem;
  }

  .screenshots-header { margin: auto; padding-inline: var(--page-gutter); }

  .screenshot-controls, .device-tabs, .device-button, .scroll-arrow, .viewer-controls {
    display: flex;
    align-items: center;
    justify-content: center;
  }

  .screenshot-controls { gap: .75rem; }
  /* Keep the device picker centered when all four screenshots fit. */
  .fits .scroll-arrow { visibility: hidden; }
  .device-tabs {
    gap: .2rem;
    border-radius: var(--radius-full);
    padding: .25rem;
    background: var(--color-surface);
    box-shadow: inset 0 2px 4px #0005, 0 1px 1px #ffffff10;
  }

  .device-button, .scroll-arrow {
    min-height: 2.75rem;
    min-width: 2.75rem;
    gap: .45rem;
    padding-inline: 1rem;
    border-radius: var(--radius-pill);
    color: var(--color-text-muted);
    font-size: .9rem;
    font-weight: 600;
    transition: color .2s, background-color .2s;
  }

  .scroll-arrow, dialog button {
    display: grid;
    place-items: center;
    width: 2.75rem;
    height: 2.75rem;
    padding: 0;
    border-radius: 50%;
    background: var(--raised-surface), var(--color-surface-highest);
    box-shadow: var(--raised-shadow);
    color: var(--color-text);
  }

  .scroll-arrow:disabled { opacity: .35; }
  .device-button.active {
    background-image: linear-gradient(170deg, #ffffff40, transparent 60%);
    box-shadow: inset 0 1px 1px #fff5, 0 2px 4px #0005;
  }
  .device-button:not(.active):hover { background: var(--color-surface-hover); }
  .scroll-arrow:enabled:hover, dialog button:hover, .device-button.active {
    color: var(--color-on-primary);
    background-color: var(--color-brand);
  }
  .screenshot-controls :global(svg), dialog :global(svg) { width: 1.15rem; height: 1.15rem; }

  .platforms {
    display: flex;
    justify-content: center;
    align-items: center;
    gap: 1.5rem;
    margin-top: .75rem;
    color: var(--color-text-muted);
    font-size: .9rem;
    font-weight: 580;
  }
  .platforms button, .platforms span { line-height: 2.75rem; }
  .platforms button:hover { color: var(--color-text); }
  .platforms button[aria-pressed='true'] {
    color: var(--color-brand);
    text-decoration: underline;
    text-underline-offset: .45rem;
    text-decoration-thickness: 2px;
  }

  .screenshot-strip {
    --frame: min(81vw, 48rem);
    --inset: calc((100% - var(--frame)) / 2);
    display: none;
    gap: 1.5rem;
    overflow-x: auto;
    scroll-behavior: smooth;
    scroll-snap-type: x mandatory;
    padding: 1.5rem var(--inset) clamp(2rem, 5vw, 3.75rem);
    scroll-padding-inline: var(--inset);
    scrollbar-width: none;
  }

  .screenshot-strip.tv { --frame: min(81vw, 53.33rem); }
  .screenshot-strip.phone {
    --frame: min(50vw, 13.375rem);
    --inset: max(var(--page-gutter), (100% - 58rem) / 2);
  }

  .panel-active { display: flex; }
  .screenshot-item { flex: 0 0 var(--frame); min-width: 0; scroll-snap-align: start; }

  .screenshot-frame {
    display: block;
    width: 100%;
    overflow: hidden;
    cursor: zoom-in;
    border-radius: clamp(.55rem, 1.5vw, 1.125rem);
  }

  .phone .screenshot-frame { border-radius: min(7vw, 2rem); }
  .tv .screenshot-frame { border-radius: .2rem; }
  .screenshot-frame :global(img) { width: 100%; }

  dialog {
    width: 100vw;
    max-width: none;
    height: 100dvh;
    max-height: none;
    margin: 0;
    padding: 4rem 2vw;
    border: 0;
    color: var(--color-text);
    background: transparent;
  }

  dialog[open] { display: grid; place-items: center; overscroll-behavior: contain; }
  dialog::backdrop { background: #08090bf5; }
  dialog :global(img) { max-height: calc(100dvh - 8rem); width: auto; }
  .close { position: absolute; top: .65rem; right: 1rem; }
  .viewer-controls {
    position: absolute;
    inset: auto 0 .6rem;
    gap: 1.25rem;
    font-variant-numeric: tabular-nums;
  }

  @media (max-width: 670px) {
    .device-button { padding-inline: 0; }
    .device-label { display: none; }
    .screenshot-controls { gap: .5rem; }
    .screenshots-header { padding-inline: .5rem; }
  }

  @media (max-width: 359px) {
    .screenshot-controls { gap: .25rem; }
    .device-tabs { gap: 0; }
  }
</style>
