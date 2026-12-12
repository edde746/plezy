<script lang="ts">
  import SectionHeader from './SectionHeader.svelte';
  import Trakt from '~icons/simple-icons/trakt';
  import Simkl from '~icons/simple-icons/simkl';
  import Anilist from '~icons/simple-icons/anilist';
  import MyAnimeList from '~icons/simple-icons/myanimelist';
  import Check from '~icons/lucide/check';
  import Download from '~icons/lucide/arrow-down';
  import Skip from '~icons/lucide/skip-forward';

  const wave = [8, 13, 27, 21, 33, 54, 31, 24, 15, 20, 34, 20, 39, 57, 72, 52, 27, 39, 19, 30, 43, 61, 43, 50, 37, 24, 14, 21, 11, 28, 17, 36, 57, 38, 21, 12, 27, 39, 17, 26, 13, 8];
</script>

<section id="features" class="page-section">
  <SectionHeader
    label="Features"
    heading="Everything you need to stream."
    description="From picking a movie to picking up where you left off."
  />

  <div class="bento">
    <article class="codecs">
      <div class="copy">
        <h3>Direct play</h3>
        <p>Play video and audio in their original quality, without transcoding.</p>
      </div>
      <div class="files" role="img" aria-label="Supported codecs include HEVC, AV1 and FLAC">
        <div class="file video">
          <svg viewBox="0 0 48 36" fill="none" stroke="currentColor" stroke-width="3">
            <rect x="3" y="3" width="42" height="30" rx="4" />
            <path d="M12 3v30M36 3v30M3 13h9M3 23h9M36 13h9M36 23h9M12 18h24" />
          </svg>
          HEVC
        </div>
        <div class="file audio">
          <svg viewBox="0 0 48 36" stroke="currentColor" stroke-width="4" stroke-linecap="round">
            <path d="M4 16v4M12 9v18M20 3v30M28 12v12M36 7v22M44 15v6" />
          </svg>
          FLAC
        </div>
        <div class="file play">
          <svg viewBox="0 0 48 36" fill="currentColor">
            <path d="M11 5Q11 0 16 2L40 15Q45 18 40 21L16 34Q11 36 11 31Z" />
          </svg>
          AV1
        </div>
      </div>
    </article>

    <article class="display">
      <div class="optics" aria-hidden="true"><div class="lens"></div></div>
      <h3>HDR10+<span>Dolby Vision</span></h3>
    </article>

    <article class="offline">
      <h3>Offline downloads</h3>
      <p>Take an episode or a whole season.</p>
      <div class="art queue" aria-hidden="true">
        {#each ['01', '02'] as episode, i}
          <div class="episode">
            <div class="poster"><span>{episode}</span></div>
            <div class="info">Episode {episode}<div class="progress"></div></div>
            <div class="status">{#if i === 0}<Check />{:else}<Download />{/if}</div>
          </div>
        {/each}
      </div>
    </article>

    <article class="together">
      <div>
        <h3>Watch Together</h3>
        <p>In sync, even on different servers.</p>
      </div>
      <div class="art party" aria-hidden="true">
        <svg viewBox="0 0 260 130" fill="none" stroke-width="3.5" stroke-linecap="round">
          <path d="M45 65v11q0 12 12 12h146q12 0 12-12V65M130 74v37" stroke="#ff9976" stroke-width="2"/>
          <g stroke="#17171b">
            <g transform="rotate(-10 45 42)">
              <circle cx="45" cy="42" r="29" fill="#ffb97a"/>
              <path d="M36 37v6m18-6v6m-15 7q6 7 12 0"/>
              <path d="M13 44v-4a32 32 0 0 1 64 0v4" stroke="#ffdfc5"/>
              <rect x="9" y="38" width="10" height="18" rx="5" fill="#ffe7cc"/><rect x="71" y="38" width="10" height="18" rx="5" fill="#ffe7cc"/>
            </g>
            <circle cx="130" cy="38" r="36" fill="#ff7857"/>
            <path d="M102 32h56m-53 0a11 11 0 0 0 22 0zm28 0a11 11 0 0 0 22 0z" fill="#17171b"/>
            <path d="M119 51q11 12 22 0"/>
            <g transform="rotate(12 215 42)">
              <circle cx="215" cy="42" r="29" fill="#e4c6ff"/>
              <path d="M201 40q4-8 9 0m10 0q4-8 9 0m-23 8q9 19 18 0z" fill="#17171b"/>
            </g>
          </g>
          <path d="M8 115H252" stroke="#ffffff30" stroke-width="6"/><path d="M8 115H130" stroke="#ff7652" stroke-width="6"/>
          <circle cx="130" cy="115" r="8" fill="#fff"/>
        </svg>
      </div>
    </article>

    <article class="subtitles">
      <h3>Subtitles</h3>
      <p>Styled SSA/ASS, SRT and PGS.</p>
      <div class="art sea" aria-hidden="true">
        <svg viewBox="0 0 360 160" preserveAspectRatio="none">
          <path fill="#433954" d="M0 65Q48 92 137 70T290 70T390 65V160H0Z"/>
          <path fill="#2a2a3f" d="M0 74Q44 66 137 87T312 84L360 70V160H0Z"/>
          <path fill="#fbb391" d="M153 75h55l-20 3h-21zm12 8h39l-25 3h-26zm-19 10h65l-16 3h-31z"/>
          <path fill="#1c1d2c" d="M0 101Q80 125 172 110T360 100V160H0Z"/>
        </svg>
        <span>[waves crashing]</span>
      </div>
    </article>

    <article class="playback">
      <div>
        <h3>Playback controls</h3>
        <p>Skip intros, jump to chapters and seek with gestures.</p>
      </div>
      <div class="art timeline" aria-hidden="true">
        <span><Skip /> Skip intro</span>
        <div class="wave">
          {#each wave as height}<i style:height="{height}%"></i>{/each}
        </div>
      </div>
    </article>

    <article class="tracking">
      <h3>Tracker sync</h3>
      <div class="network" role="img" aria-label="Sync progress, ratings and watch history with Trakt, AniList, MyAnimeList and Simkl">
        <span><Trakt /></span><span><Anilist /></span>
        <span><MyAnimeList /></span><span><Simkl /></span>
      </div>
    </article>
  </div>
</section>

<style>
  #features { padding-top: clamp(2.5rem, 5vw, 4rem); }
  .bento {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    grid-template-areas:
      'codecs   codecs   hdr'
      'offline  party    hdr'
      'offline  tracking subtitles'
      'playback playback subtitles';
    grid-template-rows: minmax(15rem, auto);
    grid-auto-rows: minmax(clamp(8.7rem, 12vw, 9.6rem), auto);
    gap: clamp(.6rem, 1.1vw, .9rem);
  }
  article {
    --pad: clamp(1.2rem, 2vw, 1.65rem);
    position: relative;
    display: flex;
    flex-direction: column;
    justify-content: center;
    overflow: hidden;
    text-align: center;
    padding: var(--pad);
    border-radius: clamp(1.25rem, 2.2vw, 1.8rem);
    background: linear-gradient(155deg, var(--color-surface-high), var(--color-surface));
    box-shadow: inset 0 1px 1px #ffffff12, var(--shadow-card);
  }
  h3 { font-size: clamp(1.38rem, 2vw, 1.7rem); line-height: 1.08; font-weight: 690; letter-spacing: -.05em; }
  p { color: var(--color-text-muted); margin: .55rem 0 0; font-size: .93rem; text-wrap: balance; line-height: 1.4; }
  .art { position: relative; display: grid; place-items: center; }

  .codecs {
    grid-area: codecs;
    flex-direction: row;
    align-items: center;
    justify-content: space-evenly;
    gap: 1rem;
    background:
      radial-gradient(ellipse at 75% 100%, #99443970, transparent 56%),
      linear-gradient(120deg, #24252e, #1d1b25 60%, #302329);
  }
  .copy { max-width: 17rem; text-align: left; }
  .copy h3 { font-size: clamp(2rem, 3.6vw, 3.25rem); }
  .copy p { font-size: 1rem; line-height: 1.5; text-wrap: pretty; }
  .files {
    container-type: inline-size;
    position: relative;
    flex: none;
    width: min(49%, 21rem);
    aspect-ratio: 1.9;
    color: white;
  }
  .file {
    position: absolute;
    bottom: 8%;
    width: 34%;
    aspect-ratio: 4 / 5;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: flex-end;
    padding-bottom: 5%;
    gap: 3cqw;
    font-size: 5.4cqw;
    font-weight: 720;
    letter-spacing: -.035em;
    border-radius: 4cqw 10cqw 4cqw 4cqw;
    background: linear-gradient(155deg, var(--light), var(--dark));
    box-shadow: inset 0 2px 2px #fff8, inset 0 -3px 4px #0002, 0 3cqw 6cqw #08071466;
    text-shadow: 0 1px 3px #0003;
  }
  .file::after {
    content: '';
    position: absolute;
    top: 0;
    right: 0;
    width: 10cqw;
    height: 10cqw;
    border-radius: 0 100% 0 38%;
    background: linear-gradient(45deg, #ffffffc9, #ffffff52);
    box-shadow: -1px 2px 4px #0002;
  }
  .file svg { width: 41%; filter: drop-shadow(0 1px 2px #0002); }
  .video { --light: #a7bcff; --dark: #4854ad; left: 3%; transform: rotate(-15deg); }
  .audio { --light: #d3a8fa; --dark: #9250a5; right: 3%; transform: rotate(15deg); }
  .play { --light: #ffba80; --dark: #ed5737; left: 33%; bottom: 16%; transform: scale(1.07); }

  .display { grid-area: hdr; isolation: isolate; min-height: 16rem; }
  .optics {
    position: absolute;
    inset: 0;
    container-type: size;
    z-index: -1;
    display: grid;
    place-items: center;
    grid-template: 100% / 100%;
  }
  .lens, .lens::before, .lens::after {
    position: relative;
    border-radius: 50%;
    box-shadow: inset 2px 3px 9px #fff9, inset -12px -15px 32px #ffae7966, 0 4px 44px #38102999;
  }
  .lens {
    /* Cover the full tile diagonal at any aspect ratio. */
    width: 145cqmax;
    width: calc(hypot(100cqw, 100cqh) + 2px);
    aspect-ratio: 1;
    background: conic-gradient(from 25deg, #ff876c, #ffe9a3, #fc5b33, #c44a84, #ffddff, #f5693c, #612d63, #ffb785, #ff876c);
  }
  .lens::before, .lens::after { content: ''; position: absolute; }
  .lens::before { inset: 8%; background: linear-gradient(40deg, #ff9a5c, #9f2944 54%, #fdbcff); }
  .lens::after { inset: 19%; background: linear-gradient(45deg, #dc5089, #642134 50%, #fc6745); }
  .display h3 { color: white; font-size: clamp(2.8rem, 5vw, 4.1rem); letter-spacing: -.07em; line-height: 1; text-shadow: 0 0 1.2rem #ff735f70; }
  .display h3 span { display: block; margin-top: .5rem; font-size: .5em; letter-spacing: -.05em; }

  .offline { grid-area: offline; background: radial-gradient(ellipse at bottom, #304054, transparent 78%), #191c24; }
  .queue { gap: .6rem; margin-top: 1.55rem; }
  .episode {
    display: flex;
    align-items: center;
    gap: .8rem;
    width: min(100%, 18rem);
    padding: .6rem .9rem .6rem .6rem;
    background: var(--color-surface-hover);
    border-radius: 1rem;
    box-shadow: var(--shadow-card);
  }
  .poster {
    display: grid;
    place-items: center;
    width: 3.65rem;
    height: 2.65rem;
    border-radius: .65rem;
    background: linear-gradient(140deg, #ffbf78, #db5e44 58%, #642238);
    font-weight: 800;
    font-size: 1.55rem;
    letter-spacing: -.07em;
    color: white;
  }
  .episode + .episode .poster { background: linear-gradient(135deg, #8ca9e9, #735992 58%, #482b48); }
  .info { flex: 1; font-weight: 600; font-size: .8rem; text-align: left; }
  .progress { height: 4px; background: var(--color-brand); border-radius: 4px; margin-top: .45rem; }
  .episode + .episode .progress { background: linear-gradient(to right, var(--color-brand) 56%, #fff2 56%); }
  .status { display: grid; place-items: center; border-radius: 50%; width: 1.55rem; height: 1.55rem; background: var(--color-brand); color: var(--color-bg); }
  .episode + .episode .status { background: #ffffff10; color: var(--color-text); }
  .status :global(svg) { width: 1rem; height: 1rem; stroke-width: 3; }
  .together, .playback {
    flex-direction: row;
    align-items: center;
    justify-content: space-between;
    gap: 1rem;
    text-align: left;
  }
  .together { grid-area: party; background: linear-gradient(135deg, #241f2b, #39252a); }
  .together h3 { font-size: clamp(1.2rem, 1.8vw, 1.5rem); }
  .together p, .playback p { text-wrap: pretty; }
  .party { flex: 0 0 44%; }
  .party svg { width: 100%; }
  .subtitles {
    grid-area: subtitles;
    justify-content: flex-start;
    padding-top: 2rem;
    background: radial-gradient(ellipse at 50% 80%, #fa8356 6%, #ac5460 36%, transparent 76%), #262036;
  }
  .subtitles p { color: #ffe4df; }
  .sea {
    position: absolute;
    inset: 40% 0 0;
    background: radial-gradient(circle at 50% 46%, #ffebbf 0 2.6rem, transparent 2.65rem);
  }
  .sea svg { position: absolute; inset: 0; width: 100%; height: 100%; }
  .sea span { position: relative; top: 24%; background: #090a0dce; border-radius: .3rem; padding: .16rem .6rem; font-size: 1.05rem; font-weight: 620; }

  .playback { grid-area: playback; background: radial-gradient(ellipse at 68% 120%, #733b2c88, transparent 76%), var(--color-surface-high); }
  .playback p { max-width: 16rem; }
  .timeline { flex: 0 0 54%; }
  .timeline span { display: flex; align-items: center; gap: .4rem; font-size: .8rem; font-weight: 630; background: var(--color-text); color: var(--color-bg); padding: .4rem .8rem; border-radius: 2rem; }
  .wave { width: 100%; height: 4.3rem; display: flex; align-items: center; justify-content: space-between; }
  .wave i { width: 1.15%; background: var(--color-brand); border-radius: 1rem; }
  .wave i:nth-child(n+22) { background: #ffffff38; }
  .wave::before { content: ''; position: absolute; left: 50%; height: 3.5rem; width: 2px; background: var(--color-text); }
  .tracking { grid-area: tracking; }
  .network { display: flex; align-items: center; justify-content: center; gap: .7rem; margin-top: 1rem; }
  .network span {
    display: grid;
    place-items: center;
    width: 2.8rem;
    height: 2.8rem;
    font-size: 1.5rem;
    border-radius: 28%;
    background: linear-gradient(170deg, #393b43, #24262d);
    box-shadow: inset 0 1px 1px #ffffff26, inset 0 -3px 4px #0001, 0 5px 13px #0004;
  }

  @media (max-width: 960px) {
    .bento {
      grid-template-columns: repeat(2, minmax(0, 1fr));
      grid-template-areas:
        'codecs codecs'
        'hdr party'
        'hdr tracking'
        'offline subtitles'
        'playback playback';
      grid-template-rows: auto;
      grid-auto-rows: auto;
    }
    .subtitles { min-height: 17rem; }
    .display h3 { font-size: 6.8vw; }
  }
  @media (max-width: 680px) {
    .bento {
      grid-template-areas:
        'codecs codecs'
        'hdr subtitles'
        'party party'
        'offline offline'
        'tracking playback';
    }
    .codecs {
      flex-direction: column;
      gap: 1.5rem;
      padding-block: 1.75rem;
      background: radial-gradient(ellipse at bottom, #99443970, transparent 68%), #212029;
    }
    .copy { text-align: center; max-width: 21rem; }
    .copy p { font-size: .93rem; text-wrap: balance; }
    .files { width: min(96%, 18rem); }
    .party { max-width: 12rem; }
    .display, .subtitles, .tracking, .playback {
      padding: 1.15rem .6rem;
      min-height: clamp(11.5rem, 49vw, 14rem);
    }
    .display h3 { font-size: 8.3vw; }
    .subtitles h3, .tracking h3, .playback h3 { font-size: clamp(1.05rem, 4.6vw, 1.4rem); }
    .subtitles p, .playback p { font-size: .8rem; line-height: 1.25; }
    .sea { top: 45%; background-image: radial-gradient(circle at 50% 46%, #ffebbf 0 1.5rem, transparent 1.55rem); }
    .sea span { font-size: .78rem; padding-inline: .35rem; }
    .network { display: grid; grid-template-columns: auto auto; }
    .playback { flex-direction: column; gap: .75rem; justify-content: center; text-align: center; }
    .timeline { flex-basis: auto; width: 100%; }
    .timeline span { font-size: .7rem; }
    .wave { height: 2.4rem; }
    .wave::before { height: 2rem; }
  }
</style>
