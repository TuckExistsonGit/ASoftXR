// iOS 16 draft v2: the glass body becomes the lock screen. The jar grows taller with the tree; the clock's large thin
// digits and the date line come up INSIDE the glass, behind the tree, so that the canopy overlaps the digits' lower
// part (iOS 16's depth effect, here real depth); the apple hangs under the clock where a widget sits; the flashlight
// and camera buttons and the home bar come up at the bottom of the glass. No Home button anywhere.
(function () {
  const K = Kit, X = K.X, T = K.T, V3 = K.V3, cl = K.cl, sm = K.sm, D = K.D, U = K.U, W = K.W;
  const DUR = 10.2;
  const PD = [0.30, 0.70, 0.55, 0.40, 0.75, 0.25, 0.75, 0.95, 1.0], T0 = 0.8, CUM = [0]; PD.forEach(d => CUM.push(CUM[CUM.length - 1] + d));
  const Pof = t => { const s = t - T0; if (s <= 0) return 0; for (let k = 0; k < 9; k++) if (s < CUM[k + 1]) return k + (s - CUM[k]) / PD[k]; return 9; };
  const TRIPE = T0 + CUM[9], TG = T0 + CUM[6] + 0.45;      // the stretch begins while the trunk is rising
  const lerp = (a, b, k) => a + (b - a) * k;
  const STRETCH = 64, KT = 1.0;
  // the wait: a loop of its own time after the tail that ends as it began, played again for as long as the boot takes
  // (it looks down at its lock screen, the flashlight button is pressed once, it looks up again and blinks)
  const END = TRIPE + 2.5, LOOP = 3.2, bump = x => Math.sin(Math.PI * cl(x));

  const bodyG = X.droid.children[0].geometry, base = bodyG.attributes.position.array.slice();
  const plane = (w, h, tex, x, y, z, order, depthTest) => { const m = new T.Mesh(new T.PlaneGeometry(w, h), new T.MeshBasicMaterial({ map: tex, transparent: true, opacity: 0, toneMapped: false, depthWrite: false, depthTest })); m.position.set(x, y, z); m.renderOrder = order; X.droid.add(m); return m; };
  const FONT = '"Segoe UI", system-ui, Roboto, sans-serif';
  // the clock and the date: behind the tree (z < 0), drawn with depth so the canopy covers them where it stands in front
  const CLK_Y = 56, ZB = -30;
  const clock = plane(150, 80, K.canvasTex(1200, 640, (c, w, h) => { c.fillStyle = '#fff'; c.textAlign = 'center'; c.textBaseline = 'middle'; c.font = '400 540px ' + FONT; c.fillText('9:41', w / 2, h / 2 + 22); }), 0, CLK_Y, ZB, 3, true);
  const date = plane(126, 12.6, K.canvasTex(960, 96, (c, w, h) => { c.fillStyle = '#fff'; c.textAlign = 'center'; c.textBaseline = 'middle'; c.font = '600 66px ' + FONT; c.fillText('Monday, June 6', w / 2, h / 2 + 2); }), 0, CLK_Y + 35, ZB, 3, true);
  // the two buttons and the home bar: on the inside of the front glass, over the soil
  const btn = draw => K.canvasTex(224, 224, (c, w, h) => { c.fillStyle = 'rgba(70,70,78,.72)'; c.beginPath(); c.arc(w / 2, h / 2, w / 2 - 4, 0, 6.2832); c.fill(); c.strokeStyle = 'rgba(255,255,255,.16)'; c.lineWidth = 3; c.stroke(); c.fillStyle = '#fff'; c.strokeStyle = '#fff'; c.lineJoin = 'round'; c.lineCap = 'round'; c.translate(w / 2, h / 2); draw(c); });
  const torch = plane(24, 24, btn(c => { c.beginPath(); c.moveTo(-26, -50); c.lineTo(26, -50); c.lineTo(26, -34); c.lineTo(15, -16); c.lineTo(15, 46); c.quadraticCurveTo(15, 54, 7, 54); c.lineTo(-7, 54); c.quadraticCurveTo(-15, 54, -15, 46); c.lineTo(-15, -16); c.lineTo(-26, -34); c.closePath(); c.fill();
    c.fillStyle = 'rgba(70,70,78,1)'; c.beginPath(); c.roundRect(-4, 2, 8, 22, 4); c.fill(); c.fillRect(-26, -37, 52, 5); }), -50, -53, 44, 8, false);
  const camera = plane(24, 24, btn(c => { c.beginPath(); c.roundRect(-52, -30, 104, 70, 14); c.fill(); c.beginPath(); c.moveTo(-22, -30); c.lineTo(-14, -44); c.lineTo(14, -44); c.lineTo(22, -30); c.closePath(); c.fill();
    c.fillStyle = 'rgba(70,70,78,1)'; c.beginPath(); c.arc(0, 5, 22, 0, 6.2832); c.fill(); c.fillStyle = '#fff'; c.beginPath(); c.arc(0, 5, 14, 0, 6.2832); c.fill(); }), 50, -53, 44, 8, false);
  const bar = plane(50, 2.2, K.canvasTex(500, 22, (c, w, h) => { c.fillStyle = '#fff'; c.beginPath(); c.roundRect(0, 0, w, h, h / 2); c.fill(); }), 0, -68.5, 56, 8, false);

  K.variant = {
    name: 'iOS 16 draft v2', dur: DUR, sys: 'iOS 16',
    frame(t1) {
      const t = Math.min(t1, END), w = t1 > END ? ((t1 - END) / LOOP) % 1 : 0;
      const P = Pof(t); D.setLine(P, false, 0, 0);
      // the jar and the tree grow tall together
      const m = sm(cl((t - TG) / 1.6)), s = STRETCH * m, p = bodyG.attributes.position;
      for (let i = 0; i < p.count; i++) if (base[3 * i + 1] > 43) p.setY(i, base[3 * i + 1] + s); p.needsUpdate = true; bodyG.computeBoundingSphere();
      X.head.position.y += s; X.arms.forEach(a => { a.position.y = 36 + 0.7 * s; }); X.toss.scale.setScalar(lerp(1, KT, m));
      // the lock screen comes up: clock (rising a little), date, then the buttons and the bar
      const c1 = sm(cl((t - TG - 0.8) / 0.9)), c2 = sm(cl((t - TG - 1.3) / 0.7));
      clock.material.opacity = 0.96 * c1; clock.position.y = CLK_Y - 7 * (1 - c1); date.material.opacity = 0.92 * c2; date.position.y = CLK_Y + 35 - 4 * (1 - c2);
      const b1 = sm(cl((t - TRIPE - 0.2) / 0.5)), b2 = sm(cl((t - TRIPE - 0.45) / 0.5)), b3 = sm(cl((t - TRIPE - 0.8) / 0.5));
      torch.material.opacity = b1; torch.scale.setScalar(0.7 + 0.3 * K.back(b1)); camera.material.opacity = b2; camera.scale.setScalar(0.7 + 0.3 * K.back(b2)); bar.material.opacity = 0.9 * b3; bar.scale.x = 0.4 + 0.6 * b3;
      // a look down at its own screen
      { const wz = sm(cl(w / 0.14)) * (1 - sm(cl((w - 0.62) / 0.14))), gz = sm(cl((t - TG - 1.0) / 0.5)) * (1 - sm(cl((t - TG - 2.6) / 0.5))) + wz, L = 0.07 * wz;
        X.head.rotation.x += L; X.head.position.y += 56 - 56 * Math.cos(L); X.head.position.z -= 56 * Math.sin(L); K.gaze(0, -0.26 * gz);
        const press = bump((w - 0.3) / 0.16), blink = bump((w - 0.84) / 0.07); torch.scale.multiplyScalar(1 - 0.16 * press); X.eyes.forEach(o => { o.scale.y *= 1 - 0.86 * blink; }); }
      const c = m; K.cam(0, lerp(62, 74, c), 0, W / 2, 268 * U, lerp(1, 0.9, c));
      const v = t < TRIPE ? Math.max(0, P - 1) : 8 + 1.4 * sm(cl((t - TRIPE) / 2.6));
      return { v };
    },
    under(t, u) { K.ring(u.v, { cx: W / 2, cy: 268 * U, R: 150 }); },
    ui(t, u) { K.texts('iOS 16', K.stageLine(u.v, 'iOS 16'), K.fakeSecs(u.v), { cx: W / 2, y: 470 }); },
  };
  K.variant.spec = function () {
    const parts = [];
    for (let k = 0; k < 9; k++) parts.push([T0 + CUM[k], T0 + CUM[k + 1], Math.round(PD[k] * 1000)]);
    return { parts, tail: [TRIPE, END, 2500], loop: [END, END + LOOP, Math.round(LOOP * 1000)], ring: [W / 2, 268 * U], hole: null };   // the buttons come up in the tail
  };
  K.variant.param = () => 0;
  K.start();
})();
