// The landing page's demo: the bubble listens, then the words go into the field, as in the app
// after the second tap. It runs once on load and again on a tap of the bubble.
(function () {
  var demo = document.querySelector(".demo");
  if (!demo) return;
  var field = demo.querySelector(".field");
  var bubble = demo.querySelector(".bubble");
  var words = field.getAttribute("data-text").split(" ");
  var placeholder = field.getAttribute("data-placeholder");
  var still = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var timers = [];

  function later(ms, fn) { timers.push(setTimeout(fn, ms)); }

  function render(shown) {
    field.textContent = "";
    if (shown === 0) {
      var p = document.createElement("span");
      p.className = "placeholder";
      p.textContent = placeholder;
      field.appendChild(p);
    }
    words.forEach(function (w, i) {
      var s = document.createElement("span");
      s.className = "word" + (i < shown ? " in" : "");
      s.textContent = (i ? " " : "") + w;
      if (shown > 0) field.appendChild(s);
    });
    var c = document.createElement("span");
    c.className = "caret";
    field.appendChild(c);
  }

  function run() {
    timers.forEach(clearTimeout);
    timers = [];
    if (still) { demo.dataset.state = "done"; render(words.length); return; }
    demo.dataset.state = "idle";
    render(0);
    later(600, function () { demo.dataset.state = "listening"; });
    later(2600, function () {
      demo.dataset.state = "done";
      render(0);
      field.textContent = "";
      render(words.length);
      var spans = field.querySelectorAll(".word");
      spans.forEach(function (s) { s.classList.remove("in"); });
      spans.forEach(function (s, i) { later(60 * i, function () { s.classList.add("in"); }); });
    });
  }

  bubble.addEventListener("click", run);
  run();
})();
