<script lang="ts">
  import { base, resolve } from '$app/paths';
  import Logo from '$lib/components/Logo.svelte';
  import PageMetadata from '$lib/components/PageMetadata.svelte';
  import { ANDROID_INSTALL_URL, FDROID_REPOSITORY_URL } from '$lib/content/downloads';

  const fingerprint = import.meta.env.VITE_FDROID_FINGERPRINT?.toUpperCase();
  const repositoryLink = `${FDROID_REPOSITORY_URL}?fingerprint=${fingerprint}`;
  const title = 'Plezy for Android';
  const description = 'Install and update Plezy on Android and Android TV through F-Droid.';
</script>

<PageMetadata {title} {description} url={ANDROID_INSTALL_URL} />

<main class="centered-page">
  <div class="centered-card">
    <span class="card-logo"><Logo /></span>
    <h1>{title}</h1>
    <p>{description}</p>

    {#if fingerprint}
      <p>Install <a href="https://f-droid.org/">F-Droid</a>, then add the Plezy repository.</p>
      <a class="btn-pill" href={`https://fdroid.link/#${repositoryLink}`}>
        Add repository to F-Droid
      </a>
      <p>You can also scan the QR code or paste this address in F-Droid’s repository settings.</p>
      <img class="repo-qr" src={`${base}/fdroid/repository.svg`} alt="Scan to add the Plezy repository to F-Droid" width="216" height="216" />
      <p class="fingerprint"><code>{repositoryLink}</code></p>
    {:else}
      <p>The repository will be available after the first Android release is published.</p>
    {/if}

    <a href={resolve('/')}>Back to Plezy</a>
  </div>
</main>

<style>
  p {
    margin-block: 1rem;
    color: var(--color-text-muted);
  }

  p a {
    text-decoration: underline;
  }

  .repo-qr {
    display: block;
    margin: 1.25rem auto;
    background: white;
  }

  .fingerprint {
    overflow-wrap: anywhere;
    font-size: 0.875rem;
  }
</style>
