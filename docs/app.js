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

// ---- The night is interactive: your pointer is the fishing line, the sea ripples, SHAKE pops up to be tapped,
// and the moon sinks a little as you scroll.
(() => {
  if (matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  const night = document.querySelector(".night"), moon = document.querySelector(".moon");
  const cv = document.createElement("canvas"); cv.className = "line-layer"; cv.setAttribute("aria-hidden", "true");
  night.appendChild(cv);
  const cx = cv.getContext("2d");
  const r = () => devicePixelRatio || 1;
  function size() { cv.width = night.clientWidth * r(); cv.height = night.clientHeight * r(); }
  size(); addEventListener("resize", size);

  // pointer = bobber target; the bobber follows with a little lag so the line swings
  let tx = night.clientWidth * .62, ty = night.clientHeight * .78, bx = tx, by = ty, vx = 0, vy = 0, active = false;
  const ripples = [];
  const horizon = () => night.clientHeight * .71;
  function setPointer(e) {
    const b = night.getBoundingClientRect();
    tx = e.clientX - b.left; ty = e.clientY - b.top; active = true;
  }
  night.addEventListener("pointermove", setPointer);
  night.addEventListener("pointerdown", e => {
    setPointer(e);
    if (ty > horizon()) for (let i = 0; i < 3; i++) ripples.push({ x: tx, y: ty, r: 2 + i * 7, a: .7 - i * .15 });
  });
  night.addEventListener("pointerleave", () => { active = false; });

  // a SHAKE ring that shows up now and then in the sky; tap it to count a shake
  const shake = document.createElement("button");
  shake.className = "shake-pop"; shake.type = "button"; shake.textContent = "SHAKE"; shake.setAttribute("aria-label", "Tap SHAKE");
  const count = document.createElement("div"); count.className = "shake-count"; count.hidden = true;
  night.append(shake, count);
  let shakes = 0, shakeTimer = 0;
  function popShake() {
    const w = night.clientWidth, h = horizon();
    shake.style.left = (w * (.08 + Math.random() * .8)) + "px";
    shake.style.top = (h * (.25 + Math.random() * .55)) + "px";
    shake.classList.remove("gone"); shake.classList.add("show");
    clearTimeout(shakeTimer); shakeTimer = setTimeout(() => shake.classList.remove("show"), 2600);
  }
  shake.addEventListener("click", e => {
    e.stopPropagation();
    shakes++; count.hidden = false; count.textContent = `Shakes: ${shakes}`;
    shake.classList.remove("show"); shake.classList.add("gone");
  });
  setTimeout(function loop() { popShake(); setTimeout(loop, 5500 + Math.random() * 4000); }, 2500);

  // the moon sinks a little as you scroll
  addEventListener("scroll", () => {
    const y = Math.min(scrollY, night.clientHeight);
    moon.style.transform = `translateY(${y * .25}px)`;
  }, { passive: true });

  let last = 0;
  function frame(t) {
    const dt = Math.min(.05, (t - last) / 1000 || 0); last = t;
    const k = r(), w = cv.width, hzn = horizon();
    // spring the bobber towards the pointer (or let it drift on the water when idle)
    const gx = active ? tx : night.clientWidth * .62 + Math.sin(t / 1800) * 30;
    let gy = active ? ty : hzn + 40;
    const onWater = gy > hzn;
    if (onWater) gy += Math.sin(t / 420) * 2.5;
    vx += (gx - bx) * 18 * dt; vy += (gy - by) * 18 * dt; vx *= .86; vy *= .86; bx += vx; by += vy;
    if (onWater && Math.random() < dt * 1.2) ripples.push({ x: bx, y: by + 6, r: 3, a: .45 });

    cx.clearRect(0, 0, w, cv.height);
    cx.save(); cx.scale(k, k);
    // the line: from a rod tip above the top edge, sagging towards the bobber
    const rx = night.clientWidth * .18, ry = -40;
    const mx = (rx + bx) / 2 + vx * 3, my = Math.max(ry, by) + 60 + Math.abs(vx) * 2;
    cx.strokeStyle = "rgba(232,234,243,.55)"; cx.lineWidth = 1;
    cx.beginPath(); cx.moveTo(rx, ry); cx.quadraticCurveTo(mx, my, bx, by - 8); cx.stroke();
    // bobber: white top, red bottom
    cx.fillStyle = "#e8eaf3"; cx.beginPath(); cx.arc(bx, by - 4, 5, Math.PI, 0); cx.fill();
    cx.fillStyle = "#d65a5a"; cx.beginPath(); cx.arc(bx, by - 4, 5, 0, Math.PI); cx.fill();
    // ripples on the water, squashed for perspective
    for (let i = ripples.length - 1; i >= 0; i--) {
      const p = ripples[i]; p.r += 38 * dt; p.a -= .5 * dt;
      if (p.a <= 0) { ripples.splice(i, 1); continue; }
      cx.strokeStyle = `rgba(232,234,243,${p.a})`;
      cx.beginPath(); cx.ellipse(p.x, p.y, p.r, p.r * .28, 0, 0, 6.283); cx.stroke();
    }
    cx.restore();
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);
})();
