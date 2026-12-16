/* Generador QR (modo byte, corrección L, versiones 1-25). Sin dependencias.
   qrMatrix(texto[, opts]) -> array de filas de booleanos (true = módulo oscuro).
   opts.version (1-25) y opts.mask (0-7) fuerzan versión y máscara; sirven para pruebas. */
(function (g) {
  // Grupos de bloques [cantidad, codewords totales, codewords de datos] por versión, corrección L.
  var RS_L = [
    [[1, 26, 19]], [[1, 44, 34]], [[1, 70, 55]], [[1, 100, 80]], [[1, 134, 108]],
    [[2, 86, 68]], [[2, 98, 78]], [[2, 121, 97]], [[2, 146, 116]],
    [[2, 86, 68], [2, 87, 69]], [[4, 101, 81]], [[2, 116, 92], [2, 117, 93]], [[4, 133, 107]],
    [[3, 145, 115], [1, 146, 116]], [[5, 109, 87], [1, 110, 88]], [[5, 122, 98], [1, 123, 99]],
    [[1, 135, 107], [5, 136, 108]], [[5, 150, 120], [1, 151, 121]], [[3, 141, 113], [4, 142, 114]],
    [[3, 135, 107], [5, 136, 108]], [[4, 144, 116], [4, 145, 117]], [[2, 139, 111], [7, 140, 112]],
    [[4, 151, 121], [5, 152, 122]], [[6, 147, 117], [4, 148, 118]], [[8, 132, 106], [4, 133, 107]]
  ];
  // Posiciones de los patrones de alineación por versión.
  var ALIGN = [
    [], [6, 18], [6, 22], [6, 26], [6, 30], [6, 34], [6, 22, 38], [6, 24, 42], [6, 26, 46], [6, 28, 50],
    [6, 30, 54], [6, 32, 58], [6, 34, 62], [6, 26, 46, 66], [6, 26, 48, 70], [6, 26, 50, 74],
    [6, 30, 54, 78], [6, 30, 56, 82], [6, 30, 58, 86], [6, 34, 62, 90], [6, 28, 50, 72, 94],
    [6, 26, 50, 74, 98], [6, 30, 54, 78, 102], [6, 28, 54, 80, 106], [6, 32, 58, 84, 110]
  ];

  // Campo de Galois GF(256), polinomio 0x11d.
  var EXP = [], LOG = [], x = 1, i;
  for (i = 0; i < 255; i++) { EXP[i] = x; LOG[x] = i; x <<= 1; if (x & 256) x ^= 0x11d; }
  for (i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
  function mul(a, b) { return a && b ? EXP[LOG[a] + LOG[b]] : 0; }

  // Coeficientes del polinomio generador de grado n (sin el 1 de mayor grado).
  function rsDivisor(n) {
    var p = [1], k, j;
    for (k = 0; k < n; k++) {
      var q = new Array(p.length + 1).fill(0);
      for (j = 0; j < p.length; j++) { q[j] ^= p[j]; q[j + 1] ^= mul(p[j], EXP[k]); }
      p = q;
    }
    return p.slice(1);
  }
  function rsRemainder(data, gen) {
    var r = new Array(gen.length).fill(0), i, j;
    for (i = 0; i < data.length; i++) {
      var f = data[i] ^ r.shift(); r.push(0);
      for (j = 0; j < gen.length; j++) r[j] ^= mul(gen[j], f);
    }
    return r;
  }

  function utf8(s) { return Array.prototype.slice.call(new TextEncoder().encode(s)); }
  function dataCodewords(v) {
    return RS_L[v - 1].reduce(function (s, g) { return s + g[0] * g[2]; }, 0);
  }
  function countBits(v) { return v <= 9 ? 8 : 16; }

  // Versión más pequeña que cabe el texto en modo byte.
  function pickVersion(len) {
    for (var v = 1; v <= 25; v++) if (4 + countBits(v) + 8 * len <= dataCodewords(v) * 8) return v;
    throw new Error("QR demasiado largo");
  }

  // Codewords de datos (con relleno), divididos en bloques, con corrección de error, intercalados.
  function codewords(bytes, v) {
    var cap = dataCodewords(v) * 8, bits = [], k, j, val;
    function put(val, len) { for (var b = len - 1; b >= 0; b--) bits.push((val >>> b) & 1); }
    put(4, 4);
    put(bytes.length, countBits(v));
    bytes.forEach(function (b) { put(b, 8); });
    if (bits.length > cap) throw new Error("QR demasiado largo");
    put(0, Math.min(4, cap - bits.length));
    while (bits.length % 8) bits.push(0);
    var cw = [];
    for (k = 0; k < bits.length; k += 8) {
      val = 0; for (j = 0; j < 8; j++) val = val * 2 + bits[k + j];
      cw.push(val);
    }
    for (k = 0; cw.length < cap / 8; k++) cw.push(k % 2 ? 0x11 : 0xec);

    var blocks = [];
    RS_L[v - 1].forEach(function (g) {
      for (k = 0; k < g[0]; k++) blocks.push({ t: g[1], d: g[2] });
    });
    var pos = 0, datas = [], ecs = [], cache = {};
    blocks.forEach(function (b) {
      var d = cw.slice(pos, pos + b.d), n = b.t - b.d;
      pos += b.d;
      if (!cache[n]) cache[n] = rsDivisor(n);
      datas.push(d);
      ecs.push(rsRemainder(d, cache[n]));
    });
    var maxD = Math.max.apply(null, blocks.map(function (b) { return b.d; }));
    var out = [];
    for (k = 0; k < maxD; k++) datas.forEach(function (d) { if (k < d.length) out.push(d[k]); });
    var eccLen = blocks[0].t - blocks[0].d;
    for (k = 0; k < eccLen; k++) ecs.forEach(function (e) { out.push(e[k]); });
    return out;
  }

  // BCH de la información de versión (18 bits) y de formato (15 bits).
  function versionBits(v) {
    var r = v << 12;
    for (var k = 17; k >= 12; k--) if ((r >>> k) & 1) r ^= 0x1f25 << (k - 12);
    return (v << 12) | r;
  }
  function formatBits(data) {
    var r = data << 10;
    for (var k = 14; k >= 10; k--) if ((r >>> k) & 1) r ^= 0x537 << (k - 10);
    return ((data << 10) | r) ^ 0x5412;
  }

  // Matriz con los patrones de función (M = valores, F = true donde no van datos).
  function functionPatterns(v) {
    var n = v * 4 + 17, M = [], F = [], r, c;
    for (r = 0; r < n; r++) { M.push(new Array(n).fill(false)); F.push(new Array(n).fill(false)); }
    function set(r, c, dark) { M[r][c] = dark; F[r][c] = true; }
    function finder(r0, c0) {
      for (var dr = -1; dr <= 7; dr++) for (var dc = -1; dc <= 7; dc++) {
        var rr = r0 + dr, cc = c0 + dc;
        if (rr < 0 || cc < 0 || rr >= n || cc >= n) continue;
        var d = Math.max(Math.abs(dr - 3), Math.abs(dc - 3));
        set(rr, cc, d !== 2 && d !== 4);
      }
    }
    finder(0, 0); finder(0, n - 7); finder(n - 7, 0);
    for (i = 8; i < n - 8; i++) { set(6, i, i % 2 === 0); set(i, 6, i % 2 === 0); }
    var al = ALIGN[v - 1], last = al[al.length - 1];
    al.forEach(function (a) { al.forEach(function (b) {
      if ((a === 6 && b === 6) || (a === 6 && b === last) || (a === last && b === 6)) return;
      for (var dr = -2; dr <= 2; dr++) for (var dc = -2; dc <= 2; dc++)
        set(a + dr, b + dc, Math.max(Math.abs(dr), Math.abs(dc)) !== 1);
    }); });
    // Reserva de las zonas de formato y el módulo oscuro.
    for (i = 0; i < 9; i++) { F[8][i] = true; F[i][8] = true; }
    for (i = 0; i < 8; i++) { F[8][n - 1 - i] = true; F[n - 1 - i][8] = true; }
    set(n - 8, 8, true);
    if (v >= 7) {
      var vb = versionBits(v);
      for (i = 0; i < 18; i++) {
        var bit = ((vb >>> i) & 1) === 1, a = Math.floor(i / 3), b = i % 3 + n - 11;
        set(a, b, bit); set(b, a, bit);
      }
    }
    return { M: M, F: F, n: n };
  }

  // Coloca los codewords en zigzag desde la esquina inferior derecha.
  function placeData(q, cw) {
    var bits = [], n = q.n, up = true, right, vert, j, k, x, y, idx = 0;
    cw.forEach(function (b) { for (k = 7; k >= 0; k--) bits.push((b >>> k) & 1); });
    for (right = n - 1; right >= 1; right -= 2) {
      if (right === 6) right = 5;
      for (vert = 0; vert < n; vert++) {
        y = up ? n - 1 - vert : vert;
        for (j = 0; j < 2; j++) {
          x = right - j;
          if (!q.F[y][x] && idx < bits.length) { q.M[y][x] = bits[idx] === 1; idx++; }
        }
      }
      up = !up;
    }
  }

  var MASKS = [
    function (r, c) { return (r + c) % 2 === 0; },
    function (r) { return r % 2 === 0; },
    function (r, c) { return c % 3 === 0; },
    function (r, c) { return (r + c) % 3 === 0; },
    function (r, c) { return (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0; },
    function (r, c) { return (r * c) % 2 + (r * c) % 3 === 0; },
    function (r, c) { return ((r * c) % 2 + (r * c) % 3) % 2 === 0; },
    function (r, c) { return ((r + c) % 2 + (r * c) % 3) % 2 === 0; }
  ];

  // Copia de la matriz con la máscara aplicada y la información de formato (nivel L) escrita.
  function render(q, mask) {
    var n = q.n, R = q.M.map(function (row) { return row.slice(); }), r, c, b, f = formatBits((1 << 3) | mask);
    for (r = 0; r < n; r++) for (c = 0; c < n; c++) if (!q.F[r][c] && MASKS[mask](r, c)) R[r][c] = !R[r][c];
    function bit(k) { return ((f >>> k) & 1) === 1; }
    for (b = 0; b <= 5; b++) R[b][8] = bit(b);
    R[7][8] = bit(6); R[8][8] = bit(7); R[8][7] = bit(8);
    for (b = 9; b < 15; b++) R[8][14 - b] = bit(b);
    for (b = 0; b < 8; b++) R[8][n - 1 - b] = bit(b);
    for (b = 8; b < 15; b++) R[n - 15 + b][8] = bit(b);
    R[n - 8][8] = true;
    return R;
  }

  // Penalización según la norma (cuatro reglas), usada para elegir la máscara.
  function penalty(R) {
    var n = R.length, p = 0, r, c, dark = 0;
    function line(get) {
      var run = 1, i, s = "";
      for (i = 1; i < n; i++) {
        if (get(i) === get(i - 1)) { run++; if (run === 5) p += 3; else if (run > 5) p++; }
        else run = 1;
      }
      for (i = 0; i < n; i++) s += get(i) ? "1" : "0";
      [/10111010000/g, /00001011101/g].forEach(function (re) {
        var m; while ((m = re.exec(s))) { p += 40; re.lastIndex = m.index + 1; }
      });
    }
    for (r = 0; r < n; r++) {
      (function (r) { line(function (i) { return R[r][i]; }); })(r);
      (function (r) { line(function (i) { return R[i][r]; }); })(r);
    }
    for (r = 0; r < n - 1; r++) for (c = 0; c < n - 1; c++)
      if (R[r][c] === R[r][c + 1] && R[r][c] === R[r + 1][c] && R[r][c] === R[r + 1][c + 1]) p += 3;
    for (r = 0; r < n; r++) for (c = 0; c < n; c++) if (R[r][c]) dark++;
    var k = Math.ceil(Math.abs(dark * 20 - n * n * 10) / (n * n)) - 1;
    return p + Math.max(0, k) * 10;
  }

  g.qrMatrix = function (text, opts) {
    opts = opts || {};
    var bytes = utf8(text), v = opts.version || pickVersion(bytes.length);
    var q = functionPatterns(v);
    placeData(q, codewords(bytes, v));
    var masks = opts.mask != null ? [opts.mask] : [0, 1, 2, 3, 4, 5, 6, 7], best = null;
    masks.forEach(function (m) {
      var R = render(q, m), s = penalty(R);
      if (!best || s < best.s) best = { s: s, R: R };
    });
    return best.R;
  };
})(typeof window !== "undefined" ? window : globalThis);
