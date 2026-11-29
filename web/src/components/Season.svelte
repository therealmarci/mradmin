<script>
  // Winter look of the player area (branding.season: none | auto | winter, see lib/season.svelte.js): gentle snow, a
  // string of lights under the top bar, a warm glow, a layer of snow on the bar and the big tiles, a hat on the logo
  // (TopBar) and - only from the 1st Sunday of Advent to the 6th of January - an Advent wreath hanging from the bar
  // (one more candle each Sunday), the countdown and greeting (Widget) and from the 31st of December a short firework
  // instead of the snow when the page is opened. On phones only the snow. Only decoration: nothing but the wreath
  // (for its hover text) catches the mouse. With "reduce motion" snow, blinking, flames and firework stand still.
  import { t } from '../lib/i18n.js';
  import { festive, seasonDay, seasonOn } from '../lib/season.svelte.js';

  let { season = 'none', mobile = false } = $props();

  let day = $state(seasonDay());
  $effect(() => {
    const timer = setInterval(() => (day = seasonDay()), 10 * 60_000);
    return () => clearInterval(timer);
  });

  const active = $derived(seasonOn(season, day));
  const full = $derived(active && !mobile);
  const reduced = typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
  // from New Year's Eve on: a firework once per day and browser tab, then it stays calm (no snow on big screens)
  const fireworkKey = 'mradmin.fireworks';
  const today = new Date().toDateString();
  let firework = $state(false);
  $effect(() => {
    if (full && day.fireworks && !reduced && sessionStorage.getItem(fireworkKey) !== today) {
      sessionStorage.setItem(fireworkKey, today);
      firework = true;
    }
  });
  const snowing = $derived(active && !(full && day.fireworks));

  $effect(() => {
    festive.active = active;
    festive.full = full;
    const root = document.documentElement.classList;
    root.toggle('season-on', active);
    root.toggle('season-full', full);
    return () => {
      root.remove('season-on', 'season-full');
      festive.active = false;
      festive.full = false;
    };
  });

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

  // Advent wreath: a ring of fir twigs seen a little from above, four candles standing on it (base points), lit from
  // the left, one per Sunday of Advent. Twigs behind the candles are drawn first, the ones in front after them.
  const CANDLES = [{ x: 18, y: 106 }, { x: 35, y: 97 }, { x: 55, y: 97 }, { x: 72, y: 106 }];
  const GREENS = ['#2e6b3a', '#1f5a2e', '#3d8a4a', '#25603a'];
  const LEAVES = [];
  for (const [r, count] of [[1.08, 30], [0.92, 26], [1, 34]]) {
    for (let k = 0; k < count; k++) {
      const a = (k / count) * Math.PI * 2 + r;
      const x = 45 + 33 * r * Math.cos(a);
      const y = 104 + 11 * r * Math.sin(a);
      const tangent = (Math.atan2(11 * Math.cos(a), -33 * Math.sin(a)) * 180) / Math.PI;
      LEAVES.push({ x, y, back: Math.sin(a) < -0.05, color: GREENS[(k * 7 + count) % GREENS.length], rot: tangent + ((k % 3) - 1) * 25 });
    }
  }
  const BERRIES = [[12, 106], [24, 113], [39, 116], [52, 115], [66, 113], [78, 106], [30, 110], [60, 111]];
  const wreathText = $derived(day.phase === 'advent'
    ? t(day.daysToEve === 1 ? 'season.wreathOne' : 'season.wreath', { n: day.advent, days: day.daysToEve })
    : t(day.phase === 'christmas' ? 'season.wreathXmas' : 'season.' + day.phase));

  // Firework: a few rockets that burst into sparks, about five seconds, then the canvas goes away.
  function fireworks(canvas) {
    const ctx = canvas.getContext('2d');
    const ratio = window.devicePixelRatio || 1;
    const w = window.innerWidth;
    const h = window.innerHeight;
    canvas.width = w * ratio;
    canvas.height = h * ratio;
    ctx.scale(ratio, ratio);
    const PALETTE = ['#ffd23f', '#ff4d6d', '#4da3ff', '#3ddc84', '#ff8c42', '#c77dff', '#ffffff'];
    const rockets = [];
    const sparks = [];
    const start = performance.now();
    const launches = Array.from({ length: 9 }, (_, i) => 150 + i * 430 + Math.random() * 200);
    let frame;
    let last = start;
    function step(now) {
      const dt = Math.min(0.05, (now - last) / 1000);
      last = now;
      const age = now - start;
      while (launches.length && age >= launches[0]) {
        launches.shift();
        rockets.push({ x: w * (0.15 + Math.random() * 0.7), y: h, vy: -(h * (0.75 + Math.random() * 0.35)),
          top: h * (0.15 + Math.random() * 0.3), color: PALETTE[Math.floor(Math.random() * PALETTE.length)] });
      }
      ctx.globalCompositeOperation = 'destination-out';
      ctx.fillStyle = 'rgb(0 0 0 / 28%)';
      ctx.fillRect(0, 0, w, h);
      ctx.globalCompositeOperation = 'lighter';
      for (let i = rockets.length - 1; i >= 0; i--) {
        const r = rockets[i];
        r.y += r.vy * dt;
        ctx.fillStyle = r.color;
        ctx.fillRect(r.x - 1, r.y, 2, 6);
        if (r.y <= r.top) {
          rockets.splice(i, 1);
          const n = 60 + Math.floor(Math.random() * 30);
          for (let k = 0; k < n; k++) {
            const angle = (k / n) * Math.PI * 2;
            const speed = 90 + Math.random() * 110;
            sparks.push({ x: r.x, y: r.y, vx: Math.cos(angle) * speed, vy: Math.sin(angle) * speed, life: 1,
              color: Math.random() < 0.8 ? r.color : '#ffffff' });
          }
        }
      }
      for (let i = sparks.length - 1; i >= 0; i--) {
        const s = sparks[i];
        s.vy += 120 * dt;
        s.vx *= 0.985;
        s.vy *= 0.985;
        s.x += s.vx * dt;
        s.y += s.vy * dt;
        s.life -= dt * 0.75;
        if (s.life <= 0) {
          sparks.splice(i, 1);
          continue;
        }
        ctx.globalAlpha = s.life;
        ctx.fillStyle = s.color;
        ctx.beginPath();
        ctx.arc(s.x, s.y, 1.8, 0, Math.PI * 2);
        ctx.fill();
      }
      ctx.globalAlpha = 1;
      if (launches.length || rockets.length || sparks.length) {
        frame = requestAnimationFrame(step);
      } else {
        firework = false;
      }
    }
    frame = requestAnimationFrame(step);
    return { destroy: () => cancelAnimationFrame(frame) };
  }
</script>

{#if active}
  {#if full}
  <div class="glow" aria-hidden="true"></div>
  <div class="lights" aria-hidden="true">
    <svg class="wire" viewBox="0 0 1000 24" preserveAspectRatio="none"><path d="M0 4 Q 12.5 18 25 4 T 50 4 T 75 4 T 100 4 T 125 4 T 150 4 T 175 4 T 200 4 T 225 4 T 250 4 T 275 4 T 300 4 T 325 4 T 350 4 T 375 4 T 400 4 T 425 4 T 450 4 T 475 4 T 500 4 T 525 4 T 550 4 T 575 4 T 600 4 T 625 4 T 650 4 T 675 4 T 700 4 T 725 4 T 750 4 T 775 4 T 800 4 T 825 4 T 850 4 T 875 4 T 900 4 T 925 4 T 950 4 T 975 4 T 1000 4" /></svg>
    {#each bulbs as b, i (i)}
      <span class="bulb" style="left: {(i + 0.5) * 2.5}%; --c: {b.color}; animation-delay: {b.delay}s"></span>
    {/each}
  </div>
  {#if day.window}
    <div class="wreath" title={wreathText} role="img" aria-label={wreathText}>
      <svg viewBox="0 0 90 130" width="117" height="169" aria-hidden="true">
        <!-- four ribbons up to the bar with a bow -->
        <path class="ribbon" d="M45 0 V 30 M45 30 L 12 104 M45 30 L 78 104 M45 30 L 29 96 M45 30 L 61 96" />
        <path class="bow" d="M45 30 C 33 21, 29 35, 45 30 C 57 21, 61 35, 45 30 Z" />
        <circle class="bow" cx="45" cy="30" r="2.2" />
        <!-- greens behind the candles -->
        {#each LEAVES.filter((l) => l.back) as l, k (k)}
          <ellipse cx={l.x} cy={l.y} rx="6.5" ry="2.3" fill={l.color} transform="rotate({l.rot} {l.x} {l.y})" />
        {/each}
        {#each CANDLES as c, i (i)}
          {@const lit = i < day.advent}
          <rect class="candle" x={c.x - 4} y={c.y - 24} width="8" height="25" rx="1.5" />
          <rect class="candle-shine" x={c.x - 2.6} y={c.y - 22} width="1.6" height="20" rx="0.8" />
          <line class="wick" x1={c.x} y1={c.y - 24} x2={c.x} y2={c.y - 27} />
          {#if lit}
            <circle class="halo" cx={c.x} cy={c.y - 32} r="10" />
            <g class="flame" style="transform-origin: {c.x}px {c.y - 26}px; animation-delay: {i * -0.37}s">
              <ellipse cx={c.x} cy={c.y - 32} rx="3.4" ry="6.2" fill="#ffb020" />
              <ellipse cx={c.x} cy={c.y - 30} rx="1.7" ry="3.4" fill="#fff6c8" />
            </g>
          {/if}
        {/each}
        <!-- greens in front, with berries -->
        {#each LEAVES.filter((l) => !l.back) as l, k (k)}
          <ellipse cx={l.x} cy={l.y} rx="6.5" ry="2.3" fill={l.color} transform="rotate({l.rot} {l.x} {l.y})" />
        {/each}
        {#each BERRIES as [x, y], k (k)}
          <circle class="berry" cx={x} cy={y} r="2.3" />
        {/each}
      </svg>
    </div>
  {/if}
  {/if}
  {#if snowing}
  <div class="snow" aria-hidden="true">
    {#each flakes as f, i (i)}
      <span style="left: {f.left}%; width: {f.size}px; height: {f.size}px; opacity: {f.opacity}; --drift: {f.drift}px;
        animation-duration: {f.duration}s; animation-delay: {f.delay}s"></span>
    {/each}
  </div>
  {/if}
  {#if firework}
    <canvas class="firework" use:fireworks aria-hidden="true"></canvas>
  {/if}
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

  /* Advent wreath on the left below the bar - only where there is room beside the page */
  .wreath {
    position: fixed;
    top: var(--topbar-h, 56px);
    left: 26px;
    z-index: 29;
    width: 117px;
    height: 169px;
    filter: drop-shadow(0 6px 10px rgb(0 0 0 / 25%));
    transform-origin: 58px 0;
    animation: sway 7s ease-in-out infinite;
  }
  @media (max-width: 1399px) {
    .wreath {
      display: none;
    }
  }
  @keyframes sway {
    0%, 100% { transform: rotate(-1.2deg); }
    50% { transform: rotate(1.2deg); }
  }
  .ribbon {
    fill: none;
    stroke: #b3202a;
    stroke-width: 1.6;
  }
  .bow {
    fill: #d42d38;
  }
  .candle {
    fill: #c62828;
  }
  .wick {
    stroke: #3a2a20;
    stroke-width: 1.2;
  }
  .flame {
    animation: flicker 0.9s ease-in-out infinite alternate;
  }
  @keyframes flicker {
    0% { transform: scale(1, 1) rotate(-2deg); opacity: 1; }
    40% { transform: scale(0.92, 1.08) rotate(2deg); opacity: 0.9; }
    100% { transform: scale(1.05, 0.94) rotate(-1deg); opacity: 1; }
  }
  .halo {
    fill: rgb(255 200 80 / 16%);
  }
  .candle-shine {
    fill: rgb(255 255 255 / 22%);
  }
  .berry {
    fill: #e23a3a;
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
  .firework {
    position: fixed;
    inset: 0;
    width: 100vw;
    height: 100vh;
    pointer-events: none;
    z-index: 26;
  }

  /* A layer of snow on the top bar and the big tiles (scalloped edge at the top) */
  :global(html.season-full .mr-topbar),
  :global(html.season-full .card),
  :global(html.season-full .mr-snowcap) {
    --snowcap: rgb(255 255 255 / 82%);
    background-image:
      radial-gradient(circle at 9px 0, var(--snowcap) 5.5px, transparent 6px),
      linear-gradient(var(--snowcap), var(--snowcap));
    background-size: 18px 7px, 100% 2px;
    background-repeat: repeat-x, no-repeat;
    background-position: top left, top left;
  }

  @media (prefers-color-scheme: light) {
    .snow span {
      background: #cfe3ff;
      box-shadow: 0 0 3px rgb(80 130 200 / 55%);
    }
    :global(html.season-full .mr-topbar),
    :global(html.season-full .card),
    :global(html.season-full .mr-snowcap) {
      --snowcap: rgb(205 222 245 / 95%);
    }
  }
  @media (prefers-reduced-motion: reduce) {
    .snow {
      display: none;
    }
    .bulb,
    .flame,
    .wreath {
      animation: none;
    }
  }
</style>
