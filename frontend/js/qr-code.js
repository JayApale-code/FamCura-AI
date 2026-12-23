/**
 * FamCura AI — Minimal Zero-Dependency QR Code Model 2 SVG Generator
 * Byte mode, ECC Level L, Versions 1–6 (up to 134 UTF-8 bytes — ideal for SOS URLs).
 * Runs 100% client-side so emergency tokens are NEVER sent to third-party servers.
 */
(function (window) {
  "use strict";

  // ECC Level L specifications: [totalCodewords, dataCodewords, ecPerBlock, alignmentCenters]
  const VERSIONS = {
    1: [26, 19, 7, []],
    2: [44, 34, 10, [6, 18]],
    3: [70, 55, 15, [6, 22]],
    4: [100, 80, 20, [6, 26]],
    5: [134, 108, 26, [6, 30]],
    6: [172, 136, 18, [6, 34]] // 2 blocks for version 6 (68 data + 18 ec each)
  };

  // GF(256) log/exp tables with primitive polynomial 0x11d
  const EXP = new Uint8Array(512);
  const LOG = new Uint8Array(256);
  (function initGf() {
    let x = 1;
    for (let i = 0; i < 255; i++) {
      EXP[i] = x;
      LOG[x] = i;
      x <<= 1;
      if (x & 0x100) x ^= 0x11d;
    }
    for (let i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
  })();

  function gfMul(a, b) {
    if (a === 0 || b === 0) return 0;
    return EXP[LOG[a] + LOG[b]];
  }

  function polyMul(p, q) {
    const out = new Uint8Array(p.length + q.length - 1);
    for (let i = 0; i < p.length; i++) {
      for (let j = 0; j < q.length; j++) {
        out[i + j] ^= gfMul(p[i], q[j]);
      }
    }
    return out;
  }

  function rsGenerator(degree) {
    let g = new Uint8Array([1]);
    for (let i = 0; i < degree; i++) {
      g = polyMul(g, new Uint8Array([1, EXP[i]]));
    }
    return g;
  }

  function rsRemainder(data, ecLen) {
    const gen = rsGenerator(ecLen);
    const buf = new Uint8Array(data.length + ecLen);
    buf.set(data);
    for (let i = 0; i < data.length; i++) {
      const coef = buf[i];
      if (coef !== 0) {
        for (let j = 1; j < gen.length; j++) {
          buf[i + j] ^= gfMul(gen[j], coef);
        }
      }
    }
    return buf.slice(data.length);
  }

  function utf8Bytes(str) {
    if (typeof TextEncoder !== "undefined") {
      return new TextEncoder().encode(str);
    }
    const out = [];
    for (let i = 0; i < str.length; i++) {
      out.push(str.charCodeAt(i) & 0xff);
    }
    return new Uint8Array(out);
  }

  function pickVersion(byteLen) {
    for (let v = 1; v <= 6; v++) {
      // 4 mode bits + 8 length bits = 12 bits (2 bytes overhead max)
      if (byteLen + 2 <= VERSIONS[v][1]) return v;
    }
    throw new Error("QR payload exceeds version 6 capacity");
  }

  function encodeData(bytes, version) {
    const dataLen = VERSIONS[version][1];
    const bits = [];
    function pushBits(val, len) {
      for (let i = len - 1; i >= 0; i--) bits.push((val >> i) & 1);
    }
    pushBits(0b0100, 4); // Byte mode
    pushBits(bytes.length, 8);
    for (let i = 0; i < bytes.length; i++) pushBits(bytes[i], 8);
    // Terminator (up to 4 zero bits)
    const maxBits = dataLen * 8;
    for (let i = 0; i < 4 && bits.length < maxBits; i++) bits.push(0);
    while (bits.length % 8 !== 0) bits.push(0);

    const codewords = [];
    for (let i = 0; i < bits.length; i += 8) {
      let b = 0;
      for (let j = 0; j < 8; j++) b = (b << 1) | bits[i + j];
      codewords.push(b);
    }
    const pads = [0xec, 0x11];
    let p = 0;
    while (codewords.length < dataLen) {
      codewords.push(pads[p % 2]);
      p++;
    }
    return new Uint8Array(codewords);
  }

  function interleaveWithEcc(data, version) {
    const spec = VERSIONS[version];
    const ecPerBlock = spec[2];
    if (version !== 6) {
      const ec = rsRemainder(data, ecPerBlock);
      const out = new Uint8Array(data.length + ec.length);
      out.set(data);
      out.set(ec, data.length);
      return out;
    }
    // Version 6-L uses 2 equal blocks of 68 data + 18 ec codewords
    const b1 = data.slice(0, 68);
    const b2 = data.slice(68, 136);
    const e1 = rsRemainder(b1, ecPerBlock);
    const e2 = rsRemainder(b2, ecPerBlock);
    const out = new Uint8Array(172);
    let idx = 0;
    for (let i = 0; i < 68; i++) { out[idx++] = b1[i]; out[idx++] = b2[i]; }
    for (let i = 0; i < 18; i++) { out[idx++] = e1[i]; out[idx++] = e2[i]; }
    return out;
  }

  function createMatrix(size) {
    const m = [];
    const reserved = [];
    for (let r = 0; r < size; r++) {
      m.push(new Int8Array(size));
      reserved.push(new Uint8Array(size));
    }
    return { m: m, reserved: reserved, size: size };
  }

  function setModule(grid, r, c, dark, reserve) {
    if (r < 0 || c < 0 || r >= grid.size || c >= grid.size) return;
    grid.m[r][c] = dark ? 1 : 0;
    if (reserve) grid.reserved[r][c] = 1;
  }

  function placeFinder(grid, top, left) {
    for (let r = -1; r <= 7; r++) {
      for (let c = -1; c <= 7; c++) {
        const dark =
          r >= 0 && r <= 6 && c >= 0 && c <= 6 &&
          (r === 0 || r === 6 || c === 0 || c === 6 || (r >= 2 && r <= 4 && c >= 2 && c <= 4));
        setModule(grid, top + r, left + c, dark, true);
      }
    }
  }

  function placeAlignment(grid, cr, cc) {
    for (let r = -2; r <= 2; r++) {
      for (let c = -2; c <= 2; c++) {
        const dark = Math.max(Math.abs(r), Math.abs(c)) !== 1;
        setModule(grid, cr + r, cc + c, dark, true);
      }
    }
  }

  function placeFunctionPatterns(grid, version) {
    const n = grid.size;
    placeFinder(grid, 0, 0);
    placeFinder(grid, 0, n - 7);
    placeFinder(grid, n - 7, 0);

    // Timing patterns
    for (let i = 8; i < n - 8; i++) {
      const dark = i % 2 === 0;
      if (!grid.reserved[6][i]) setModule(grid, 6, i, dark, true);
      if (!grid.reserved[i][6]) setModule(grid, i, 6, dark, true);
    }

    // Alignment patterns
    const centers = VERSIONS[version][3];
    for (let i = 0; i < centers.length; i++) {
      for (let j = 0; j < centers.length; j++) {
        const r = centers[i], c = centers[j];
        if (!grid.reserved[r][c]) placeAlignment(grid, r, c);
      }
    }

    // Dark module
    setModule(grid, 4 * version + 9, 8, true, true);

    // Reserve format info areas
    for (let i = 0; i < 9; i++) {
      if (i !== 6) {
        grid.reserved[8][i] = 1;
        grid.reserved[i][8] = 1;
      }
    }
    for (let i = 0; i < 8; i++) {
      grid.reserved[8][n - 1 - i] = 1;
      grid.reserved[n - 1 - i][8] = 1;
    }
  }

  function placeDataBits(grid, stream) {
    const n = grid.size;
    const totalBits = stream.length * 8;
    let bitIdx = 0;
    let up = true;

    for (let col = n - 1; col >= 1; col -= 2) {
      if (col === 6) col--;
      for (let step = 0; step < n; step++) {
        const r = up ? n - 1 - step : step;
        for (let dx = 0; dx < 2; dx++) {
          const c = col - dx;
          if (!grid.reserved[r][c]) {
            let bit = 0;
            if (bitIdx < totalBits) {
              bit = (stream[bitIdx >> 3] >> (7 - (bitIdx & 7))) & 1;
              bitIdx++;
            }
            // Apply mask pattern 0: (r + c) % 2 === 0
            if ((r + c) % 2 === 0) bit ^= 1;
            grid.m[r][c] = bit;
          }
        }
      }
      up = !up;
    }
  }

  function computeFormatBits(eccLevelBits, maskId) {
    // ECC L = 01, Mask 0 = 000 -> BCH(15,5) with mask 0x5412
    const data = (eccLevelBits << 3) | maskId;
    let rem = data << 10;
    for (let i = 14; i >= 10; i--) {
      if ((rem >> i) & 1) rem ^= 0x537 << (i - 10);
    }
    return ((data << 10) | rem) ^ 0x5412;
  }

  function placeFormatInfo(grid, maskId) {
    const n = grid.size;
    const fmt = computeFormatBits(0b01, maskId); // Level L
    for (let i = 0; i <= 5; i++) setModule(grid, 8, i, ((fmt >> (14 - i)) & 1) === 1, true);
    setModule(grid, 8, 7, ((fmt >> 8) & 1) === 1, true);
    setModule(grid, 8, 8, ((fmt >> 7) & 1) === 1, true);
    setModule(grid, 7, 8, ((fmt >> 6) & 1) === 1, true);
    for (let i = 0; i <= 5; i++) setModule(grid, 5 - i, 8, ((fmt >> (5 - i)) & 1) === 1, true);

    for (let i = 0; i <= 6; i++) setModule(grid, n - 1 - i, 8, ((fmt >> (14 - i)) & 1) === 1, true);
    for (let i = 0; i <= 7; i++) setModule(grid, 8, n - 8 + i, ((fmt >> (7 - i)) & 1) === 1, true);
  }

  function generateMatrix(text) {
    const bytes = utf8Bytes(String(text || ""));
    const version = pickVersion(bytes.length);
    const size = version * 4 + 17;
    const grid = createMatrix(size);
    placeFunctionPatterns(grid, version);
    const data = encodeData(bytes, version);
    const stream = interleaveWithEcc(data, version);
    placeDataBits(grid, stream);
    placeFormatInfo(grid, 0);
    return grid.m;
  }

  function toSvg(text, options) {
    const opts = options || {};
    const sizePx = opts.size || 120;
    const margin = opts.margin !== undefined ? opts.margin : 2;
    const dark = opts.dark || "#0f172a";
    const light = opts.light || "#ffffff";
    const matrix = generateMatrix(text);
    const n = matrix.length;
    const vb = n + margin * 2;

    let path = "";
    for (let r = 0; r < n; r++) {
      for (let c = 0; c < n; c++) {
        if (matrix[r][c] === 1) {
          path += "M" + (c + margin) + "," + (r + margin) + "h1v1h-1z";
        }
      }
    }

    return (
      '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + vb + " " + vb +
      '" width="' + sizePx + '" height="' + sizePx +
      '" shape-rendering="crispEdges" role="img" aria-label="Emergency QR Code">' +
      '<rect width="' + vb + '" height="' + vb + '" fill="' + light + '"/>' +
      '<path d="' + path + '" fill="' + dark + '"/></svg>'
    );
  }

  window.FamCuraQR = {
    generateMatrix: generateMatrix,
    toSvg: toSvg
  };
})(window);
