// visionOS, LANDSCAPE: "what grew behind the glass is all around it".
// The robot has a headset pushed up on its forehead from the first picture. The tree grows in the jar as in every other
// story; when the apple is ripe the robot pulls the headset down over its eyes with both hands, the glass goes dark, its eyes
// come up on the front, and it turns the crown: from the ring's middle an orchard spreads until the black screen is a place.
// The wait: a spark (the seed's own light) flies past, the robot follows it with its whole head and holds out a hand to it.
// The opening onto the guest starts from the headset's glass.
// The picture is drawn in two layers in one canvas: the orchard (its own scene, light and lens, through a shader that holds the
// growing edge and the dusk) and over it the robot's scene as it is in the other stories.
(function () {
  const K = Kit, X = K.X, T = K.T, V3 = K.V3, cl = K.cl, sm = K.sm, back = K.back, D = K.D, U = K.U, W = K.W, H = K.H;
  const lerp = (a, b, k) => a + (b - a) * k, bump = x => Math.sin(Math.PI * cl(x)), RAD = Math.PI / 180;
  // a phase that rises over [a, a + d] and one that rises and falls again
  const up = (t, a, d) => sm(cl((t - a) / d)), hump = (t, a, d, b, e) => up(t, a, d) * (1 - up(t, b, e));
  let rs = 4711; const rnd = () => { rs = (rs * 16807) % 2147483647; return rs / 2147483647; };

  // ---- time ----
  const PD = [0.30, 0.70, 0.55, 0.40, 0.75, 0.25, 0.75, 0.95].map(d => d * 0.87).concat([0.9]), T0 = 0.7, CUM = [0]; PD.forEach(d => CUM.push(CUM[CUM.length - 1] + d));
  const Pof = t => { const s = t - T0; if (s <= 0) return 0; for (let k = 0; k < 9; k++) if (s < CUM[k + 1]) return k + (s - CUM[k]) / PD[k]; return 9; };
  const TS = T0 + CUM[9], TAIL = 7.0, END = TS + TAIL, LOOP = 6.4;
  // seconds after the apple is ripe: the hands go up, the pull, the glass wakes, the crown turns and the orchard comes
  const T_ARMS = 0.15, T_PULL = 0.78, T_SHUT = 1.12, T_WAKE = 1.35, T_CROWN = 1.75, T_WORLD = 1.9;

  // ---- the frame: 1920 x 1080 of the composition with 240 more on each side, for the panels wider than 16:9 ----
  const PX = 620 + (W - 1920) / 2, TX = 1510 + (W - 1920) / 2, PY = H / 2, VS = 990;
  const cam = X.camera;
  // the robot's size stays while the lens goes from long to wide: the place behind it opens, the robot does not move
  function camera(fov, zoom, pitch, py) {
    const dist = 850 * Math.tan(12 * RAD) / Math.tan(fov / 2 * RAD) / zoom;
    cam.fov = fov; cam.aspect = 1; cam.near = 10; cam.far = 12000; cam.position.set(0, py + pitch * dist, dist); cam.lookAt(0, py, 0);
    cam.setViewOffset(VS, VS, VS / 2 - PX, VS / 2 - PY, W, H); cam.updateProjectionMatrix(); cam.updateMatrixWorld();
  }

  // =====================================================================================================================
  // The headset. Everything on it is a patch of a sphere round the head's own middle (in radians from the patch's middle), so
  // it slides over the dome by turning about the ears' line: PSI is the height of its middle over the horizon.
  // =====================================================================================================================
  const HC = V3(0, 60, 0), RB = 85.5, PSI_UP = 60 * RAD, PSI_DOWN = 22 * RAD, HW = 0.86, HH = 0.385;
  const sph = (a, e, r) => V3(Math.sin(a) * Math.cos(e) * r, Math.sin(e) * r, Math.cos(a) * Math.cos(e) * r);
  const NO = 120, outline = Array.from({ length: NO }, (_, i) => { const th = i / NO * 2 * Math.PI, c = Math.cos(th), s = Math.sin(th), n = 2.7;
    const x = HW * Math.sign(c) * Math.pow(Math.abs(c), 2 / n); let y = HH * Math.sign(s) * Math.pow(Math.abs(s), 2 / n);
    if (s < 0) y += 0.115 * Math.exp(-Math.pow(x / 0.17, 2)) + 0.03 * Math.pow(Math.abs(x) / HW, 2);      // the nose, and the cheeks' line
    return [x, y]; });
  const outN = outline.map((p, i) => { const a = outline[(i + NO - 1) % NO], b = outline[(i + 1) % NO], dx = b[0] - a[0], dy = b[1] - a[1], L = Math.hypot(dx, dy); return [dy / L, -dx / L]; });
  // rows: [inset from the outline, share of the way from the middle, height over the head]
  function patch(rows, mat) {
    const pos = [], luv = [], idx = [];
    rows.forEach(r => { for (let i = 0; i < NO; i++) { const a = (outline[i][0] - r[0] * outN[i][0]) * r[1], e = (outline[i][1] - r[0] * outN[i][1]) * r[1], p = sph(a, e, RB + r[2]); pos.push(p.x, p.y, p.z); luv.push(a, e); } });
    for (let k = 0; k + 1 < rows.length; k++) for (let i = 0; i < NO; i++) { const a = k * NO + i, b = k * NO + (i + 1) % NO; idx.push(a, a + NO, b, b, a + NO, b + NO); }
    const g = new T.BufferGeometry(); g.setAttribute('position', new T.Float32BufferAttribute(pos, 3)); g.setAttribute('luv', new T.Float32BufferAttribute(luv, 2)); g.setIndex(idx); g.computeVertexNormals();
    return new T.Mesh(g, mat);
  }
  const RIM = 0.034, gear = new T.Group(); gear.position.copy(HC); X.head.add(gear);
  const alu = new T.MeshPhysicalMaterial({ color: 0xdfe2e8, metalness: 0.85, roughness: 0.3, envMapIntensity: 1.45, side: T.DoubleSide });
  const glassN = q => 12.4 - 3.2 * Math.pow(q, 5), glassRows = []; for (let i = 0; i <= 22; i++) { const q = i / 22; glassRows.push([RIM, Math.max(0.0001, q), glassN(q)]); }
  const glassM = new T.MeshPhysicalMaterial({ color: 0x05060b, roughness: 0.09, metalness: 0, clearcoat: 1, clearcoatRoughness: 0.03, envMapIntensity: 0.22, side: T.DoubleSide });
  glassM.onBeforeCompile = sh => { sh.fragmentShader = sh.fragmentShader.replace('#include <lights_fragment_end>', '#include <lights_fragment_end>\n reflectedLight.directSpecular *= 0.0; clearcoatSpecularDirect *= 0.0;'); };
  const visor = patch(glassRows, glassM); gear.add(visor);
  const rimRows = [[RIM, 1, 9.0], [RIM - 0.002, 1, 10.0]]; for (let i = 0; i <= 10; i++) { const a = i / 10 * Math.PI; rimRows.push([RIM * 0.5 + RIM * 0.5 * Math.cos(a) - 0.001, 1, 7.6 + 2.8 * Math.sin(a) - (i > 5 ? (i - 5) * 0.9 : 0)]); } rimRows.push([0.012, 1, 2.6], [0.05, 1, 2.4]);
  gear.add(patch(rimRows, alu));
  gear.add(patch([[0.03, 1, 5], [0.035, 1, -1.5], [0.12, 1, -2]], new T.MeshStandardMaterial({ color: 0x3b4150, roughness: 1, side: T.DoubleSide })));
  // the picture on the front: a slow haze in the ring's colours and the robot's own two eyes
  const eyeU = { on: { value: 0 }, open: { value: 0 }, gx: { value: 0 }, gy: { value: 0 }, wide: { value: 0 }, ph: { value: 0 }, lit: { value: 0 } };
  const front = new T.Mesh(visor.geometry, new T.ShaderMaterial({ transparent: true, depthWrite: false, blending: T.AdditiveBlending, side: T.DoubleSide, uniforms: eyeU, polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -2,
    vertexShader: 'attribute vec2 luv; varying vec2 v; void main(){ v = luv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }',
    fragmentShader: `varying vec2 v; uniform float on, open, gx, gy, wide, ph, lit;
      void main(){ vec3 A = vec3(.20,.19,1.), B = vec3(.035,.54,1.);
        float edge = 1. - smoothstep(.55, 1., length(vec2(v.x / .86, v.y / .40)));
        float flow = .5 + .5 * sin(v.x * 4.2 + ph + 1.6 * sin(v.y * 5. - ph)); vec3 haze = mix(A, B, clamp(v.x * .7 + .5 + .25 * sin(ph + v.y * 6.), 0., 1.)) * (.15 + .20 * flow) * edge;
        float core = 0., halo = 0.; for (int i = 0; i < 2; i++) { float s = i == 0 ? -1. : 1.; vec2 q = vec2(v.x - s * .40 - gx, v.y - .015 - gy) / (.112 * (1. + wide)); q.y /= max(.12, open); float d = length(q); core = max(core, 1. - smoothstep(.86, 1.08, d)); halo += exp(-d * d * .55); }
        vec3 c = haze + mix(A, B, .5) * halo * .42 * open + vec3(.86,.93,1.) * core * .95;
        float top = v.y - (.245 - .16 * v.x * v.x - .10 * exp(-pow(v.x / .30, 2.)));
        float sheen = smoothstep(-.03, .03, top) * (1. - smoothstep(.02, .125, top)) * (1. - smoothstep(.45, .80, abs(v.x))) * .16 + .035 * smoothstep(.0, .36, v.y);
        gl_FragColor = vec4(c * on + vec3(.80,.88,1.) * (sheen + lit * (.05 + .16 * smoothstep(-.30, .10, v.y - .5 * v.x) * (1. - smoothstep(.10, .24, v.y - .5 * v.x)))), 1.); }` })); front.renderOrder = 2; gear.add(front);
  // the crown (on the wearer's right, as it is on the real one: our left) and the button across from it
  const topAt = a => { let best = 0; outline.forEach((p, i) => { if (p[1] > 0 && Math.abs(p[0] - a) < Math.abs(outline[best][0] - a) || outline[best][1] <= 0) best = i; }); return outline[best]; };
  const crown = new T.Group(); { const o = topAt(-0.50), p = sph(o[0], o[1] + 0.012, RB + 7.2); crown.position.copy(p); crown.quaternion.setFromUnitVectors(V3(0, 1, 0), sph(o[0], o[1] + 0.05, RB).sub(sph(o[0], o[1], RB)).normalize());
    const gs = new T.Shape(); for (let i = 0; i < 44; i++) { const a = i / 44 * 6.2832, r = i % 2 ? 5.3 : 4.8; if (i) gs.lineTo(r * Math.cos(a), r * Math.sin(a)); else gs.moveTo(r, 0); } gs.closePath();
    const g = new T.ExtrudeGeometry(gs, { depth: 4.4, bevelEnabled: true, bevelThickness: 0.5, bevelSize: 0.4, bevelSegments: 2 }); g.rotateX(-Math.PI / 2); const spin = new T.Group(); spin.add(new T.Mesh(g, alu)); crown.add(spin); crown.userData.spin = spin; gear.add(crown); }
  { const o = topAt(0.50), p = sph(o[0], o[1] + 0.008, RB + 7.2), b = new T.Mesh(new T.CapsuleGeometry(2.1, 9, 6, 16), alu); b.position.copy(p); b.quaternion.setFromUnitVectors(V3(0, 1, 0), sph(o[0] + 0.05, o[1], RB).sub(sph(o[0], o[1], RB)).normalize()); gear.add(b); }
  // the band: from one side of the front round the back of the head to the other; its ends move with the front, its back stays
  const BN = 72, BC = 12, bandG = new T.BufferGeometry(); { const idx = []; for (let i = 0; i < BN; i++) for (let j = 0; j < BC; j++) { const a = i * (BC + 1) + j; idx.push(a, a + BC + 1, a + 1, a + 1, a + BC + 1, a + BC + 2); }
    const uv = []; for (let i = 0; i <= BN; i++) for (let j = 0; j <= BC; j++) uv.push(i / BN, j / BC);
    bandG.setAttribute('position', new T.Float32BufferAttribute(new Float32Array((BN + 1) * (BC + 1) * 3), 3)); bandG.setAttribute('uv', new T.Float32BufferAttribute(uv, 2)); bandG.setIndex(idx); }
  const bandTex = K.canvasTex(2048, 64, (c, w, h) => { c.fillStyle = '#6d86ff'; c.fillRect(0, 0, w, h); for (let x = 0; x < w; x += 8) { c.fillStyle = 'rgba(10,14,60,.30)'; c.fillRect(x, 0, 3, h); c.fillStyle = 'rgba(255,255,255,.14)'; c.fillRect(x + 4, 0, 2, h); } const e = w * 0.115; c.fillStyle = '#e4e6ec'; c.fillRect(0, 0, e, h); c.fillRect(w - e, 0, e, h); c.fillStyle = 'rgba(20,24,40,.5)'; c.fillRect(e, 0, 5, h); c.fillRect(w - e - 5, 0, 5, h); });
  const band = new T.Mesh(bandG, new T.MeshPhysicalMaterial({ map: bandTex, roughness: 0.75, envMapIntensity: 0.7, side: T.DoubleSide })); X.head.add(band);
  const elev = (v, psi) => V3(v.x, v.y * Math.cos(psi) + v.z * Math.sin(psi), v.z * Math.cos(psi) - v.y * Math.sin(psi));
  function setGear(psi) {
    gear.rotation.x = -psi;
    const a0 = 0.80, d0 = elev(sph(a0, 0, 1), psi), d1 = V3(1, 0.10 + 0.62 * (d0.y - 0.10), -0.12).normalize(), d2 = V3(0.72, 0.21, -0.70).normalize(), d3 = V3(0, 0.23, -1).normalize(), M = v => V3(-v.x, v.y, v.z);
    const path = new T.CatmullRomCurve3([M(d0), M(d1), M(d2), d3, d2, d1, d0].map(v => v.clone().multiplyScalar(RB))), pos = bandG.attributes.position;
    for (let i = 0; i <= BN; i++) { const s = i / BN, c = path.getPointAt(s).normalize(), tg = path.getTangentAt(s), wd = c.clone().cross(tg).normalize(), k = Math.min(s, 1 - s) * 2, w = lerp(8.2, 10.5, sm(cl((k - 0.2) / 0.6))) - 1.6 * bump((k - 0.05) / 0.3), th = lerp(5.4, 3.2, cl(k * 5));
      for (let j = 0; j <= BC; j++) { const f = j / BC * 2 - 1, r = RB + 0.4 + th * Math.pow(1 - Math.pow(Math.abs(f), 6), 0.5), p = c.clone().multiplyScalar(r).add(wd.clone().multiplyScalar(w * f)); pos.setXYZ(i * (BC + 1) + j, p.x + HC.x, p.y + HC.y, p.z + HC.z); } }
    pos.needsUpdate = true; bandG.computeVertexNormals(); bandG.computeBoundingSphere();
  }

  // ---- arms with an elbow, in the robot's own material (at rest they are the robot's arms) ----
  const solid = X.arms[1].children[0].material, cylG = new T.CylinderGeometry(1, 1, 1, 40, 1, true), sphG = new T.SphereGeometry(1, 40, 24), Y = V3(0, 1, 0);
  X.arms.forEach(a => { a.visible = false; });
  const rigs = [-1, 1].map(s => { const g = new T.Group(); X.droid.add(g); const mk = q => { const m = new T.Mesh(q, solid); g.add(m); return m; }; return { s, u: mk(cylG), f: mk(cylG), S: mk(sphG), E: mk(sphG), H: mk(sphG) }; });
  function setArm(r, hand) {
    const S = V3(r.s * 104, 32, 0), d = hand.clone().sub(S), L = d.length(), l = 30 + 0.56 * Math.max(0, L - 60), h = Math.sqrt(Math.max(0, l * l - L * L / 4)); d.normalize();
    const pole = V3(r.s, -0.25, 0.25); pole.sub(d.clone().multiplyScalar(pole.dot(d))).normalize(); const E = S.clone().add(hand).multiplyScalar(0.5).add(pole.multiplyScalar(h));
    const seg = (m, a, b) => { const q = b.clone().sub(a), n = q.length(); m.position.copy(a).add(b).multiplyScalar(0.5); m.quaternion.setFromUnitVectors(Y, q.normalize()); m.scale.set(12, n, 12); };
    seg(r.u, S, E); seg(r.f, E, hand); [[r.S, S], [r.E, E], [r.H, hand]].forEach(q => { q[0].position.copy(q[1]); q[0].scale.setScalar(12); });
  }
  const REST = s => V3(s * 104, -28, 0);
  // a point of the headset (radians from its middle, height over the head) in the robot's space
  const onGear = (a, e, h, psi) => elev(sph(a, e, RB + h), psi).add(HC).applyMatrix4(X.head.matrix);

  // =====================================================================================================================
  // The orchard
  // =====================================================================================================================
  const E = new T.Scene(), GY = -76, HAZE = new T.Color(0.078, 0.150, 0.47);
  E.fog = new T.FogExp2(HAZE.clone(), 0.00070);
  const hemi = new T.HemisphereLight(0x5a6cff, 0x0b2a18, 1.15); E.add(hemi);
  const moon = new T.DirectionalLight(0x9cc4ff, 3.4); moon.position.set(-260, 420, -700); E.add(moon);
  const fill = new T.DirectionalLight(0xc9d2ff, 0.75); fill.position.set(200, 260, 700); E.add(fill);
  const own = new T.PointLight(0x4dffa0, 0, 520, 1.3); own.position.set(0, 10, 90); E.add(own);

  const merge = list => { const P = [], N = [], I = []; list.forEach(g => { const b = P.length / 3, p = g.attributes.position.array, n = g.attributes.normal.array; for (let i = 0; i < p.length; i++) { P.push(p[i]); N.push(n[i]); } g.index.array.forEach(i => I.push(i + b)); }); const g = new T.BufferGeometry(); g.setAttribute('position', new T.Float32BufferAttribute(P, 3)); g.setAttribute('normal', new T.Float32BufferAttribute(N, 3)); g.setIndex(I); return g; };
  const leafG = (function () { const g = new T.BufferGeometry(); g.setAttribute('position', new T.Float32BufferAttribute([0, 0, 0, -4.6, 7, 0.8, -3.6, 14, 0.2, 0, 21, -3.4, 3.6, 14, 0.2, 4.6, 7, 0.8, 0, 9, -1.2], 3)); g.setIndex([0, 6, 1, 1, 6, 2, 2, 6, 3, 3, 6, 4, 4, 6, 5, 5, 6, 0]); g.computeVertexNormals(); return g; })();
  const barkM = new T.MeshStandardMaterial({ color: 0x6b4526, roughness: 0.95 }), leafM = new T.MeshStandardMaterial({ color: 0xffffff, roughness: 0.82, side: T.DoubleSide }), appleM = new T.MeshPhysicalMaterial({ color: 0xff4a3c, vertexColors: true, roughness: 0.4, clearcoat: 0.4, emissive: 0x7a0c0a, emissiveIntensity: 0.55 });
  const LEAVES = 2300, APPLES = 13, tmpM = new T.Matrix4(), tmpQ = new T.Quaternion(), tmpC = new T.Color();
  function species() {
    const lean = (rnd() - 0.5) * 26, top = 128 + rnd() * 16, pt = (a, b, c) => V3(a, b, c), trunk = [pt(0, -6, 0), pt(lean * 0.2, 34, 3), pt(lean, 78, -4), pt(lean * 0.6, top, 0)], parts = [X.tube(trunk, 13, 7.5, barkM, 14)];
    const tips = [], n = 6; for (let i = 0; i < n; i++) { const a = i / n * 6.283 + rnd() * 0.6, r = 74 + rnd() * 26, y = 188 + rnd() * 46, tip = pt(Math.cos(a) * r, y, Math.sin(a) * r), from = pt(lean * 0.7, 96 + rnd() * 30, 0); tips.push(tip); parts.push(X.tube([from, from.clone().lerp(tip, 0.45).add(pt(0, -8, 0)), tip], 6.2, 2, barkM, 8)); }
    tips.push(pt(lean * 0.5, 262, 0)); parts.push(X.tube([pt(lean * 0.6, top - 4, 0), pt(lean * 0.4, 190, 4), tips[n]], 7, 2, barkM, 8)); parts.forEach(m => m.grow(1));
    const blobs = tips.map((p, i) => ({ c: p, r: i === n ? 62 : 50 + rnd() * 12 })); blobs.push({ c: pt(0, 206, 0), r: 66 });
    const lv = [], cols = [], C = pt(0, 205, 0);
    for (let i = 0; i < LEAVES; i++) { const b = blobs[i % blobs.length], d = pt(rnd() - 0.5, (rnd() - 0.46) * 0.9, rnd() - 0.5).normalize(), p = b.c.clone().add(d.clone().multiplyScalar(b.r * (0.62 + 0.4 * Math.sqrt(rnd())))), o = p.clone().sub(C).normalize();
      const q = new T.Quaternion().setFromUnitVectors(Y, o.clone().multiplyScalar(0.7).add(pt(rnd() - 0.5, -0.25 + rnd() * 0.7, rnd() - 0.5)).normalize()).multiply(tmpQ.setFromAxisAngle(Y, rnd() * 6.283)), s = 0.52 + rnd() * 0.36; lv.push(new T.Matrix4().compose(p.sub(pt(0, 150, 0)), q, pt(s, s, s)));
      const hi = cl((o.y + 0.7) / 1.5); tmpC.setHSL(0.27 + rnd() * 0.09 - 0.03 * hi, 0.62 + rnd() * 0.2, 0.05 + 0.135 * hi + rnd() * 0.055); cols.push(tmpC.clone()); }
    const ap = []; for (let i = 0; i < APPLES; i++) { const b = blobs[i % 6], a = Math.atan2(b.c.z, b.c.x) + (rnd() - 0.5) * 1.6; ap.push(pt(b.c.x + Math.cos(a) * b.r * 0.86, b.c.y - b.r * (0.25 + rnd() * 0.5), b.c.z + Math.sin(a) * b.r * 0.86)); }
    const proto = new T.InstancedMesh(leafG, leafM, LEAVES); lv.forEach((m, i) => { proto.setMatrixAt(i, m); proto.setColorAt(i, cols[i]); });
    return { wood: merge(parts.map(m => m.geometry)), proto, ap };
  }
  const KINDS = [species(), species(), species()], trees = [];
  function plant(x, z, k, s, rot) {
    const g = new T.Group(), sp = KINDS[k % 3], wood = new T.Mesh(sp.wood, barkM), crownP = new T.Group(), lv = new T.InstancedMesh(leafG, leafM, LEAVES), ap = new T.InstancedMesh(X.appleG, appleM, APPLES);
    lv.instanceMatrix = sp.proto.instanceMatrix; lv.instanceColor = sp.proto.instanceColor; lv.frustumCulled = false; ap.frustumCulled = false; crownP.position.y = 150; crownP.add(lv); g.add(wood, crownP, ap); g.position.set(x, GY, z); g.rotation.y = rot; E.add(g);
    trees.push({ g, crownP, wood, ap, sp, s, d: Math.hypot(x, z * 0.8), j: rnd(), ph: rnd() * 6.283 });
  }
  // two rows that run to the vanishing point behind the robot, and more rows beside them
  { let k = 0; for (let j = 0; j < 17; j++) for (let i = 0; i < 6; i++) for (const s of [-1, 1]) { const z = 60 - j * 235 - (i % 2) * 90, x = s * (292 + i * 262); if (j > 11 && i > 3) continue; if (s > 0 && i === 0 && j === 0) { k++; continue; } plant(x + (rnd() - 0.5) * 34, z + (rnd() - 0.5) * 50, k++, 0.92 + rnd() * 0.24, rnd() * 6.283); } }
  // the ground
  const ground = new T.Mesh(new T.PlaneGeometry(16000, 9000), new T.MeshStandardMaterial({ roughness: 1, map: (function () { const t = K.canvasTex(512, 512, (c, w, h) => { c.fillStyle = '#12301d'; c.fillRect(0, 0, w, h); for (let i = 0; i < 9000; i++) { const g = 26 + rnd() * 50; c.fillStyle = 'rgba(' + (g * 0.45 | 0) + ',' + (g | 0) + ',' + (g * 0.55 | 0) + ',.5)'; c.fillRect(rnd() * w, rnd() * h, 1 + rnd() * 2, 2 + rnd() * 5); } }); t.wrapS = t.wrapT = T.RepeatWrapping; t.repeat.set(70, 40); return t; })() })); ground.rotation.x = -Math.PI / 2; ground.position.set(0, GY - 1, -3600); E.add(ground);
  // grass: blades that stand up as the edge passes them; a mown lane in the middle
  const grassU = { R: { value: 0 }, ph: { value: 0 }, haze: { value: HAZE }, fd: { value: 0.00070 }, glow: { value: 0 } };
  const bladeG = new T.BufferGeometry(); bladeG.setAttribute('position', new T.Float32BufferAttribute([-1.3, 0, 0, 1.3, 0, 0, -0.8, 9, 0.8, 0.8, 9, 0.8, 0, 19, 3.6], 3)); bladeG.setIndex([0, 1, 2, 2, 1, 3, 2, 3, 4]);
  const grassM = new T.ShaderMaterial({ side: T.DoubleSide, uniforms: grassU,
    vertexShader: `attribute vec4 at; attribute float hu; varying float h, fg, gl, sh; uniform float R, ph;
      void main(){ float d = length(at.xz * vec2(1., .8)), g = smoothstep(0., 170., R - d); float c = cos(at.w), s = sin(at.w); vec3 p = position; p.y *= abs(at.y) * g; p.x *= .7 + .5 * g; h = position.y / 19.;
        vec3 q = vec3(c * p.x + s * p.z, p.y, c * p.z - s * p.x); q.x += h * h * 2.2 * sin(ph + at.x * .012 + at.z * .009); q += vec3(at.x, ${GY.toFixed(1)}, at.z); vec4 m = viewMatrix * vec4(q, 1.); fg = -m.z; gl = exp(-dot(at.xz, at.xz) / 26000.); sh = hu; gl_Position = projectionMatrix * m; if (g <= 0.) gl_Position = vec4(2., 2., 2., 1.); }`,
    fragmentShader: `varying float h, fg, gl, sh; uniform vec3 haze; uniform float fd, glow;
      void main(){ vec3 c = mix(vec3(.004,.016,.010), mix(vec3(.022,.095,.045), vec3(.05,.13,.10), sh), h) * (1. + .9 * h * h); c += vec3(.02,.30,.12) * gl * glow * (.25 + h); float f = 1. - exp(-fd * fd * fg * fg); gl_FragColor = vec4(mix(c, haze, f), 1.);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
      }` });
  function meadow(n, place) { const g = new T.InstancedBufferGeometry(); g.index = bladeG.index; g.attributes.position = bladeG.attributes.position; const at = new Float32Array(n * 4), hu = new Float32Array(n); for (let i = 0; i < n; i++) { const p = place(i); at.set(p, i * 4); hu[i] = rnd(); } g.setAttribute('at', new T.InstancedBufferAttribute(at, 4)); g.setAttribute('hu', new T.InstancedBufferAttribute(hu, 1)); g.instanceCount = n; const m = new T.Mesh(g, grassM); m.frustumCulled = false; return m; }
  const tall = (x, z) => { const lane = sm(cl((Math.abs(x) - 110) / 80)); return (0.30 + 0.95 * lane) * (0.65 + rnd() * 0.7); };
  E.add(meadow(52000, () => { const q = Math.pow(rnd(), 1.7), z = 250 - q * 1500, w = 420 + (250 - z) * 0.85, x = (rnd() * 2 - 1) * w + (rnd() < 0.5 ? 0 : 160); return [x, tall(x, z), z, rnd() * 6.283]; }));
  // the few blades that stand in front of the jar are drawn with the robot
  const nearU = Object.assign({}, grassU, { R: { value: 0 } }), near = meadow(150, () => { const a = (rnd() * 1.5 - 0.75) * 1.25, r = 60 + rnd() * 26; return [Math.sin(a) * r * 1.12, 0.42 + rnd() * 0.5, Math.cos(a) * r, rnd() * 6.283]; }); near.material = grassM.clone(); near.material.uniforms = nearU; near.renderOrder = 14; X.scene.add(near);
  // sparks: the seed's own light, over the grass
  const sparkTex = K.canvasTex(128, 128, c => { const r = c.createRadialGradient(64, 64, 0, 64, 64, 64); r.addColorStop(0, 'rgba(255,250,228,1)'); r.addColorStop(0.09, 'rgba(255,236,180,1)'); r.addColorStop(0.2, 'rgba(255,196,104,.42)'); r.addColorStop(0.5, 'rgba(255,160,70,.10)'); r.addColorStop(1, 'rgba(255,140,50,0)'); c.fillStyle = r; c.fillRect(0, 0, 128, 128); });
  const mkSpark = sc => { const s = new T.Sprite(new T.SpriteMaterial({ map: sparkTex, transparent: true, depthWrite: false, blending: T.AdditiveBlending, fog: false })); sc.add(s); return s; };
  const sparks = Array.from({ length: 34 }, (_, i) => { const s = mkSpark(E), z = 60 - Math.pow(rnd(), 1.3) * 900, x = (rnd() < 0.5 ? -1 : 1) * (120 + rnd() * (260 + -z * 0.5)); s.userData = { x: x > 150 && x < 700 ? -x * 0.9 : x, z, y: GY + 26 + rnd() * 170, ph: rnd() * 6.283, f: 1 + Math.floor(rnd() * 2), r: 8 + rnd() * 16, k: 20 + rnd() * 20, at: Math.hypot(x, z) }; return s; });
  const heroTex = K.canvasTex(256, 256, c => { const r = c.createRadialGradient(128, 128, 0, 128, 128, 128); r.addColorStop(0, 'rgba(255,248,220,1)'); r.addColorStop(0.07, 'rgba(255,232,160,1)'); r.addColorStop(0.13, 'rgba(255,190,84,.62)'); r.addColorStop(0.32, 'rgba(255,146,48,.20)'); r.addColorStop(0.65, 'rgba(255,120,30,.05)'); r.addColorStop(1, 'rgba(255,110,20,0)'); c.fillStyle = r; c.fillRect(0, 0, 256, 256); });
  const TRAIL = 14, hero = Array.from({ length: TRAIL }, (_, i) => { const h = mkSpark(X.scene); h.material.map = heroTex; h.material.toneMapped = false; h.renderOrder = 30 - i; h.userData.i = i; return h; }), heroL = new T.PointLight(0xffa850, 0, 420, 1.4); X.scene.add(heroL);
  // where the spark is at the share w of the wait: in from the left behind the shoulder, over the hand, up and away
  const S0 = V3(-440, 150, -40), S1 = V3(-120, 214, 150), S2 = V3(128, 76, 132), S3 = V3(190, 330, 40);
  function sparkAt(w) { const s = up(w, 0.10, 0.34), g = up(w, 0.66, 0.22), p = S0.clone().multiplyScalar((1 - s) * (1 - s)).add(S1.clone().multiplyScalar(2 * s * (1 - s))).add(S2.clone().multiplyScalar(s * s)).lerp(S3, g * g); p.x += 7 * Math.sin(w * 34) * (1 - g); p.y += 6 * Math.sin(w * 47) * (1 - g); return p; }

  // the lens: the orchard's picture, its growing edge, the dusk sky behind it, darker where the texts stand
  const RT = new T.WebGLRenderTarget(W, H, { type: T.HalfFloatType, samples: 4 }), postU = { map: { value: RT.texture }, size: { value: new T.Vector2(W, H) }, mid: { value: new T.Vector2(PX, PY) }, R: { value: 0 }, hor: { value: 400 }, haze: { value: HAZE }, amt: { value: 0 }, tw: { value: 0 } };
  const postS = new T.Scene(), postC = new T.OrthographicCamera(-1, 1, 1, -1, 0, 1);
  postS.add(new T.Mesh(new T.PlaneGeometry(2, 2), new T.ShaderMaterial({ transparent: true, depthTest: false, depthWrite: false, premultipliedAlpha: true, blending: T.CustomBlending, blendSrc: T.OneFactor, blendDst: T.OneMinusSrcAlphaFactor, uniforms: postU,
    vertexShader: 'varying vec2 u; void main(){ u = uv; gl_Position = vec4(position.xy, 0., 1.); }',
    fragmentShader: `varying vec2 u; uniform sampler2D map; uniform vec2 size, mid; uniform float R, hor, amt, tw; uniform vec3 haze;
      float h1(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
      float ns(vec2 p){ vec2 i = floor(p), f = fract(p); f = f * f * (3. - 2. * f); return mix(mix(h1(i), h1(i + vec2(1,0)), f.x), mix(h1(i + vec2(0,1)), h1(i + vec2(1,1)), f.x), f.y); }
      void main(){ vec2 p = vec2(u.x, 1. - u.y) * size; vec4 s = texture2D(map, u);
        float hy = (hor - p.y) / size.y, dx = (p.x - mid.x) / 760.;
        vec3 sky = mix(haze, vec3(.016, .020, .095), smoothstep(.0, .24, hy)); sky = mix(sky, vec3(.002, .002, .012), smoothstep(.14, .44, hy));
        vec2 g = floor(p / 7.); float st = h1(g); vec2 o = (vec2(h1(g + 3.), h1(g + 9.)) - .5) * 4.; float d = length(p - (g + .5) * 7. - o); sky += vec3(.75, .85, 1.) * step(.9875, st) * exp(-d * d * 1.1) * smoothstep(.06, .24, hy) * (.25 + .75 * h1(g + 5.));
        vec3 c = mix(sky, s.rgb / max(s.a, .001), s.a);
        c *= .13 + 1.0 * exp(-dx * dx * (dx > 0. ? 1.25 : .42));
        float e = distance(p, mid) + 70. * (ns(p / 210.) - .5) * smoothstep(420., 900., R), w = 26. + .10 * R, m = 1. - smoothstep(R - w, R + w, e); c += vec3(.05, .12, .42) * exp(-pow((e - R + w) / (1.4 * w), 2.)) * (1. - amt); c *= mix(.42, 1., amt);
        float v = smoothstep(-10., 210., p.y) * (1. - smoothstep(size.y - 120., size.y, p.y)) * smoothstep(0., 70., p.x) * (1. - smoothstep(size.x - 70., size.x, p.x));
        gl_FragColor = vec4(c, 1.);
        #include <tonemapping_fragment>
        #include <colorspace_fragment>
        float al = m * v; gl_FragColor = vec4(gl_FragColor.rgb * al, al); }` })));
  const world = { on: false }, gl = X.renderer;
  D.render = function () {
    gl.autoClear = true;
    if (world.on) { gl.setRenderTarget(RT); gl.setClearColor(0x000000, 0); gl.clear(); gl.render(E, cam); gl.setRenderTarget(null); gl.clear(); gl.autoClear = false; gl.render(postS, postC); gl.clearDepth(); gl.render(X.scene, cam); gl.autoClear = true; }
    else gl.render(X.scene, cam);
  };
  const lights = X.scene.children.filter(o => o.isDirectionalLight), L0 = lights.map(l => l.intensity), shadow = X.scene.children.find(o => o.isMesh && o.geometry.type === 'PlaneGeometry');

  // the orchard at s seconds after its start; ph = the slow movement's own phase (a whole turn over a loop)
  function setWorld(s, ph) {
    world.on = s > 0; if (!world.on) near.visible = false; if (!world.on) { sparks.forEach(o => { o.visible = false; }); own.intensity = 0; return; }
    const reach = d => 1.30 * Math.pow(cl(d / 3600), 0.6);                  // when the edge is at a distance
    let r = 0; for (let d = 0; d <= 4200; d += 30) if (reach(d) <= s) r = d; else { r += 30 * cl((s - reach(d - 30)) / Math.max(1e-4, reach(d) - reach(d - 30))); break; }
    grassU.R.value = r + 60 * cl(s * 4); nearU.R.value = 300 * up(s, 1.85, 0.6) - 1; near.visible = s > 1.8; grassU.ph.value = Math.sin(ph) * 1.4; grassU.glow.value = up(s, 0.2, 0.8); own.intensity = 5200 * up(s, 0.2, 0.8);
    trees.forEach(t => { const q = s - reach(t.d) + 0.05 - 0.20 * t.j, g = cl(q / 0.7), l = cl((q - 0.06) / 0.75), b = g <= 0 ? 0.0001 : back(g), c = l <= 0 ? 0.0001 : back(l); t.g.visible = g > 0; if (!t.g.visible) return;
      t.g.scale.set(t.s * (0.55 + 0.45 * b), t.s * b, t.s * (0.55 + 0.45 * b)); t.crownP.scale.setScalar(c); t.g.rotation.z = 0.010 * Math.sin(ph + t.ph);
      const k = cl((q - 0.8) / 0.6); for (let i = 0; i < APPLES; i++) { const f = cl((k - i / APPLES * 0.6) / 0.4), z = f <= 0 ? 0.0001 : 0.40 * back(f); tmpM.makeScale(z, z, z); tmpM.setPosition(t.sp.ap[i]); t.ap.setMatrixAt(i, tmpM); } t.ap.instanceMatrix.needsUpdate = true; });
    sparks.forEach(o => { const d = o.userData, q = up(s, reach(d.at) + 0.9 + 0.12 * d.ph, 0.9); o.visible = q > 0.01; o.position.set(d.x + d.r * Math.sin(d.f * ph + d.ph), d.y + 0.6 * d.r * Math.sin(2 * d.f * ph + d.ph * 1.7) - 30 * (1 - q), d.z); o.scale.setScalar(d.k * (0.8 + 0.2 * Math.sin(d.f * ph + d.ph * 3))); o.material.opacity = q * (0.62 + 0.38 * Math.sin(d.f * ph + d.ph * 2.3)); });
  }

  K.variant = {
    name: 'visionOS draft (landscape)', dur: END, sys: 'visionOS',
    frame(t0) {
      const t = Math.min(t0, END), w = t0 > END ? ((t0 - END) / LOOP) % 1 : 0, q = t - TS, P = Pof(t);
      D.setLine(P, false, 0, 0);
      // --- the headset comes down ---
      const lift = up(q, T_ARMS, 0.5), pull = cl((q - T_PULL) / (T_SHUT - T_PULL)), pe = pull * pull * (3 - 2 * pull), shut = q > T_SHUT ? Math.exp(-(q - T_SHUT) * 9) * Math.cos((q - T_SHUT) * 24) : 0;
      const psi = lerp(PSI_UP, PSI_DOWN, pe) - 0.035 * (q > T_SHUT ? Math.exp(-(q - T_SHUT) * 9) * Math.sin((q - T_SHUT) * 24) : 0) - 0.05 * bump((q - T_PULL + 0.16) / 0.2) * -1;
      setGear(psi);
      const nod = 0.10 * hump(q, T_PULL, 0.3, T_SHUT + 0.05, 0.45), glance = hump(q, 0, 0.3, T_PULL + 0.1, 0.3);
      // --- it looks round the place it is in ---
      const lookL = hump(q, 3.55, 0.6, 4.55, 0.75), lookR = hump(q, 4.6, 0.75, 5.85, 0.7), awe = hump(q, 2.6, 0.45, 5.9, 0.7);
      // --- the wait: the spark flies past from the left, stops over the hand, goes on; the head goes with it ---
      const fx = w <= 0 ? 0 : 1, sp = sparkAt(w), go = up(w, 0.66, 0.22);
      const seen = fx * hump(w, 0.06, 0.10, 0.82, 0.08), track = fx * hump(w, 0.07, 0.10, 0.80, 0.16);
      const head = V3(0, 88, 0), to = sp.clone().sub(head), yaw = 0.62 * lookL * -1 * 0.8 + 0.62 * lookR * 0.72 + track * Math.atan2(to.x, to.z + 160) * 0.62, rise = track * Math.atan2(to.y, Math.hypot(to.x, to.z + 160)) * 0.45 + 0.10 * awe;
      X.head.rotation.order = 'YXZ'; X.head.rotation.y = yaw; { const L = nod - rise * 0.55, h = X.head; h.rotation.x += L; h.position.y += 56 - 56 * Math.cos(L) - 2.5 * bump((q - T_PULL) / 0.5); h.position.z -= 56 * Math.sin(L); } X.head.updateMatrix();
      { const s = 1 - 0.045 * bump((q - T_PULL) / 0.42) + 0.03 * bump((q - T_SHUT - 0.02) / 0.3) + 0.012 * awe; X.droid.scale.y *= s; X.droid.scale.x *= 1 + (1 - s) * 0.5; X.droid.scale.z *= 1 + (1 - s) * 0.5; X.droid.position.y += 74 * (s - 1); }
      // --- the eyes: its own until the glass is over them, then the ones on the glass ---
      K.gaze(0, 0.13 * glance); X.eyes.forEach(o => { o.visible = pull < 0.98; });
      const wake = up(q, T_WAKE, 0.45), openE = back(cl((q - T_WAKE - 0.22) / 0.3)), blink = Math.max(bump((q - 2.28) / 0.17), bump((q - 6.35) / 0.18), fx * bump((w - 0.50) / 0.03), fx * bump((w - 0.93) / 0.03));
      eyeU.on.value = wake; eyeU.lit.value = 1 - pe; eyeU.open.value = cl((q - T_WAKE - 0.22) / 0.06) * openE * (1 - 0.9 * blink); eyeU.wide.value = 0.14 * awe + 0.10 * track; eyeU.ph.value = q * 1.1 * (1 - up(q, 5.2, 1.4)) + 1.1 * 5.9 * up(q, 5.2, 1.4) + 2 * Math.PI * sm(w);
      eyeU.gx.value = -0.10 * lookL + 0.10 * lookR + track * 0.16 * Math.max(-1, Math.min(1, to.x / 200)); eyeU.gy.value = 0.03 * awe + track * 0.07 * Math.max(-1, Math.min(1, to.y / 90));
      // --- the hands: up to its sides, down with it; one goes home, the other goes to the crown and turns it ---
      const turn = up(q, T_CROWN, 1.25), side = s => onGear(s * 0.83, -0.05, 12, psi).add(V3(s * 7, 0, 0));
      crown.userData.spin.rotation.y = -5.2 * turn;
      rigs.forEach(r => { const s = r.s, R0 = REST(s); let h;
        if (s > 0) { const b = up(q, T_SHUT + 0.12, 0.6), k = lift * (1 - b); h = R0.clone().lerp(side(s), k); h.x += s * 26 * Math.sin(k * Math.PI);
          const reach = fx * hump(w, 0.24, 0.24, 0.72, 0.2); if (reach > 0) { h.lerp(V3(124, 40, 112), reach); h.y += 3 * reach * Math.sin(w * 40) * (1 - go); } }
        else { const c = up(q, T_SHUT + 0.15, 0.4), b = up(q, T_CROWN + 1.3, 0.7), k = lift * (1 - b), cr = onGear(-0.60, HH + 0.16, 10, psi).add(V3(-5 + 5 * Math.sin(turn * 9.4), 1.5 * Math.cos(turn * 9.4), 3)); h = R0.clone().lerp(side(s).lerp(cr, c), k); h.x += s * 26 * Math.sin(k * Math.PI); h.y += 8 * bump(c) * (1 - b); }
        setArm(r, h); });
      // --- the place ---
      const s = q - T_WORLD, ph = w > 0 ? 2 * Math.PI * sm(w) : -1.7 * Math.PI * (1 - sm(cl(s / (TAIL - T_WORLD)))); X.droid.children[2].material.uniforms.k.value *= lerp(1, 0.55, up(s, 0, 1.6)); setWorld(s <= 0 ? 0 : s + 0.75, ph);
      const e = cl(s / 1.7), R = s <= 0 ? 0 : 368 * sm(cl(s / 0.8)) + 2300 * Math.pow(cl((s - 1.05) / 1.35), 2.0); postU.R.value = R; postU.amt.value = up(s, 1.2, 0.7);
      const o = up(s, 0.0, 2.7), c = up(s, 1.05, 1.5); lights.forEach((l, i) => { l.intensity = L0[i] * lerp(1, [0.62, 1.9, 0.7][i], o); }); if (shadow) shadow.scale.set(lerp(1, 1.25, o), 0.6 * lerp(1, 0.9, o), 1);
      hero.forEach(h => { const i = h.userData.i, k = 1 - i / TRAIL; h.visible = seen > 0.01; h.position.copy(sparkAt(Math.max(0, w - i * 0.0055))); h.scale.setScalar(i ? 40 * k : 96); h.material.opacity = seen * (i ? 0.34 * k * k : 1); }); heroL.position.copy(sp); heroL.intensity = 1700 * seen;
      const early = up(q, T_PULL, T_WORLD - T_PULL + 0.15); camera(24 + 9 * early + 5 * o, lerp(1, 0.94, c), lerp(95 / 860, 0.022, early) - 0.010 * o, lerp(62, 66, c));
      { const v = V3(0, cam.position.y, -1e6).project(cam); postU.hor.value = (1 - v.y) / 2 * H; }
      const v = t < TS ? Math.max(0, P - 1) : 8 + 1.5 * up(q, 1.2, 4.6);
      return { v, c };
    },
    param: u => u.c,
    under(t, u) { const c = u.c; K.ring(u.v, { cx: PX, cy: PY, R: 150, a: 1 - sm(cl(c / 0.35)) }); },
    ui(t, u) { K.ring(u.v, { cx: TX, cy: 300, R: 58, lw: 3.2, a: sm(cl((u.c - 0.55) / 0.45)) }); K.texts('visionOS 27', K.stageLine(u.v, 'visionOS', 'backboardd', 'SurfBoard').replace('home screen', 'home view'), K.fakeSecs(u.v), { cx: TX, y: 196, k: 0.8 }); },
  };
  // the headset's pull and the growing edge are quick: the tail has its own 30 pictures a second, the slow wait 20
  K.variant.spec = function () {
    const parts = []; for (let k = 0; k < 9; k++) parts.push([T0 + CUM[k], T0 + CUM[k + 1], Math.round(PD[k] * 1000)]);
    return { parts, tail: [TS, END, TAIL * 1000, 30], loop: [END, END + LOOP, LOOP * 1000, 20], ring: [PX, PY], hole: true };
  };
  // the headset's glass in frame pixels, where the opening onto the guest starts (the last picture: the head looks straight on)
  K.variant.holeRect = function () {
    X.droid.updateMatrixWorld(true); const x = [], y = []; outline.forEach((p, i) => { const v = sph(p[0] - RIM * outN[i][0], p[1] - RIM * outN[i][1], RB + 9.2); gear.localToWorld(v); v.project(cam); x.push((v.x + 1) / 2 * W); y.push((1 - v.y) / 2 * H); });
    return [Math.min(...x), Math.min(...y), Math.max(...x), Math.max(...y)];
  };
  K.start();
})();
