/* Copyright 2026 Gua

SPDX-License-Identifier: AGPL-3.0-only
Please see LICENSE files in the repository root for full details. */

(function () {
  const { rng, n1, f1, n2, f2, hx, mix, css, vlin, lin, glow, eglow, fillAll, mk, sstep, lerp, clamp } = window.NAT;
  const TAU = Math.PI * 2;

  // Horizon as a fraction of the height. The ground is a height field seen from one eye height above it,
  // with a focal length of one frame width, so X / Z is a screen offset in widths.
  const HZ = 0.432;

  const LIGHT = {
    sky: [[0, '#79B0E6'], [0.28, '#98C5EE'], [0.58, '#BBDAF3'], [0.84, '#D7E9F3'], [1, '#ECF2EA']],
    cloud: ['#A9BEDA', '#C6D5E8', '#E6EEF6', '#FBFCFC', '#FFFEF8'], under: '#AABFDA', cloudHaze: '#DDEAF2', sunAt: [0.55, -0.72, 0.42], tone: [0.1, 0.34, 0.42, 0.3], lit: 0.75, sink: -0.16,
    far: '#AFCBC3', farTree: '#86A9A2', mid: '#BBD09D', mid2: '#A3C08C', midTree: '#759A7C',
    canolaFar: '#EEE194', canola: '#EAD97A', canolaNear: '#E3CD69', shade: '#C5B861', green: '#C4C671', track: '#A9AA55', warm: '#F4E596', foot: 0.3,
    wood: '#BA6A56', woodShade: '#94564F', roof: '#A79E9C', roofShade: '#857F84', door: '#6E3F3C', trim: '#E9DCCB', window: '#5B4A50',
    tree: ['#3F6750', '#588460', '#7FA770'], trunk: '#6E6253', edge: '#FBE3C4', pole: '#8A8480', wire: '#6E7680', gap: '#B6AE57', petal: ['#F3E7A1', '#E7CF67'],
  };
  const DARK = {
    sky: [[0, '#11122E'], [0.25, '#1D1B45'], [0.48, '#33285D'], [0.68, '#53366B'], [0.84, '#7F476E'], [0.94, '#A95C66'], [1, '#C57660']],
    cloud: ['#33284F', '#3F2F5A', '#553A66', '#7C4C6C', '#B56E68'], under: '#8A5068', cloudHaze: '#8F4F6E', sunAt: [0.3, 0.75, 0.3], tone: [0.2, 0.1, 0.42, -0.1], lit: 0.6, sink: -0.34,
    far: '#4F3A58', farTree: '#3A2C4B', mid: '#4A3C50', mid2: '#3F3549', midTree: '#2E2640',
    canolaFar: '#8A753A', canola: '#6A5B33', canolaNear: '#3C362B', shade: '#40392B', green: '#575230', track: '#2E2A25', warm: '#BA9350', foot: 0,
    wood: '#33263F', woodShade: '#271E35', roof: '#3A2C48', roofShade: '#2B2139', door: '#1D172B', trim: '#4A3850', window: '#FFC873',
    tree: ['#211B30', '#2B2238', '#453044'], trunk: '#211B30', edge: '#E08E66', pole: '#2C2238', wire: '#3A2B42', gap: '#28261F', petal: ['#635537', '#48402A'],
  };

  // ---------------------------------------------------------------- ground

  const bump = (x, c, s) => { const t = (x - c) / s; return Math.exp(-t * t); };
  // Ground height in eye heights: a near swell that is fuller on the right, a swale behind it, then the long far slope.
  function height(X, Z) {
    const a = X / (Z + 0.6);
    return 0.42 * bump(Z, 4.7 + 1.5 * a, 1.7) * sstep(-0.95, 0.45, a)
      - 0.72 * bump(Z, 10.5 + 2 * a, 4.4)
      + 0.09 * Math.sin(X * 0.24 + 0.7) * sstep(10, 22, Z)
      + (-0.02 + 0.42 * sstep(-0.55, 0.5, a)) * sstep(11, 25, Z)
      - 0.05 * Z * sstep(24, 33, Z);
  }
  // Where the tractor drove: sideways offset of the seeding lines, which sweep toward the elevator.
  const bend = (Z) => 0.24 - 0.3 * bump(Z, 0.2, 1.35) - 0.03 * Z - 0.0034 * Z * Z + 0.14 * Math.sin(Z * 0.42 - 0.4) * sstep(1, 6, Z);

  function groundLayer(w, h, P, d) {
    const top = Math.floor((HZ + 0.004) * h), gh = h - top, c = mk(w, gh), g = c.getContext('2d'), id = g.createImageData(w, gh), D = id.data;
    const acc = new Float32Array(gh * 3), cov = new Float32Array(gh);
    const K = { far: hx(P.canolaFar), mid: hx(P.canola), near: hx(P.canolaNear), shade: hx(P.shade), green: hx(P.green), track: hx(P.track), warm: hx(P.warm) };
    const col = [0, 0, 0], to = (k, t) => { col[0] += (k[0] - col[0]) * t; col[1] += (k[1] - col[1]) * t; col[2] += (k[2] - col[2]) * t; };
    for (let px = 0; px < w; px++) {
      acc.fill(0); cov.fill(0);
      const s = (px + 0.5) / w - 0.5;
      let low = gh, Z = 0.72;
      while (Z < 40 && low > 0) {
        const X = s * Z, H = height(X, Z), y = HZ * h + (w * (1 - H)) / Z - top;
        let dZ = (0.8 * Z * Z) / w;
        if (y < low) {
          const y0 = Math.max(0, y), foot = Z / w;
          const hxn = (height(X + 0.05, Z) - H) / 0.05, hzn = (height(X, Z + 0.05) - H) / 0.05;
          const t = Math.log(Z), slope = (Math.max(0.004, (1 - H) / Z + hzn + s * hxn) * w) / Z;
          // half a pixel row at most, or tracks crossing a slope that faces us break into dots
          dZ = Math.min(dZ, 0.5 / slope);
          col[0] = K.near[0]; col[1] = K.near[1]; col[2] = K.near[2];
          to(K.mid, sstep(-0.1, 1.7, t));
          to(K.far, sstep(1.5, 3.3, t));
          const n = Z < 8 ? f2(X * 0.42 + 3, Z * 0.3, 511, 3) : 0;
          to(K.green, 0.5 * sstep(0.05, 0.75, n) * sstep(8, 6, Z) + 0.3 * lateBands(s, Z));
          const lit = clamp(-hxn * 0.9 - hzn * 1.2, -1, 1);
          if (lit > 0) to(K.warm, lit * (d ? 0.35 : 0.8)); else to(K.shade, -lit * 0.32);
          const wob = 0.5 * f2(X * 0.35, Z * 0.35, 77, 2);
          const m = cloudShadow(X, Z, wob);
          to(K.shade, m * (d ? 0.3 : 0.55));
          // the far slope darkens into the hollow, so the near rise stands clear of it
          to(K.shade, P.foot * sstep(7, 8.5, Z) * sstep(12.5, 8.5, Z) * sstep(-0.42, -0.2, s));
          const q = X - bend(Z), k = Math.round(q / 2.7), off = Math.abs(Math.abs(q - k * 2.7) - 0.072);
          const fz = Math.abs(s - (bend(Z + 0.05) - bend(Z)) / 0.05) / slope;
          const soft = Math.max(0.0055, Math.hypot(foot, fz)), ragged = Z < 4 && off < 0.03 ? 0.0016 * n1(Z * 9, 70 + (q > k * 2.7 ? 1 : 0)) * sstep(4, 2, Z) : 0;
          const wd = lerp(0.0125, 0.017, sstep(5, 8, Z)) + ragged;
          const line = clamp((wd + soft - off) / (2 * soft), 0, 1) * Math.min(1, (2 * wd) / Math.max(2 * wd, 2 * soft));
          to(K.track, line * (d ? 0.5 : 0.48) * (0.5 + 0.5 * sstep(0.3, 1.5, t)));
          const i1 = Math.min(gh - 1, Math.ceil(low) - 1);
          for (let i = Math.floor(y0); i <= i1; i++) {
            const a = Math.min(low, i + 1) - Math.max(y0, i);
            if (a <= 0) continue;
            acc[i * 3] += col[0] * a; acc[i * 3 + 1] += col[1] * a; acc[i * 3 + 2] += col[2] * a; cov[i] += a;
          }
          low = y0;
        }
        Z += dZ;
      }
      for (let i = 0; i < gh; i++) {
        const a = cov[i];
        if (a <= 0) continue;
        const k = (i * w + px) * 4;
        D[k] = acc[i * 3] / a; D[k + 1] = acc[i * 3 + 1] / a; D[k + 2] = acc[i * 3 + 2] / a; D[k + 3] = Math.min(1, a) * 255;
      }
    }
    g.putImageData(id, 0, 0);
    return { c, top };
  }
  // Shadows of the clouds overhead: [X, Z, half width, half depth, strength] in ground units.
  const SHADOWS = [[-3.6, 17.5, 7, 2.6, 1], [5.5, 11.5, 4.2, 1.7, 0.8], [-1.6, 6.4, 2.6, 0.9, 0.75], [1.7, 3.1, 1.9, 0.5, 0.55], [-0.6, 1.62, 1, 0.22, 0.4]];
  function cloudShadow(X, Z, wob) {
    let m = 0;
    for (const [cx, cz, rx, rz, a] of SHADOWS) {
      const dx = (X - cx) / rx, dz = (Z - cz) / rz, e = 1 - Math.sqrt(dx * dx + dz * dz) + wob * 0.7;
      m = Math.max(m, a * sstep(-0.25, 0.6, e));
    }
    return m;
  }

  // Strips on the far slope that are later to bloom: [left, right, Z, rise to the right, thickness in Z, strength].
  // The edge toward us is the clear one, the upper side fades into the crop.
  const LATE = [[-0.62, -0.13, 10.5, 1.5, 1.15, 1], [0.17, 0.66, 13.1, -1.4, 1.3, 0.9], [-0.06, 0.2, 14.6, 1, 0.8, 0.6]];
  function lateBands(s, Z) {
    let m = 0;
    if (Z < 8 || Z > 17.5) return m;
    LATE.forEach(([a, b, z, rise, deep, k], i) => {
      const u = (s - a) / (b - a);
      if (u <= 0 || u >= 1) return;
      const v = (Z - z - rise * (u - 0.5) - 0.3 * f1(s * 7, 640 + i, 2)) / (deep * (0.75 + 0.5 * n1(s * 9, 650 + i)));
      m = Math.max(m, k * Math.pow(Math.sin(Math.PI * u), 0.8) * sstep(-0.12, 0.1, v) * sstep(1, 0.1, v));
    });
    return m;
  }

  // ---------------------------------------------------------------- clouds

  // One cumulus: puffs grown on the lobes, then smaller puffs on those, splatted into a depth buffer and lit.
  // lobes: [centre, half width, height], in units of the cloud's half width, from the flat base up.
  // Small clouds far off pass a form instead of lobes, because lobes always end in a flat-based hump.
  function cumulus(ctx, w, cx, base, W, lobes, seed, P, haze, belly, form) {
    const R = W / 2, F = form || { rough: 0.012, edge: 1, low: 0.16, warp: 0.045 }, hiUp = form ? form.top : Math.max(...lobes.map((l) => l[2])) + 0.25;
    const cols = Math.max(24, Math.min(Math.round(W * 1.3), Math.round(w * 0.95 * (W / (0.7 * w)) + 40)));
    const x0 = -1.5, x1 = 1.5, y0 = -hiUp, y1 = F.low, rows = Math.max(12, Math.round((cols * (y1 - y0)) / (x1 - x0)));
    const r = rng(seed), puffs = [];
    const add = (x, y, rad, z, lv) => {
      puffs.push([x, y, rad, z]);
      if (lv === 0) return;
      const n = lv === 2 ? 7 : 5;
      for (let i = 0; i < n; i++) {
        const th = Math.PI * (0.04 + (0.92 * (i + 0.15 + 0.7 * r())) / n), q = rad * (lv === 2 ? 0.32 + 0.3 * r() : 0.3 + 0.28 * r());
        if (r() < 0.14) continue;
        add(x - Math.cos(th) * rad * 0.88, y - Math.sin(th) * rad * (0.84 + 0.1 * r()), q, z + (r() - 0.35) * rad * 0.6, lv - 1);
      }
    };
    for (const [lx, lw, lh] of lobes) {
      const rad = Math.min(lw, lh) * 0.62, n = 2 + Math.round(lh / rad);
      for (let i = 0; i < n; i++) {
        const t = i / (n - 1), y = -lerp(rad * 0.35, lh - rad, t), sp = lw * (1 - 0.65 * t);
        add(lx + (r() - 0.5) * sp, y, rad * (1 - 0.15 * t), 0.3 * (1 - t), 2);
        if (t < 0.6) { add(lx - sp * (0.5 + 0.3 * r()), y + rad * 0.2, rad * 0.75, 0.1, 2); add(lx + sp * (0.5 + 0.3 * r()), y + rad * 0.2, rad * 0.75, 0.1, 2); }
      }
    }
    if (form) form.grow(add, r);
    // thin shelves at both ends, so the base tapers off instead of stopping
    const ends = form ? [] : [Math.min(...lobes.map((l) => l[0] - l[1])), Math.max(...lobes.map((l) => l[0] + l[1]))];
    ends.forEach((e, i) => { const dir = i ? 1 : -1; let x = e - dir * 0.12, q = 0.13 + 0.05 * r(); for (let k = 0; k < 4; k++) { add(x, -q * 0.35, q, 0.12, k < 2 ? 1 : 0); x += dir * q * (0.6 + 0.25 * r()); q *= 0.68; } });
    for (let x = ends[0] + 0.05; x < ends[1]; x += 0.13) add(x, -0.06 - 0.05 * r(), 0.13 + 0.05 * r(), 0.05, 0);
    const N = cols * rows, zb = new Float32Array(N).fill(-9), li = new Float32Array(N), al = new Float32Array(N);
    const sx = (x1 - x0) / cols, sy = (y1 - y0) / rows, L = P.sunAt;
    const wx = new Float32Array(N), wy = new Float32Array(N);
    for (let j = 0; j < rows; j++) for (let i = 0; i < cols; i++) {
      const x = x0 + (i + 0.5) * sx, y = y0 + (j + 0.5) * sy;
      wx[j * cols + i] = x + F.warp * f2(x * 3.4, y * 3.4, seed + 5, 2) + 0.012 * n2(x * 17, y * 17, seed + 15);
      wy[j * cols + i] = y + F.warp * f2(x * 3.4 + 9, y * 3.4, seed + 6, 2) + 0.012 * n2(x * 17, y * 17, seed + 16);
    }
    for (const [pxx, pyy, rad, pz] of puffs) {
      const m = rad * 1.15 + 0.04, i0 = Math.max(0, Math.floor((pxx - m - x0) / sx)), i1 = Math.min(cols - 1, Math.ceil((pxx + m - x0) / sx));
      const j0 = Math.max(0, Math.floor((pyy - m - y0) / sy)), j1 = Math.min(rows - 1, Math.ceil((pyy + m - y0) / sy));
      const soft = (0.014 + rad * 0.1) * F.edge;
      for (let j = j0; j <= j1; j++) for (let i = i0; i <= i1; i++) {
        const k = j * cols + i, dx = wx[k] - pxx, dy = wy[k] - pyy, dd = Math.sqrt(dx * dx + dy * dy);
        const a = sstep(rad + soft * 0.4, rad - soft, dd);
        if (a <= 0) continue;
        al[k] = Math.max(al[k], a);
        const nz = Math.sqrt(Math.max(0.02, 1 - (dd / rad) * (dd / rad))), z = pz + rad * nz;
        const v = (dx / rad) * L[0] + (dy / rad) * L[1] + nz * L[2], b = clamp((z - zb[k]) / 0.05 + 0.5, 0, 1);
        if (b > 0) { li[k] = lerp(li[k], v, zb[k] < -8 ? 1 : b * a); zb[k] = Math.max(zb[k], z); }
      }
    }
    if (F.torn) for (let j = 0; j < rows; j++) for (let i = 0; i < cols; i++) al[j * cols + i] *= sstep(-0.22, 0.26, f2((x0 + i * sx) * 2.3, (y0 + j * sy) * 6.5, seed + 30, 3));
    // coverage-weighted box blur, so the sky never bleeds into the light on the cloud
    const pass = (src, q, n, m, sn, sm) => {
      const o = new Float32Array(N), A = new Float64Array(n + 1), B = new Float64Array(n + 1);
      for (let j = 0; j < m; j++) {
        for (let i = 0; i < n; i++) { const k = j * sm + i * sn, g = al[k] + 1e-4; A[i + 1] = A[i] + src[k] * g; B[i + 1] = B[i] + g; }
        for (let i = 0; i < n; i++) { const a = Math.max(0, i - q), b = Math.min(n, i + q + 1); o[j * sm + i * sn] = (A[b] - A[a]) / (B[b] - B[a]); }
      }
      return o;
    };
    const blur = (src, rad) => { const q = Math.max(1, Math.round(rad)); return pass(pass(src, q, cols, rows, 1, cols), q, rows, cols, cols, 1); };
    const fine = blur(li, cols * 0.006), broad = blur(li, cols * 0.045);
    const c = mk(cols, rows), g = c.getContext('2d'), id = g.createImageData(cols, rows), D = id.data, ramp = P.cloud.map(hx), un = hx(P.under), hz = hx(P.cloudHaze);
    for (let j = 0; j < rows; j++) for (let i = 0; i < cols; i++) {
      const k = j * cols + i;
      if (al[k] <= 0) continue;
      const x = x0 + (i + 0.5) * sx, y = y0 + (j + 0.5) * sy;
      const line = belly * Math.sqrt(Math.max(0, 1 - (x / 1.15) * (x / 1.15))) + F.rough * f1(x * 5, seed + 8, 3);
      const cut = sstep(line + 0.03 * F.edge, line - 0.02 * F.edge, y);
      if (cut <= 0) continue;
      const up = clamp(-y / hiUp, 0, 1);
      let t = P.tone[0] + P.tone[1] * fine[k] + P.tone[2] * broad[k] + P.tone[3] * Math.pow(up, 0.7);
      t = clamp(t, 0, 1) * (ramp.length - 1);
      const q = Math.min(ramp.length - 2, Math.floor(t)), f = t - q, A = ramp[q], B = ramp[q + 1];
      const dk = P.lit * sstep(P.sink, belly * 0.6, y - P.sink * 0.35 * (broad[k] - 0.5));
      const o = k * 4;
      for (let e = 0; e < 3; e++) { let v = lerp(A[e], B[e], f); v = lerp(v, un[e], dk); D[o + e] = lerp(v, hz[e], haze); }
      D[o + 3] = 255 * al[k] * cut;
    }
    g.putImageData(id, 0, 0);
    ctx.save();
    ctx.imageSmoothingEnabled = true;
    ctx.imageSmoothingQuality = 'high';
    ctx.globalAlpha = 1 - haze * 0.35;
    ctx.drawImage(c, cx + x0 * R, base + y0 * R, (x1 - x0) * R, (y1 - y0) * R);
    ctx.restore();
  }

  // grow(add, r) places puffs by hand: add(x, y, radius, depth, generations), y negative upward.
  const BANK = { top: 0.34, low: 0.2, rough: 0.06, edge: 1.5, warp: 0.06, grow(add, r) {
    for (let x = -1.08; x < 1.2;) {
      const q = 0.035 + 0.075 * Math.exp(-(((x + 0.62) / 0.24) ** 2)) + 0.05 * Math.exp(-(((x + 0.12) / 0.16) ** 2)) + 0.062 * Math.exp(-(((x - 0.36) / 0.2) ** 2));
      add(x, -q * (0.5 + 0.5 * r()), q, 0.1 * r(), q > 0.07 ? 1 : 0);
      add(x + q * 0.5, -0.02, q * 0.8, 0, 0);
      x += q * (0.6 + 0.35 * r());
    }
  } };
  const TOWERS = { top: 1.15, low: 0.22, rough: 0.1, edge: 1.3, warp: 0.07, grow(add) {
    [[-0.78, -0.02, 0.1, 0], [-0.6, -0.1, 0.18, 2], [-0.3, -0.2, 0.3, 2], [0.06, -0.12, 0.21, 2], [0.4, -0.14, 0.22, 2], [0.68, -0.07, 0.15, 1], [0.84, -0.02, 0.08, 0],
      [-0.28, -0.42, 0.25, 2], [-0.44, -0.36, 0.17, 1], [-0.2, -0.6, 0.19, 1], [0.46, -0.28, 0.15, 1]].forEach(([x, y, q, lv], i) => add(x, y, q, 0.04 * (i % 3), lv));
  } };
  const SCRAP = { top: 0.6, low: 0.4, rough: 0, edge: 3, warp: 0.07, torn: true, grow(add, r) {
    for (let x = -1; x < 1.05; x += 0.07) {
      const q = 0.05 + 0.15 * Math.exp(-(((x + 0.36) / 0.34) ** 2)) + 0.07 * Math.exp(-(((x - 0.5) / 0.26) ** 2));
      add(x, 0.04 - 0.1 * (x + 0.9) + (r() - 0.5) * q, q * (0.7 + 0.5 * r()), 0.1 * r(), 0);
    }
  } };

  function clouds(ctx, w, h, P) {
    // [x, base, width, belly, haze, seed, lobes or form]; width shrinks with the height of the base above the horizon
    const list = [
      [0.085, 0.4105, 0.15, 0.4, 0.5, 1004, SCRAP],
      [0.735, 0.4085, 0.3, 0.01, 0.46, 1035, BANK],
      [0.55, 0.389, 0.16, 0.015, 0.3, 1066, TOWERS],
      [0.915, 0.366, 0.31, 0.025, 0.2, 1086, [[-0.55, 0.4, 0.34], [0.1, 0.5, 0.56], [0.7, 0.3, 0.3]]],
      [0.16, 0.322, 0.42, 0.035, 0.1, 1117, [[-0.5, 0.45, 0.5], [0.08, 0.4, 0.38], [0.62, 0.36, 0.26]]],
      [0.70, 0.243, 0.66, 0.05, 0, 1148, [[-0.68, 0.3, 0.26], [-0.2, 0.42, 0.56], [0.28, 0.4, 0.74], [0.74, 0.26, 0.34]]],
    ];
    for (const [x, b, wd, belly, haze, seed, shape] of list) { const form = Array.isArray(shape) ? null : shape; cumulus(ctx, w, x * w, b * h, wd * w, form ? [] : shape, seed, P, haze, belly, form); }
  }

  // ---------------------------------------------------------------- trees, elevator, poles

  // A tree is a set of leaf masses [x, y, radius] in tree heights, up from the foot; the habits differ per kind.
  function masses(kind, r) {
    const out = [], lean = (r() - 0.5) * 0.12;
    if (kind === 'poplar') {
      const n = 9;
      for (let i = 0; i < n; i++) { const t = i / (n - 1); out.push([lean * t + (r() - 0.5) * 0.12 * (1 - t), 0.16 + 0.76 * t, 0.145 * Math.pow(Math.sin(Math.PI * (0.2 + 0.72 * t)), 0.7) * (0.8 + 0.4 * r())]); }
    } else if (kind === 'round') {
      const n = 7 + Math.floor(r() * 3), wide = 0.3 + 0.1 * r();
      out.push([lean, 0.56, 0.24]);
      for (let i = 0; i < n; i++) { const a = Math.PI * (-0.12 + (1.24 * (i + 0.6 * r())) / n); out.push([lean + Math.cos(a) * wide, 0.5 + Math.sin(a) * (0.22 + 0.1 * r()), 0.13 + 0.07 * r()]); }
    } else {
      const n = 4 + Math.floor(r() * 3);
      for (let i = 0; i < n; i++) { const t = (i + 0.5) / n - 0.5; out.push([t * 2.1 + (r() - 0.5) * 0.2, 0.3 + 0.3 * r() * (1 - Math.abs(t)), 0.3 + 0.2 * r() - 0.2 * Math.abs(t)]); }
    }
    return out;
  }
  function tree(ctx, x, yb, H, kind, seed, P, pale) {
    const r = rng(seed), ms = masses(kind, r), T = P.tree.map((c) => mix(c, P.far, pale || 0)), q = H;
    const tr = kind === 'shrub' ? 0 : 1;
    if (tr) {
      ctx.fillStyle = css(mix(P.trunk, P.far, pale || 0));
      ctx.beginPath();
      ctx.moveTo(x - q * 0.028, yb); ctx.lineTo(x - q * 0.012, yb - q * 0.5); ctx.lineTo(x + q * 0.012, yb - q * 0.5); ctx.lineTo(x + q * 0.028, yb);
      ctx.fill();
    }
    const path = new Path2D();
    for (const [mx, my, mr] of ms) {
      const cx = x + mx * q, cy = yb - my * q, m = 10 + Math.floor(r() * 4);
      path.moveTo(cx + mr * q, cy);
      path.arc(cx, cy, mr * q, 0, TAU);
      for (let i = 0; i < m; i++) {
        const a = ((i + r()) / m) * TAU, e = mr * q * (0.14 + 0.18 * r()), k = mr * q * (0.9 + 0.12 * r()), ex = cx + Math.cos(a) * k, ey = cy + Math.sin(a) * k;
        path.moveTo(ex + e, ey);
        path.arc(ex, ey, e, 0, TAU);
      }
    }
    const top = yb - q, g = lin(ctx, x + q * 0.28, top, x - q * 0.22, yb, [[0, T[1]], [0.45, mix(T[0], T[1], 0.6)], [1, T[0]]]);
    ctx.save();
    ctx.fillStyle = g;
    ctx.fill(path);
    ctx.clip(path);
    for (const [mx, my, mr] of ms) {
      const cx = x + mx * q, cy = yb - my * q, R = mr * q;
      ctx.fillStyle = css(T[0], 0.45);
      ctx.beginPath();
      ctx.ellipse(cx - R * 0.3, cy + R * 0.62, R * 0.8, R * 0.4, 0.25, 0, TAU);
      ctx.fill();
      for (let i = 0; i < 12; i++) {
        const a = -0.95 + (r() - 0.5) * 2.1, k = R * (0.25 + 0.75 * Math.sqrt(r())), e = R * (0.1 + 0.15 * r());
        ctx.fillStyle = css(T[2], 0.28 + 0.4 * r());
        ctx.beginPath();
        ctx.ellipse(cx + Math.cos(a) * k, cy + Math.sin(a) * k, e * 1.25, e * 0.8, -0.3, 0, TAU);
        ctx.fill();
      }
    }
    ctx.restore();
  }

  // Prisms seen level with the ground, turned by a yaw so the left wall and left roof slopes show behind the gables.
  // Profile points are metres across and up, extruded along depth; m is pixels per metre.
  function elevator(ctx, x, yb, m, P, d) {
    const yaw = 0.52, cy = Math.cos(yaw), sy = Math.sin(yaw);
    const pt = (X, Y, Z) => [x + (X * cy - Z * sy) * m, yb - Y * m];
    const trace = (pts) => { ctx.beginPath(); pts.forEach((p, i) => (i ? ctx.lineTo(p[0], p[1]) : ctx.moveTo(p[0], p[1]))); ctx.closePath(); };
    const poly = (pts, fill) => { trace(pts); ctx.fillStyle = fill; ctx.fill(); ctx.strokeStyle = fill; ctx.lineWidth = Math.max(0.5, 0.07 * m); ctx.lineJoin = 'round'; ctx.stroke(); };
    const seg = (a, b, col, al, wd) => { ctx.strokeStyle = css(col, al); ctx.lineWidth = Math.max(0.5, wd * m); ctx.lineCap = 'butt'; ctx.beginPath(); ctx.moveTo(a[0], a[1]); ctx.lineTo(b[0], b[1]); ctx.stroke(); };
    const siding = (pts, y0, y1, xl, xr, al) => {
      ctx.save(); trace(pts); ctx.clip();
      for (let y = 0.75; y < y1; y += 0.75) if (y > y0) seg([xl, yb - y * m], [xr, yb - y * m], P.woodShade, al, 0.1);
      ctx.restore();
    };
    const wall = (c) => vlin(ctx, yb - 26 * m, yb, [[0, mix(c, P.trim, d ? 0.03 : 0.09)], [0.5, c], [1, mix(c, P.canolaFar, d ? 0.05 : 0.14)]]);
    const block = (cx, hw, eave, peak, z0, z1, base) => {
      const L = cx - hw, Rr = cx + hw, ov = 0.45, sl = (peak - eave) / hw, b = base || 0;
      const side = [pt(L, b, z0), pt(L, eave, z0), pt(L, eave, z1), pt(L, b, z1)];
      const front = [pt(L, b, z0), pt(L, eave, z0), pt(cx, peak, z0), pt(Rr, eave, z0), pt(Rr, b, z0)];
      poly(side, wall(P.woodShade));
      poly(front, wall(P.wood));
      siding(front, b, peak, front[0][0], front[4][0], d ? 0.25 : 0.2);
      ctx.fillStyle = vlin(ctx, yb - eave * m, yb - (eave - 1.1) * m, [[0, P.door, 0.4], [0.5, P.door, 0.16], [1, P.door, 0]]);
      trace([pt(L, eave, z0), pt(L, eave, z1), pt(L, eave - 1.1, z1), pt(L, eave - 1.1, z0)]);
      ctx.fill();
      const z2 = z0 - 0.4, z3 = z1 + 0.4;
      poly([pt(L - ov, eave - ov * sl, z2), pt(cx, peak + 0.12, z2), pt(cx, peak + 0.12, z3), pt(L - ov, eave - ov * sl, z3)], lin(ctx, 0, yb - peak * m, 0, yb - eave * m, [[0, P.roof], [0.5, mix(P.roof, P.roofShade, 0.5)], [1, P.roofShade]]));
      const A = pt(L - ov, eave - ov * sl, z2), B = pt(cx, peak + 0.12, z2), C = pt(Rr + ov, eave - ov * sl, z2);
      ctx.strokeStyle = css(P.trim, d ? 0.7 : 0.9); ctx.lineWidth = Math.max(0.6, 0.26 * m); ctx.lineJoin = 'miter';
      ctx.beginPath(); ctx.moveTo(A[0], A[1]); ctx.lineTo(B[0], B[1]); ctx.lineTo(C[0], C[1]); ctx.stroke();
      seg(pt(Rr, b, z0), pt(Rr, eave - 0.2, z0), P.edge, d ? 0.38 : 0.5, 0.2);
    };
    const pane = (X, Y, hw, hh, z, lit) => {
      const c = lit ? P.window : d ? P.door : '#4C434C';
      if (lit && d) { const g = pt(X, Y, z); glow(ctx, g[0], g[1], 3.6 * m, P.window, 0.5); }
      poly([pt(X - hw - 0.14, Y - hh - 0.14, z), pt(X - hw - 0.14, Y + hh + 0.14, z), pt(X + hw + 0.14, Y + hh + 0.14, z), pt(X + hw + 0.14, Y - hh - 0.14, z)], css(P.trim, d ? 0.6 : 0.85));
      poly([pt(X - hw, Y - hh, z), pt(X - hw, Y + hh, z), pt(X + hw, Y + hh, z), pt(X + hw, Y - hh, z)], css(c));
    };
    const sidePane = (L, Y, z) => poly([pt(L, Y - 0.7, z), pt(L, Y + 0.7, z), pt(L, Y + 0.7, z + 1.1), pt(L, Y - 0.7, z + 1.1)], css(P.door, 0.9));

    block(-9.6, 4, 8.8, 12, 1.5, 14);
    block(0, 5.5, 14.4, 20, 0, 11.5);
    // the head house rides the ridge, flush with the gable, so one wall runs from the ground to its peak
    block(0, 2.25, 24, 26.3, 0, 10, 17.9);
    const join = [pt(-2.1, 18.4, 0), pt(2.1, 18.4, 0), pt(2.1, 17.2, 0), pt(-2.1, 17.2, 0)];
    poly(join, wall(P.wood));
    siding(join, 0, 20, join[0][0], join[1][0], d ? 0.25 : 0.2);
    block(9, 3.5, 4.6, 7.1, 1.5, 10);
    pane(0, 22.6, 0.55, 0.75, 0, true);
    pane(0, 15.6, 0.5, 0.7, 0, false);
    sidePane(-2.25, 22.4, 3.2); sidePane(-2.25, 22.4, 6.6);
    poly([pt(7.1, 0, 1.5), pt(7.1, 3.9, 1.5), pt(10.4, 3.9, 1.5), pt(10.4, 0, 1.5)], css(P.door));
    seg(pt(6.7, 4.05, 1.5), pt(11.6, 4.05, 1.5), P.trim, d ? 0.4 : 0.75, 0.16);
    sidePane(-13.6, 4.4, 5); sidePane(-13.6, 4.4, 9.5);
  }

  // A pole line on the road behind the field, running to a vanishing point on the horizon.
  function poles(ctx, w, h, P, d) {
    const hy = HZ * h, vx = 0.455 * w, r = rng(64), inv = [1.72], at = (t) => vx + 0.46 * w * t, tip = (t) => hy - 0.05 * h * t;
    for (let D = 1; D < 4.3; D += 0.46) inv.push(1 / D);
    const tops = inv.map((t) => [at(t), tip(t), t]);
    for (let i = tops.length - 1; i > 0; i--) {
      const [x, y, t] = tops[i], H = 0.066 * h * t, wd = Math.max(0.5, 0.0052 * w * t), fade = clamp(0.35 + t * 0.9, 0, 1), lean = (r() - 0.5) * 0.02 * H;
      ctx.fillStyle = css(P.pole, fade);
      ctx.beginPath();
      ctx.moveTo(x - wd * 0.34 + lean, y); ctx.lineTo(x + wd * 0.34 + lean, y); ctx.lineTo(x + wd * 0.5, y + H); ctx.lineTo(x - wd * 0.5, y + H);
      ctx.fill();
      ctx.fillRect(x - wd * 2.7 + lean, y + H * 0.07, wd * 5.4, Math.max(0.5, wd * 0.5));
      for (const k of [-2.4, 2.1]) ctx.fillRect(x + k * wd + lean, y + H * 0.035, wd * 0.35, H * 0.04);
    }
    ctx.lineWidth = Math.max(0.45, 0.0011 * w);
    for (const k of [-2.25, 2.3]) for (let i = 0; i < tops.length - 1; i++) {
      const [xa, ya, ta] = tops[i], [xb, yb, tb] = tops[i + 1], wa = 0.0052 * w * ta, wb = 0.0052 * w * tb;
      ctx.strokeStyle = css(P.wire, clamp(0.12 + 0.4 * ta, 0, d ? 0.6 : 0.5));
      ctx.beginPath();
      ctx.moveTo(xa + k * wa, ya + 0.0024 * h * ta);
      ctx.quadraticCurveTo((xa + xb) / 2, (ya + yb) / 2 + 0.016 * h * ((ta + tb) / 2), xb + k * wb, yb + 0.0024 * h * tb);
      ctx.stroke();
    }
  }

  // Low bushes and tree clumps drawn as one uneven silhouette; far enough away that only the outline shows.
  function belt(ctx, x0, x1, yAt, H, seed, w) {
    const r = rng(seed);
    let x = x0, e = 0.55 + 0.3 * r();
    while (x < x1) {
      const t = clamp(Math.min(x - x0, x1 - x) / (H * 1.8), 0, 1);
      e = clamp(e + (r() - 0.5) * 0.6, 0.35, 1);
      const hh = H * e * (0.45 + 0.55 * t), y = yAt(x / w), rr = hh * (0.36 + 0.16 * r()), wide = 1 + 0.7 * r();
      ctx.moveTo(x + rr * wide, y - hh + rr);
      ctx.ellipse(x, y - hh + rr, rr * wide, rr, 0, 0, TAU);
      ctx.moveTo(x + rr * wide * 1.25, y - hh * 0.2);
      ctx.ellipse(x, y - hh * 0.2, rr * wide * 1.25, hh * 0.45, 0, 0, TAU);
      x += rr * (0.7 + 0.8 * r()) + (r() < 0.07 ? H * (0.6 + 1.4 * r()) : 0);
    }
  }

  function farCountry(ctx, w, h, P) {
    const hy = HZ * h, A = (x) => hy + h * (0.0006 + 0.0009 * Math.sin(x * 5.1 + 0.6)), B = (x) => hy + h * (0.0072 + 0.0016 * Math.sin(x * 4.3 + 2.4) + 0.0007 * Math.sin(x * 9.7));
    const C = (x) => hy + h * (0.0128 + 0.0022 * Math.sin(x * 3.1 + 4.4));
    const land = (f, style) => { ctx.fillStyle = style; ctx.beginPath(); ctx.moveTo(0, h * 0.47); for (let i = 0; i <= 60; i++) ctx.lineTo((i / 60) * w, f(i / 60)); ctx.lineTo(w, h * 0.47); ctx.fill(); };
    const clumps = (list, f, col, seed) => { ctx.fillStyle = css(col); ctx.beginPath(); list.forEach(([a, b, H], i) => belt(ctx, a * w, b * w, f, H * h, seed + i * 7, w)); ctx.fill(); };
    clumps([[-0.02, 0.06, 0.0034], [0.09, 0.13, 0.0024], [0.47, 0.56, 0.003], [0.585, 0.61, 0.0042], [0.7, 0.86, 0.0026], [0.93, 1.02, 0.0036]], A, mix(P.farTree, P.far, 0.35), 31);
    land(A, vlin(ctx, hy, hy + 0.01 * h, [[0, P.far], [0.5, mix(P.far, P.mid, 0.3)], [1, mix(P.far, P.mid, 0.6)]]));
    clumps([[0.5, 0.535, 0.0062], [0.64, 0.72, 0.0046], [0.745, 0.765, 0.0066], [0.9, 0.95, 0.005], [0.0, 0.05, 0.0058]], B, P.farTree, 52);
    land(B, vlin(ctx, hy + 0.006 * h, hy + 0.018 * h, [[0, P.mid], [0.5, mix(P.mid, P.mid2, 0.4)], [1, P.mid2]]));
    land(C, vlin(ctx, hy + 0.011 * h, hy + 0.024 * h, [[0, P.mid2], [0.5, mix(P.mid2, P.midTree, 0.16)], [1, mix(P.mid2, P.midTree, 0.3)]]));
  }

  // ---------------------------------------------------------------- blossom

  // Flower heads of the nearest rows: loose masses of petals with green showing between, growing and firming up
  // toward the bottom edge and gone before the middle of the field.
  function blossom(ctx, w, h, P, d) {
    const r = rng(2024), Y0 = 0.8;
    for (let y = Y0; y < 1.03;) {
      const Z = w / ((y - HZ) * h), s = (0.0135 * w) / Z, n = Math.ceil((1.15 * w) / (s * 1.5)), k = Math.pow(sstep(Y0, 1.01, y), 1.2);
      for (let i = 0; i < n; i++) {
        const x = ((i + r()) / n) * 1.1 * w - 0.05 * w, yy = y * h + (r() - 0.5) * s * 1.2, X = (x / w - 0.5) * Z, off = Math.abs(Math.abs(X - bend(Z)) - 0.072);
        const e = s * (0.6 + 0.65 * r()), tone = r(), track = sstep(0.007, 0.013, off), verge = sstep(0.034, 0.016, off) * sstep(0.83, 0.88, y);
        if (r() < 0.12 || track < 0.1) { r(); continue; }
        const patch = 0.75 + 0.5 * n2(X * 5, Z * 5, 88), a = Math.max(k, 0.5 * verge) * track * clamp(patch + 0.3 * verge, 0.3, 1);
        ctx.fillStyle = css(P.gap, a * (d ? 0.25 : 0.3));
        ctx.beginPath(); ctx.ellipse(x - e * 0.25, yy + e * 0.75, e * 1.15, e * 0.6, 0, 0, TAU); ctx.fill();
        ctx.fillStyle = css(mix(P.petal[0], P.petal[1], tone), a * (d ? 0.34 : 0.62));
        ctx.beginPath();
        // the last rows are close enough for the four petals to show
        const near = sstep(0.9, 1.0, y) > r();
        for (let j = 0; near && j < 5; j++) {
          const th = r() * TAU, q = e * 1.05 * Math.sqrt(r()), px = x + Math.cos(th) * q, py = yy + Math.sin(th) * q * 0.72, f = e * (0.3 + 0.14 * r()), ti = r() * TAU;
          for (let v = 0; v < 4; v++) { const b = ti + (v * TAU) / 4, qx = px + Math.cos(b) * f * 0.62, qy = py + Math.sin(b) * f * 0.5; ctx.moveTo(qx + Math.cos(b) * f * 0.52, qy + Math.sin(b) * f * 0.52); ctx.ellipse(qx, qy, f * 0.52, f * 0.38, b, 0, TAU); }
        }
        const m = near ? 0 : 6 + Math.floor(r() * 4);
        for (let j = 0; j < m; j++) {
          const th = r() * TAU, q = e * Math.sqrt(r()) * 0.95, pr = e * (0.2 + 0.2 * r()), px = x + Math.cos(th) * q, py = yy + Math.sin(th) * q * 0.72;
          ctx.moveTo(px + pr, py); ctx.ellipse(px, py, pr, pr * 0.78, th, 0, TAU);
        }
        ctx.fill();
      }
      y += (s * 0.62) / h;
    }
  }

  // ---------------------------------------------------------------- scene

  function firstStars(ctx, w, h) {
    const r = rng(77);
    for (let i = 0; i < 46; i++) {
      const x = r() * w, t = r(), y = h * (0.01 + 0.27 * t), b = Math.pow(r(), 4), e = w * (0.0011 + 0.0017 * b);
      ctx.fillStyle = css('#EDE6FF', (0.3 + 0.6 * b + 0.15 * r()) * (1 - 0.7 * t));
      ctx.beginPath(); ctx.arc(x, y, e, 0, TAU); ctx.fill();
    }
    const vx = 0.2 * w, vy = 0.215 * h;
    glow(ctx, vx, vy, 0.035 * w, '#FFF1D8', 0.5);
    ctx.fillStyle = css('#FFF8E8');
    ctx.beginPath(); ctx.arc(vx, vy, 0.0038 * w, 0, TAU); ctx.fill();
  }

  function render(ctx, w, h, o) {
    const d = !!o.dark, P = d ? DARK : LIGHT, hy = HZ * h;
    fillAll(ctx, w, h, vlin(ctx, 0, hy, P.sky));
    if (d) {
      eglow(ctx, 0.6 * w, hy, 0.95 * w, 0.13 * h, '#FFB46C', 0.5);
      eglow(ctx, 0.6 * w, hy, 0.5 * w, 0.045 * h, '#FFD68E', 0.45);
      firstStars(ctx, w, h);
    }
    clouds(ctx, w, h, P);
    farCountry(ctx, w, h, P);
    const yb = hy + 0.0198 * h, u = 0.0031 * h;
    poles(ctx, w, h, P, d);
    const T = (x, H, kind, seed, pale, dy) => tree(ctx, x * w, yb + (dy || 0) * h, H * u, kind, seed, P, pale);
    T(0.098, 8.5, 'round', 12, 0.2); T(0.125, 12.5, 'poplar', 4, 0.12); T(0.166, 11, 'round', 21, 0.08);
    elevator(ctx, 0.315 * w, yb, u, P, d);
    T(0.147, 7.5, 'round', 33, 0); T(0.112, 4, 'shrub', 41, 0); T(0.178, 3.4, 'shrub', 44, 0);
    T(0.425, 8, 'round', 57, 0.1); T(0.455, 3.4, 'shrub', 61, 0.05); T(0.408, 3, 'shrub', 63, 0);
    const G = groundLayer(w, h, P, d);
    ctx.drawImage(G.c, 0, G.top);
    blossom(ctx, w, h, P, d);
  }

  (window.GUA_ART = window.GUA_ART || []).push({ id: 'canola-sky', render });
})();
