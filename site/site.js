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
