<script lang="ts">
  import desktop from '$lib/assets/screenshots/desktop-home.png?w=540;1080;1920;2752&enhanced';
  import phone from '$lib/assets/screenshots/phone-md.png?w=540;1080;1920;2752&enhanced';
  import tablet from '$lib/assets/screenshots/tablet-library.png?w=540;1080;1920;2752&enhanced';
</script>

<div class="showcase">
  <div class="device laptop">
    <div class="bezel">
      <enhanced:img src={desktop} sizes="(max-width: 650px) 76vw, (min-width: 1300px) 740px, 58vw" alt="Plezy on Mac with Continue Watching and recently added movies" fetchpriority="high" />
    </div>
    <div class="base"></div>
  </div>
  <div class="device tablet">
    <enhanced:img src={tablet} sizes="(max-width: 650px) 41vw, (min-width: 1300px) 373px, 30vw" alt="Movie posters in the Plezy library on iPad" />
  </div>
  <div class="device phone">
    <div class="bezel">
      <enhanced:img src={phone} sizes="(max-width: 650px) 21vw, (min-width: 1300px) 190px, 15vw" alt="Severance episodes and playback options on iPhone" />
    </div>
  </div>
</div>

<style>
  .showcase {
    position: relative;
    width: min(88vw, 69rem, max(62vw, 114vh));
    aspect-ratio: 100 / 47.8;
    margin: auto;
    container-type: inline-size;
    animation: fade-in-up .7s var(--ease-standard) both;
  }

  .device {
    position: absolute;
    border-radius: var(--curve);
    box-shadow: 0 .45cqw .55cqw -.3cqw #0009, 0 1.5cqw 3.6cqw -1cqw #000c;
  }

  .laptop, .phone {
    padding: .25cqw;
    background: linear-gradient(110deg, #38393e, #999ba1 4%, #494a50 8%, #76787e 31%, #34353a 74%, #898b90 95%, #414247);
  }

  .bezel, .tablet {
    padding: var(--bezel);
    background: #08090d;
  }
  .bezel { border-radius: calc(var(--curve) - .25cqw); }
  .device :global(img) {
    width: 100%;
    border-radius: calc(var(--curve) - var(--bezel) - .25cqw);
  }

  .laptop {
    --curve: 1.9cqw;
    --bezel: .95cqw;
    left: 14.5%;
    width: 67%;
    border-radius: var(--curve) var(--curve) .4cqw .4cqw;
  }
  .laptop .bezel {
    padding-bottom: 1.7cqw;
    border-bottom-left-radius: 0;
    border-bottom-right-radius: 0;
  }
  .base {
    position: absolute;
    top: calc(100% - .4cqw);
    left: -9%;
    width: 118%;
    height: 1.55cqw;
    border-radius: .2cqw .2cqw 3.5cqw 3.5cqw / .2cqw .2cqw 1.2cqw 1.2cqw;
    background:
      linear-gradient(0deg, #1d1e22, #3f4045 21%, transparent 51%, #ffffff20 92%, #45464b),
      linear-gradient(90deg, #424348, #828389 2%, #535459 8%, #717278 31%, #53545a 85%, #87888e 98%, #36373c);
    box-shadow: 0 .45cqw .65cqw -.15cqw #0009;
  }
  .base::before {
    content: '';
    display: block;
    width: 15%;
    height: 43%;
    margin-inline: auto;
    border-radius: 0 0 .7cqw .7cqw;
    background: linear-gradient(90deg, #303136, #4b4c52 6%, #65666c 32%, #515258 92%, #323338);
    box-shadow: inset 0 -.1cqw .16cqw #191a2070;
  }

  .tablet {
    --curve: 1.85cqw;
    --bezel: 1.12cqw;
    width: 36%;
    right: 0;
    bottom: .65cqw;
  }
  .phone {
    --curve: 2.55cqw;
    --bezel: .47cqw;
    width: 17.4%;
    left: 2.3%;
    bottom: 0;
  }
  .phone::before, .phone::after {
    content: '';
    position: absolute;
    top: 25%;
    left: -.23cqw;
    width: .24cqw;
    height: 3.2cqw;
    border-radius: .2cqw;
    background: linear-gradient(#333439, #76787e 15%, #515258 93%, #202125);
    box-shadow: 0 4cqw #494a50;
  }
  .phone::after {
    left: auto;
    right: -.23cqw;
    top: 30%;
    height: 4.5cqw;
    box-shadow: none;
  }

  @media (max-width: 650px) {
    .showcase { width: 94vw; aspect-ratio: 100 / 63; }
    .laptop { left: 9%; width: 82%; --curve: 2.3cqw; --bezel: 1.2cqw; }
    .phone { left: 0; width: 23%; --curve: 3.4cqw; --bezel: .7cqw; }
    .tablet { width: 46%; --curve: 2.2cqw; --bezel: 1.25cqw; bottom: 1.5cqw; }
  }
</style>
