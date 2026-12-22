// iOS 7, PORTRAIT: "the day everything became light".
// We begin in a dim workshop of 2012: stitched leather, green felt, brushed metal, a wooden shelf under a small lamp, a
// glossy apple with a glass highlight. The robot drops the seed into its jar, reaches up and touches the apple; a thin line
// of light runs over everything from there. Gloss, stitches and grain peel off as foil flakes, the materials turn into
// flat colour fields, the fields part in depth and a soft sky opens behind them with slowly drifting frosted glass. The
// robot itself is now a thin white drawing, the apple one hairline, the tree grows in hairlines and bears round-cornered
// colour tiles. The wait: it breathes, the glass drifts, now and then it taps a disc, which ripples; a shimmer runs along the
// line it sits on. The end: the robot takes the end of the line and slides it aside as one opens a lock (the app then slides
// the whole field away, BootPainter).
// Full bleed: the picture is the whole screen (opaque), drawn under the ring; a 2D composition, with the robot of the other
// stories (droid3d.js) for the shaded part. The layout value of a frame is how far the world is flat (the app draws the ring
// thin and white on the light sky).
(function () {
  const K = Kit, X = K.X, T = K.T, V3 = K.V3, cl = K.cl, sm = K.sm, back = K.back, D = K.D, W = K.W, H = K.H;
  const lerp = (a, b, k) => a + (b - a) * k, bump = x => Math.sin(Math.PI * cl(x)), out3 = x => 1 - Math.pow(1 - cl(x), 3);
  const up = (t, a, d) => sm(cl((t - a) / d));
  let rs = 4242; const rnd = () => { rs = (rs * 16807) % 2147483647; return rs / 2147483647; };
  const TAU = Math.PI * 2;

  // ---- time ----
  const TS = 7.2, TAIL = 1.8, TE = TS + TAIL, LOOP = 6.0, END = 1.2;
  const T_SEED = 0.45, T_REACH = 2.45, T_TOUCH = 3.05, T_SWEEP = 3.1, SWEEP = 1.35, T_PART = 4.0, T_TREE = 4.7;

  // ---- the frame: 1320 x 2640 of composition, the ring's middle at (660, 990) with a radius of 450 ----
  const CX = 660, CY = 990, RY = 958, KU = 2.74;      // the robot's middle on screen (droid y 62) and its pixels per unit
  const PY = 62, ARM_UP = 3.3;
  const sx = x => CX + x * KU, sy = y => RY - (y - PY) * KU;
  const LINE_Y = sy(-76) + 30, LINE_X0 = 392, LINE_X1 = 928;
  const APPLE = { x: 903, y: 682, r: 52 }, SHELF_Y = APPLE.y + 66;

  const mk = (w, h) => { const c = document.createElement('canvas'); c.width = w; c.height = h; return c; };
  const rr = (g, x, y, w, h, r) => { g.beginPath(); g.roundRect(x, y, w, h, r); };
  const lin = (g, x0, y0, x1, y1, stops) => { const l = g.createLinearGradient(x0, y0, x1, y1); stops.forEach(s => l.addColorStop(s[0], s[1])); return l; };
  const rad = (g, x, y, r0, r1, stops) => { const l = g.createRadialGradient(x, y, r0, x, y, r1); stops.forEach(s => l.addColorStop(s[0], s[1])); return l; };

  // =====================================================================================================================
  // The workshop of 2012: materials, painted once.
  // =====================================================================================================================
  const noise = (g, x, y, w, h, n, col, a, sz) => { g.save(); g.beginPath(); g.rect(x, y, w, h); g.clip(); for (let i = 0; i < n; i++) { g.globalAlpha = a * rnd(); g.fillStyle = col[(rnd() * col.length) | 0]; g.beginPath(); g.ellipse(x + rnd() * w, y + rnd() * h, sz * (0.4 + rnd()), sz * (0.4 + rnd()) * 0.7, rnd() * 3, 0, TAU); g.fill(); } g.restore(); };
  function stitches(g, x, y, w, h, r) {
    g.save(); g.setLineDash([22, 13]); g.lineCap = 'round';
    g.lineWidth = 7; g.strokeStyle = 'rgba(0,0,0,.55)'; rr(g, x, y + 4, w, h, r); g.stroke();
    g.lineWidth = 5.5; g.strokeStyle = '#d9b074'; rr(g, x, y, w, h, r); g.stroke();
    g.lineWidth = 1.6; g.strokeStyle = 'rgba(255,240,205,.8)'; rr(g, x, y - 1.5, w, h, r); g.stroke(); g.restore();
  }
  function leather(g, x, y, w, h, base, grain) {
    g.fillStyle = base; g.fillRect(x, y, w, h);
    noise(g, x, y, w, h, w * h / 190, ['#000000', '#000000', grain], 0.33, 5.5);
    noise(g, x, y, w, h, w * h / 900, ['#e0a878'], 0.13, 4);
  }
  function wood(g, x, y, w, h, light, dark) {
    g.fillStyle = lin(g, x, y, x, y + h, [[0, light], [1, dark]]); g.fillRect(x, y, w, h);
    g.save(); g.beginPath(); g.rect(x, y, w, h); g.clip();
    for (let i = 0; i < h / 3.2; i++) { const yy = y + rnd() * h, amp = 2 + rnd() * 7, f = 0.004 + rnd() * 0.008, ph = rnd() * 9; g.beginPath(); for (let xx = x; xx <= x + w + 20; xx += 20) { const v = yy + amp * Math.sin(xx * f + ph) + 3 * Math.sin(xx * f * 3.3 + ph * 2); xx === x ? g.moveTo(xx, v) : g.lineTo(xx, v); }
      g.strokeStyle = rnd() < 0.72 ? 'rgba(40,14,2,' + (0.1 + rnd() * 0.3) + ')' : 'rgba(255,200,140,' + (0.05 + rnd() * 0.13) + ')'; g.lineWidth = 0.8 + rnd() * 3.4; g.stroke(); }
    for (let i = 0; i < 3; i++) { const kx = x + rnd() * w, ky = y + h * (0.25 + rnd() * 0.5); for (let j = 4; j > 0; j--) { g.beginPath(); g.ellipse(kx, ky, j * 8 + 3, j * 2.6 + 1, 0, 0, TAU); g.strokeStyle = 'rgba(46,18,4,.34)'; g.lineWidth = 1.6; g.stroke(); } }
    g.restore();
  }
  function screw(g, x, y) {
    g.fillStyle = 'rgba(0,0,0,.5)'; g.beginPath(); g.arc(x, y + 3, 17, 0, TAU); g.fill();
    g.fillStyle = rad(g, x - 5, y - 7, 1, 22, [[0, '#f2efe8'], [0.45, '#a9a49b'], [1, '#48443f']]); g.beginPath(); g.arc(x, y, 15, 0, TAU); g.fill();
    g.strokeStyle = '#3b3733'; g.lineWidth = 4.5; g.beginPath(); g.moveTo(x - 9, y + 5); g.lineTo(x + 9, y - 5); g.stroke();
    g.strokeStyle = 'rgba(255,255,255,.5)'; g.lineWidth = 1.5; g.beginPath(); g.moveTo(x - 8, y + 8); g.lineTo(x + 10, y - 2); g.stroke();
  }
  function brushed(g, x, y, w, h) {
    g.fillStyle = lin(g, x, y, x, y + h, [[0, '#d8d4cc'], [0.1, '#8d8981'], [0.45, '#b4b0a7'], [0.75, '#6f6b64'], [1, '#4a4742']]); g.fillRect(x, y, w, h);
    g.save(); g.beginPath(); g.rect(x, y, w, h); g.clip(); for (let i = 0; i < h * 5; i++) { const yy = y + rnd() * h, xx = x + rnd() * w, len = 60 + rnd() * 380; g.fillStyle = rnd() < 0.5 ? 'rgba(255,255,255,' + rnd() * 0.3 + ')' : 'rgba(30,26,20,' + rnd() * 0.28 + ')'; g.fillRect(xx - len / 2, yy, len, 1 + rnd()); }
    g.fillStyle = lin(g, x, y, x + w, y, [[0, 'rgba(255,255,255,0)'], [0.28, 'rgba(255,255,255,.24)'], [0.4, 'rgba(255,255,255,0)'], [0.72, 'rgba(255,255,255,.14)'], [0.85, 'rgba(255,255,255,0)']]); g.fillRect(x, y, w, h); g.restore();
  }
  // the five pieces of the bench: each is painted in full, and in flat colour for after the line of light
  const WALL_B = 1090, BENCH_T = LINE_Y - 6;            // the leather wall ends behind the bench's top
  const PIECES = [
    { id: 'wall', depth: 0.35, x: -60, y: -60, w: W + 120, h: BENCH_T + 80, flat: '#4b4a9b' },
    { id: 'shelf', depth: 0.8, x: 790, y: SHELF_Y, w: 620, h: 78, flat: '#ff9f5a' },
    { id: 'felt', depth: 1.0, x: -60, y: BENCH_T, w: W + 120, h: 96, flat: '#2fb8ab' },
    { id: 'apron', depth: 1.35, x: -60, y: BENCH_T + 96, w: W + 120, h: 94, flat: '#f26d7d' },
    { id: 'drawer', depth: 1.7, x: -60, y: BENCH_T + 190, w: W + 120, h: H - BENCH_T - 130, flat: '#6b3f7d' },
  ];
  PIECES.forEach(p => {
    const c = mk(p.w, p.h + 40), g = c.getContext('2d'); p.img = c; g.translate(-p.x, -p.y);
    if (p.id === 'wall') {
      leather(g, p.x, p.y, p.w, p.h, '#38231a', '#6d4632');
      // a stitched panel pressed into the wall, its stitches clear of the panel's edges
      g.save(); g.lineWidth = 16; g.strokeStyle = 'rgba(0,0,0,.45)'; rr(g, 70, 190, W - 140, 1010, 70); g.stroke(); g.lineWidth = 3; g.strokeStyle = 'rgba(255,205,160,.2)'; rr(g, 70, 201, W - 140, 1010, 70); g.stroke(); g.restore();
      stitches(g, 108, 228, W - 216, 940, 46);
    } else if (p.id === 'shelf') {
      g.save(); g.shadowColor = 'rgba(0,0,0,.65)'; g.shadowBlur = 40; g.shadowOffsetY = 34; g.fillStyle = '#4a250f'; g.fillRect(p.x, p.y, p.w, 62); g.restore();
      wood(g, p.x, p.y, p.w, 22, '#d08a4c', '#a9642f'); wood(g, p.x, p.y + 22, p.w, 42, '#8c4d22', '#4f2810');
      g.fillStyle = 'rgba(255,225,180,.75)'; g.fillRect(p.x, p.y + 21, p.w, 2.5); g.fillStyle = 'rgba(0,0,0,.5)'; g.fillRect(p.x, p.y, 4, 64);
    } else if (p.id === 'felt') {
      g.fillStyle = lin(g, 0, p.y, 0, p.y + p.h, [[0, '#2f7a47'], [1, '#17482c']]); g.fillRect(p.x, p.y, p.w, p.h);
      noise(g, p.x, p.y, p.w, p.h, p.w * p.h / 42, ['#0c2e1b', '#57a870', '#0c2e1b'], 0.55, 2.4);
      g.fillStyle = 'rgba(200,255,215,.28)'; g.fillRect(p.x, p.y, p.w, 4); stitches(g, p.x - 40, p.y + 68, p.w + 80, 200, 20);
    } else if (p.id === 'apron') {
      brushed(g, p.x, p.y, p.w, p.h); g.fillStyle = '#fbf8f0'; g.fillRect(p.x, p.y, p.w, 3); g.fillStyle = 'rgba(0,0,0,.6)'; g.fillRect(p.x, p.y + p.h - 5, p.w, 5);
      [70, 390, 930, 1250].forEach(x => screw(g, x, p.y + 48));
    } else {
      wood(g, p.x, p.y, p.w, p.h, '#6a371a', '#2a1307');
      g.fillStyle = lin(g, 0, p.y, 0, p.y + 40, [[0, 'rgba(0,0,0,.65)'], [1, 'rgba(0,0,0,0)']]); g.fillRect(p.x, p.y, p.w, 40);
      // the drawer: a leather front with a stitched edge and a brass handle, below the words
      const dy = p.y + 340;
      g.save(); g.shadowColor = 'rgba(0,0,0,.7)'; g.shadowBlur = 36; g.shadowOffsetY = 18; g.fillStyle = '#3a2016'; rr(g, 120, dy, W - 240, 360, 34); g.fill(); g.restore();
      g.save(); rr(g, 120, dy, W - 240, 360, 34); g.clip(); leather(g, 120, dy, W - 240, 360, '#40251a', '#7b5138'); g.fillStyle = lin(g, 0, dy, 0, dy + 170, [[0, 'rgba(255,225,190,.17)'], [1, 'rgba(255,225,190,0)']]); g.fillRect(120, dy, W - 240, 170); g.restore();
      stitches(g, 150, dy + 30, W - 300, 300, 22);
      const hy = dy + 270; g.save(); g.shadowColor = 'rgba(0,0,0,.7)'; g.shadowBlur = 16; g.shadowOffsetY = 12; g.fillStyle = lin(g, 0, hy, 0, hy + 30, [[0, '#ffe7a6'], [0.45, '#c9953c'], [1, '#6d4a14']]); rr(g, 560, hy, 200, 28, 14); g.fill(); g.restore();
      wood(g, p.x, p.y + 700, p.w, p.h - 700, '#4a2511', '#1a0b04'); g.fillStyle = 'rgba(0,0,0,.6)'; for (let y = p.y + 696; y < H; y += 190) g.fillRect(p.x, y, p.w, 7);
    }
  });
  // the apple of 2012: over-shaded, a hard glass highlight
  const applePath = (g, x, y, r) => { g.beginPath(); g.moveTo(x, y - r * 0.7);
    g.bezierCurveTo(x + r * 0.55, y - r * 1.04, x + r * 1.14, y - r * 0.56, x + r * 1.12, y + r * 0.1); g.bezierCurveTo(x + r * 1.1, y + r * 0.74, x + r * 0.58, y + r * 1.02, x, y + r * 1.0);
    g.bezierCurveTo(x - r * 0.58, y + r * 1.02, x - r * 1.1, y + r * 0.74, x - r * 1.12, y + r * 0.1); g.bezierCurveTo(x - r * 1.14, y - r * 0.56, x - r * 0.55, y - r * 1.04, x, y - r * 0.7); g.closePath(); };
  function glossApple(g, glint) {
    const { x, y, r } = APPLE;
    g.save(); g.fillStyle = rad(g, x, y + r, 4, r * 1.5, [[0, 'rgba(0,0,0,.6)'], [1, 'rgba(0,0,0,0)']]); g.beginPath(); g.ellipse(x, y + r, r * 1.5, r * 0.28, 0, 0, TAU); g.fill();
    applePath(g, x, y, r); g.fillStyle = rad(g, x - r * 0.35, y - r * 0.3, r * 0.1, r * 1.65, [[0, '#ff8a5c'], [0.35, '#e3231f'], [0.78, '#8d0712'], [1, '#43020a']]); g.fill();
    g.save(); g.clip(); g.fillStyle = rad(g, x + r * 0.3, y + r * 1.15, 0, r, [[0, 'rgba(255,170,60,.75)'], [1, 'rgba(255,170,60,0)']]); g.fillRect(x - r * 1.3, y - r, r * 2.6, r * 2.3);
    g.fillStyle = lin(g, 0, y - r * 0.9, 0, y - r * 0.02, [[0, 'rgba(255,255,255,.95)'], [1, 'rgba(255,255,255,.14)']]); g.beginPath(); g.ellipse(x, y - r * 0.46, r * 0.74, r * 0.43, 0, 0, TAU); g.fill(); g.restore();
    g.strokeStyle = '#5b3414'; g.lineWidth = 9; g.lineCap = 'round'; g.beginPath(); g.moveTo(x, y - r * 0.62); g.quadraticCurveTo(x + 2, y - r * 1.05, x + r * 0.25, y - r * 1.28); g.stroke();
    g.fillStyle = lin(g, x, y - r * 1.4, x + r, y - r * 0.9, [[0, '#a7e06a'], [1, '#2f7a24']]); g.beginPath(); g.moveTo(x + 6, y - r * 0.98); g.quadraticCurveTo(x + r * 0.5, y - r * 1.62, x + r * 1.02, y - r * 1.2); g.quadraticCurveTo(x + r * 0.58, y - r * 0.82, x + 6, y - r * 0.98); g.fill();
    if (glint > 0) { g.globalCompositeOperation = 'lighter'; g.globalAlpha = glint; g.fillStyle = rad(g, x - r * 0.55, y - r * 0.1, 0, r * 1.3, [[0, 'rgba(255,250,225,1)'], [0.2, 'rgba(255,220,150,.55)'], [1, 'rgba(255,190,100,0)']]); g.fillRect(x - r * 2, y - r * 1.6, r * 4, r * 3.2);
      g.strokeStyle = '#fff'; g.lineWidth = 4; g.beginPath(); g.moveTo(x - r * 0.55 - 60 * glint, y - r * 0.1); g.lineTo(x - r * 0.55 + 60 * glint, y - r * 0.1); g.moveTo(x - r * 0.55, y - r * 0.1 - 60 * glint); g.lineTo(x - r * 0.55, y - r * 0.1 + 60 * glint); g.stroke(); }
    g.restore();
  }
  // the small lamp: a brass dome on a bent neck, hung from the top left
  const LAMP = { x: 330, y: 560 };
  function lamp(g) {
    g.save(); g.lineCap = 'round';
    g.strokeStyle = '#3f2c10'; g.lineWidth = 22; g.beginPath(); g.moveTo(-30, 330); g.bezierCurveTo(130, 300, 300, 340, LAMP.x, LAMP.y - 70); g.stroke();
    g.strokeStyle = '#c99a45'; g.lineWidth = 12; g.stroke(); g.strokeStyle = 'rgba(255,240,200,.6)'; g.lineWidth = 3; g.stroke();
    g.translate(LAMP.x, LAMP.y); g.rotate(-0.42);
    g.shadowColor = 'rgba(0,0,0,.6)'; g.shadowBlur = 30; g.shadowOffsetY = 20;
    g.fillStyle = lin(g, -92, 0, 92, 0, [[0, '#6d4a14'], [0.28, '#ffe39a'], [0.5, '#c08c34'], [0.8, '#8c6120'], [1, '#4c320c']]);
    g.beginPath(); g.moveTo(-96, 30); g.bezierCurveTo(-92, -100, 92, -100, 96, 30); g.closePath(); g.fill(); rr(g, -26, -92, 52, 30, 8); g.fill();
    g.shadowColor = 'transparent'; g.fillStyle = '#fff3c9'; g.beginPath(); g.ellipse(0, 31, 90, 17, 0, 0, TAU); g.fill(); g.restore();
  }
  // the light and the dark of the room, over the materials
  function roomLight(g, on) {
    g.save();
    g.fillStyle = 'rgba(8,4,8,' + (0.28 + 0.6 * (1 - on)) + ')'; g.fillRect(0, 0, W, H);
    g.globalCompositeOperation = 'lighter'; g.globalAlpha = on;
    g.fillStyle = lin(g, LAMP.x, LAMP.y, 700, 1350, [[0, 'rgba(255,190,100,.20)'], [1, 'rgba(255,170,80,0)']]); g.beginPath(); g.moveTo(LAMP.x - 68, LAMP.y + 66); g.lineTo(LAMP.x + 98, LAMP.y - 8); g.lineTo(1180, 1420); g.lineTo(230, 1430); g.closePath(); g.filter = 'blur(34px)'; g.fill(); g.filter = 'none';
    g.fillStyle = rad(g, 640, 1180, 20, 640, [[0, 'rgba(255,176,88,.26)'], [1, 'rgba(255,150,60,0)']]); g.fillRect(0, 0, W, H);
    g.fillStyle = rad(g, LAMP.x + 20, LAMP.y + 40, 4, 190, [[0, 'rgba(255,236,180,.8)'], [0.25, 'rgba(255,210,130,.25)'], [1, 'rgba(255,190,90,0)']]); g.fillRect(0, 0, W, H);
    g.globalCompositeOperation = 'source-over'; g.globalAlpha = 1;
    g.fillStyle = rad(g, 640, 1000, 420, 1560, [[0, 'rgba(0,0,0,0)'], [1, 'rgba(0,0,0,.74)']]); g.fillRect(0, 0, W, H);
    g.restore();
  }

  // =====================================================================================================================
  // The light world: the sky, blurred light and frosted glass.
  // =====================================================================================================================
  const sky = mk(W, H); { const g = sky.getContext('2d');
    g.fillStyle = lin(g, 0, 0, 0, H, [[0, '#0b2a4a'], [0.17, '#12647c'], [0.33, '#2a86a4'], [0.46, '#4d5fae'], [0.57, '#56408f'], [0.69, '#744291'], [0.79, '#d5617f'], [0.89, '#ff8a68'], [1, '#ffb46a']]); g.fillRect(0, 0, W, H);
    const blob = (x, y, r, c, a) => { g.globalAlpha = a; g.fillStyle = rad(g, x, y, 0, r, [[0, c], [1, c + '00']]); g.fillRect(x - r, y - r, 2 * r, 2 * r); };
    g.globalCompositeOperation = 'screen'; blob(1150, 380, 620, '#3fd6c0', 0.55); blob(90, 800, 560, '#4a86ff', 0.45); blob(1230, 1350, 600, '#b06bff', 0.42); blob(120, 2050, 700, '#ff6f91', 0.55); blob(1150, 2420, 700, '#ffd07a', 0.6); blob(660, 930, 520, '#7fe8ff', 0.16);
    g.globalCompositeOperation = 'source-over'; g.globalAlpha = 1; }
  // the orbs of light behind the glass: they are what the glass blurs
  const ORBS = [{ x: 190, y: 560, r: 150, c: '#ffb25e', d: 0.45, ph: 0.3 }, { x: 1120, y: 850, r: 120, c: '#ff6e86', d: 0.6, ph: 2.1 }, { x: 250, y: 1960, r: 170, c: '#8d6bff', d: 0.55, ph: 4.0 }, { x: 1020, y: 2130, r: 130, c: '#ffd27a', d: 0.75, ph: 5.2 }, { x: 860, y: 250, r: 90, c: '#69f0d8', d: 0.3, ph: 1.2 }];
  // the frosted discs, far to near (d is their share of the tilt); the second is the one the robot taps
  const DISCS = [
    { x: 150, y: 420, r: 250, d: 0.5, ph: 1.1 }, { x: 1130, y: 1190, r: 150, d: 1.25, ph: 0.0 }, { x: 1110, y: 300, r: 130, d: 0.8, ph: 3.3 },
    { x: 130, y: 2180, r: 280, d: 1.5, ph: 2.4 }, { x: 1180, y: 1900, r: 220, d: 1.0, ph: 4.6 }, { x: 640, y: 2560, r: 200, d: 1.8, ph: 5.8 }];
  // how the layers stand when the phone is tilted: tx, ty in pixels for a layer of depth 1; drift: each disc's own slow float
  const discAt = (i, st) => { const d = DISCS[i]; return { x: d.x + st.tx * d.d + 16 * (Math.sin(st.ph + d.ph) - Math.sin(d.ph)), y: d.y + st.ty * d.d + 22 * (Math.cos(st.ph + d.ph) - Math.cos(d.ph)), r: d.r }; };
  const orbC = mk(W / 4, H / 4), og = orbC.getContext('2d');
  const tmp = mk(W / 4, H / 4), tg = tmp.getContext('2d');
  // the sky and its orbs at a quarter, then a blurred copy of that for the glass
  function drawSky(g, st, show) {
    og.clearRect(0, 0, W / 4, H / 4); og.drawImage(sky, st.tx * 0.2 / 4 - 10, st.ty * 0.2 / 4 - 10, W / 4 + 20, H / 4 + 20);
    ORBS.forEach(o => { const x = (o.x + st.tx * o.d + 30 * (Math.sin(st.ph + o.ph) - Math.sin(o.ph))) / 4, y = (o.y + st.ty * o.d + 24 * (Math.cos(st.ph + o.ph) - Math.cos(o.ph))) / 4, r = o.r / 4 * show;
      og.globalAlpha = 0.62; og.fillStyle = rad(og, x, y, 0, r, [[0, o.c], [0.72, o.c + 'd0'], [1, o.c + '00']]); og.fillRect(x - r, y - r, 2 * r, 2 * r); og.globalAlpha = 1; });
    g.drawImage(orbC, 0, 0, W, H);
    tg.clearRect(0, 0, W / 4, H / 4); tg.filter = 'blur(14px) saturate(1.35)'; tg.drawImage(orbC, 0, 0); tg.filter = 'none';
  }
  function glassDisc(g, x, y, r, a) {
    if (a <= 0 || r < 2) return;
    g.save(); g.globalAlpha = a;
    g.save(); g.shadowColor = 'rgba(14,8,50,.30)'; g.shadowBlur = 70; g.shadowOffsetY = 26; g.fillStyle = 'rgba(40,30,90,.10)'; g.beginPath(); g.arc(x, y, r, 0, TAU); g.fill(); g.restore();
    g.beginPath(); g.arc(x, y, r, 0, TAU); g.save(); g.clip(); g.drawImage(tmp, -W * 0.04, -H * 0.04, W * 1.08, H * 1.08);
    g.fillStyle = lin(g, x - r, y - r, x + r * 0.4, y + r, [[0, 'rgba(255,255,255,.27)'], [0.6, 'rgba(255,255,255,.09)'], [1, 'rgba(255,255,255,.14)']]); g.fillRect(x - r, y - r, 2 * r, 2 * r); g.restore();
    g.lineWidth = 3; g.strokeStyle = lin(g, x - r, y - r, x + r, y + r, [[0, 'rgba(255,255,255,.85)'], [0.45, 'rgba(255,255,255,.12)'], [1, 'rgba(255,255,255,.45)']]); g.beginPath(); g.arc(x, y, r - 1.5, 0, TAU); g.stroke();
    g.restore();
  }

  // =====================================================================================================================
  // The drawn robot: the same robot in one thin white line. pose: {arm: [left, right] (radians out from hanging), look: [x, y]
  // of the eyes, blink, breath (share), lean (radians), reach: null or a point the right hand is at}
  // =====================================================================================================================
  const HAIR = 5;
  const stroke = (g, w, a) => { g.strokeStyle = 'rgba(255,255,255,' + (a === undefined ? 0.97 : a) + ')'; g.lineWidth = w || HAIR; g.lineCap = 'round'; g.lineJoin = 'round'; };
  // a path drawn up to a share k of its length
  function drawn(g, len, k) { if (k >= 1) { g.setLineDash([]); return true; } if (k <= 0) return false; g.setLineDash([len * k, len * 2]); return true; }
  const squircle = (g, x, y, s, a) => { g.save(); g.translate(x, y); g.rotate(a || 0); rr(g, -s / 2, -s / 2, s, s, s * 0.34); g.restore(); };
  // the tree in its belly, in droid units: branches as quadratic curves [from, control, to, begins, takes]
  const TREE = [
    [[0, -70], [-6, -46], [0, -26], 0.00, 0.30], [[0, -26], [5, -10], [0, 4], 0.26, 0.20],
    [[-1, -36], [-18, -32], [-40, -14], 0.30, 0.28], [[2, -28], [22, -24], [42, -6], 0.36, 0.28], [[0, -8], [-14, 2], [-30, 14], 0.46, 0.25], [[1, -6], [12, 8], [28, 20], 0.50, 0.25], [[0, 4], [-2, 16], [2, 28], 0.54, 0.22],
    [[-28, -23], [-44, -24], [-56, -36], 0.56, 0.2], [[30, -15], [46, -18], [58, -32], 0.6, 0.2],
    [[-4, -64], [-18, -68], [-34, -70], 0.10, 0.25], [[1, -66], [16, -70], [34, -68], 0.14, 0.25]];
  // fruit: [x, y, size, colour, turn]
  const FRUIT = [[-42, -10, 19, ['#ffa36a', '#ff5e76'], -0.12], [44, -2, 18, ['#ffe27a', '#ff9d4d'], 0.14], [-32, 20, 17, ['#7ff3d6', '#1fb6c9'], 0.08], [31, 25, 19, ['#ff8fd0', '#b05cff'], -0.09], [2, 37, 16, ['#ffd0a0', '#ff7a6b'], 0.05], [-60, -42, 14, ['#b9a4ff', '#6a7bff'], 0.16], [62, -38, 14, ['#8ee6ff', '#4a8dff'], -0.16]];
  const qpt = (a, b, c, t) => [(1 - t) * (1 - t) * a[0] + 2 * t * (1 - t) * b[0] + t * t * c[0], (1 - t) * (1 - t) * a[1] + 2 * t * (1 - t) * b[1] + t * t * c[1]];
  function drawnTree(g, k, sway, tiles) {
    g.save(); stroke(g, 4.5, 0.92);
    TREE.forEach((b, i) => { const q = cl((k - b[3]) / b[4]); if (q <= 0) return; g.beginPath(); for (let j = 0; j <= 20; j++) { const t = q * j / 20, p = qpt(b[0], b[1], b[2], t), s = sway * Math.max(0, p[1] + 40) / 60; j ? g.lineTo(sx(p[0] + s), sy(p[1])) : g.moveTo(sx(p[0] + s), sy(p[1])); } g.lineWidth = i < 2 ? 6 : 4; g.stroke(); });
    // the soil as one line, and the seed's place
    const q = cl(k / 0.2); if (q > 0) { stroke(g, 3.5, 0.62); g.beginPath(); g.moveTo(sx(-66 * q), sy(-50)); g.quadraticCurveTo(sx(0), sy(-44), sx(66 * q), sy(-50)); g.stroke(); }
    FRUIT.forEach((f, i) => { const q = cl((tiles - i * 0.085) / 0.4); if (q <= 0) return; const s = f[2] * KU * Math.max(0.01, back(q)), x = sx(f[0] + sway * Math.max(0, f[1] + 40) / 60), y = sy(f[1]);
      g.save(); g.shadowColor = f[3][1]; g.shadowBlur = 26; squircle(g, x, y, s, f[4]); g.fillStyle = lin(g, x - s / 2, y - s / 2, x + s / 2, y + s / 2, [[0, f[3][0]], [1, f[3][1]]]); g.fill(); g.restore();
      g.strokeStyle = 'rgba(255,255,255,.75)'; g.lineWidth = 2.5; squircle(g, x, y, s, f[4]); g.stroke(); });
    g.restore();
  }
  // where the robot (and the tree in it) stands: moved, bent, breathing about its feet
  function bodyTransform(g, p) {
    const b = p.breath || 0;
    g.translate(p.go || 0, p.duck || 0);
    g.translate(sx(0), sy(-76)); g.rotate(p.lean || 0); g.scale(1 - b * 0.6, 1 + b); g.translate(-sx(0), -sy(-76));
  }
  function outlineRobot(g, k, p) {
    if (k <= 0) return;
    const go = p.go || 0;
    g.save(); bodyTransform(g, p);
    stroke(g, HAIR); g.shadowColor = 'rgba(20,20,70,.35)'; g.shadowBlur = 16; g.shadowOffsetY = 6;
    // the jar: a faint glass tint and its line
    const body = () => { g.beginPath(); g.moveTo(sx(-84), sy(50)); g.lineTo(sx(84), sy(50)); g.lineTo(sx(84), sy(-40)); g.arc(sx(50), sy(-40), 34 * KU, 0, Math.PI / 2); g.lineTo(sx(-50), sy(-74)); g.arc(sx(-50), sy(-40), 34 * KU, Math.PI / 2, Math.PI); g.closePath(); };
    if (drawn(g, 1900, k * 1.1)) { g.save(); g.shadowColor = 'transparent'; body(); g.fillStyle = 'rgba(255,255,255,' + 0.055 * cl(k * 2 - 1) + ')'; g.fill(); g.restore(); body(); g.stroke(); }
    const head = () => { g.beginPath(); g.moveTo(sx(-84), sy(60)); g.arc(sx(0), sy(60), 84 * KU, Math.PI, TAU); g.closePath(); };
    g.save(); g.translate(0, -(p.nod || 0));
    if (drawn(g, 1400, k * 1.2 - 0.1)) { head(); g.stroke(); }
    if (drawn(g, 120, k * 2 - 0.9)) for (const s of [-1, 1]) { g.beginPath(); g.moveTo(sx(s * 40), sy(131)); g.lineTo(sx(s * 56.4), sy(155)); g.stroke(); }
    g.setLineDash([]);
    const eye = cl(k * 3 - 2), lx = p.look ? p.look[0] : 0, ly = p.look ? p.look[1] : 0;
    if (eye > 0) for (const s of [-1, 1]) { g.fillStyle = 'rgba(255,255,255,' + eye + ')'; g.beginPath(); g.ellipse(sx(s * 37 + lx), sy(94 + ly), 8.2 * KU, 8.2 * KU * Math.max(0.1, 1 - (p.blink || 0)), 0, 0, TAU); g.fill(); }
    g.restore();
    // the arms: capsules hung at the shoulders
    [-1, 1].forEach((s, i) => { if (!drawn(g, 560, k * 1.5 - 0.35)) return; g.save(); g.translate(sx(s * 104), sy(36));
      let ang = -s * (p.arm ? p.arm[i] : 0), len = 70 * KU;
      if (p.reach && p.reachK > 0 && s === (p.hand || 1)) { const dx = p.reach[0] - go - sx(s * 104), dy = p.reach[1] - (p.duck || 0) - sy(36), a2 = Math.atan2(dy, dx) - Math.PI / 2; ang = lerp(ang, a2, p.reachK); len = lerp(len, Math.max(30 * KU, Math.hypot(dx, dy) - 12 * KU), p.reachK); }
      g.rotate(ang); rr(g, -12 * KU, -10 * KU, 24 * KU, len + 22 * KU, 12 * KU); g.stroke(); g.restore(); });
    g.setLineDash([]);
    g.restore();
  }
  // the apple as one stroke (it leaves a small opening where the hand began it, as a drawing does)
  function lineApple(g, k, st) {
    if (k <= 0) return;
    const x = APPLE.x + st.tx * 0.3, y = APPLE.y + st.ty * 0.3 + 4, r = APPLE.r * 0.98;
    g.save(); stroke(g, HAIR); g.shadowColor = 'rgba(20,20,70,.35)'; g.shadowBlur = 14;
    if (drawn(g, 440, k * 1.2)) { applePath(g, x, y, r); g.stroke(); }
    if (drawn(g, 90, k * 3 - 2)) { g.beginPath(); g.moveTo(x, y - r * 0.7); g.quadraticCurveTo(x - 4, y - r * 1.12, x + r * 0.22, y - r * 1.36); g.stroke(); }
    if (drawn(g, 130, k * 3 - 2)) { g.beginPath(); g.moveTo(x + r * 0.06, y - r * 1.16); g.quadraticCurveTo(x - r * 0.3, y - r * 1.5, x - r * 0.72, y - r * 1.26); g.quadraticCurveTo(x - r * 0.36, y - r * 0.9, x + r * 0.06, y - r * 1.16); g.stroke(); }
    g.restore();
  }
  // the line the robot sits on, with its knob at share u of the way; shim: where the shimmer is (0..1, outside: none)
  function lockLine(g, a, u, shim, knobA) {
    if (a <= 0) return;
    const y = LINE_Y, x0 = LINE_X0, x1 = LINE_X1, kx = lerp(x0, x1, u), mid = (x0 + x1) / 2;
    g.save(); g.lineCap = 'round';
    g.strokeStyle = 'rgba(255,255,255,' + 0.78 * a + ')'; g.lineWidth = 4.5; g.beginPath(); g.moveTo(lerp(mid, x0, a), y); g.lineTo(lerp(mid, x1, a), y); g.stroke();
    if (u > 0) { g.strokeStyle = 'rgba(255,255,255,' + a + ')'; g.lineWidth = 7; g.beginPath(); g.moveTo(x0, y); g.lineTo(kx, y); g.stroke(); }
    if (shim > 0 && shim < 1) { const s = lerp(x0 - 120, x1 + 120, shim); g.strokeStyle = lin(g, s - 120, y, s + 120, y, [[0, 'rgba(255,255,255,0)'], [0.5, 'rgba(255,255,255,' + a + ')'], [1, 'rgba(255,255,255,0)']]); g.lineWidth = 10; g.shadowColor = '#fff'; g.shadowBlur = 26; g.beginPath(); g.moveTo(Math.max(x0, s - 120), y); g.lineTo(Math.max(x0, Math.min(x1, s + 120)), y); g.stroke(); }
    if (knobA > 0) { g.shadowColor = 'rgba(20,10,60,.45)'; g.shadowBlur = 20; g.shadowOffsetY = 6; g.fillStyle = 'rgba(255,255,255,' + knobA + ')'; g.beginPath(); g.arc(kx, y, 21 * (0.6 + 0.4 * knobA), 0, TAU); g.fill(); }
    g.restore();
  }

  // =====================================================================================================================
  // The shaded robot (the other stories' one), posed by their own line, with a reach up to the apple
  // =====================================================================================================================
  function shaded(t) {
    const P = 3 * cl((t - T_SEED) / 1.75);                // lid up, the seed in, it sinks and the lid shuts
    D.setLine(P, false, 0, 0);
    X.toss.visible = P > 0;
    const reach = up(t, T_REACH, 0.55), glance = up(t, T_REACH - 0.25, 0.4);
    X.arms[1].rotation.z = ARM_UP * reach - 0.14 * bump((t - T_REACH) / 0.3);
    X.arms[1].scale.y = 1 + 0.5 * up(t, T_REACH + 0.18, 0.42);
    K.gaze(0.2 * glance, 0.06 * glance);
    X.head.rotation.z += -0.06 * glance;
    K.cam(0, PY, 0, CX, RY, KU / 2.7385, 0);
    D.render();
    X.arms[1].scale.y = 1;
  }
  const ROBOT = () => D.canvas;

  // =====================================================================================================================
  // The old world in one canvas, and the foil flakes it breaks into
  // =====================================================================================================================
  const old = mk(W, H), og2 = old.getContext('2d');
  function oldWorld(t) {
    const g = og2, on = up(t, 0.05, 0.5) * (1 - 0.14 * bump((t - 0.34) / 0.14));
    g.clearRect(0, 0, W, H);
    PIECES.forEach(p => g.drawImage(p.img, p.x, p.y));
    lamp(g);
    roomLight(g, on);
    // what stands in the lamp's light: the apple, the robot and its shadow
    g.save(); g.globalAlpha = 0.35 + 0.65 * on;
    g.fillStyle = rad(g, CX + 26, LINE_Y + 4, 10, 330, [[0, 'rgba(0,0,0,.72)'], [1, 'rgba(0,0,0,0)']]); g.save(); g.translate(CX + 26, LINE_Y + 4); g.scale(1, 0.16); g.translate(-CX - 26, -LINE_Y - 4); g.fillRect(CX - 330, LINE_Y - 330, 720, 660); g.restore();
    shaded(t); g.drawImage(ROBOT(), 0, 0, W, H);
    g.filter = 'brightness(' + (0.82 + 0.18 * on) + ')'; glossApple(g, bump((t - T_TOUCH + 0.1) / 0.6)); g.filter = 'none';
    g.restore();
  }
  // the line of light: the old world ends where x * NX + y * NY < s, from the apple outwards as a ring
  const sweepR = t => { const k = cl((t - T_SWEEP) / SWEEP); return 2500 * (0.25 * k + 0.75 * k * k * (3 - 2 * k)); };
  const dist = (x, y) => Math.hypot(x - APPLE.x, y - APPLE.y);
  const tOf = r => { let a = T_SWEEP, b = T_SWEEP + SWEEP; for (let i = 0; i < 22; i++) { const m = (a + b) / 2; if (sweepR(m) < r) a = m; else b = m; } return a; };
  const FLAKES = []; for (let y = 120; y < H - 300; y += 150) for (let x = 40; x < W; x += 150) { if (rnd() > 0.62) continue; const fx = x + (rnd() - 0.5) * 110, fy = y + (rnd() - 0.5) * 110, s = 34 + rnd() * 66, dx = fx - APPLE.x, dy = fy - APPLE.y, L = Math.hypot(dx, dy) || 1;
    FLAKES.push({ x: fx, y: fy, s, vx: dx / L * (50 + rnd() * 110) + 30 * (rnd() - 0.5), vy: dy / L * 60 - 70 - rnd() * 130, w: (rnd() - 0.5) * 3.2, f: 3 + rnd() * 6, ph: rnd() * 6, at: tOf(L), life: 0.8 + rnd() * 0.6, pts: [[-0.5, -0.4 - rnd() * 0.2], [0.35 + rnd() * 0.2, -0.5], [0.5, 0.2 + rnd() * 0.3], [-0.15 - rnd() * 0.25, 0.5]] }); }
  const flakeC = mk(W, H), fg2 = flakeC.getContext('2d');
  function flakes(g, t) {
    FLAKES.forEach(f => { const a = t - f.at; if (a <= 0 || a >= f.life) return; const k = a / f.life, flip = Math.cos(f.ph + a * f.f);
      g.save(); g.globalAlpha = 1 - sm(cl((k - 0.45) / 0.55)); g.translate(f.x + f.vx * a, f.y + f.vy * a + 120 * a * a); g.rotate(f.w * a); g.scale(Math.max(0.08, Math.abs(flip)), 1 - 0.15 * k);
      g.beginPath(); f.pts.forEach((p, i) => i ? g.lineTo(p[0] * f.s, p[1] * f.s) : g.moveTo(p[0] * f.s, p[1] * f.s)); g.closePath();
      g.save(); g.clip(); g.drawImage(old, f.x - f.s / 2, f.y - f.s / 2, f.s, f.s, -f.s / 2, -f.s / 2, f.s, f.s);
      g.fillStyle = 'rgba(255,224,168,' + (0.34 + 0.6 * Math.max(0, flip)) * (1 - 0.6 * k) + ')'; g.fillRect(-f.s, -f.s, 2 * f.s, 2 * f.s); g.restore();
      g.strokeStyle = 'rgba(255,244,214,' + 0.8 * (1 - k) + ')'; g.lineWidth = 2.5 / Math.max(0.3, Math.abs(flip)); g.stroke(); g.restore(); });
  }

  // =====================================================================================================================
  // The flat world: the pieces as colour fields, parting in depth; then only the light
  // =====================================================================================================================
  function flatLamp(g, t) {
    const k = sm(cl((t - T_PART) / 1.2)); if (k >= 1) return;
    g.save(); g.translate(-520 * k, -700 * k); g.lineCap = 'round'; g.strokeStyle = '#ffd36b'; g.lineWidth = 14; g.beginPath(); g.moveTo(-30, 330); g.bezierCurveTo(130, 300, 300, 340, LAMP.x, LAMP.y - 70); g.stroke();
    g.translate(LAMP.x, LAMP.y); g.rotate(-0.42); g.fillStyle = 'rgba(255,224,140,.22)'; g.beginPath(); g.moveTo(-90, 30); g.lineTo(90, 30); g.lineTo(240, 520); g.lineTo(-240, 520); g.closePath(); g.fill();
    g.fillStyle = '#ffd36b'; g.beginPath(); g.moveTo(-96, 30); g.bezierCurveTo(-92, -100, 92, -100, 96, 30); g.closePath(); g.fill(); g.fillStyle = '#fff6da'; g.beginPath(); g.ellipse(0, 31, 92, 18, 0, 0, TAU); g.fill(); g.restore();
  }
  function fields(g, t) {
    const part = cl((t - T_PART) / 1.7), e = sm(part), e2 = part * part * (3 - 2 * part);
    if (part >= 1) return;
    PIECES.forEach(p => { if (p.id === 'wall') return;
      const dir = p.id === 'shelf' ? [1, -0.25] : p.id === 'felt' ? [-0.12, 1] : p.id === 'apron' ? [0.12, 1] : [0, 1];
      const far = p.id === 'shelf' ? 720 : (H - p.y + 420), d = cl(part * 1.25 - (p.depth - 0.8) * 0.12);
      const k = sm(d), sc = 1 + 0.16 * k * p.depth;
      g.save(); g.translate(CX + dir[0] * far * k, 1300 + dir[1] * far * k); g.scale(sc, sc); g.translate(-CX, -1300);
      g.shadowColor = 'rgba(12,6,50,' + 0.45 * Math.min(1, part * 4) + ')'; g.shadowBlur = 60 * p.depth; g.shadowOffsetY = -10 * p.depth;
      g.fillStyle = p.flat; if (p.id === 'shelf') { rr(g, p.x, p.y, p.w, 26, 13); g.fill(); } else g.fillRect(p.x, p.y, p.w, p.h + (p.id === 'drawer' ? 400 : 1));
      g.shadowColor = 'transparent';
      if (p.id === 'drawer') { g.fillStyle = '#8a539b'; rr(g, 120, p.y + 340, W - 240, 360, 80); g.fill(); g.fillStyle = '#ffd36b'; rr(g, 560, p.y + 610, 200, 28, 14); g.fill(); }
      g.restore(); });
  }
  // the wall is the last field: it opens as two halves of itself that fade into the sky
  function wallField(g, t) {
    const k = sm(cl((t - T_PART - 0.1) / 1.5)); if (k >= 1) return;
    g.save(); g.globalAlpha = 1 - k; g.fillStyle = '#4b4a9b'; g.fillRect(0, 0, W, H);
    g.fillStyle = '#56559f'; g.shadowColor = 'rgba(12,6,50,.35)'; g.shadowBlur = 50; rr(g, 70 - 500 * k, 190 - 600 * k, W - 140 + 1000 * k, 1010 + 900 * k, 70 + 300 * k); g.fill();
    g.restore();
  }

  // the state of the light world at time t of the story, w of the wait's loop (0 outside)
  function lightState(t, w) {
    const rise = 1 - out3((t - T_PART) / 2.6), sway = t < TE ? bump((t - T_PART - 0.4) / (TE - T_PART - 0.4)) : 0;
    const wt = w > 0 ? TAU * w : 0;
    return { tx: 44 * sway * Math.sin((t - T_PART) * 1.25) + 26 * Math.sin(wt), ty: 170 * rise + 12 * sway * Math.sin((t - T_PART) * 2.1) + 14 * (1 - Math.cos(wt)), ph: wt };
  }
  const TAPD = 1;                                        // which disc the robot taps
  function light(g, t, w, st) {
    const show = up(t, T_SWEEP, 1.6);
    drawSky(g, st, 0.6 + 0.4 * show);
    const pop = i => back(cl((t - T_PART - 0.25 - i * 0.13) / 0.8));
    // the tap: the disc gives way and rings
    const hit = w > 0 ? cl((w - 0.40) / 0.22) : 0, give = w > 0 ? bump((w - 0.40) / 0.07) : 0;
    DISCS.forEach((d, i) => { const p = discAt(i, st); let r = p.r * Math.max(0, pop(i)); if (i === TAPD) r *= 1 - 0.07 * give; glassDisc(g, p.x, p.y, r, cl(pop(i))); });
    if (hit > 0 && hit < 1) { const p = discAt(TAPD, st); g.save(); for (let j = 0; j < 3; j++) { const q = cl(hit * 1.5 - j * 0.22); if (q <= 0 || q >= 1) continue; g.strokeStyle = 'rgba(255,255,255,' + 0.85 * (1 - q) * (1 - q) + ')'; g.lineWidth = 5 - 3 * q; g.beginPath(); g.arc(p.x, p.y, p.r + 190 * out3(q), 0, TAU); g.stroke(); } g.restore(); }
    // a deeper ground where the words stand
    g.save(); g.globalAlpha = up(t, T_PART, 1.4); g.translate(CX, 1700); g.scale(1, 0.34); g.fillStyle = rad(g, 0, 0, 60, 680, [[0, 'rgba(28,14,66,.46)'], [1, 'rgba(28,14,66,0)']]); g.fillRect(-700, -700, 1400, 1400); g.restore();
  }

  // the robot's life in the light world
  function poseAt(t, w) {
    const tilt = up(t, TS - 0.1, 0.6) * (1 - up(t, TS + 0.9, 0.8));      // after the tree: a look up to the apple
    const p = { breath: 0, look: [5 * tilt, 3 * tilt], blink: Math.max(bump((t - TS - 0.3) / 0.16), bump((t - TS - 1.45) / 0.16), bump((t - 4.9) / 0.14)), arm: [0, 0], lean: 0, nod: 0, reachK: 0 };
    // it lets go of the apple: the arm that touched it comes down after the line has passed
    p.arm[1] = ARM_UP * (1 - sm(cl((t - T_PART - 0.15) / 0.9)));
    if (t < T_PART + 0.4) { const k = 1 - up(t, T_PART, 0.5); p.look = [8 * k + p.look[0], 3 * k + p.look[1]]; }
    if (w > 0) {
      const s = Math.sin(TAU * w * 2);
      p.breath = 0.014 * Math.max(0, s) - 0.004 * Math.max(0, -s); p.nod = 3 * Math.sin(TAU * w * 2 - 0.6) + 3 * Math.sin(0.6);
      const to = up(w, 0.27, 0.12) * (1 - up(w, 0.47, 0.14));
      p.reach = [DISCS[TAPD].x - DISCS[TAPD].r * 0.82, DISCS[TAPD].y - DISCS[TAPD].r * 0.1]; p.reachK = to; p.lean = 0.028 * to;
      p.look = [9 * to, 1 * to]; p.blink = Math.max(bump((w - 0.66) / 0.03), bump((w - 0.90) / 0.03));
    }
    return p;
  }

  // =====================================================================================================================
  // One picture. t: the story (0 .. TE), w: the wait (0 .. 1), e: the end (0 .. 1, < 0 none)
  // =====================================================================================================================
  const pic = mk(W, H), g = pic.getContext('2d');
  const flatC = mk(W, H), fl = flatC.getContext('2d');
  function newWorld(c, t, w, e) {
    const st = lightState(t, w);
    light(c, t, w, st);
    wallField(c, t); flatLamp(c, t); fields(c, t);
    const p = poseAt(t, w);
    let u = 0, shim = -1, knob = 0;
    const lineA = up(t, T_PART + 0.9, 0.9);
    if (w > 0) shim = (w - 0.70) / 0.24;
    if (e >= 0) {
      shim = e / 0.36;
      knob = up(e, 0.04, 0.2);
      const grab = up(e, 0.08, 0.3), pull = cl((e - 0.44) / 0.5), pk = pull * pull * (3 - 2 * pull);
      u = pk; const kx = lerp(LINE_X0, LINE_X1, pk);
      p.hand = -1; p.reach = [kx - 6, LINE_Y - 8]; p.reachK = grab; p.arm = [0, 0.6 * bump(pull) + 0.15 * pk];
      // it bends down to the line, takes the knob and walks it across
      p.go = 0.86 * (kx - LINE_X0) - 12 * bump((e - 0.3) / 0.16); p.duck = 22 * grab * (1 - 0.6 * pk); p.lean = -0.05 * grab * (1 - pk) + 0.09 * bump(pull);
      p.look = [lerp(-13, 13, pk) * grab, -10 * grab]; p.blink = bump((e - 0.93) / 0.07); p.nod = -5 * grab;
    } else if (t > TS) { knob = 0; }
    c.save(); bodyTransform(c, p);
    drawnTree(c, cl((t - T_TREE) / 2.1), w > 0 ? 1.8 * Math.sin(TAU * w) : 2.5 * Math.sin((t - T_TREE) * 3) * (1 - up(t, TS, 1.6)), cl((t - TS + 1.0) / 1.5));
    c.restore();
    lockLine(c, lineA, u, shim, knob);
    outlineRobot(c, 1, p);
    lineApple(c, 1, st);
  }
  function compose(t, w, e) {
    g.clearRect(0, 0, W, H);
    if (t < T_SWEEP) { oldWorld(t); g.drawImage(old, 0, 0); return; }
    const r = sweepR(t), done = r >= 2500;
    if (done) newWorld(g, t, w, e);
    else {
      oldWorld(t); g.drawImage(old, 0, 0);
      fl.clearRect(0, 0, W, H); newWorld(fl, t, w, e);
      g.save(); g.beginPath(); g.arc(APPLE.x, APPLE.y, r, 0, TAU); g.clip(); g.drawImage(flatC, 0, 0); g.restore();
      // the line of light: a hard white edge with its glow
      g.save(); g.globalCompositeOperation = 'lighter'; const a = 1 - sm(cl((t - T_SWEEP - SWEEP + 0.35) / 0.35));
      g.strokeStyle = 'rgba(150,215,255,' + 0.22 * a + ')'; g.lineWidth = 90; g.beginPath(); g.arc(APPLE.x, APPLE.y, r + 20, 0, TAU); g.filter = 'blur(30px)'; g.stroke(); g.filter = 'none';
      g.strokeStyle = 'rgba(255,255,255,' + a + ')'; g.lineWidth = 7; g.shadowColor = '#bfe4ff'; g.shadowBlur = 30; g.beginPath(); g.arc(APPLE.x, APPLE.y, r, 0, TAU); g.stroke(); g.restore();
    }
    if (t < T_SWEEP + SWEEP + 1.4) { if (done) oldWorld(T_SWEEP); flakes(g, t); }
  }

  const DUR = TE;
  K.variant = {
    name: 'iOS 7: the day everything became light', dur: DUR, sys: 'iOS 7',
    canvas: pic,
    // t: seconds of the story; past TE the wait's loop, and from TE + LOOP the end (only the pack driver asks for that)
    frame(t0) {
      let t = t0, w = 0, e = -1;
      if (t0 > TE + LOOP + 1e-6) { t = TE; e = cl((t0 - TE - LOOP) / END); }
      else if (t0 > TE) { t = TE; w = ((t0 - TE) / LOOP) % 1; }
      compose(t, w, e);
      const flat = up(t, T_SWEEP + 0.25, 0.9);
      return { v: Math.min(10, 10 * t / (TE + 5)), c: flat, pic: true };
    },
    param: u => u.c,
  };
  K.variant.spec = function () {
    // the wait starts on a keyframe of the video (frame 270, the key every 30th) and so does the opening (frame 450): no seek
    const parts = []; for (let k = 0; k < 9; k++) parts.push([TS * k / 9, TS * (k + 1) / 9, Math.round(TS * 1000 / 9)]);
    return { parts, tail: [TS, TE, TAIL * 1000], loop: [TE, TE + LOOP, LOOP * 1000], end: [TE + LOOP + 2e-6, TE + LOOP + END, END * 1000], ring: [CX, CY], hole: null, full: true };
  };
  K.variant.times = { TS, TE, LOOP, END };
  K.start();
})();
