<script lang="ts">
  import Logo from "$lib/components/Logo.svelte";
  import PageMetadata from "$lib/components/PageMetadata.svelte";
  import AndroidIcon from "~icons/simple-icons/android";
  import { ANDROID_INSTALL_URL, SITE_URL } from "$lib/content/downloads";
</script>

<PageMetadata title="Open in Plezy" description="Open this QR code with the Plezy app." url={`${SITE_URL}/scan/`} noindex />

<div class="centered-page">
  <div class="centered-card">
    <span class="card-logo"><Logo /></span>

    <h1 class="scan-heading">Scan in Plezy</h1>
    <p class="scan-description">To use this feature, scan this QR code with the Plezy app.</p>

    <a href={ANDROID_INSTALL_URL} class="btn-pill btn-pill--icon">
      <AndroidIcon />
      Get Plezy for Android via F-Droid
    </a>
  </div>
</div>

<style>
  .scan-heading {
    margin-bottom: 0.75rem;
    font-family: var(--font-display);
    font-size: clamp(2rem, 8vw, 3.25rem);
    font-weight: 700;
    letter-spacing: -0.045em;
    line-height: 1;
  }

  .scan-description {
    max-width: 24rem;
    margin-bottom: 2rem;
    color: var(--color-text-muted);
    line-height: 1.65;
  }
</style>
