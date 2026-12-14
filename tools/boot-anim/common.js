// Boot-animation drafts: shared harness. Uses droid3d.js (the accepted robot/tree scene, unchanged apart from an exported
// handle `Droid3D.x`) and adds: a full-frame 1080x1920 renderer with the same camera as the app's frames, the app's ten-part
// ring + texts (from droid.html), small builders (rounded-rect cases with a recess, glass, apple, leaves) and the player /
// capture loop. A variant file defines `Kit.variant = { dur, sys, title, frame(t) -> ui params }`.
// The Android robot is reproduced or modified from work created and shared by Google and used according to terms
// described in the Creative Commons 3.0 Attribution License.
(function () {
  const D = Droid3D, X = D.x, T = X.T, V3 = X.V3, cl = X.cl, sm = X.sm;
  const SZ = window.KIT_SIZE || [1080, 1920], W = SZ[0], H = SZ[1], U = 3, VS = 990;           // 360 x 640 "units", 3 px each; VS = the app frame's square at zoom 1
  const out = document.createElement('canvas'); out.width = W; out.height = H; const g = out.getContext('2d');
  X.renderer.setPixelRatio(1); X.renderer.setSize(W, H, false);
  const cam = X.camera; D.plus(1);
  const Kit = { W, H, U, out, g, D, X, T, V3, cl, sm, back: X.back };

  // Camera as the app's D.frame(0,62,850,24) does it, but over the whole frame: world point (px,py,pz) lands on pixel
  // (sx,sy); zoom 1 = the app's size. pitch = how far the camera sits above the target (95/860 = the app's).
  Kit.cam = function (px, py, pz, sx, sy, zoom, pitch) {
    const dist = 850 / zoom; cam.fov = 24; cam.aspect = 1;
    cam.position.set(px, py + (pitch === undefined ? 95 / 860 : pitch) * dist, pz + dist); cam.lookAt(px, py, pz);
    cam.setViewOffset(VS, VS, VS / 2 - sx, VS / 2 - sy, W, H); cam.updateProjectionMatrix();
  };

  // ---- the app's ring and texts (droid.html) ----
  const ST = [[1, 'Reading the kernel'], [3, 'Starting the kernel'], [5, 'The kernel is running'], [9, "@'s system volume is mounted"], [10, "Making @'s data (first start only)"], [14, 'Starting launchd'], [18, 'launchd is up'], [30, 'The display server (@D) is up'], [41, 'The home screen (@H) is starting'], [52, '@ runs; its first picture is still to come']];
  const TIMES = [0].concat(ST.map(s => s[0]));
  const col = i => { const a = [124, 123, 255], b = [53, 194, 255], q = i / 9; return 'rgb(' + a.map((v, k) => Math.round(v + (b[k] - v) * q)).join(',') + ')'; };
  const lg = (x0, y0, x1, y1, ...s) => { const r = g.createLinearGradient(x0, y0, x1, y1); s.forEach((v, i) => r.addColorStop(i / (s.length - 1), v)); return r; };
  Kit.stageLine = function (v, sys, disp, home) {
    const n = v <= 0.001 ? 0 : Math.min(10, Math.ceil(v - 1e-6));
    return n === 0 ? 'Starting' : ST[n - 1][1].replace('@D', disp || 'backboardd').replace('@H', home || 'SpringBoard').replace('@', sys);
  };
  Kit.fakeSecs = v => { v = Math.max(0, Math.min(10, v)); const i = Math.min(9, Math.floor(v)); return Math.round(TIMES[i] + (TIMES[i + 1] - TIMES[i]) * (v - i)); };
  // ring: v in stages (0..10). o: {cx, cy, R (units), a (alpha)}
  Kit.ring = function (v, o) {
    const cx = o.cx, cy = o.cy, R = (o.R || 150) * U, a = o.a === undefined ? 1 : o.a, lw = (o.lw || 5) * U; if (a <= 0) return;
    g.save(); g.globalAlpha = a;
    for (let i = 0; i < 10; i++) { const a0 = (-90 + i * 36 + 4.5) * Math.PI / 180, a1 = (-90 + (i + 1) * 36 - 4.5) * Math.PI / 180;
      g.lineCap = 'round'; g.lineWidth = lw; g.strokeStyle = '#2a2c36'; g.shadowBlur = 0; g.beginPath(); g.arc(cx, cy, R, a0, a1); g.stroke();
      const f = cl(v - i); if (f > 0) { g.strokeStyle = col(i); g.shadowColor = col(i); g.shadowBlur = 10 * U; g.beginPath(); g.arc(cx, cy, R, a0, a0 + (a1 - a0) * f); g.stroke(); } }
    g.restore();
  };
  Kit.texts = function (title, line, secs, o) {
    const cx = o.cx, y = o.y, a = o.a === undefined ? 1 : o.a, k = o.k || 1; if (a <= 0) return;
    g.save(); g.globalAlpha = a; g.textAlign = 'center'; g.shadowBlur = 0;
    g.fillStyle = '#fff'; g.font = '600 ' + 22 * U * k + 'px system-ui, Segoe UI, Roboto, sans-serif'; g.fillText(title, cx, y * U);
    g.fillStyle = '#c9c9d2'; g.font = 15 * U * k + 'px system-ui, Segoe UI, Roboto, sans-serif'; g.fillText(line, cx, (y + 34 * k) * U);
    g.fillStyle = '#6f707c'; g.font = 12 * U * k + 'px system-ui, Segoe UI, Roboto, sans-serif'; g.fillText(secs + ' s', cx, (y + 56 * k) * U);
    g.restore();
  };
  // the edge light of the first 1.4 s
  Kit.edge = function (t) {
    const e = t < 1.4 ? 1 - t / 1.4 : 0; if (e <= 0) return;
    g.save(); g.globalAlpha = e; g.strokeStyle = lg(0, 0, W, H, '#35c2ff', '#7c7bff'); g.lineWidth = 4 * U; g.shadowColor = '#5a9bff'; g.shadowBlur = 24 * U;
    g.beginPath(); g.roundRect(2 * U, 2 * U, W - 4 * U, H - 4 * U, 36 * U); g.stroke(); g.restore();
  };
  // the standard pair: ring round the robot's centre and the three text lines under it
  Kit.stdUI = function (t, v, sys, o) {
    o = o || {}; const cx = W / 2, cy = (o.cy || 268) * U;
    Kit.ring(v, { cx, cy, R: o.R || 150, a: o.ringA });
    Kit.texts(o.title || sys, Kit.stageLine(v, sys, o.disp, o.home), Kit.fakeSecs(v), { cx, y: (o.ty || (o.cy || 268) + 202), a: o.textA });
  };

  // ---- builders ----
  const shape = (w, h, r) => { const s = new T.Shape(), x = -w / 2, y = -h / 2; s.moveTo(x + r, y); s.lineTo(x + w - r, y); s.absarc(x + w - r, y + r, r, -Math.PI / 2, 0, false);
    s.lineTo(x + w, y + h - r); s.absarc(x + w - r, y + h - r, r, 0, Math.PI / 2, false); s.lineTo(x + r, y + h); s.absarc(x + r, y + h - r, r, Math.PI / 2, Math.PI, false);
    s.lineTo(x, y + r); s.absarc(x + r, y + r, r, Math.PI, Math.PI * 1.5, false); return s; };
  Kit.rrShape = shape;
  const metal = (c, rough) => new T.MeshPhysicalMaterial({ color: c, metalness: 1, roughness: rough === undefined ? 0.3 : rough, envMapIntensity: 1.25, clearcoat: 0.25, clearcoatRoughness: 0.4 });
  Kit.metal = metal;
  const canvasTex = (w, h, draw, srgb) => { const c = document.createElement('canvas'); c.width = w; c.height = h; draw(c.getContext('2d'), w, h); const t = new T.CanvasTexture(c); if (srgb !== false) t.colorSpace = T.SRGBColorSpace; t.anisotropy = 4; return t; };
  Kit.canvasTex = canvasTex;
  // A device body with a recessed screen: opaque case with a hole (real walls), a floor you can draw on, a glass pane and a glint.
  // Local axes: x right, y up, z toward the viewer; z = 0 is the middle of the case's depth.
  Kit.recess = function (o) {
    const grp = new T.Group(), d = o.depth, b = o.bevel === undefined ? 1.2 : o.bevel;
    const sh = shape(o.w, o.h, o.r); sh.holes.push(shape(o.iw, o.ih, o.ir));
    const geo = new T.ExtrudeGeometry(sh, { depth: d, bevelEnabled: true, bevelThickness: b, bevelSize: b, bevelSegments: 4, curveSegments: 20 }); geo.translate(0, 0, -d / 2);
    const bodyMat = o.mat || metal(0xdadde3, 0.3); const body = new T.Mesh(geo, bodyMat); body.renderOrder = 3; grp.add(body);
    const slab = new T.Mesh(new T.ExtrudeGeometry(shape(o.w - 0.4, o.h - 0.4, o.r), { depth: 2, bevelEnabled: false, curveSegments: 20 }), bodyMat); slab.position.z = -d / 2 - 2.0; grp.add(slab);
    const floorMat = new T.MeshBasicMaterial({ map: o.floorTex, toneMapped: false }); const floor = new T.Mesh(new T.ShapeGeometry(shape(o.iw, o.ih, o.ir), 16), floorMat); floor.position.z = -d / 2 + 0.1; grp.add(floor);
    const glassMat = new T.MeshPhysicalMaterial({ color: 0x000000, roughness: 0.04, metalness: 0, clearcoat: 1, clearcoatRoughness: 0.03, transparent: true, opacity: 0.16, depthWrite: false, envMapIntensity: 1.8 });
    const glass = new T.Mesh(new T.ShapeGeometry(shape(o.iw + 0.6, o.ih + 0.6, o.ir), 16), glassMat); glass.position.z = d / 2 - (o.sink === undefined ? 1.4 : o.sink); glass.renderOrder = 20; grp.add(glass);
    const glint = new T.Mesh(new T.ShapeGeometry(shape(o.iw, o.ih, o.ir), 16), new T.MeshBasicMaterial({ map: canvasTex(64, 128, (c, w, h) => { const r = c.createLinearGradient(0, h, w, 0); r.addColorStop(0, 'rgba(255,255,255,0)'); r.addColorStop(0.34, 'rgba(255,255,255,0)'); r.addColorStop(0.46, 'rgba(255,255,255,.10)'); r.addColorStop(0.52, 'rgba(255,255,255,.04)'); r.addColorStop(0.6, 'rgba(255,255,255,.05)'); r.addColorStop(0.7, 'rgba(255,255,255,0)'); c.fillStyle = r; c.fillRect(0, 0, w, h); }), transparent: true, depthWrite: false, blending: T.AdditiveBlending, toneMapped: false }));
    // the shape's uv are in world units: remap to 0..1
    { const uv = glint.geometry.attributes.uv, p = glint.geometry.attributes.position; for (let i = 0; i < uv.count; i++) uv.setXY(i, p.getX(i) / o.iw + 0.5, p.getY(i) / o.ih + 0.5); }
    { const uv = floor.geometry.attributes.uv, p = floor.geometry.attributes.position; for (let i = 0; i < uv.count; i++) uv.setXY(i, p.getX(i) / o.iw + 0.5, p.getY(i) / o.ih + 0.5); }
    glint.position.z = glass.position.z + 0.15; glint.renderOrder = 21; grp.add(glint);
    grp.userData = { glass, glint, floor, body };
    return grp;
  };
  // a soft additive glow
  const glowTex = canvasTex(128, 128, (c) => { const r = c.createRadialGradient(64, 64, 0, 64, 64, 64); r.addColorStop(0, 'rgba(255,244,214,.9)'); r.addColorStop(0.3, 'rgba(255,200,120,.35)'); r.addColorStop(1, 'rgba(255,170,80,0)'); c.fillStyle = r; c.fillRect(0, 0, 128, 128); });
  Kit.glow = function () { const s = new T.Sprite(new T.SpriteMaterial({ map: glowTex, transparent: true, depthWrite: false, depthTest: true, blending: T.AdditiveBlending })); s.renderOrder = 15; return s; };
  // an apple like the tree's, own material (colour green -> white = ripe), hung from its stalk (origin at the stalk's top)
  const unripe = new T.Color(0x86b93a), white = new T.Color(0xffffff);
  Kit.apple = function () {
    const grp = new T.Group(), mat = X.appleMat.clone(), body = new T.Mesh(X.appleG, mat); body.position.y = -X.AR; body.renderOrder = 7; grp.add(body);
    const stalk = X.tube([V3(0, -7, 0), V3(1.2, -1, 0), V3(0, 4, 0)], 1.3, 1.5, X.bark, 8); stalk.grow(1); grp.add(stalk);
    grp.userData.ripe = k => { mat.color.copy(unripe).lerp(white, sm(cl(k * 1.4 - 0.2))); };
    grp.userData.ripe(0); return grp;
  };
  // leaves along a tube's curve (one mesh each), grown with the branch
  const leafMat = h => new T.MeshPhysicalMaterial({ color: new T.Color().setHSL(h, 0.8, 0.34), roughness: 0.45, clearcoat: 0.4, side: T.DoubleSide });
  Kit.leaves = function (curve, specs, parent) {
    const list = specs.map((s, i) => { const m = new T.Mesh(X.leafG, leafMat(0.24 + 0.05 * ((i * 7) % 5) / 4)); m.renderOrder = 6; const p = curve.getPointAt(s.at);
      m.position.copy(p).add(V3(s.dx || 0, s.dy || 0, s.dz || 0)); m.quaternion.setFromUnitVectors(V3(0, 1, 0), V3(s.ax, s.ay, s.az || 0.3).normalize()).multiply(new T.Quaternion().setFromAxisAngle(V3(0, 1, 0), s.spin || 0)); m.userData = s; parent.add(m); m.visible = false; return m; });
    return p => list.forEach(m => { const a = cl((p - m.userData.at) / 0.2), s = a <= 0 ? 0.0001 : m.userData.s * X.back(a); m.visible = a > 0; m.scale.set(s, s, s); });
  };
  // put the eyes' look direction (the app's own formula)
  Kit.gaze = function (ex, ey) { X.eyes.forEach(o => { const n = V3().copy(o.userData.n); n.x += ex; n.y += ey; n.normalize(); o.position.set(83 * n.x, 60 + 83 * n.y, 83 * n.z); o.quaternion.setFromUnitVectors(V3(0, 0, 1), n); }); };
  Kit.darkFloor = (iw, ih, tint) => canvasTex(128, Math.round(128 * ih / iw), (c, w, h) => { const r = c.createRadialGradient(w / 2, h / 2, 0, w / 2, h / 2, Math.max(w, h) * 0.7); r.addColorStop(0, tint || '#10131c'); r.addColorStop(1, '#030409'); c.fillStyle = r; c.fillRect(0, 0, w, h); });

  // ---- player / capture ----
  Kit.drawFrame = function (t) {
    const V = Kit.variant; const ui = V.frame(t) || {};
    D.render(); g.fillStyle = '#000'; g.fillRect(0, 0, W, H); if (V.under) V.under(t, ui); g.drawImage(D.canvas, 0, 0, W, H);
    if (V.ui) V.ui(t, ui); Kit.edge(t);
  };
  Kit.start = function () {
    if (window.PACK) { return; }                    // pack mode (render_packs.py): the driver draws the frames itself
    const q = new URLSearchParams(location.search), V = Kit.variant;
    document.title = V.name; document.body.style.cssText = 'margin:0;background:#101014;color:#9a9aa6;font:14px system-ui;display:flex;flex-direction:column;align-items:center;height:100vh;overflow:hidden';
    out.style.cssText = 'max-width:100vw;height:calc(100vh - 44px);aspect-ratio:' + W + '/' + H + ';background:#000;margin-top:4px'; document.body.appendChild(out);
    if (q.get('cap')) { (async () => { const jobs = await (await fetch('/jobs')).json(); try { for (const j of jobs) { Kit.drawFrame(j.t); const b = await new Promise(r => out.toBlob(r, 'image/png')); for (let k = 0; ; k++) { try { await fetch('/f/' + j.i, { method: 'POST', body: b }); break; } catch (x) { if (k > 8) throw x; await new Promise(r => setTimeout(r, 300)); } } } await fetch('/done', { method: 'POST', body: 'ok' }); } catch (e) { await fetch('/done', { method: 'POST', body: String(e.stack || e) }); } })(); return; }
    const bar = document.createElement('div'); bar.style.cssText = 'height:36px;display:flex;gap:10px;align-items:center'; document.body.appendChild(bar);
    const rng = document.createElement('input'); rng.type = 'range'; rng.min = 0; rng.max = V.dur; rng.step = 0.01; rng.value = 0; rng.style.width = '320px';
    const lab = document.createElement('span'); lab.style.width = '60px'; let playing = !q.get('t'), t0 = performance.now(), cur = parseFloat(q.get('t') || 0);
    const btn = document.createElement('button'); btn.textContent = playing ? 'pause' : 'play'; btn.onclick = () => { playing = !playing; btn.textContent = playing ? 'pause' : 'play'; t0 = performance.now() - cur * 1000; };
    rng.oninput = () => { cur = +rng.value; playing = false; btn.textContent = 'play'; };
    bar.append(btn, rng, lab);
    (function loop(now) { if (playing) { cur = ((now - t0) / 1000) % (V.dur + 0.8); } Kit.drawFrame(Math.min(cur, V.dur)); rng.value = Math.min(cur, V.dur); lab.textContent = cur.toFixed(2) + ' s'; requestAnimationFrame(loop); })(performance.now());
  };
  window.Kit = Kit;
})();
