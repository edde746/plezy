<script lang="ts">
  import AppleIcon from "~icons/simple-icons/apple";
  import GooglePlayIcon from "~icons/simple-icons/googleplay";
  import RedditIcon from "~icons/fa6-brands/reddit-alien";
  import ArrowUpIcon from "~icons/heroicons/arrow-up-solid";
  import StarIcon from "~icons/heroicons/star-solid";

  type SourceIcon = typeof AppleIcon | typeof GooglePlayIcon | typeof RedditIcon;

  type Review = {
    text: string;
    name: string;
    source: "App Store" | "Play Store" | "Reddit";
    icon: SourceIcon;
    upvotes?: number;
  };

  const reviews: Review[] = [
    {
      text: "This app is absolutely beautiful. It's clean and smooth. A real professional feel to it. Much better than the official Plex app.",
      name: "Mr Kinxy",
      source: "App Store",
      icon: AppleIcon,
    },
    {
      text: "Downloads that work...what a concept.",
      name: "Chris R.",
      source: "Play Store",
      icon: GooglePlayIcon,
    },
    {
      text: "Replaced the official Plex client with your app and WOW! Even Infuse didn't feel this smooth while also looking nice! Great work!!",
      name: "u/mustbeSaransh",
      source: "Reddit",
      icon: RedditIcon,
      upvotes: 50,
    },
    {
      text: "Clean UI, great performance, and things ACTUALLY WORK. Scrubbing through a video takes no time at all, turning on subtitles takes maybe .5s, starting episodes is near instant. Incredible work.",
      name: "Frank the Tank uwu",
      source: "App Store",
      icon: AppleIcon,
    },
    {
      text: "Really works better than the native plex app. If the developer keeps going this can be a killer app",
      name: "Mr. Wick 03",
      source: "App Store",
      icon: AppleIcon,
    },
    {
      text: "It's leap years ahead of Plex's slow and horrible UI. Fast, responsive, and just works. 10/10",
      name: "Starry_mcfly",
      source: "App Store",
      icon: AppleIcon,
    },
    {
      text: "Best plex client I know of, so much better than official Plex app.",
      name: "James K.",
      source: "Play Store",
      icon: GooglePlayIcon,
    },
    {
      text: "Impressively way better than the official Plex client!",
      name: "Adam P.",
      source: "Play Store",
      icon: GooglePlayIcon,
    },
    {
      text: "Holy shit. This comment just made me install it and give it a shot. I've never had a video open so fast. It was amazing.",
      name: "u/Khatib",
      source: "Reddit",
      icon: RedditIcon,
      upvotes: 69,
    },
    {
      text: "Design and theme are much better. Love having the buffer size setting. Clean and intuitive. Single developer app that is consistently updated, thank you for your hard work.",
      name: "Corrykid",
      source: "App Store",
      icon: AppleIcon,
    },
    {
      text: "Better than the official client after just a few months. Keeps getting updates that make it better. Great app.",
      name: "Derek S.",
      source: "Play Store",
      icon: GooglePlayIcon,
    },
    {
      text: "Nice, fast and clean app! It has much greater support for codecs than the official app and the download function is made better. I'm changing to this now.",
      name: "Marcus L.",
      source: "Play Store",
      icon: GooglePlayIcon,
    },
    {
      text: "Perfect. I'm so excited for the development of this app. It's exactly what Plex should have been a decade ago. The client-side MPV player with full codec support fixes playback issues and removes the need for server-side lossy transcoding",
      name: "John Capasso",
      source: "Play Store",
      icon: GooglePlayIcon,
    },
    {
      text: "Much better than the official app! The sticking point for me is that downloads actually work reliably. The interface is great and snappy.",
      name: "Ryan T.",
      source: "Play Store",
      icon: GooglePlayIcon,
    },
    {
      text: "Just brilliant. Using on all my Android TV boxes. UI and UX are great. I was having intermittent audio drops with the latest build of the official Plex app. No issues with Plezy.",
      name: "Jon Evans",
      source: "Play Store",
      icon: GooglePlayIcon,
    },
    {
      text: "Fantastic and super lean looking! Must have if you have a Plex server.",
      name: "Alex W.",
      source: "Play Store",
      icon: GooglePlayIcon,
    },
  ];

  const sources = ['All', 'App Store', 'Play Store', 'Reddit'];
  const shades = ['#e68b5c', '#9c81ed', '#f47279', '#62aaa9', '#7796ea', '#d791c7'];

  let source = $state('All');
  let expanded = $state(false);
  const filtered = $derived(source === 'All' ? reviews : reviews.filter(r => r.source === source));

  function initials(name: string) {
    return name.replace(/^u\//, '').split(' ').slice(0, 2).map(word => word[0]).join('').toUpperCase();
  }
</script>

{#snippet rating(review: Review)}
  {#if review.upvotes}
    <span class="votes" role="img" aria-label="{review.upvotes} upvotes"><ArrowUpIcon aria-hidden="true" />{review.upvotes}</span>
  {:else}
    <span class="stars" role="img" aria-label="5 out of 5 stars">
      {#each [1, 2, 3, 4, 5] as _}<StarIcon aria-hidden="true" />{/each}
    </span>
  {/if}
{/snippet}

{#snippet author(review: Review, index: number)}
  {@const SourceIcon = review.icon}
  <div class="author">
    <span class="avatar" style:--tone={shades[index % shades.length]} aria-hidden="true">{initials(review.name)}</span>
    <div>
      <strong>{review.name}</strong>
      <span class="source"><SourceIcon aria-hidden="true" />{review.source}</span>
    </div>
  </div>
{/snippet}

<section id="reviews" class="page-section" aria-label="User reviews">
  <div class="heading">
    <div>
      <p class="eyebrow">Reviews</p>
      <h2>What viewers say.</h2>
    </div>
    <div class="filters" role="group" aria-label="Filter by review source">
      {#each sources as name}
        <button aria-pressed={source === name} onclick={() => { source = name; expanded = false; }}>
          {name}
        </button>
      {/each}
    </div>
  </div>
  <div class="wall">
    {#each expanded ? filtered : filtered.slice(0, 6) as review (review.name)}
      <article class="card">
        <div class="byline">
          {@render author(review, reviews.indexOf(review))}
          {@render rating(review)}
        </div>
        <blockquote>{review.text}</blockquote>
      </article>
    {/each}
  </div>
  {#if filtered.length > 6}
    <button class="btn-pill btn-pill--glass more" aria-expanded={expanded}
      onclick={() => expanded = !expanded}>{expanded ? 'Show fewer reviews' : `Show all ${filtered.length} reviews`}</button>
  {/if}
</section>

<style>
  #reviews { padding-top: clamp(2rem, 5vw, 4.5rem); }
  .filters, .author, .stars, .votes, .source {
    display: flex;
    align-items: center;
  }
  .filters button {
    display: grid;
    place-items: center;
    padding: .65rem 1rem;
    border-radius: 999px;
    font-weight: 580;
    font-size: .88rem;
    color: var(--color-text-muted);
  }
  .filters button:hover { color: var(--color-text); }
  .heading, .byline {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: .75rem;
  }
  .heading { align-items: end; flex-wrap: wrap; margin-bottom: clamp(1.75rem, 4vw, 3rem); gap: 1.5rem; }
  h2 { font-size: clamp(2.25rem, 4vw, 3.5rem); letter-spacing: -.06em; font-weight: 660; line-height: 1.08; text-wrap: balance; }
  .eyebrow { color: var(--color-brand); font-size: .9rem; font-weight: 650; letter-spacing: -.01em; margin-bottom: .85rem; }
  .stars, .votes { color: var(--color-brand); gap: .08em; }
  .stars :global(svg), .votes :global(svg), .source :global(svg) { width: 1em; height: 1em; }
  .votes { font-size: .88em; font-weight: 700; }
  .author { gap: .75rem; min-width: 0; }
  .avatar {
    display: grid;
    place-items: center;
    width: 2.6rem;
    aspect-ratio: 1;
    flex-shrink: 0;
    border-radius: 50%;
    font-size: .9rem;
    font-weight: 680;
    color: #14151a;
    background: linear-gradient(140deg, #fff7, transparent 70%), var(--tone);
    box-shadow: inset 0 1px 2px #fff5, 0 3px 9px #0003;
  }
  .author strong { display: block; font-size: .95rem; line-height: 1.3; font-weight: 640; overflow-wrap: anywhere; }
  .source { gap: .35rem; margin-top: .22rem; font-size: .76rem; color: var(--color-text-subtle); }

  .filters { gap: .1rem; flex-wrap: wrap; }
  .filters button[aria-pressed='true'] {
    background: var(--raised-surface), var(--color-surface-highest);
    box-shadow: var(--raised-shadow);
    color: var(--color-text);
  }
  .wall { columns: 3; column-gap: 1.1rem; }
  .card {
    break-inside: avoid;
    padding: clamp(1.2rem, 2vw, 1.65rem);
    margin-bottom: 1.1rem;
    border-radius: var(--radius-lg);
    background: var(--raised-surface), var(--color-surface);
    box-shadow: inset 0 1px 1px #ffffff18, var(--shadow-card);
  }
  .byline { flex-wrap: wrap; font-size: .9rem; }
  .card blockquote { margin: 1.25rem 0 0; line-height: 1.65; color: #dbdce0; text-wrap: pretty; }
  .more { margin: 1.5rem auto 0; display: flex; font-size: .92rem; }

  @media (max-width: 980px) {
    .wall { columns: 2; }
  }
  @media (max-width: 680px) {
    .wall { columns: 1; }
    .filters button { padding: .7rem .62rem; font-size: .82rem; }
  }
</style>
