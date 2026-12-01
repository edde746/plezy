<script lang="ts">
  import Hero from '$lib/components/Hero.svelte';
  import Features from '$lib/components/Features.svelte';
  import Screenshots from '$lib/components/Screenshots.svelte';
  import FAQ from '$lib/components/FAQ.svelte';
  import Footer from '$lib/components/Footer.svelte';
  import PageMetadata from '$lib/components/PageMetadata.svelte';
  import { faqSchemaMainEntity } from '$lib/content/faqs';
  import { ANDROID_INSTALL_URL, SITE_URL } from '$lib/content/downloads';

  const title = "Plezy - A Beautiful Plex & Jellyfin Client";
  const description = "Plezy is a beautiful client for Plex and Jellyfin, available on iOS, Android, Android TV, tvOS, Windows, macOS, and Linux. HDR, Dolby Vision, offline downloads, and more.";
  const url = `${SITE_URL}/`;

  const softwareAppSchema = {
    "@context": "https://schema.org",
    "@type": "SoftwareApplication",
    "name": "Plezy",
    "description": description,
    "url": url,
    "applicationCategory": "MultimediaApplication",
    "operatingSystem": "iOS, Android, Android TV, tvOS, Windows, macOS, Linux",
    "offers": [
      {
        "@type": "Offer",
        "url": ANDROID_INSTALL_URL,
        "price": "0",
        "priceCurrency": "USD"
      },
      {
        "@type": "Offer",
        "url": "https://github.com/OpenMediaClient/plezy/releases",
        "price": "0",
        "priceCurrency": "USD"
      }
    ]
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

<Hero />
<Features />
<Screenshots />
<FAQ />
<Footer />
