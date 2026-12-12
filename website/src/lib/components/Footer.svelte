<script lang="ts">
  import Logo from './Logo.svelte';
  import Download from '~icons/lucide/download';
  import ArrowUp from '~icons/lucide/arrow-up';
  import GitHub from '~icons/simple-icons/github';
</script>

<footer>
  <div class="page-section">
    <div class="outro">
      <span class="app-icon"><Logo /></span>
      <h2>Bring your library with you.</h2>
      <a href="#download" class="btn-pill"><Download aria-hidden="true" />Download Plezy</a>
    </div>
    <div class="footer-links">
      <a class="brand" href="#home"><Logo />Plezy</a>
      <nav aria-label="Footer navigation">
        <a href="https://github.com/edde746/plezy" target="_blank" rel="noopener noreferrer"><GitHub aria-hidden="true" />GitHub</a>
        <a href="/privacy">Privacy</a>
        <a href="#home">Back to top<ArrowUp aria-hidden="true" /></a>
      </nav>
    </div>
  </div>
</footer>

<style>
  footer { background: linear-gradient(var(--color-bg), transparent 70%), var(--sky); }
  .page-section { padding-top: 1rem; padding-bottom: 0; }
  .outro { text-align: center; padding-bottom: clamp(4rem, 8vw, 7rem); }

  .app-icon {
    display: grid;
    width: 5rem;
    height: 5rem;
    margin-inline: auto;
    place-items: center;
    border-radius: 1.2rem;
    background: var(--raised-surface), var(--color-surface-high);
    box-shadow: var(--raised-shadow);
  }
  .app-icon :global(img) { width: 2.75rem; margin-left: .25rem; }

  h2 {
    margin: 2rem auto;
    font-weight: 680;
    font-size: clamp(2.25rem, 4.5vw, 3.8rem);
    line-height: 1.05;
    letter-spacing: -.06em;
    text-wrap: balance;
  }

  .footer-links, .brand, nav, nav a { display: flex; align-items: center; }
  .footer-links {
    border-top: 1px solid var(--color-border);
    padding-block: 2rem;
    justify-content: space-between;
    gap: 1rem;
  }
  .brand { gap: .55rem; font-size: 1.5rem; font-weight: 740; letter-spacing: -.055em; }
  .brand :global(img) { width: 1.55rem; }
  nav { gap: clamp(1.1rem, 3.2vw, 2rem); color: var(--color-text-muted); font-weight: 560; font-size: .9rem; }
  nav a { min-height: 2.75rem; gap: .35rem; }
  nav a:hover, nav a:focus-visible { color: var(--color-brand); }
  nav :global(svg) { width: 1rem; height: 1rem; }
  @media (max-width: 570px) {
    .footer-links { flex-direction: column; }
    nav { font-size: .81rem; }
  }
</style>
