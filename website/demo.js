// The landing page's demo, with the app's own bubble: the same flat amber disc, flame, level
// bars, sparks, fuse, tick and burst, drawn from the numbers in app/.../bubble/Fire.kt and
// BubbleView.kt. Keep the two in step when the bubble's look changes.
// At rest the flame; a tap listens (bars, sparks rising with the voice), then the flame burns
// while the fuse runs, then the tick and the burst as the words go into the field.
(function () {
  var demo = document.querySelector(".demo");
  if (!demo) return;
  var field = demo.querySelector(".field");
  var button = demo.querySelector(".bubble");
  var canvas = button.querySelector("canvas");
  var ctx = canvas.getContext("2d");
  var words = field.getAttribute("data-text").split(" ");
  var placeholder = field.getAttribute("data-placeholder");
  var still = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  var AMBER = "#ffb020", SPARK = "#ffd58a", INK = "#0a0a0a";
  var AMBER_RGB = [255, 176, 32], EMBER_RGB = [217, 72, 15];
  var DISC = 0.7, FUSE_RADIUS = 1.2, HEADROOM = 0.7;
  var FUSE_LAP_MS = 1100, BURST_MS = 320, ENTER_MS = 200;
  var FUSE_TAIL = [0.85, 0.55, 0.32, 0.16], FUSE_SEGMENT = 0.3;
  var BAR_PROFILE = [0.75, 1, 0.75], BAR_SPEED = [2.6, 3.2, 2.2];

  var LISTEN_MS = 2600, WORK_MS = 1100, DONE_MS = 900;

  // The bubble view is SIZE square (the button's width in CSS); the canvas reaches HEADROOM
  // above it for the sparks.
  var SIZE = button.offsetWidth || 80, HEAD = SIZE * HEADROOM;
  var cx = SIZE / 2, cy = HEAD + SIZE / 2, r = SIZE / 2 * DISC, fuseWidth = SIZE * 0.034;

  var visual = "idle", enteredAt = 0, level = 0, sparks = [], pending = 0, lastFrame = 0;
  var timers = [], frame = null;

  function setup() {
    var dpr = window.devicePixelRatio || 1;
    canvas.width = SIZE * dpr;
    canvas.height = (SIZE + HEAD) * dpr;
    canvas.style.width = SIZE + "px";
    canvas.style.height = SIZE + HEAD + "px";
    canvas.style.top = -HEAD + "px";
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  function mix(a, b, t) {
    t = Math.max(0, Math.min(1, t));
    return "rgb(" + [0, 1, 2].map(function (i) { return Math.round(a[i] * (1 - t) + b[i] * t); }).join(",") + ")";
  }
  function easeOut(t) { t = Math.max(0, Math.min(1, t)); return 1 - Math.pow(1 - t, 3); }

  // Fire.flame: the outer flame in ink, the inner tongue cut back out in amber.
  function flamePath(inner, tip, sway) {
    var scale = inner ? 0.5 : 1;
    var base = cy + r * 0.2 + (inner ? r * 0.06 : 0);
    var rb = r * 0.22 * scale;
    var h = r * 0.62 * scale * tip;
    var tipY = base - h, tipX = cx + sway * r * scale;
    var p = Math.max(0, Math.min(1, (h - rb) / (rb * 0.7)));
    var c1x = rb * (0.552 * (1 - p) + 0.18 * p);
    var c1y = tipY + p * h * 0.28;
    var c2y = base - rb * 0.552 - p * (h - rb) * 0.3;
    ctx.beginPath();
    ctx.moveTo(tipX, tipY);
    ctx.bezierCurveTo(tipX + c1x, c1y, cx + rb, c2y, cx + rb, base);
    ctx.arc(cx, base, rb, 0, Math.PI, false);
    ctx.bezierCurveTo(cx - rb, c2y, tipX - c1x, c1y, tipX, tipY);
    ctx.closePath();
  }

  function flicker(ms, phase) {
    var t = ms / 1000;
    return [1 + 0.11 * Math.sin(t * 9.1 + phase) + 0.06 * Math.sin(t * 15.7 + 1.3 + phase),
            0.07 * Math.sin(t * 5.3 + phase) + 0.035 * Math.sin(t * 12.9 + 0.7)];
  }

  function drawFlame(alpha, burningMs) {
    var o = burningMs > 0 ? flicker(burningMs, 0) : [1, 0];
    var i = burningMs > 0 ? flicker(burningMs, 2.1) : [1, 0];
    ctx.globalAlpha = alpha;
    ctx.fillStyle = INK;
    flamePath(false, o[0], o[1]);
    ctx.fill();
    ctx.fillStyle = AMBER;
    flamePath(true, i[0], i[1]);
    ctx.fill();
    ctx.globalAlpha = 1;
  }

  function drawBars(alpha, elapsed) {
    ctx.globalAlpha = alpha;
    ctx.strokeStyle = INK;
    ctx.lineWidth = r * 0.14;
    ctx.lineCap = "round";
    for (var i = 0; i < 3; i++) {
      var wobble = 0.6 + 0.4 * Math.sin(elapsed / 1000 * BAR_SPEED[i] * 2 * Math.PI + i);
      var height = r * (0.16 + 0.8 * BAR_PROFILE[i]) * level * wobble;
      var x = cx + (i - 1) * r * 0.28;
      ctx.beginPath();
      ctx.moveTo(x, cy - height / 2);
      ctx.lineTo(x, cy + height / 2);
      ctx.stroke();
    }
    ctx.globalAlpha = 1;
  }

  function drawFuse(elapsed) {
    var fr = r * FUSE_RADIUS, alpha = Math.min(1, elapsed / ENTER_MS);
    var head = -Math.PI / 2 + (elapsed / FUSE_LAP_MS) * 2 * Math.PI;
    ctx.strokeStyle = AMBER;
    ctx.lineWidth = fuseWidth;
    ctx.lineCap = "butt";
    FUSE_TAIL.forEach(function (a, i) {
      ctx.globalAlpha = alpha * a;
      ctx.beginPath();
      ctx.arc(cx, cy, fr, head - FUSE_SEGMENT * (i + 1), head - FUSE_SEGMENT * i);
      ctx.stroke();
    });
    ctx.globalAlpha = alpha;
    ctx.fillStyle = SPARK;
    ctx.beginPath();
    ctx.arc(cx + Math.cos(head) * fr, cy + Math.sin(head) * fr, fuseWidth * 1.1, 0, 2 * Math.PI);
    ctx.fill();
    ctx.globalAlpha = 1;
  }

  function drawCheck(progress) {
    var pts = [[cx - r * 0.3, cy + r * 0.02], [cx - r * 0.07, cy + r * 0.25], [cx + r * 0.33, cy - r * 0.2]];
    var l1 = Math.hypot(pts[1][0] - pts[0][0], pts[1][1] - pts[0][1]);
    var l2 = Math.hypot(pts[2][0] - pts[1][0], pts[2][1] - pts[1][1]);
    var d = (l1 + l2) * progress;
    ctx.strokeStyle = INK;
    ctx.lineWidth = r * 0.11;
    ctx.lineCap = "round";
    ctx.lineJoin = "round";
    ctx.beginPath();
    ctx.moveTo(pts[0][0], pts[0][1]);
    if (d <= l1) {
      ctx.lineTo(pts[0][0] + (pts[1][0] - pts[0][0]) * d / l1, pts[0][1] + (pts[1][1] - pts[0][1]) * d / l1);
    } else {
      ctx.lineTo(pts[1][0], pts[1][1]);
      var e = (d - l1) / l2;
      ctx.lineTo(pts[1][0] + (pts[2][0] - pts[1][0]) * e, pts[1][1] + (pts[2][1] - pts[1][1]) * e);
    }
    if (progress > 0) ctx.stroke();
  }

  function drawBurst(elapsed) {
    if (elapsed >= BURST_MS) return;
    var u = elapsed / BURST_MS;
    ctx.strokeStyle = SPARK;
    ctx.lineWidth = fuseWidth * 0.9;
    ctx.lineCap = "round";
    ctx.globalAlpha = 1 - u;
    var d1 = r * (1.06 + 0.3 * easeOut(u)), d2 = d1 + r * 0.2 * (1 - u);
    for (var i = 0; i < 8; i++) {
      var a = i * Math.PI / 4 + Math.PI / 8, dx = Math.cos(a), dy = Math.sin(a);
      ctx.beginPath();
      ctx.moveTo(cx + dx * d1, cy + dy * d1);
      ctx.lineTo(cx + dx * d2, cy + dy * d2);
      ctx.stroke();
    }
    ctx.globalAlpha = 1;
  }

  // SparkField: while listening, as many sparks and as high as the voice is loud.
  function emit(now) {
    var a = -Math.PI / 2 + (Math.random() - 0.5) * 1.5;
    sparks.push({
      x0: cx + Math.cos(a) * r * 0.9, y0: cy + Math.sin(a) * r * 0.9,
      rise: Math.min(SIZE * 0.68, SIZE * (0.22 + 0.4 * level) * (0.75 + 0.5 * Math.random())),
      drift: Math.cos(a) * SIZE * 0.08, phase: Math.random() * 2 * Math.PI,
      born: now, life: 480 + Math.random() * 320, r0: SIZE * (0.028 + 0.012 * Math.random()),
    });
    if (sparks.length > 12) sparks.shift();
  }

  function drawSparks(now) {
    ctx.lineCap = "round";
    sparks = sparks.filter(function (s) {
      var u = (now - s.born) / s.life;
      if (u >= 1) return false;
      var y = s.y0 - s.rise * (1 - (1 - u) * (1 - u));
      var x = s.x0 + s.drift * u + Math.sin(u * 2 * Math.PI + s.phase) * SIZE * 0.012;
      ctx.globalAlpha = 1 - u * u;
      ctx.strokeStyle = mix(AMBER_RGB, EMBER_RGB, u * 1.2);
      ctx.lineWidth = s.r0 * (1 - u * 0.5);
      ctx.beginPath();
      ctx.moveTo(x, y);
      ctx.lineTo(x, y + s.r0 * (0.6 + 2.4 * (1 - u)));
      ctx.stroke();
      return true;
    });
    ctx.globalAlpha = 1;
  }

  // A made-up voice: words and short pauses, so the bars and sparks rise and fall as with speech.
  function voice(ms) {
    var t = ms / 1000;
    var syllables = Math.abs(Math.sin(t * 7.3)) * (0.6 + 0.4 * Math.sin(t * 2.9 + 1));
    var pause = Math.sin(t * 1.7 + 0.4) > -0.55 ? 1 : 0.05;
    return Math.max(0, Math.min(1, 0.15 + 0.85 * syllables)) * pause;
  }

  function draw(now) {
    var elapsed = now - enteredAt;
    var dt = lastFrame ? Math.min(64, now - lastFrame) : 16;
    lastFrame = now;
    var target = visual === "listening" ? voice(elapsed) : 0;
    // The meter rises fast and falls slower, like the app's.
    level += (target - level) * (1 - Math.exp(-dt / (target > level ? 40 : 140)));

    ctx.clearRect(0, 0, SIZE, SIZE + HEAD);
    if (visual === "listening") {
      pending += Math.pow(level, 1.4) * 11 * dt / 1000;
      while (pending >= 1) { pending -= 1; emit(now); }
    }
    drawSparks(now);

    ctx.fillStyle = AMBER;
    ctx.beginPath();
    ctx.arc(cx, cy, r, 0, 2 * Math.PI);
    ctx.fill();

    var enter = Math.min(1, elapsed / ENTER_MS);
    if (visual === "idle") drawFlame(enter, 0);
    else if (visual === "listening") drawBars(enter, elapsed);
    else if (visual === "transcribing") { drawFuse(elapsed); drawFlame(enter, elapsed); }
    else if (visual === "done") { drawBurst(elapsed); drawCheck(Math.max(0, Math.min(1, (elapsed - 40) / 240))); }

    var moving = visual !== "idle" || elapsed < ENTER_MS || sparks.length || level > 0.01;
    frame = moving && !still ? requestAnimationFrame(draw) : null;
  }

  function show(next) {
    visual = next;
    enteredAt = performance.now();
    if (!frame) { lastFrame = 0; frame = requestAnimationFrame(draw); }
  }

  function render(shown, fade) {
    field.textContent = "";
    if (shown === 0) {
      var p = document.createElement("span");
      p.className = "placeholder";
      p.textContent = placeholder;
      field.appendChild(p);
    }
    for (var i = 0; i < shown; i++) {
      var s = document.createElement("span");
      s.className = "word" + (fade ? "" : " in");
      s.textContent = (i ? " " : "") + words[i];
      field.appendChild(s);
    }
    var c = document.createElement("span");
    c.className = "caret";
    field.appendChild(c);
    if (fade) {
      field.querySelectorAll(".word").forEach(function (w, i) {
        later(60 * i, function () { w.classList.add("in"); });
      });
    }
  }

  function later(ms, fn) { timers.push(setTimeout(fn, ms)); }

  function run() {
    timers.forEach(clearTimeout);
    timers = [];
    if (still) { render(words.length, false); show("idle"); return; }
    render(0, false);
    sparks = [];
    show("listening");
    later(LISTEN_MS, function () { show("transcribing"); });
    later(LISTEN_MS + WORK_MS, function () { show("done"); render(words.length, true); });
    later(LISTEN_MS + WORK_MS + DONE_MS, function () { show("idle"); });
  }

  setup();
  // "#frame=listening,1200" draws that one moment and stops: for checking the look by screenshot.
  var probe = /frame=(\w+),(\d+)/.exec(location.hash);
  if (probe) {
    var at = +probe[2];
    visual = probe[1];
    enteredAt = 0;
    render(visual === "done" ? words.length : 0, false);
    for (var ms = 0; ms <= at; ms += 16) { still = true; draw(ms); }
    return;
  }
  render(0, false);
  show("idle");
  button.addEventListener("click", run);
  if (!still) later(900, run);
  else render(words.length, false);
})();
