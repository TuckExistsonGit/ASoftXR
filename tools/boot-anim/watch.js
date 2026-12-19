// watchOS draft v2: the robot wears a watch. It brings its forearm up in front of the camera (the watch gets large by
// staging, the camera only pans down a little to make room); the tree grows in the jar; one branch leaves through the
// lid's seam, runs along the arm and goes in at the crown; inside the screen a twig, two leaves and the apple.
(function () {
  const K = Kit, X = K.X, T = K.T, V3 = K.V3, cl = K.cl, sm = K.sm, back = K.back, D = K.D, U = K.U, W = K.W;
  const DUR = 10.8;
  const PD = [0.30, 0.70, 0.55, 0.40, 0.75, 0.25, 0.75, 0.95], T0 = 0.8, CUM = [0]; PD.forEach(d => CUM.push(CUM[CUM.length - 1] + d));
  const P_END = T0 + CUM[8];
  const Pof = t => { const s = t - T0; if (s <= 0) return 0; for (let k = 0; k < 8; k++) if (s < CUM[k + 1]) return k + (s - CUM[k]) / PD[k]; return 8; };
  const lerp = (a, b, k) => a + (b - a) * k;

  // ---- layout: where the forearm ends up, from the camera's own numbers ----
  const CY0 = 804, CY1 = 640, TY0 = 470, TY1 = 530, PPU = 10.5, ARM_DY = 640;
  const F = 495 / Math.tan(12 * Math.PI / 180), CAM = V3(0, 62 + 95 / 860 * 850, 850), fwd = V3(0, 62, 0).sub(CAM).normalize(), upv = V3(0, 1, 0).sub(fwd.clone().multiplyScalar(fwd.y)).normalize();
  const AXC = CAM.clone().add(fwd.clone().multiplyScalar(F / PPU)).add(upv.clone().multiplyScalar(-ARM_DY / PPU));
  const RA = 14.5, RF = 13, SC = RF / RA, HX = 24, WX = 22;
  const rr = (w, h, r, n) => { n = n || 12; const p = [], c = [[w / 2 - r, h / 2 - r, 0], [-w / 2 + r, h / 2 - r, 1], [-w / 2 + r, -h / 2 + r, 2], [w / 2 - r, -h / 2 + r, 3]]; c.forEach(q => { for (let i = 0; i <= n; i++) { const a = (q[2] + i / n) * Math.PI / 2; p.push(new T.Vector2(q[0] + r * Math.cos(a), q[1] + r * Math.sin(a))); } }); return new T.Shape(p); };

  // ---- the arm with an elbow (the robot's own material) ----
  const solid = X.arms[1].children[0].material; X.arms[1].visible = false;
  const rig = new T.Group(); X.droid.add(rig);
  const cylG = new T.CylinderGeometry(1, 1, 1, 40, 1, true), cylU = new T.CylinderGeometry(1, 1, 1, 40, 1, true), cylU0 = cylU.attributes.position.array.slice(), sphG = new T.SphereGeometry(1, 40, 24);
  const mk = g => { const m = new T.Mesh(g, solid); rig.add(m); return m; };
  const cU = mk(cylU), cF = mk(cylG), sS = mk(sphG), sE = mk(sphG), sH = mk(sphG), Yax = V3(0, 1, 0);
  const seg = (m, a, b, r) => { const d = b.clone().sub(a), L = d.length(); m.position.copy(a).add(b).multiplyScalar(0.5); m.quaternion.setFromUnitVectors(Yax, d.normalize()); m.scale.set(r, L, r); };
  const S = V3(104, 32, 0), E0 = V3(104, 2, 0), H0 = V3(104, -28, 0), E1 = AXC.clone().add(V3(HX, 0, 0)), H1 = AXC.clone().add(V3(-HX, 0, 0));

  // ---- the watch (local: x = along the arm toward the elbow, y = 12 o'clock, z = out of the wrist) ----
  const wg = new T.Group(); rig.add(wg);
  const toX = new T.Matrix4().makeBasis(V3(0, 1, 0), V3(0, 0, 1), V3(1, 0, 0));    // a shape drawn in (y, z), extruded along x
  const CW = 18, CH = 21, ZB = 13.6, ZT = ZB + 6.6, ZM = ZB + 3.3;
  const alu = new T.MeshPhysicalMaterial({ color: 0xe6e8ec, metalness: 0.8, roughness: 0.36, envMapIntensity: 1.5 }), aluD = new T.MeshPhysicalMaterial({ color: 0xcfd2d8, metalness: 0.8, roughness: 0.4, envMapIntensity: 1.4 });
  // band: one closed loop round the wrist that meets the case at its two ends
  { const f0 = Math.atan(9.6 / 16), f1 = 1.3, rb = p => { const a = Math.abs(p), r0 = 16 / Math.cos(Math.min(a, f0)); return a < f0 ? r0 : a < f1 ? r0 + (15.45 - r0) * sm((a - f0) / (f1 - f0)) : 15.45; };
    const loop = off => { const pts = []; for (let i = 0; i < 160; i++) { const p = -Math.PI + i / 160 * 2 * Math.PI, r = rb(p) + off; pts.push(new T.Vector2(r * Math.sin(p), r * Math.cos(p))); } return pts; };
    const bs = new T.Shape(loop(0.8)); bs.holes.push(new T.Path(loop(-0.8).reverse()));
    const bg = new T.ExtrudeGeometry(bs, { depth: 11.4, bevelEnabled: true, bevelThickness: 0.45, bevelSize: 0.35, bevelSegments: 4, curveSegments: 4 }); bg.translate(0, 0, -5.7); bg.applyMatrix4(toX);
    const band = new T.Mesh(bg, new T.MeshPhysicalMaterial({ color: 0x35c2ff, roughness: 0.6, clearcoat: 0.25, clearcoatRoughness: 0.5, envMapIntensity: 0.8 })); wg.add(band); }
  // case
  { const g = new T.ExtrudeGeometry(rr(CW - 3.4, CH - 3.4, 4.0), { depth: 3.2, bevelEnabled: true, bevelThickness: 1.7, bevelSize: 1.7, bevelSegments: 10, curveSegments: 28 }); g.translate(0, 0, ZB + 1.7);
    wg.add(new T.Mesh(g, alu)); }
  // the black face, and the picture layer on it (the small ring)
  { const face = new T.Mesh(new T.ShapeGeometry(rr(CW - 3.2, CH - 3.2, 4.1), 24), new T.MeshBasicMaterial({ color: 0x040405 })); face.position.z = ZT + 0.04; wg.add(face); }
  const scr = document.createElement('canvas'); scr.width = 256; scr.height = 315; const sg = scr.getContext('2d'), scrTex = new T.CanvasTexture(scr); scrTex.colorSpace = T.SRGBColorSpace; scrTex.anisotropy = 8;
  const scrM = new T.Mesh(new T.PlaneGeometry(13, 16), new T.MeshBasicMaterial({ map: scrTex, transparent: true, toneMapped: false, depthWrite: false })); scrM.position.z = ZT + 0.12; scrM.renderOrder = 3; wg.add(scrM);
  const col = i => { const a = [124, 123, 255], b = [53, 194, 255], q = i / 9; return 'rgb(' + a.map((v, k) => Math.round(v + (b[k] - v) * q)).join(',') + ')'; };
  const RCX = 128, RCY = 152, RR = 104;
  function drawScreen(v, on, warm) {
    sg.clearRect(0, 0, 256, 315); if (on <= 0) { scrTex.needsUpdate = true; return; }
    const gr = sg.createRadialGradient(RCX, RCY, 0, RCX, RCY, 170); gr.addColorStop(0, 'rgba(60,34,20,' + 0.85 * warm + ')'); gr.addColorStop(1, 'rgba(0,0,0,0)'); sg.fillStyle = gr; sg.fillRect(0, 0, 256, 315);
    sg.globalAlpha = on; sg.lineCap = 'round'; sg.lineWidth = 9;
    for (let i = 0; i < 10; i++) { const a0 = (-90 + i * 36 + 5.5) * Math.PI / 180, a1 = (-90 + (i + 1) * 36 - 5.5) * Math.PI / 180;
      sg.strokeStyle = '#2a2c36'; sg.shadowBlur = 0; sg.beginPath(); sg.arc(RCX, RCY, RR, a0, a1); sg.stroke();
      const f = cl(v - i); if (f > 0) { sg.strokeStyle = col(i); sg.shadowColor = col(i); sg.shadowBlur = 12; sg.beginPath(); sg.arc(RCX, RCY, RR, a0, a0 + (a1 - a0) * f); sg.stroke(); } }
    sg.globalAlpha = 1; sg.shadowBlur = 0; scrTex.needsUpdate = true;
  }
  // crystal: a domed pane over the face
  { const g = new T.ExtrudeGeometry(rr(CW - 4.0, CH - 4.0, 3.7), { depth: 1.0, bevelEnabled: true, bevelThickness: 1.7, bevelSize: 1.25, bevelSegments: 8, curveSegments: 24 }); g.translate(0, 0, ZT + 1.7);
    const m = new T.Mesh(g, new T.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.03, metalness: 0, clearcoat: 1, clearcoatRoughness: 0.02, transparent: true, opacity: 0.035, depthWrite: false, envMapIntensity: 0.4 })); m.renderOrder = 20; wg.add(m); }
  // crown (ridged, with its collar and cap) and the flat side button, both on the elbow's side
  const CRY = 4.4, CRX = CW / 2;
  { const gs = new T.Shape(); for (let i = 0; i < 64; i++) { const a = i / 64 * 6.2832, r = i % 2 ? 2.85 : 2.5; if (i) gs.lineTo(r * Math.cos(a), r * Math.sin(a)); else gs.moveTo(r, 0); } gs.closePath();
    const g = new T.ExtrudeGeometry(gs, { depth: 2.3, bevelEnabled: true, bevelThickness: 0.25, bevelSize: 0.2, bevelSegments: 2 }); g.applyMatrix4(toX);
    const crown = new T.Mesh(g, alu); crown.position.set(CRX + 0.55, CRY, ZM); wg.add(crown);
    const collar = new T.Mesh(new T.CylinderGeometry(1.7, 1.7, 1.2, 24), aluD); collar.rotation.z = Math.PI / 2; collar.position.set(CRX + 0.1, CRY, ZM); wg.add(collar);
    const cap = new T.Mesh(new T.SphereGeometry(2.45, 28, 16), alu); cap.scale.set(0.22, 1, 1); cap.position.set(CRX + 3.05, CRY, ZM); wg.add(cap);
    const bgm = new T.ExtrudeGeometry(rr(6.6, 2.5, 1.1, 6), { depth: 0.75, bevelEnabled: true, bevelThickness: 0.2, bevelSize: 0.2, bevelSegments: 3, curveSegments: 10 }); bgm.applyMatrix4(toX);
    const btn = new T.Mesh(bgm, aluD); btn.position.set(CRX - 0.15, -4.9, ZM); wg.add(btn); }
  // inside the screen: the twig from the crown's side, two leaves, the apple
  const inner = new T.Group(); wg.add(inner);
  const sprout = X.tube([V3(6.3, CRY, ZT + 1.3), V3(4.3, CRY + 0.9, ZT + 1.5), V3(2.0, CRY + 0.6, ZT + 1.7), V3(0.3, CRY - 0.6, ZT + 1.8)], 0.55, 0.36, X.bark, 24); sprout.renderOrder = 4; inner.add(sprout);
  const iLeaves = K.leaves(sprout.userData.curve, [{ at: 0.34, s: 0.19, ax: 0.5, ay: 1, az: 0.25, spin: 0.4, dy: 0.2 }, { at: 0.66, s: 0.21, ax: -0.9, ay: 0.7, az: 0.25, spin: 2.6, dy: 0.2 }], inner);
  const iApple = K.apple(); iApple.position.set(0.3, CRY - 0.55, ZT + 1.8); inner.add(iApple);
  const iGlow = K.glow(); iGlow.position.set(0.3, 0.2, ZT + 0.5); inner.add(iGlow);

  // ---- the branch: trunk -> lid seam -> along the upper arm -> over the elbow -> along the forearm -> the crown ----
  const xaF = V3(1, 0, 0), wPos = H1.clone().add(xaF.clone().multiplyScalar(WX));
  const znF = (() => { const v = CAM.clone().sub(wPos); v.sub(xaF.clone().multiplyScalar(v.dot(xaF))); return v.normalize(); })(), yaF = znF.clone().cross(xaF);
  const wl = (x, y, z) => wPos.clone().add(xaF.clone().multiplyScalar(x * SC)).add(yaF.clone().multiplyScalar(y * SC)).add(znF.clone().multiplyScalar(z * SC));
  const aU = E1.clone().sub(S), LU = aU.length(); aU.normalize();
  const oU = (() => { const v = upv.clone().add(V3(-0.35, 0, 0)); v.sub(aU.clone().multiplyScalar(v.dot(aU))); return v.normalize(); })();
  const TAPER = 0.6, onU = s => S.clone().add(aU.clone().multiplyScalar(LU * s)).add(oU.clone().multiplyScalar(12 * (1 - (1 - TAPER) * s) + 1.9));
  const onF = (x, tilt) => AXC.clone().add(V3(x, 0, 0)).add(znF.clone().multiplyScalar(Math.cos(tilt)).add(yaF.clone().multiplyScalar(Math.sin(tilt))).multiplyScalar(RF + 1.6));
  const bpts = [X.trunk.userData.curve.getPointAt(0.74), V3(20, 40, 28), V3(49, 58, 53), V3(72, 60, 66), onU(0.13), onU(0.3), onU(0.5), onU(0.7), onU(0.86),
    E1.clone().add(oU.clone().multiplyScalar(0.8).add(znF.clone().multiplyScalar(0.6)).normalize().multiplyScalar(RF + 1.8)).add(V3(-1, 0, 0)),
    onF(HX - 6, 0.5), wl(CRX + 7.5, CRY + 0.4, ZM + 1.0), wl(CRX + 3.3, CRY, ZM)];
  const branch = X.tube(bpts, 3.0, 0.8, X.bark, 140); branch.renderOrder = 4; X.droid.add(branch);
  const bLeaves = K.leaves(branch.userData.curve, [
    { at: 0.10, s: 0.6, ax: 0.3, ay: 1, az: 0.6, dy: 2, spin: 0.5 }, { at: 0.17, s: 0.55, ax: 0.9, ay: 0.4, az: 0.5, dx: 2, spin: 2 },
    { at: 0.30, s: 0.5, ax: -0.9, ay: 0.7, az: 0.2, dy: 1.5, spin: 4 }, { at: 0.44, s: 0.42, ax: 0.8, ay: 0.8, az: 0.1, dy: 1.5, spin: 1 },
    { at: 0.58, s: 0.34, ax: -0.9, ay: 0.6, az: 0.2, dy: 1.2, spin: 3 }, { at: 0.72, s: 0.28, ax: 0.8, ay: 0.7, az: 0.3, dy: 1, spin: 5 },
    { at: 0.86, s: 0.24, ax: 0.2, ay: 1, az: 0.3, dy: 1, spin: 2 }, { at: 0.93, s: 0.2, ax: 0.6, ay: -0.8, az: 0.5, dy: -0.6, spin: 0.7 }], X.droid);

  const TA = 3.0, TB = P_END, basis = new T.Matrix4();
  // the wait: a loop of its own time after the tail that ends as it began, played again for as long as the boot takes
  // (it looks up from its wrist at you and blinks, looks down again, and the apple on the watch beats twice)
  const LOOP = 3.4, bump = x => Math.sin(Math.PI * cl(x));
  K.variant = {
    name: 'watchOS draft v2', dur: DUR, sys: 'watchOS',
    frame(t1) {
      const t = Math.min(t1, DUR), w = t1 > DUR ? ((t1 - DUR) / LOOP) % 1 : 0, up = sm(cl(w / 0.13)) * (1 - sm(cl((w - 0.42) / 0.13))), beat = bump((w - 0.66) / 0.1) + bump((w - 0.78) / 0.1);
      const P = Pof(t); D.setLine(P, false, 0, 0); X.apple.visible = false;
      // the arm
      const a = sm(cl((t - TA) / 1.5)), E = E0.clone().lerp(E1, a), H = H0.clone().lerp(H1, a), rF = lerp(12, RF, a);
      E.x += 26 * Math.sin(a * Math.PI) * (1 - a); H.y -= 30 * Math.sin(a * Math.PI) * (1 - a);
      { const p = cylU.attributes.position, tp = 1 - (1 - TAPER) * a; for (let i = 0; i < p.count; i++) if (cylU0[3 * i + 1] > 0) p.setXYZ(i, cylU0[3 * i] * tp, cylU0[3 * i + 1], cylU0[3 * i + 2] * tp); p.needsUpdate = true; } seg(cU, S, E, 12); seg(cF, E, H, rF); sS.position.copy(S); sS.scale.setScalar(12); sE.position.copy(E); sE.scale.setScalar(rF); sH.position.copy(H); sH.scale.setScalar(rF);
      const xa = E.clone().sub(H), LF = xa.length(); xa.normalize(); const wp = H.clone().add(xa.clone().multiplyScalar(LF * WX / (2 * HX)));
      const zn = CAM.clone().sub(wp); zn.sub(xa.clone().multiplyScalar(zn.dot(xa))).normalize(); const ya = zn.clone().cross(xa);
      basis.makeBasis(xa, ya, zn); wg.quaternion.setFromRotationMatrix(basis); wg.position.copy(wp); wg.scale.setScalar(rF / RA);
      // the lid opens a little for the branch and stays so; the robot looks down at its wrist
      const lf = 12 * sm(cl((t - TB + 0.35) / 0.5)), g1 = sm(cl((t - TA - 0.5) / 0.5)) * (1 - sm(cl((t - TA - 2.0) / 0.4))), g2 = sm(cl((t - 7.5) / 0.6)), gz = Math.max(g1, g2) * (1 - up), L = 0.13 * gz;
      X.head.rotation.x += L; X.head.position.y += lf + 56 - 56 * Math.cos(L); X.head.position.z -= 56 * Math.sin(L); K.gaze(0, -0.3 * gz); { const blink = bump((w - 0.24) / 0.07); X.eyes.forEach(o => { o.scale.y *= 1 - 0.86 * blink; }); }
      // the branch, then the twig and the apple in the screen
      const bp = cl((t - TB) / 2.4), bpe = bp * bp * (3 - 2 * bp) * 0.6 + bp * 0.4; branch.grow(bpe); bLeaves(bpe);
      const sp = sm(cl((t - TB - 2.3) / 0.6)); sprout.grow(sp); iLeaves(sp);
      const set = sm(cl((t - TB - 2.75) / 0.4)), ripe = sm(cl((t - TB - 3.05) / 1.2)), s = set <= 0 ? 0.0001 : 0.165 * (0.25 * set + 0.75 * ripe) * (1 + 0.1 * Math.sin(cl((t - TB - 3.9) / 0.5) * Math.PI)) * (1 + 0.14 * beat);
      iApple.visible = set > 0; iApple.scale.set(s, s, s * 0.5); iApple.userData.ripe(ripe);
      iGlow.material.opacity = 0; iGlow.scale.setScalar(0.5 + 9 * ripe);
      const v = t < P_END ? Math.max(0, P - 1) : 7 + 0.9 * bp + 1.1 * ripe + 0.45 * (1 - Math.exp(-Math.max(0, t - TB - 4.25) / 0.6));
      drawScreen(v, sm(cl((t - TA - 0.9) / 0.6)), ripe);
      // pack mode: the world's origin (the ring's middle) stays on one pixel, so the picture is registered to the app's ring;
      // what the draft does by moving the ring up and the texts down is the returned `a` (the app moves the texts)
      const cy = lerp(CY0, CY1, a); K.cam(0, 62, 0, W / 2, window.PACK ? CY0 : cy, 1);
      return { v, cy, ty: lerp(TY0, TY1, a), a };
    },
    under(t, u) { K.ring(u.v, { cx: W / 2, cy: u.cy, R: 150 }); },
    ui(t, u) { K.texts('watchOS 27', K.stageLine(u.v, 'watchOS'), K.fakeSecs(u.v), { cx: W / 2, y: u.ty }); },
  };
  // what the picture pack is made of: parts (draft seconds from, to; the part's own playing time in ms) and a tail on its own time
  K.variant.spec = function () {
    const parts = [], TAIL0 = P_END + 4.4;
    for (let k = 0; k < 8; k++) parts.push([T0 + CUM[k], T0 + CUM[k + 1], Math.round(PD[k] * 1000)]);
    parts.push([P_END, TAIL0, 4400]);                // the branch runs along the arm, the twig, the apple ripens on the watch
    return { parts, tail: [TAIL0, DUR, Math.round((DUR - TAIL0) * 1000)], loop: [DUR, DUR + LOOP, Math.round(LOOP * 1000)], ring: [W / 2, CY0], hole: null };
  };
  K.variant.param = u => u.a;                        // 0..1: how far the texts have dropped to clear the arm
  K.start();
})();
