// The first run's and the what's new screen's picture: the tree that outgrows the robot. The seed waits in the open jar; planted,
// it grows with the phone check, one part per check, until it is the logo's picture; then it outgrows the jar: the head is
// carried up like a hat and the crown spreads. The four apples are NOT in these frames: the app draws them (orchard-apple
// frames) where track() says, because which of them ripen depends on the phone.
// The Android robot is reproduced or modified from work created and shared by Google and used according to terms
// described in the Creative Commons 3.0 Attribution License.
(function () {
  const K = Kit, X = K.X, T = K.T, V3 = K.V3, cl = K.cl, sm = K.sm, D = K.D, W = K.W, H = K.H;
  const lerp = (a, b, k) => a + (b - a) * k, seg = (x, a, b) => cl((x - a) / (b - a)), bump = x => Math.sin(Math.PI * cl(x));
  let sn = 23; const rnd = () => { sn = (sn * 16807) % 2147483647; return sn / 2147483647; };
  // seconds: the seed waits (a loop), it is planted, four checks, the tree outgrows the jar, the end (a loop)
  const IDLE = 3.0, PLANT = 2.0, C1 = 1.7, C2 = 1.5, C3 = 1.8, C4 = 1.2, OUT = 3.0, END = 6.0;
  const S = [0]; [IDLE, PLANT, C1, C2, C3, C4, OUT, END].forEach(d => S.push(S[S.length - 1] + d));
  const seed = X.tree.children.find(m => m.isMesh && !m.isInstancedMesh && m.material.vertexColors && m.geometry.attributes.color && m.renderOrder === 6);
  const glow0 = X.tree.children.find(m => m.isSprite); const glow = K.glow(); X.droid.add(glow);

  // the crown above the jar
  const up = new T.Group(); X.droid.add(up);
  const top = X.tube([V3(0, 20, 7), V3(3, 48, 6), V3(-4, 84, 2), V3(3, 122, 0), V3(0, 168, 0)], 4.6, 2.6, X.bark, 40); up.add(top);
  const HOOK = [V3(-101, 134, 40), V3(101, 138, 40), V3(-40, 193, 52), V3(43, 197, 52)];     // where the four stalks hang
  const TIP = [[-116, 150, 10, .42], [116, 154, 10, .46], [-88, 192, 14, .62], [90, 196, 12, .66], [-42, 214, 6, .8], [42, 218, 4, .84], [-64, 158, -30, .55], [66, 162, -30, .58], [0, 206, 24, .74], [-120, 176, -10, .6], [121, 180, -10, .63], [0, 186, -30, .7], [-34, 170, 22, .56], [36, 174, 22, .6], [-66, 176, 4, .6], [68, 180, 4, .64], [-94, 162, -8, .5], [96, 166, -8, .54]];
  const boughs = TIP.map(([x, y, z, at], i) => { const a = top.userData.curve.getPointAt(at), b = V3(x, y, z), m = a.clone().lerp(b, .5).add(V3(0, 9, 0)); const t = X.tube([a, m, b], 3.2, 1, X.bark, 18); up.add(t); return t; });
  const N = 980, leaves = new T.InstancedMesh(X.leafG, new T.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.45, clearcoat: 0.4, side: T.DoubleSide }), N); leaves.renderOrder = 6; leaves.frustumCulled = false; up.add(leaves);
  const data = [], c = new T.Color();
  for (let i = 0; i < N; i++) {
    const t = TIP[i % TIP.length], d = V3(rnd() - .5, rnd() - .5, rnd() - .5).normalize(), r = 5 + 25 * Math.sqrt(rnd());
    const p = V3(t[0], t[1], t[2]).add(d.clone().multiplyScalar(r).multiply(V3(1.05, .72, .8)));
    const q = new T.Quaternion().setFromUnitVectors(V3(0, 1, 0), d.clone().add(V3(0, .25, .1)).normalize()).multiply(new T.Quaternion().setFromAxisAngle(V3(0, 1, 0), rnd() * 6.283));
    data.push({ p, q, s: .8 + rnd() * .5, at: rnd() }); c.setHSL(.22 + rnd() * .08, .76 + rnd() * .2, .24 + rnd() * .18); leaves.setColorAt(i, c); }
  const M = new T.Matrix4();
  const grow = p => { for (let i = 0; i < N; i++) { const L = data[i], a = cl((p - L.at * .65) / .35), s = a <= 0 ? .0001 : L.s * X.back(a); M.compose(L.p, L.q, V3(s, s, s)); leaves.setMatrixAt(i, M); } leaves.instanceMatrix.needsUpdate = true; };

  const WAIT = V3(0, 86, 62), SOILED = V3(0, X.SOIL + 9, 52);
  const HAT = 172;                                                                         // how far the head is carried up
  let first = { x: 0, y: 0, s: 0 };
  const v = new T.Vector3();
  const px = p => { v.copy(p); X.droid.updateMatrixWorld(true); X.droid.localToWorld(v); X.camera.updateMatrixWorld(true); v.project(X.camera); return [(v.x + 1) / 2 * W, (1 - v.y) / 2 * H]; };
  function head(dy, tilt, look, ex, ey, wide, lids) {
    X.head.position.y = dy; X.head.position.x = 0; X.head.rotation.set(look, 0, tilt); K.gaze(ex, ey);
    X.eyes.forEach(o => { o.scale.x = 1 + wide; o.scale.y = (1 + wide) * (1 - lids); });
  }
  const variant = K.variant = { name: 'orchard', dur: S[8], frame(t) {
    let i = 0; while (i < 7 && t >= S[i + 1]) i++; const u = t - S[i], q = u / (S[i + 1] - S[i]);
    let P = 9, G = 0, w = 0;
    if (i === 0) P = 1; else if (i === 1) P = lerp(1, 3, q); else if (i === 2) P = lerp(3, 5.5, q); else if (i === 3) P = lerp(5.5, 7, q); else if (i === 4) P = lerp(7, 8, q); else if (i === 5) P = lerp(8, 9, q);
    else if (i === 6) G = q; else { G = 1; w = q; }
    D.setLine(P, false, 0, 0);
    X.apple.visible = false; if (G > 0) X.twig.visible = false;
    glow.visible = false; glow0.visible = i > 1; X.arms.forEach(a => { a.rotation.z = 0; a.rotation.x = 0; });
    if (i === 0) {                                                                         // it looks at the seed that floats in the open jar
      const f = Math.sin(q * 2 * Math.PI); seed.visible = true; seed.position.copy(WAIT).add(V3(0, 3.2 * f, 0)); seed.rotation.set(0, 0, .22 + .1 * f); seed.scale.set(2.1, 2.1, 1.3);
      glow.visible = true; glow.position.copy(seed.position).add(V3(0, 0, -6)); glow.scale.setScalar(86 + 8 * f);
      const b = bump(seg(u, 2.2, 2.42)); head(74 + 1.6 * f, .05 * f, .17, 0, -.27, .08, .86 * b);
      [1, -1].forEach((s, k) => { X.arms[k === 0 ? 1 : 0].rotation.z = s * (.16 + .03 * f); });
    } else if (i === 1) {
      const fall = seg(q, .04, .34), sink = sm(seg(q, .5, .94)), shut = sm(seg(q, .46, .8)), k = lerp(2.1, 1.35, sm(seg(q, .05, .55)));
      seed.visible = true; seed.position.copy(WAIT).lerp(SOILED, fall * fall); if (q > .34) { seed.position.copy(SOILED).lerp(V3(0, -46, 52), sink); seed.position.y += 7 * bump(seg(q, .34, .5)); }
      seed.rotation.set(0, 0, lerp(.22, -.14, seg(q, 0, .7))); seed.scale.set(k, k, k * .6);
      glow.visible = q < .5; glow.position.copy(seed.position); glow.scale.setScalar(86 * (1 - seg(q, .1, .5)) + .01);
      head(74 * (1 - shut) - 4 * bump(seg(q, .78, .96)), 0, .17 * (1 - shut), 0, -.27 * (1 - shut), .1 * (1 - shut), .9 * bump(seg(q, .82, 1)));
      [1, -1].forEach((s, k2) => { X.arms[k2 === 0 ? 1 : 0].rotation.z = s * .16 * (1 - shut); });
    }
    // it outgrows the jar
    const rise = sm(seg(G, .16, .52)), lift = X.back(seg(G, .42, .8)), spread = seg(G, .34, .86), crown = seg(G, .4, .97);
    top.grow(cl(.2 + rise) * (G > .14 ? 1 : 0)); boughs.forEach((m, j) => m.grow(sm(cl(spread * 1.5 - j * .035)))); grow(crown);
    if (i >= 6) {
      const shake = Math.sin(G * 150) * .02 * seg(G, .02, .1) * (1 - seg(G, .14, .22)), a = seg(G, .16, .32) * (1 - sm(seg(G, .72, .98))), wob = Math.sin((G - .2) * 26) * .13 * seg(G, .2, .3) * (1 - seg(G, .5, 1));
      const lookL = sm(seg(w, .06, .12)) * (1 - sm(seg(w, .26, .32))), lookR = sm(seg(w, .36, .42)) * (1 - sm(seg(w, .56, .62))), bl = Math.max(bump(seg(w, .31, .345)), bump(seg(w, .7, .735)), bump(seg(w, .93, .965)));
      const wave = X.back(seg(w, .66, .71)) * (1 - sm(seg(w, .88, .95)));
      const settle = sm(seg(G, .8, 1)), br = Math.sin(w * 2 * Math.PI * 2);
      head(116 * rise + (HAT - 116) * lift + 16 * bump(seg(G, .16, .4)) + 1.2 * br * settle, shake + wob + .1 * lookL - .1 * lookR + .07 * settle, .16 * bump(seg(G, 0, .2)) + .1 * settle, -.3 * lookL + .3 * lookR, -.24 * bump(seg(G, 0, .22)) - .2 * (lookL + lookR), .3 * bump(seg(G, .12, .6)), .86 * Math.max(bl, bump(seg(G, .84, .93))));
      X.arms[1].rotation.z = 2.5 * X.back(a) * (a > 0 ? 1 : 0) + wave * (2.35 + .3 * Math.sin((w - .7) * 6 * 13) * seg(w, .7, .72)); X.arms[0].rotation.z = -2.5 * X.back(a) * (a > 0 ? 1 : 0);
      X.droid.position.y += -5 * bump(seg(G, .06, .2)) + 7 * bump(seg(G, .18, .4));
    }
    // the camera: close on the jar, then back until the whole tree is in
    const c1 = sm(seg(G, .06, .56)); K.cam(0, lerp(52, 122, c1), 0, W / 2, lerp(H * .56, H * .5, c1), lerp(1.0, .97, c1), lerp(.11, .05, c1));
    // the first apple: small in the jar at the fourth check, carried out to its bough
    const inJar = V3(36, 14, 40), k0 = sm(seg(P, 8, 9)), m0 = sm(seg(G, .2, .74)), at = inJar.clone().lerp(HOOK[0], m0); at.y += 42 * bump(m0); at.z += 30 * bump(m0);
    const p0 = px(at), p1 = px(at.clone().add(V3(10, 0, 0)));
    first = { x: p0[0], y: p0[1], s: (p1[0] - p0[0]) / 10 * (P <= 8 ? 0 : lerp(k0, 1.36, m0)) };
    return {};
  },
    track: () => [first.x, first.y, first.s],
    hooks: () => { variant.frame(S[7]); return HOOK.map(h => { const a = px(h), b = px(h.clone().add(V3(10, 0, 0))); return [a[0], a[1], (b[0] - a[0]) / 10 * 1.36]; }); },
  };
  // the app's apple pictures: k = 0 green, 1 red; 256 world-free pixels, the stalk's top at (.5, STALK) of the square
  K.variant.appleOnly = k => { X.droid.visible = false; X.scene.children.forEach(o => { if (o.isMesh) o.visible = false; });
    const a = K.variant.a || (K.variant.a = K.apple()); if (!a.parent) X.scene.add(a); a.visible = true; { const m = a.children[0].material; m.vertexColors = k > 0; m.color.set(k > 0 ? 0xffffff : 0x7fae35); m.needsUpdate = true; } a.rotation.y = -.5; a.position.set(0, 0, 0);
    K.cam(0, -19, 0, W / 2, H / 2, 7.4, .05); };
  K.variant.spec = () => ({ parts: [IDLE, PLANT, C1, C2, C3, C4, OUT, END].map((d, k) => [S[k], S[k + 1] - (k === 0 ? 1e-6 : 0), Math.round(d * 1000)]), ring: [W / 2, H / 2], hole: null });
  K.variant.param = () => 0;
  K.start();
})();
