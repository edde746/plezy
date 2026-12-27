<script lang="ts">
  import Logo from './Logo.svelte';
  import Showcase from './Showcase.svelte';
  import GitHubIcon from '~icons/simple-icons/github';
  import ArrowUpRight from '~icons/lucide/arrow-up-right';
  import Download from '~icons/lucide/download';
  import Images from '~icons/lucide/images';
  import Menu from '~icons/lucide/menu';

  const links = ['Features', 'Screenshots', 'Reviews', 'FAQ'];
  let mobileNav: HTMLElement;
</script>

<section id="home">
  <div class="light" aria-hidden="true">
    <svg viewBox="0 0 1600 800" preserveAspectRatio="none" fill="none">
      <defs>
        <linearGradient id="beam" x1="0" y1="0" x2="0.16" y2="0.72">
          <stop stop-color="#fff" stop-opacity=".86" />
          <stop offset=".07" stop-color="#fff" stop-opacity=".37" />
          <stop offset=".35" stop-color="#fff" stop-opacity=".08" />
          <stop offset="1" stop-color="#fff" stop-opacity="0" />
        </linearGradient>
        <linearGradient id="ribbon" x1="0" x2="1" y1="0" y2="0.2">
          <stop stop-color="#fff" stop-opacity=".81" />
          <stop offset=".4" stop-color="#fff" stop-opacity=".16" />
          <stop offset=".66" stop-color="#fff" stop-opacity=".1" />
          <stop offset="1" stop-color="#fff" stop-opacity=".75" />
        </linearGradient>
        <linearGradient id="horizon" x1="0" y1="0" x2="0" y2="1">
          <stop stop-color="#fff" stop-opacity=".56" />
          <stop offset=".55" stop-color="#fff" stop-opacity="0" />
        </linearGradient>
      </defs>
      <path d="M-15 80C300 550 1190 555 1615 0V800H-15Z" fill="url(#beam)" />
      <path d="M-15 315C415 685 1300 470 1615 135V800H-15Z" fill="url(#ribbon)" opacity=".46" />
      <path d="M-15 302C500 680 1340 456 1615 140" stroke="url(#ribbon)" />
      <path d="M-15 474C465 660 1185 706 1615 348V800H-15Z" fill="url(#horizon)" />
      <path d="M-15 498C440 685 1225 660 1615 365" stroke="url(#ribbon)" />
    </svg>
  </div>

  <header>
    <a class="brand" href="#home"><Logo />Plezy</a>
    <nav aria-label="Main">
      {#each links as label}
        <a href="#{label.toLowerCase()}">{label}</a>
      {/each}
    </nav>
    <div class="tools">
      <a class="github btn-pill btn-pill--glass" href="https://github.com/edde746/plezy" target="_blank" rel="noopener noreferrer">
        <GitHubIcon aria-hidden="true" />GitHub<ArrowUpRight aria-hidden="true" />
      </a>
      <button class="menu" aria-label="Open navigation" popovertarget="mobile-nav"><Menu /></button>
      <nav id="mobile-nav" aria-label="Mobile" popover="auto" bind:this={mobileNav}>
        {#each links as label}
          <a href="#{label.toLowerCase()}" onclick={() => mobileNav.hidePopover()}>{label}</a>
        {/each}
      </nav>
    </div>
  </header>

  <div class="hero-copy">
    <h1>One player. <span>Every screen.</span></h1>
    <p>A beautiful, open-source player for
      <span class="services"><strong>
        <svg aria-hidden="true" viewBox="0 0 13 20"><path d="M0 0h6.6L13 10 6.6 20H0l6.3-10Z" fill="#eba213" /></svg>Plex</strong>,
        <strong>
          <svg aria-hidden="true" viewBox="0 0 24 24">
            <linearGradient id="jellyfin-gradient" x1="0" y1="0" x2="1" y2="1">
              <stop stop-color="#be6afa"/><stop offset="1" stop-color="#00a3db"/>
            </linearGradient>
            <path fill="url(#jellyfin-gradient)" fill-rule="evenodd" d="M12 .4C8.7.4-1.4 18.3.2 21.4c1.6 3.1 22 3.1 23.6 0C25.4 18.3 15.3.4 12 .4ZM12 5c2.1 0 8.8 12 7.8 14-1 2-14.6 2-15.6 0S9.9 5 12 5Zm0 4.4c-1 0-4.4 6-3.9 7 .5 1 7.3 1 7.8 0s-2.9-7-3.9-7Z"/>
          </svg>Jellyfin</strong>, and <strong>
          <svg aria-hidden="true" viewBox="0 0 24 24"><path fill="#52b54b" d="M11.041 0c-.007 0-1.456 1.43-3.219 3.176L4.615 6.352l.512.513.512.512-2.819 2.791L0 12.961l1.83 1.848c1.006 1.016 2.438 2.46 3.182 3.209l1.351 1.359.508-.496c.28-.273.515-.498.524-.498.008 0 1.266 1.264 2.794 2.808L12.97 24l.187-.182c.23-.225 5.007-4.95 5.717-5.656l.52-.516-.502-.513c-.276-.282-.5-.52-.496-.53.003-.009 1.264-1.26 2.802-2.783 1.538-1.522 2.8-2.776 2.803-2.785.005-.012-3.617-3.684-6.107-6.193L17.65 4.6l-.505.505c-.279.278-.517.501-.53.497-.013-.005-1.27-1.267-2.793-2.805A449.655 449.655 0 0011.041 0zM9.223 7.367c.091.038 7.951 4.608 7.957 4.627.003.013-1.781 1.056-3.965 2.32a999.898 999.898 0 01-3.996 2.307c-.019.006-.026-1.266-.026-4.629 0-3.7.007-4.634.03-4.625Z" /></svg>Emby</strong>.</span>
    </p>
    <div class="actions">
      <a href="#download" class="btn-pill"><Download aria-hidden="true" />Download Plezy</a>
      <a href="#screenshots" class="btn-pill btn-pill--glass"><Images aria-hidden="true" />Screenshots</a>
    </div>
  </div>
  <Showcase />
</section>

<style>
  #home {
    position: relative;
    isolation: isolate;
    padding-bottom: clamp(2.5rem, 6vw, 5rem);
    overflow: clip;
  }

  .light {
    position: absolute;
    inset: 0;
    z-index: -1;
    background:
      radial-gradient(ellipse 56% 55% at 50% 14%, var(--color-bg) 30%, transparent),
      radial-gradient(ellipse 53% 46% at 12% 61%, #ff765233, transparent),
      radial-gradient(ellipse 56% 46% at 89% 62%, #ed613832, transparent);
    mask-image: linear-gradient(black 0% 71%, transparent 98%);
  }

  .light svg {
    position: absolute;
    bottom: 1%;
    width: 100%;
    height: 83%;
    opacity: .14;
  }

  header, .brand, .tools, .actions, header > nav {
    display: flex;
    align-items: center;
  }

  header {
    width: min(100%, 80rem);
    padding: 1.5rem var(--page-gutter);
    margin-inline: auto;
    justify-content: space-between;
  }

  .brand {
    gap: .55rem;
    font-weight: 740;
    font-size: 1.7rem;
    letter-spacing: -.055em;
  }

  .brand :global(img) {
    width: 1.85rem;
  }

  header > nav {
    gap: clamp(1.5rem, 3.1vw, 2.8rem);
    color: var(--color-text-muted);
    font-size: .925rem;
    font-weight: 540;
    letter-spacing: -.024em;
  }

  nav a {
    padding-block: .6rem;
    transition: color var(--motion-normal);
  }

  nav a:hover, nav a:focus-visible { color: var(--color-brand); }

  .github {
    min-height: 2.55rem;
    padding-inline: 1.05rem .875rem;
    gap: .48rem;
    font-size: .875rem;
  }

  .github :global(svg:last-child) {
    width: .975rem;
    color: var(--color-text-muted);
  }

  .menu { display: none; }

  #mobile-nav {
    inset: 4.4rem 1rem auto auto;
    width: min(16rem, 90vw);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-lg);
    background: var(--color-surface-high);
    padding: .5rem;
    box-shadow: var(--shadow-card);
    color: var(--color-text);
  }

  #mobile-nav a {
    display: block;
    padding: .875rem 1rem;
    font-weight: 600;
  }

  .hero-copy {
    padding: clamp(2rem, 10vh - 3.25rem, 5rem) 1rem clamp(2.5rem, 8vh - 1.4rem, 5rem);
    text-align: center;
  }

  h1 {
    font-size: clamp(3rem, 6.25vw, 5.85rem);
    font-weight: 715;
    line-height: 1.06;
    letter-spacing: -.061em;
    word-spacing: .035em;
  }

  h1 span {
    color: var(--color-brand);
    background: linear-gradient(108deg, #ffab84, var(--color-brand) 56%, #f56545);
    background-clip: text;
    -webkit-text-fill-color: transparent;
    padding-right: .04em;
    white-space: nowrap;
  }

  p {
    margin: 1.25rem auto 0;
    font-size: clamp(1.1rem, 1.6vw, 1.4rem);
    letter-spacing: -.029em;
    line-height: 1.55;
    color: var(--color-text-muted);
  }

  .services, strong { white-space: nowrap; }

  strong { font-weight: 620; color: var(--color-text); }

  p svg {
    display: inline-block;
    height: .93em;
    vertical-align: -.1em;
    margin: 0 .2em 0 .08em;
  }

  .actions {
    justify-content: center;
    gap: .875rem;
    margin-top: 1.875rem;
  }

  @media (max-height: 800px) and (min-width: 760px) {
    header { padding-block: 1.125rem; }
    .hero-copy { padding-block: 1.625rem 2.4rem; }
    p { margin-top: .875rem; }
    .actions { margin-top: 1.25rem; }
  }

  @media (max-width: 759px) {
    header { padding-block: 1.15rem; }
    header > nav { display: none; }
    .tools { gap: .75rem; }
    .menu { display: grid; place-items: center; width: 2.5rem; height: 2.5rem; }
    .menu :global(svg) { width: 1.4rem; height: 1.4rem; }
    .hero-copy { padding-block: clamp(2rem, 5vh, 3rem) 3rem; }
    h1 { font-size: clamp(2.7rem, 11.6vw, 4.6rem); line-height: 1.025; }
    h1 span { display: block; }
    p { max-width: 19em; font-size: clamp(1rem, 3.8vw, 1.19rem); margin-top: 1.1rem; }
    .services { display: block; }
    .actions { margin-top: 1.5rem; gap: .6rem; }
    .actions .btn-pill { min-height: 3rem; padding-inline: clamp(.85rem, 4vw, 1.5rem); font-size: .9rem; gap: .45rem; }
    .light svg { height: 59%; }
  }

  @media (max-width: 365px) {
    .actions .btn-pill { font-size: .83rem; padding-inline: .75rem; }
    .actions a:last-child :global(svg) { display: none; }
  }

  @media (forced-colors: active) {
    h1 span { -webkit-text-fill-color: CanvasText; }
  }
</style>
