/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

(function () {
  const { rng, h1, h2, n1, f1, n2, f2, worley, mk, mix, css, hx, vlin, glow, eglow, fillAll, stars, sun, moonFace, guaraBlur, field, blit, clamp, lerp, sstep } = window.NAT;

  const DAY = {
    sky: [[0, '#A1B8E3'], [0.3, '#B6C4E8'], [0.55, '#CDCEEB'], [0.75, '#E3D5E8'], [0.9, '#F1DCE2'], [1, '#F7E5DE']],
    water: [[0, '#E8D7E3'], [0.06, '#D0CDE5'], [0.2, '#B0BCDF'], [0.55, '#A5B5DB'], [1, '#9EAFD8']],
    // shade to light; every iceberg tone is picked along this ramp
    ramp: [[0, '#7C98C8'], [0.22, '#9AB0D9'], [0.42, '#BCC8E6'], [0.62, '#DCDEF0'], [0.82, '#F3EEF3'], [1, '#FCF8F2']],
    ice: '#89C8D3', deep: '#599CBB', haze: '#EDDCE4',
    snow: '#D9DFF3', snowHi: '#F6F0F6', snowLo: '#B1BDE0', wall: '#A0C0DC', wallHi: '#C8D5EB', wallLo: '#7CB1CC', shelf: '#89C3D5', dark: '#7C94C8',
  };
  const NIGHT = {
    sky: [[0, '#0D1233'], [0.3, '#191F50'], [0.55, '#2E316B'], [0.75, '#4F4781'], [0.9, '#795D92'], [1, '#9A739B']],
    water: [[0, '#7D6492'], [0.06, '#564E82'], [0.2, '#343970'], [0.55, '#282F61'], [1, '#232A59']],
    ramp: [[0, '#2F3A78'], [0.22, '#454C8C'], [0.42, '#6263A4'], [0.62, '#8782C0'], [0.82, '#AAA2D6'], [1, '#CCC1E6']],
    ice: '#3E7FA3', deep: '#235580', haze: '#77608F',
    snow: '#4B5189', snowHi: '#8F8CC8', snowLo: '#343A74', wall: '#3A558C', wallHi: '#484F8C', wallLo: '#2A5480', shelf: '#2F6C90', dark: '#161C44', lit: '#BDB3E0',
  };

  // ------------------------------------------------------------------ icebergs
  // A berg is a union of convex blocks given by their corners, x to the right, y up, z to the viewer, in units of the berg's
  // width. The front of a convex block is the lowest of its face planes, so depth, light and shadow need no ray marching.
  function hull(pts) {
    const out = [], n = pts.length;
    for (let i = 0; i < n; i++) for (let j = i + 1; j < n; j++) for (let k = j + 1; k < n; k++) {
      const [a, b, c] = [pts[i], pts[j], pts[k]];
      const u = [b[0] - a[0], b[1] - a[1], b[2] - a[2]], v = [c[0] - a[0], c[1] - a[1], c[2] - a[2]];
      let N = [u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]];
      const l = Math.hypot(...N);
      if (l < 1e-7) continue;
      N = N.map((q) => q / l);
      let d = N[0] * a[0] + N[1] * a[1] + N[2] * a[2], lo = 0, hi = 0;
      for (const p of pts) { const e = N[0] * p[0] + N[1] * p[1] + N[2] * p[2] - d; if (e < lo) lo = e; if (e > hi) hi = e; }
      if (hi > 1e-6 && lo < -1e-6) continue;
      if (hi > 1e-6) { N = N.map((q) => -q); d = -d; }
      if (Math.abs(N[2]) < 0.02) N[2] = N[2] < 0 ? -0.02 : 0.02;
      if (!out.some((q) => Math.abs(q[0] - N[0]) + Math.abs(q[1] - N[1]) + Math.abs(q[2] - N[2]) < 0.02)) out.push([N[0], N[1], N[2], d]);
    }
    return out;
  }
  const chaikin = (o) => o.flatMap((a, i) => { const b = o[(i + 1) % o.length]; return [[0.75 * a[0] + 0.25 * b[0], 0.75 * a[1] + 0.25 * b[1]], [0.25 * a[0] + 0.75 * b[0], 0.25 * a[1] + 0.75 * b[1]]]; });
  // distance to the loop o, positive inside
  function edge(o, x, y) {
    let best = 9;
    for (let i = 0; i < o.length; i++) {
      const a = o[i], b = o[(i + 1) % o.length], ex = b[0] - a[0], ey = b[1] - a[1], t = clamp(((x - a[0]) * ex + (y - a[1]) * ey) / (ex * ex + ey * ey), 0, 1);
      best = Math.min(best, Math.hypot(x - a[0] - ex * t, y - a[1] - ey * t));
    }
    return inside([x, y], o) ? best : -best;
  }
  const smin = (a, b, k) => { const q = Math.max(k - Math.abs(a - b), 0) / k; return Math.min(a, b) - q * q * k * 0.25; };

  function ramp(stops) {
    const T = new Float32Array(257 * 3);
    for (let i = 0; i <= 256; i++) {
      const t = i / 256;
      let k = 0;
      while (k < stops.length - 2 && t > stops[k + 1][0]) k++;
      const c = mix(stops[k][1], stops[k + 1][1], sstep(0, 1, (t - stops[k][0]) / (stops[k + 1][0] - stops[k][0])));
      T.set(c, i * 3);
    }
    return T;
  }

  function sculpt(spec, cols, P) {
    const X0 = -0.04, X1 = 1.04, top = spec.top, low = spec.low || 0, W = cols, H = Math.round(cols * (top + low) / (X1 - X0)), s = spec.seed, px = (X1 - X0) / W;
    const Z = new Float32Array(W * H), B = new Float32Array(W * H).fill(-1), M = new Float32Array(W * H);
    const at = (i, j, k) => { const q = clamp(j, 0, H - 1) * W + clamp(i, 0, W - 1); return B[q] > 0 ? Z[q] : Z[k]; };
    // every foot reaches below the waterline, so the roughened outline never lifts off the sea
    const blocks = spec.blocks.map((b) => { const q = hull(b.p.map(([x, y, z]) => [x, y === 0 ? -0.05 : y, z])); return { ...b, f: q.filter((v) => v[2] > 0), r: q.filter((v) => v[2] < 0) }; });
    const tilt = Math.tan(spec.tilt || 0);
    for (let j = 0; j < H; j++) for (let i = 0; i < W; i++) {
      const x = X0 + (i + 0.5) * px, y = top - (j + 0.5) * px, k = j * W + i;
      const w1 = f2(x * 4, y * 4, s, 2) * 0.03 + f2(x * 15, y * 13, s + 1, 3, 0.6) * 0.012, w2 = f2(x * 4 + 9, y * 4, s + 5, 2) * 0.022 + f2(x * 14, y * 14, s + 6, 3, 0.6) * 0.014;
      let best = -9, thick = 0;
      for (const b of blocks) {
        const wa = b.warp == null ? 1 : b.warp, wx = x + wa * w1, wy = y + wa * w2;
        let z = 9, zb = -9;
        for (const q of b.f) { const v = (q[3] - q[0] * wx - q[1] * wy) / q[2]; z = z > 8 ? v : smin(z, v, b.k); }
        for (const q of b.r) zb = Math.max(zb, (q[3] - q[0] * wx - q[1] * wy) / q[2]);
        if (z > zb) {
          thick = Math.max(thick, z - zb);
          best = best > -8 ? -smin(-best, -z, 0.012) : z;
        } else if (best < -8 && z - zb > B[k]) { B[k] = z - zb; Z[k] = z; }
      }
      if (best > -9) { Z[k] = best; B[k] = thick; }
    }
    const on = B.map((v) => (v < 0 ? 0 : 1));
    // blur that ignores the sky around the berg
    const soften = (v, sg) => { const q = guaraBlur(v.map((e, k) => e * on[k]), W, H, sg / px), n = guaraBlur(on, W, H, sg / px); return q.map((e, k) => (on[k] ? e / n[k] : v[k])); };
    Z.set(soften(Z, 0.0032));
    const e0 = Math.max(1, Math.round(0.01 / px));
    for (let j = 0; j < H; j++) for (let i = 0; i < W; i++) {
      const k = j * W + i, gx = (at(i + e0, j, k) - at(i - e0, j, k)) / (2 * e0 * px), gy = (at(i, j - e0, k) - at(i, j + e0, k)) / ((Math.min(j + e0, H - 1) - Math.max(j - e0, 0)) * px), l = Math.hypot(gx, gy, 1);
      if (!on[k]) continue;
      M[k] = clamp(-gy / l * 0.85 + gx / l * 0.45, -1, 1);
    }
    // snow lies on the slopes that face the wind; the steep broken side stays bare
    const snow = soften(soften(M, 0.006).map((v, k) => sstep(0.36, 0.48, v + 0.07 * f2((k % W) * px * 14, Math.floor(k / W) * px * 20, s + 8, 2))), 0.0024);
    // the parts that stand nearer to the eye meet the sea lower in the picture
    const base = new Float32Array(W);
    if (low) {
      const j = Math.round((top - 0.01) / px), sm = Math.round(0.011 / px);
      for (let i = 0; i < W; i++) { let a = 0; for (let e = -sm; e <= sm; e++) { const k = j * W + clamp(i + e, 0, W - 1); a += (on[k] ? clamp(Z[k], 0, 1) : 0) * (1 - Math.abs(e) / (sm + 1)); } base[i] = -0.92 * low * sstep(0.09, 0.36, a / (sm + 1)); }
    }
    const seaAt = (x) => base[clamp(Math.round((x - X0) / px - 0.5), 0, W - 1)];
    // height of the notch the sea has melted into the foot
    const foot = (x) => seaAt(x) + (low ? 0.0145 * clamp(0.25 + 1.9 * f1(x * 9, s + 74, 3), -0.35, 1) : 0.011 * clamp(0.45 + 1.1 * f1(x * 8, s + 71, 3), 0, 1.3));
    const crack = new Float32Array(W * H), band = new Float32Array(W * H);
    for (let j = 0; j < H; j++) for (let i = 0; i < W; i++) {
      const k = j * W + i, x = X0 + (i + 0.5) * px, y = top - (j + 0.5) * px, c = 1 - snow[k];
      if (B[k] < -0.1) continue;
      // melting leaves shallow dimples with sharp crests; calving leaves upright cracks
      const q = worley(x * 17 + 0.7 * n2(x * 12, y * 10, s + 11), y * 10 + 0.6 * n2(x * 12 + 5, y * 10, s + 12), s + 13);
      const xc = (x + 0.006 * n2(x * 9, y * 9, s + 21) + 0.0022 * n2(x * 60, y * 60, s + 23)) * 34, ci = Math.floor(xc), cf = xc - ci;
      const col = (lerp(h1(ci, s + 22), h1(ci + 1, s + 22), sstep(0.8, 1, cf)) - 0.5) * (0.6 + 0.8 * n2(x * 5, y * 7, s + 25));
      for (const o of spec.cracks || []) {
        for (let q = 0, n = o.length - 1; q < n; q++) {
          const [ax, ay] = o[q], ex = o[q + 1][0] - ax, ey = o[q + 1][1] - ay, t = clamp(((x - ax) * ex + (y - ay) * ey) / (ex * ex + ey * ey), 0, 1), d = Math.hypot(x - ax - ex * t, y - ay - ey * t);
          if (d < 0.004) crack[k] = Math.max(crack[k], c * sstep(1, 0.2, d / (0.0004 + 0.0018 * Math.sin(Math.PI * (q + t) / n))) * Math.sin(Math.PI * (q + t) / n));
        }
      }
      const strat = y + x * tilt + 0.006 * n2(x * 7, y * 7, s + 31);
      let st = 0, below = 0;
      for (const l of spec.lines || []) { st += sstep(-0.007, 0.004, strat - l) - sstep(0.004, 0.06, strat - l); below += sstep(0.003, -0.003, strat - l) / spec.lines.length; }
      band[k] = c * (0.6 * n1(strat * 46, s + 33) + 0.9 * col - 0.8 * below);
      const fine = spec.smooth ? 0.3 : 1;
      Z[k] += fine * (c * (0.014 * q * q - 0.003 * crack[k] - 0.006 * st + 0.009 * col + 0.007 * f2(x * 20, y * 16, s + 34, 3, 0.55)) + (1 - c) * (0.004 + 0.044 * f2(x * 5 + y * 6, y * 12 - x * 6, s + 41, 2) + 0.004 * f2(x * 26, y * 40, s + 42, 2)));
      if (!spec.dry) Z[k] -= 0.02 * sstep(0.013, 0.002, y - foot(x));
    }
    const ao = guaraBlur(Z.map((v, k) => (B[k] > 0 ? v : -0.12)), W, H, 0.018 / px);
    const L = [-0.7, 0.5, 0.51], T = ramp(P.ramp), ice = hx(P.ice), deep = hx(P.deep), c = mk(W, H), g = c.getContext('2d'), id = g.createImageData(W, H), D = id.data;
    const e = Math.max(1, Math.round(0.0024 / px)), ss = 0.008 / px, ln = Math.hypot(L[0], L[1]), lx = L[0] / ln, ly = L[1] / ln, lz = L[2] / ln;
    const [lip, far] = (spec.arch || []).map((o) => chaikin(chaikin(o))), near = lip && [Math.min(...lip.map((p) => p[0])) - 0.01, Math.max(...lip.map((p) => p[0])) + 0.01, Math.max(...lip.map((p) => p[1])) + 0.01];
    for (let j = 0; j < H; j++) for (let i = 0; i < W; i++) {
      const k = j * W + i, a = clamp(B[k] / (px * 2.5) + 0.5, 0, 1);
      if (a <= 0) continue;
      const x = X0 + (i + 0.5) * px, y = top - (j + 0.5) * px;
      let hole = 0, wall = 0, inner = 0;
      if (near && x > near[0] && x < near[1] && y < near[2]) {
        const wx = x + 0.003 * n2(x * 40, y * 40, s + 61), wy = y + 0.003 * n2(x * 40, y * 40, s + 62), d1 = edge(lip, wx, wy), d2 = edge(far, wx, wy);
        hole = sstep(-0.0008, 0.0008, d1); wall = sstep(0.0008, -0.0008, d2);
        inner = 0.2 + 0.22 * clamp(d1 / (Math.max(0, d1) + Math.max(0, -d2) + 0.002), 0, 1) + 0.16 * sstep(0, 1, (x - near[0]) / (near[1] - near[0])) + 0.07 * n2(x * 45, y * 26, s + 65);
      }
      const gx = clamp((at(i + e, j, k) - at(i - e, j, k)) / (2 * e * px), -5, 5), gy = clamp((at(i, j - e, k) - at(i, j + e, k)) / (2 * e * px), -5, 5);
      const l = Math.hypot(gx, gy, 1), nl = (-gx * L[0] - gy * L[1] + L[2]) / l, ny = -gy / l;
      let occ = 0;
      for (let q = 1; q <= 34; q++) {
        const si = Math.round(i + lx * q * ss), sj = Math.round(j - ly * q * ss);
        if (si < 0 || sj < 0 || si >= W) break;
        const kk = sj * W + si, t = q * ss * px, over = Z[kk] - (Z[k] + lz * t + 0.006);
        if (B[kk] > 0 && over > 0 && over < 0.3) occ = Math.max(occ, clamp(over / (0.02 + 0.12 * t), 0, 1));
      }
      const open = clamp(0.5 - (ao[k] - Z[k]) * 8, 0, 1), sn = snow[k];
      let v = 0.56 * Math.max(0, nl) * (1 - 0.85 * occ) + 0.19 + 0.14 * ny + 0.14 * open + 0.025 * sn;
      v = clamp(lerp(v + 0.035 * band[k] - 0.05 * crack[k], inner, hole * wall), 0, 1);
      const ti = Math.round(v * 256) * 3;
      // light leaks blue-green through bare ice, most of it in shade and close to the sea
      let gr = (1 - sn) * (0.12 + 0.6 * Math.pow(clamp(1 - y / 0.2, 0, 1), 1.6)) * sstep(0.85, 0.35, v);
      let cr = 0.55 * crack[k] + (1 - sn) * sstep(0.35, 0.05, open) * 0.5 + (spec.dry ? 0 : 0.7) * sstep(0.004, -0.003, y - foot(x));
      let al = a;
      if (hole > 0) {
        gr = lerp(gr, 0.3, hole * wall); cr = lerp(cr, 0.06, hole * wall);
        al *= 1 - hole * (1 - wall);
      }
      if (spec.dry) { gr *= 0.35; cr *= 0.5; al *= sstep(0, spec.bank, y - 0.5 * spec.bank * f1(x * 9, s + 72, 2)); }
      cr = clamp(cr, 0, 0.85);
      for (let q = 0; q < 3; q++) D[k * 4 + q] = lerp(lerp(T[ti + q], ice[q], gr), deep[q], cr);
      if (low) al *= sstep(-px, px, y - seaAt(x));
      D[k * 4 + 3] = 255 * al;
    }
    g.putImageData(id, 0, 0);
    return { c, x0: X0, w: X1 - X0, top, low, px, base };
  }

  const MAIN = {
    seed: 11, top: 0.56, low: 0.02, tilt: 0.17, lines: [0.15, 0.19, 0.3],
    cracks: [[[0.584, 0.432], [0.5775, 0.398], [0.5765, 0.366], [0.566, 0.326], [0.5645, 0.296], [0.555, 0.25]], [[0.866, 0.232], [0.874, 0.196], [0.87, 0.172], [0.884, 0.128]]],
    // the opening, and its far end as seen through the tunnel: lower and further left, so the inner wall thins out down to the sea
    arch: [
      [[0.726, -0.03], [0.734, 0.016], [0.744, 0.043], [0.768, 0.06], [0.795, 0.063], [0.818, 0.052], [0.83, 0.03], [0.84, 0.01], [0.842, -0.03]],
      [[0.726, -0.03], [0.734, 0.014], [0.745, 0.033], [0.764, 0.043], [0.788, 0.044], [0.806, 0.034], [0.82, 0.018], [0.833, 0.004], [0.838, -0.03]],
    ],
    blocks: [
      { k: 0.05, p: [[0, 0, 0], [0.03, 0.02, 0], [0.12, 0.07, -0.04], [0.21, 0.14, -0.1], [0.36, 0.2, -0.12], [0.45, 0.2, -0.1], [0.5, 0, 0], [0.1, 0, 0.18], [0.11, 0.03, 0.17], [0.35, 0, 0.26], [0.35, 0.085, 0.24], [0.28, 0.15, 0.04]] },
      { k: 0.02, p: [[0.27, 0, -0.1], [0.33, 0.21, -0.08], [0.45, 0.35, -0.05], [0.525, 0.465, 0], [0.545, 0.478, 0], [0.6, 0.43, -0.02], [0.655, 0.385, -0.05], [0.705, 0, -0.08], [0.3, 0, 0.2], [0.36, 0.14, 0.16], [0.44, 0, 0.3], [0.455, 0.14, 0.26], [0.525, 0.37, 0.09], [0.66, 0, 0.16]] },
      { k: 0.015, p: [[0.45, 0, 0.22], [0.51, 0.14, 0.15], [0.615, 0, 0.38], [0.566, 0.13, 0.27], [0.565, 0.215, 0.14], [0.635, 0.19, 0.1], [0.665, 0.15, 0.06], [0.7, 0, 0.1], [0.61, 0, 0.29]] },
      { k: 0.02, p: [[0.66, 0, 0.12], [0.67, 0.26, 0], [0.72, 0.185, 0.02], [0.8, 0.15, 0.02], [0.87, 0.16, 0], [0.88, 0, 0.1], [0.66, 0, -0.1], [0.88, 0, -0.1]] },
      { k: 0.015, p: [[0.82, 0, 0.14], [0.8, 0.14, 0.05], [0.838, 0.275, 0.01], [0.85, 0.285, 0.01], [0.872, 0.25, 0], [0.905, 0.13, 0.02], [0.955, 0, 0], [0.87, 0, 0.17], [0.86, 0.12, 0.1], [0.82, 0, -0.1]] },
      { k: 0.03, p: [[0.86, 0, 0.1], [0.9, 0.034, 0.02], [0.96, 0.022, 0], [1.02, 0, 0], [0.95, 0, 0.12], [0.88, 0, -0.1]] },
    ],
  };
  // distant bergs: [x of the left end, width in w, waterline below the horizon in h, haze, shape]
  const FAR = [
    [0.885, 0.27, 0.0075, 0.45, { seed: 47, top: 0.34, tilt: -0.1, lines: [0.06], blocks: [
      { k: 0.02, p: [[0, 0, 0], [0.04, 0.13, 0], [0.1, 0.2, -0.05], [0.45, 0.27, -0.1], [0.72, 0.21, -0.1], [0.8, 0, 0], [0.12, 0, 0.2], [0.14, 0.17, 0.12], [0.5, 0, 0.26], [0.5, 0.2, 0.15]] },
      { k: 0.03, p: [[0.6, 0, 0.1], [0.66, 0.14, 0], [0.85, 0.1, 0], [1, 0, 0], [0.75, 0, 0.2], [0.7, 0, -0.1]] }] }],
    [-0.05, 0.15, 0.005, 0.6, { seed: 53, top: 0.5, tilt: 0.12, lines: [0.1], blocks: [
      { k: 0.03, p: [[0, 0, 0], [0.16, 0.14, 0], [0.4, 0.2, -0.05], [0.66, 0.12, 0], [1, 0, 0], [0.3, 0, 0.2], [0.6, 0, 0.18], [0.4, 0.12, 0.1]] },
      { k: 0.02, p: [[0.5, 0, 0], [0.56, 0.3, 0], [0.64, 0.4, 0], [0.7, 0.33, 0], [0.84, 0, 0], [0.64, 0, 0.14], [0.65, 0.2, 0.08]] }] }],
    [0.295, 0.075, 0.003, 0.72, { seed: 59, top: 0.4, tilt: 0.1, blocks: [
      { k: 0.03, p: [[0, 0, 0], [0.1, 0.2, 0], [0.3, 0.3, 0], [0.62, 0.22, 0], [1, 0, 0], [0.4, 0, 0.2], [0.45, 0.18, 0.12]] }] }],
  ];
  // A pressure ridge: slabs of broken ice thrown up along a line and half buried in drifted snow.
  function rubble(seed, count, top, from, to, bank) {
    const r = rng(seed), blocks = [{ k: 0.03, p: [[0, 0, 0], [0.2, 0.2 * top, 0], [0.55, 0.34 * top, 0], [0.85, 0.16 * top, 0], [1, 0, 0], [0.3, 0, 0.16], [0.75, 0, 0.15], [0.5, 0, -0.1]] }];
    for (let i = 0; i < count; i++) {
      // heaped towards two places, with strays between them
      const t = clamp((i % 3 ? 0.36 : 0.72) + (r() + r() + r() - 1.5) * 0.36, 0.02, 0.98), e = top * (0.4 + 0.6 * Math.sin(Math.PI * t)) * (0.3 + 0.7 * Math.pow(r(), 1.3)), a = r() * 3.1, b = (r() - 0.5) * 1.5, c = 0.2 + r() * 0.5;
      const d = [e * (0.5 + 0.35 * r()), e * (0.14 + 0.12 * r()), e * (0.4 + 0.4 * r())], at = [0.04 + 0.92 * t, e * 0.45, 0.06 + 0.07 * r()], p = [];
      for (let q = 0; q < 8; q++) {
        let [x, y, z] = [q & 1 ? d[0] : -d[0], q & 2 ? d[1] : -d[1], q & 4 ? d[2] : -d[2]].map((v) => v * (0.75 + 0.5 * r()));
        [x, z] = [x * Math.cos(a) + z * Math.sin(a), z * Math.cos(a) - x * Math.sin(a)];
        [x, y] = [x * Math.cos(b) - y * Math.sin(b), x * Math.sin(b) + y * Math.cos(b)];
        [y, z] = [y * Math.cos(c) - z * Math.sin(c), y * Math.sin(c) + z * Math.cos(c)];
        p.push([x + at[0], y + at[1], z + at[2]]);
      }
      if (at[0] > from && at[0] < to) blocks.push({ k: 0.004, warp: 0.3, p });
    }
    return { seed, top: top * 1.25, dry: true, bank, blocks };
  }
  // pieces standing on or between the floes: [x, width in w, foot below the horizon in h, fall from left to right in h, shape]
  const NEARBY = [
    [0.05, 0.1, 0.038, 0, { seed: 67, top: 0.5, tilt: -0.2, lines: [0.12], blocks: [
      { k: 0.03, p: [[0, 0, 0], [0.08, 0.1, 0], [0.2, 0.3, -0.02], [0.3, 0.36, 0], [0.42, 0.24, 0], [0.5, 0, 0], [0.12, 0, 0.16], [0.4, 0, 0.2], [0.3, 0.16, 0.14]] },
      { k: 0.04, p: [[0.36, 0, 0.1], [0.46, 0.16, 0], [0.7, 0.2, 0], [0.9, 0.1, 0], [1, 0, 0], [0.6, 0, 0.22], [0.62, 0.1, 0.16], [0.6, 0, -0.1]] }] }],
    [0.9, 0.06, 0.024, 0, { seed: 71, top: 0.5, tilt: 0.25, blocks: [
      { k: 0.03, p: [[0, 0, 0], [0.2, 0.12, 0], [0.5, 0.2, -0.02], [0.72, 0.4, 0], [0.8, 0.36, 0], [0.92, 0, 0], [0.3, 0, 0.16], [0.7, 0, 0.2], [0.72, 0.2, 0.12]] }] }],
    [0.14, 0.15, 0.1035, 0.008, rubble(999, 10, 0.14, 0, 1, 0.016)],
    [0.55, 0.33, 0.1665, -0.0045, rubble(893, 19, 0.095, 0.2, 0.9, 0.03)],
  ];
  // pieces fallen off the main iceberg, resting against its foot: [left end in its widths, width in w, seed]
  const BITS = [[0.05, 0.026, 3], [0.315, 0.034, 5], [0.372, 0.014, 8], [0.655, 0.016, 12], [0.69, 0.04, 14], [0.905, 0.024, 23]];
  function growler(seed) {
    const r = rng(800 + seed), a = 0.15 + 0.5 * r(), hgt = 0.14 + 0.16 * r(), q = () => hgt * (0.45 + 0.5 * r());
    return { seed, top: 0.4, smooth: true, blocks: [
      { k: 0.08, p: [[0, 0, 0], [0.06 + 0.1 * r(), q(), 0], [a, hgt, -0.04], [a + 0.22, q(), 0], [0.9, 0.5 * q(), 0], [1, 0, 0], [0.15, 0, 0.22], [0.8, 0, 0.2], [a + 0.12, q(), 0.14], [0.5, 0, -0.1]] }] };
  }
  const veil = (P, c, t) => ({ ...P, ramp: P.ramp.map(([k, v]) => [k, mix(v, c, t)]), ice: mix(P.ice, c, t), deep: mix(P.deep, c, t) });

  function drawBerg(ctx, b, x, y, wd, alpha) {
    ctx.save();
    ctx.imageSmoothingQuality = 'high';
    if (alpha != null) ctx.globalAlpha = alpha;
    ctx.drawImage(b.c, x + b.x0 * wd, y - b.top * wd, b.w * wd, (b.top + b.low) * wd);
    ctx.restore();
  }

  // The shadow a piece lays on the snow: its outline tipped over away from the sun, blurred.
  function drawShade(ctx, b, wd, bank, color, alpha) {
    const W = b.c.width, H = b.c.height, src = b.c.getContext('2d').getImageData(0, 0, W, H).data, px = b.w / W, up = Math.round(0.02 / px), tall = up * 3, A = new Float32Array(W * tall);
    for (let j = 0; j < H; j++) {
      const y = b.top - (j + 0.5) * px, dx = Math.round(1.5 * y / px), row = Math.round(up + 0.28 * y / px);
      if (y < 0 || row >= tall) continue;
      for (let i = 0; i + dx < W; i++) { const k = row * W + i + dx; A[k] = Math.max(A[k], src[(j * W + i) * 4 + 3]); }
    }
    const soft = guaraBlur(A, W, tall, 0.005 / px), c = mk(W, tall), g = c.getContext('2d'), id = g.createImageData(W, tall), q = hx(color);
    for (let k = 0; k < soft.length; k++) { id.data[k * 4] = q[0]; id.data[k * 4 + 1] = q[1]; id.data[k * 4 + 2] = q[2]; id.data[k * 4 + 3] = alpha * soft[k]; }
    g.putImageData(id, 0, 0);
    ctx.drawImage(c, b.x0 * wd, -(up * px + bank * 0.8) * wd, b.w * wd, tall * px * wd);
  }

  // ------------------------------------------------------------------ sea ice
  // Floes are outlines on the ground plane. The eye is one unit above the water, so a point (X, Z) at height Y lands on
  // x = 0.5 w + F h X / Z, y = (HZ + F (1 - Y) / Z) h.
  const HZ = 0.4, F = 0.785;
  const ground = (xn, yn, asp) => { const Z = F / (yn - HZ); return [(xn - 0.5) * Z / (F * asp), Z]; };

  // Ice breaks along straight runs that jog aside: halve every side a few times, moving the middle off the line.
  function fracture(p, seed, levels) {
    let o = p;
    for (let l = 0; l < levels; l++) {
      const out = [];
      o.forEach((a, i) => {
        const b = o[(i + 1) % o.length], ex = b[0] - a[0], ez = b[1] - a[1], k = (h2(i, l, seed) - 0.5) * 0.38, t = 0.3 + 0.4 * h2(i, l, seed + 1);
        out.push(a, [a[0] + ex * t - ez * k, a[1] + ez * t + ex * k]);
      });
      o = out;
    }
    return o;
  }
  // A crack: straight runs that jog aside. Cut every run of an open line in a place or two and slide the parts sideways.
  // A jog that runs along the drift (dx, dz) of the far side would pinch the crack shut, so it is left out.
  function broken(p, seed, asp, dx, dz) {
    const r = rng(seed), out = [], seen = ([X, Z], x, z) => [x - X * z / Z, z / Z];
    // sine of the angle between a run and the drift, as seen on screen
    const gap = (at, x, z) => { const [a, b] = seen(at, x, z), [c, d] = seen(at, dx, dz); return Math.abs(a * d - b * c) / (Math.hypot(a, b) * Math.hypot(c, d)); };
    for (let i = 0; i + 1 < p.length; i++) {
      const a = p[i], b = p[i + 1], ex = b[0] - a[0], ez = b[1] - a[1], n = Math.min(2, Math.round(Math.hypot(ex, ez / a[1]) / a[1] * F * asp / 0.075));
      out.push(a);
      for (let q = 0, side = 0.03 * (r() - 0.5); q < n; q++) {
        const t = (q + 0.65 + 0.7 * (r() - 0.5)) / (n + 0.3), jog = (side > 0 ? -1 : 1) * (0.03 + 0.04 * r()), d = 0.035 + 0.045 * r(), e = Math.min(t + d, 0.97) - t;
        const next = [side + jog, side - jog].find((v) => Math.abs(v) < 0.09 && gap(a, ex * e - ez * (v - side), ez * e + ex * (v - side)) > 0.6);
        if (next == null) continue;
        for (const [tt, v] of [[t, side], [t + e, next]]) out.push([a[0] + ex * tt - ez * v, a[1] + ez * tt + ex * v]);
        side = next;
      }
    }
    out.push(p[p.length - 1]);
    return out;
  }
  const worn = (o, win) => o.map((p, i) => {
    let x = 0, z = 0;
    for (let e = -win; e <= win; e++) { const q = o[(i + e + o.length) % o.length]; x += q[0]; z += q[1]; }
    return [x / (2 * win + 1), z / (2 * win + 1)];
  });
  // Move every point of a counterclockwise or clockwise loop outward by fn(point, its outward direction).
  function offset(o, fn, win) {
    const n = o.length;
    let area = 0;
    for (let i = 0; i < n; i++) { const a = o[i], b = o[(i + 1) % n]; area += a[0] * b[1] - b[0] * a[1]; }
    const sg = area > 0 ? 1 : -1;
    return o.map((p, i) => {
      const a = o[(i + n - win) % n], b = o[(i + win) % n], l = (Math.hypot(b[0] - a[0], b[1] - a[1]) || 1) * sg, nx = (b[1] - a[1]) / l, nz = (a[0] - b[0]) / l, e = fn(p, nx, nz);
      return [p[0] + nx * e, p[1] + nz * e];
    });
  }
  // Even spacing on screen, so a long straight side gets as many corners as a short one.
  function resample(o, asp, step) {
    const out = [];
    for (let i = 0; i < o.length; i++) {
      const a = o[i], b = o[(i + 1) % o.length], n = Math.max(1, Math.round(Math.hypot(b[0] - a[0], (b[1] - a[1]) / a[1]) / a[1] * F * asp / step));
      for (let q = 0; q < n; q++) out.push([lerp(a[0], b[0], q / n), lerp(a[1], b[1], q / n)]);
    }
    return out;
  }
  // Chips broken out of an edge: short straight bites of unequal length.
  const chips = (p, s) => {
    let d = 0;
    for (const k of [0.055 * p[1], 0.021 * p[1]]) {
      const n = n2(p[0] / k, p[1] / k, s), m = n2(p[0] / k / 2.7, p[1] / k / 2.7, s + 1);
      d += k * (0.1 * n - 0.24 * sstep(0.1, 0.3, n) * sstep(-0.3, 0.4, m));
    }
    return d;
  };
  function rough(o, size, s, win) {
    return offset(o, (p) => chips(p, s + 9) * clamp(size / (0.12 * p[1]), 0, 1) + size * (0.1 * f2(p[0] / size * 2.2, p[1] / size * 2.2, s, 2) + (0.012 + 0.045 * sstep(0, 0.5, n2(p[0] / size * 3, p[1] / size * 3, s + 7))) * f2(p[0] / size * 8, p[1] / size * 8, s + 3, 2)), win);
  }

  // The outline o at height Y, as a ring when there is an inner outline.
  function fillFloe(g, V, o, Y, style, inner) {
    g.beginPath();
    for (const l of inner ? [o, inner] : [o]) {
      l.forEach((p, i) => { const x = 0.5 * V.w + F * V.h * p[0] / p[1], y = (HZ + F * (1 - Y) / p[1]) * V.h; if (i) g.lineTo(x, y); else g.moveTo(x, y); });
      g.closePath();
    }
    g.fillStyle = style.paint || css(style[0], style[1]);
    g.fill(inner ? 'evenodd' : 'nonzero');
  }

  const tinter = (P, zc) => { const far = sstep(5, 45, zc); return (c, k) => mix(c, P.haze, far * (k == null ? 0.7 : k)); };
  // What a floe does to the water: its foot shows through, and its edge is mirrored.
  function drawFoot(g, V, fl, P) {
    const { o, t, size, z: zc } = fl, wallPx = F * V.h * t / zc, tint = tinter(P, zc), shelf = tint(P.shelf), glass = tint(mix(P.wall, P.dark, 0.45));
    const sn = clamp(Math.round(wallPx / 2.5), 2, 14), rn = clamp(Math.ceil(wallPx / 3), 1, 8);
    if (wallPx > 1.5 && !fl.near) for (let k = sn; k > 0; k--) fillFloe(g, V, offset(o, () => Math.min(0.045, size * 0.08) * k / sn, 3), -0.4 * t * k / sn, [shelf, 0.5 / sn]);
    for (let k = 1; k <= rn; k++) fillFloe(g, V, o, -1.1 * t * k / rn, [glass, 1 - Math.pow(0.4, 1 / rn)]);
  }
  function drawFloe(g, V, fl, P, snow) {
    const { o, t, size, z: zc } = fl, wallPx = F * V.h * t / zc, n = clamp(Math.ceil(wallPx / 1.5), 1, 30), tint = tinter(P, zc);
    // the edge is a stack of slices: blue ice, undercut at the waterline, under a layer of snow
    const cut = n > 3 ? offset(o, () => -Math.min(0.012, size * 0.03), 5) : o;
    for (let k = 0; k < n; k++) {
      const q = k / n;
      fillFloe(g, V, q < 0.3 ? cut : o, q * t, [tint(q > 0.62 ? mix(P.wall, P.wallHi, sstep(0.62, 0.8, q)) : mix(P.wallLo, P.wall, sstep(0, 0.6, q)))]);
    }
    // at night the far pans take the same light as the iceberg beside them
    const top = P.lit && vlin(g, 0.545 * V.h, 0.58 * V.h, [[0, tint(mix(P.snow, P.lit, fl.near ? 0.36 : 0.48), 0.85)], [0.5, tint(mix(P.snow, P.lit, 0.2), 0.85)], [1, tint(P.snow, 0.85)]]);
    fillFloe(g, V, o, t, top ? { paint: top } : [tint(P.snow, 0.85)]);
    if (zc > 40) return;
    if (size / zc * F * V.h > 0.05 * V.w) {
      g.save();
      g.clip();
      g.drawImage(snow, (fl.shift - 0.4) * V.w, HZ * V.h, 1.8 * V.w, V.h - HZ * V.h);
      g.restore();
    }
    // raised pale rim
    const rim = fl.near ? 0.02 : Math.min(0.05, size * 0.09), rn = clamp(Math.round(F * V.h * rim / zc / 2), 2, 14), pale = tint(P.snowHi);
    for (let k = 1; k <= rn; k++) {
      const inner = offset(o, (p, nx, nz) => -rim * 1.45 * Math.pow(k / rn, 1.7) * (fl.near ? clamp(nz * 0.94 - nx * 0.34, 0, 1) : 1) * (0.75 + 0.95 * n2(p[0] / rim * 0.16, p[1] / rim * 0.16, 77)), 6);
      fillFloe(g, V, o, t, [pale, (V.dark ? 0.36 : 0.58) / rn], inner);
    }
  }

  const PAN = [[0.055, 0.508], [0.1, 0.499], [0.21, 0.494], [0.33, 0.496], [0.42, 0.502], [0.445, 0.507], [0.37, 0.514], [0.25, 0.519], [0.13, 0.5175]];
  // The near ice is one sheet that cracked and drifted apart, so both sides of a crack are the same line. In fractions of the
  // frame: the edge against the open water, the long crack from its mouth down, and a branch from the crack's corner FORK.
  const SHORE = [[[-0.4, 0.562], [0.03, 0.552], [0.2, 0.566]], [[0.345, 0.571], [0.38, 0.556], [0.55, 0.545], [0.8, 0.55], [1.1, 0.546], [1.4, 0.6]]];
  const CRACK = [[0.292, 0.583], [0.25, 0.622], [0.272, 0.637], [0.205, 0.69], [0.246, 0.722], [0.238, 0.742], [0.318, 0.815], [0.306, 0.838], [0.372, 0.915], [0.362, 0.945], [0.41, 1.02], [0.43, 1.3]], FORK = 8;
  const BRANCH = [[0.372, 0.915], [0.47, 0.905], [0.5, 0.917], [0.64, 0.897], [0.665, 0.905], [0.8, 0.88], [0.83, 0.886], [1, 0.862], [1.35, 0.82]];
  function sheet(asp) {
    const G = (l) => l.map(([x, y]) => ground(x, y, asp)), back = (l) => l.slice().reverse();
    const B = [0.035, 0.018], C = [0.04, -0.034];
    const c1 = broken(G(CRACK.slice(0, FORK + 1)), 331, asp, ...B), c2 = broken(G(CRACK.slice(FORK)), 332, asp, ...C), br = broken(G(BRANCH), 333, asp, C[0] - B[0], C[1] - B[1]);
    const parts = [
      [[...broken(G([...SHORE[0], CRACK[0]]), 334, asp, 0, 1), ...c1.slice(1), ...c2.slice(1), ...G([[-0.5, 1.3]])], 0, 0],
      [[...broken(G([CRACK[0], ...SHORE[1]]), 335, asp, 0, 1), ...back(br), ...back(c1).slice(1, -1)], ...B],
      [[...br, ...G([[1.5, 1.3]]), ...back(c2).slice(0, -1)], ...C],
    ];
    return parts.map(([o, dx, dz]) => ({ o: worn(resample(o, asp, 0.003), 1).map(([x, z]) => [x + dx, z + dz]), z: Math.min(...o.map((q) => q[1])) + dz, t: 0.024, size: 0.9, shift: 0, near: true }));
  }

  function rayHit(c, dx, dz, o) {
    let best = 1e9;
    for (let i = 0, n = o.length; i < n; i++) {
      const a = o[i], b = o[(i + 1) % n], ex = b[0] - a[0], ez = b[1] - a[1], det = dx * ez - dz * ex;
      if (Math.abs(det) < 1e-12) continue;
      const px = a[0] - c[0], pz = a[1] - c[1], t = (px * ez - pz * ex) / det, v = (px * dz - pz * dx) / det;
      if (t > 0 && v >= 0 && v <= 1 && t < best) best = t;
    }
    return best;
  }
  function inside(c, o) {
    let r = false;
    for (let i = 0, j = o.length - 1; i < o.length; j = i++) if (o[i][1] > c[1] !== o[j][1] > c[1] && c[0] < o[i][0] + (c[1] - o[i][1]) * (o[j][0] - o[i][0]) / (o[j][1] - o[i][1])) r = !r;
    return r;
  }

  // Floes grow from random seeds until they meet a neighbour, so they fit together like broken ice and no two match.
  function pack(asp) {
    const pan = PAN.map(([x, y]) => ground(x, y, asp));
    const big = [{ o: worn(rough(worn(resample(fracture(pan, 330, 4), asp, 0.004), 2), 0.55, 294, 6), 2), z: Math.min(...pan.map((q) => q[1])), t: 0.03, size: 0.9, shift: 0.2 }, ...sheet(asp)];
    const r = rng(907), seeds = [];
    for (let i = 0; i < 2600; i++) {
      const dep = 0.0065 * Math.pow(0.2 / 0.0065, r()), x = -0.12 + 1.24 * r(), rs = 0.01 + 0.2 * Math.pow(r(), 3) * (i < 300 ? 1 : 0.35);
      if (seeds.length > 230) continue;
      // open water in front of the main iceberg, where it is mirrored
      const pool = sstep(0.37, 0.22, Math.abs(x - 0.52 + 0.1 * n1(dep * 130, 908))) * sstep(0.026, 0.034, dep) * sstep(0.1, 0.07, dep);
      if (r() < pool * 0.93 || (dep > 0.016 && dep < 0.036 && Math.abs(x - 0.52) < 0.37 + 0.12 * r())) continue;
      const c = ground(x, HZ + dep, asp), R = rs * c[1] / (F * asp);
      if (big.some((b) => inside(c, b.o)) || seeds.some((q) => Math.hypot(q.c[0] - c[0], q.c[1] - c[1]) < 0.72 * (q.R + R))) continue;
      seeds.push({ c, R });
    }
    const small = seeds.map((q, i) => {
      const n = q.R / q.c[1] > 0.03 ? 96 : 40, rr = new Float32Array(n), gap = q.R * 0.04 + 0.005 * q.c[1] * (0.2 + r()), sides = [];
      for (let k = 0, m = 5 + Math.floor(r() * 4); k < m; k++) sides.push([(k + 0.8 * r()) / m * Math.PI * 2, 0.6 + 0.75 * r()]);
      for (let k = 0; k < n; k++) {
        const th = k / n * Math.PI * 2, dx = Math.cos(th), dz = Math.sin(th);
        let m = 9e9;
        // broken along a few straight fractures
        for (const [fa, fd] of sides) { const co = Math.cos(th - fa); if (co > 0.05) m = Math.min(m, q.R * fd / co); }
        for (const p of seeds) {
          if (p === q) continue;
          const ex = p.c[0] - q.c[0], ez = p.c[1] - q.c[1], D = Math.hypot(ex, ez);
          if (D > (p.R + q.R) * 2) continue;
          const co = (ex * dx + ez * dz) / D;
          if (co > 0.05) m = Math.min(m, ((D * D + q.R * q.R - p.R * p.R) / (2 * D)) / co - gap);
        }
        for (const b of big) m = Math.min(m, rayHit(q.c, dx, dz, b.o) - gap - 0.012 * q.c[1]);
        rr[k] = Math.max(m, q.R * 0.08);
      }
      // a piece squeezed into a sliver looks like a scrap of paper, so let it go
      const lo = Math.min(...rr);
      if (lo < 0.3 * rr.reduce((a, v) => a + v, 0) / n) return null;
      // worn corners
      const win = Math.round(n * 0.03), sm = Array.from(rr, (_, k) => { let a = 0; for (let e = -win; e <= win; e++) a += rr[(k + e + n) % n]; return a / (2 * win + 1); });
      const o = sm.map((m, k) => { const th = k / n * Math.PI * 2; return [q.c[0] + m * Math.cos(th), Math.max(0.9, q.c[1] + m * Math.sin(th))]; });
      return { o: rough(o, q.R, 400 + i * 5, 2), z: q.c[1], t: Math.min(0.03, 0.005 + q.R * 0.13) * (0.7 + 0.6 * r()), size: q.R, shift: 0.7 * r() - 0.35 };
    }).filter(Boolean);
    return { small, big };
  }

  // Wind ridges: centre in fractions of the frame, half length and depth on the ground, strength, bend.
  // Two loose groups and one ridge apart, with open snow between.
  const RIDGES = [
    [0.66, 0.622, 0.52, 0.13, 0.5, 0.06], [0.86, 0.645, 0.2, 0.08, 0.42, -0.05], [0.48, 0.664, 0.17, 0.07, 0.38, 0.05],
    [0.07, 0.752, 0.24, 0.1, 0.46, -0.07],
    [0.8, 0.802, 0.3, 0.085, 0.5, 0.07], [0.62, 0.838, 0.11, 0.05, 0.4, -0.06],
  ];
  function snowRelief(w, h, asp, P) {
    const hi = hx(P.snowHi), lo = hx(P.snowLo), sh = (1 - HZ) * h, cols = 1100, rows = Math.round(cols * sh / (1.8 * w)), S = new Float32Array(cols * rows);
    RIDGES.forEach(([xn, yn, L, D, amp, bend], i) => {
      const [cx, cz] = ground(xn, yn, asp), A = 0.28 + 0.26 * (h1(i, 621) - 0.5), ca = Math.cos(A), sa = Math.sin(A);
      for (let j = 0; j < rows; j++) {
        const Z = F / ((j + 0.5) / rows * (1 - HZ));
        if (Math.abs(Z - cz) > L * sa + 5 * D) continue;
        const soft = Math.max(0.1 * D, 1.4 * Z * Z / F * (1 - HZ) / rows);
        for (let c = 0; c < cols; c++) {
          const X = ((c + 0.5) / cols - 0.5) * 1.8 * Z / (F * asp), s = ((X - cx) * ca + (Z - cz) * sa) / L;
          if (s <= -1 || s >= 1) continue;
          // blunt towards the wind, drawn out to a tail behind
          const body = sstep(-1, -0.3, s) * sstep(1, -0.3, s), d = L * bend * s * s + 0.16 * D * n1(s * 2.3, 630 + i) - (Z - cz) * ca + (X - cx) * sa, e = D * (0.25 + 0.75 * body);
          // the sun stands behind the ridge: a crisp crest, with shade that fades towards the eye
          if (Math.abs(d) < 5 * e) S[j * cols + c] += amp * (P === NIGHT ? 0.85 : 1) * body * lerp(0.5 * Math.exp(Math.min(d, 0) / (1.4 * e)), -Math.exp(-Math.max(d, 0) / e), sstep(-soft, soft, d));
        }
      }
    });
    const c = mk(1.8 * w, sh), g = c.getContext('2d'), rc = mk(cols, rows), rg = rc.getContext('2d'), id = rg.createImageData(cols, rows);
    for (let k = 0; k < S.length; k++) {
      const q = S[k] > 0 ? hi : lo;
      id.data[k * 4] = q[0]; id.data[k * 4 + 1] = q[1]; id.data[k * 4 + 2] = q[2]; id.data[k * 4 + 3] = 255 * Math.min(1, Math.abs(S[k])) * (S[k] > 0 ? 0.5 : 0.4);
    }
    rg.putImageData(id, 0, 0);
    g.drawImage(field(1.8 * w, sh, 260, (uu, vv, out) => {
      const dep = Math.max(0.004, vv * (1 - HZ)), Z = F / dep, X = (uu - 0.5) * 1.8 * Z / (F * asp), k = f2(X * 0.75 + Z * 0.2, Z * 0.8, 614, 2) * sstep(14, 5, Z), q = k > 0 ? hi : lo;
      out[0] = q[0]; out[1] = q[1]; out[2] = q[2]; out[3] = 255 * Math.min(1, Math.abs(k) * 1.6) * (k > 0 ? 0.38 : 0.26);
    }), 0, 0, 1.8 * w, sh);
    g.imageSmoothingQuality = 'high';
    g.drawImage(rc, 0, 0, 1.8 * w, sh);
    return c;
  }

  function render(ctx, w, h, { dark }) {
    const P = dark ? NIGHT : DAY, S = Math.min(w, h), hz = HZ, asp = h / w, V = { w, h, dark };
    fillAll(ctx, w, h, vlin(ctx, 0, hz * h, P.sky));
    const sx = 0.2 * w;
    if (dark) {
      const mx = 0.28 * w, my = 0.155 * h, mr = 0.032 * S;
      ctx.save();
      ctx.beginPath();
      ctx.rect(0, 0, w, h);
      ctx.arc(mx, my, mr, 0, Math.PI * 2);
      // no star shows through the moon's night side
      ctx.clip('evenodd');
      stars(ctx, w, h, S, 501, 190, 0, 0.29, '#EEF0FF', 0.75);
      ctx.restore();
      eglow(ctx, sx, hz * h, 0.95 * w, 0.11 * h, '#F0A9B4', 0.34);
      glow(ctx, mx, my, 0.3 * S, '#C8C0F0', 0.1);
      glow(ctx, mx, my, 3 * mr, '#C8C0F0', 0.1);
      moonFace(ctx, mx, my, mr, '#F6F2E4', 0.24, 112, 0.05, 0.2);
    } else {
      glow(ctx, sx, 0.315 * h, S, '#FCF1E7', 0.55);
      sun(ctx, sx, 0.315 * h, 0.027 * S, '#FCFAF5', '#FCE3D5', 0.2 * S, 0.5);
    }
    const cc = hx(dark ? '#B58BB0' : '#FCF0EB');
    blit(ctx, field(w, 0.36 * h, 220, (u, v, out) => {
      const x = u * 1.5 + 0.3 * v, n = f2(x * 1.1 + 4, v * 9 - u * 1.3 + 0.5 * n2(x * 2.2, v * 5, 641), 642, 3, 0.55);
      out[0] = cc[0]; out[1] = cc[1]; out[2] = cc[2];
      out[3] = 255 * (dark ? 0.2 : 0.42) * sstep(0.0, 0.55, n) * sstep(0.28, 0.6, v) * sstep(1, 0.8, v);
    }), 0, 0, w, 0.36 * h);
    ctx.fillStyle = vlin(ctx, hz * h, h, P.water);
    ctx.fillRect(0, hz * h, w, h - hz * h);
    eglow(ctx, sx, (hz + 0.002) * h, 0.5 * w, 0.05 * h, dark ? '#E8A6BC' : '#FCF3EB', dark ? 0.35 : 0.6);

    // less contrast under the messages, where the only water is in the cracks
    const calm = { ...P }, lift = dark ? 0.45 : 0.3;
    for (const q of ['wall', 'wallHi', 'wallLo', 'dark']) calm[q] = mix(P[q], P.snow, 0.3);
    ctx.fillStyle = vlin(ctx, 0.57 * h, h, [[0, P.snow, 0], [0.1, P.snow, lift], [0.8, P.snow, lift], [1, P.snow, 0.5 * lift]]);
    ctx.fillRect(0, 0.57 * h, w, 0.43 * h);

    const { small, big } = pack(asp), snow = snowRelief(w, h, asp, P);
    const all = small.concat(big).sort((a, b) => b.z - a.z), zb = F / 0.03;
    const afloat = (b, x, y, wd) => {
      ctx.save();
      ctx.translate(0, 2 * y);
      ctx.scale(1, -1);
      drawBerg(ctx, b, x, y, wd, 0.3);
      ctx.restore();
      drawBerg(ctx, b, x, y, wd);
    };
    for (const [x, wd, dep, hz1, spec] of FAR) {
      const b = sculpt(spec, Math.round(1400 * wd) + 120, veil(P, P.haze, hz1)), y = (hz + dep) * h;
      afloat(b, x * w, y, wd * w);
    }
    for (const fl of all) if (fl.z >= zb) { drawFoot(ctx, V, fl, P); drawFloe(ctx, V, fl, P, snow); }
    ctx.fillStyle = vlin(ctx, (hz - 0.035) * h, (hz + 0.03) * h, [[0, P.haze, 0], [0.5, P.haze, 0.35], [0.62, P.haze, 0.3], [1, P.haze, 0]]);
    ctx.fillRect(0, (hz - 0.035) * h, w, 0.065 * h);

    const m = sculpt(MAIN, 1000, P), bx = 0.17 * w, by = 0.43 * h, bw = 0.7 * w;
    // mirror image, broken into drifting rows
    const rh = 0.17 * h, rc = mk(w, rh), rg = rc.getContext('2d'), rows = 150, mtop = m.top + 2 * m.low, mh = mtop * bw, mc = mk(m.w * bw, mh), mg = mc.getContext('2d');
    // every column is mirrored at its own waterline
    const ms = mk(m.c.width, Math.round(mtop / m.px)), mq = ms.getContext('2d');
    m.base.forEach((v, i) => mq.drawImage(m.c, i, 0, 1, m.c.height, i, 2 * (m.low + v) / m.px, 1, m.c.height));
    mg.imageSmoothingQuality = 'high';
    mg.translate(0, mc.height);
    mg.scale(1, -1);
    mg.drawImage(ms, 0, 0, mc.width, mc.height);
    for (let i = 0; i < rows; i++) {
      const y0 = i / rows, y1 = (i + 1) / rows, src = y0 * rh / mh * mc.height, sh = rh / rows / mh * mc.height;
      const dx = (n1(i * 0.45, 71) * 0.004 + n1(i * 0.13, 72) * 0.004) * w * (0.2 + y0);
      if (src + sh > mc.height) break;
      rg.drawImage(mc, 0, src, mc.width, sh, bx + m.x0 * bw + dx, y0 * rh, m.w * bw, (y1 - y0) * rh + 0.6);
    }
    rg.globalCompositeOperation = 'source-atop';
    rg.fillStyle = css(mix(P.water[2][1], P.dark, 0.35), 0.42);
    rg.fillRect(0, 0, w, rh);
    rg.globalCompositeOperation = 'destination-in';
    rg.fillStyle = vlin(rg, 0, rh, [[0, '#000000', 0.85], [0.4, '#000000', 0.55], [0.8, '#000000', 0.15], [1, '#000000', 0]]);
    rg.fillRect(0, 0, w, rh);
    ctx.drawImage(rc, 0, by);
    drawBerg(ctx, m, bx, by, bw);
    for (const [x, wd, seed] of BITS) afloat(sculpt(growler(seed), Math.round(1500 * wd) + 50, P), bx + x * bw, by - m.base[Math.round((x + wd / 1.4 - m.x0) / m.px)] * bw + 0.0012 * h, wd * w);
    for (const fl of all) if (fl.z < zb) drawFoot(ctx, V, fl, fl.near ? calm : P);
    const stand = NEARBY.map(([x, wd, dep, lean, spec]) => ({ z: spec.dry ? -1 : F / dep, bank: spec.bank, x, wd, dep, lean, b: sculpt(spec, Math.round(900 * wd) + 260, spec.dry ? veil(P, P.snow, 0.2) : veil(P, P.haze, 0.2)) }));
    for (const fl of all.concat(stand.filter((q) => q.z > 0)).sort((p, q) => q.z - p.z)) {
      if (fl.z >= zb) continue;
      if (fl.b) afloat(fl.b, fl.x * w, (hz + fl.dep) * h, fl.wd * w); else drawFloe(ctx, V, fl, fl.near ? calm : P, snow);
    }
    for (const q of stand) if (q.z < 0) {
      ctx.save();
      ctx.transform(1, q.lean * h / (q.wd * w), 0, 1, q.x * w, (hz + q.dep) * h);
      drawShade(ctx, q.b, q.wd * w, q.bank, P.snowLo, dark ? 0.75 : 0.8);
      drawBerg(ctx, q.b, 0, 0, q.wd * w);
      ctx.restore();
    }
  }

  (window.GUA_ART = window.GUA_ART || []).push({ id: 'polar-ice', name: 'Polar Ice', render });
})();
