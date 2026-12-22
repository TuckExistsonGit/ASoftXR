// iPhone Duo, one composition for the wide inner display and the upright cover: "two".
// The robot sits at a closed Duo as at a big picture book and puts the seed on its cover: nothing. Light comes out of the gap;
// it opens the cover by its edge, and like a pop-up book the tree that lay flat between the halves unfolds and rises with the
// hinge. The cover falls open and out of the other page pops a second robot, its twin. They pull at the one apple over the
// crease, it parts into two clean halves; they put the halves together again and the ring closes round it from both sides.
// The wait: the apple goes over the crease and back, once because one of them lifts its page to look what is under it.
// The opening onto the guest starts from the open double page.
// Everything between the halves is driven by one number, the hinge's angle.
(function () {
  const K = Kit, X = K.X, T = K.T, V3 = K.V3, cl = K.cl, sm = K.sm, back = K.back, D = K.D, U = K.U, W = K.W, H = K.H;
  const lerp = (a, b, k) => a + (b - a) * k, bump = x => Math.sin(Math.PI * cl(x)), RAD = Math.PI / 180;
  const up = (t, a, d) => sm(cl((t - a) / d)), hump = (t, a, d, b, e) => up(t, a, d) * (1 - up(t, b, e));
  // values at times, eased from one to the next
  const kf = (t, k) => { if (t <= k[0][0]) return k[0][1]; for (let i = 1; i < k.length; i++) if (t < k[i][0]) return lerp(k[i - 1][1], k[i][1], sm((t - k[i - 1][0]) / (k[i][0] - k[i - 1][0]))); return k[k.length - 1][1]; };
  // a ringing that starts at 0 and dies away
  const ringing = (t, f, d) => t <= 0 ? 0 : Math.exp(-t * d) * Math.sin(t * f);
  let rs = 90210; const rnd = () => { rs = (rs * 16807) % 2147483647; return rs / 2147483647; };

  // ---- time: the making in nine parts, the tail, the wait ----
  const CUT = [0, 0.95, 1.85, 2.75, 3.5, 4.35, 5.2, 6.1, 7.2, 8.2], TS = CUT[9], TAIL = 6.4, END = TS + TAIL, LOOP = 10;
  const T_PUT = 0.85, T_CRACK = 3.42, T_PUSH = 4.0, T_OVER = 5.05, T_THUD = 5.5, T_POP = 5.58, T_HOP = 6.4, T_LAND = 6.88, T_APPLE = 6.95;
  const Q_PULL = 0.95, Q_SNAP = 1.95, Q_CLINK = 3.75;

  // ---- the frame ----
  const PX = 620, TX = 1510, PY = H / 2;

  // =====================================================================================================================
  // The Duo: two halves on one hinge along z at the origin's height h; closed, the right one lies on the left one.
  // =====================================================================================================================
  const P = 205, DP = 290, h = 9, RC = 30, S = 0.8;                    // a page's width and depth, a half's thickness, the corner; the robots' scale
  const world = new T.Group(); X.scene.add(world);
  const halfShape = (w, d, r, ri) => { const s = new T.Shape(), y = d / 2; s.moveTo(0, -y + ri); s.absarc(ri, -y + ri, ri, Math.PI, 1.5 * Math.PI, false); s.lineTo(w - r, -y); s.absarc(w - r, -y + r, r, -Math.PI / 2, 0, false); s.lineTo(w, y - r); s.absarc(w - r, y - r, r, 0, Math.PI / 2, false); s.lineTo(ri, y); s.absarc(ri, y - ri, ri, Math.PI / 2, Math.PI, false); s.lineTo(0, -y + ri); return s; };
  const alu = new T.MeshPhysicalMaterial({ color: 0xdfe3ea, metalness: 0.9, roughness: 0.28, envMapIntensity: 1.5 });
  const black = new T.MeshPhysicalMaterial({ color: 0x04050a, roughness: 0.16, metalness: 0, clearcoat: 1, clearcoatRoughness: 0.04, envMapIntensity: 0.32 });
  // the lamps do not stand as white spots on the glass; only the room does
  black.onBeforeCompile = sh => { sh.fragmentShader = sh.fragmentShader.replace('#include <lights_fragment_end>', '#include <lights_fragment_end>\n reflectedLight.directSpecular *= 0.0; clearcoatSpecularDirect *= 0.0;'); };
  const flat = g => { g.rotateX(-Math.PI / 2); return g; };              // drawn in (x, z), its face up
  // the roots as the display draws them: lines of light from the crease
  const rootTex = K.canvasTex(1024, 724, (c, w, hh) => {
    c.fillStyle = '#000'; c.fillRect(0, 0, w, hh); c.lineCap = 'round'; c.strokeStyle = '#fff';
    const grow = (x, y, a, len, wd, n) => { for (let i = 0; i < len; i++) { const q = i / len, nx = x + Math.cos(a) * 9, ny = y + Math.sin(a) * 9; c.globalAlpha = 0.95 - 0.5 * q; c.lineWidth = Math.max(1.1, wd * (1 - 0.8 * q)); c.beginPath(); c.moveTo(x, y); c.lineTo(nx, ny); c.stroke(); x = nx; y = ny; a += (rnd() - 0.5) * 0.42; if (n > 0 && i > 3 && rnd() < 0.17) grow(x, y, a + (rnd() < 0.5 ? -1 : 1) * (0.5 + rnd() * 0.5), len * (0.35 + 0.35 * rnd()) * (1 - 0.5 * q), wd * (1 - 0.7 * q) * 0.7, n - 1); } };
    for (let i = 0; i < 13; i++) { const a = i / 13 * 6.283 + rnd() * 0.3; grow(w / 2, hh * 0.44, a, 24 + 20 * Math.abs(Math.cos(a)) * (0.7 + 0.5 * rnd()), 7, 2); } }, false);
  const scrU = { on: { value: 0 }, reach: { value: 0 }, fold: { value: 1 }, roots: { value: rootTex }, wave: { value: -1 }, wx: { value: 0 }, ph: { value: 0 }, warm: { value: 0 } };
  const scrM = side => new T.ShaderMaterial({ transparent: true, depthWrite: false, blending: T.AdditiveBlending, uniforms: scrU, polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -2,
    vertexShader: `varying vec2 v; void main(){ v = vec2(position.x, position.z); gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.); }`,
    fragmentShader: `varying vec2 v; uniform float on, reach, fold, wave, wx, ph, warm; uniform sampler2D roots;
      void main(){ vec2 n = v / vec2(${P.toFixed(1)}, ${(DP / 2).toFixed(1)}); vec3 A = vec3(.17,.15,.95), B = vec3(.02,.50,.98), G = vec3(.05,.80,.42);
        vec3 c = mix(A, B, smoothstep(-1., 1., n.x + .22 * sin(ph + n.y * 2.))) * (.10 + .10 * (1. - n.y * .5));
        vec2 r = v - vec2(0., -18.); float d = length(r * vec2(1., 1.15)); c += G * .34 * exp(-d * d / 9000.) * smoothstep(0., 60., reach);
        float ro = texture2D(roots, vec2(.5 + n.x * .5, .5 - n.y * .5)).r; float gate = 1. - smoothstep(reach - 40., reach, d); c += mix(vec3(.55,1.,.70), B, smoothstep(20., 220., d)) * ro * gate * .52;
        float e = length(v - vec2(wx, 20.)) - wave * 260.; c += vec3(.35,.62,1.) * .30 * exp(-e * e / 260.) * step(0., wave) * (1. - wave);
        float x = abs(v.x); c *= 1. - fold * .75 * exp(-x * x / 90.); c += vec3(.5,.7,1.) * .10 * fold * exp(-(x - 7.) * (x - 7.) / 8.);
        float ed = max(abs(n.x), abs(n.y)); c *= 1. - .35 * smoothstep(.75, 1., ed);
        c += vec3(1.5, .72, .20) * warm * (.10 + .9 * exp(-dot(v, v) / 26000.)); gl_FragColor = vec4(c * on, 1.); }` });
  // the cover's own glass: a touch makes a ring of light on it that dies
  const covU = { wave: { value: -1 }, wx: { value: 0 }, wz: { value: 0 }, glow: { value: 0 } };
  const covM = new T.ShaderMaterial({ transparent: true, depthWrite: false, blending: T.AdditiveBlending, uniforms: covU, polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -2,
    vertexShader: `varying vec2 v; void main(){ v = position.xz; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.); }`,
    fragmentShader: `varying vec2 v; uniform float wave, wx, wz, glow; void main(){ float d = distance(v, vec2(wx, wz)), e = d - wave * 120.; vec3 c = mix(vec3(.42,.40,1.), vec3(.16,.72,1.), smoothstep(-90., 90., v.x - wx)) * (exp(-e * e / 60.) * step(0., wave) * pow(1. - min(1., wave), 1.4) * .9);
      c += mix(vec3(.16,.15,.60), vec3(.02,.30,.55), smoothstep(-100., 100., v.x - ${(P / 2).toFixed(1)} + v.y * .4)) * (.34 + .55 * glow); gl_FragColor = vec4(c, 1.); }` });
  // one half in its own space: x from the hinge (0) out to P, the inner face at y = 0, the outer one at y = -h
  function half(side) {
    const g = new T.Group(), b = 1.5, body = flat(new T.ExtrudeGeometry(halfShape(P - 2 * b, DP - 2 * b, RC - b, 3), { depth: h - 2 * b - 0.6, bevelEnabled: true, bevelThickness: b, bevelSize: b, bevelSegments: 5, curveSegments: 20 })); body.translate(b, -h + b + 0.3, 0);
    g.add(new T.Mesh(body, alu));
    const inner = flat(new T.ShapeGeometry(halfShape(P - 5, DP - 9, RC - 5, 0.01), 20)), pane = new T.Mesh(inner, black); pane.position.y = -0.18; g.add(pane);
    const lightG = flat(new T.ShapeGeometry(halfShape(P - 9, DP - 17, RC - 9, 0.01), 20)); if (side < 0) { const p = lightG.attributes.position; for (let i = 0; i < p.count; i++) p.setX(i, -p.getX(i)); const ix = lightG.index.array; for (let i = 0; i < ix.length; i += 3) { const q = ix[i]; ix[i] = ix[i + 1]; ix[i + 1] = q; } }
    const light = new T.Mesh(lightG, scrM()); light.position.y = 0.05; light.renderOrder = 2;
    const outer = new T.ShapeGeometry(halfShape(P - 7, DP - 9, RC - 5, 5), 20); outer.rotateX(Math.PI / 2); const op = new T.Mesh(outer, black); op.position.set(1.5, -h - 0.05, 0); g.add(op);
    const ol = new T.Mesh(outer, covM); ol.position.set(1.5, -h - 0.12, 0); ol.renderOrder = 2; g.add(ol);
    // the left half is the right one mirrored (its display is not: both draw one picture)
    const m = new T.Group(); m.scale.x = side; m.add(g); const f = new T.Group(); f.add(m, light); f.position.y = h; world.add(f); return f;
  }
  const left = half(-1), right = half(1);
  const spine = new T.Mesh(new T.CapsuleGeometry(3.4, DP - 24, 6, 16), alu); spine.rotation.x = Math.PI / 2; spine.position.y = h - 3.6; world.add(spine);
  // a point u out from the hinge on a page (side), v over it, at z; a: the page's angle over the floor
  const page = { a: [0, 0] };
  const onPage = (side, u, v, z) => { const a = page.a[side < 0 ? 0 : 1], c = Math.cos(a), s = Math.sin(a); return V3(side * (u * c - v * s), h + u * s + v * c, z); };

  // ---- what lies on the floor and on the pages: the soft light under it all, the shade under each thing ----
  X.scene.children.filter(o => o.isMesh && o.geometry.type === 'PlaneGeometry').forEach(o => { o.visible = false; });
  const blob = (r, g, b) => K.canvasTex(128, 128, c => { const q = c.createRadialGradient(64, 64, 0, 64, 64, 64); q.addColorStop(0, 'rgba(' + r + ',' + g + ',' + b + ',1)'); q.addColorStop(0.45, 'rgba(' + r + ',' + g + ',' + b + ',.45)'); q.addColorStop(1, 'rgba(' + r + ',' + g + ',' + b + ',0)'); c.fillStyle = q; c.fillRect(0, 0, 128, 128); });
  const planeG = flat(new T.PlaneGeometry(1, 1)), pool = (tex, o, add) => { const m = new T.Mesh(planeG, new T.MeshBasicMaterial({ map: tex, transparent: true, depthWrite: false, opacity: o, toneMapped: false, blending: add ? T.AdditiveBlending : T.NormalBlending, polygonOffset: true, polygonOffsetFactor: -4, polygonOffsetUnits: -4 })); m.renderOrder = 2.5; return m; };
  const greenT = blob(30, 170, 105), blueT = blob(60, 90, 255), darkT = blob(0, 0, 0);
  const floorL = pool(blueT, 0.16, true); floorL.position.y = -0.5; floorL.renderOrder = 0; world.add(floorL);

  // =====================================================================================================================
  // The two robots: the robot of every story, and its copy
  // =====================================================================================================================
  D.setLine(0, false, 0, 0); X.toss.visible = false; X.arms.forEach(a => { a.visible = false; });
  const solid = X.arms[1].children[0].material, cylG = new T.CylinderGeometry(1, 1, 1, 40, 1, true), sphG = new T.SphereGeometry(1, 40, 24), Y = V3(0, 1, 0);
  const twin = X.droid.clone(true);
  function robot(droid) {
    const at = o => droid.children[X.droid.children.indexOf(o)], head = at(X.head), of = o => head.children[X.head.children.indexOf(o)];
    const r = { droid, head, eyes: X.eyes.map(of), ants: X.ants.map(of), base: new T.Group(), fold: new T.Group(), sq: new T.Group(), n: X.eyes.map(e => e.userData.n.clone()) };
    world.add(r.base); r.base.add(r.fold); r.fold.add(r.sq); r.sq.add(droid); droid.position.set(0, 74, 0); droid.scale.set(1, 1, 1); r.base.scale.setScalar(S);
    r.rigs = [-1, 1].map(s => { const g = new T.Group(); droid.add(g); const mk = q => { const m = new T.Mesh(q, solid); g.add(m); return m; }; return { s, u: mk(cylG), f: mk(cylG), S: mk(sphG), E: mk(sphG), H: mk(sphG) }; });
    r.shade = pool(darkT, 0.8); r.shade.scale.set(230, 1, 190); r.shade.position.y = 0.6; r.base.add(r.shade); r.glow = pool(greenT, 0.30, true); r.glow.scale.set(330, 1, 240); r.glow.position.y = 0.4; r.glow.renderOrder = 2.4; r.base.add(r.glow);
    return r;
  }
  const A = robot(X.droid), B = robot(twin);
  function setArm(r, hand, bend) {
    const Sh = V3(r.s * 104, 32, 0), d = hand.clone().sub(Sh), L = Math.max(1, d.length()), l = 30 + 0.56 * Math.max(0, L - 60), hh = Math.sqrt(Math.max(0, l * l - L * L / 4)); d.normalize();
    const pole = V3(r.s, -0.35, bend || 0.1); pole.sub(d.clone().multiplyScalar(pole.dot(d))).normalize(); const E = Sh.clone().add(hand).multiplyScalar(0.5).add(pole.multiplyScalar(hh));
    const seg = (m, a, b) => { const q = b.clone().sub(a), n = Math.max(0.01, q.length()); m.position.copy(a).add(b).multiplyScalar(0.5); m.quaternion.setFromUnitVectors(Y, q.normalize()); m.scale.set(12, n, 12); };
    seg(r.u, Sh, E); seg(r.f, E, hand); [[r.S, Sh], [r.E, E], [r.H, hand]].forEach(q => { q[0].position.copy(q[1]); q[0].scale.setScalar(12); });
  }
  const NECK = V3(0, 56, 0);
  // p: pos (its feet), roll (the page's), lean (to its side, + = to our right), nod (forward), yaw, sq, flatK (1 = whole, 0 = a picture on its page),
  // fall (radians on its back), head {y, x, z} (yaw, nod, tilt), lid, gx, gy, blink, wide, droop, hands: [[world point, share], ...] for the left and right hand
  function pose(r, p) {
    r.base.position.copy(p.pos); r.base.rotation.set(0, 0, p.roll || 0); r.fold.rotation.set(-(p.fall || 0), 0, 0); const k = p.flatK === undefined ? 1 : p.flatK; r.fold.scale.set(1, 1, 1);
    r.sq.rotation.order = 'YXZ'; r.sq.rotation.set(p.nod || 0, p.yaw || 0, -(p.lean || 0)); const s = p.sq === undefined ? 1 : p.sq; r.sq.scale.set(1 + (1 - s) * 0.55, s, (1 + (1 - s) * 0.55) * Math.max(0.03, k));
    r.shade.material.opacity = 0.8 * (p.air === undefined ? 1 : 1 - p.air) * cl(k); r.glow.material.opacity = 0.30 * (p.air === undefined ? 1 : 1 - 0.7 * p.air) * cl(k);
    if (p.floor !== undefined) { r.shade.position.y = (p.floor - p.pos.y) / S + 0.6; r.glow.position.y = r.shade.position.y - 0.2; } else { r.shade.position.y = 0.6; r.glow.position.y = 0.4; }
    const hd = p.head || {}; r.head.rotation.order = 'YXZ'; r.head.rotation.set(hd.x || 0, hd.y || 0, -(hd.z || 0)); r.head.position.copy(NECK).sub(NECK.clone().applyEuler(r.head.rotation)); r.head.position.y += p.lid || 0;
    r.ants.forEach(a => { a.rotation.z = -a.userData.s * 0.55 * (p.droop || 0) + (p.sway || 0); });
    const w = 1 + (p.wide || 0), sh = 1 - 0.9 * cl(p.blink || 0), smile = 1 - (p.smile || 0) * 0.45;
    r.eyes.forEach((o, i) => { const n = r.n[i].clone(); n.x += p.gx || 0; n.y += p.gy || 0; n.normalize(); o.position.set(83 * n.x, 60 + 83 * n.y, 83 * n.z); o.quaternion.setFromUnitVectors(V3(0, 0, 1), n); o.scale.set(w, w * sh * smile, 0.35); });
    r.base.updateMatrixWorld(true); const inv = r.droid.matrixWorld.clone().invert();
    r.rigs.forEach((g, i) => { const q = p.hands && p.hands[i], rest = V3(g.s * 104, -28, 0); let hand = rest; if (q && q[0] && q[1] > 0) { hand = rest.lerp(q[0].clone().applyMatrix4(inv), q[1]); hand.x += g.s * 16 * Math.sin(cl(q[1]) * Math.PI); hand.z += (14 + 0.75 * cl((104 - g.s * hand.x) / 60) * 104) * Math.sin(cl(q[1]) * Math.PI); } setArm(g, hand); });
  }

  // =====================================================================================================================
  // The tree between the pages: flat along the closed halves' middle, up with the hinge
  // =====================================================================================================================
  const tree = new T.Group(); tree.position.y = h; world.add(tree); const grove = new T.Group(); tree.add(grove);
  const trunk = X.tube([V3(0, -3, -20), V3(-7, 42, -20), V3(8, 98, -20), V3(-3, 158, -18), V3(0, 206, -16)], 13.5, 6, X.bark, 40); trunk.grow(1); grove.add(trunk);
  [[-22, 3, -4], [20, 2, 6], [6, 1, 14], [-10, 1, 16]].forEach(q => { const m = X.tube([V3(q[0] * 0.15, 16, -20 + q[2] * 0.2), V3(q[0] * 0.6, 5, -20 + q[2] * 0.7), V3(q[0] * 1.5, -2, -20 + q[2] * 1.6)], 7, 2.5, X.bark, 12); m.grow(1); grove.add(m); });
  const CR = V3(0, 232, -14), CX = 126, CY = 52, CZ = 84;
  const tips = [V3(-88, 218, 6), V3(90, 222, 0), V3(-52, 258, -30), V3(50, 262, -26), V3(-40, 226, 42), V3(46, 230, 40), V3(0, 274, -10), V3(-70, 236, -46), V3(74, 238, -44)];
  tips.forEach((p, i) => { const f = trunk.userData.curve.getPointAt(0.68 + 0.035 * (i % 7)), m = X.tube([f, f.clone().lerp(p, 0.5).add(V3(0, 10, 0)), p], 5, 1.5, X.bark, 14); m.grow(1); grove.add(m); });
  const HANG = V3(0, 150, 44), twig = X.tube([trunk.userData.curve.getPointAt(0.80), V3(8, 182, 14), V3(4, 176, 38), HANG], 4, 1.6, X.bark, 18); twig.grow(1); grove.add(twig);
  const LV = 760, leaves = new T.InstancedMesh(X.leafG, new T.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.45, clearcoat: 0.4, side: T.DoubleSide }), LV); leaves.frustumCulled = false; grove.add(leaves); const lv = [];
  { const c = new T.Color(); for (let i = 0; i < LV; i++) { const d = V3(rnd() - 0.5, rnd() - 0.5, rnd() - 0.5).normalize(), rr = 0.55 + 0.45 * Math.sqrt(rnd()), lump = 1 + 0.10 * Math.sin(d.x * 7 + 1) * Math.cos(d.z * 6) + 0.06 * Math.sin(d.y * 9); if (d.y < -0.35) d.y = -0.35 - (d.y + 0.35) * 0.2;
      const p = V3(CR.x + d.x * CX * rr * lump, CR.y + d.y * CY * rr * lump, CR.z + d.z * CZ * rr * lump), o = d.clone().add(V3((rnd() - 0.5) * 0.9, rnd() * 0.7 - 0.25, (rnd() - 0.5) * 0.9 + 0.2)).normalize(), q = new T.Quaternion().setFromUnitVectors(Y, o).multiply(new T.Quaternion().setFromAxisAngle(Y, rnd() * 6.283));
      lv.push({ p, q, s: 0.95 + rnd() * 0.65, at: rnd(), r: rr }); const hi = cl(d.y * 0.6 + 0.45) * (0.45 + 0.55 * cl((rr - 0.6) / 0.4)); c.setHSL(0.235 + rnd() * 0.075, 0.78 + rnd() * 0.2, 0.13 + 0.17 * hi + rnd() * 0.10); leaves.setColorAt(i, c); } }
  const M4 = new T.Matrix4(), Q4 = new T.Quaternion(), E4 = new T.Euler();
  let grown = -1; function setLeaves(p) { if (p === grown) return; grown = p; lv.forEach((l, i) => { const a = cl((p - l.at * 0.65) / 0.35), s = a <= 0 ? 0.0001 : l.s * back(a); M4.compose(l.p, l.q, V3(s, s, s)); leaves.setMatrixAt(i, M4); }); leaves.instanceMatrix.needsUpdate = true; }
  // leaves shaken loose, and the light that comes up out of the crease
  const LO = 22, loose = new T.InstancedMesh(X.leafG, new T.MeshPhysicalMaterial({ color: 0x8fd04a, roughness: 0.5, side: T.DoubleSide }), LO); loose.frustumCulled = false; world.add(loose);
  const ld = Array.from({ length: LO }, (_, i) => ({ x: (rnd() - 0.5) * 200, z: 10 + rnd() * 70, y: 196 + rnd() * 30, vx: (rnd() - 0.5) * 60, d: rnd() * 0.35, s: 0.8 + rnd() * 0.6, w: 3 + rnd() * 4, ph: rnd() * 6.283, v: 88 + rnd() * 46, set: i % 2 }));
  function setLoose(ts) { let on = false; ld.forEach((l, i) => { const t = ts[l.set] - l.d; let s = 0.0001, y = 0, x = 0; if (t > 0 && t < 2.6) { y = l.y - l.v * t; const land = h + 1.5; s = l.s * Math.min(1, t * 8) * (1 - sm(cl((t - 1.9) / 0.6))); if (y < land) y = land; x = l.x + l.vx * t + 14 * Math.sin(3.2 * t + l.ph) * (y > land ? 1 : 0.6); on = on || s > 0.001; }
    M4.compose(V3(x, y, l.z), Q4.setFromEuler(E4.set(l.ph + t * l.w, l.ph * 2 + t * l.w * 0.6, Math.sin(4 * t + l.ph))), V3(s, s, s)); loose.setMatrixAt(i, M4); }); loose.instanceMatrix.needsUpdate = true; loose.visible = on; }
  const lamp = new T.PointLight(0xffd9a0, 0, 420, 1.3); world.add(lamp);
  const motesTex = K.canvasTex(64, 64, c => { const r = c.createRadialGradient(32, 32, 0, 32, 32, 32); r.addColorStop(0, 'rgba(255,250,228,1)'); r.addColorStop(0.2, 'rgba(255,214,130,.8)'); r.addColorStop(1, 'rgba(255,150,60,0)'); c.fillStyle = r; c.fillRect(0, 0, 64, 64); });
  const motes = Array.from({ length: 30 }, () => { const s = new T.Sprite(new T.SpriteMaterial({ map: motesTex, transparent: true, depthWrite: false, blending: T.AdditiveBlending, toneMapped: false })); s.renderOrder = 15; s.visible = false; world.add(s); s.userData = { a: rnd(), z: (rnd() - 0.5) * 200, v: 60 + rnd() * 130, d: rnd() * 0.9, x: (rnd() - 0.5) * 2, ph: rnd() * 6.283, k: 7 + rnd() * 9 }; return s; });
  const slitT = K.canvasTex(256, 256, c => { const r = c.createRadialGradient(128, 128, 0, 128, 128, 128); r.addColorStop(0, 'rgba(255,214,120,1)'); r.addColorStop(0.12, 'rgba(255,170,64,.62)'); r.addColorStop(0.4, 'rgba(255,120,30,.16)'); r.addColorStop(1, 'rgba(255,90,10,0)'); c.fillStyle = r; c.fillRect(0, 0, 256, 256); });
  const slit = K.glow(); slit.material.map = slitT; slit.material.toneMapped = false; slit.renderOrder = 16; world.add(slit);

  // ---- the seed ----
  const seed0 = X.tree.children.find(o => o.isMesh && o.geometry.type === 'LatheGeometry'), seed = new T.Mesh(seed0.geometry, new T.MeshPhysicalMaterial({ vertexColors: true, roughness: 0.3, clearcoat: 0.9, clearcoatRoughness: 0.2, emissive: 0x3a1a08 })); world.add(seed); const seedG = K.glow(); seedG.material.depthTest = false; world.add(seedG);

  // ---- the apple, whole and in two (origin: its middle) ----
  const AR = X.AR, AS = 0.98, whole = new T.Group(), inner = K.apple(); inner.position.y = AR; inner.children[0].material.emissive = new T.Color(0x6fae2a); whole.add(inner); world.add(whole);
  const prof = (() => { const p = X.appleG.attributes.position, pts = []; for (let i = 0; i <= 40; i++) { const x = p.getX(i), z = p.getZ(i); pts.push([Math.hypot(x, z), p.getY(i)]); } return pts; })();
  const fleshT = K.canvasTex(512, 512, (c, w) => { const s = w / 60, X0 = x => w / 2 + x * s, Y0 = y => w / 2 - y * s, path = k => { c.beginPath(); prof.forEach((p, i) => i ? c.lineTo(X0(p[0] * k), Y0(p[1] * k)) : c.moveTo(X0(0), Y0(p[1] * k))); for (let i = prof.length - 1; i >= 0; i--) c.lineTo(X0(-prof[i][0] * k), Y0(prof[i][1] * k)); c.closePath(); };
    c.fillStyle = '#c4161c'; c.fillRect(0, 0, w, w); path(0.955); c.fillStyle = '#f3e3a6'; c.fill(); path(0.90); const g = c.createRadialGradient(w / 2, w / 2, 0, w / 2, w / 2, 21 * s); g.addColorStop(0, '#fff6d2'); g.addColorStop(0.7, '#fdf0c0'); g.addColorStop(1, '#f6e6a8'); c.fillStyle = g; c.fill();
    c.strokeStyle = 'rgba(150,170,70,.55)'; c.lineWidth = 0.7 * s; c.beginPath(); c.moveTo(X0(0), Y0(13)); c.bezierCurveTo(X0(15), Y0(13), X0(13), Y0(-10), X0(0), Y0(-14)); c.bezierCurveTo(X0(-13), Y0(-10), X0(-15), Y0(13), X0(0), Y0(13)); c.stroke();
    for (const q of [-1, 1]) { c.fillStyle = '#e2cf8a'; c.beginPath(); c.ellipse(X0(q * 4.6), Y0(0), 3.3 * s, 6.2 * s, q * 0.35, 0, 6.2832); c.fill(); c.fillStyle = '#4a2210'; c.beginPath(); c.ellipse(X0(q * 4.6), Y0(-0.6), 2.0 * s, 4.1 * s, q * 0.35, 0, 6.2832); c.fill(); c.fillStyle = 'rgba(255,255,255,.35)'; c.beginPath(); c.ellipse(X0(q * 4.6 - 0.6), Y0(0.8), 0.5 * s, 1.5 * s, q * 0.35, 0, 6.2832); c.fill(); }
    c.fillStyle = '#7a5228'; c.fillRect(X0(-0.9), Y0(20), 1.8 * s, 7 * s); });
  // side -1: what is left of the cut (its flesh looks to +x)
  function halfApple(side) {
    const g = X.appleG.clone(), p = g.attributes.position, ix = g.index.array, keep = []; for (let i = 0; i < ix.length; i += 3) { const x = (p.getX(ix[i]) + p.getX(ix[i + 1]) + p.getX(ix[i + 2])) / 3; if (x * side > 0) keep.push(ix[i], ix[i + 1], ix[i + 2]); } g.setIndex(keep);
    const mat = X.appleMat.clone(); mat.color.set(0xffffff); mat.side = T.DoubleSide; const o = new T.Group(); o.add(new T.Mesh(g, mat));
    const s = new T.Shape(); prof.forEach((q, i) => i ? s.lineTo(q[0], q[1]) : s.moveTo(0, q[1])); for (let i = prof.length - 1; i >= 0; i--) s.lineTo(-prof[i][0], prof[i][1]); const f = new T.ShapeGeometry(s); const uv = f.attributes.uv, fp = f.attributes.position; for (let i = 0; i < uv.count; i++) uv.setXY(i, fp.getX(i) / 60 + 0.5, fp.getY(i) / 60 + 0.5);
    const face = new T.Mesh(f, new T.MeshStandardMaterial({ map: fleshT, roughness: 0.55, envMapIntensity: 0.6, side: T.DoubleSide })); face.rotation.y = Math.PI / 2; o.add(face);
    if (side < 0) { const st = X.tube([V3(-0.6, 13, 0), V3(0.4, 20, 0), V3(-0.8, 26, 0)], 1.3, 1.5, X.bark, 8); st.grow(1); o.add(st); } o.visible = false; world.add(o); return o; }
  const halfA = halfApple(-1), halfB = halfApple(1);
  const shadeA = pool(darkT, 0.7); world.add(shadeA);
  const pop = new T.Sprite(new T.SpriteMaterial({ map: K.canvasTex(256, 256, c => { const r = c.createRadialGradient(128, 128, 0, 128, 128, 128); r.addColorStop(0, 'rgba(255,255,255,1)'); r.addColorStop(0.2, 'rgba(255,240,200,.5)'); r.addColorStop(1, 'rgba(255,200,120,0)'); c.fillStyle = r; c.fillRect(0, 0, 256, 256); c.strokeStyle = 'rgba(255,255,255,.95)'; c.lineCap = 'round'; c.lineWidth = 5; for (let i = 0; i < 10; i++) { const a = i * Math.PI / 5 + 0.3; c.beginPath(); c.moveTo(128 + 62 * Math.cos(a), 128 + 62 * Math.sin(a)); c.lineTo(128 + 118 * Math.cos(a), 128 + 118 * Math.sin(a)); c.stroke(); } }), transparent: true, depthWrite: false, depthTest: false, blending: T.AdditiveBlending, toneMapped: false })); pop.renderOrder = 30; world.add(pop);
  // the ring that closes round the apple: two arcs, one from each side
  const haloU = { p: { value: 0 }, a: { value: 0 }, r: { value: 0.7 } }, halo = new T.Mesh(new T.PlaneGeometry(1, 1), new T.ShaderMaterial({ transparent: true, depthWrite: false, depthTest: false, blending: T.AdditiveBlending, uniforms: haloU,
    vertexShader: 'varying vec2 v; void main(){ v = uv * 2. - 1.; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.); }',
    fragmentShader: `varying vec2 v; uniform float p, a, r; void main(){ float d = length(v), an = acos(clamp(-v.y / max(d, .001), -1., 1.)) / 3.14159265; float on = 1. - smoothstep(p - .012, p + .012, an); vec3 c = mix(vec3(.45,.43,1.), vec3(.14,.76,1.), smoothstep(-.7, .7, v.x));
      float e = abs(d - r); gl_FragColor = vec4((c * (exp(-e * e / .0060) * .75) + mix(c, vec3(1.), .55) * (1. - smoothstep(.016, .030, e))) * on * a, 1.); }` })); halo.renderOrder = 28; world.add(halo);

  // =====================================================================================================================
  // The acting
  // =====================================================================================================================
  const UA = 122, ZA = 26;                                               // where they sit on their pages
  const REST_A = V3(-94, 0, 112);                                          // the apple before the first robot, over its page
  const HOLD = 46;                                                        // the height of an apple held before the belly
  const STAND = V3(-P / 2, 0, -DP / 2 - 52);                              // where the first robot is at the closed Duo
  // the hinge: how far the cover is up from the closed Duo (degrees)
  function hinge(t) {
    if (t < T_CRACK) return 0;
    if (t < T_OVER) return kf(t, [[T_CRACK, 0], [T_CRACK + 0.30, 15], [T_PUSH - 0.18, 17], [T_PUSH + 0.05, 11], [T_OVER, 104]]) + (t > T_CRACK + 0.3 && t < T_PUSH - 0.1 ? 0.8 * Math.sin((t - T_CRACK) * 30) : 0);
    if (t < T_THUD) { const k = (t - T_OVER) / (T_THUD - T_OVER); return 104 + 76 * (0.35 * k + 0.65 * k * k); }
    const s = t - T_THUD; return 180 - 13 * Math.abs(Math.sin(s * 11)) * Math.exp(-s * 5.5) * (s < 0.9 ? 1 : 0);
  }
  const LEAN_OUT = 0.16;
  K.variant = {
    name: 'iPhone Duo draft', dur: END, sys: 'iOS 27',
    frame(t0) {
      const t = Math.min(t0, END), w = t0 > END ? (t0 - END) % LOOP : 0, q = t - TS, idle = t0 > END ? 2 * Math.PI * w / LOOP : 0;
      // ---- the pages ----
      const th = hinge(t);
      // the wait: both pages breathe, and the right one comes up when the second robot looks under it
      const breathe = 1.6 * (1 - Math.cos(idle * 3)) / 2, liftB = kf(w, [[3.35, 0], [3.95, 5], [4.45, 13], [4.95, 13.5], [5.45, 0]]) + (w > 5.45 && w < 6.1 ? 1.6 * Math.abs(Math.sin((w - 5.45) * 11)) * Math.exp(-(w - 5.45) * 6) : 0);
      const settle = up(t, T_THUD + 0.9, 0.8);
      page.a[0] = breathe * RAD * settle; page.a[1] = (180 - th + (breathe + liftB) * settle) * RAD;
      left.rotation.z = -page.a[0]; right.rotation.z = page.a[1];
      const open = 180 - (page.a[0] + page.a[1]) / RAD, half2 = open / 2 * RAD;
      scrU.on.value = up(th, 0, 4); scrU.warm.value = up(th, 0, 3) * (0.55 + 0.6 * hump(t, 4.02, 0.12, 4.2, 0.5)) * (1 - 0.85 * up(t, T_PUSH + 0.35, 1.0)) * (1 - up(t, T_THUD, 0.6)); scrU.fold.value = 0.10 + 0.90 * (1 - up(open, 120, 60)); scrU.reach.value = 330 * up(t, T_THUD - 0.15, 1.3); scrU.ph.value = idle; { const s = (t - T_THUD) / 0.9; scrU.wave.value = s > 0 && s < 1 ? s : -1; scrU.wx.value = 60; }
      { const s1 = (t - T_PUT - 0.02) / 0.8, s2 = (t - 2.42) / 0.45, s3 = (t - 2.66) / 0.6, s = s3 > 0 ? s3 : s2 > 0 ? s2 : s1; covU.wave.value = s > 0 && s < 1 ? s : -1; covU.wx.value = P / 2; covU.wz.value = s2 > 0 ? -58 : 30; covU.glow.value = 0.5 * bump(s1) * (s1 > 0 ? 1 : 0); }

      // ---- the tree ----
      const thud = t - T_THUD, eff = Math.max(0, open), shake = ringing(q - Q_SNAP, 19, 3.2) * 0.075 + ringing(thud, 13, 3.4) * 0.17 + ringing(t - T_LAND, 17, 5) * 0.03 + ringing(w - 7.55, 20, 6) * 0.0;
      tree.visible = th > 2; tree.rotation.z = (90 - open / 2 + (page.a[1] - page.a[0]) / RAD * 0 - page.a[0] / RAD) * RAD * 1; if (th >= 179 || t > T_THUD) tree.rotation.z = (page.a[1] - page.a[0]) / 2 * 0.8;
      { const k = Math.sin(half2), stretch = ringing(thud, 13, 4) * 0.14; grove.scale.set(Math.max(0.02, k * k) * (1 - stretch * 0.7), (0.50 + 0.50 * sm(cl(eff / 165))) * (1 + stretch), lerp(0.55, 1, sm(cl(eff / 120)))); }
      setLeaves(cl((th - 25) / 150) * 0.72 + 0.28 * up(t, T_THUD, 0.6));
      const tug = up(q, Q_PULL, 0.25) * (q < Q_SNAP ? 1 : 0);
      grove.rotation.z = shake + 0.012 * Math.sin(idle * 2) + tug * 0.02 * Math.sin((q - Q_PULL) * 14); grove.rotation.x = 0.05 * (tug - 1.0 * (q >= Q_SNAP ? ringing(q - Q_SNAP - 0.0, 16, 4) - (1 - up(q, Q_SNAP, 0.1)) : 0));
      setLoose([thud - 0.05, q - Q_SNAP - 0.02]);
      // the light in the gap
      const crack = up(t, 2.82, 0.25) * (0.55 + 0.45 * Math.sin(t * 11) * Math.sin(t * 7.3)) * (1 - up(t, T_CRACK, 0.2)), spill = up(th, 1, 14) * (1 - up(t, T_OVER - 0.2, 0.9));
      { const e = onPage(-1, P + 2, 0, -60), u2 = 0.55 * P; lamp.position.set(-u2 * Math.cos(th / 2 * RAD), h + Math.max(8, u2 * Math.sin(th / 2 * RAD)), -DP / 2 + 60); lamp.intensity = 5200 * spill * (1 - 0.72 * up(th, 25, 55)) + 900 * crack; lamp.color.setHSL(0.10 + 0.05 * up(t, T_OVER, 0.6), 1, 0.78); slit.position.copy(e).add(V3(3, 2 + 0.9 * th, 30)); slit.scale.set(150 + 60 * spill, 46 + 100 * spill, 1); slit.material.opacity = 0.95 * crack + 0.6 * spill * (1 - up(th, 20, 45)); }
      motes.forEach(m => { const d = m.userData, s = t - (T_CRACK + 0.25 + d.a * 2.2), k = s / 1.5; m.visible = k > 0 && k < 1; if (!m.visible) return; const a = th / 2 * RAD, r = 30 + d.v * k * 1.3; m.position.set(-r * Math.cos(a) + 14 * Math.sin(3 * s + d.ph) + d.x * 26 * k, h + r * Math.sin(a) + 24 * k * k, d.z * 0.8); m.scale.setScalar(d.k); m.material.opacity = Math.sin(Math.PI * k) * 0.9; });
      floorL.scale.set(900, 1, 620); floorL.material.opacity = 0.05 + 0.10 * up(t, T_OVER, 1); floorL.position.set(lerp(-P / 2, 0, up(t, T_OVER - 0.4, 1)), -0.5, 0);

      // ---- the seed: in the hand, on the cover, down to the hinge ----
      const cov = (u, v, z) => { const a = Math.PI - th * RAD; return V3(u * Math.cos(a) + (v + h) * Math.sin(a), h + u * Math.sin(a) - (v + h) * Math.cos(a), z); };   // a point on the cover's outside, u from the hinge
      const SEEDU = P / 2, SEEDZ = 30, seedOn = cov(SEEDU, 10, SEEDZ);
      const put = kf(t, [[0.25, 0], [0.5, -0.22], [T_PUT, 1]]), hop2 = 13 * Math.abs(bump((t - 2.44) / 0.17)) + 9 * bump((t - 2.68) / 0.16);
      { const roll = up(t, 3.5, 0.55), u = lerp(SEEDU, -4, roll * roll), air = seedOn.clone().add(V3(2, 58, 6)), p = t < T_PUT ? air.lerp(seedOn, put) : cov(u, 10, SEEDZ - 26 * roll); p.y += hop2; const drop = cl((t - 4.0) / 0.12); p.y -= 26 * drop * drop; seed.visible = drop < 1; seed.position.copy(p); seed.scale.setScalar(1.35); seed.rotation.set(lerp(0.25, 1.35, up(t, T_PUT - 0.05, 0.22)), 0, 0.35 + 0.18 * ringing(t - T_PUT, 22, 5) - 9 * roll * roll + 0.5 * bump((t - 2.44) / 0.17));
        seedG.visible = seed.visible; seedG.position.copy(p); seedG.position.z += 8; seedG.scale.setScalar(74 + 10 * Math.sin(t * 5)); seedG.material.opacity = 0.55 * (1 - 0.5 * up(t, 1.0, 0.5) * (1 - up(t, 3.5, 0.2))); }

      // ---- the apple ----
      const setA = up(t, T_APPLE, 0.35), ripe = up(t, T_APPLE + 0.2, 0.85), hangAt = grove.localToWorld(HANG.clone()).add(V3(0, -AR * AS + 2, 0));
      const pull = up(q, Q_PULL, 0.3) * (q < Q_SNAP ? 1 : 0), sway = pull * (7 * Math.sin((q - Q_PULL) * 9.5) * (1 - 0.6 * up(q, Q_PULL + 0.55, 0.4))), strain = up(q, Q_PULL + 0.1, 0.85) * (q < Q_SNAP ? 1 : 0);
      const APPLE0 = hangAt.clone().add(V3(sway, -7 * pull, 5 * pull));
      const twoHalves = q >= Q_SNAP && q < Q_CLINK;
      const restA = onPage(-1, -REST_A.x, HOLD, REST_A.z), headTop = (r) => { r.base.updateMatrixWorld(true); return r.head.localToWorld(V3(0, 142 + AR * AS / S * 0.93, 4)); };
      // the wait's journey of the apple: over the crease, back down the lifted page, up onto the other's head and home
      const lane = 110, RAp = AR * AS * 0.93;
      const roll1 = up(w, 0.95, 1.15), roll2 = (() => { const k = cl((w - 4.05) / 0.95); return k * k * (2 - k); })(), side = w < 3 ? lerp(-74, 78, roll1) : lerp(78, -80, roll2);
      let ap = null, spin = 0;                                            // where the apple is in the wait
      const onFloor = x => { const p = onPage(x < 0 ? -1 : 1, Math.abs(x), RAp, lane); p.y -= 2.2 * Math.exp(-x * x / 60) * (1 - 0.2); return p; };
      const heldB = onPage(1, 94, HOLD + 2, 112);
      // ---- the camera ----
      const c = up(t, T_PUSH + 0.1, 1.55), cam = { x: lerp(-P / 2, 0, c), y: lerp(66, 124, c), z: lerp(-70, 0, c), zoom: lerp(0.89, 0.845, c), pitch: lerp(0.40, 0.42, c) };

      // =================================================================================================================
      // the first robot
      // =================================================================================================================
      const hopK = cl((t - T_HOP) / (T_LAND - T_HOP)), seat = onPage(-1, UA, 0, ZA), a = { gx: 0, gy: 0, blink: 0, wide: 0, lean: 0, nod: 0, yaw: 0, sq: 1, lid: 0, sway: 0, head: { x: 0, y: 0, z: 0 }, hands: [[null, 0], [null, 0]] };
      const breath = 0.010 * Math.sin(t0 > END ? idle * 5 : 0);
      if (q < 0) {
        // at the closed Duo: the seed, the wait for something to happen, the gap, the cover
        const watch = hump(t, 0.95, 0.3, 1.95, 0.25), puzzled = hump(t, 1.85, 0.3, 2.75, 0.2), ask = hump(t, 2.0, 0.2, 2.36, 0.14), knock = hump(t, 2.24, 0.18, 2.80, 0.22), see = hump(t, 2.86, 0.16, 3.5, 0.2), effort = hump(t, T_PUSH - 0.05, 0.3, T_OVER - 0.1, 0.25), peek = hump(t, T_CRACK + 0.15, 0.25, T_PUSH - 0.12, 0.2);
        const slideX = 34 * up(t, T_PUSH + 0.1, 0.9) * (1 - up(t, T_OVER - 0.1, 0.45)) - 26 * hump(t, 2.95, 0.4, T_PUSH, 0.4) - 78 * up(t, T_OVER + 0.05, 0.75), fr = t - T_THUD, scare = fr > -0.05 ? Math.exp(-Math.max(0, fr) * 4) * up(fr, -0.05, 0.08) : 0;
        a.pos = STAND.clone().add(V3(slideX, 0, 0));
        a.pos.y += 15 * bump((fr - 0.01) / 0.26);
        a.nod = 0.10 * hump(t, 0.5, 0.35, 1.0, 0.3) + 0.13 * watch - 0.05 * scare + 0.10 * peek; a.lean = 0.10 * effort - 0.15 * peek - 0.05 * see - 0.07 * hump(t, T_PUSH - 0.2, 0.2, T_PUSH + 0.1, 0.25) + 0.02 * puzzled;
        a.head.x = 0.13 * hump(t, 0.05, 0.3, 1.95, 0.25) + 0.10 * watch + 0.15 * knock * (1 - ask) + 0.05 * peek - 0.12 * hump(t, T_PUSH + 0.35, 0.4, T_THUD, 0.2); a.head.z = 0.21 * puzzled - 0.16 * peek + 0.05 * effort; a.head.y = -0.42 * see - 0.35 * peek + 0.30 * hump(t, T_PUSH + 0.4, 0.5, T_THUD + 0.2, 0.2);
        a.gy = -0.24 * (1 - ask) * (1 - up(t, T_PUSH + 0.3, 0.5)) - 0.05 * watch + 0.05 * ask; a.gx = -0.12 * see - 0.10 * peek + 0.10 * hump(t, T_PUSH + 0.4, 0.4, T_THUD, 0.2);
        a.wide = 0.30 * see + 0.22 * peek + 0.36 * scare; a.blink = Math.max(bump((t - 1.30) / 0.15), bump((t - 1.55) / 0.15), bump((t - 2.12) / 0.14), 0.45 * effort * (1 - up(t, T_OVER - 0.3, 0.2)), bump((t - T_THUD + 0.05) / 0.17));
        a.sq = 1 - 0.035 * hump(t, 0.3, 0.2, 0.5, 0.2) - 0.05 * bump((t - T_PUSH + 0.2) / 0.36) + 0.05 * up(t, T_PUSH + 0.3, 0.5) * (1 - up(t, T_OVER, 0.3)) - 0.06 * bump((fr + 0.02) / 0.16) - 0.05 * bump((fr - 0.26) / 0.24); a.lid = 7 * scare; a.droop = 0.5 * puzzled - 0.35 * see - 0.2 * scare; a.sway = 0.14 * ringing(fr, 30, 5);
        a.air = cl(a.pos.y / 40); a.floor = 0;
        // the hands: the right one has the seed and knocks, the left one takes the cover's edge at its back corner and brings it over
        const rel = up(t, T_PUT + 0.10, 0.34), hs = seed.position.clone().add(V3(9, 13, -9)); if (t > T_PUT) hs.copy(seedOn).add(V3(9, 13 + 26 * rel, -9 - 14 * rel));
        const kn = cov(P / 2 + 26, 22, -78).add(V3(0, 17 - 17 * Math.max(bump((t - 2.33) / 0.18) , bump((t - 2.57) / 0.18)), 0)), hR = t < 2.2 ? [hs, 1 - rel] : [kn, knock];
        const grip = up(t, 3.05, 0.35) * (1 - up(t, T_OVER - 0.02, 0.3)), edge = onPage(1, P + 3, -h / 2, -DP / 2 + 34), palm = up(t, T_PUSH + 0.35, 0.3) * (1 - up(t, T_OVER - 0.02, 0.3));
        const push = cov(P * 0.78, -h - 4, -DP / 2 + 40); a.hands = [[edge.clone().add(V3(-4, 2, -4)), grip], t < 3.1 ? hR : [push, palm]];
        if (scare > 0.02) { a.hands = [[a.pos.clone().add(V3(-104, 150, 34)), scare], [a.pos.clone().add(V3(104, 150, 34)), scare]]; }
        // it sees who is there, takes a run and jumps onto its page
        if (t > T_POP + 0.25) { const see2 = up(t, T_POP + 0.28, 0.2) * (1 - up(t, T_HOP - 0.05, 0.4)); a.head.y += 0.62 * see2; a.gx += 0.13 * see2; a.gy *= 1 - see2; a.head.z += 0.18 * see2; a.lean += 0.02 * see2; a.wide += 0.16 * see2; }
        if (t > T_HOP - 0.26) {
          const crouch = hump(t, T_HOP - 0.26, 0.2, T_HOP, 0.09), k = hopK, land = t - T_LAND; a.pos = a.pos.lerp(V3(-UA, h, ZA), sm(k) * 0.35 + k * 0.65); a.pos.y = lerp(0, seat.y, k) + 88 * 4 * k * (1 - k) * 0.72; if (k >= 1) a.pos = seat; a.floor = k > 0.25 ? seat.y : 0; a.air = cl(bump(k));
          a.sq = 1 - 0.15 * crouch + 0.10 * bump((t - T_HOP) / 0.3) + (land > 0 ? -0.17 * Math.exp(-land * 7) * Math.cos(land * 21) * (land < 1.1 ? 1 : 0) : 0); a.nod = 0.13 * crouch + 0.10 * bump(k); a.head.x = 0.12 * crouch - 0.10 * bump(k); a.wide = 0.18 * bump(k); a.blink = bump((t - T_LAND) / 0.18);
          const arms = Math.max(0.6 * crouch, bump(k * 0.9 + 0.1)); a.hands = [[a.pos.clone().add(V3(-112, lerp(16, 128, up(t, T_HOP, 0.15)), -20 * crouch)), arms], [a.pos.clone().add(V3(112, lerp(16, 128, up(t, T_HOP, 0.15)), -20 * crouch)), arms]]; a.lid = 9 * bump((k - 0.45) / 0.5) + 5 * bump(land / 0.2); a.sway = 0.12 * ringing(land, 28, 5);
        }
      }
      // =================================================================================================================
      // the second robot: a picture on the other page until the page lies open
      // =================================================================================================================
      const pk = cl((t - T_POP) / 0.36), pu = pk <= 0 ? 0 : 1 - Math.exp(-6.2 * (t - T_POP)) * Math.cos((t - T_POP) * 15) * (t - T_POP < 1.1 ? 1 : 0), seatB = onPage(1, UA, 0, ZA), b = { pos: seatB, roll: page.a[1], gx: 0, gy: 0, blink: 0, wide: 0, lean: 0, nod: 0, yaw: 0, sq: 1, lid: 0, sway: 0, head: { x: 0, y: 0, z: 0 }, hands: [[null, 0], [null, 0]] };
      B.base.visible = th > 20; b.fall = 88 * RAD * (1 - pu); b.flatK = 0.03 + 0.97 * cl(back(cl((t - T_POP) / 0.42)));  if (pk <= 0) { b.pos = onPage(1, UA, 1.2, ZA + 34); } else b.pos = onPage(1, UA, 1.2 * (1 - pk), ZA + 34 * (1 - sm(pk)));
      { const s = t - T_POP; b.sq = 1 + 0.16 * ringing(s - 0.05, 17, 5); b.lid = 13 * Math.max(0, ringing(s - 0.12, 15, 5)); b.sway = 0.25 * ringing(s - 0.1, 24, 4); b.blink = Math.max(1 - up(s, 0.34, 0.12), bump((s - 0.62) / 0.13)); b.wide = 0.28 * hump(s, 0.36, 0.15, 0.9, 0.3); const flail = hump(s, 0.03, 0.2, 0.3, 0.45); b.hands = [[seatB.clone().add(V3(-100, 130, 40)), flail], [seatB.clone().add(V3(104, 138, 40)), flail]];
        if (s > 0.6 && q < 0) { const lk = hump(t, T_POP + 0.62, 0.22, 7.95, 0.3); b.head.y = -0.55 * lk; b.gx = -0.12 * lk; b.head.x = -0.03 * lk; b.sq *= 1 - 0.05 * bump((t - T_LAND - 0.02) / 0.22); } }
      // both, once they sit across from each other: they look, tilt their heads the same way as in a mirror, and wave at once
      if (t > T_LAND + 0.1 && q < 0) { const m = hump(t, T_LAND + 0.12, 0.25, 8.0, 0.2), tl = hump(t, 7.18, 0.25, 7.62, 0.25), wv = hump(t, 7.3, 0.25, 7.95, 0.25), f = 15 * Math.sin((t - 7.3) * 17) * wv;
        a.head.y = 0.55 * m; a.gx = 0.12 * m; a.head.z = 0.24 * tl; b.head.z = -0.24 * tl; a.wide = 0.2 * m * (1 - tl); a.smile = b.smile = tl; a.hands = [[a.pos.clone().add(V3(-112 + f, 138, 16)), wv], [null, 0]]; b.hands = [[null, 0], [seatB.clone().add(V3(112 - f, 138, 16)), wv]]; }
      // =================================================================================================================
      // the tail: one apple for two
      // =================================================================================================================
      if (q >= 0) {
        a.pos = seat; a.roll = -page.a[0]; b.fall = 0; b.flatK = 1; b.pos = seatB; b.sq = 1; b.lid = 0; b.sway = 0; b.wide = 0; b.blink = 0;
        const both = (f) => { f(a, 1, 0); f(b, -1, 1); };                // d: the way to the other one (+1 = to our right)
        const sn = q - Q_SNAP, ck = q - Q_CLINK;
        both((r, d, i) => {
          const seeA = hump(q, 0.0, 0.25, 0.42, 0.2), seeO = hump(q, 0.42, 0.18, 0.72, 0.18) + hump(q, 2.86, 0.2, 3.25, 0.22), reach = up(q, 0.60 + 0.05 * i, 0.32), rec = sn > 0 ? Math.exp(-sn * 3.0) * Math.cos(sn * 8.5) * up(sn, 0, 0.07) * (sn < 1.6 ? 1 : 0) : 0, own = hump(q, 2.35 + 0.08 * i, 0.25, 2.9, 0.15), an = hump(q, 3.30, 0.24, 3.56, 0.14), joy = hump(q, Q_CLINK + 0.06, 0.2, 5.0, 0.5), let1 = sn > 0 ? 1 - up(sn, 0, 0.12) : strain;   // the pull goes over into the recoil
          r.head.y = d * (0.30 * seeA + 0.60 * seeO + 0.42 * hump(q, 0.75, 0.2, Q_SNAP, 0.2) + 0.45 * hump(q, 3.3, 0.2, 5.2, 0.4)); r.head.x = -0.14 * seeA + 0.10 * own - 0.03 * let1 + 0.06 * joy; r.gx = d * (0.10 * seeA + 0.12 * seeO + 0.08 * let1 + 0.10 * hump(q, 3.4, 0.2, 5.0, 0.3)); r.gy = 0.14 * seeA - 0.20 * own - 0.05 * joy;
          r.lean = d * (0.13 * hump(q, 0.6, 0.35, 1.1, 0.4) - 0.24 * let1 - 0.36 * rec + 0.15 * up(q, 3.5, 0.2) * (1 - up(q, 4.5, 0.6)) - 0.09 * an); r.head.z = d * (0.12 * let1 + 0.16 * hump(q, 2.86, 0.2, 3.3, 0.2) + 0.10 * joy) + d * 0.2 * rec;
          r.sq = 1 + 0.03 * let1 - 0.12 * bump(sn / 0.2) * (sn > 0 ? 1 : 0) - 0.05 * bump((ck + 0.05) / 0.25) + breath; r.lid = (sn > 0 ? 9 * bump(sn / 0.35) : 0) + 4 * bump(ck / 0.25); r.sway = d * -0.2 * (sn > 0 ? ringing(sn, 26, 4) : 0);
          r.wide = 0.32 * hump(q, Q_SNAP - 0.02, 0.06, 2.35, 0.3) + 0.16 * seeA + 0.12 * own; r.blink = Math.max(0.62 * strain * (sn < 0 ? 1 : 0), bump((q - 0.36) / 0.14), bump((q - 2.95 - 0.1 * i) / 0.15), bump((q - 5.35 - 0.12 * i) / 0.15)); r.smile = joy;
        });
        // where the two halves (and the hands with them) are
        const f0 = 1 - Math.exp(-Math.max(0, sn) * 7), meet = up(q, 3.52, Q_CLINK - 3.52), M0 = V3(0, 100, 84), wind = hump(q, 3.28, 0.24, 3.52, 0.12);
        const handUp = [[-1, halfA, seat, a], [1, halfB, seatB, b]].map(([s, o, st, r], i) => {
          const cut = V3(s * 3 * strain, 0, 0), hold = V3(s * lerp(96, 86, up(q, 2.3, 0.5)), h + lerp(100, 68, up(q, 2.1, 0.4)) + 16 * bump(sn / 0.5), 120), p = APPLE0.clone().add(cut).lerp(hold, sn > 0 ? f0 : 0); if (sn > 0) p.x -= s * 9 * ringing(sn - 0.1, 9, 4); p.x += s * 14 * wind; p.y += 6 * wind;
          p.lerp(M0, meet); if (meet >= 1) p.x = 0; o.visible = twoHalves; o.position.copy(p); const turn = f0 * (1 - meet) * (1 - 0.35 * wind); o.rotation.set(-0.15 * turn, s * 1.12 * turn, s * (-0.10 * turn - 0.5 * ringing(sn, 10, 4))); o.scale.setScalar(AS); return p; });
        // the whole apple: on its twig while they pull, from the clink on in both pairs of hands, then the first robot's
        const give = up(q, 4.75, 0.6), wp = q < Q_SNAP ? APPLE0 : M0.clone().lerp(restA, give); whole.visible = !twoHalves; whole.position.copy(wp); whole.rotation.set(0, 0, q < Q_SNAP ? 0 : 0.10 * ringing(ck, 24, 6)); { const e = 1 + 0.10 * strain * (q < Q_SNAP ? 1 : 0) + 0.12 * bump(ck / 0.22) * (ck > 0 ? 1 : 0); whole.scale.set(AS * e, AS / Math.sqrt(e), AS); }
        inner.children[1].visible = true;
        const gA = twoHalves ? handUp[0] : wp, gB = twoHalves ? handUp[1] : wp, apart = f0 * (1 - meet), ra = up(q, 0.60, 0.32), rb = up(q, 0.65, 0.32) * (1 - up(q, 4.7, 0.45));
        // while each has its half both hands hold it (from under and from its outer side); on one apple each has its own side
        const one = 21 * AS + 6, sA = q >= Q_CLINK ? up(q, 4.65, 0.45) : 0;
        a.hands = [[gA.clone().add(V3(-one + (1 - sA) - apart, lerp(-4 + sA, -7, apart), lerp(8 - 2 * sA, 4, apart))), ra], [gA.clone().add(V3(lerp(-10, 2, apart), lerp(-20, -25, apart), lerp(12, 8, apart))).lerp(gA.clone().add(V3(one, -6, 8)), sA), ra]];
        b.hands = [[gB.clone().add(V3(lerp(10, -2, apart), lerp(-20, -25, apart), lerp(12, 8, apart))), rb], [gB.clone().add(V3(one - 1 + 1 * apart, lerp(-4, -7, apart), lerp(8, 4, apart))), rb]];
        a.head.x += 0.10 * hump(q, 5.0, 0.4, 5.9, 0.4); a.gy -= 0.16 * hump(q, 5.0, 0.3, 5.9, 0.4); b.head.y += -0.4 * hump(q, 5.2, 0.4, 5.9, 0.4); b.gx += -0.1 * hump(q, 5.2, 0.4, 5.9, 0.4);
        // =================================================================================================================
        // the wait
        // =================================================================================================================
        if (t0 > END) {
          // 1: rolled over the crease; 2: the second robot looks under its page and the apple is gone; 3: up onto its head, and back
          const put1 = up(w, 0.45, 0.4), got1 = up(w, 2.05, 0.4) * (1 - up(w, 2.95, 0.4)), lost = w - 4.05, got2 = up(w, 4.98, 0.35), tossT = cl((w - 6.75) / 0.72), onHead = w >= 7.47 && w < 8.62, ret = cl((w - 8.62) / 0.66);
          a.head = { x: 0, y: 0, z: 0 }; b.head = { x: 0, y: 0, z: 0 }; a.gx = b.gx = a.gy = b.gy = 0; a.lean = b.lean = 0; a.sq = b.sq = 1 + breath; a.wide = b.wide = 0; a.smile = b.smile = 0;
          const S1 = onFloor(-74), S2 = onFloor(78);
          if (w < 0.95) { ap = restA.clone().lerp(S1, put1); } else if (w < 2.1) { ap = onFloor(side); spin = -(side + 74) / RAp; } else if (w < 4.05) { ap = S2.clone().lerp(heldB, got1); spin = -152 / RAp; }
          else if (w < 5.0) { ap = onFloor(side); spin = -152 / RAp - (side - 78) / RAp; } else if (w < 6.75) { ap = onFloor(-80).lerp(restA, got2); spin = lerp(6 / RAp, 0, got2); }
          // the arm's reach over its own hat
          const an3 = hump(w, 6.42, 0.24, 6.66, 0.10), peekU = hump(w, 3.3, 0.45, 4.55, 0.35), dbl = hump(w, 4.95, 0.15, 5.75, 0.3), smug = hump(w, 5.5, 0.35, 6.35, 0.3), proud = hump(w, 2.3, 0.35, 3.05, 0.25);
          const toA = x => Math.max(-1, Math.min(1, x / 150));
          const ax = ap ? ap.x : 0, follow1 = hump(w, 0.95, 0.15, 2.3, 0.3);
          // the first robot
          a.head.y = 0.45 * hump(w, 0.05, 0.3, 0.5, 0.3) + 0.55 * follow1 * cl((ax + 74) / 120) + 0.50 * hump(w, 2.3, 0.3, 4.1, 0.25) + 0.30 * hump(w, 4.1, 0.2, 4.7, 0.3) + 0.22 * dbl - 0.10 * smug + 0.52 * hump(w, 6.2, 0.3, 9.3, 0.35);
          a.head.x = 0.16 * hump(w, 0.5, 0.25, 1.5, 0.4) + 0.17 * hump(w, 4.2, 0.25, 5.3, 0.4) - 0.10 * hump(w, 6.95, 0.25, 9.2, 0.35) + 0.08 * hump(w, 9.2, 0.2, 9.6, 0.3); a.head.z = 0.14 * hump(w, 3.4, 0.35, 4.05, 0.2) - 0.16 * smug;
          a.gx = 0.10 * hump(w, 0.05, 0.25, 0.5, 0.25) + 0.12 * follow1 * cl((ax + 60) / 100) + 0.10 * hump(w, 2.3, 0.3, 4.1, 0.25) + 0.12 * hump(w, 5.35, 0.2, 5.75, 0.2) + 0.12 * hump(w, 6.2, 0.25, 9.0, 0.3); a.gy = -0.20 * hump(w, 0.5, 0.25, 1.3, 0.4) - 0.22 * hump(w, 4.15, 0.2, 5.2, 0.3) + 0.10 * hump(w, 6.95, 0.2, 9.0, 0.3) + 0.12 * smug;
          a.wide = 0.24 * hump(w, 4.1, 0.15, 5.1, 0.3) + 0.16 * hump(w, 7.0, 0.2, 7.7, 0.4); a.blink = Math.max(bump((w - 0.30) / 0.15), bump((w - 2.65) / 0.15), bump((w - 5.62) / 0.15), bump((w - 5.85) / 0.15), bump((w - 9.55) / 0.15));
          a.smile = hump(w, 7.6, 0.3, 9.2, 0.3); a.lean = 0.12 * hump(w, 0.6, 0.35, 1.25, 0.5) + 0.05 * hump(w, 4.4, 0.4, 5.1, 0.4) - 0.07 * an3 + 0.08 * bump((w - 6.66) / 0.4) - 0.06 * bump((w - 9.22) / 0.35); a.sq = 1 + breath - 0.09 * an3 + 0.07 * bump((w - 6.68) / 0.3) - 0.06 * bump((w - 9.26) / 0.28) - 0.03 * bump((w - 5.0) / 0.25);
          // the second robot
          b.head.y = -0.45 * hump(w, 0.15, 0.3, 0.8, 0.3) - 0.45 * follow1 * cl((90 - ax) / 120) + 0.62 * peekU - 0.42 * hump(w, 5.0, 0.18, 6.9, 0.3) - 0.42 * hump(w, 8.95, 0.25, 9.6, 0.35);
          b.head.x = 0.14 * hump(w, 1.4, 0.3, 2.6, 0.3) + 0.22 * peekU + 0.20 * hump(w, 4.62, 0.12, 4.95, 0.12) + 0.05 * proud * Math.sin(w * 9) - 0.16 * bump((w - 8.42) / 0.26) + 0.26 * bump((w - 8.56) / 0.24) ; b.head.z = 0.22 * peekU - 0.14 * proud - 0.10 * hump(w, 5.3, 0.25, 6.2, 0.3) + (onHead ? 0.10 * Math.sin((w - 7.47) * 8.5) * Math.exp(-(w - 7.47) * 1.3) * (1 - up(w, 8.3, 0.2)) : 0);
          b.gx = -0.10 * hump(w, 0.15, 0.25, 0.8, 0.3) - 0.10 * follow1 * cl((80 - ax) / 100) + 0.13 * peekU - 0.12 * hump(w, 5.05, 0.15, 6.9, 0.3); b.gy = -0.14 * hump(w, 1.4, 0.3, 2.6, 0.3) - 0.22 * peekU - 0.24 * hump(w, 4.62, 0.12, 4.98, 0.1) + 0.26 * hump(w, 7.0, 0.25, 8.6, 0.25);
          b.wide = 0.36 * hump(w, 4.72, 0.1, 5.7, 0.4) + 0.18 * hump(w, 7.4, 0.15, 8.3, 0.3); b.blink = Math.max(bump((w - 1.2) / 0.15), bump((w - 4.55) / 0.13), bump((w - 5.35) / 0.13), bump((w - 5.55) / 0.13), bump((w - 7.43) / 0.16), bump((w - 9.1) / 0.15)); b.smile = Math.max(proud, hump(w, 7.75, 0.3, 8.35, 0.2), hump(w, 9.0, 0.3, 9.6, 0.3));
          b.lean = -0.08 * hump(w, 1.4, 0.35, 2.1, 0.3) + 0.24 * peekU; b.sq = 1 + breath - 0.05 * bump((w - 2.02) / 0.24) - 0.08 * bump((w - 7.45) / 0.26) - 0.07 * bump((w - 8.40) / 0.26) + 0.07 * bump((w - 8.58) / 0.26) + 0.02 * proud; b.lid = 6 * bump((w - 4.74) / 0.25); b.sway = 0.14 * ringing(w - 7.47, 24, 4);
          a.roll = -page.a[0]; b.roll = page.a[1];
          pose(B, b);
          if (w >= 6.75) { const top = headTop(B), hd = restA.clone().add(V3(4, 10, 4)); if (w < 7.47) { ap = hd.clone().lerp(top, tossT); ap.y += 40 * 4 * tossT * (1 - tossT) * 0.55; spin = -6.283 * sm(tossT); } else if (onHead) ap = top; else { ap = top.clone().lerp(restA, ret); ap.y += 40 * 4 * ret * (1 - ret) * 0.55; spin = 6.283 * sm(ret); if (w > 9.28) ap = restA.clone().add(V3(0, -5 * bump((w - 9.28) / 0.3), 0)); } if (w < 6.8) ap.y += 0; }
          if (an3 > 0 && w < 6.75) ap.y -= 9 * an3;
          whole.visible = true; halfA.visible = halfB.visible = false; whole.position.copy(ap); whole.rotation.set(0, 0, spin); if (onHead) whole.rotation.z = -(b.head.z || 0); whole.scale.setScalar(AS);
          // the hands on it
          const hA = Math.max(1 - up(w, 1.0, 0.3), up(w, 4.72, 0.28) * (1 - up(w, 6.92, 0.4)), up(w, 8.8, 0.36)), at = w > 1 && w < 4.7 ? S1 : w >= 6.75 && w < 9.28 ? restA.clone().add(V3(12 * bump((w - 6.72) / 0.75), 46 * bump((w - 6.72) / 0.75), 0)) : ap, catchA = w > 4.6 && w < 5.0 ? onFloor(-80) : at, follow = 26 * bump((w - 0.95) / 0.5);
          a.hands = [[catchA.clone().add(V3(-one, -3, 6)).add(V3(follow * 0.4, 0, 0)), hA], [catchA.clone().add(V3(one * (1 - put1 * (w < 2 ? 1 : 0)) - 12 * put1 * (w < 2 ? 1 : 0), -6 + 22 * put1 * (w < 2 ? 1 : 0), 8)).add(V3(follow, 0, 0)), hA]];
          const hB = up(w, 1.55, 0.4) * (1 - up(w, 3.15, 0.4)), under = onPage(1, P + 1, -h / 2, 66), gr = hump(w, 3.35, 0.35, 4.85, 0.35), cB = w < 2.1 || w > 4.05 ? S2 : ap, shrug = hump(w, 5.25, 0.25, 6.1, 0.35), fear = hump(w, 7.35, 0.15, 8.3, 0.4);
          b.hands = [[cB.clone().add(V3(-one, -4, 6)), hB], [cB.clone().add(V3(one, -4, 6)).lerp(under, gr / Math.max(0.001, gr + hB)), Math.min(1, hB + gr)]];
          if (shrug > 0) b.hands = [[seatB.clone().add(V3(-104, 62, 66)), shrug], [seatB.clone().add(V3(104, 62, 66)), shrug]]; if (fear > 0) b.hands = [[seatB.clone().add(V3(-116, 104, 24)), fear], [seatB.clone().add(V3(116, 104, 24)), fear]];
        }
      } else { a.roll = 0; whole.visible = t > T_APPLE; halfA.visible = halfB.visible = false; whole.position.copy(hangAt); const s = Math.max(0.0001, AS * (0.24 * back(setA) + 0.76 * ripe) * (1 + 0.12 * bump((t - T_APPLE - 0.85) / 0.35))); whole.scale.setScalar(s); whole.position.y += (AR * AS) - AR * s; whole.rotation.set(0, 0, 0.06 * ringing(t - T_LAND, 9, 1.5)); inner.userData.ripe(ripe); inner.children[0].material.emissiveIntensity = 0.55 * (1 - ripe); }
      if (q >= 0) { inner.userData.ripe(1); inner.children[0].material.emissiveIntensity = 0; }
      pose(A, a); pose(B, b);
      // the apple's shade on the page under it
      { const p = twoHalves ? null : whole.position, low = p ? cl(1 - (p.y - h - RAp) / 90) : 0; shadeA.visible = low > 0.02 && whole.visible; if (shadeA.visible) { const s = p.x < 0 ? -1 : 1, f = onPage(s, Math.abs(p.x), 0.7, p.z); shadeA.position.copy(f); shadeA.rotation.z = s < 0 ? -page.a[0] : page.a[1]; shadeA.scale.set(62 + 40 * (1 - low), 1, 52 + 30 * (1 - low)); shadeA.material.opacity = 0.75 * low; } }
      // the snap's flash and the ring that closes
      { const s = q - Q_SNAP, k = cl(s / 0.22); pop.visible = s >= 0 && k < 1; pop.position.copy(APPLE0); pop.scale.setScalar(30 + 120 * Math.sqrt(k)); pop.material.opacity = 1 - k * k; }
      { const s = q - Q_CLINK; halo.visible = s > 0 && s < 1.7; halo.position.set(0, 100, 84); halo.quaternion.copy(X.camera.quaternion); const g = 1 + 0.10 * bump((s - 0.42) / 0.35) + 0.5 * up(s, 1.0, 0.7); halo.scale.setScalar(150 * g); haloU.p.value = 1.02 * up(s, 0.0, 0.46); haloU.a.value = 1.0 * (1 - up(s, 0.95, 0.7)); }

      K.cam(cam.x, cam.y, cam.z, PX, PY, cam.zoom, cam.pitch); X.camera.updateMatrixWorld(); halo.quaternion.copy(X.camera.quaternion);
      const v = t < TS ? Math.min(8, Math.max(0, 8 * Math.pow(t / TS, 1.1) - 0.2)) : 8 + 1.6 * up(q, 0.3, 5.2);
      return { v, c };
    },
    param: u => u.c,
    under(t, u) { const c = u.c; K.ring(u.v, { cx: PX, cy: PY, R: 150, a: 1 - sm(cl(c / 0.35)) }); K.ring(u.v, { cx: TX, cy: 300, R: 58, lw: 3.2, a: sm(cl((c - 0.55) / 0.45)) }); },
    ui(t, u) { K.texts('iPhone Duo', K.stageLine(u.v, 'iOS'), K.fakeSecs(u.v), { cx: TX, y: 196, k: 0.8 }); },
  };
  // the making and the tail at 30 pictures a second, the wait at 20
  K.variant.spec = function () {
    const parts = []; for (let k = 0; k < 9; k++) parts.push([CUT[k], CUT[k + 1], Math.round((CUT[k + 1] - CUT[k]) * 1000)]);
    return { parts, tail: [TS, END, TAIL * 1000, 30], loop: [END, END + LOOP, LOOP * 1000, 20], ring: [PX, PY], hole: true };
  };
  // the double page in frame pixels, where the opening onto the guest starts (as wide as the page is at its middle)
  K.variant.holeRect = function () {
    const px = (x, z) => { const v = V3(x, h, z).project(X.camera); return [(v.x + 1) / 2 * W, (1 - v.y) / 2 * H]; };
    return [px(-P, 0)[0], px(0, -DP / 2)[1], px(P, 0)[0], px(0, DP / 2)[1]];
  };
  K.start();
})();
