<script>
  // Festive look of the player area (branding.season = christmas): gentle snow, a string of lights under the top bar
  // and a warm glow at the top of the page. Only decoration - it never catches a click. With "reduce motion" the snow
  // and the blinking stand still.
  // on phones only the snow (lights and glow need the room of a big screen)
  let { season = 'none', mobile = false } = $props();

  // the same flakes on every render (no flicker when the page updates)
  let seed = 7;
  const rand = () => ((seed = (seed * 9301 + 49297) % 233280) / 233280);
  const flakes = Array.from({ length: 42 }, () => ({
    left: rand() * 100,
    size: 3 + rand() * 5,
    delay: -rand() * 18,
    duration: 12 + rand() * 14,
    drift: (rand() - 0.5) * 60,
    opacity: 0.35 + rand() * 0.5,
  }));
  const COLORS = ['#ff4d4d', '#ffd23f', '#3ddc84', '#4da3ff', '#ff8c42'];
  const bulbs = Array.from({ length: 40 }, (_, i) => ({ color: COLORS[i % COLORS.length], delay: (i % 5) * 0.4 }));

  $effect(() => {
    document.documentElement.classList.toggle('season-christmas', season === 'christmas');
    return () => document.documentElement.classList.remove('season-christmas');
  });
</script>

{#if season === 'christmas'}
  {#if !mobile}
  <div class="glow" aria-hidden="true"></div>
  <div class="lights" aria-hidden="true">
    <svg class="wire" viewBox="0 0 1000 24" preserveAspectRatio="none"><path d="M0 4 Q 12.5 18 25 4 T 50 4 T 75 4 T 100 4 T 125 4 T 150 4 T 175 4 T 200 4 T 225 4 T 250 4 T 275 4 T 300 4 T 325 4 T 350 4 T 375 4 T 400 4 T 425 4 T 450 4 T 475 4 T 500 4 T 525 4 T 550 4 T 575 4 T 600 4 T 625 4 T 650 4 T 675 4 T 700 4 T 725 4 T 750 4 T 775 4 T 800 4 T 825 4 T 850 4 T 875 4 T 900 4 T 925 4 T 950 4 T 975 4 T 1000 4" /></svg>
    {#each bulbs as b, i (i)}
      <span class="bulb" style="left: {(i + 0.5) * 2.5}%; --c: {b.color}; animation-delay: {b.delay}s"></span>
    {/each}
  </div>
  {/if}
  <div class="snow" aria-hidden="true">
    {#each flakes as f, i (i)}
      <span style="left: {f.left}%; width: {f.size}px; height: {f.size}px; opacity: {f.opacity}; --drift: {f.drift}px;
        animation-duration: {f.duration}s; animation-delay: {f.delay}s"></span>
    {/each}
  </div>
{/if}

<style>
  .glow {
    position: fixed;
    inset: 0 0 auto 0;
    height: 260px;
    pointer-events: none;
    z-index: -1;
    background:
      radial-gradient(60% 120% at 15% 0%, rgb(220 40 50 / 14%), transparent 70%),
      radial-gradient(60% 120% at 85% 0%, rgb(30 160 90 / 13%), transparent 70%);
  }
  .lights {
    position: fixed;
    left: 0;
    right: 0;
    top: var(--topbar-h, 56px);
    height: 26px;
    pointer-events: none;
    z-index: 30;
  }
  .wire {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 24px;
  }
  .wire path {
    fill: none;
    stroke: rgb(40 70 45 / 85%);
    stroke-width: 1.6;
    vector-effect: non-scaling-stroke;
  }
  .bulb {
    position: absolute;
    top: 9px;
    width: 7px;
    height: 11px;
    margin-left: -3.5px;
    border-radius: 50% 50% 45% 45%;
    background: var(--c);
    box-shadow: 0 0 6px 1px var(--c), 0 0 14px 2px color-mix(in srgb, var(--c) 45%, transparent);
    animation: twinkle 2.4s ease-in-out infinite;
  }
  .bulb::before {
    content: '';
    position: absolute;
    top: -3px;
    left: 1.5px;
    width: 4px;
    height: 3px;
    border-radius: 1px;
    background: #3a4a3c;
  }
  @keyframes twinkle {
    0%, 100% { opacity: 1; filter: brightness(1.1); }
    50% { opacity: 0.45; filter: brightness(0.7); }
  }
  .snow {
    position: fixed;
    inset: 0;
    pointer-events: none;
    overflow: hidden;
    z-index: 25;
  }
  .snow span {
    position: absolute;
    top: -12px;
    border-radius: 50%;
    background: #fff;
    box-shadow: 0 0 4px rgb(255 255 255 / 60%);
    animation-name: fall;
    animation-timing-function: linear;
    animation-iteration-count: infinite;
  }
  @keyframes fall {
    to { transform: translate(var(--drift), 105vh); }
  }
  @media (prefers-color-scheme: light) {
    .snow span {
      background: #cfe3ff;
      box-shadow: 0 0 3px rgb(80 130 200 / 55%);
    }
  }
  @media (prefers-reduced-motion: reduce) {
    .snow {
      display: none;
    }
    .bulb {
      animation: none;
    }
  }
</style>
