// Lunar Macro site: twinkling stars, and a tiny reel where the bar chases the fish with short presses.
(() => {
  const still = matchMedia("(prefers-reduced-motion: reduce)").matches;

  // ---- stars
  const sc = document.getElementById("stars"), sx = sc.getContext("2d");
  let stars = [];
  function sizeStars() {
    const r = devicePixelRatio || 1;
    sc.width = sc.clientWidth * r; sc.height = sc.clientHeight * r;
    let seed = 7; const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
    stars = Array.from({ length: Math.round(sc.clientWidth * sc.clientHeight / 2600) }, () => ({
      x: rnd() * sc.width, y: rnd() * sc.height * .7 * rnd(), r: (rnd() < .08 ? 1.6 : .8) * r, p: rnd() * 6.28, s: .4 + rnd()
    }));
  }
  // moonlight on the sea: uneven strokes under the moon, drifting like small waves
  let glints = [];
  function makeGlints() {
    let seed = 11; const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
    glints = Array.from({ length: 70 }, () => ({ d: rnd(), w: .3 + rnd(), p: rnd() * 6.28, s: .5 + rnd() }));
  }
  function drawSea(t) {
    const r = devicePixelRatio || 1, horizon = sc.height * .71;
    const moon = document.querySelector(".moon").getBoundingClientRect(), box = sc.getBoundingClientRect();
    const mx = (moon.left + moon.width / 2 - box.left) * r;
    for (const g of glints) {
      const y = horizon + 6 * r + g.d * (sc.height - horizon) * .95;
      const spread = (14 + g.d * 120) * r;                       // wider further down, like perspective
      const wob = still ? 0 : Math.sin(g.p + t / 700 * g.s) * 10 * r;
      const len = (10 + g.w * 46) * r * (1 - g.d * .3);
      const a = (.55 - g.d * .45) * (still ? .8 : .6 + .4 * Math.sin(g.p * 3 + t / 500));
      sx.fillStyle = `rgba(232,234,243,${Math.max(0, a)})`;
      sx.fillRect(mx + (g.w - .65) * spread + wob - len / 2, y, len, 2 * r);
    }
  }
  function drawStars(t) {
    sx.clearRect(0, 0, sc.width, sc.height);
    drawSea(t);
    for (const s of stars) {
      if (s.y > sc.height * .69) continue;
      const a = still ? .7 : .45 + .4 * Math.sin(s.p + t / 900 * s.s);
      sx.fillStyle = `rgba(232,234,243,${a})`;
      sx.beginPath(); sx.arc(s.x, s.y, s.r, 0, 6.283); sx.fill();
    }
  }

  // ---- the reel: track, a bar the "player" pushes right by holding, a fish that wanders
  const rc = document.getElementById("reel"), rx = rc.getContext("2d");
  const W = rc.width, H = rc.height, prog = document.getElementById("prog");
  const caught = document.getElementById("caught"), fishName = document.getElementById("fishname");
  const names = ["Bumpy Snailfish", "Pelagic Cod", "Gulper Eel", "Moray Eel", "Giant Grouper", "Sixgill Shark"];
  const x0 = 40, x1 = W - 40, barW = 0.2;            // fractions of the track
  let bar = .5, vel = 0, fish = .5, fishTarget = .5, fishWait = 0, hold = false, pulse = 0, progress = .15, n = 0;
  const AH = .9, AR = 1.05;                           // bar accel when holding / letting go (track widths per s^2)

  function step(dt) {
    // the fish darts to a new spot now and then
    fishWait -= dt;
    if (fishWait <= 0) { fishTarget = .08 + Math.random() * .84; fishWait = .6 + Math.random() * 1.6; }
    fish += (fishTarget - fish) * Math.min(1, dt * 2.2);
    // the controller: predict where the bar will stop, then press in short pulses (like the app's pulse mode)
    const stop = vel * Math.abs(vel) / (2 * (vel > 0 ? AR : AH));
    const e = fish - (bar + stop);
    const duty = Math.max(0, Math.min(1, (14 * e - 4 * vel + AR) / (AH + AR)));
    pulse += dt * 9; if (pulse > 1) pulse -= 1;
    hold = Math.abs(e) > .12 ? e > 0 : pulse < duty;
    vel += (hold ? AH : -AR) * dt; bar += vel * dt;
    const lo = barW / 2, hi = 1 - barW / 2;
    if (bar < lo) { bar = lo; vel = 0; } if (bar > hi) { bar = hi; vel = 0; }
    // progress fills while the fish is inside the bar
    const inside = Math.abs(fish - bar) < barW / 2;
    progress += (inside ? .11 : -.07) * dt;
    if (progress >= 1) {
      progress = .15; fishName.textContent = names[n++ % names.length];
      caught.classList.add("show"); setTimeout(() => caught.classList.remove("show"), 2200);
    }
    progress = Math.max(0, progress);
  }

  function drawReel() {
    rx.clearRect(0, 0, W, H);
    const y = H * .55, th = 46, tw = x1 - x0;
    rx.fillStyle = "rgba(20, 24, 30, .78)"; rx.beginPath(); rx.roundRect(x0, y - th / 2, tw, th, 8); rx.fill();
    // track-end arrows
    rx.fillStyle = "#8a4b4b";
    rx.beginPath(); rx.moveTo(x0 - 18, y - 8); rx.lineTo(x0 - 6, y); rx.lineTo(x0 - 18, y + 8); rx.fill();
    rx.beginPath(); rx.moveTo(x1 + 18, y - 8); rx.lineTo(x1 + 6, y); rx.lineTo(x1 + 18, y + 8); rx.fill();
    // the bar
    const bx = x0 + (bar - barW / 2) * tw, bw = barW * tw;
    rx.fillStyle = hold ? "#f5f6fb" : "#e1e4ee"; rx.beginPath(); rx.roundRect(bx, y - th / 2 + 3, bw, th - 6, 6); rx.fill();
    rx.fillStyle = "#9aa0b4"; rx.font = "600 24px Inter, sans-serif"; rx.textBaseline = "middle";
    rx.fillText("←", bx + 10, y + 1); rx.fillText("→", bx + bw - 34, y + 1);
    // the fish line and its fish icon
    const fx = x0 + fish * tw;
    rx.fillStyle = "#111"; rx.fillRect(fx - 3, y - th / 2 - 14, 6, th + 28);
    rx.fillStyle = "#f2f3f7"; rx.beginPath(); rx.ellipse(fx, y - th / 2 - 34, 16, 9, -.4, 0, 6.283); rx.fill();
    rx.beginPath(); rx.moveTo(fx - 12, y - th / 2 - 30); rx.lineTo(fx - 26, y - th / 2 - 20); rx.lineTo(fx - 22, y - th / 2 - 38); rx.fill();
    prog.style.width = (progress * 100).toFixed(1) + "%";
  }

  let last = 0;
  function frame(t) {
    const dt = Math.min(.05, (t - last) / 1000 || 0); last = t;
    drawStars(t);
    if (!still) step(dt);
    drawReel();
    if (!still) requestAnimationFrame(frame);
  }
  sizeStars(); makeGlints(); addEventListener("resize", sizeStars);
  requestAnimationFrame(frame);
})();
