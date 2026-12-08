/* Generador QR mínimo (modo byte, corrección L, versiones 1-10). Sin dependencias.
   qrMatrix(texto) -> array de filas de booleanos (true = módulo oscuro). */
(function (g) {
  var ECC = [7, 10, 15, 20, 26, 18, 20, 24, 30, 18], BLK = [1, 1, 1, 1, 1, 2, 2, 2, 2, 4];
  var ALIGN = [[], [6, 18], [6, 22], [6, 26], [6, 30], [6, 34], [6, 22, 38], [6, 24, 42], [6, 26, 46], [6, 28, 50]];
  var EXP = [], LOG = [], x = 1, i;
  for (i = 0; i < 255; i++) { EXP[i] = x; LOG[x] = i; x <<= 1; if (x & 256) x ^= 0x11d; }
  function mul(a, b) { return a && b ? EXP[(LOG[a] + LOG[b]) % 255] : 0; }
  function rsGen(n) {
    var p = [1], k, j;
    for (k = 0; k < n; k++) { var q = new Array(p.length + 1).fill(0); for (j = 0; j < p.length; j++) { q[j] ^= p[j]; q[j + 1] ^= mul(p[j], EXP[k]); } p = q; }
    return p;
  }
  function rsRem(data, n) {
    var gen = rsGen(n), r = new Array(n).fill(0);
    data.forEach(function (d) { var f = d ^ r.shift(); r.push(0); for (var j = 0; j < n; j++) r[j] ^= mul(gen[j + 1], f); });
    return r;
  }
  function rawModules(v) {
    var r;
    r = (16 * v + 128) * v + 64;
    if (v >= 2) { var n = Math.floor(v / 7) + 2; r -= (25 * n - 10) * n - 55; if (v >= 7) r -= 36; }
    return r;
  }
  function utf8(s) { return Array.prototype.slice.call(new TextEncoder().encode(s)); }
  function bch(v, poly, bits) { var r = v << bits; for (var k = 31; k >= 0; k--) if ((r >>> k) & 1 && k >= bits) r ^= poly << (k - bits); return r; }
  function build(bytes, ver) {
    var total = Math.floor(rawModules(ver) / 8), ecc = ECC[ver - 1], nb = BLK[ver - 1], dataCw = total - ecc * nb;
    var bits = [];
    function put(val, len) { for (var k = len - 1; k >= 0; k--) bits.push((val >>> k) & 1); }
    put(4, 4); put(bytes.length, ver < 10 ? 8 : 16); bytes.forEach(function (b) { put(b, 8); });
    put(0, Math.min(4, dataCw * 8 - bits.length)); while (bits.length % 8) bits.push(0);
    var cw = [], k; for (k = 0; k < bits.length; k += 8) cw.push(parseInt(bits.slice(k, k + 8).join(""), 2));
    for (k = 0; cw.length < dataCw; k++) cw.push(k % 2 ? 0x11 : 0xec);
    var short = Math.floor(total / nb), nLong = total % nb, blocks = [], pos = 0;
    for (k = 0; k < nb; k++) { var len = short - ecc + (k < nb - nLong ? 0 : 1), d = cw.slice(pos, pos + len); pos += len; blocks.push({ d: d, e: rsRem(d, ecc) }); }
    var out = [], m;
    for (m = 0; m < short - ecc + 1; m++) blocks.forEach(function (b) { if (m < b.d.length) out.push(b.d[m]); });
    for (m = 0; m < ecc; m++) blocks.forEach(function (b) { out.push(b.e[m]); });
    return out;
  }
  function matrix(cwords, ver) {
    var n = ver * 4 + 17, M = [], F = [], r, c;
    for (r = 0; r < n; r++) { M.push(new Array(n).fill(false)); F.push(new Array(n).fill(false)); }
    function set(r, c, v) { M[r][c] = v; F[r][c] = true; }
    function finder(r0, c0) { for (var dr = -1; dr <= 7; dr++) for (var dc = -1; dc <= 7; dc++) { var rr = r0 + dr, cc = c0 + dc; if (rr < 0 || cc < 0 || rr >= n || cc >= n) continue; var d = Math.max(Math.abs(dr - 3), Math.abs(dc - 3)); set(rr, cc, d !== 2 && d !== 4); } }
    finder(0, 0); finder(0, n - 7); finder(n - 7, 0);
    for (r = 8; r < n - 8; r++) { set(r, 6, r % 2 === 0); set(6, r, r % 2 === 0); }
    var al = ALIGN[ver - 1];
    al.forEach(function (a) { al.forEach(function (b) {
      if ((a === 6 && b === 6) || (a === 6 && b === al[al.length - 1]) || (b === 6 && a === al[al.length - 1])) return;
      for (var dr = -2; dr <= 2; dr++) for (var dc = -2; dc <= 2; dc++) set(a + dr, b + dc, Math.max(Math.abs(dr), Math.abs(dc)) !== 1);
    }); });
    for (r = 0; r < 9; r++) { F[r][8] = true; F[8][r] = true; }
    for (r = 0; r < 8; r++) { F[8][n - 1 - r] = true; F[n - 1 - r][8] = true; }
    set(n - 8, 8, true);
    if (ver >= 7) { var vi = (ver << 12) | bch(ver, 0x1f25, 12); for (r = 0; r < 18; r++) { var bit = ((vi >>> r) & 1) === 1, a = Math.floor(r / 3), b = r % 3 + n - 11; set(a, b, bit); set(b, a, bit); } }
    var bitsArr = []; cwords.forEach(function (b) { for (var k = 7; k >= 0; k--) bitsArr.push((b >>> k) & 1); });
    var idx = 0, up = true;
    for (c = n - 1; c > 0; c -= 2) {
      if (c === 6) c = 5;
      for (var t = 0; t < n; t++) { r = up ? n - 1 - t : t; for (var j = 0; j < 2; j++) { var cc = c - j; if (!F[r][cc]) { M[r][cc] = idx < bitsArr.length ? bitsArr[idx] === 1 : false; idx++; } } }
      up = !up;
    }
    return { M: M, F: F, n: n };
  }
  var MASKS = [function (r, c) { return (r + c) % 2 === 0; }, function (r) { return r % 2 === 0; }, function (r, c) { return c % 3 === 0; }, function (r, c) { return (r + c) % 3 === 0; },
    function (r, c) { return (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0; }, function (r, c) { return (r * c) % 2 + (r * c) % 3 === 0; },
    function (r, c) { return ((r * c) % 2 + (r * c) % 3) % 2 === 0; }, function (r, c) { return ((r + c) % 2 + (r * c) % 3) % 2 === 0; }];
  function applyMask(q, mask) {
    var n = q.n, R = q.M.map(function (row) { return row.slice(); }), r, c;
    for (r = 0; r < n; r++) for (c = 0; c < n; c++) if (!q.F[r][c] && MASKS[mask](r, c)) R[r][c] = !R[r][c];
    var f = bch((1 << 3) | mask, 0x537, 10) ^ 0x5412; // nivel L = 01
    function sb(r, c, i) { R[r][c] = ((f >>> i) & 1) === 1; }
    for (var i = 0; i <= 5; i++) sb(i, 8, i); sb(7, 8, 6); sb(8, 8, 7); sb(8, 7, 8); for (i = 9; i < 15; i++) sb(8, 14 - i, i);
    for (i = 0; i < 8; i++) sb(8, n - 1 - i, i); for (i = 8; i < 15; i++) sb(n - 15 + i, 8, i);
    R[n - 8][8] = true;
    return R;
  }
  function penalty(R) {
    var n = R.length, p = 0, r, c, k, dark = 0;
    function line(get) {
      var run = 1, i; for (i = 1; i < n; i++) { if (get(i) === get(i - 1)) { run++; if (run === 5) p += 3; else if (run > 5) p++; } else run = 1; }
      var s = ""; for (i = 0; i < n; i++) s += get(i) ? "1" : "0";
      [/10111010000/g, /00001011101/g].forEach(function (re) { var m; while ((m = re.exec(s))) { p += 40; re.lastIndex = m.index + 1; } });
    }
    for (r = 0; r < n; r++) { (function (r) { line(function (i) { return R[r][i]; }); })(r); (function (r) { line(function (i) { return R[i][r]; }); })(r); }
    for (r = 0; r < n - 1; r++) for (c = 0; c < n - 1; c++) if (R[r][c] === R[r][c + 1] && R[r][c] === R[r + 1][c] && R[r][c] === R[r + 1][c + 1]) p += 3;
    for (r = 0; r < n; r++) for (c = 0; c < n; c++) if (R[r][c]) dark++;
    k = Math.ceil(Math.abs(dark * 20 - n * n * 10) / (n * n)) - 1; return p + Math.max(0, k) * 10;
  }
  g.qrMatrix = function (text) {
    var bytes = utf8(text), ver, best = null;
    for (ver = 1; ver <= 10; ver++) { var cap = Math.floor(rawModules(ver) / 8) - ECC[ver - 1] * BLK[ver - 1]; if (bytes.length + 2 + (ver < 10 ? 0 : 1) <= cap) break; }
    if (ver > 10) throw new Error("QR demasiado largo");
    var q = matrix(build(bytes, ver), ver);
    for (var m = 0; m < 8; m++) { var R = applyMask(q, m), s = penalty(R); if (!best || s < best.s) best = { s: s, R: R }; }
    return best.R;
  };
})(typeof window !== "undefined" ? window : globalThis);
