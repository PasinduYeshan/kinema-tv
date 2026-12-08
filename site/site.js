/* Kinema for Android TV site: copy buttons and the latest version number. */
(function () {
  /* Copy buttons: copy the command next to them, or select it if the browser refuses. */
  document.querySelectorAll("[data-copy]").forEach(function (btn) {
    btn.addEventListener("click", function () {
      var code = btn.parentNode.querySelector("code");
      function done(label) {
        btn.textContent = label;
        setTimeout(function () { btn.textContent = "Copy"; }, 1600);
      }
      function fallback() {
        var range = document.createRange();
        range.selectNodeContents(code);
        var sel = window.getSelection();
        sel.removeAllRanges();
        sel.addRange(range);
        var ok = false;
        try { ok = document.execCommand("copy"); } catch (e) {}
        done(ok ? "Copied" : "Selected");
      }
      if (navigator.clipboard) {
        navigator.clipboard.writeText(code.textContent).then(function () { done("Copied"); }, fallback);
      } else {
        fallback();
      }
    });
  });

  /* Version: read the latest release name once, so the page never shows an old one.
     Without it the link still reads "Latest release". */
  var slots = document.querySelectorAll("[data-version]");
  if (!slots.length || !window.fetch) return;
  fetch("https://api.github.com/repos/PasinduYeshan/kinema-tv/releases/latest", { headers: { Accept: "application/vnd.github+json" } })
    .then(function (r) { return r.ok ? r.json() : null; })
    .then(function (rel) {
      var tag = rel && typeof rel.tag_name === "string" ? rel.tag_name : null;
      if (!tag || !/^v?\d+(\.\d+){1,3}$/.test(tag)) return;
      slots.forEach(function (el) { el.textContent = "Version " + tag.replace(/^v/, ""); });
    })
    .catch(function () {});
})();

/* Up-next sequence: steps through the frames; a press picks one and stops the tour. */
(function () {
  var seq = document.querySelector("[data-seq]");
  if (!seq) return;
  var frames = seq.querySelectorAll("[data-frame]");
  var tabs = seq.querySelectorAll('[role="tab"]');
  var STEP_MS = 5000;
  var i = 0, timer = null;
  var still = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  seq.style.setProperty("--step", STEP_MS / 1000 + "s");
  function show(n) {
    i = n;
    frames.forEach(function (f, k) { f.classList.toggle("on", k === n); });
    tabs.forEach(function (t, k) {
      t.setAttribute("aria-selected", k === n ? "true" : "false");
      t.tabIndex = k === n ? 0 : -1;
      var bar = t.querySelector(".bar i");
      if (bar) { bar.style.animation = "none"; void bar.offsetWidth; bar.style.animation = ""; }
    });
  }
  function stop() { clearInterval(timer); timer = null; seq.classList.remove("run"); }
  function start() {
    if (still || timer) return;
    seq.classList.add("run");
    timer = setInterval(function () { show((i + 1) % frames.length); }, STEP_MS);
  }
  tabs.forEach(function (t, k) {
    t.addEventListener("click", function () { stop(); show(k); });
    t.addEventListener("keydown", function (e) {
      var d = e.key === "ArrowDown" || e.key === "ArrowRight" ? 1 : e.key === "ArrowUp" || e.key === "ArrowLeft" ? -1 : 0;
      if (!d) return;
      e.preventDefault(); stop();
      var n = (i + d + tabs.length) % tabs.length;
      show(n); tabs[n].focus();
    });
  });
  show(0);
  /* Start the tour only when the sequence is on screen. */
  if ("IntersectionObserver" in window) {
    var seen = new IntersectionObserver(function (entries) {
      entries.forEach(function (e) { if (e.isIntersecting) { start(); seen.disconnect(); } });
    }, { threshold: 0.4 });
    seen.observe(seq);
  } else {
    start();
  }
})();

/* Guide: mark the guide being read in the side list. */
(function () {
  var links = document.querySelectorAll(".side a[href^='#']");
  if (!links.length || !("IntersectionObserver" in window)) return;
  var byId = {};
  links.forEach(function (a) { byId[a.getAttribute("href").slice(1)] = a; });
  function mark(id) {
    links.forEach(function (a) {
      var on = a === byId[id];
      a.classList.toggle("on", on);
      if (on) a.setAttribute("aria-current", "true"); else a.removeAttribute("aria-current");
    });
  }
  var seen = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) { if (e.isIntersecting) mark(e.target.id); });
  }, { rootMargin: "-30% 0px -60% 0px" });
  Object.keys(byId).forEach(function (id) {
    var el = document.getElementById(id);
    if (el) seen.observe(el);
  });
})();
