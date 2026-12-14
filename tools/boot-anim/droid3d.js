// Rebrand draft, round 5: an apple seed (the kernel) is dropped into a glass-bellied Android robot, is buried, roots,
// and grows into a small apple tree that bears an apple. One scene, drawn by three.js: the boot animation (bound to
// the ten boot stages) and the logo (its last picture).
// The Android robot is reproduced or modified from work created and shared by Google and used according to terms
// described in the Creative Commons 3.0 Attribution License.
(function () {
  const T = THREE, V3 = (x, y, z) => new T.Vector3(x, y, z);
  const cl = x => Math.max(0, Math.min(1, x)), sm = x => x * x * (3 - 2 * x);
  const back = x => { const y = x - 1; return 1 + 3.7 * y * y * y + 2.7 * y * y; };
  let seedN = 7; const rnd = () => { seedN = (seedN * 16807) % 2147483647; return seedN / 2147483647; };

  const renderer = new T.WebGLRenderer({ antialias: true, alpha: true, preserveDrawingBuffer: true });
  renderer.outputColorSpace = T.SRGBColorSpace;
  renderer.toneMapping = T.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.15;
  renderer.setClearColor(0x000000, 0);
  const scene = new T.Scene();
  const camera = new T.PerspectiveCamera(24, 1, 10, 4000);

  // A studio to reflect: soft boxes in a dim room.
  (function studio() {
    const s = new T.Scene();
    const box = (w, h, x, y, z, c, k) => { const m = new T.Mesh(new T.PlaneGeometry(w, h), new T.MeshBasicMaterial({ color: new T.Color(c).multiplyScalar(k), side: T.DoubleSide })); m.position.set(x, y, z); m.lookAt(0, 0, 0); s.add(m); };
    s.add(new T.Mesh(new T.SphereGeometry(900, 24, 16), new T.MeshBasicMaterial({ color: 0x0b0d14, side: T.BackSide })));
    box(500, 700, -600, 300, 400, 0xffffff, 6); box(300, 600, 650, 200, 200, 0xbfd8ff, 4); box(700, 300, 0, 750, 0, 0xffffff, 5); box(400, 200, 200, -100, -700, 0x7c7bff, 2);
    const p = new T.PMREMGenerator(renderer); scene.environment = p.fromScene(s, 0.03).texture; p.dispose();
  })();
  const key = new T.DirectionalLight(0xffffff, 2.2); key.position.set(-300, 500, 500); scene.add(key);
  const rim = new T.DirectionalLight(0x8fb4ff, 1.6); rim.position.set(400, 200, -500); scene.add(rim);
  const front = new T.DirectionalLight(0xffffff, 0.8); front.position.set(60, 120, 800); scene.add(front);
  scene.add(new T.AmbientLight(0xffffff, 0.45));

  const droid = new T.Group(); scene.add(droid);
  const lathe = (pts, seg) => new T.LatheGeometry(pts.map(p => new T.Vector2(p[0], p[1])), seg || 72);
  const arc = (cx, cy, r, a0, a1, n) => Array.from({ length: n + 1 }, (_, i) => { const a = (a0 + (a1 - a0) * i / n) * Math.PI / 180; return [cx + r * Math.cos(a), cy + r * Math.sin(a)]; });

  // The robot: Google's proportions, without its legs. Its head, arms and antennae are solid; its body is a glass jar.
  const GREEN = 0x3ddc84;
  const glass = side => new T.MeshPhysicalMaterial({ color: GREEN, roughness: side === T.BackSide ? 0.7 : 0.06, metalness: 0, clearcoat: side === T.BackSide ? 0 : 1, clearcoatRoughness: 0.05, transparent: true, opacity: side === T.BackSide ? 0.30 : 0.09, side, depthWrite: false, envMapIntensity: 1.5 });
  // satin, not polished: on a polished head every light of the scene shows as a white dot beside the eyes
  const solid = new T.MeshPhysicalMaterial({ color: 0x34d17b, roughness: 0.62, envMapIntensity: 0.9 });
  // what fades when the robot goes (the rooted mode's end), and its eyes
  const fades = [{ m: solid, base: 1 }], eyes = [], ants = [];
  const bodyPts = [[0.01, -74]].concat(arc(50, -40, 34, -90, 0, 14), [[84, 44]], arc(78, 44, 6, 0, 90, 5), [[0.01, 50]]);
  { const g = lathe(bodyPts);
    const b = new T.Mesh(g, glass(T.BackSide)); b.renderOrder = 1; droid.add(b); fades.push({ m: b.material, base: 0.30 });
    const f = new T.Mesh(g, glass(T.FrontSide)); f.renderOrder = 9; droid.add(f); fades.push({ m: f.material, base: 0.09 });
    const rimMat = new T.ShaderMaterial({ transparent: true, depthWrite: false, blending: T.AdditiveBlending, uniforms: { k: { value: 1 } },
      vertexShader: 'varying float f; void main(){ vec4 p = modelViewMatrix * vec4(position,1.0); vec3 n = normalize(normalMatrix * normal); f = pow(1.0 - abs(dot(n, normalize(-p.xyz))), 2.6); gl_Position = projectionMatrix * p; }',
      fragmentShader: 'varying float f; uniform float k; void main(){ gl_FragColor = vec4(vec3(0.24,0.95,0.52) * f * 1.25 * k, f * k); }' });
    fades.push({ u: rimMat.uniforms.k });
    const r = new T.Mesh(g, rimMat); r.renderOrder = 10; droid.add(r); }
  const arms = [-1, 1].map(s => { const sh = new T.Group(); sh.position.set(s * 104, 36, 0); const arm = new T.Mesh(new T.CapsuleGeometry(12, 60, 8, 24), solid); arm.position.y = -34; sh.add(arm); droid.add(sh); return sh; });
  // the head is the jar's lid
  const head = new T.Group(); droid.add(head);
  head.add(new T.Mesh(lathe([[0.01, 56]].concat(arc(80, 60, 4, -90, 0, 4), arc(0, 60, 84, 0, 90, 28))), solid));
  for (const s of [-1, 1]) {
    const a = V3(s * 40, 123, 0), b = V3(s * 56.4, 153.9, 0), d = b.clone().sub(a);
    const ant = new T.Mesh(new T.CapsuleGeometry(4.2, d.length(), 6, 16), solid); ant.position.copy(d.clone().multiplyScalar(0.5)); ant.quaternion.setFromUnitVectors(V3(0, 1, 0), d.clone().normalize()); { const piv = new T.Group(); piv.position.copy(a); piv.add(ant); piv.userData.s = s; head.add(piv); ants.push(piv); }
    const eye = new T.Mesh(new T.SphereGeometry(8.8, 24, 16), new T.MeshPhysicalMaterial({ color: 0xf5f5f7, roughness: 0.2, clearcoat: 1 }));
    const n = V3(s * 37, 34, Math.sqrt(84 * 84 - 37 * 37 - 34 * 34)).normalize(); eye.position.copy(V3(0, 60, 0).add(n.clone().multiplyScalar(83))); eye.quaternion.setFromUnitVectors(V3(0, 0, 1), n); eye.scale.set(1, 1, 0.35); eye.userData = { n: n.clone() }; head.add(eye); eyes.push(eye); fades.push({ m: eye.material, base: 1 });
  }

  // The soil in its belly: the lower third.
  const SOIL = -32;
  // the tree in one group under a pivot at the soil, so the way back can throw it out whole
  const toss = new T.Group(); toss.position.set(0, SOIL, 45); droid.add(toss); const tree = new T.Group(); tree.position.set(0, -SOIL, -45); toss.add(tree);
  const soil = new T.Mesh(lathe([[0.01, -71]].concat(arc(48, -40, 31, -90, 0, 12), [[79, SOIL - 4], [60, SOIL - 1], [30, SOIL + 1], [0.01, SOIL + 2]])), new T.MeshStandardMaterial({ color: 0x33200f, roughness: 1 })); soil.renderOrder = 2; droid.add(soil);
  const crumbs = new T.InstancedMesh(new T.IcosahedronGeometry(2.2, 0), new T.MeshStandardMaterial({ color: 0x24150a, roughness: 1 }), 110);
  { const m = new T.Matrix4(); for (let i = 0; i < 110; i++) { const a = rnd() * 6.283, r = Math.sqrt(rnd()) * 74, s = 0.5 + rnd(); m.compose(V3(Math.cos(a) * r, SOIL + 2 - r * r / 1100 + rnd(), Math.sin(a) * r), new T.Quaternion().setFromEuler(new T.Euler(rnd() * 3, rnd() * 3, 0)), V3(s, s * 0.7, s)); crumbs.setMatrixAt(i, m); } }
  crumbs.renderOrder = 3; droid.add(crumbs);

  // A tube that tapers along a curve; it can be drawn up to a share of its length.
  function tube(points, r0, r1, mat, n) {
    n = n || 40; const R = 10, curve = new T.CatmullRomCurve3(points), fr = curve.computeFrenetFrames(n, false), pos = [], nor = [], idx = [];
    for (let i = 0; i <= n; i++) { const p = curve.getPointAt(i / n), r = r0 + (r1 - r0) * (i / n);
      for (let j = 0; j < R; j++) { const a = j / R * 6.283, c = Math.cos(a), s = Math.sin(a), nx = fr.normals[i].x * c + fr.binormals[i].x * s, ny = fr.normals[i].y * c + fr.binormals[i].y * s, nz = fr.normals[i].z * c + fr.binormals[i].z * s; pos.push(p.x + nx * r, p.y + ny * r, p.z + nz * r); nor.push(nx, ny, nz); } }
    for (let i = 0; i < n; i++) for (let j = 0; j < R; j++) { const a = i * R + j, b = i * R + (j + 1) % R, c = a + R, d = b + R; idx.push(a, b, c, b, d, c); }
    const g = new T.BufferGeometry(); g.setAttribute('position', new T.Float32BufferAttribute(pos, 3)); g.setAttribute('normal', new T.Float32BufferAttribute(nor, 3)); g.setIndex(idx);
    const m = new T.Mesh(g, mat); m.renderOrder = 4; m.userData = { curve }; const cen = []; for (let i = 0; i <= n; i++) cen.push(curve.getPointAt(i / n));
    // it grows with a pointed tip, as a shoot does, not as a cut pipe
    m.grow = p => { p = cl(p); m.visible = p > 0; if (!m.visible) return; const a = g.attributes.position; for (let i = 0; i <= n; i++) { const t = i / n, f = cl((p * 1.25 - t) / 0.25), r = (r0 + (r1 - r0) * t) * Math.sqrt(f), q = cen[f > 0 ? i : Math.min(i, Math.ceil(p * 1.25 * n))]; for (let j = 0; j < R; j++) { const k = i * R + j; a.setXYZ(k, q.x + nor[3 * k] * r, q.y + nor[3 * k + 1] * r, q.z + nor[3 * k + 2] * r); } } a.needsUpdate = true; }; return m;
  }
  // What lies in the soil is seen through it, as at the wall of a glass pot: drawn after the soil, without its depth.
  const under = o => Object.assign(o, { depthTest: false });
  const bark = new T.MeshStandardMaterial({ color: 0x84552c, roughness: 0.8 });
  const rootMat = under(new T.MeshStandardMaterial({ color: 0xd9c296, roughness: 0.85, emissive: 0x241c10 }));
  // The seed lies buried at the front wall, its point up; the root leaves its blunt end, the shoot its point.
  const BURIED = V3(0, -46, 52), TIP = V3(3, -35, 51), BUTT = V3(-2, -55, 52);
  // A taproot going down, side roots leaving it at different depths, wavy and thinning, each with finer ones off it.
  // Its own random numbers, so the leaves keep theirs.
  const roots = (function () { let n = 11; const rr = () => { n = (n * 16807) % 2147483647; return n / 2147483647; }, list = [];
    const add = (pts, r0, r1, kind) => { const m = tube(pts, r0, r1, rootMat, 22); m.renderOrder = 5; m.userData.kind = kind; m.userData.at = list.length; tree.add(m); list.push(m); return pts; };
    const tap = add([BUTT, V3(-1, -60, 53), V3(1.5, -65, 51), V3(0, -71, 47)], 2.5, 0.5, 0);
    [[-56, -55, 0.12], [52, -57, 0.2], [-38, -66, 0.45], [34, -67, 0.55], [-66, -47, 0.05], [62, -49, 0.3], [-14, -72, 0.8], [16, -72, 0.85]].forEach(([x, y, at]) => {
      const from = new T.CatmullRomCurve3(tap).getPointAt(at), pts = [from]; for (let i = 1; i <= 4; i++) { const t = i / 4; pts.push(V3(from.x + (x - from.x) * t + (rr() - 0.5) * 5, from.y + (y - from.y) * Math.pow(t, 0.7) + (i < 4 ? (rr() - 0.5) * 5 : 0), 52 - 9 * t * t + (rr() - 0.5) * 4)); }
      add(pts, 1.7, 0.35, 1);
      for (const q of [0.4, 0.7]) { const p = pts[Math.round(q * 4)], dx = Math.sign(x) * (5 + rr() * 9), dy = -(4 + rr() * 7); add([p, V3(p.x + dx * 0.5 + (rr() - 0.5) * 3, Math.max(-73, p.y + dy * 0.6), p.z - 2), V3(p.x + dx, Math.max(-73.5, p.y + dy), p.z - 5)], 0.85, 0.22, 2); } });
    return list; })();
  // the shoot: thin where it leaves the seed, a trunk above the soil
  const shoot = tube([TIP, V3(4, -33.5, 50), V3(2, SOIL + 1, 46)], 2.2, 3.4, under(new T.MeshStandardMaterial({ color: 0xd9e6a8, roughness: 0.7, emissive: 0x20260f })), 12); shoot.renderOrder = 5; tree.add(shoot);
  const trunk = tube([V3(3, SOIL - 9, 43), V3(1, SOIL + 1, 44), V3(-4, -18, 38), V3(5, -2, 24), V3(-2, 12, 12), V3(0, 24, 6)], 6.2, 3.2, bark, 44); tree.add(trunk);
  const CROWN = V3(0, 24, 2);
  const TIPS = [V3(-36, 26, 12), V3(36, 30, 6), V3(4, 38, 26), V3(-14, 34, -24), V3(26, 22, -24), V3(-24, 38, -2), V3(18, 40, -8), V3(-40, 14, 22)];
  const branches = TIPS.map((t, i) => { const from = trunk.userData.curve.getPointAt(0.66 + 0.06 * (i % 5)); const mid = from.clone().lerp(t, 0.5).add(V3(0, 5, 0)); const m = tube([from, mid, t], 2.8, 1, bark, 16); tree.add(m); return m; });
  const appleAt = V3(36, 14, 40);
  const twig = tube([trunk.userData.curve.getPointAt(0.7), V3(18, 16, 26), V3(31, 21, 36), V3(36, 17, 40)], 2, 1, bark, 16); tree.add(twig);

  // Leaves: one bent blade, many times.
  const leafG = (function () { const s = new T.Shape(); s.moveTo(0, 0); s.bezierCurveTo(5.5, 3, 7, 12, 0, 21); s.bezierCurveTo(-7, 12, -5.5, 3, 0, 0); const g = new T.ShapeGeometry(s, 8); const p = g.attributes.position; for (let i = 0; i < p.count; i++) p.setZ(i, -0.02 * p.getY(i) * p.getY(i) + 0.05 * p.getX(i) * p.getX(i)); g.computeVertexNormals(); return g; })();
  const LEAVES = 130, leaves = new T.InstancedMesh(leafG, new T.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.45, clearcoat: 0.4, side: T.DoubleSide }), LEAVES); leaves.renderOrder = 6; tree.add(leaves);
  const leafData = []; { const c = new T.Color(); for (let i = 0; i < LEAVES; i++) { const tip = TIPS[i % TIPS.length], d = V3(rnd() - 0.5, rnd() - 0.5, rnd() - 0.5).normalize().multiplyScalar(3 + rnd() * 16); let p = tip.clone().add(d);
      const off = p.clone().sub(CROWN); off.y *= 1.9; if (off.length() > 44) { off.setLength(34 + rnd() * 10); off.y /= 1.9; p = CROWN.clone().add(off); } p.y = Math.max(8, Math.min(39, p.y));
      const q = new T.Quaternion().setFromUnitVectors(V3(0, 1, 0), d.clone().normalize().add(V3(0, 0.3, 0)).normalize()).multiply(new T.Quaternion().setFromAxisAngle(V3(0, 1, 0), rnd() * 6.283));
      leafData.push({ p, q, s: 0.62 + rnd() * 0.34, at: rnd() }); c.setHSL(0.22 + rnd() * 0.07, 0.78 + rnd() * 0.2, 0.27 + rnd() * 0.17); leaves.setColorAt(i, c); } }
  const leafM = new T.Matrix4();
  function growLeaves(p) { for (let i = 0; i < LEAVES; i++) { const L = leafData[i], a = cl((p - L.at * 0.7) / 0.3), s = a <= 0 ? 0.0001 : L.s * back(a); leafM.compose(L.p, L.q, V3(s, s, s)); leaves.setMatrixAt(i, leafM); } leaves.instanceMatrix.needsUpdate = true; }

  // The seed: an apple pip, dark chestnut, flat, blunt at one end and pointed at the other, with a pale scar at its point.
  const seed = (function () { const pts = []; for (let i = 0; i <= 30; i++) { const t = i / 30; pts.push([Math.max(0.01, 7.6 * Math.pow(Math.sin(Math.PI * Math.pow(t, 0.72)), 0.85) * (1 - 0.22 * t)), -12 + 25 * t]); }
    const g = lathe(pts, 40), p = g.attributes.position, col = [], c = new T.Color(), dark = new T.Color(0x2c1408), mid = new T.Color(0x5a2c12), pale = new T.Color(0xb98a52);
    for (let i = 0; i < p.count; i++) { const t = (p.getY(i) + 12) / 25, a = Math.atan2(p.getZ(i), p.getX(i)); c.copy(dark).lerp(mid, 0.5 + 0.5 * Math.sin(a * 2 + 0.6)); if (t > 0.9) c.lerp(pale, (t - 0.9) / 0.1); col.push(c.r, c.g, c.b); }
    g.setAttribute('color', new T.Float32BufferAttribute(col, 3));
    const m = new T.Mesh(g, under(new T.MeshPhysicalMaterial({ vertexColors: true, roughness: 0.3, clearcoat: 0.9, clearcoatRoughness: 0.2 }))); m.renderOrder = 6; tree.add(m); return m; })();
  const core = new T.PointLight(0xffd9a0, 0, 160, 1.6); tree.add(core);
  const glowTex = (function () { const c = document.createElement('canvas'); c.width = c.height = 128; const g = c.getContext('2d'), r = g.createRadialGradient(64, 64, 0, 64, 64, 64); r.addColorStop(0, 'rgba(255,244,214,.9)'); r.addColorStop(0.3, 'rgba(255,200,120,.35)'); r.addColorStop(1, 'rgba(255,170,80,0)'); g.fillStyle = r; g.fillRect(0, 0, 128, 128); return new T.CanvasTexture(c); })();
  const glow = new T.Sprite(new T.SpriteMaterial({ map: glowTex, transparent: true, depthWrite: false, depthTest: false, blending: T.AdditiveBlending })); glow.renderOrder = 5; tree.add(glow);

  // The apple: a real one, red over yellow-green, on its stalk.
  const AR = 22;
  const appleG = (function () { const R = AR, pts = []; for (let i = 0; i <= 40; i++) { const th = Math.PI * i / 40; const r = R * (Math.sin(th) + 0.1 * Math.sin(2 * th)) * (1 + 0.04 * Math.cos(th)); const y = R * 0.95 * Math.cos(th) - R * 0.3 * Math.exp(-Math.pow(th / 0.42, 2)) + R * 0.2 * Math.exp(-Math.pow((Math.PI - th) / 0.36, 2)); pts.push([Math.max(0.01, r), y]); } const g = lathe(pts.reverse(), 56);
    const p = g.attributes.position, col = [], c = new T.Color(), red = new T.Color(0xc4161c), yel = new T.Color(0xd9c84a);
    for (let i = 0; i < p.count; i++) { const x = p.getX(i), y = p.getY(i), z = p.getZ(i), a = Math.atan2(z, x); const k = cl(0.5 + 0.45 * Math.sin(a + 0.8) + (y / R) * 0.35 + 0.12 * Math.sin(a * 9 + y * 0.6)); c.copy(yel).lerp(red, sm(cl(k * 1.5))); col.push(c.r, c.g, c.b); }
    g.setAttribute('color', new T.Float32BufferAttribute(col, 3)); return g; })();
  const appleMat = new T.MeshPhysicalMaterial({ vertexColors: true, roughness: 0.42, clearcoat: 0.35, clearcoatRoughness: 0.45, envMapIntensity: 1.2 });
  const apple = new T.Group(); apple.position.copy(appleAt); tree.add(apple);
  const appleBody = new T.Mesh(appleG, appleMat); appleBody.position.y = -AR; appleBody.renderOrder = 7; apple.add(appleBody);
  const stalk = tube([V3(0, -7, 0), V3(1.2, -1, 0), V3(0, 4, 0)], 1.3, 1.5, bark, 8); stalk.grow(1); apple.add(stalk);
  const unripe = new T.Color(0x86b93a), white = new T.Color(0xffffff);
  // the way back's extras: the hit's flash, soil thrown up, leaves knocked loose
  const flash = new T.Sprite(new T.SpriteMaterial({ map: (function () { const c = document.createElement('canvas'); c.width = c.height = 128; const g = c.getContext('2d'), r = g.createRadialGradient(64, 64, 0, 64, 64, 64); r.addColorStop(0, 'rgba(255,255,255,1)'); r.addColorStop(0.25, 'rgba(255,255,240,.55)'); r.addColorStop(1, 'rgba(255,255,255,0)'); g.fillStyle = r; g.fillRect(0, 0, 128, 128); g.strokeStyle = 'rgba(255,255,255,.9)'; g.lineWidth = 3; for (let i = 0; i < 8; i++) { const a = i * Math.PI / 4 + 0.2; g.beginPath(); g.moveTo(64 + 20 * Math.cos(a), 64 + 20 * Math.sin(a)); g.lineTo(64 + 60 * Math.cos(a), 64 + 60 * Math.sin(a)); g.stroke(); } return new T.CanvasTexture(c); })(), transparent: true, depthWrite: false, depthTest: false, blending: T.AdditiveBlending })); flash.renderOrder = 12; flash.visible = false; droid.add(flash);
  const BITS = 16, bits = new T.InstancedMesh(new T.IcosahedronGeometry(2.6, 0), new T.MeshStandardMaterial({ color: 0x3a2412, roughness: 1 }), BITS); bits.renderOrder = 8; bits.visible = false; bits.frustumCulled = false; droid.add(bits);
  const bitData = Array.from({ length: BITS }, () => { const a = rnd() * 6.283, r = 6 + rnd() * 16, v = 30 + rnd() * 70; return { x: Math.cos(a) * r, z: 40 + Math.sin(a) * r, vx: Math.cos(a) * v, vz: Math.sin(a) * v * 0.5, vy: 190 + rnd() * 170, s: 0.6 + rnd() * 0.9, w: 6 + rnd() * 10 }; });
  const LOOSE = 11, loose = new T.InstancedMesh(leafG, new T.MeshPhysicalMaterial({ color: 0x8fd04a, roughness: 0.5, side: T.DoubleSide }), LOOSE); loose.renderOrder = 11; loose.visible = false; loose.frustumCulled = false; droid.add(loose);
  const looseData = Array.from({ length: LOOSE }, () => ({ x: -10 + rnd() * 70, y: 100 + rnd() * 45, z: 30 + rnd() * 40, vx: -260 + rnd() * 200, vy: 40 + rnd() * 150, s: 0.7 + rnd() * 0.5, w: 4 + rnd() * 6, ph: rnd() * 6.283 }));
  const zTex = (function () { const c = document.createElement('canvas'); c.width = c.height = 64; const g = c.getContext('2d'); g.fillStyle = '#eafff3'; g.font = '700 56px system-ui, sans-serif'; g.textAlign = 'center'; g.textBaseline = 'middle'; g.fillText('z', 32, 30); return new T.CanvasTexture(c); })();
  const zs = [0, 1, 2].map(() => { const z = new T.Sprite(new T.SpriteMaterial({ map: zTex, transparent: true, depthWrite: false, depthTest: false })); z.renderOrder = 12; z.visible = false; droid.add(z); return z; });
  const bitM = new T.Matrix4(), bitQ = new T.Quaternion(), bitE = new T.Euler();

  // A soft light on the ground under it.
  const shadow = new T.Mesh(new T.PlaneGeometry(300, 300), new T.MeshBasicMaterial({ map: (function () { const c = document.createElement('canvas'); c.width = c.height = 128; const g = c.getContext('2d'), r = g.createRadialGradient(64, 64, 0, 64, 64, 64); r.addColorStop(0, 'rgba(40,220,130,.34)'); r.addColorStop(0.5, 'rgba(20,120,80,.12)'); r.addColorStop(1, 'rgba(0,0,0,0)'); g.fillStyle = r; g.fillRect(0, 0, 128, 128); return new T.CanvasTexture(c); })(), transparent: true, depthWrite: false }));
  fades.push({ m: shadow.material, base: 1, see: true }); shadow.rotation.x = -Math.PI / 2; shadow.position.y = -76; shadow.scale.y = 0.6; scene.add(shadow);

  // The parts follow the boot stages, each at its own pace: a stage that was read lets its part run to its end, and the
  // ring's slow creep into the next stage lets the next part begin. Seconds each part takes:
  const DUR = [1.4, 1.1, 0.8, 1.5, 1.2, 1.5, 1.7, 1.5, 1.8, 1.6];
  const e = new Array(10).fill(0); let lastV = 0, lastSec = null, ripeT = 0;
  const ON_SOIL = V3(0, SOIL + 9, 52), FROM = V3(-230, 170, 52);
  // v = the ring's value in stages (0..10); sec = seconds since Start; snap = show the state without the motion;
  // rooted = the rooted mode's story: Android's framework is stopped (the robot shuts its eyes), and when iOS runs the
  // robot goes and the tree stays.
  function setState(v, sec, snap, rooted) {
    const dt = lastSec === null ? 0 : Math.max(0, sec - lastSec); if (v < lastV - 0.5) e.fill(0); lastV = v; lastSec = sec;
    for (let k = 0; k < 10; k++) { const want = cl(v - k); e[k] = snap ? want : Math.min(want, e[k] + dt / DUR[k]); }
    ripeT = e[7] >= 1 ? ripeT + dt : 0;
    pose(sec, snap, rooted);
  }
  function pose(sec, snap, rooted) {
    // Start: the lid lifts. 1 Reading the kernel: the seed is thrown in. 2 Starting the kernel: it sinks into the soil, the lid closes.
    const wait = rooted ? 0.7 : 0, lift = snap ? 0 : line && line.ret != null ? line.lift : (line ? line.lift : sm(cl((sec - wait) / 0.6))) * (1 - sm(e[1]));
    const shut = line ? line.shut : rooted ? sm(cl(sec / 0.45)) : 0; eyes.forEach(o => { o.scale.y = 1 - 0.88 * shut; });
    const gone = line ? sm(line.gone) : rooted ? sm(e[8]) : 0; fades.forEach(o => { if (o.u) o.u.value = 1 - gone; else { const tr = o.see || o.base < 1 || gone > 0; if (o.m.transparent !== tr) { o.m.transparent = tr; o.m.needsUpdate = true; } o.m.opacity = o.base * (1 - gone); o.m.visible = gone < 1; } }); head.visible = gone < 1;
    
    const d = e[0], sink = sm(e[1]);
    if (d < 1) { // through the gap between the head and the jar, then down into it
      if (d < 0.55) { const u = d / 0.55, o = 1 - (1 - u) * (1 - u); seed.position.set(-200 * (1 - o), 128 - 40 * u * u, 52); }
      else { const u = (d - 0.55) / 0.45; seed.position.set(0, 88 + (ON_SOIL.y - 88) * u * u, 52); }
      seed.rotation.z = (1 - d) * 6 + 0.3; }
    else { const bounce = Math.sin(cl(e[1] * 3) * Math.PI) * 3 * (1 - sink); seed.position.copy(ON_SOIL).lerp(BURIED, sink); seed.position.y += bounce; seed.rotation.z = 0.3 - 0.44 * sink; }
    seed.visible = d > 0; { const k = Math.max(0.001, sm(cl(d / 0.2))) * (1.7 - 0.5 * sink); seed.scale.set(k, k, 0.55 * k); }
    // 3 The kernel is running: it warms and beats, and the root's tip shows.
    const on = sm(e[2]), beat = line ? 0.85 : 0.75 + 0.25 * Math.pow(Math.max(0, Math.sin(sec * 4.2)), 4), fade = 1 - 0.75 * sm(e[6]);
    core.position.copy(seed.position).add(V3(0, 0, 12)); core.intensity = on * 2600 * beat * fade * (1 - 0.5 * sm(e[3]));
    const fall = sm(cl(d / 0.2)) * (1 - sink); glow.position.copy(seed.position); glow.scale.setScalar(0.0001 + fall * 62 + on * 30 * beat * fade * (1 - 0.85 * sm(e[3])));
    // 4 The system volume is mounted: roots.
    const r = e[2] * 0.18 + sm(e[3]) * 0.62 + sm(e[4]) * 0.2; roots.forEach(m => { const k = m.userData.kind; m.grow(k === 0 ? r * 1.5 : k === 1 ? (r - 0.12) * 1.6 - m.userData.at * 0.012 : (r - 0.5) * 2.4); });
    // 5 Starting launchd: the shoot breaks the soil and the trunk rises.
    shoot.grow(e[5] * 4); trunk.grow((e[5] - 0.2) * 1.25);
    // 6 launchd is up: branches and leaves.
    const br = sm(e[6]); branches.forEach((m, i) => m.grow(br * 2 - i * 0.04)); twig.grow(br * 1.3 - 0.3);
    growLeaves((e[6] - 0.3) / 0.7);
    // The apple sets with the last leaves, small and green; at the display server's start it swells and reddens.
    // The picture is whole two stages before the end: the last stages can be short on a real phone.
    const set = sm(cl(e[6] * 2 - 1)), ripe = sm(e[7]), sc = set <= 0 ? 0.0001 : 0.22 * set + 0.78 * ripe; apple.scale.setScalar(sc); apple.visible = set > 0;
    appleMat.color.copy(unripe).lerp(white, sm(cl(e[7] * 1.4 - 0.2)));
    // From the home screen's start on the finished picture stays (rooted: the robot goes there); the apple sways a little.
    apple.rotation.z = line ? 0 : Math.sin(sec * 1.1) * 0.05 * ripe;
    // The way back (rooted), R = seconds into it: the robot is back, opens its eyes, looks down at the tree in its belly
    // and starts, crouches, pops the tree out like a cork (the lid tips back), bats it away up and left with its right
    // arm, the lid falls shut, it cheers and winks.
    const R = line && line.ret != null ? line.ret : null;
    let sq = 1, hop = 0, armR = 0, armL = 0, lid = 0, look = 0, tilt = 0, wide = 0, ex = 0, ey = 0, lids = 0, droop = 0; zs.forEach(z => { z.visible = false; });
    toss.position.set(0, SOIL, 45); toss.rotation.set(0, 0, 0); toss.scale.set(1, 1, 1); toss.visible = true; flash.visible = false; bits.visible = false; loose.visible = false;
    if (R == null && !snap && PLUS) {
      // The start, with more life (a sample): the robot follows what happens in its belly. Bound to the parts (e), so the
      // app's frames can hold it; breathing, blinking and the tree's sway run on time and are for a live scene only.
      const g = (x, a, b) => cl((x - a) / (b - a)), bump = x => Math.sin(cl(x) * Math.PI), live = line ? 0 : 1, awake = !rooted;
      let blink = 0;
      // soil splashes where the seed lands
      { const t = e[0] >= 1 ? e[1] * 1.1 : 0; bits.visible = t > 0 && t < 0.8; if (bits.visible) { for (let i = 0; i < BITS; i++) { const p = bitData[i], y = SOIL + 5 + p.vy * 0.5 * t - 520 * t * t, s2 = y < SOIL ? 0.0001 : p.s * 0.8; bitM.compose(V3(p.x * 0.6 + p.vx * 0.7 * t, y, p.z + 10 + p.vz * t), bitQ.setFromEuler(bitE.set(t * p.w, t * p.w * 0.7, 0)), V3(s2, s2 * 0.7, s2)); bits.setMatrixAt(i, bitM); } bits.instanceMatrix.needsUpdate = true; } }
      // the shoot shivers as it breaks the soil, the grown tree sways, the apple plumps as it ripens
      toss.rotation.z = (e[5] > 0 ? 0.05 * Math.sin(e[5] * 26) * (1 - e[5]) : 0) + live * 0.014 * Math.sin(sec * 1.3) * e[6];
      apple.scale.multiplyScalar(1 + 0.14 * bump(g(e[7], 0.62, 0.86)));
      sq += live * 0.011 * Math.sin(sec * (awake ? 1.7 : 1.1));
      if (awake) {
        // it watches the seed come in (the lifted lid leans to it), gulps as the lid shuts, and shuts its eyes, pleased
        tilt = 0.16 * lift * (1 - sm(g(e[0], 0.5, 0.9)));
        sq -= 0.07 * bump(g(e[1], 0.72, 1)); blink = bump(g(e[2], 0.02, 0.3));
        // looks down when the root shows; starts, wide-eyed, when the shoot breaks the soil
        look = 0.13 * sm(g(e[2], 0.4, 0.75)) * (1 - sm(g(e[3], 0.45, 0.85))) + 0.12 * bump(g(e[5], 0.08, 0.8)); lid = 34 * look;
        wide = 0.3 * bump(g(e[5], 0.15, 0.7)); hop = 5 * bump(g(e[5], 0.2, 0.45));
        // The apple is ripe (T = seconds since): it looks down at it, its eyes half shut, unimpressed, for a moment; rolls
        // its eyes slowly over the top with its head going back; sighs. On its own time, as the rooted mode's end is.
        { const T2 = line ? (line.after || 0) : ripeT, down = sm(g(T2, 0, 0.35)), roll = sm(g(T2, 0.95, 1.8)), end = sm(g(T2, 2.05, 2.45)), ph = (-65 + 215 * roll) * Math.PI / 180, r = 0.3 * down * (1 - end);
          ex = r * Math.cos(ph); ey = r * Math.sin(ph); lids = 0.5 * sm(g(T2, 0.3, 0.5)) * (1 - end);
          look += 0.12 * down * (1 - roll) - 0.13 * bump(g(T2, 1.0, 2.0)); lid += 34 * 0.12 * down * (1 - roll); tilt += 0.07 * bump(g(T2, 1.05, 2.0));
          sq += 0.02 * bump(g(T2, 1.1, 1.8)) - 0.05 * bump(g(T2, 1.85, 2.45)); }
        if (live) { const ph = sec % 3.9; blink = Math.max(blink, bump(g(ph, 3.72, 3.9))); }
      }
      if (!awake) {
        // Asleep: heavy lids (one slow blink, then shut), the head nods forward, the antennae droop, slow breath, and
        // z's rise from it while it is there. It stirs once when the shoot breaks the soil.
        const sh = line ? shut : Math.max(sec < 0.4 ? 0.9 * bump(sec / 0.4) : 0, sm(cl((sec - 0.55) / 0.7)));
        eyes.forEach(o => { o.scale.y = 1 - 0.9 * sh; });
        droop = sh; look = 0.1 * sh + live * 0.018 * Math.sin(sec * 1.1) * sh; lid += 34 * 0.1 * sh; sq += live * 0.008 * Math.sin(sec * 1.1) - 0.02 * sh;
        tilt = 0.05 * bump(g(e[5], 0.2, 0.55));
        zs.forEach((z, i) => { const p = (sec * 0.42 + i / 3) % 1; z.visible = live > 0 && sh > 0.9 && gone < 0.05; z.position.set(58 + 46 * p + 6 * Math.sin(p * 9 + i), 138 + 84 * p + lid, 20); z.scale.setScalar(11 + 17 * p); z.material.opacity = 0.85 * Math.sin(p * Math.PI); });
      }
      eyes.forEach(o => { o.scale.y *= 1 - 0.86 * blink; });
    }
    // Hello (the first run's page, the site): the finished robot waves, looks at its apple, blinks. T = seconds, loops at 6.
    if (line && line.hello != null) { const T3 = line.hello % 6, g = (a, b) => cl((T3 - a) / (b - a)), bump = x => Math.sin(cl(x) * Math.PI);
      const up = back(g(0.15, 0.5)) * (1 - sm(g(1.75, 2.15)));
      armR = up * (2.3 + 0.34 * Math.sin((T3 - 0.5) * 13) * g(0.45, 0.6) * (1 - g(1.6, 1.75))); tilt = 0.08 * up; hop = 3 * bump(g(0.12, 0.5));
      const d = sm(g(2.7, 3.05)) * (1 - sm(g(4.3, 4.7))); ex = 0.13 * d; ey = -0.26 * d; look = 0.12 * d + 0.04 * bump(g(3.4, 3.9)); lid = 34 * look; lids = 0.22 * bump(g(3.3, 4.2));
      sq += 0.011 * Math.sin(T3 * Math.PI * 2 / 3); apple.rotation.z = 0.04 * Math.sin(T3 * Math.PI * 2 / 3);
      const bl = Math.max(bump(g(1.0, 1.18)), bump(g(5.3, 5.5))); eyes.forEach(o => { o.scale.y *= 1 - 0.86 * bl; }); }
    if (R != null) {
      const seg = (a, b) => cl((R - a) / (b - a)), out = x => 1 - (1 - x) * (1 - x) * (1 - x), bump = x => Math.sin(cl(x) * Math.PI);
      // it pops in, the eyes open with a small overshoot, a wink at the end
      const pop = R < 0.3 ? 0.9 + 0.1 * back(seg(0, 0.3)) : 1;
      const open = back(seg(0.3, 0.5)); eyes.forEach((o, i) => { o.scale.y = Math.max(0.1, 0.12 + 0.88 * open - (i === 1 ? 0.85 * bump(seg(2.78, 3.0)) : 0)); });
      // looks down, starts
      look = 0.24 * sm(seg(0.5, 0.64)) * (1 - sm(seg(0.82, 0.96))); hop = 6 * bump(seg(0.66, 0.84));
      // crouch, stretch
      sq = 1 - 0.11 * sm(seg(0.84, 1.06)) + 0.19 * out(seg(1.06, 1.14)) - 0.08 * sm(seg(1.14, 1.32));
      // the tree: trembles, shoots up out of the jar (stretched), hangs, is hit, flies off up and left turning
      const u = seg(1.06, 1.36), up = 98 * out(u), k = seg(1.4, 1.84), hit = bump(seg(1.4, 1.5));
      // the lid rides up on the tree's top, hangs a moment when the tree is gone, drops shut and rebounds once
      { const f = seg(1.56, 1.82); lid = 84 * out(u) * (1 - f * f) + 7 * bump(seg(1.82, 1.98)); tilt = (0.1 * Math.sin((R - 1.06) * 9) * out(u) + 0.16 * hit) * (1 - f); wide = 0.3 * bump(seg(1.06, 1.9)); }
      sq -= 0.06 * bump(seg(1.8, 1.96));
      toss.position.set(30 * sm(u) - 520 * k, SOIL + up + 190 * k - 40 * k * k, 45 + 30 * k);
      toss.rotation.z = 0.05 * Math.sin(R * 46) * seg(0.84, 1.0) * (1 - u) + 8 * k * (0.4 + 0.6 * k);
      toss.scale.set(1 - 0.1 * bump(u * 1.6) - 0.22 * hit, 1 + 0.2 * bump(u * 1.6) + 0.08 * hit, 1); toss.visible = k < 1;
      // the right arm: winds back, swings over the top into the tree, follows through, comes down; then both cheer
      { const w = seg(1.24, 1.4), cheer = back(seg(2.06, 2.22)) * (1 - sm(seg(2.5, 2.74)));
        armR = -0.5 * sm(seg(0.84, 1.06)) * (1 - w) + 2.95 * w * w + 0.6 * out(seg(1.4, 1.52)) * (w >= 1 ? 1 : 0); armR *= 1 - sm(seg(1.62, 1.96)); armR += 2.5 * cheer;
        armL = 0.3 * bump(seg(1.3, 1.7)) - 2.5 * cheer; hop += 13 * bump(seg(2.1, 2.5)); sq += -0.06 * bump(seg(2.02, 2.14)) + 0.04 * bump(seg(2.12, 2.4)) - 0.05 * bump(seg(2.46, 2.62)); }
      sq *= pop;
      // the hit's flash
      if (R >= 1.4 && R < 1.56) { flash.visible = true; flash.position.set(66, 104, 78); flash.scale.setScalar(12 + 66 * bump(seg(1.4, 1.56))); }
      // soil thrown up as the tree leaves it
      { const t = R - 1.06; bits.visible = t > 0 && t < 0.9; if (bits.visible) { for (let i = 0; i < BITS; i++) { const p = bitData[i], y = SOIL + 5 + p.vy * t - 520 * t * t, s = y < SOIL ? 0.0001 : p.s; bitM.compose(V3(p.x + p.vx * t, y, p.z + p.vz * t), bitQ.setFromEuler(bitE.set(t * p.w, t * p.w * 0.7, 0)), V3(s, s * 0.7, s)); bits.setMatrixAt(i, bitM); } bits.instanceMatrix.needsUpdate = true; } }
      // leaves knocked loose by the hit float down
      { const t = R - 1.4; loose.visible = t > 0 && t < 1.5; if (loose.visible) { for (let i = 0; i < LOOSE; i++) { const p = looseData[i], d = (1 - Math.exp(-3.2 * t)) / 3.2, s = p.s * (1 - sm(cl((t - 0.95) / 0.5)));
          bitM.compose(V3(p.x + p.vx * d + 9 * Math.sin(5 * t + p.ph), p.y + p.vy * d - 62 * t, p.z), bitQ.setFromEuler(bitE.set(p.ph + t * p.w, p.ph * 2 + t * p.w * 0.6, Math.sin(4 * t + p.ph))), V3(s, s, s)); loose.setMatrixAt(i, bitM); } loose.instanceMatrix.needsUpdate = true; } }
    }
    // the head on its hinge (behind for the lid, the neck's middle for the look)
    { const c = Math.cos(look), sn = Math.sin(look); head.rotation.set(look, 0, tilt - 0.1 * lift); head.position.set(0, 56 - 56 * c + lid + 64 * lift, -56 * sn); ants.forEach(p => { p.rotation.z = -p.userData.s * 0.55 * droop; }); eyes.forEach(o => { o.scale.x = 1 + wide; o.scale.y *= (1 + wide) * (1 - lids); const n = eyeN.copy(o.userData.n); n.x += ex; n.y += ey; n.normalize(); o.position.set(83 * n.x, 60 + 83 * n.y, 83 * n.z); o.quaternion.setFromUnitVectors(eyeZ, n); }); }
    arms[1].rotation.z = armR; arms[0].rotation.z = armL; droid.scale.set(1 + (1 - sq) * 0.55, sq, 1 + (1 - sq) * 0.55); droid.position.y = hop + 74 * (sq - 1);
  }
  // The app's frames: the story on one line. P in 0..9: part 0 = the lid lifts, part k = boot stage k's motion (1..8; the
  // picture is whole at 9). rooted: the eyes are shut (they close in part 0); away 0..1 = the robot goes, the tree stays.
  let line = null, PLUS = false; const eyeN = V3(0, 0, 0), eyeZ = V3(0, 0, 1);
  function setLine(P, rooted, away, after) { line = { after: after || 0, lift: sm(cl(rooted ? P * 1.75 - 0.75 : P)), shut: rooted ? sm(cl(P / 0.43)) : 0, gone: away || 0 }; for (let k = 0; k < 10; k++) e[k] = k < 8 ? cl(P - 1 - k) : 0; lastV = 0; lastSec = null; pose(0.37, false, rooted); line = null; }
  // The way back: R = seconds 0..RET, time-driven. The tree alone, the robot comes back with shut eyes, opens them,
  // lifts its lid, throws the tree out with its right arm and shuts the lid on the empty soil.
  const RET = 3.1;
  function setReturn(R) { line = { lift: 0, shut: 1, gone: 1 - cl(R / 0.3), ret: R }; for (let k = 0; k < 10; k++) e[k] = k < 8 ? 1 : 0; lastV = 0; lastSec = null; pose(0.37, false, true); line = null; }
  function setHello(T) { line = { lift: 0, shut: 0, gone: 0, after: 0, hello: T }; for (let k = 0; k < 10; k++) e[k] = k < 8 ? 1 : 0; lastV = 0; lastSec = null; pose(0.37, false, false); line = null; }
  function size(px) { renderer.setPixelRatio(1); renderer.setSize(px, px, false); }
  window.Droid3D = { x: { T, V3, cl, sm, back, scene, camera, renderer, droid, arms, head, eyes, ants, trunk, tree, toss, branches, twig, apple, appleG, appleMat, AR, leafG, tube, bark, SOIL, TIPS, CROWN, rnd, eyeN: () => eyeN, eyeZ: () => eyeZ }, canvas: renderer.domElement, setState, setLine, setReturn, setHello, RET, plus: on => { PLUS = !!on; }, ground: (c, a) => renderer.setClearColor(c, a), size, render: () => renderer.render(scene, camera),
    frame(cx, cy, dist, fov) { camera.fov = fov || 24; camera.position.set(cx, cy + 95 * dist / 860, dist); camera.lookAt(cx, cy, 0); camera.updateProjectionMatrix(); } };
})();
