// macOS draft v2, LANDSCAPE 1920x1080 (macOS runs with the phone held sideways): "the jar becomes the desktop".
// The tree grows as in the accepted animation; then the glass body widens and squares into a notebook's display (its
// base slides out under it, the head stays on top), the apple rises into the menu bar's corner, leaves fall and line
// up in the Dock, and the tree stays as the wallpaper. The ring starts round the robot and steps aside to the text
// column when the body takes the width.
(function () {
  const K = Kit, X = K.X, T = K.T, V3 = K.V3, cl = K.cl, sm = K.sm, back = K.back, D = K.D, U = K.U, W = K.W, H = K.H;
  const DUR = 11.0;
  const PD = [0.30, 0.70, 0.55, 0.40, 0.75, 0.25, 0.75, 0.95].map(d => d * 0.87).concat([0.9]), T0 = 0.7, CUM = [0]; PD.forEach(d => CUM.push(CUM[CUM.length - 1] + d));
  const Pof = t => { const s = t - T0; if (s <= 0) return 0; for (let k = 0; k < 9; k++) if (s < CUM[k + 1]) return k + (s - CUM[k]) / PD[k]; return 9; };
  const TS = T0 + CUM[9], TM = TS - 0.15, TBASE = TM + 1.2, TBAR = TM + 1.5, TFLY = TM + 1.8, TDOCK = TM + 2.5, TLEAF = TM + 2.8;
  // the wait: a loop of its own time after the tail that ends as it began, played again for as long as the boot takes
  // (rootless only: it looks down at its Dock, the leaves there jump one after the other as a Dock's pictures do, it blinks)
  const END = TS + 4.3, LOOP = 3.4, bump = x => Math.sin(Math.PI * cl(x));
  const lerp = (a, b, k) => a + (b - a) * k;
  const arc = (cx, cy, r, a0, a1, n) => Array.from({ length: n + 1 }, (_, i) => { const a = (a0 + (a1 - a0) * i / n) * Math.PI / 180; return [cx + r * Math.cos(a), cy + r * Math.sin(a)]; });
  const rrP = (w, h, r, n) => { n = n || 12; const p = [], c = [[w / 2 - r, h / 2 - r, 0], [-w / 2 + r, h / 2 - r, 1], [-w / 2 + r, -h / 2 + r, 2], [w / 2 - r, -h / 2 + r, 3]]; c.forEach(q => { for (let i = 0; i <= n; i++) { const a = (q[2] + i / n) * Math.PI / 2; p.push(new T.Vector2(q[0] + r * Math.cos(a), q[1] + r * Math.sin(a))); } }); return p; };
  const rr = (w, h, r, n) => new T.Shape(rrP(w, h, r, n));

  // ---- the display's size (droid units) and the frame's layout (px) ----
  const WD = 150, YT = 82, YB = -100, CR = 9, HH = YT - YB, YC = (YT + YB) / 2, SOIL = X.SOIL, KT = 1.06, BD = 110;
  const PX = 620, TX = 1510;

  // ---- the jar's and the soil's profiles, morphed ----
  const bodyM = X.droid.children.slice(0, 3), soilM = X.droid.children[7], crumbs = X.droid.children[8];
  const A = [[0.01, -74]].concat(arc(50, -40, 34, -90, 0, 14), [[84, 44]], arc(78, 44, 6, 0, 90, 5), [[0.01, 50]]);
  const B = [[0.01, YB]].concat(arc(WD - CR, YB + CR, CR, -90, 0, 14), [[WD, YT - 6]], arc(WD - 6, YT - 6, 6, 0, 90, 5), [[0.01, YT]]);
  const SA = [[0.01, -71]].concat(arc(48, -40, 31, -90, 0, 12), [[79, SOIL - 4], [60, SOIL - 1], [30, SOIL + 1], [0.01, SOIL + 2]]);
  const SW = WD - 3, SB = [[0.01, YB + 3]].concat(arc(SW - CR + 2, YB + 3 + CR - 2, CR - 2, -90, 0, 12), [[SW, SOIL - 5], [SW * 0.72, SOIL - 1], [SW * 0.36, SOIL + 1.5], [0.01, SOIL + 2]]);
  function setLathe(geo, P0, P1, m) {
    const n = P0.length, pos = geo.attributes.position, nor = geo.attributes.normal, seg = pos.count / n - 1, pr = [], nr = [];
    for (let j = 0; j < n; j++) pr.push([lerp(P0[j][0], P1[j][0], m), lerp(P0[j][1], P1[j][1], m)]);
    for (let j = 0; j < n; j++) { const a = pr[Math.max(0, j - 1)], b = pr[Math.min(n - 1, j + 1)], dr = b[0] - a[0], dy = b[1] - a[1], L = Math.hypot(dr, dy) || 1; nr.push([dy / L, -dr / L]); }
    for (let i = 0; i <= seg; i++) { const ph = i / seg * Math.PI * 2, s = Math.sin(ph), c = Math.cos(ph); for (let j = 0; j < n; j++) { const k = i * n + j; pos.setXYZ(k, pr[j][0] * s, pr[j][1], pr[j][0] * c); nor.setXYZ(k, nr[j][0] * s, nr[j][1], nr[j][0] * c); } }
    pos.needsUpdate = true; nor.needsUpdate = true; geo.computeBoundingSphere();
  }
  const shadow = X.scene.children.find(o => o.isMesh && o.geometry.type === 'PlaneGeometry');

  // ---- what the display shows ----
  const cvs = (w, h, draw) => K.canvasTex(w, h, draw);
  const plane = (w, h, tex, z, order, depthTest) => { const m = new T.Mesh(new T.PlaneGeometry(w, h), new T.MeshBasicMaterial({ map: tex, transparent: true, opacity: 0, toneMapped: false, depthWrite: false, depthTest: depthTest !== false })); m.position.z = z; m.renderOrder = order; X.droid.add(m); return m; };
  // wallpaper: the palette's colours as slow bands of light on a night sky
  const wall = plane(2 * WD - 4, HH - 4, cvs(1200, 720, (c, w, h) => {
    const g = c.createLinearGradient(0, 0, 0, h); g.addColorStop(0, '#070a1c'); g.addColorStop(0.55, '#0a1a2a'); g.addColorStop(1, '#07140f'); c.fillStyle = g; c.fillRect(0, 0, w, h);
    c.filter = 'blur(46px)'; c.lineCap = 'round';
    const band = (col, y0, amp, lw, ph) => { c.strokeStyle = col; c.lineWidth = lw; c.beginPath(); for (let x = -100; x <= w + 100; x += 20) { const y = y0 + amp * Math.sin(x / w * 3.4 + ph) + 0.25 * amp * Math.sin(x / w * 8 + ph * 2); if (x === -100) c.moveTo(x, y); else c.lineTo(x, y); } c.stroke(); };
    band('rgba(124,123,255,.55)', 150, 80, 120, 0.4); band('rgba(53,194,255,.45)', 290, 70, 90, 1.7); band('rgba(61,220,132,.30)', 400, 50, 80, 3.0);
    c.filter = 'none';
  }), -3.5, 0);
  wall.position.y = YC;
  // bezel and the lid's metal edge
  const mkRing = (w, h, r, iw, ih, ir, mat, z) => { const s = rr(w, h, r); s.holes.push(new T.Path(rrP(iw, ih, ir).reverse())); const m = new T.Mesh(new T.ShapeGeometry(s, 16), mat); m.position.set(0, YC, z); m.renderOrder = 11; X.droid.add(m); return m; };
  const bezelMat = new T.MeshStandardMaterial({ color: 0x050507, roughness: 0.4, transparent: true, opacity: 0 }), edgeMat = new T.MeshPhysicalMaterial({ color: 0xcfd2d8, metalness: 0.8, roughness: 0.38, envMapIntensity: 1.4, transparent: true, opacity: 0 });
  const bezel = mkRing(2 * WD + 3, HH + 3, CR + 1.5, 2 * WD - 6, HH - 6, CR - 3, bezelMat, 7.3), edge = mkRing(2 * WD + 6.5, HH + 6.5, CR + 3.2, 2 * WD + 2.6, HH + 2.6, CR + 1.3, edgeMat, 7.1);
  // menu bar
  const BARH = 13, BARW = 2 * WD - 6, BARY = YT - 3 - BARH / 2;
  const bar = plane(BARW, BARH, cvs(Math.round(BARW * 6), BARH * 6, (c, w, h) => {
    c.fillStyle = 'rgba(255,255,255,.17)'; c.beginPath(); c.roundRect(0, 0, w, h + 40, 36); c.fill();
    c.fillStyle = '#fff'; c.textBaseline = 'middle'; let x = 128;
    [[window.BRAND || 'ASoftware', 700], ['File', 400], ['Edit', 400], ['View', 400], ['Go', 400], ['Window', 400], ['Help', 400]].forEach(p => { c.font = p[1] + ' 40px system-ui, Segoe UI, sans-serif'; c.fillText(p[0], x, h / 2 + 2); x += c.measureText(p[0]).width + 44; });
    c.font = '400 40px system-ui, Segoe UI, sans-serif'; c.textAlign = 'right'; c.fillText('Mon 9:41', w - 44, h / 2 + 2);
    // battery and the two switches' glyph, drawn plainly
    const bx = w - 300; c.strokeStyle = '#fff'; c.lineWidth = 3; c.beginPath(); c.roundRect(bx, h / 2 - 13, 50, 26, 7); c.stroke(); c.fillRect(bx + 5, h / 2 - 8, 32, 16); c.fillRect(bx + 53, h / 2 - 5, 4, 10);
    c.lineWidth = 4; c.lineCap = 'round'; for (let i = 0; i < 3; i++) { c.beginPath(); c.arc(bx - 60, h / 2 + 14, 9 + i * 10, -Math.PI * 0.75, -Math.PI * 0.25); c.stroke(); }
  }), 7.0, 8);
  bar.position.y = BARY;
  // Dock
  const DOCKW = 128, DOCKH = 23, DOCKY = YB + 5 + DOCKH / 2, NL = 6;
  const dock = plane(DOCKW, DOCKH, cvs(DOCKW * 6, DOCKH * 6, (c, w, h) => { c.fillStyle = 'rgba(255,255,255,.2)'; c.beginPath(); c.roundRect(3, 3, w - 6, h - 6, 40); c.fill(); c.strokeStyle = 'rgba(255,255,255,.34)'; c.lineWidth = 3; c.stroke(); }), 7.0, 8);
  dock.position.y = DOCKY;
  const leaves = Array.from({ length: NL }, (_, i) => { const m = new T.Mesh(X.leafG, new T.MeshPhysicalMaterial({ color: new T.Color().setHSL(0.25 + 0.09 * ((i * 5) % NL) / (NL - 1), 0.85, 0.30), roughness: 0.45, clearcoat: 0.4, side: T.DoubleSide, depthTest: false })); m.renderOrder = 12; m.visible = false; X.droid.add(m);
    m.userData = { from: V3([-38, 30, -12, 44, 8, -52][i], [44, 50, 54, 40, 48, 36][i], 9), to: V3((i - (NL - 1) / 2) * 19.5, DOCKY - 8.6, 9), ph: i * 1.7 }; return m; });
  // the apple that leaves the tree
  const fly = K.apple(); fly.userData.ripe(1); fly.visible = false; X.droid.add(fly);
  const A0 = V3(36 * KT, SOIL + (14 - SOIL) * KT, 4.5), S1 = 0.27, A1 = V3(-BARW / 2 + 11, BARY + X.AR * S1 - 0.4, 8.2);
  // the notebook's base
  const base = new T.Group(); base.position.set(0, YB - 2.2, 0); base.visible = false; X.droid.add(base);
  { const g = new T.ExtrudeGeometry(rr(2 * WD + 18, BD, 11), { depth: 5, bevelEnabled: true, bevelThickness: 1, bevelSize: 1, bevelSegments: 4, curveSegments: 16 }); g.rotateX(-Math.PI / 2); g.translate(0, -6, BD / 2 - 7);
    base.add(new T.Mesh(g, new T.MeshPhysicalMaterial({ color: 0xc6c9cf, metalness: 0.8, roughness: 0.4, envMapIntensity: 1.3 })));
    const deck = new T.Mesh(new T.PlaneGeometry(2 * WD + 6, BD - 10), new T.MeshStandardMaterial({ transparent: true, roughness: 0.7, metalness: 0.1, map: cvs(1530, 500, (c, w, h) => {
      c.fillStyle = '#16171b'; c.beginPath(); c.roundRect(70, 26, w - 140, 250, 16); c.fill();
      c.fillStyle = '#2b2d33'; const cols = 14, kw = (w - 140 - 20) / cols; for (let r = 0; r < 5; r++) for (let q = 0; q < cols; q++) { if (r === 4 && q >= 4 && q <= 9) { if (q === 4) { c.beginPath(); c.roundRect(80 + q * kw + 4, 36 + r * 47 + 4, kw * 6 - 8, 39, 7); c.fill(); } continue; } c.beginPath(); c.roundRect(80 + q * kw + 4, 36 + r * 47 + 4, kw - 8, 39, 7); c.fill(); }
      c.strokeStyle = 'rgba(40,42,50,.55)'; c.lineWidth = 3; c.beginPath(); c.roundRect(w / 2 - 260, 300, 520, 180, 16); c.stroke(); c.fillStyle = 'rgba(255,255,255,.06)'; c.fill();
    }) })); deck.rotation.x = -Math.PI / 2; deck.position.set(0, 0.15, BD / 2 - 7); base.add(deck);
    const hinge = new T.Mesh(new T.BoxGeometry(2 * WD * 0.82, 3, 5), new T.MeshStandardMaterial({ color: 0x0a0a0c, roughness: 0.5 })); hinge.position.set(0, 1.2, -1); base.add(hinge); }

  K.variant = {
    name: 'macOS draft v2 (landscape)', dur: DUR, sys: 'macOS',
    frame(t0) {
      // pack mode: 'rootless' is the draft; 'rooted' the same with the robot asleep and, at the end, gone (the display stays);
      // 'back' the way back: the draft's second half played backwards in 0.95 s while the robot returns (D.setReturn)
      const MODE = (window.PACK && window.PACK.mode) || 'rootless', rooted = MODE === 'rooted', back = MODE === 'back';
      let t = t0, w = 0;
      if (MODE === 'rootless' && t0 > END) { t = END; w = ((t0 - END) / LOOP) % 1; }
      if (back) t = TM + 4.35 * (1 - sm(cl((t0 - 0.15) / 0.95)));
      const P = back ? 9 : Pof(t);
      if (back) D.setReturn(t0); else D.setLine(P, rooted, rooted ? cl((t - (TS + 4.3)) / 1.3) : 0, 0);
      const m = sm(cl((t - TM) / 1.5)), zs = lerp(1, 0.045, m), zt = lerp(1, 0.1, m), kt = lerp(1, KT, m);
      // the jar squares and thins; the soil, the tree, the head and the arms follow
      setLathe(bodyM[0].geometry, A, B, m); bodyM.forEach(o => { o.scale.z = zs; });
      setLathe(soilM.geometry, SA, SB, m); soilM.scale.z = zs; crumbs.scale.set(lerp(1, 1.75, m), 1, zs);
      X.toss.scale.set(kt, kt, kt * zt); X.toss.position.z = 45 * kt * zt;
      X.head.position.y += (YT - 50) * m; X.arms[0].position.x = -lerp(104, WD + 14, m); X.arms[1].position.x = lerp(104, WD + 14, m);
      if (shadow) { shadow.position.y = lerp(-76, YB - 9, m); shadow.scale.x = lerp(1, 1.9, m); }
      // surprise, and a look down at what it has become
      if (!rooted && !back) { const wide = 0.25 * Math.sin(cl((t - TM) / 0.9) * Math.PI), gz = sm(cl((t - TM - 0.3) / 0.5)) * (1 - sm(cl((t - TM - 2.2) / 0.5))) + sm(cl(w / 0.12)) * (1 - sm(cl((w - 0.7) / 0.12))), blink = bump((w - 0.88) / 0.07); X.eyes.forEach(o => { o.scale.x *= 1 + wide; o.scale.y *= (1 + wide) * (1 - 0.86 * blink); }); K.gaze(0, -0.26 * gz); }
      wall.material.opacity = sm(cl((m - 0.6) / 0.4)); wall.scale.set((lerp(84, WD, m) - 3 - 14 * (1 - m)) / (WD - 2), (lerp(124, HH, m) - 6 - 30 * (1 - m)) / (HH - 4), 1); wall.position.y = lerp(-12, YC, m) + 12 * (1 - m); bezelMat.opacity = sm(cl((m - 0.93) / 0.07)); edgeMat.opacity = bezelMat.opacity; bezel.visible = edge.visible = bezelMat.opacity > 0;
      const b = sm(cl((t - TBASE) / 0.8)); base.visible = b > 0.001; base.scale.z = Math.max(0.001, b);
      bar.material.opacity = sm(cl((t - TBAR) / 0.5));
      // the apple: on the tree until it is ripe, then our own, which rises into the menu bar's corner
      const own = t >= TS; X.apple.visible = !own && X.apple.visible; fly.visible = own;
      if (own) { const u = sm(cl((t - TFLY) / 1.1)), st = V3(A0.x / KT * kt, SOIL + (14 - SOIL) * kt, 40 * kt * zt + 2.5 * m), s = lerp(kt, S1, u) * (1 + 0.25 * Math.sin(cl((t - TFLY - 1.0) / 0.35) * Math.PI));
        fly.position.copy(st).lerp(A1, u); fly.position.y += 10 * Math.sin(u * Math.PI); fly.scale.set(s, s, s * lerp(lerp(1, 0.3, m), 0.6, u)); fly.rotation.z = -0.5 * Math.sin(u * Math.PI); fly.rotation.y = -0.9 * u; }
      // the Dock, and the leaves that fall into it
      dock.material.opacity = sm(cl((t - TDOCK) / 0.5));
      leaves.forEach((o, i) => { const u = cl((t - TLEAF - i * 0.12) / 0.95), d = o.userData; o.visible = u > 0; if (!o.visible) return; const e = u * u, land = cl((u - 0.85) / 0.15), s = 0.82 * (0.3 + 0.7 * sm(cl(u / 0.3)));
        const hop = Math.abs(Math.sin(2 * Math.PI * cl((w - 0.16 - i * 0.055) / 0.2)));
        o.position.set(lerp(d.from.x, d.to.x, sm(u)) + 12 * Math.sin(u * 7 + d.ph) * (1 - u), lerp(d.from.y, d.to.y, e) + 2.2 * Math.sin(land * Math.PI) + 6.5 * hop, d.to.z);
        o.rotation.set(0.3 * sm(u), 2.5 * (1 - u) * Math.sin(u * 9 + d.ph), (1 - sm(u)) * (2.4 + d.ph) + 0.12 * Math.sin(d.ph * 3)); o.scale.setScalar(s); });
      // camera: down a little to see the keyboard, and re-centred on the taller picture
      const c = sm(cl((t - TM) / 1.6)); K.cam(0, lerp(62, 31, c), 0, PX, H / 2, 1, lerp(95 / 860, 0.17, c));
      const v = t < TS ? Math.max(0, P - 1) : 8 + sm(cl((t - TS) / (TLEAF + 1.5 - TS)));
      return { v, c };
    },
    param: u => u.c,
    under(t, u) { const c = u.c; K.ring(u.v, { cx: PX, cy: H / 2, R: 150, a: 1 - sm(cl(c / 0.35)) }); K.ring(u.v, { cx: TX, cy: 300, R: 58, lw: 3.2, a: sm(cl((c - 0.55) / 0.45)) }); },
    ui(t, u) { K.texts('macOS 27', K.stageLine(u.v, 'macOS', 'WindowServer', 'the desktop'), K.fakeSecs(u.v), { cx: TX, y: 196, k: 0.8 }); },
  };
  // the pack: nine parts as the draft's, then a tail on its own time (the display, the bar, the apple, the Dock; rooted: and the robot goes)
  K.variant.spec = function () {
    const MODE = (window.PACK && window.PACK.mode) || 'rootless', parts = [];
    if (MODE === 'back') return { parts: [[0, 3.1, 3100]], tail: null, ring: [PX, H / 2], hole: true };
    for (let k = 0; k < 9; k++) parts.push([T0 + CUM[k], T0 + CUM[k + 1], k === 0 && MODE === 'rooted' ? 460 : Math.round(PD[k] * 1000)]);
    const len = MODE === 'rooted' ? 5.6 : 4.3;
    return { parts, tail: [TS, TS + len, Math.round(len * 1000)], loop: MODE === 'rootless' ? [END, END + LOOP, Math.round(LOOP * 1000)] : null, ring: [PX, H / 2], hole: true };
  };
  // the display's inner rectangle in frame pixels (where the opening onto the guest's picture starts), after the last frame
  K.variant.holeRect = function () {
    const pts = [[-1, 1], [1, 1], [1, -1], [-1, -1]].map(q => { const v = V3((2 * WD - 6) / 2 * q[0], YC + (HH - 6) / 2 * q[1], 7.3); X.droid.localToWorld(v); v.project(X.camera); return [(v.x + 1) / 2 * W, (1 - v.y) / 2 * H]; });
    return [Math.min(...pts.map(p => p[0])), Math.min(...pts.map(p => p[1])), Math.max(...pts.map(p => p[0])), Math.max(...pts.map(p => p[1]))];
  };
  K.start();
})();
