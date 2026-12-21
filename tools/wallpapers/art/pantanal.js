/* Copyright 2026 Gua

SPDX-License-Identifier: AGPL-3.0-only
Please see LICENSE files in the repository root for full details. */

(function () {
  const N = window.NAT;
  const { rng, mix, css, vlin, glow, eglow, mk, clamp, lerp, sstep, n2, f1 } = N;

  // The plate is drawn in a 1290 x 2796 frame and scaled to the canvas. WL is the waterline; the shader's hz mirrors at it.
  const W = 1290, H = 2796, WL = 0.42 * H, SUN = [612, 1012, 37];
  const RAD = Math.PI / 180, UP = -Math.PI / 2;

  const DAY = {
    sky: [[0, '#D9E6EB'], [0.3, '#E3EBEA'], [0.55, '#F0EBDF'], [0.78, '#F8E3C8'], [1, '#F9D8B4']],
    sun: '#FFF9EC', halo: '#FFEBC8',
    far: ['#D3CFB9', '#CCCBB5', '#C5C8B2'],
    mid: { back: '#C2CBB9', dark: '#A9BAA9', mid: '#B1C0AE', light: '#BCC9B4', warm: '#D3CFAE', trunk: '#ABB7A6', skirt: '#BDBBA5', dead: '#C7C0A8' },
    near: { back: '#8FA592', dark: '#58745F', mid: '#68846D', light: '#7F9A7C', warm: '#B9B57F', trunk: '#75806F', skirt: '#9A8E70', dead: '#AD9F7E', rim: '#E2CD98' },
    bloom: { dark: '#BC858A', mid: '#D3A09F', light: '#E6BDB2' },
    ground: ['#8A9F85', '#768D75', '#889B7C'], reed: '#68846D', reedLight: '#9DAC7E', umbel: '#A6AC7C',
    mist: '#F9ECD9', mistA: 0.62,
    water: [[0, '#F3E2CB'], [0.12, '#EEE7D9'], [0.4, '#C7DEE4'], [0.75, '#B9D7E0'], [1, '#A6CAD6']],
    sunrise: '#FCE2BE', shallow: '#E7E9DE', deep: '#D6E3E2', tint: [0.3, 0.5, 0.86], line: '#FFF6E6',
    pad: ['#B7CDB8', '#C6D8C2', '#A6C0A8'], petal: '#B7A3CC', leafy: ['#6E8D70', '#7F9C7C', '#93AC88'],
    bird: ['#F7F3EA', '#4D5F57', '#C0705E', '#5B6B60']
  };
  const NIGHT = {
    sky: [[0, '#080E1D'], [0.28, '#0E1A30'], [0.55, '#182B44'], [0.8, '#234056'], [1, '#305261']],
    far: ['#284756', '#24414F', '#203B49'],
    mid: { back: '#1C3444', dark: '#142936', mid: '#172D3A', light: '#1A3240', warm: '#1C3542', trunk: '#152936', skirt: '#182E3A', dead: '#1A313D' },
    near: { back: '#14262F', dark: '#060E14', mid: '#09161D', light: '#0E1E26', warm: '#12242B', trunk: '#0B181F', skirt: '#0D1A20', dead: '#122128', rim: '#1F3A42' },
    bloom: { dark: '#191C2C', mid: '#23253A', light: '#2E2E47' },
    ground: ['#0E1C24', '#09141B', '#0B171D'], reed: '#08131A', reedLight: '#10222A', umbel: '#142930',
    mist: '#29475A', mistA: 0.5,
    water: [[0, '#1F3A49'], [0.12, '#162B3B'], [0.4, '#0F1E2E'], [0.75, '#0B1623'], [1, '#08111B']],
    deep: '#0B1623', tint: [0.22, 0.45, 0.88], line: '#3B5F6E',
    pad: ['#10242B', '#15303A', '#0D1D24'], petal: '#3B3A5A', leafy: ['#0A171C', '#0E1F26', '#12272E'],
    bird: ['#566E7A', '#0A141A', '#4A2C30', '#0A141A']
  };

  // ------------------------------------------------------------ strokes; all wind the same way, so overlaps never cut holes

  function blade(g, x0, y0, x1, y1, wd, bx, by) {
    const dx = x1 - x0, dy = y1 - y0, l = Math.hypot(dx, dy) || 1, nx = (-dy / l) * wd * 0.5, ny = (dx / l) * wd * 0.5;
    const mx = x0 + dx * 0.45 + (bx || 0), my = y0 + dy * 0.45 + (by || 0);
    g.moveTo(x0 + nx * 0.45, y0 + ny * 0.45);
    g.lineTo(x0 - nx * 0.45, y0 - ny * 0.45);
    g.lineTo(mx - nx, my - ny);
    g.lineTo(x1, y1);
    g.lineTo(mx + nx, my + ny);
    g.closePath();
  }
  function leaf(g, x, y, a, l, wd) {
    const c = Math.cos(a) * l, s = Math.sin(a) * l, nx = -Math.sin(a) * wd * 0.5, ny = Math.cos(a) * wd * 0.5;
    g.moveTo(x, y);
    g.lineTo(x + c * 0.28 - nx * 0.86, y + s * 0.28 - ny * 0.86);
    g.lineTo(x + c * 0.6 - nx * 0.8, y + s * 0.6 - ny * 0.8);
    g.lineTo(x + c, y + s);
    g.lineTo(x + c * 0.6 + nx * 0.8, y + s * 0.6 + ny * 0.8);
    g.lineTo(x + c * 0.28 + nx * 0.86, y + s * 0.28 + ny * 0.86);
    g.closePath();
  }
  function limb(g, x0, y0, cx, cy, x1, y1, w0, w1) {
    const L = [], R = [], n = 9;
    for (let i = 0; i <= n; i++) {
      const t = i / n, q = 1 - t, x = q * q * x0 + 2 * q * t * cx + t * t * x1, y = q * q * y0 + 2 * q * t * cy + t * t * y1;
      const tx = q * (cx - x0) + t * (x1 - cx), ty = q * (cy - y0) + t * (y1 - cy), l = Math.hypot(tx, ty) || 1, wd = lerp(w0, w1, Math.pow(t, 0.8)) / 2;
      L.push([x + (ty / l) * wd, y - (tx / l) * wd]);
      R.push([x - (ty / l) * wd, y + (tx / l) * wd]);
    }
    g.moveTo(L[0][0], L[0][1]);
    for (let i = n; i >= 0; i--) g.lineTo(R[n - i][0], R[n - i][1]);
    for (let i = n; i > 0; i--) g.lineTo(L[i][0], L[i][1]);
    g.closePath();
  }
  const paint = (g, col, fn) => { g.fillStyle = css(col); g.beginPath(); fn(); g.fill(); };

  // ------------------------------------------------------------ palms

  // One caranda leaf: pleated segments joined in the inner half and free at the tips.
  function fan(g, x, y, ang, r, squash, half, n, sag, rnd, even) {
    const c = Math.cos(ang), s = Math.sin(ang), web = [];
    for (let i = 0; i < n; i++) {
      const a = lerp(-half, half, (i + 0.5) / n) + (rnd() - 0.5) * 0.08;
      const len = r * (0.64 + 0.36 * Math.cos(a * 0.7)) * (0.84 + 0.24 * rnd());
      const lx = Math.cos(a), ly = Math.sin(a) * squash, ux = c * lx - s * ly, uy = s * lx + c * ly;
      const wd = (2.05 * half * r * 0.45 / n) * (0.55 + 0.45 * squash);
      if (even === undefined || (i & 1) === even) blade(g, x, y, x + ux * len, y + uy * len + sag * len * (0.6 + 0.6 * rnd()), wd, 0, -sag * len * 0.05);
      else rnd();
      web.push([x + ux * len * 0.42, y + uy * len * 0.42 + sag * len * 0.08]);
    }
    if (even !== undefined) return;
    g.moveTo(x, y);
    for (let i = n - 1; i >= 0; i--) g.lineTo(web[i][0], web[i][1]);
    g.closePath();
  }

  // o.full is how many leaves the crown still holds, o.wind how far they all lean one way.
  function caranda(g, x, yb, ht, R, seed, P, o) {
    o = o || {};
    const r = rng(seed), detail = o.detail == null ? 1 : o.detail, lean = (o.lean || 0) * ht, full = o.full || 1, wind = o.wind || 0;
    const cx = x + lean, cy = yb - ht, side = SUN[0] > cx ? 1 : -1, near = 1 - sstep(150, 620, Math.abs(SUN[0] - cx));
    const tw = (o.trunk || 0.115) * R, sx = 0.94 + 0.16 * r(), sy = 0.92 + 0.14 * r();
    const n = detail > 0.6 ? 15 : detail > 0.3 ? 11 : 8;
    const one = (col, th, rp, rb, sq, half, hi) => {
      const off = Math.atan2(Math.sin(th - UP), Math.cos(th - UP)), aoff = Math.abs(off);
      const px = cx + Math.cos(th) * rp * sx + wind * rp * 0.25, py = cy + Math.sin(th) * rp * sy + rp * 0.1 * sstep(0.8, 1.8, aoff);
      const bend = Math.sign(off) * sstep(0.4, 2.0, aoff) * 0.5 + wind * 0.35 * Math.cos(off);
      const sd = (r() * 1e9) | 0, ang = th + bend + (r() - 0.5) * 0.5, sag = 0.05 + 0.2 * sstep(0.6, 2.2, aoff) * (0.4 + 0.6 * r());
      paint(g, col, () => {
        limb(g, cx, cy + R * 0.1, (cx + px) / 2, (cy + py) / 2 - rp * 0.08, px, py, R * 0.05, R * 0.03);
        fan(g, px, py, ang, rb, sq, half, n, sag, rng(sd));
      });
      if (hi) paint(g, hi, () => fan(g, px, py, ang, rb * 0.97, sq, half, n, sag, rng(sd), 1));
    };
    for (let i = 0, m = Math.round(6 * full * (0.5 + 0.5 * detail)); i < m; i++) {
      one(P.back, UP + lerp(-2.0, 2.0, (i + 0.5) / m) + (r() - 0.5) * 0.6, R * (0.42 + 0.2 * r()), R * (0.36 + 0.1 * r()), 0.5 + 0.45 * r(), 1.5);
    }

    const bx = x + lean * 0.2 + (o.bow || 0) * ht;
    paint(g, P.trunk, () => limb(g, x, yb + 6, bx, yb - ht * 0.5, cx, cy, tw * 1.3, tw * 0.84));
    if (P.rim && detail > 0.6) {
      g.save(); g.globalAlpha = 0.22 + 0.45 * near;
      paint(g, P.rim, () => limb(g, x + side * tw * 0.42, yb - ht * 0.12, bx + side * tw * 0.36, yb - ht * 0.5, cx + side * tw * 0.34, cy + R * 0.34, tw * 0.2, tw * 0.04));
      g.restore();
    }

    // Dead leaves hang folded against the trunk below the crown.
    const sk = o.skirt || 0;
    for (let i = 0, m = Math.round(sk * 12); i < m; i++) {
      const t = 1 - i / m, s = r() < 0.5 ? 1 : -1, y0 = cy + R * (0.12 + t * sk * 0.95), x0 = cx + s * R * (0.04 + 0.12 * r()) - lean * ((y0 - cy) / ht);
      const a = Math.PI / 2 - s * (0.05 + 0.55 * r() * (1 - 0.5 * t)), sd = (r() * 1e9) | 0;
      paint(g, i % 3 ? P.skirt : P.dead, () => fan(g, x0, y0, a, R * (0.36 + 0.26 * r()), 0.75, 0.42, Math.round(n * 0.5), 0.12, rng(sd)));
    }

    for (let i = 0, m = 2 + ((r() * 3) | 0); i < m; i++) {
      const s = r() < 0.5 ? 1 : -1;
      one(r() < 0.6 ? P.dark : P.skirt, Math.PI / 2 - s * (0.35 + 0.75 * r()), R * (0.3 + 0.25 * r()), R * (0.34 + 0.12 * r()), 0.6, 0.95);
    }
    const m = Math.round((7.6 + 2 * r()) * full * (0.75 + 0.25 * detail)), ph = (r() - 0.5) * 0.4, ord = [];
    for (let i = 0; i < m; i++) ord.push([i, r()]);
    ord.sort((a, b) => a[1] - b[1]);
    for (const [i] of ord) {
      const th = UP + ph + lerp(-1.95, 1.95, (i + 0.5) / m) + (r() - 0.5) * 0.42;
      const lit = clamp(Math.cos(th) * side * 0.7 + 0.2 + (r() - 0.5) * 0.5, 0, 1);
      const col = mix(r() < 0.5 ? P.dark : P.mid, P.warm, lit * (0.12 + 0.5 * near));
      one(col, th, R * (0.44 + 0.24 * r()), R * (0.38 + 0.16 * r()), 0.5 + 0.5 * r(), 1.4 + 0.5 * r(), detail > 0.6 ? mix(col, P.light, 0.5) : 0);
    }
    for (let i = 0, k = Math.round(4.6 * detail * full); i < k; i++) {
      const th = UP + lerp(-2.2, 2.2, (i + 0.5) / k) + (r() - 0.5) * 0.8, col = i % 3 === 1 ? P.mid : P.dark;
      one(col, th, R * (0.16 + 0.2 * r()), R * (0.3 + 0.12 * r()), 0.65 + 0.35 * r(), 1.6, mix(col, P.light, 0.4));
    }
  }

  // A pinnate frond: leaflets on both sides of an arching midrib, hanging more toward the tip.
  function frond(g, x, y, a, L, droop, n, width, plume, rnd) {
    const ca = Math.cos(a), sa = Math.sin(a), arch = 0.3 * (ca < 0 ? -1 : 1) * Math.exp(-ca * ca * 9);
    const at = (t) => [x + ca * L * t + arch * L * t * t, y + sa * L * t + droop * L * t * t * (0.6 + 0.4 * t)];
    const mid = at(0.5), end = at(1);
    limb(g, x, y, 2 * mid[0] - (x + end[0]) / 2, 2 * mid[1] - (y + end[1]) / 2, end[0], end[1], L * 0.03, L * 0.008);
    for (let i = 0; i < n; i++) {
      const t = 0.14 + 0.86 * (i + 0.3 * rnd()) / n, p = at(t), q = at(Math.min(1.02, t + 0.02)), dir = Math.atan2(q[1] - p[1], q[0] - p[0]);
      const len = L * width * Math.pow(Math.sin(Math.PI * clamp(0.12 + 0.8 * t, 0, 1)), 0.7) * (0.8 + 0.35 * rnd());
      for (let s = -1; s <= 1; s += 2) {
        const b = dir + s * (0.95 - 0.45 * t + plume * (rnd() - 0.5)), ex = p[0] + Math.cos(b) * len, ey = p[1] + Math.sin(b) * len + len * 0.28;
        blade(g, p[0], p[1], ex, ey, L * 0.021, 0, -len * 0.05);
      }
    }
  }
  function feather(g, x, yb, ht, L, seed, P, o) {
    const r = rng(seed), lean = (o.lean || 0) * ht, cx = x + lean, cy = yb - ht, tw = o.trunk * L, side = SUN[0] > cx ? 1 : -1, m = o.n, list = [];
    const near = 1 - sstep(200, 700, Math.abs(SUN[0] - cx)), nb = Math.round(m * 0.35);
    for (let i = 0; i < m; i++) list.push([lerp(-o.open, o.open, (i + 0.5) / m) + (r() - 0.5) * 0.24, r()]);
    list.sort((p, q) => p[1] - q[1]);
    list.forEach((f, i) => {
      if (i === nb) {
        paint(g, P.trunk, () => limb(g, x, yb + 8, x + lean * 0.3, yb - ht * 0.5, cx, cy - L * 0.02, tw, tw * 0.8));
        // Old leaf bases swell the trunk where the fronds leave it.
        paint(g, mix(P.trunk, P.dark, 0.5), () => { for (let k = 0; k < 9; k++) { const s = k & 1 ? 1 : -1, y = cy + L * (0.015 * k - 0.02); leaf(g, cx - lean * (y - cy) / ht, y + L * 0.05, UP + s * (0.5 + 0.04 * k), L * 0.13, L * 0.03); } });
      }
      const th = UP + f[0], k = Math.abs(f[0]) / o.open;
      const lit = clamp(Math.cos(th) * side * 0.6 + 0.25 + (r() - 0.5) * 0.4, 0, 1);
      const col = i < nb ? mix(P.back, P.light, 0.35) : mix(i % 2 ? P.dark : P.mid, P.warm, lit * (0.1 + 0.45 * near));
      paint(g, col, () => frond(g, cx, cy, th, L * (0.8 + 0.34 * r()) * (1 - 0.12 * k), lerp(o.droop[0], o.droop[1], k) + 0.16 * (r() - 0.5), o.leaflets, o.width, o.plume, r));
    });
  }

  // ------------------------------------------------------------ broadleaf trees

  // Leafy twig ends, the unit every crown is built from.
  function spray(g, x, y, a, l, ls, rnd) {
    const n = 6 + ((rnd() * 3) | 0), bend = (rnd() - 0.5) * 0.7;
    for (let i = 0; i < n; i++) {
      const t = (i + 0.6) / n, b = a + bend * t, px = x + Math.cos(b) * l * t, py = y + Math.sin(b) * l * t, s = i & 1 ? 1 : -1;
      leaf(g, px, py, b + (i === n - 1 ? 0 : s * (0.65 + 0.5 * rnd())) + 0.12, ls * (0.8 + 0.5 * rnd()), ls * 0.36);
    }
  }
  function foliage(g, pads, P, ls, dens, seed, core) {
    const r = rng(seed);
    pads.forEach((p, k) => {
      // Larger leaves in the shade behind keep the middle of a crown from breaking into speckle.
      paint(g, mix(P.dark, P.back, core), () => {
        for (let i = 0, m = Math.round(dens * (0.35 + 1.8 * core) * p.rx * p.ry / (ls * ls)); i < m; i++) {
          const a = r() * Math.PI * 2, d = Math.pow(r(), 0.6) * 0.8, ux = Math.cos(a) * d, uy = Math.sin(a) * d - 0.08;
          spray(g, p.x + ux * p.rx, p.y + uy * p.ry, Math.atan2(uy * p.ry - p.ry * 0.5, ux * p.rx) + (r() - 0.5) * 1.4, ls * 2.4, ls * 1.3, r);
        }
      });
      const buckets = [[], [], [], []], side = SUN[0] > p.x ? 1 : -1, near = 1 - sstep(120, 560, Math.abs(SUN[0] - p.x));
      const n = Math.round(dens * 2.1 * p.rx * p.ry / (ls * ls));
      for (let i = 0; i < n; i++) {
        const a = r() * Math.PI * 2, d = Math.pow(r(), 0.46), ux = Math.cos(a) * d, uy = Math.sin(a) * d;
        const hole = n2(p.x * 0.01 + ux * 2.3, uy * 2.3 + k * 7, seed + 5);
        if (hole < -0.3 - 0.2 * (1 - d) || (uy > 0.3 && r() < 0.6)) { r(); r(); continue; }
        const x = p.x + ux * p.rx, y = p.y + uy * p.ry, out = Math.atan2(uy * p.ry - p.ry * 0.7, ux * p.rx) + (r() - 0.5) * 1.1;
        const v = -uy * 0.75 + ux * side * 0.3 + (r() - 0.5) * 0.7;
        const b = v < -0.1 ? 0 : v < 0.42 ? 1 : v < 0.9 || near < 0.15 || ux * side < 0 ? 2 : 3;
        buckets[b].push([x, y, out]);
      }
      const cols = [P.dark, P.mid, mix(P.mid, P.light, 0.75), mix(P.light, P.warm, 0.15 + 0.4 * near)];
      buckets.forEach((b, i) => paint(g, cols[i], () => { for (const s of b) spray(g, s[0], s[1], s[2], ls * 2.5, ls, r); }));
    });
  }
  // shape: crown as fractions of the height; pads are its leafy storeys, uneven on purpose
  function broad(g, x, yb, ht, seed, P, o) {
    const r = rng(seed), lean = (o.lean || 0) * ht, fx = x + lean * 0.5, fy = yb - ht * (o.fork || 0.4), tw = ht * (o.trunk || 0.045), pads = [], np = o.pads || 7;
    for (let i = 0; i < np; i++) {
      const u = lerp(-1, 1, (i + 0.5) / np) + (r() - 0.5) * 0.35, dome = 1 - u * u * 0.75, hi = i % 2 ? 1 : 0.62 + 0.2 * r();
      const rx = ht * o.wide * (0.2 + 0.1 * r()), ry = rx * (0.42 + 0.22 * r());
      pads.push({ x: x + lean + u * ht * o.wide * 0.42, y: yb - ht * lerp(o.fork || 0.4, 1, (0.28 + 0.62 * hi) * dome) , rx, ry });
    }
    pads.sort((a, b) => a.y - b.y);
    paint(g, P.trunk, () => {
      limb(g, x, yb + 6, x + lean * 0.1, yb - ht * 0.2, fx, fy, tw * 1.3, tw * 0.8);
      for (const p of pads) {
        const ex = p.x, ey = p.y + p.ry * 0.3;
        limb(g, fx, fy + tw * 0.3, lerp(fx, ex, 0.35), lerp(fy, ey, 0.65), ex, ey, tw * 0.55, tw * 0.16);
        for (let s = -1; s <= 1; s += 2) limb(g, lerp(fx, ex, 0.6), lerp(fy, ey, 0.72), lerp(fx, ex, 0.75), ey, p.x + s * p.rx * 0.6, p.y - p.ry * 0.1, tw * 0.22, tw * 0.08);
      }
    });
    foliage(g, pads, P, o.leaf, o.dens || 1, seed + 31, 0.25);
  }
  // Understorey along the bank: overlapping bushes of uneven height.
  function thicket(g, x0, x1, yb, top, seed, P, ls, dens) {
    const r = rng(seed), pads = [];
    for (let x = x0; x < x1;) {
      const rx = 34 + 46 * r(), hh = top(x) * (0.65 + 0.5 * r());
      for (let y = hh; y > -6; y -= 24 + 12 * r()) pads.push({ x: x + (r() - 0.5) * 22, y: yb - y, rx: rx * (0.8 + 0.4 * r()), ry: 22 + 10 * r() });
      x += rx * (0.75 + 0.5 * r());
    }
    pads.sort((a, b) => a.y - b.y);
    foliage(g, pads, P, ls, dens, seed + 7, 0.6);
  }

  // Piuva: leafless in flower, so the branching shows through the blossom.
  function piuva(g, x, yb, ht, seed, P, B) {
    const r = rng(seed), tips = [], tw = ht * 0.034;
    g.fillStyle = css(P.trunk);
    g.beginPath();
    const grow = (x0, y0, a, l, wd, d) => {
      const b = a + (r() - 0.5) * 0.35, x1 = x0 + Math.cos(b) * l, y1 = y0 + Math.sin(b) * l;
      limb(g, x0, y0, x0 + Math.cos(a) * l * 0.5 + (r() - 0.5) * l * 0.16, y0 + Math.sin(a) * l * 0.5, x1, y1, wd, wd * 0.68);
      if (d <= 2) tips.push([x1, y1, b, d]);
      if (!d) return;
      const k = d > 3 || r() < 0.4 ? 3 : 2, sp = 0.5 + 0.22 * r();
      for (let i = 0; i < k; i++) {
        const t = (i / (k - 1) - 0.5) * 2;
        grow(x1, y1, lerp(b + t * sp, UP, 0.14) + (r() - 0.5) * 0.2, l * (0.66 + 0.2 * r()), wd * (k > 2 ? 0.58 : 0.66), d - 1);
      }
    };
    limb(g, x, yb + 6, x + ht * 0.012, yb - ht * 0.2, x - ht * 0.01, yb - ht * 0.45, tw * 1.3, tw * 0.55);
    grow(x - ht * 0.01, yb - ht * 0.4, UP - 0.42, ht * 0.14, tw * 0.62, 4);
    grow(x - ht * 0.01, yb - ht * 0.4, UP + 0.36, ht * 0.16, tw * 0.6, 4);
    grow(x - ht * 0.01, yb - ht * 0.4, UP - 0.02, ht * 0.15, tw * 0.56, 4);
    g.fill();
    const q = rng(seed + 3), bl = [[], [], []];
    for (const t of tips) {
      if (q() < 0.1) continue;
      for (let i = 0, m = 5 + ((q() * 5) | 0); i < m; i++) bl[q() < 0.3 ? 0 : q() < 0.6 ? 1 : 2].push([t[0] + (q() - 0.5) * ht * 0.055, t[1] + (q() - 0.62) * ht * 0.045]);
    }
    [B.dark, B.mid, B.light].forEach((c, i) => paint(g, c, () => {
      for (const b of bl[i]) for (let j = 0; j < 4; j++) leaf(g, b[0], b[1], q() * 6.28, ht * 0.0145, ht * 0.0066);
    }));
  }

  // ------------------------------------------------------------ bank

  function grass(g, x0, x1, n, tall, seed, yAt) {
    const r = rng(seed);
    for (let i = 0; i < n; i++) {
      const x = x0 + (x1 - x0) * (i + r()) / n, clump = 0.45 + 0.55 * sstep(-0.2, 0.6, f1(x * 0.013, seed, 2)), l = tall * clump * (0.5 + 0.6 * r()) * (0.25 + 0.75 * sstep(x0, x0 + 70, x) * sstep(x1, x1 - 70, x)), a = (r() - 0.5) * 0.9, y = yAt(x);
      leaf(g, x, y + 2, UP + a, l, 1.9);
    }
  }
  // Piri (Cyperus giganteus): thin bare stems of uneven height, each with a round tuft of fine rays.
  function piri(g, x, yb, n, spread, tall, seed, P) {
    const r = rng(seed), heads = [];
    paint(g, P.reed, () => {
      for (let i = 0; i < n; i++) {
        const u = (i + 1.5 * r() - 0.25) / n * 2 - 1, x0 = x + u * spread * 0.34, l = tall * (0.38 + 0.7 * ((i * 0.618 + 0.45) % 1)) * (0.9 + 0.2 * r()), a = u * 0.3 + (r() - 0.5) * 0.2;
        const x1 = x0 + Math.sin(a) * l, y1 = yb - Math.cos(a) * l;
        limb(g, x0, yb + 4, x0 + Math.sin(a) * l * 0.3, yb - l * 0.6, x1, y1, 1.3, 0.8);
        heads.push([x1, y1, a, tall * (0.1 + 0.07 * r())]);
      }
      grass(g, x - spread * 0.75, x + spread * 0.75, n * 4, tall * 0.5, seed + 1, () => yb);
    });
    heads.forEach((h, i) => {
      for (let k = 0; k < 2; k++) paint(g, k ? P.umbel : mix(P.reed, P.reedLight, 0.35 + 0.15 * (i % 3)), () => {
        for (let j = 0; j < 34; j++) {
          const b = UP + h[2] + lerp(-3, 3, (j + r()) / 34), l = h[3] * (0.5 + 0.5 * Math.sqrt(r()));
          blade(g, h[0], h[1], h[0] + Math.cos(b) * l, h[1] + Math.sin(b) * l, 0.55, 0, 0);
        }
      });
    });
  }
  function jabiru(g, x, y, s, dir, c) {
    g.save();
    g.translate(x, y); g.scale(s * dir, s);
    paint(g, c[3], () => { limb(g, 0.02, -0.5, 0.03, -0.25, 0.0, 0, 0.026, 0.018); limb(g, -0.06, -0.5, -0.02, -0.28, -0.075, -0.01, 0.026, 0.018); });
    paint(g, c[0], () => {
      g.moveTo(0.15, -0.66); g.bezierCurveTo(0.14, -0.5, 0.02, -0.44, -0.1, -0.46); g.lineTo(-0.31, -0.42);
      g.bezierCurveTo(-0.25, -0.56, -0.12, -0.7, 0.04, -0.72); g.closePath();
    });
    paint(g, c[2], () => limb(g, 0.085, -0.66, 0.13, -0.72, 0.15, -0.76, 0.12, 0.085));
    paint(g, c[1], () => {
      limb(g, 0.14, -0.74, 0.19, -0.83, 0.17, -0.92, 0.082, 0.062);
    });
    // Filled apart from the neck, since overlapping parts of one path can cancel out.
    paint(g, c[1], () => {
      g.moveTo(0.245, -0.93); g.arc(0.19, -0.93, 0.052, 0, Math.PI * 2);
      g.moveTo(0.2, -0.965); g.quadraticCurveTo(0.33, -0.93, 0.47, -0.94); g.quadraticCurveTo(0.34, -0.865, 0.2, -0.885); g.closePath();
    });
    g.restore();
  }

  // ------------------------------------------------------------ water plants

  // Water hyacinth: rosettes of round, upright leaves packed along the shore, a few in flower.
  function hyacinth(g, x0, x1, shore, seed, P, size) {
    const r = rng(seed), L = [];
    for (let x = x0; x < x1; x += size * (0.5 + 0.5 * r())) {
      const t = (x - x0) / (x1 - x0), e = Math.pow(Math.sin(Math.PI * t), 0.5);
      for (let k = 0; k < 2; k++) L.push([x + (r() - 0.5) * size * 0.6, shore(x) + size * (0.05 + 0.55 * e * (k - 0.1 + 0.4 * (r() - 0.5))), r(), r()]);
    }
    L.sort((a, b) => a[1] - b[1]);
    for (const l of L) {
      const s = size * (0.8 + 0.4 * l[3]);
      for (let j = 0; j < 5; j++) {
        const a = UP + lerp(-1.15, 1.15, ((j * 3) % 5) / 4) + (r() - 0.5) * 0.35, ex = l[0] + Math.cos(a) * s * 0.5, ey = l[1] + Math.sin(a) * s * 0.42, rot = (a - UP) * 0.75;
        paint(g, P.leafy[j < 2 ? 0 : j < 4 ? 1 : r() < 0.5 ? 1 : 2], () => {
          limb(g, l[0], l[1], l[0], l[1] - s * 0.2, ex, ey, s * 0.1, s * 0.08);
          g.moveTo(ex + s * 0.25 * Math.cos(rot), ey + s * 0.25 * Math.sin(rot));
          g.ellipse(ex, ey, s * 0.25, s * 0.2, rot, 0, Math.PI * 2);
        });
      }
      if (l[2] > 0.84) paint(g, P.petal, () => { for (let j = 0; j < 8; j++) leaf(g, l[0] + (r() - 0.5) * s * 0.14, l[1] - s * (0.62 + 0.07 * j), UP + (r() - 0.5) * 2.6, s * 0.2, s * 0.08); });
    }
  }
  // Lily pads seen at a low angle: an uneven outline with a slit to the stalk, a low rim and forked veins.
  function pads(g, list, P) {
    const [face, lip, side] = P.pad;
    list.forEach(([x, y, rx, slit], i) => {
      const r = rng(941 + i * 7), q = 0.27, ry = rx * q, p1 = r() * 6.28, p2 = r() * 6.28, p3 = r() * 6.28, a0 = slit + 0.045, a1 = slit + Math.PI * 2 - 0.045;
      const edge = (a) => (1 + 0.02 * Math.sin(2 * a + p1) + 0.008 * Math.sin(5 * a + p2) + 0.004 * Math.sin(11 * a + p3)) * (1 - 0.13 * Math.exp(-Math.pow((a - a0) / 0.09, 2)) - 0.1 * Math.exp(-Math.pow((a - a1) / 0.07, 2)));
      const at = (a, k, dy) => [x + Math.cos(a) * rx * k, y + dy + Math.sin(a) * ry * k];
      const outline = (k, dy) => {
        const bend = (a, s) => at(a + s, 0.5 * k, dy), n = 160, b0 = bend(a0, 0.05), b1 = bend(a1, 0.04), e0 = at(a0, edge(a0) * k, dy);
        g.moveTo(x, y + dy);
        g.quadraticCurveTo(b0[0], b0[1], e0[0], e0[1]);
        for (let j = 1; j <= n; j++) { const a = lerp(a0, a1, j / n), e = at(a, edge(a) * k, dy); g.lineTo(e[0], e[1]); }
        g.quadraticCurveTo(b1[0], b1[1], x, y + dy);
        g.closePath();
      };
      g.globalAlpha = 0.055;
      for (let k = 0; k < 8; k++) paint(g, P.sun ? mix(side, '#24463F', 0.5) : '#04080D', () => outline(0.99 + 0.005 * k, ry * (0.14 + 0.022 * k)));
      g.globalAlpha = 1;
      paint(g, side, () => outline(1, ry * 0.1));
      paint(g, lip, () => outline(1, 0));
      const tone = 0.22 * r(), tilt = (clamp((SUN[0] - x) / 500, -1, 1) * 0.4 + (r() - 0.5) * 0.3) * rx, top = g.createLinearGradient(x + tilt, y - ry, x - tilt, y + ry);
      [[0, mix(face, lip, 0.62)], [0.45, mix(face, side, tone)], [1, mix(face, side, tone + 0.42)]].forEach(([t, c]) => top.addColorStop(t, css(c)));
      g.fillStyle = top;
      g.beginPath(); outline(0.965, ry * 0.03); g.fill();
      g.globalAlpha = 0.42;
      paint(g, lip, () => {
        const n = 13;
        for (let j = 0; j < n; j++) {
          const a = lerp(a0 + 0.12, a1 - 0.12, (j + 0.2 + 0.6 * r()) / n), f = at(a, 0.5 + 0.12 * r(), 0), w = rx * 0.013;
          limb(g, x, y, (x + f[0]) / 2, (y + f[1]) / 2, f[0], f[1], w * 1.2, w * 0.8);
          for (let s = -1; s <= 1; s += 2) { const b = a + s * (0.08 + 0.06 * r()), m = at(b, 0.7, 0), e = at(b, edge(b) * (0.86 + 0.07 * r()), 0); limb(g, f[0], f[1], m[0], m[1], e[0], e[1], w * 0.8, w * 0.3); }
        }
      });
      g.globalAlpha = 1;
    });
  }

  // ------------------------------------------------------------ the place

  function farLine(g, P) {
    const r = rng(411);
    P.far.forEach((col, k) => {
      const c = { back: col, dark: col, mid: col, light: col, warm: col, trunk: col, skirt: col, dead: col }, hgt = 74 - k * 22;
      const top = (x) => hgt * (0.55 + 0.6 * f1(x * 0.005 + k * 9, 421 + k, 3)) + 12;
      thicket(g, -30, W + 30, WL, top, 431 + k, c, 8, 0.45);
      for (const [x, t, R] of [[[548, 128, 21], [575, 92, 19], [660, 104, 19], [40, 150, 22], [846, 142, 21], [1005, 150, 21]], [[520, 88, 16], [603, 62, 15], [800, 84, 17], [826, 66, 15], [420, 92, 16]], []][k]) {
        caranda(g, x, WL, t, R, 441 + k * 31 + (x | 0), c, { detail: 0.3, trunk: 0.15, lean: (r() - 0.5) * 0.08 });
      }
    });
  }
  function mist(g, P, y, hh, a) {
    g.fillStyle = vlin(g, y - hh, y, [[0, P.mist, 0], [0.35, P.mist, a * 0.16], [0.7, P.mist, a * 0.6], [1, P.mist, a]]);
    g.fillRect(0, y - hh, W, hh);
  }
  function midGroves(g, M) {
    const c = (x, t, R, seed, o) => caranda(g, x, WL, t, R, seed, M, Object.assign({ detail: 0.7 }, o));
    broad(g, 70, WL, 330, 503, M, { wide: 0.85, pads: 8, leaf: 7.5, fork: 0.38 });
    c(196, 452, 56, 511, { lean: 0.03, full: 0.9 });
    c(158, 318, 52, 512, { skirt: 0.8, lean: -0.03 });
    broad(g, 372, WL, 236, 504, M, { wide: 1.1, pads: 8, leaf: 7.2, fork: 0.3, lean: 0.08 });
    c(372, 388, 52, 518, { lean: 0.04, full: 0.8, wind: 0.3 });
    c(462, 246, 47, 513, { lean: 0.05 });
    c(522, 176, 43, 514, { skirt: 0.5 });
    thicket(g, -20, 590, WL, (x) => 100 * (1 - sstep(400, 600, x)) + 14, 521, M, 7.2, 1);
    broad(g, 900, WL, 206, 505, M, { wide: 1.05, pads: 7, leaf: 7.2, fork: 0.34, lean: -0.08 });
    broad(g, 1010, WL, 330, 506, M, { wide: 0.8, pads: 9, leaf: 7.5, fork: 0.4 });
    c(1112, 468, 54, 516, { skirt: 0.6, lean: 0.02 });
    broad(g, 1236, WL, 330, 507, M, { wide: 0.9, pads: 9, leaf: 7.5, fork: 0.36 });
    thicket(g, 690, W + 20, WL, (x) => 110 * sstep(700, 900, x) + 12, 522, M, 7.2, 1);
  }
  function nearLeft(g, P) {
    const M = P.near;
    broad(g, 16, WL + 4, 300, 602, M, { wide: 0.9, pads: 9, leaf: 8.6, fork: 0.36, lean: 0.04 });
    caranda(g, 336, WL + 4, 500, 82, 613, M, { lean: 0.05, full: 0.85, wind: 0.25 });
    caranda(g, 128, WL + 6, 396, 82, 611, M, { skirt: 1.15, lean: -0.04, bow: 0.008 });
    caranda(g, 262, WL + 8, 648, 92, 612, M, { lean: -0.015, bow: 0.008, skirt: 0.2 });
    broad(g, 366, WL + 4, 186, 603, M, { wide: 1.15, pads: 8, leaf: 8.4, fork: 0.28, lean: 0.06 });
    caranda(g, 452, WL + 8, 318, 78, 614, M, { skirt: 0.95, lean: 0.035 });
    thicket(g, -30, 440, WL + 6, (x) => 92 * (1 - 0.8 * sstep(250, 440, x)) + 12 + 20 * f1(x * 0.011, 621, 2), 622, M, 8.4, 1);
    caranda(g, 206, WL + 12, 168, 72, 615, M, { lean: -0.06, full: 0.9 });
    caranda(g, 520, WL + 12, 148, 64, 617, M, { lean: 0.1, full: 0.85, wind: 0.3 });
    caranda(g, 560, WL + 12, 34, 52, 616, M, { lean: 0.06, full: 0.8 });
  }
  function nearRight(g, P) {
    const M = P.near;
    caranda(g, 1244, WL + 4, 404, 78, 715, M, { lean: 0.03, skirt: 0.9 });
    caranda(g, 1166, WL + 4, 566, 84, 713, M, { lean: -0.015, skirt: 0.3, wind: -0.2 });
    broad(g, 1280, WL + 4, 282, 703, M, { wide: 0.95, pads: 9, leaf: 8.6, fork: 0.36, lean: -0.04 });
    piuva(g, 872, WL + 6, 476, 701, M, P.bloom);
    broad(g, 984, WL + 4, 214, 704, M, { wide: 1.1, pads: 8, leaf: 8.4, fork: 0.3, lean: 0.04 });
    feather(g, 1086, WL + 8, 366, 148, 711, M, { n: 15, open: 2.2, droop: [0.2, 0.55], leaflets: 27, width: 0.29, plume: 0.8, trunk: 0.115, lean: 0.03 });
    thicket(g, 800, W + 30, WL + 6, (x) => 92 * sstep(790, 1000, x) + 12 + 20 * f1(x * 0.012, 721, 2), 722, M, 8.4, 1);
    feather(g, 1190, WL + 12, 74, 178, 712, M, { n: 11, open: 1.4, droop: [0.12, 0.75], leaflets: 26, width: 0.25, plume: 0.25, trunk: 0.15 });
    thicket(g, 1120, W + 30, WL + 10, (x) => 34 + 12 * f1(x * 0.02, 723, 2), 724, M, 8.4, 1);
    caranda(g, 800, WL + 10, 122, 62, 714, M, { lean: -0.08, full: 0.9 });
  }
  // Shorelines of the two islands, below the waterline because they reach toward the viewer.
  const shoreL = (x) => WL - 2 + (4 + 29 * (1 - sstep(330, 640, x)) * (0.85 + 0.35 * f1(x * 0.008, 805, 2))) * sstep(650, 590, x);
  const shoreR = (x) => WL - 2 + (4 + 33 * sstep(700, 930, x) * (0.85 + 0.35 * f1(x * 0.008, 806, 2))) * sstep(690, 750, x);
  function bank(g, P) {
    const isle = (x0, x1, shore, seed, rise) => {
      g.moveTo(x0, WL);
      for (let x = x0; x <= x1; x += 6) g.lineTo(x, WL - 2 - rise(x) * (0.8 + 0.8 * f1(x * 0.009, seed, 3)));
      for (let x = x1; x >= x0; x -= 6) g.lineTo(x, shore(x));
      g.closePath();
    };
    const upL = (x) => 18 * (1 - sstep(440, 648, x)), upR = (x) => 18 * sstep(692, 880, x);
    g.fillStyle = vlin(g, WL - 20, WL + 36, [[0, P.ground[0]], [0.55, P.ground[1]], [1, P.ground[2]]]);
    g.beginPath(); isle(-10, 648, shoreL, 801, upL); isle(692, W + 10, shoreR, 802, upR); g.fill();
    const rows = (x0, x1, shore, up, seed) => {
      for (let k = 0; k < 4; k++) {
        const t = k / 3, yAt = (x) => lerp(WL - up(x) * 0.6, shore(x) - 2, t);
        paint(g, mix(P.near.mid, P.reedLight, 0.12 + 0.2 * t), () => grass(g, x0, x1, 130, 26 - 6 * t, seed + k, yAt));
      }
    };
    rows(-10, 636, shoreL, upL, 811); rows(704, W + 10, shoreR, upR, 861);
    const r = rng(833);
    for (const [x, sh, n] of [[300, shoreL, 16], [474, shoreL, 13], [560, shoreL, 10], [196, shoreL, 12], [838, shoreR, 13], [930, shoreR, 11], [1160, shoreR, 15], [1260, shoreR, 12]]) {
      const y = lerp(WL, sh(x), 0.3 + 0.5 * r()), tall = 40 + 34 * r();
      for (let k = 0; k < 2; k++) paint(g, mix(P.near.mid, P.reedLight, 0.1 + 0.45 * k), () => {
        for (let i = 0; i < n; i++) { const u = r() * 2 - 1, l = tall * (1 - 0.45 * u * u) * (0.6 + 0.4 * r()); blade(g, x + u * 9, y + 2, x + u * (14 + l * 0.75), y - l * Math.cos(u * 0.9), 2.8, -u * l * 0.14, 0); }
      });
    }
    piri(g, 608, WL + 2, 8, 60, 84, 821, P);
    piri(g, 70, WL + 24, 10, 110, 92, 824, P);
    piri(g, 1012, WL + 26, 9, 90, 80, 823, P);
    jabiru(g, 736, WL + 2, 84, -1, P.bird);
  }

  // The islands' own reflection just off the shore.
  function shade(g, P) {
    for (let k = 0; k < 14; k++) {
      paint(g, P.ground[1], () => {
        g.globalAlpha = 0.052;
        for (const [x0, x1, sh] of [[-10, 648, shoreL], [692, W + 10, shoreR]]) {
          g.moveTo(x0, WL);
          for (let x = x0; x <= x1; x += 8) g.lineTo(x, sh(x) + (sh(x) - WL + 2) * 0.08 * (k + 1) + 1.5 * Math.sin(x * 0.05 + k * 0.7));
          g.lineTo(x1, WL);
          g.closePath();
        }
      });
    }
    g.globalAlpha = 1;
  }

  // Leaves are thinner than a pixel in small renders and would drop out, so those are painted large and scaled down.
  // willReadFrequently asks for CPU rasterising: these many-leaved paths take a minute on an emulated GPU, half a second there.
  function plate(ctx, w, h, o) {
    const k = Math.max(1, Math.ceil(1000 / w)), big = mk(w * k, h * k);
    scene(big.getContext('2d', { willReadFrequently: true }), w * k, h * k, o);
    ctx.save();
    ctx.imageSmoothingEnabled = k > 1;
    ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(big, 0, 0, w, h);
    ctx.restore();
  }
  function scene(ctx, w, h, o) {
    const P = o.dark ? NIGHT : DAY, g = ctx;
    g.save();
    g.scale(w / W, h / H);
    g.fillStyle = vlin(g, 0, WL, P.sky);
    g.fillRect(0, 0, W, WL + 2);
    if (o.dark) {
      eglow(g, SUN[0], WL, 900, 330, '#3E6470', 0.34);
      nightSky(g);
    } else {
      eglow(g, SUN[0], SUN[1] + 60, 900, 560, P.halo, 0.75);
      glow(g, SUN[0], SUN[1], 300, '#FFF0D0', 0.55);
      paint(g, P.sun, () => g.arc(SUN[0], SUN[1], SUN[2], 0, Math.PI * 2));
    }
    farLine(g, P);
    mist(g, P, WL, 120, P.mistA * 0.75);
    midGroves(g, P.mid);
    mist(g, P, WL, 170, P.mistA);
    if (!o.dark) glow(g, SUN[0], SUN[1], 330, '#FFF0D2', 0.4);
    nearLeft(g, P);
    nearRight(g, P);
    mist(g, P, WL, 150, P.mistA * 0.28);
    bank(g, P);
    g.restore();
    water(ctx, w, h, P);
  }

  function nightSky(g) {
    const r = rng(31);
    for (let i = 0; i < 150; i++) {
      const x = r() * W, t = r(), y = 1000 * Math.pow(t, 1.35), big = r(), a = (0.2 + 0.6 * r()) * (1 - t * 0.8);
      // Stars stay above the crowns, where the shader's sway would drag them along.
      const keep = y < 400 || (x > 560 && x < 690);
      if (keep) paint(g, mix('#BFD3E6', '#F3E9D2', r()), () => { g.globalAlpha = a; g.arc(x, y, 1.3 + 2.4 * Math.pow(big, 7), 0, Math.PI * 2); });
      g.globalAlpha = 1;
    }
    // Cruzeiro do Sul
    for (const [x, y, s] of [[905, 470, 3.1], [893, 330, 2.7], [843, 388, 2.8], [944, 372, 2.4], [921, 418, 1.6]]) {
      glow(g, x, y, s * 8, '#CFE0F0', 0.3);
      paint(g, '#E4EDF6', () => g.arc(x, y, s, 0, Math.PI * 2));
    }
  }

  function water(ctx, w, h, P) {
    const wl = Math.round((WL / H) * h), src = mk(w, wl), k = h / H;
    const s = src.getContext('2d', { willReadFrequently: true });
    s.drawImage(ctx.canvas, 0, 0, w, wl, 0, 0, w, wl);
    if (P.sun) {
      // The mirrored sun is painted as slivers below, so the sky beside it covers the disc here.
      s.save();
      s.scale(w / W, h / H);
      s.beginPath(); s.arc(SUN[0], SUN[1], SUN[2] + 2, 0, Math.PI * 2); s.clip();
      s.drawImage(ctx.canvas, (SUN[0] + SUN[2] + 8) * w / W, (SUN[1] - 40) * k, 2 * w / W, 80 * k, SUN[0] - 40, SUN[1] - 40, 80, 80);
      s.restore();
    }
    ctx.save();
    ctx.fillStyle = vlin(ctx, wl, h, P.water);
    ctx.fillRect(0, wl, w, h - wl);
    ctx.translate(0, wl);
    ctx.scale(1, -1);
    // A running average of shifted copies softens the mirror image vertically.
    [0, -3, 3, -6, 6].forEach((dy, i) => { ctx.globalAlpha = 1 / (i + 1); ctx.drawImage(src, 0, -wl + dy * k, w, wl); });
    ctx.restore();
    const g = ctx;
    g.save();
    g.scale(w / W, h / H);
    if (P.sun) for (const [dx, dy, l, t] of [[1, -25, 27, 8], [5, 0, 40, 10], [-4, 24, 25, 6]]) {
      for (let i = 0; i < 3; i++) {
        g.globalAlpha = 0.5;
        paint(g, P.sun, () => g.ellipse(SUN[0] + dx, 2 * WL - SUN[1] + dy, l * (1 - 0.12 * i), t * (1 - 0.25 * i), 0, 0, Math.PI * 2));
      }
      g.globalAlpha = 1;
    }
    g.fillStyle = vlin(g, WL, 2 * WL, [[0, P.shallow || P.deep, P.tint[0]], [0.18, P.shallow || P.deep, P.tint[1]], [0.5, P.deep, P.tint[2]], [0.8, P.deep, 1], [1, P.deep, 1]]);
    g.fillRect(0, WL, W, H);
    g.fillStyle = vlin(g, WL, H, P.water.map((s, i) => [s[0], s[1], [0.25, 0.3, 0.5, 0.95, 1][i]]));
    g.fillRect(0, WL, W, H - WL);
    if (P.sunrise) {
      // Only between the banks, so the reflected trees on either side stay green.
      g.save();
      g.beginPath(); g.rect(0, WL, W, H - WL); g.clip();
      eglow(g, SUN[0], 2 * WL - SUN[1], 640, 420, P.sunrise, 0.55);
      g.restore();
    }
    // Painted again because the water covered the shore that reaches below the waterline.
    shade(g, P);
    bank(g, P);
    for (const [x0, x1, sh, sd, sz] of [[178, 330, shoreL, 901, 18], [398, 466, shoreL, 905, 15], [-12, 34, shoreL, 904, 19], [846, 938, shoreR, 902, 16], [1084, 1206, shoreR, 903, 19]]) hyacinth(g, x0, x1, sh, sd, P, sz);
    pads(g, [[268, 2658, 56, 4.9], [1262, 2640, 74, 2.2], [150, 2690, 120, 0.6], [1090, 2708, 138, 1.1], [60, 2736, 106, 5.6], [392, 2746, 94, 2.4], [958, 2750, 86, 2.9]], P);
    g.restore();
  }

  (window.GUA_ART = window.GUA_ART || []).push({
    id: 'pantanal',
    stillTime: 24,
    plate,
    frag: `
float ihm(float x){return x-1019.0*floor((x+0.5)*(1.0/1019.0));}
float icube(float n){return ihm(ihm(n*n)*n);}
float ih(vec2 c,float s){return icube(ihm(icube(ihm(c.x*19.0+c.y*56.0+s*211.0+101.0))+c.x*233.0+s*331.0+13.0));}
// Wind in plate units for a point v above the waterline: nothing at the bank, most at the crowns, none in the gap with the sun.
vec2 wind(float x,float v,float t){
  float open=smoothstep(0.050,0.125,abs(x-0.478))*smoothstep(0.0,0.05,x)*smoothstep(1.0,0.95,x);
  float lift=smoothstep(0.012,0.27,v)*smoothstep(0.40,0.30,v);
  float gust=0.75+0.25*sin(t*0.17+x*2.0);
  float bend=sin(t*0.62+x*8.0+1.6*sin(x*5.0)+v*0.8)+0.45*sin(t*1.03-x*13.0+v*1.4+1.7);
  vec2 d=vec2(0.0062*bend*gust,0.0007*sin(t*0.81+x*17.0))*lift;
  d+=vec2(0.0006,0.0005)*sin(vec2(t*1.60+x*71.0+v*45.0,t*1.37-x*83.0+v*60.0))*smoothstep(0.02,0.10,v)*smoothstep(0.40,0.30,v);
  float reeds=exp(-sq((x-0.471)/0.030))+exp(-sq((x-0.055)/0.050));
  return d*open+vec2(0.0028*sin(t*0.95+x*40.0)*reeds*smoothstep(0.002,0.030,v)*smoothstep(0.060,0.034,v),0.0);
}
void main(){
  float asp=u_res.x/u_res.y;
  vec2 q=gl_FragCoord.xy/u_res.y;
  vec2 p=gl_FragCoord.xy/u_res;
  float t=u_time;
  float dk=u_dark;
  float hz=0.58;
  vec2 o=sendAt(asp);
  float sg=sendGlow(q,o,asp);
  float dd=hz-q.y;
  float wet=step(0.0,dd);
  float v=abs(dd);
  float calm=smoothstep(0.016,0.075,dd);

  // Ring from the sent message, flattened by the low view over the water.
  vec2 rv=(q-o)*vec2(1.0,1.9);
  float rl=length(rv);
  float ring=exp(-sq((rl-ringR(asp))/0.016))*u_pulse*calm;

  // Ripples tighten toward the far shore.
  float ph=94.0*log(dd*wet+0.085);
  float w1=sin(ph+t*0.80+2.0*sin(p.x*7.0+t*0.11)+1.1*sin(p.x*23.0-t*0.17));
  float w2=sin(ph*0.57-t*0.53+2.6*sin(p.x*4.0-t*0.09+1.0)+0.9*sin(p.x*17.0+t*0.13));
  vec2 d=wind(p.x,v,t)*vec2(1.0,1.0-2.0*wet);
  float ruffle=0.60+0.40*sin(p.x*5.0+ph*0.11+t*0.07)*sin(p.x*3.1-ph*0.17-t*0.05);
  d+=vec2(0.0022*w1+0.0016*w2,0.0016*w2)*calm*ruffle*(0.40+2.0*dd)*smoothstep(0.065,0.16,q.y);
  d+=normalize(rv+vec2(0.0001,0.0))*vec2(1.0/asp,0.6)*ring*0.005*sin((rl-ringR(asp))*240.0);
  d.x+=u_tilt.x*0.011*smoothstep(0.0,0.14,p.x)*smoothstep(1.0,0.86,p.x)*(0.6+0.4*smoothstep(0.35,0.0,v));
  vec3 col=plate(p+d);

  // Light on the water: faint swell lines, and the sun's path.
  float quiet=1.0-0.55*bubbleBand(q.y);
  float ln=(0.5+0.5*w1)*(0.5+0.5*w2);
  col=mix(col,mix(hex(0xFBF6EA.0),hex(0x2C4A59.0),dk),ln*calm*quiet*mix(0.26,0.10,dk)*smoothstep(0.56,0.20,dd));
  // Each row of the path holds one flat glint with its own length and place, gone before the row ends.
  float path=0.0;
  float reach=0.021+0.185*dd;
  float row=14.0*log(dd*wet+0.085)+0.06*sin(p.x*7.0+t*0.13)+50.0;
  for(int i=0;i<2;i++){
    float rw=row+0.43*float(i);
    float n=floor(rw);
    float a=ih(vec2(n,float(i)),29.0)/1019.0;
    float b=ih(vec2(n,float(i)),31.0)/1019.0;
    float len=reach*(0.45+1.35*b)*(0.88+0.12*sin(t*0.23+b*30.0));
    float gx=(p.x-0.4744-reach*((a-0.5)*1.6+0.12*sin(t*0.17+a*20.0)))/len;
    float gy=(rw-n-0.5-0.12*sin(t*0.29+a*31.0))/(0.15+0.10*b)+0.12*sin(p.x*40.0+a*50.0+t*0.19);
    path+=smoothstep(0.0,0.75,1.0-gx*gx-abs(gy))*(0.62+0.38*sin(t*(0.24+0.2*b)+a*40.0));
  }
  path=min(path,1.0)*calm*smoothstep(0.42,0.04,dd);
  col=mix(col,mix(hex(0xFFE9C4.0),hex(0x3C6270.0),dk),path*mix(0.62,0.20,dk));

  // Mist drifting along the trees.
  float mi=exp(-sq((v-0.028)/0.030))*(0.5+0.5*sin(p.x*5.0-t*0.045+1.6*sin(p.x*2.3+t*0.031)));
  col=mix(col,mix(hex(0xFBF0DF.0),hex(0x35566A.0),dk),mi*(1.0-0.5*calm)*mix(0.22,0.12,dk));

  // Fireflies by night, gold motes by day. The far ones keep to the trees and mirror in the water.
  float ff=0.0;
  float px=0.00094;
  for(int i=0;i<2;i++){
    float fi=float(i);
    float sc=mix(28.0,11.0,fi);
    vec2 fp=(i==0)?vec2(q.x+0.0020*w1*calm,hz+v):q;
    fp+=vec2(0.012*sin(fp.y*7.0+t*0.11+fi),0.008*sin(fp.x*6.0-t*0.09));
    vec2 gp=fp*sc;
    vec2 id=floor(gp);
    vec2 f=gp-id-0.5;
    float h=ih(id,3.0+fi)/1019.0;
    vec2 jo=vec2(ih(id,7.0+fi),ih(id,11.0+fi))/1019.0-0.5;
    jo=jo*0.50+0.09*vec2(sin(t*0.25+h*30.0),cos(t*0.21+h*20.0));
    vec2 e=abs(f);
    // Under 0.8 pixels a firefly is drawn 0.8 wide and dimmed by the area it lost, as the still shows it scaled down.
    float rd=px*(1.0+0.65*fi)*u_res.y;
    float re=max(rd,0.8);
    float gain=re>rd?rd*rd/(re*re):1.0;
    float rr=re/u_res.y*sc;
    float r2=dot(f-jo,f-jo)/(rr*rr);
    float zone=(i==0)?exp(-sq((v-0.070)/0.072))*(0.35+0.65*smoothstep(0.03,0.11,abs(p.x-0.478))):(1.0-0.80*bubbleBand(q.y))*mix(smoothstep(0.36,0.20,q.y-hz),1.0,dk);
    // By day a speck against the open sky or water looks like dirt on the screen, so they stay in front of the bushes.
    zone*=mix((1.0-fi)*smoothstep(0.060,0.045,v)*(smoothstep(0.36,0.32,p.x)+smoothstep(0.68,0.73,p.x)),1.0,dk);
    float on=smoothstep((i==0)?0.20:0.66,(i==0)?0.25:0.70,h)*zone;
    float near=exp(-sq(length(q-o)/(0.30*asp)))*u_pulse;
    if(i==0) near=smoothstep(0.95,0.70,u_pulse)*u_pulse*0.9;
    float blink=smoothstep(0.1,1.0,sin(t*(0.35+0.4*h)+h*40.0));
    blink=max(blink*(1.0-near),near);
    ff+=(exp(-r2)+0.30*exp(-r2/13.0))*gain*smoothstep(0.50,0.40,max(e.x,e.y))*on*blink*(1.0-wet*(1.0-fi)*(1.0-0.45*smoothstep(0.010,0.022,dd)));
  }
  vec2 gp=(q-o)*24.0;
  vec2 id=floor(gp)+40.0;
  vec2 f=fract(gp)-0.5-(vec2(ih(id,17.0),ih(id,19.0))/1019.0-0.5)*0.5;
  float fla=(exp(-dot(f,f)*110.0)+0.22*exp(-dot(f,f)*24.0))*smoothstep(0.50,0.56,ih(id,23.0)/1019.0)
           *exp(-sq(length(q-o)/(0.24*asp+0.05)))*u_pulse;
  if(dk>0.5){
    col+=hex(0xD9F06A.0)*(ff*1.05+fla*1.3);
    col+=hex(0xC8E86A.0)*(0.16*sg+0.05*ring);
  } else {
    col=mix(col,hex(0xF2BC58.0),clamp(ff*0.60+fla*0.8,0.0,1.0));
    col=mix(col,hex(0xCFE0C4.0),clamp(sg*0.40,0.0,1.0));
    col=mix(col,hex(0xFFFBF0.0),clamp(ring*0.45,0.0,1.0));
  }
  gl_FragColor=vec4(dither(clamp(col,0.0,1.0)),1.0);
}`,
  });
})();
