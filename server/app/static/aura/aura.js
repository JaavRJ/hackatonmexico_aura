/* AURA: nivel de visualización (estandar | grande | contraste), marca y selector. Sin dependencias. */
(function () {
  var de = document.documentElement, N = ["estandar", "grande", "contraste"], K = "aura.nivel";
  var q = new URLSearchParams(location.search).get("nivel"), g = null;
  try { g = localStorage.getItem(K); } catch (_) {}
  var def = matchMedia("(prefers-contrast: more)").matches ? "contraste" : "estandar";
  function set(n, save) {
    if (N.indexOf(n) < 0) n = def;
    de.setAttribute("data-nivel", n);
    if (save) { try { localStorage.setItem(K, n); } catch (_) {} }
    document.querySelectorAll(".niveles button").forEach(function (b) { b.setAttribute("aria-pressed", String(b.dataset.n === n)); });
  }
  set(N.indexOf(q) >= 0 ? q : g, false);
  var pay = de.getAttribute("data-app") !== "negocios";
  var MK = pay
    ? '<circle class="mk-f" cx="28" cy="28" r="26"/><circle class="mk-b" cx="28" cy="28" r="26"/>'
    : '<rect class="mk-f" x="3" y="3" width="50" height="50" rx="12"/><rect class="mk-b" x="3" y="3" width="50" height="50" rx="12"/>';
  var HALO = '<path class="mk-s" d="M16 36a16 16 0 0 1 24-20"/><path class="mk-s" d="M22 40a16 16 0 0 0 20-16"/><circle cx="28" cy="28" r="3.5" fill="none" class="mk-s"/>';
  document.addEventListener("DOMContentLoaded", function () {
    var h = document.createElement("header"); h.className = "marca";
    h.innerHTML = '<svg viewBox="0 0 56 56" aria-hidden="true">' + MK + HALO + '</svg><span><b>AURA</b> ' + (pay ? "Pay" : "Negocios") + "</span>";
    document.body.insertBefore(h, document.body.firstChild);
    var f = document.createElement("footer"); f.className = "niveles";
    f.innerHTML = '<p id="nv-t">Cómo quieres ver esta pantalla</p><div role="group" aria-labelledby="nv-t">' +
      '<button type="button" class="sec" data-n="estandar">Normal</button><button type="button" class="sec" data-n="grande">Letra grande</button>' +
      '<button type="button" class="sec" data-n="contraste">Alto contraste</button></div>';
    document.body.appendChild(f);
    f.addEventListener("click", function (e) { var b = e.target.closest("button"); if (b) set(b.dataset.n, true); });
    set(de.getAttribute("data-nivel"), false);
  });
})();
