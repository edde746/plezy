<script lang="ts">
  import type { Snippet } from 'svelte';
  import ScrollReveal from './ScrollReveal.svelte';

  let {
    label,
    heading,
    description,
    descriptionGap = 'clamp(2rem, 4vw, 3.25rem)',
    children,
  }: {
    label: string;
    heading: string;
    description: string;
    descriptionGap?: string;
    children?: Snippet;
  } = $props();
</script>

<ScrollReveal>
  <div class="heading" style:margin-bottom={descriptionGap}>
    <p class="eyebrow">{label}</p>
    <h2>{heading}</h2>
    <p class="description">{description}</p>
  </div>
  {@render children?.()}
</ScrollReveal>

<style>
  .heading { text-align: center; text-wrap: balance; }

  .eyebrow {
    margin-bottom: .9rem;
    color: var(--color-brand);
    font-size: .875rem;
    font-weight: 660;
    letter-spacing: -.01em;
  }

  h2 {
    font-size: clamp(2.15rem, 4.65vw, 3.9rem);
    font-weight: 680;
    letter-spacing: -.064em;
    line-height: 1.075;
  }

  .description {
    margin-top: 1rem;
    color: var(--color-text-muted);
    font-size: clamp(1rem, 1.65vw, 1.17rem);
    letter-spacing: -.025em;
    line-height: 1.5;
  }
</style>
