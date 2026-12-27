<script lang="ts">
  import { page } from '$app/state';
  import { faqs } from '$lib/content/faqs';
  import MinusIcon from '~icons/heroicons/minus';
  import PlusIcon from '~icons/heroicons/plus';
  import ScrollReveal from "./ScrollReveal.svelte";
  import SectionHeader from "./SectionHeader.svelte";

  const hash = $derived(page.url.hash.slice(1));
  const hashIndex = $derived(faqs.findIndex((f) => f.id === hash));

  let openIndex = $state<number | null>(null);

  $effect(() => {
    if (hashIndex !== -1) {
      openIndex = hashIndex;
      requestAnimationFrame(() => {
        document.getElementById(hash)?.scrollIntoView({ block: "center" });
      });
    }
  });

  function toggle(index: number) {
    openIndex = openIndex === index ? null : index;
  }
</script>

<section id="faq" class="page-section">
  <SectionHeader
    label="FAQ"
    heading="Common questions."
    description="Everything you need to know about Plezy."
  />

  <div class="faq-list">
    {#each faqs as faq, i}
      <ScrollReveal delay={i * 50} class="faq-row">
        <div id={faq.id} class="faq-card">
          <h3>
            <button
              type="button"
              class="faq-toggle"
              onclick={() => toggle(i)}
              aria-expanded={openIndex === i}
              aria-controls={`${faq.id}-answer`}
            >
              <span class="faq-question">{faq.question}</span>
              <span class="faq-icon">
                {#if openIndex === i}
                  <MinusIcon />
                {:else}
                  <PlusIcon />
                {/if}
              </span>
            </button>
          </h3>
          <div
            id={`${faq.id}-answer`}
            class="faq-answer"
            class:open={openIndex === i}
            aria-hidden={openIndex !== i}
            inert={openIndex !== i}
          >
            <div>
              <div class="faq-answer-content">
                {@html faq.answer}
              </div>
            </div>
          </div>
        </div>
      </ScrollReveal>
    {/each}
  </div>
</section>

<style>
  #faq {
    max-width: 58rem;
    padding-top: clamp(2rem, 5vw, 4rem);
  }

  .faq-card {
    border-top: 1px solid var(--color-border);
  }

  .faq-list { border-bottom: 1px solid var(--color-border); }

  .faq-toggle {
    display: flex;
    width: 100%;
    min-height: 5rem;
    align-items: center;
    justify-content: space-between;
    gap: 1rem;
    padding-block: 1rem;
    text-align: left;
    transition: color .2s;
  }

  .faq-toggle:hover, .faq-toggle[aria-expanded="true"] { color: var(--color-brand); }

  .faq-question {
    font-size: clamp(1rem, 2vw, 1.19rem);
    font-weight: 590;
    letter-spacing: -.025em;
  }

  .faq-icon {
    display: grid;
    place-items: center;
    width: 2.125rem;
    height: 2.125rem;
    flex-shrink: 0;
    border-radius: var(--radius-full);
    color: var(--color-brand);
    background: var(--raised-surface), var(--color-surface-high);
    box-shadow: var(--raised-shadow);
    transition: color .2s, background-color .2s;
  }

  .faq-toggle[aria-expanded="true"] .faq-icon {
    background-color: var(--color-brand);
    color: var(--color-on-primary);
  }

  .faq-icon :global(svg) {
    width: 1.125rem;
    height: 1.125rem;
  }

  .faq-answer {
    display: grid;
    grid-template-rows: 0fr;
    transition: grid-template-rows var(--motion-normal) var(--ease-standard);
  }

  .faq-answer.open {
    grid-template-rows: 1fr;
  }

  .faq-answer > div {
    min-height: 0;
    overflow: hidden;
  }

  .faq-answer-content {
    max-width: 50rem;
    padding: 0 1rem 1.75rem 0;
    color: var(--color-text-muted);
    font-size: 1rem;
    overflow-wrap: anywhere;
    line-height: 1.7;
  }

  .faq-answer-content :global(a) {
    color: var(--color-brand);
    text-decoration: underline;
    text-decoration-color: var(--color-text-subtle);
    text-underline-offset: 0.2em;
  }

  .faq-answer-content :global(a:hover),
  .faq-answer-content :global(a:focus-visible) {
    text-decoration-color: var(--color-text);
  }
</style>
