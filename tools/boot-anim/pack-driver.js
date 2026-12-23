// The frame driver of render_packs.py: runs after three.js, droid3d.js, common.js and one variant (watch.js, ios16.js, mac.js)
// in a page with window.PACK = {mode, scale} set. It lays the pack's frames out from the variant's spec(), finds the picture's
// box (the union of what is drawn, sampled), then renders every frame's 3D layer (transparent ground) cropped to that box and
// posts it as WebP, with the variant's one layout parameter (0..1) for the frame.
(async function () {
  const K = Kit, V = K.variant, D = K.D, FPS = window.PACK.fps || 30, SCALE = window.PACK.scale || 2 / 3;
  const post = async (path, body) => { for (let k = 0; ; k++) { try { return await fetch(path, { method: 'POST', body }); } catch (e) { if (k > 8) throw e; await new Promise(r => setTimeout(r, 300)); } } };
  try {
    const S = V.spec(), jobs = [], counts = [];
    const add = (a, b, ms, fps) => { const n = Math.max(2, Math.round(ms * (fps || FPS) / 1000)); counts.push([n, ms]); for (let j = 0; j < n; j++) jobs.push(a + (b - a) * j / n); };
    S.parts.forEach(p => add(p[0], p[1], p[2]));
    if (S.tail) add(S.tail[0], S.tail[1], S.tail[2], S.tail[3]);
    if (S.loop) add(S.loop[0], S.loop[1], S.loop[2], S.loop[3]);                 // the wait's loop: its last picture is its first
    if (S.end) add(S.end[0], S.end[1], S.end[2]);                     // iOS 7: what plays when the guest's first picture came
    const endT = S.end ? S.end[1] : S.loop ? S.loop[1] : S.tail ? S.tail[1] : S.parts[S.parts.length - 1][1]; jobs.push(endT);
    // a variant with a canvas of its own (iOS 7's 2D picture) has drawn it in frame(); the others draw the 3D layer
    const source = V.canvas || D.canvas;
    const render = t => { const ui = V.frame(t) || {}; if (!V.canvas) D.render(); return ui; };
    // the box: every 4th frame and the last, alpha above a small threshold, on a quarter-size copy
    const q = document.createElement('canvas'); q.width = K.W / 4; q.height = K.H / 4; const qg = q.getContext('2d', { willReadFrequently: true });
    let x0 = 1e9, y0 = 1e9, x1 = -1, y1 = -1;
    const sample = ids => { for (const i of ids) { render(jobs[i]); qg.clearRect(0, 0, q.width, q.height); qg.drawImage(source, 0, 0, q.width, q.height); const d = qg.getImageData(0, 0, q.width, q.height).data;
      for (let y = 0; y < q.height; y++) for (let x = 0; x < q.width; x++) if (d[(y * q.width + x) * 4 + 3] > 10) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; } } };
    const ids = []; if (!S.full) { for (let i = 0; i < jobs.length; i += 4) ids.push(i); ids.push(jobs.length - 1); sample(ids); }
    else { x0 = 0; y0 = 0; x1 = q.width - 1; y1 = q.height - 1; }     // the picture is the whole frame
    const M = 3, snap = v => Math.round(v / 3) * 3;
    let bx0 = Math.max(0, snap(x0 * 4 - M * 4)), by0 = Math.max(0, snap(y0 * 4 - M * 4)), bx1 = Math.min(K.W, snap((x1 + 1) * 4 + M * 4)), by1 = Math.min(K.H, snap((y1 + 1) * 4 + M * 4));
    bx0 = Math.floor(bx0 / 6) * 6; by0 = Math.floor(by0 / 6) * 6; bx1 = Math.ceil(bx1 / 6) * 6; by1 = Math.ceil(by1 / 6) * 6;     // even output sizes at 2/3
    const cw = bx1 - bx0, ch = by1 - by0, ow = Math.round(cw * SCALE), oh = Math.round(ch * SCALE);
    await post('/meta', JSON.stringify({ counts, rect: [bx0, by0, bx1, by1], out: [ow, oh], ring: S.ring, size: [K.W, K.H], frames: jobs.length }));
    const out = document.createElement('canvas'); out.width = ow; out.height = oh; const og = out.getContext('2d'); og.imageSmoothingQuality = 'high';
    const at = [];
    for (let i = 0; i < jobs.length; i++) {
      const ui = render(jobs[i]); if (V.track) at.push(V.track().slice()); og.clearRect(0, 0, ow, oh); og.drawImage(source, bx0, by0, cw, ch, 0, 0, ow, oh);
      const b = await new Promise(r => out.toBlob(r, 'image/png'));
      await post('/f/' + i + '/' + Math.round(255 * Math.max(0, Math.min(1, V.param ? V.param(ui) : 0))), b);
      // the opening: the display of the last picture (the way back closes onto the display of its first)
      if (S.hole && V.holeRect && i === (window.PACK.mode === 'back' ? 0 : jobs.length - 1)) await post('/hole', JSON.stringify(V.holeRect()));
    }
    if (V.track) await post('/track', JSON.stringify({ at, hooks: V.hooks() }));
    if (V.appleOnly) for (const [k, n] of [[0, 'green'], [1, 'red']]) { V.appleOnly(k); D.render(); const b = await new Promise(r => D.canvas.toBlob(r, 'image/png')); await post('/apple/' + n, b); }
    await post('/done', 'ok');
  } catch (e) { await post('/done', String(e.stack || e)); }
})();
