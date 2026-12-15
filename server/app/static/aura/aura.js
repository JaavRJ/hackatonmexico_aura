/* AURA: nivel de visualización, marca y panel de ajustes con vista previa. Sin dependencias.
   Niveles: estandar | grande | contraste | simple (simple oculta lo marcado .opc). */
(function () {
  var de = document.documentElement, N = ["estandar", "grande", "contraste", "simple"], K = "aura.nivel";
  var INFO = {
    estandar: ["Normal", "Letra de 20 px y botones grandes."],
    grande: ["Letra grande", "Letra más grande y más espacio entre las cosas."],
    contraste: ["Alto contraste", "Blanco y negro puros, bordes marcados. Para ver mejor con mucha luz."],
    simple: ["Pantalla sencilla", "Solo lo necesario: una cosa a la vez, sin opciones extra."]
  };
  var q = new URLSearchParams(location.search).get("nivel"), g = null;
  try { g = localStorage.getItem(K); } catch (_) {}
  var def = matchMedia("(prefers-contrast: more)").matches ? "contraste" : "estandar";
  function set(n, save) {
    if (N.indexOf(n) < 0) n = def;
    de.setAttribute("data-nivel", n);
    if (save) { try { localStorage.setItem(K, n); } catch (_) {} }
  }
  set(N.indexOf(q) >= 0 ? q : g, false);
  function app() { return de.getAttribute("data-app") === "negocios" ? "negocios" : "pay"; }
  function marca() {
    var pay = app() === "pay";
    var mk = pay ? '<circle class="mk-f" cx="28" cy="28" r="26"/><circle class="mk-b" cx="28" cy="28" r="26"/>'
      : '<rect class="mk-f" x="3" y="3" width="50" height="50" rx="12"/><rect class="mk-b" x="3" y="3" width="50" height="50" rx="12"/>';
    var halo = '<path class="mk-s" d="M16 36a16 16 0 0 1 24-20"/><path class="mk-s" d="M22 40a16 16 0 0 0 20-16"/><circle cx="28" cy="28" r="3.5" class="mk-s"/>';
    return '<svg viewBox="0 0 56 56" aria-hidden="true">' + mk + halo + '</svg><span><b>AURA</b> ' + (pay ? "Pay" : "Negocios") + "</span>";
  }
  function abrir() {
    var actual = de.getAttribute("data-nivel"), sel = actual;
    var d = document.createElement("dialog"); d.className = "aj"; d.setAttribute("aria-labelledby", "aj-t");
    var ops = N.map(function (n) {
      return '<label class="op"><input type="radio" name="aj-n" value="' + n + '"' + (n === actual ? " checked" : "") + '><div><b>' + INFO[n][0] + "</b><span>" + INFO[n][1] + "</span></div></label>";
    }).join("");
    d.innerHTML = '<div class="aj-in"><h2 id="aj-t">Cómo quieres ver AURA</h2><fieldset><legend class="muted">Elige una opción</legend>' + ops + "</fieldset>" +
      '<div class="pv-w"><p>Así se verá</p><div class="pv" data-app="' + app() + '" data-nivel="' + actual + '" aria-hidden="true">' +
      '<p style="margin:0 0 8px;font-weight:700;font-size:1.3em">Cobrar</p><span class="fake">Monto a cobrar ($)</span><span class="fake opc" style="margin-top:8px">Concepto (opcional)</span>' +
      '<button type="button" tabindex="-1">Cobrar</button><p class="muted opc" style="margin:8px 0 0">Escanea con tu app del banco.</p>' +
      '<div id="pagado"><span class="grande" style="font-size:1.8em">&#10003; ¡Pagado!</span></div></div></div>' +
      '<div class="aj-bt"><button type="button" id="aj-ok">Listo</button><button type="button" class="sec" id="aj-no">Cancelar</button></div></div>';
    document.body.appendChild(d);
    d.addEventListener("change", function (e) { sel = e.target.value; d.querySelector(".pv").setAttribute("data-nivel", sel); });
    d.querySelector("#aj-ok").onclick = function () { set(sel, true); d.close(); };
    d.querySelector("#aj-no").onclick = function () { d.close(); };
    d.addEventListener("close", function () { d.remove(); });
    d.showModal();
  }
  window.AuraAjustes = { abrir: abrir, set: function (n) { set(n, false); }, marca: marca };
  document.addEventListener("DOMContentLoaded", function () {
    if (de.hasAttribute("data-manual")) return;
    var h = document.createElement("header"); h.className = "marca"; h.innerHTML = marca();
    document.body.insertBefore(h, document.body.firstChild);
    var f = document.createElement("footer"); f.className = "niveles";
    f.innerHTML = '<button type="button" class="sec" id="aj-abrir">&#9881;&#65039; Ajustes de pantalla</button>';
    document.body.appendChild(f);
    f.querySelector("button").onclick = abrir;
  });
})();
