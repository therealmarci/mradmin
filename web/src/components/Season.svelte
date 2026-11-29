<script>
  // Winter look of the player area (branding.season: none | auto | winter, see lib/season.svelte.js): gentle snow, a
  // string of lights under the top bar, a winter night behind the page (sky, stars, aurora, snowy hills with firs and a
  // lit house; the tiles get a stronger shadow), a hat on the logo (TopBar) and - only from the 1st Sunday of Advent to the 6th of January - an Advent wreath hanging from the bar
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
  // Background scene: stars, three snowy hills (far, middle, near) and firs standing on the two back ones
  const STARS = Array.from({ length: 70 }, () => ({
    x: rand() * 100, y: rand() * 55, r: 1 + rand() * 1.8, delay: -rand() * 6, duration: 3 + rand() * 4,
  }));
  const hill = (base, amp, waves, phase) => {
    let d = `M0 320 L0 ${base}`;
    for (let x = 0; x <= 1600; x += 40) {
      const y = base - amp * Math.sin((x / 1600) * Math.PI * waves + phase) - amp * 0.4 * Math.sin((x / 1600) * Math.PI * waves * 2.3);
      d += ` L${x} ${y.toFixed(1)}`;
    }
    return d + ' L1600 320 Z';
  };
  const HILLS = [hill(205, 28, 3, 0.6), hill(245, 22, 2.2, 2.1), hill(292, 12, 4, 1)];
  const hillY = (base, amp, waves, phase, x) =>
    base - amp * Math.sin((x / 1600) * Math.PI * waves + phase) - amp * 0.4 * Math.sin((x / 1600) * Math.PI * waves * 2.3);
  const HOUSE_Y = Math.round(hillY(245, 22, 2.2, 2.1, 1466)) - 26;
  const TREES = [];
  for (let k = 0; k < 40; k++) {
    const x = 20 + rand() * 1560;
    TREES.push({ far: true, x, y: hillY(205, 28, 3, 0.6, x) + 4, h: 34 + rand() * 26 });
  }
  for (let k = 0; k < 22; k++) {
    const x = 30 + rand() * 1540;
    if (x > 1410 && x < 1520) continue; // room for the house
    TREES.push({ far: false, x, y: hillY(245, 22, 2.2, 2.1, x) + 6, h: 52 + rand() * 34 });
  }
  // a fir: three layers of branches and a trunk
  const tree = ({ x, y, h }) => {
    const w = h * 0.42;
    let d = `M${x - w * 0.12} ${y} h${w * 0.24} v${-h * 0.14} h${-w * 0.24} Z`;
    for (const [top, bottom, half] of [[0, 0.45, 0.55], [0.25, 0.7, 0.8], [0.5, 0.88, 1]]) {
      d += ` M${x} ${y - h + top * h} L${x + w * half} ${y - h * 0.12 - (1 - bottom) * h} L${x - w * half} ${y - h * 0.12 - (1 - bottom) * h} Z`;
    }
    return d;
  };
  // snow on the branches of the near firs
  const treeSnow = ({ x, y, h }) => {
    const w = h * 0.42;
    let d = '';
    for (const [top, half] of [[0, 0.22], [0.25, 0.3], [0.5, 0.36]]) {
      const ty = y - h + top * h;
      d += ` M${x} ${ty} L${x + w * half} ${ty + h * 0.16} Q ${x} ${ty + h * 0.1} ${x - w * half} ${ty + h * 0.16} Z`;
    }
    return d;
  };
  const BERRIES =[[12, 106], [24, 113], [39, 116], [52, 115], [66, 113], [78, 106], [30, 110], [60, 111]];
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
  <!-- Winter night behind the page: sky, stars, a slow aurora, snowy hills with firs and a little lit house -->
  <div class="scene" aria-hidden="true">
    <div class="aurora a1"></div>
    <div class="aurora a2"></div>
    {#each STARS as s, i (i)}
      <span class="star" style="left: {s.x}%; top: {s.y}%; width: {s.r}px; height: {s.r}px; animation-delay: {s.delay}s; animation-duration: {s.duration}s"></span>
    {/each}
    <svg class="land" viewBox="0 0 1600 320" preserveAspectRatio="xMidYMax slice">
      <path class="hill far" d={HILLS[0]} />
      {#each TREES.filter((tr) => tr.far) as tr, i (i)}
        <path class="tree far" d={tree(tr)} />
      {/each}
      <path class="hill mid" d={HILLS[1]} />
      <g class="house" transform="translate(1440 {HOUSE_Y})">
        <path class="house-roof" d="M-4 0 L 26 -22 L 56 0 Z" />
        <rect class="house-wall" x="2" y="0" width="48" height="30" />
        <path class="house-snow" d="M-6 1 L 26 -24 L 58 1 L 54 3 L 26 -19 L -2 3 Z" />
        <rect class="window" x="10" y="8" width="10" height="10" />
        <rect class="window" x="32" y="8" width="10" height="10" />
        <rect class="chimney" x="38" y="-20" width="7" height="12" />
        <circle class="smoke s1" cx="41" cy="-26" r="4" />
        <circle class="smoke s2" cx="44" cy="-36" r="5" />
        <circle class="smoke s3" cx="40" cy="-48" r="6" />
      </g>
      {#each TREES.filter((tr) => !tr.far) as tr, i (i)}
        <path class="tree" d={tree(tr)} />
        <path class="tree-snow" d={treeSnow(tr)} />
      {/each}
      <path class="hill near" d={HILLS[2]} />
    </svg>
  </div>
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
  /* Winter night behind everything: kept dark and low in contrast so the tiles stand in front of it */
  .scene {
    --sky-top: #070d1c;
    --sky-low: #142640;
    --hill-far: #2a3a55;
    --hill-mid: #3b4d6b;
    --hill-near: #56698a;
    --tree-far: #1a2a3c;
    --tree: #14301f;
    --tree-snow: #c9d6ea;
    position: fixed;
    inset: 0;
    z-index: -1;
    pointer-events: none;
    overflow: hidden;
    background: linear-gradient(180deg, var(--sky-top) 0%, var(--sky-low) 70%, var(--sky-low) 100%);
  }
  .star {
    position: absolute;
    border-radius: 50%;
    background: #fff;
    opacity: 0.7;
    animation: star 4s ease-in-out infinite;
  }
  @keyframes star {
    0%, 100% { opacity: 0.25; }
    50% { opacity: 0.85; }
  }
  .aurora {
    position: absolute;
    left: -20%;
    width: 140%;
    height: 45vh;
    filter: blur(50px);
    opacity: 0.28;
    animation: aurora 38s ease-in-out infinite alternate;
  }
  .aurora.a1 {
    top: 4vh;
    background: radial-gradient(40% 50% at 30% 50%, #2fbf71, transparent 70%),
      radial-gradient(30% 40% at 70% 40%, #1f8fbf, transparent 70%);
  }
  .aurora.a2 {
    top: 14vh;
    opacity: 0.16;
    background: radial-gradient(35% 45% at 60% 50%, #c23a52, transparent 70%);
    animation-duration: 52s;
    animation-direction: alternate-reverse;
  }
  @keyframes aurora {
    from { transform: translateX(-6%) skewX(-6deg); }
    to { transform: translateX(6%) skewX(6deg); }
  }
  .land {
    position: absolute;
    left: 0;
    right: 0;
    bottom: 0;
    width: 100%;
    height: 34vh;
  }
  .hill.far { fill: var(--hill-far); }
  .hill.mid { fill: var(--hill-mid); }
  .hill.near { fill: var(--hill-near); }
  .tree.far { fill: var(--tree-far); }
  .tree { fill: var(--tree); }
  .tree-snow { fill: var(--tree-snow); opacity: 0.45; }
  .house-wall { fill: #5a3b2a; }
  .house-roof { fill: #3a2418; }
  .house-snow { fill: var(--tree-snow); }
  .chimney { fill: #4a2f22; }
  .window {
    fill: #ffc85a;
    animation: window 6s ease-in-out infinite;
  }
  @keyframes window {
    0%, 100% { opacity: 1; }
    50% { opacity: 0.8; }
  }
  .smoke {
    fill: rgb(220 230 245 / 30%);
    animation: smoke 6s ease-out infinite;
  }
  .smoke.s2 { animation-delay: -2s; }
  .smoke.s3 { animation-delay: -4s; }
  @keyframes smoke {
    from { transform: translate(0, 10px); opacity: 0.5; }
    to { transform: translate(8px, -16px); opacity: 0; }
  }
  @media (prefers-color-scheme: light) {
    .scene {
      --sky-top: #b9cde6;
      --sky-low: #e4edf8;
      --hill-far: #d3dfef;
      --hill-mid: #e3ebf6;
      --hill-near: #f4f8fd;
      --tree-far: #9fb3c9;
      --tree: #4d7a5d;
      --tree-snow: #ffffff;
    }
    .star { display: none; }
    .aurora { opacity: 0.14; }
  }

  /* the page itself lets the scene through */
  :global(html.season-full),
  :global(html.season-full body) {
    background: transparent;
  }

  /* The tiles stand clearly in front of the scene */
  :global(html.season-full .card),
  :global(html.season-full .mr-tile) {
    box-shadow: 0 2px 4px rgb(0 0 0 / 25%), 0 14px 36px rgb(0 0 0 / 38%);
  }
  @media (prefers-color-scheme: light) {
    :global(html.season-full .card),
    :global(html.season-full .mr-tile) {
      box-shadow: 0 1px 3px rgb(20 40 70 / 12%), 0 12px 32px rgb(20 40 70 / 16%);
    }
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

  @media (prefers-color-scheme: light) {
    .snow span {
      background: #fff;
      box-shadow: 0 0 3px rgb(80 130 200 / 55%);
    }
  }
  @media (prefers-reduced-motion: reduce) {
    .snow {
      display: none;
    }
    .bulb,
    .flame,
    .wreath,
    .star,
    .aurora,
    .window,
    .smoke {
      animation: none;
    }
  }
</style>
