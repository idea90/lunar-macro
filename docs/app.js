// Lunar Macro site: a dim field of glyphs that lights up around your pointer (or your finger).
// Lit glyphs flicker and leave a fading trail; a click sends a ring of light out. When nobody's pointing,
// a slow light drifts across on its own so the page never looks dead.
(() => {
  const still = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const host = document.querySelector(".night"), cv = document.getElementById("matrix"), cx = cv.getContext("2d");
  const GLYPHS = "SHAKEREL<>~=+*-·:01◦".split("");
  const CELL = 20, RADIUS = 190, BG = "#070b18";
  const pick = () => GLYPHS[(Math.random() * GLYPHS.length) | 0];

  let cols = 0, rows = 0, glyph = [], heat = [], base = null, dpr = 1;
  function size() {
    dpr = devicePixelRatio || 1;
    const w = host.clientWidth, h = host.clientHeight;
    cv.width = w * dpr; cv.height = h * dpr;
    cols = Math.ceil(w / CELL); rows = Math.ceil(h / CELL);
    glyph = Array.from({ length: cols * rows }, pick);
    heat = new Float32Array(cols * rows);
    // the dim layer is drawn once; only lit cells are drawn each frame
    base = document.createElement("canvas"); base.width = cv.width; base.height = cv.height;
    const b = base.getContext("2d"); b.scale(dpr, dpr);
    b.fillStyle = BG; b.fillRect(0, 0, w, h);
    b.font = `13px ui-monospace, "JetBrains Mono", Menlo, monospace`; b.textAlign = "center"; b.textBaseline = "middle";
    b.fillStyle = "rgba(170, 182, 220, .09)";
    for (let i = 0; i < glyph.length; i++) b.fillText(glyph[i], (i % cols + .5) * CELL, ((i / cols | 0) + .5) * CELL);
  }
  size(); addEventListener("resize", size);

  if (still) { cx.drawImage(base, 0, 0); return; }

  let px = -1e4, py = -1e4, pointing = false, lastMove = 0;
  const rings = [];
  function at(e) { const r = host.getBoundingClientRect(); px = e.clientX - r.left; py = e.clientY - r.top; pointing = true; lastMove = performance.now(); }
  host.addEventListener("pointermove", at);
  host.addEventListener("pointerdown", e => { at(e); rings.push({ x: px, y: py, r: 0 }); });
  host.addEventListener("pointerleave", () => { pointing = false; });

  let last = 0;
  function frame(t) {
    const dt = Math.min(.05, (t - last) / 1000 || 0); last = t;
    const w = host.clientWidth, h = host.clientHeight;
    // idle: a soft light wanders through the field
    if (!pointing || t - lastMove > 4000) {
      px = w * (.55 + .3 * Math.sin(t / 3100)); py = h * (.5 + .3 * Math.sin(t / 2300 + 1));
    }
    for (const g of rings) g.r += 520 * dt;
    while (rings.length && rings[0].r > Math.hypot(w, h)) rings.shift();

    // heat up cells near the pointer and under the rings; everything cools down
    const c0 = Math.max(0, ((px - RADIUS) / CELL) | 0), c1 = Math.min(cols - 1, ((px + RADIUS) / CELL) | 0);
    const r0 = Math.max(0, ((py - RADIUS) / CELL) | 0), r1 = Math.min(rows - 1, ((py + RADIUS) / CELL) | 0);
    for (let i = 0; i < heat.length; i++) heat[i] = Math.max(0, heat[i] - dt * 1.4);
    for (let r = r0; r <= r1; r++) for (let c = c0; c <= c1; c++) {
      const d = Math.hypot((c + .5) * CELL - px, (r + .5) * CELL - py) / RADIUS;
      if (d < 1) { const i = r * cols + c; heat[i] = Math.max(heat[i], 1 - d * Math.sqrt(d)); }
    }
    for (const g of rings) {
      const fade = Math.max(0, 1 - g.r / 900);
      if (!fade) continue;
      const step = Math.max(.02, CELL / Math.max(g.r, 1));
      for (let a = 0; a < 6.2832; a += step) {
        const c = ((g.x + Math.cos(a) * g.r) / CELL) | 0, r = ((g.y + Math.sin(a) * g.r) / CELL) | 0;
        if (c >= 0 && c < cols && r >= 0 && r < rows) { const i = r * cols + c; heat[i] = Math.max(heat[i], .8 * fade); }
      }
    }

    cx.setTransform(1, 0, 0, 1, 0, 0); cx.drawImage(base, 0, 0); cx.scale(dpr, dpr);
    cx.font = `13px ui-monospace, "JetBrains Mono", Menlo, monospace`; cx.textAlign = "center"; cx.textBaseline = "middle";
    for (let i = 0; i < heat.length; i++) {
      const k = heat[i]; if (k < .03) continue;
      if (Math.random() < k * .25) glyph[i] = pick();          // lit glyphs flicker
      const x = (i % cols + .5) * CELL, y = ((i / cols | 0) + .5) * CELL;
      cx.fillStyle = BG; cx.fillRect(x - CELL / 2, y - CELL / 2, CELL, CELL);
      // cool silver at the edge, near-white with a cyan tint in the middle
      const l = 60 + 38 * k;
      cx.fillStyle = `hsla(${210 - 30 * k}, ${40 + 40 * k}%, ${l}%, ${.2 + .8 * k})`;
      cx.fillText(glyph[i], x, y);
    }
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);
})();
