<script lang="ts">
  import Hero from '$lib/components/Hero.svelte';
  import DownloadButtons from '$lib/components/DownloadButtons.svelte';
  import Features from '$lib/components/Features.svelte';
  import Screenshots from '$lib/components/Screenshots.svelte';
  import Reviews from '$lib/components/Reviews.svelte';
  import FAQ from '$lib/components/FAQ.svelte';
  import Footer from '$lib/components/Footer.svelte';
  import PageMetadata from '$lib/components/PageMetadata.svelte';
  import { faqSchemaMainEntity } from '$lib/content/faqs';
  import { softwareApplicationOffers } from '$lib/content/software_app_offers';

  const title = "Plezy - A Beautiful Plex, Jellyfin & Emby Client";
  const description = "Plezy is a beautiful client for Plex, Jellyfin, and Emby, available on iOS, Android, Android TV, tvOS, Windows, macOS, and Linux. HDR, Dolby Vision, offline downloads, and more.";
  const url = "https://plezy.app/";

  const softwareAppSchema = {
    "@context": "https://schema.org",
    "@type": "SoftwareApplication",
    "name": "Plezy",
    "description": description,
    "url": "https://plezy.app",
    "applicationCategory": "MultimediaApplication",
    "operatingSystem": "iOS, Android, Android TV, tvOS, Windows, macOS, Linux",
    "offers": softwareApplicationOffers
  };

  const faqSchema = {
    "@context": "https://schema.org",
    "@type": "FAQPage",
    "mainEntity": faqSchemaMainEntity
  };
</script>

<PageMetadata {title} {description} {url} />

<svelte:head>
  {@html `<script type="application/ld+json">${JSON.stringify(softwareAppSchema)}</script>`}
  {@html `<script type="application/ld+json">${JSON.stringify(faqSchema)}</script>`}
</svelte:head>

<main>
  <Hero />
  <DownloadButtons />
  <Features />
  <Screenshots />
  <Reviews />
  <FAQ />
</main>
<Footer />
