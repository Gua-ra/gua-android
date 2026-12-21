/* Copyright 2026 Gua

SPDX-License-Identifier: AGPL-3.0-only
Please see LICENSE files in the repository root for full details. */
(function () {
  const {
    rng, h1, lerp, clamp, sstep, n1, f1, f2, hx, mix, css, vlin, glow, eglow, mk, field, blit, ridge, ridgePath, ridgeAt, fillAll, stars, moonFace,
  } = window.NAT;
  const TAU = Math.PI * 2;

  const DAY = {
    sky: [[0, '#97C2D6'], [0.3, '#B4D6DF'], [0.6, '#D3E6E3'], [0.82, '#E6F0E6'], [1, '#EFF4E9']],
    mist: '#F2F6EC', fog: '#E5EEDE', mistLow: '#B0CCC4', warm: '#FFF7DF',
    far: ['#D0E2DC', '#BFD7CD'], ridge: ['#A9C8B6', '#8CB199', '#7CA287'],
    tone: [
      { back: '#B0CCBC', dark: '#98BAA6', mid: '#A5C4B0', lit: '#B9D2BB', needle: '#B9D2BB', wood: '#9DBDAA' },
      { back: '#92B5A0', dark: '#759C86', mid: '#86AB92', lit: '#A5C3A3', needle: '#A5C3A3', wood: '#7CA08B' },
      { back: '#6F957E', dark: '#426753', mid: '#587F67', lit: '#93B487', needle: '#93B487', wood: '#4F6F5E' },
    ],
    leaf: [
      { dark: '#A3C3B0', mid: '#AFCCB8', lit: '#C0D7C0' },
      { dark: '#84AA90', mid: '#95B89B', lit: '#AFCBA9' },
      { dark: '#4C755D', mid: '#62896D', lit: '#86AA82' },
    ],
  };
  const NIGHT = {
    sky: [[0, '#0A1430'], [0.3, '#11203F'], [0.6, '#1D3355'], [0.82, '#2B456B'], [1, '#37537A']],
    mist: '#55709A', mistLow: '#34496C', warm: '#8FAAD6',
    far: ['#30496F', '#2B4268'], ridge: ['#263C5F', '#1E3151', '#1A2A47'],
    tone: [
      { back: '#2A4165', dark: '#213552', mid: '#263C5C', lit: '#33507A', needle: '#2D466B', wood: '#22365A' },
      { back: '#1F3353', dark: '#16263F', mid: '#1C2F4D', lit: '#304D77', needle: '#263E62', wood: '#182A47' },
      { back: '#1A2B49', dark: '#0C1628', mid: '#13223B', lit: '#34527E', needle: '#243A5D', wood: '#101C32' },
    ],
    leaf: [
      { dark: '#22375A', mid: '#273E62', lit: '#314B74' },
      { dark: '#192A48', mid: '#1F3456', lit: '#2C4770' },
      { dark: '#101D35', mid: '#182A49', lit: '#2A456E' },
    ],
  };

  // ---------------------------------------------------------------- araucaria

  // w half-width, h height, edge height of the outer tips, n branchlets, fat their thickness, body how far the middle is filled, belly its sag
  const BRUSHES = [
    { w: 1.24, h: 0.86, edge: 0.22, n: 12, fat: 0.16, body: 0.68, belly: 0.16 },
    { w: 1.1, h: 1.06, edge: 0.3, n: 11, fat: 0.16, body: 0.7, belly: 0.2 },
    { w: 1.5, h: 0.66, edge: 0.24, n: 14, fat: 0.14, body: 0.66, belly: 0.1 },
    { w: 1.26, h: 1.02, edge: 0.5, n: 10, fat: 0.13, body: 0.46, belly: 0.12 },
    { w: 1.34, h: 0.9, edge: 0.08, n: 12, fat: 0.15, body: 0.66, belly: 0.16, skew: 0.5 },
    { w: 1.42, h: 0.94, edge: 0.2, n: 13, fat: 0.14, body: 0.62, belly: 0.14, notch: 0.5 },
    { w: 1.02, h: 0.76, edge: 0.06, n: 10, fat: 0.17, body: 0.72, belly: 0.22 },
    { w: 1.38, h: 0.76, edge: -0.2, n: 13, fat: 0.15, body: 0.68, belly: 0.02 },
  ];

  // A tuft is a flat brush: branchlets leave the end of the branch sideways and turn up at their tips.
  function tuft(g, r, x, y, R, axis, c, lod, lx, ly, kind) {
    if (lod > 1) R *= 1.12;
    if (!lod) {
      const spread = 1.75 + 0.35 * r();
      g.fillStyle = css(c.dark);
      g.beginPath();
      g.ellipse(x, y - R * 0.1, R * 0.66, R * 0.56, 0, 0, TAU);
      for (let i = 0; i < 3; i++) {
        const a = axis + lerp(-spread, spread, (i + 0.15 + 0.7 * r()) / 3), ln = R * (0.8 + 0.42 * r()), sx = Math.sin(a), sy = -Math.cos(a), ex = x + sx * ln * 0.55, ey = y + sy * ln * 0.55;
        g.moveTo(ex + sx * ln * 0.5, ey + sy * ln * 0.5);
        g.ellipse(ex, ey, ln * 0.5, R * 0.42, a - Math.PI / 2, 0, TAU);
      }
      g.fill();
      return;
    }
    const K = BRUSHES[kind], W = K.w * (0.88 + 0.24 * r()), T = K.h * (0.86 + 0.28 * r()), flip = axis < 0 ? -1 : 1, dip = (r() - 0.4) * 0.5, sag = K.belly * (0.7 + 0.6 * r()), off = (r() - 0.5) * 0.7;
    const rot = axis * 0.5 + (r() - 0.5) * 0.44, cr = Math.cos(rot), sr = Math.sin(rot), by = y + R * 0.4;
    const pt = (px, py) => [x + (px * cr - py * sr) * R, by + (px * sr + py * cr) * R];
    const low = (u) => sag * (1 - u * u) * (1 + off * u);
    const top = (u) => (K.edge + (T - K.edge) * Math.sqrt(Math.max(0, 1 - u * u))) * (1 + (K.skew || 0) * u * flip) * (1 - (K.notch || 0) * Math.exp(-Math.pow((u - dip) / 0.2, 2)));
    const N = lod > 1 ? K.n : Math.ceil(K.n * 0.55), fat = K.fat * (lod > 1 ? 1 : 1.5), B = [];
    for (let i = 0; i < N; i++) {
      const u = lerp(-1, 1, (i + 0.1 + 0.8 * r()) / N), tip = top(u) * (0.84 + 0.34 * r()), e = u * W * (0.92 + 0.18 * r());
      B.push({ u, a: pt(u * 0.22 * W, 0.02), b: pt(e * 0.74, low(u) + 0.1 - 0.3 * (1 - Math.abs(u))), e: pt(e * (1 + 0.1 * r()), -tip), w: R * fat * (0.8 + 0.4 * r()) });
    }
    // a nearer, shorter row in front of them
    const C = [];
    for (let i = 0, m = lod > 1 ? 5 + Math.floor(r() * 3) : 0; i < m; i++) {
      const u = lerp(-0.8, 0.8, (i + r()) / m), tip = top(u) * (0.3 + 0.4 * r()), e = u * W;
      C.push({ u, a: pt(e * 0.55, 0.1), b: pt(e * 0.95, 0.08), e: pt(e * 1.04, -tip), w: R * fat * (0.75 + 0.4 * r()) });
    }
    const at = (q, s) => { const m = 1 - s; return [m * m * q.a[0] + 2 * m * s * q.b[0] + s * s * q.e[0], m * m * q.a[1] + 2 * m * s * q.b[1] + s * s * q.e[1]]; };
    const along = (q, s) => { const m = 1 - s, dx = m * (q.b[0] - q.a[0]) + s * (q.e[0] - q.b[0]), dy = m * (q.b[1] - q.a[1]) + s * (q.e[1] - q.b[1]), d = Math.hypot(dx, dy) || 1; return [dx / d, dy / d]; };
    const blade = (q, s0, s1, k, ox, oy) => {
      const L = [], Q = [];
      for (let i = 0; i <= 6; i++) {
        const f = i / 6, s = lerp(s0, s1, f), p = at(q, s), d = along(q, s), hw = q.w * k * (0.5 + 0.5 * Math.sin(Math.PI * Math.min(1, f * 0.8 + 0.1))) * (1 - Math.pow(f, 5));
        L.push([p[0] + ox - d[1] * hw, p[1] + oy + d[0] * hw]);
        Q.unshift([p[0] + ox + d[1] * hw, p[1] + oy - d[0] * hw]);
      }
      L.concat(Q).forEach((p, i) => (i ? g.lineTo(p[0], p[1]) : g.moveTo(p[0], p[1])));
      g.closePath();
    };
    const needle = (p, a, l, hw) => {
      const sx = Math.cos(a), sy = Math.sin(a);
      g.moveTo(p[0] - sy * hw, p[1] + sx * hw);
      g.lineTo(p[0] + sx * l, p[1] + sy * l);
      g.lineTo(p[0] + sy * hw, p[1] - sx * hw);
      g.closePath();
    };
    g.fillStyle = css(c.dark);
    g.beginPath();
    for (let i = 0; i <= 12; i++) { const u = i / 6 - 1, p = pt(u * W * 0.8, -top(u) * K.body); i ? g.lineTo(p[0], p[1]) : g.moveTo(p[0], p[1]); }
    for (let i = 12; i >= 0; i--) { const u = i / 6 - 1, p = pt(u * W * 0.62, low(u)); g.lineTo(p[0], p[1]); }
    g.closePath();
    g.fill();
    // each branchlet is its own path: overlapping shapes wound opposite ways would cancel out in one
    for (const q of B) {
      g.beginPath();
      blade(q, 0, 1, 1, 0, 0);
      g.fill();
    }
    if (lod > 1) for (const q of B) for (let j = 0; j < 9; j++) {
      const s = 0.42 + 0.58 * r(), p = at(q, s), d = along(q, s), side = j % 2 ? 1 : -1;
      g.beginPath();
      needle(p, Math.atan2(d[1], d[0]) + side * (0.35 + 0.4 * r()), R * (0.2 + 0.16 * r()), R * 0.035);
      g.fill();
    }
    if (lod > 1) for (let j = 0, m = 9 + Math.floor(r() * 5); j < m; j++) {
      const u = lerp(-1, 1, (j + r()) / m), p = pt(u * W * 0.66, low(u) - 0.06);
      g.beginPath();
      needle(p, rot + Math.PI / 2 - Math.sign(u) * (0.5 + Math.abs(u)) + (r() - 0.5) * 0.5, R * (0.1 + 0.3 * r() * Math.abs(u)), R * 0.05);
      g.fill();
    }
    const bar = 0.55 * r(), sun = (q) => 0.75 * q.u * lx - 0.35 * ly + 0.75 * r() - 0.2;
    for (const [Q, s0, k, t, lift] of [[B, 0.34, 0.66, 0, 0.05], [C, 0.1, 0.8, 0, 0], [B, 0.5, 0.34, 0.4, 0.08], [C, 0.4, 0.36, 0.4, 0.04]]) {
      g.fillStyle = css(mix(c.mid, c.needle, t));
      for (const q of Q) {
        if (sun(q) < bar + (t ? 0.3 : 0)) continue;
        g.beginPath();
        blade(q, s0, 0.97, k, lx * R * lift, -R * lift);
        g.fill();
      }
    }
    if (r() < 0.34) return;
    const E = B.filter((q) => q.u * lx > -0.35 * Math.abs(lx));
    g.fillStyle = css(c.needle);
    g.beginPath();
    for (let j = 0, m = lod > 1 ? 5 + Math.floor(r() * 5) : 2; j < m && E.length; j++) {
      const q = E[Math.floor(r() * E.length)], s = 0.5 + 0.4 * r(), p = at(q, s), d = along(q, s);
      needle([p[0] + lx * q.w * 0.4, p[1] - q.w * 0.3], Math.atan2(d[1], d[0]) + (r() - 0.5) * 0.5, R * (0.28 + 0.24 * r()), R * (lod > 1 ? 0.04 : 0.07));
    }
    g.fill();
  }

  const FORMS = {
    // reach and tip by whorl position t, 0 the lowest whorl and 1 the top; everything in units of the tree's height
    old: (r) => {
      const cb = 0.7 + 0.07 * r(), R = 0.29 + 0.07 * r(), drop = 0.1 + 0.06 * r();
      return { cb, R, girth: 0.0155, n: 5, per: 8, size: 0.034, extra: 3.4, strays: 0, tuftFrom: 0.72, reach: (t) => R * (1 - 0.84 * Math.pow(t, 1.05)), tip: (t, q) => 0.955 - drop * Math.pow(q / R, 2.2) };
    },
    relic: (r) => {
      const cb = 0.78 + 0.04 * r(), R = 0.24 + 0.06 * r(), drop = 0.05 + 0.04 * r();
      return { cb, R, girth: 0.015, n: 3, per: 8, size: 0.034, extra: 2.4, strays: 5, tuftFrom: 0.75, reach: (t) => R * (1 - 0.8 * t), tip: (t, q) => 0.96 - drop * Math.pow(q / R, 2) };
    },
    umbrella: (r) => {
      const cb = 0.54 + 0.08 * r(), R = 0.23 + 0.05 * r(), rise = 0.05 + 0.03 * r();
      return { cb, R, girth: 0.0145, n: 6 + Math.floor(r() * 2), per: 8, size: 0.035, extra: 2.4, strays: 0, tuftFrom: 0.6, reach: (t) => R * (t < 0.2 ? lerp(0.84, 1, t / 0.2) : Math.sqrt(Math.max(0.02, 1 - Math.pow((t - 0.2) / 0.83, 2)))), tip: (t) => lerp(cb, 0.93, t) + rise * (1 - 0.6 * t) };
    },
    barrel: (r) => {
      const cb = 0.36 + 0.1 * r(), R = 0.16 + 0.035 * r(), ph = r() * 6, flat = 0.12 + 0.2 * r();
      return { cb, R, girth: 0.0135, n: 9 + Math.floor(r() * 2), per: 7, size: 0.034, extra: 1.6, strays: 0, tuftFrom: 0.5, reach: (t) => R * (0.78 + 0.13 * Math.sin(t * 7 + ph) + flat * sstep(0.5, 0.8, t)) * Math.sqrt(Math.max(0.03, 1 - Math.pow(Math.max(0, (t - 0.72) / 0.29), 2))), tip: (t) => lerp(cb, 0.94, t) + 0.035 };
    },
    cone: (r) => {
      const cb = 0.1 + 0.08 * r(), R = 0.22 + 0.06 * r(), p = 0.7 + 0.35 * r();
      return { cb, R, girth: 0.012, n: 10 + Math.floor(r() * 3), per: 8, size: 0.034, extra: 4, strays: 0, tuftFrom: 0.3, reach: (t) => R * Math.pow(1 - t, p) + 0.02, tip: (t) => lerp(cb, 0.95, t) + lerp(-0.015, 0.045, t) };
    },
  };

  // Branches leave the trunk in whorls all the way round and are drawn from the far side to the near one.
  function araucaria(g, x, yb, H, o) {
    const r = rng(o.seed), c = o.tone, lod = o.lod, F = FORMS[o.form](r);
    const q0 = r(), lean = (o.lean == null ? (q0 - 0.5) * 0.05 : o.lean) * H, bow = (r() - 0.5) * 0.03 * H;
    const lop = 0.16 * r(), lopA = r() * TAU;
    const tx = (v) => x + lean * v * v + bow * Math.sin(v * Math.PI);
    const ty = (v) => yb - v * H;
    const dx = o.sx - x, dy = o.sy - (yb - 0.85 * H), dl = Math.hypot(dx, dy), lx = dx / dl, ly = dy / dl;
    const parts = [], tilt = 0.1, spots = [];
    const free = (p, R) => spots.every((s) => (s[1] - p[2]) * (s[1] - p[2]) > 1.4 || Math.hypot(s[0][0] - p[0], s[0][1] - p[1]) > 0.72 * (R + s[2]) * H);
    const put = (az, q, v) => [tx(Math.min(v, 0.95)) + Math.cos(az) * q * H, ty(v) + Math.sin(az) * q * H * tilt, Math.sin(az)];
    const gap = r() * TAU, gapW = 0.25 + 0.4 * r(), gapT = r();
    for (let k = 0; k < F.n; k++) {
      const t = k / (F.n - 1), s = lerp(F.cb, 0.93, t), off = r() * TAU, per = Math.max(3, Math.round(F.per * (1 - 0.45 * t)));
      for (let i = 0; i < per; i++) {
        const az = off + ((i + 0.55 * (r() - 0.5)) / per) * TAU;
        const inGap = Math.abs(Math.atan2(Math.sin(az - gap), Math.cos(az - gap))) < gapW && Math.abs(t - gapT) < 0.35;
        const q = F.reach(t) * (0.86 + 0.26 * r()) * (1 + lop * Math.cos(az - lopA)), z = Math.sin(az);
        const s0 = s + (r() - 0.5) * 0.036, v = F.tip(t, q) + (r() - 0.5) * 0.028;
        const a0 = put(az, 0, s0);
        if (inGap || r() < 0.06) {
          if (lod > 1 && r() < 0.6) { const b = put(az, q * (0.16 + 0.2 * r()), s0 + 0.006); parts.push({ z: z * 0.2, limb: [a0, a0, b, b], w: 0.0075 }); }
          continue;
        }
        const sag = 0.02 * (1 - t) * (r() - 0.25), e = put(az, q, v);
        const side = Math.abs(Math.cos(az)), up = v - s0;
        parts.push({ z: z > 0 ? z + 0.01 : z * 0.6, limb: [a0, put(az, q * 0.4, s0 - sag * side + lerp(0.5, 0.1, side) * up), put(az, q * 0.8, s0 + lerp(0.8, 0.36, side) * up), e], w: (0.0086 - 0.003 * t) * (0.5 + 0.5 * side) });
        const R0 = F.size * (0.82 + 0.42 * r()) * (1 - 0.12 * t);
        parts.push({ z, tuft: e, R: R0, ax: Math.cos(az) * 0.55 });
        spots.push([e, z, R0]);
        for (let j = 0, m = F.extra * (0.5 + r()) * (1 - 0.4 * t); j < m - 0.5; j++) {
          const f = lerp(F.tuftFrom, 0.98, r()), az2 = az + (r() - 0.5) * 0.5, u = f * f;
          const p = put(az2, q * f, lerp(s0, v, u) + 0.008 + 0.026 * r()), b = put(az, q * f * 0.8, lerp(s0, v, u * 0.5));
          const R1 = F.size * (0.6 + 0.45 * r());
          if (!free(p, R1)) continue;
          spots.push([p, Math.sin(az2), R1]);
          if (lod) parts.push({ z: Math.sin(az2) * (Math.sin(az2) > 0 ? 1 : 0.7), limb: [b, put(az2, q * f * 0.94, lerp(s0, v, u * 0.6)), p, p], w: 0.0036 });
          parts.push({ z: Math.sin(az2) * 0.98, tuft: p, R: R1, ax: Math.cos(az2) * 0.5 });
        }
      }
    }
    for (let i = 0; i < 5; i++) parts.push({ z: 0.3 - 0.3 * i, tuft: put(r() * TAU, 0.03 * r(), 0.935 + 0.03 * r()), R: F.size * (0.8 + 0.3 * r()), ax: (r() - 0.5) * 0.6 });
    for (let i = 0; i < (o.strays == null ? F.strays : o.strays); i++) {
      const v = lerp(F.cb * 0.6, F.cb - 0.025, r()), s = h1(o.seed * 7 + i, 5) < 0.5 ? -1 : 1, q = 0.026 + 0.07 * r() * r(), az = s < 0 ? Math.PI : 0;
      const p = put(az, q, v + 0.015);
      if (q > 0.035) parts.push({ z: -0.1, limb: [put(az, 0, v), put(az, q * 0.6, v - 0.004), p, p], w: 0.004 });
      parts.push({ z: -0.2, tuft: p, R: F.size * (0.42 + 0.3 * r()), ax: s * 0.4 });
    }
    parts.push({ z: 0, trunk: 1 });
    parts.sort((a, b) => b.z - a.z);
    let bag = [];
    const brush = () => {
      if (!bag.length) bag = BRUSHES.map((_, i) => [r(), i]).sort((a, b) => a[0] - b[0]).map((q) => q[1]);
      return bag.pop();
    };
    for (const p of parts) {
      const near = clamp(0.5 - 0.5 * p.z, 0, 1);
      if (p.trunk) {
        const w0 = H * F.girth, w1 = w0 * 0.52, L = [], Q = [];
        for (let i = 0; i <= 20; i++) {
          const v = (i / 20) * 0.94, hw = lerp(w0, w1, Math.pow(i / 20, 0.8)) * (1 + 0.55 * Math.pow(1 - i / 20, 14));
          L.push([tx(v) - hw, ty(v)]);
          Q.unshift([tx(v) + hw, ty(v)]);
        }
        g.fillStyle = css(c.wood);
        g.beginPath();
        L.concat(Q).forEach((q, i) => (i ? g.lineTo(q[0], q[1]) : g.moveTo(q[0], q[1])));
        g.closePath();
        g.fill();
        if (lod > 1) {
          const E = lx > 0 ? Q : L, k = lx > 0 ? -1 : 1;
          g.fillStyle = css(mix(c.wood, c.lit, 0.55));
          g.beginPath();
          E.forEach((q, i) => (i ? g.lineTo(q[0], q[1]) : g.moveTo(q[0], q[1])));
          for (let i = E.length - 1; i >= 0; i--) g.lineTo(E[i][0] + k * w0 * (0.3 + 0.22 * Math.sin(i * 2.3 + lop * 40)), E[i][1]);
          g.closePath();
          g.fill();
        }
      } else if (p.limb) {
        const [a, b, d, e] = p.limb;
        g.strokeStyle = css(mix(c.back, c.wood, sstep(0.1, 0.6, near)));
        g.lineCap = 'round';
        // stepped widths taper the limb toward its tip
        const at = (t) => { const s = 1 - t; return [0, 1].map((i) => s * s * s * a[i] + 3 * s * s * t * b[i] + 3 * s * t * t * d[i] + t * t * t * e[i]); };
        const steps = lod > 1 ? 7 : lod ? 3 : 1, fine = lod ? 6 : 8;
        for (let i = 0; i < steps; i++) {
          g.lineWidth = H * p.w * lerp(1, 0.5, i / Math.max(1, steps - 1));
          g.beginPath();
          for (let j = 0; j <= fine; j++) { const q = at((i + j / fine) / steps); j ? g.lineTo(q[0], q[1]) : g.moveTo(q[0], q[1]); }
          g.stroke();
        }
      } else {
        const k = sstep(0, 0.75, near), cc = { dark: mix(c.back, c.dark, k), mid: mix(c.back, c.mid, k), needle: mix(mix(c.back, c.needle, 0.4), c.needle, k) };
        tuft(g, r, p.tuft[0], p.tuft[1], p.R * H, p.ax, cc, lod, lx, ly, lod ? brush() : 0);
      }
    }
  }

  // A young araucaria: a narrow cone of drooping branches clothed in needles from trunk to tip, with turned-up ends.
  function young(g, x, yb, H, o) {
    const r = rng(o.seed), c = o.tone, lean = o.lean * H, W = o.wide * H, dx = o.sx - x, lx = dx / Math.hypot(dx, o.sy - yb), parts = [];
    const tx = (v) => x + lean * v * v, ty = (v) => yb - v * H;
    const needles = (P, w, m, side) => {
      for (let j = 0; j < m; j++) {
        const f = (P.length - 1) * (0.1 + 0.9 * r()), i = Math.min(P.length - 2, Math.floor(f)), k = f - i, a = P[i], b = P[i + 1];
        const e = side || (j % 2 ? 1 : -1), t = Math.atan2(b[1] - a[1], b[0] - a[0]) + e * (0.45 + 0.5 * r()), l = w * (1.4 + 1.5 * r()), hw = w * 0.17;
        const px = lerp(a[0], b[0], k), py = lerp(a[1], b[1], k), sx = Math.cos(t), sy = Math.sin(t);
        g.beginPath();
        g.moveTo(px - sy * hw, py + sx * hw);
        g.lineTo(px + sx * l, py + sy * l);
        g.lineTo(px + sy * hw, py - sx * hw);
        g.fill();
      }
    };
    const spray = (P, w) => {
      g.beginPath();
      const n = P.length - 1, at = (i, e) => { const a = P[Math.max(0, i - 1)], b = P[Math.min(n, i + 1)], d = Math.hypot(b[0] - a[0], b[1] - a[1]) || 1, hw = w * (0.55 + 0.45 * Math.sin(Math.PI * Math.min(1, 0.15 + 0.75 * (i / n)))) * (1 - Math.pow(i / n, 4)); return [P[i][0] - (e * hw * (b[1] - a[1])) / d, P[i][1] + (e * hw * (b[0] - a[0])) / d]; };
      for (let i = 0; i <= n; i++) g.lineTo(...at(i, 1));
      for (let i = n; i >= 0; i--) g.lineTo(...at(i, -1));
      g.fill();
    };
    const reach = (v) => W * Math.pow(1 - v, 0.72) * (0.93 + 0.07 * Math.sin(v * 11 + o.seed)) + 0.014 * H;
    for (let v = o.foot; v < 0.94; v += (0.052 + 0.05 * r()) * (1 - 0.35 * v) * o.gap) {
      const n = v > 0.75 ? 4 : 5 + Math.floor(r() * 2), off = r() * TAU;
      for (let i = 0; i < n; i++) {
        const az = off + ((i + 0.7 * (r() - 0.5)) / n) * TAU, q = reach(v) * (0.7 + 0.42 * r()), cx = Math.cos(az) * q, z = Math.sin(az), v0 = v + (r() - 0.5) * 0.03;
        const dip = H * (0.035 * (1 - v) * (0.4 + r()) - 0.035 * v), up = q * (0.02 + 0.26 * r()), P = [], a = [tx(v0), ty(v0)];
        const b = [a[0] + cx * (0.45 + 0.3 * r()), a[1] + dip * 0.8 + z * q * -0.16], e = [a[0] + cx, a[1] + dip * 0.7 - up + z * q * -0.22];
        for (let j = 0; j <= 7; j++) { const t = j / 7, m = 1 - t; P.push([m * m * a[0] + 2 * m * t * b[0] + t * t * e[0], m * m * a[1] + 2 * m * t * b[1] + t * t * e[1]]); }
        parts.push({ z, P, w: H * o.fat * (0.8 + 0.4 * r()) * (1 - 0.35 * v), sun: (cx / W) * lx + 0.5 * r() });
      }
    }
    parts.push({ z: 0, trunk: 1 });
    parts.sort((a, b) => b.z - a.z);
    for (const p of parts) {
      if (p.trunk) {
        g.strokeStyle = css(c.wood);
        g.lineCap = 'round';
        g.lineWidth = H * 0.02;
        g.beginPath();
        g.moveTo(x, yb);
        g.quadraticCurveTo(tx(0.5) - lean * 0.12, ty(0.5), tx(0.96), ty(0.96));
        g.stroke();
        continue;
      }
      const k = sstep(-0.2, 0.7, p.z), hi = p.P.map((q) => [q[0] + lx * p.w * 0.1, q[1] - p.w * 0.28]);
      g.fillStyle = css(mix(c.dark, c.back, 0.75 * k));
      spray(p.P, p.w);
      needles(p.P, p.w, o.fine, 0);
      if (p.sun < 0.16) continue;
      g.fillStyle = css(mix(mix(c.mid, c.needle, p.sun > 0.5 ? 0.5 : 0), c.back, 0.6 * k));
      spray(hi.slice(2), p.w * 0.5);
      needles(hi.slice(2), p.w * 0.8, Math.round(o.fine * 0.4), p.P[7][0] > x ? -1 : 1);
    }
    const tip = [[tx(0.86), ty(0.86)], [tx(0.92), ty(0.92)], [tx(1), ty(1)]];
    g.fillStyle = css(c.dark);
    spray(tip, H * o.fat * 0.55);
    needles(tip, H * o.fat * 0.6, o.fine, 0);
  }

  // ---------------------------------------------------------------- broadleaf trees, ferns, grass

  // A distant leafy mass: a lobed outline.
  function mass(g, r, x, y, rx, ry) {
    const p0 = r() * TAU, p1 = r() * TAU, p2 = r() * TAU, k = 5, n = 30;
    g.beginPath();
    for (let i = 0; i < n; i++) {
      const a = (i / n) * TAU, under = Math.max(0, Math.sin(a));
      const q = (1 + 0.1 * Math.sin(2 * a + p0) + 0.07 * Math.sin(3 * a + p1) + 0.1 * Math.abs(Math.sin(0.5 * k * a + p2)) + 0.03 * Math.sin(2 * k * a + p1)) * (1 - 0.22 * under);
      const px = x + Math.cos(a) * rx * q, py = y + Math.sin(a) * ry * q;
      i ? g.lineTo(px, py) : g.moveTo(px, py);
    }
    g.closePath();
    g.fill();
  }

  const LEAFY = {
    dome: { w: 0.95, stem: 0.16, boughs: 6, flat: 0.8, arch: 0.6 },
    tall: { w: 0.6, stem: 0.2, boughs: 6, flat: 0.95, arch: 0.75 },
    shrub: { w: 1.5, stem: 0, boughs: 5, flat: 0.7, arch: 0.55 },
  };
  // Trees and shrubs on the far ridge, where only the silhouette shows.
  function broadleaf(g, r, x, yb, H, kind, c) {
    const K = LEAFY[kind], W = H * K.w * (0.85 + 0.35 * r()), stem = H * K.stem * (0.8 + 0.4 * r()), n = K.boughs + Math.floor(r() * 3), B = [];
    const lean = (r() - 0.5) * 0.22 * H, ch = H - stem, cy = yb - stem - ch * 0.42;
    for (let i = 0; i < n; i++) {
      const a = Math.PI * (1 + (i + 0.1 + 0.8 * r()) / n), q = 0.35 + 0.4 * r();
      B.push([x + lean + Math.cos(a) * W * 0.62 * q, cy + Math.sin(a) * ch * K.arch * q + (r() - 0.3) * ch * 0.1, W * (0.2 + 0.11 * r())]);
    }
    B.push([x + lean + (r() - 0.5) * W * 0.2, cy, W * 0.3]);
    if (kind === 'shrub') B.push([x - W * 0.2, yb - ch * 0.2, W * 0.26], [x + W * 0.22, yb - ch * 0.18, W * 0.24]);
    B.sort((a, b) => a[1] - b[1]);
    if (stem > 0) {
      g.strokeStyle = css(c.dark);
      g.lineCap = 'round';
      for (const b of B.filter((_, i) => i % 2 === 0)) {
        g.lineWidth = H * 0.028;
        g.beginPath();
        g.moveTo(x, yb + H * 0.03);
        g.quadraticCurveTo(x + lean * 0.3, yb - stem * 0.9, lerp(x + lean, b[0], 0.75), b[1] + b[2] * 0.2);
        g.stroke();
      }
    }
    g.fillStyle = css(c.dark);
    for (const [bx, by, R] of B) mass(g, r, bx, by, R, R * K.flat);
  }

  // Shrubs are painted leaf by leaf. Leaves of one tone share a direction of growth and fuse into broad masses with a leafy edge.
  function shrub(g, r, x, yb, H, kind, c, lx, U, twigs) {
    const leaf = (px, py, a, l, k) => {
      const sx = Math.cos(a) * l, sy = Math.sin(a) * l, ox = -sy * k, oy = sx * k;
      g.moveTo(px, py);
      g.quadraticCurveTo(px + sx * 0.45 + ox, py + sy * 0.45 + oy, px + sx, py + sy);
      g.quadraticCurveTo(px + sx * 0.45 - ox, py + sy * 0.45 - oy, px, py);
    };
    const layer = (col, fn) => { g.fillStyle = css(col); g.beginPath(); fn(); g.fill(); };
    const twig = (px, py, a, l, w) => {
      g.strokeStyle = css(c.dark);
      g.lineCap = 'round';
      g.lineWidth = w;
      const bend = (r() - 0.5) * 0.5, ex = px + Math.cos(a) * l, ey = py + Math.sin(a) * l;
      g.beginPath();
      g.moveTo(px, py);
      g.quadraticCurveTo(px + Math.cos(a + bend) * l * 0.5, py + Math.sin(a + bend) * l * 0.5, ex, ey);
      g.stroke();
      layer(c.dark, () => { for (let i = 0; i < 6; i++) { const f = 0.45 + 0.11 * i; leaf(lerp(px, ex, f), lerp(py, ey, f), a + (i % 2 ? 1 : -1) * (0.5 + 0.4 * r()), U * (0.08 + 0.03 * r()), 0.26); } });
    };

    if (kind === 'broom') {
      // many upright stems, bare below and brushy above
      const n = 11 + Math.floor(r() * 5), lean = (r() - 0.5) * 0.25, S = [];
      for (let i = 0; i < n; i++) {
        const u = lerp(-1, 1, (i + r()) / n), a = -Math.PI / 2 + lean + u * 0.62, l = H * (0.62 + 0.42 * r()) * (1 - 0.2 * u * u);
        S.push({ u, a, l, x0: x + u * H * 0.12, q: r() });
      }
      S.sort((p, q) => p.q - q.q);
      for (const q of S) {
        const b = q.a + q.u * 0.12, at = (f) => [q.x0 + Math.cos(lerp(b, q.a, f)) * q.l * f, yb + Math.sin(lerp(b, q.a, f)) * q.l * f];
        const face = 0.6 * q.u * lx + 0.7 * q.q, tone = mix(c.dark, c.mid, sstep(0.1, 0.75, face));
        g.strokeStyle = css(c.dark);
        g.lineWidth = H * 0.022;
        g.beginPath();
        g.moveTo(...at(0));
        g.lineTo(...at(0.9));
        g.stroke();
        const brush = (f0, m, wide, l, dx) => { for (let i = 0; i < m; i++) { const f = lerp(f0, 1, (i + r()) / m), p = at(f); leaf(p[0] + dx, p[1], q.a + (i % 2 ? 1 : -1) * wide * (0.5 + 0.7 * r()), H * l * (0.8 + 0.6 * r()) * (1.15 - 0.5 * f), 0.22); } };
        layer(tone, () => brush(0.22, 26, 0.75, 0.15, 0));
        if (face > 0.45) layer(mix(c.mid, c.lit, 0.35 + 0.4 * sstep(0.45, 1, face)), () => brush(0.55, 9, 0.5, 0.11, lx * H * 0.014));
      }
      return;
    }

    if (kind === 'arch') {
      // a clump of long leaves that arch over and hang
      const n = 34, S = [];
      for (let i = 0; i < n; i++) { const u = lerp(-1, 1, (i + r()) / n); S.push({ u, l: H * (0.6 + 0.7 * r()) * (0.78 + 0.22 * Math.abs(u)), q: r() }); }
      S.sort((p, q) => q.q * 0.6 - Math.abs(q.u) * 0.4 - (p.q * 0.6 - Math.abs(p.u) * 0.4));
      for (const q of S) {
        const ex = x + q.u * q.l * 1.02, top = yb - q.l * (0.98 - 0.4 * Math.abs(q.u)), ey = top + q.l * (0.1 + 0.42 * Math.abs(q.u) * (0.6 + 0.6 * q.q)), x0 = x + q.u * H * 0.26, kx = x + q.u * q.l * 0.42, ky = top - q.l * 0.16, w = H * 0.03;
        const face = 0.5 * q.u * lx + 0.8 * q.q;
        layer(face > 0.72 ? mix(c.mid, c.lit, 0.55) : mix(c.dark, c.mid, sstep(0.1, 0.6, face)), () => {
          g.moveTo(x0 - w * 0.6, yb);
          g.quadraticCurveTo(kx - w, ky, ex, ey);
          g.quadraticCurveTo(kx + w, ky + w * 2, x0 + w * 0.6, yb);
        });
      }
      return;
    }

    // round: a few boughs of unequal size, each a dark mass with one side opened up by light
    const W = H * (0.62 + 0.3 * r()), n = 4 + Math.floor(r() * 3), hi = (r() - 0.5) * 1.1, B = [];
    for (let i = 0; i < n; i++) {
      const u = lerp(-1, 1, (i + 0.2 + 0.6 * r()) / n), tall = (1 - 0.55 * Math.pow(Math.abs(u - hi) / 1.5, 1.3)) * (0.74 + 0.36 * r()), R = H * (0.21 + 0.1 * r());
      B.push([x + u * W * 0.72, yb - Math.max(R * 0.6, H * tall - R * 0.9), R * (1.05 + 0.3 * r()), R]);
    }
    for (let i = 0; i < 3; i++) B.push([x + lerp(-0.62, 0.62, (i + r()) / 3) * W, yb - H * (0.12 + 0.14 * r()), H * 0.3, H * 0.24]);
    B.sort((p, q) => p[1] - q[1]);
    for (let i = 0, m = twigs ? Math.floor(r() * 2.6) : 0, e = r() < 0.5 ? -1 : 1; i < m; i++) { const b = B[Math.floor(r() * 4)], a = -Math.PI / 2 + e * (i ? -0.5 - 0.6 * r() : 0.3 + 0.7 * r()); twig(b[0], b[1], a, b[3] + U * (0.08 + 0.2 * r()), U * 0.014); }
    const spot = (root, px, py, rx, ry, a, q, jit, l, k) => { const x1 = px + Math.cos(a) * rx * q, y1 = py + Math.sin(a) * ry * q; leaf(x1, y1, Math.atan2((y1 - root[1]) / ry - 0.5, (x1 - root[0]) / rx) + (r() - 0.5) * jit, U * l * (0.75 + 0.5 * r()), k); };
    B.forEach(([bx, by, rx, ry], i) => {
      const root = [bx, by + ry * 0.3];
      const low = clamp(i / (B.length - 1), 0, 1), sh = mix(mix(c.mid, c.dark, 0.72), c.dark, low);
      layer(sh, () => {
        g.ellipse(bx, by, rx * 0.92, ry * 0.9, 0, 0, TAU);
        // the rim grows in bunches with gaps between them
        for (let j = 0, m = Math.round(clamp((11 * rx) / U, 7, 24)); j < m; j++) { const a = ((j + r()) / m) * TAU, o = 0.66 + 0.2 * r(), z = 0.1 * U / rx; for (let e = 0; e < 8; e++) spot(root, bx, by, rx, ry, a + (e - 3.5) * 0.5 * z, o + 0.12 * r(), 1.1, 0.1, 0.28); }
      });
      const sx = bx + lx * rx * 0.2, sy = by - ry * 0.3, keep = 1 - 0.55 * low;
      layer(mix(sh, c.mid, 0.75 * keep + 0.1), () => {
        g.ellipse(sx, sy, rx * 0.52, ry * 0.4, lx * 0.3, 0, TAU);
        for (let j = 0, m = Math.round(clamp((34 * H) / U, 30, 60)); j < m; j++) spot(root, sx, sy, rx * 0.62, ry * 0.54, r() * TAU, 0.6 + 0.5 * r(), 1.2, 0.095, 0.3);
      });
      if (low < 0.75) layer(mix(c.mid, c.lit, 0.85 * keep), () => {
        const tx = bx + lx * rx * 0.34, ty = by - ry * 0.56;
        for (let j = 0, m = 20; j < m; j++) spot(root, tx, ty, rx * 0.5, ry * 0.26, r() * TAU, Math.sqrt(r()), 0.8, 0.095, 0.3);
      });
    });
  }

  function treeFern(g, r, x, yb, H, c, lx, tip, curl) {
    const lean = (r() - 0.5) * 0.3 * H, cx = x + lean, cy = yb - H * 0.6, n = 12 + Math.floor(r() * 3), order = [];
    g.strokeStyle = css(c.dark);
    g.lineCap = 'round';
    g.lineWidth = H * 0.05;
    g.beginPath();
    g.moveTo(x, yb + H * 0.04);
    g.quadraticCurveTo(x + lean * 0.1, yb - H * 0.32, cx, cy);
    g.stroke();
    for (let i = 0; i < n; i++) {
      const a = lerp(-1.6, 1.6, (i + 0.8 * r()) / (n - 0.2));
      order.push([a + Math.sign(a) * 0.07, 0.4 + 0.24 * r(), r()]);
    }
    order.sort((a, b) => a[2] - b[2]);
    for (const [a, l, q] of order) {
      // fronds near the vertical lean to one side and arch over level: a tip that rolls back down would look like a knob
      const near = Math.abs(a) < 0.45, L = H * l * (near ? 0.85 : 1), sx = Math.sin(near ? tip * (0.3 + 0.5 * q) : a), up = Math.cos(a), ex = cx + sx * L * (near ? 1.5 : 0.95 + 0.25 * q), ey = cy - up * L * (near ? 0.62 - 0.35 * Math.abs(sx) : 0.55) + (near ? 0 : Math.abs(sx) * L * (0.2 + 0.42 * q));
      const kx = cx + sx * L * (near ? 0.15 : 0.5), ky = cy - L * (near ? 0.5 : 0.3 + 0.42 * Math.max(0, up));
      g.strokeStyle = css(mix(c.dark, sx * lx > 0.1 ? c.lit : c.mid, 0.25 + 0.6 * q));
      g.lineCap = 'butt';
      const at = (s) => { const m = 1 - s; return [m * m * cx + 2 * m * s * kx + s * s * ex, m * m * cy + 2 * m * s * ky + s * s * ey]; };
      g.lineWidth = H * 0.011;
      g.beginPath();
      g.moveTo(cx, cy);
      g.quadraticCurveTo(kx, ky, ex, ey);
      g.stroke();
      g.lineWidth = H * 0.013;
      g.beginPath();
      // leaflets hang from the rib, longest at its middle
      for (let j = 2; j <= 17; j++) {
        const s = j / 18, p = at(s), p2 = at(s + 0.03), dx = p2[0] - p[0], dy = p2[1] - p[1], d = Math.hypot(dx, dy) || 1, f = H * (near ? 0.048 : 0.07) * Math.sin(Math.PI * Math.pow(s, 0.7)) + H * 0.004;
        for (const e of [-1, 1]) {
          g.moveTo(p[0], p[1]);
          g.lineTo(p[0] + (dx / d) * f * 0.6 - e * (dy / d) * f * 0.75, p[1] + (dy / d) * f * 0.6 + e * (dx / d) * f * 0.75 + f * 0.25);
        }
      }
      g.stroke();
    }
    if (curl) {
      // one young frond, still rolled up
      const ux = cx - H * 0.125, uy = cy - H * 0.305, R = H * 0.032;
      g.strokeStyle = css(mix(c.dark, c.mid, 0.35));
      g.lineWidth = H * 0.02;
      g.beginPath();
      g.moveTo(cx, cy);
      g.quadraticCurveTo(cx - H * 0.035, cy - H * 0.2, ux + R, uy + R * 0.1);
      for (let i = 1; i <= 16; i++) { const t = i / 16, b = -t * 4.8, q = R * (1 - 0.6 * t); g.lineTo(ux + Math.cos(b) * q, uy + Math.sin(b) * q); }
      g.stroke();
    }
  }

  function grass(g, r, rd, x0, x1, H, count) {
    g.beginPath();
    for (let i = 0; i < count; i++) {
      const cx = lerp(x0, x1, r()), yb = ridgeAt(rd, cx) + H * 0.3, sz = H * (0.4 + 0.8 * r() * r());
      for (let j = 0, n = 4 + Math.floor(r() * 4); j < n; j++) {
        const bx = cx * rd.w + (r() - 0.5) * sz * 1.1, l = sz * (0.5 + 0.6 * r()), k = (r() - 0.5) * sz * 0.9, bw = sz * 0.07;
        g.moveTo(bx - bw, yb);
        g.quadraticCurveTo(bx - bw * 0.5 + k * 0.3, yb - l * 0.6, bx + k, yb - l);
        g.quadraticCurveTo(bx + bw * 0.5 + k * 0.3, yb - l * 0.6, bx + bw, yb);
        g.closePath();
      }
    }
    g.fill();
  }

  // ---------------------------------------------------------------- scene

  function render(ctx, w, h, { dark }) {
    const P = dark ? NIGHT : DAY, S = w, sunX = 0.7 * w, sunY = 0.165 * h;
    fillAll(ctx, w, h, vlin(ctx, 0, 0.44 * h, P.sky));
    if (dark) {
      stars(ctx, w, h, S, 41, 190, 0, 0.33, '#E8F0FF', 0.75);
      glow(ctx, sunX, sunY, 0.62 * S, '#A9C0EA', 0.2);
      moonFace(ctx, sunX, sunY, 0.036 * S, '#F3F1E6', 1, 25, 0, 0.12);
    } else {
      glow(ctx, sunX, sunY, 1.05 * S, '#FFF6DF', 0.62);
      glow(ctx, sunX, sunY, 0.2 * S, '#FFFBEF', 0.6);
      ctx.fillStyle = css('#FFFEFA');
      ctx.beginPath();
      ctx.arc(sunX, sunY, 0.034 * S, 0, TAU);
      ctx.fill();
    }

    const mist = (y0, y1, a, seed, wob, tiltY) => {
      const cc = hx(P.mist), c = field(w, h, 120, (u, v, out) => {
        const e = v + wob * f2(u * 2.1 + seed, v * 9, seed, 3) + (tiltY || 0) * (u - 0.5);
        out[0] = cc[0]; out[1] = cc[1]; out[2] = cc[2];
        out[3] = 255 * a * sstep(y0, y1, e);
      });
      blit(ctx, c, 0, 0, w, h);
    };
    const bell = (x, c, s) => Math.exp(-((x - c) / s) * ((x - c) / s));
    const land = (fn) => ridge(w, h, S, fn);
    // the foot of every hill dissolves into mist
    const hill = (g, rd, col, depth) => {
      ridgePath(g, rd);
      g.fillStyle = vlin(g, rd.top, rd.top + depth * h, [[0, col], [0.35, mix(col, P.mist, 0.22)], [0.7, mix(col, P.mist, 0.6)], [1, mix(col, P.mist, 0.85)]]);
      g.fill();
    };
    // draws on a sheet of its own, veils it with mist by height, fades its foot out, then lays it on the picture
    const sheet = (y0, y1, veil, fade, draw) => {
      // thousands of small paths: a CPU-backed canvas draws them many times faster than a GPU one
      const L = mk(w, Math.ceil((y1 - y0) * h)), g = L.getContext('2d', { willReadFrequently: true }), top = Math.round(y0 * h);
      g.translate(0, -top);
      draw(g);
      g.globalCompositeOperation = 'source-atop';
      g.fillStyle = vlin(g, veil[0] * h, veil[1] * h, veil[2].map((a, i, A) => [i / (A.length - 1), P.mist, a]));
      g.fillRect(0, top, w, L.height);
      if (fade) {
        g.globalCompositeOperation = 'destination-out';
        g.fillStyle = vlin(g, fade[0] * h, fade[1] * h, [[0, '#000000', 0], [0.25, '#000000', 0.16], [0.5, '#000000', 0.5], [0.75, '#000000', 0.84], [1, '#000000', 1]]);
        g.fillRect(0, top, w, L.height);
      }
      ctx.drawImage(L, 0, top);
    };
    const light = (x, y) => { const dx = sunX - x, dy = sunY - y, d = Math.hypot(dx, dy); return [dx / d, dy / d]; };
    const SHRUBS = { dome: 'round', tall: 'broom', shrub: 'round' };
    const leafy = (g, rd, xn, H, kind, seed, c, lod, sink) => {
      const x = xn * w, y = ridgeAt(rd, xn) + ((sink || 0) + 0.06 * H) * h, lx = light(x, y)[0];
      if (lod) return shrub(g, rng(seed), x, y, H * h * (lod > 1 ? 0.86 : 0.9), SHRUBS[kind] || kind, c, lx, Math.sqrt(H * 0.02) * h, lod > 1);
      broadleaf(g, rng(seed), x, y, H * h, kind, c);
    };
    // broadleaf forest between x0 and x1: emergent trees behind, lower crowns and shrubs before them
    const woods = (g, rd, x0, x1, H, count, seed, c, lod, gap) => {
      const r = rng(seed);
      for (let row = 0; row < 3; row++) for (let i = 0; i < count; i++) {
        const xn = lerp(x0, x1, (i + r()) / count), e = sstep(0, 0.2, (xn - x0) / (x1 - x0)) * sstep(0, 0.2, (x1 - xn) / (x1 - x0)), q = r(), z = r();
        const swell = 0.75 + 0.45 * n1(xn * 11 + 0.5, seed + 5), hh = H * swell * (row ? 0.62 - 0.14 * row + 0.28 * z : 0.7 + 0.45 * z) * (0.35 + 0.65 * e);
        if ((!row && q < 0.3) || hh < 0.28 * H || (gap && gap.some((e) => xn > e[0] && xn < e[1]))) continue;
        const kind = row === 2 ? 'shrub' : (lod ? q >= 0.55 && q < 0.75 : q >= 0.7) ? 'tall' : 'dome';
        leafy(g, rd, xn, hh, kind, seed * 31 + row * 977 + i * 13, c, lod, row * 0.12 * H);
      }
    };
    const pine = (g, rd, xn, H, form, seed, tone, lod, more) => araucaria(g, xn * w, ridgeAt(rd, xn) + (0.004 + ((more && more.sink) || 0)) * h, H * h, { form, seed, tone, lod, sx: sunX, sy: sunY, ...more });
    const thin = (T, k) => Object.fromEntries(Object.entries(T).map(([n, v]) => [n, mix(v, P.mist, k)]));

    // far ranges
    const r0 = land((x) => 0.326 - 0.034 * bell(x, 0.17, 0.11) - 0.02 * bell(x, 0.33, 0.1) - 0.011 * bell(x, 0.52, 0.06) - 0.006 * f1(x * 6, 11, 4) - 0.003 * Math.abs(n1(x * 17, 19)));
    hill(ctx, r0, P.far[0], 0.085);
    const r1 = land((x) => 0.352 - 0.034 * bell(x, 0.86, 0.17) - 0.013 * bell(x, 0.6, 0.12) - 0.004 * bell(x, 0.1, 0.1) - 0.007 * f1(x * 6 + 4, 12, 4) - 0.002 * Math.abs(n1(x * 19, 18)));
    hill(ctx, r1, P.far[1], 0.075);
    mist(0.31, 0.385, 0.5, 31, 0.035, 0.02);

    // a far ridge with its skyline of forest, lone crowns and open grass
    const r2 = land((x) => 0.39 - 0.03 * bell(x, 0.56, 0.17) - 0.01 * bell(x, 0.02, 0.14) + 0.006 * x - 0.007 * f1(x * 5 + 9, 13, 3));
    sheet(0.3, 0.64, [0.3, 0.64, [0, 0]], null, (g) => {
      const T = P.tone[0], L = P.leaf[0];
      woods(g, r2, -0.04, 0.17, 0.015, 9, 61, L, 0);
      woods(g, r2, 0.47, 0.7, 0.013, 11, 62, L, 0, [[0.515, 0.566], [0.64, 0.7]]);
      [[0.521, 0.0085], [0.545, 0.0115], [0.5535, 0.007]].forEach(([x, H], i) => leafy(g, r2, x, H, 'tall', 640 + i, L, 0, 0.0016));
      woods(g, r2, 0.86, 1.05, 0.016, 8, 63, L, 0);
      [[0.035, 0.034, 'old', 1], [0.066, 0.026, 'umbrella', 2], [0.125, 0.03, 'old', 3], [0.53, 0.03, 'umbrella', 4], [0.565, 0.038, 'old', 5], [0.588, 0.026, 'barrel', 6], [0.745, 0.024, 'old', 8], [0.9, 0.034, 'umbrella', 9], [0.935, 0.024, 'old', 10], [0.98, 0.037, 'barrel', 11]]
        .forEach(([x, H, f, s]) => pine(g, r2, x, H, f, 700 + s, T, 0));
      hill(g, r2, P.ridge[0], 0.07);
    });
    mist(0.36, 0.44, 0.66, 37, 0.04, -0.02);

    // middle distance
    const r3 = land((x) => 0.438 - 0.032 * sstep(0.4, 1.0, x) - 0.012 * bell(x, 0.04, 0.12) - 0.006 * f1(x * 4 + 2, 14, 3));
    sheet(0.28, 0.56, [0.34, 0.46, [0, 0.08, 0.25, 0.55, 0.85]], [0.43, 0.5], (g) => {
      const T = P.tone[1], L = P.leaf[1];
      woods(g, r3, 0.56, 0.75, 0.026, 8, 71, thin(L, 0.42), 1);
      woods(g, r3, 0.85, 1.07, 0.036, 7, 72, L, 1);
      woods(g, r3, -0.05, 0.14, 0.024, 6, 73, L, 1);
      [[0.6, 0.06, 'umbrella', 21], [0.648, 0.086, 'old', 22], [0.705, 0.042, 'cone', 23], [0.505, 0.05, 'relic', 24], [0.96, 0.084, 'old', 25], [0.055, 0.078, 'old', 26], [0.1, 0.05, 'barrel', 28]]
        .forEach(([x, H, f, s]) => pine(g, r3, x, H, f, 800 + s, T, 1));
      hill(g, r3, P.ridge[1], 0.07);
    });
    mist(0.39, 0.48, 0.6, 43, 0.045, 0.03);

    // crowns standing in the fog, their hill hidden
    sheet(0.3, 0.56, [0.36, 0.48, [0.1, 0.2, 0.5, 0.8, 1]], [0.42, 0.475], (g) => {
      const flat = land((x) => 0.478 - 0.01 * Math.sin(x * 5)), T = P.tone[1];
      pine(g, flat, 0.545, 0.066, 'old', 842, T, 1);
    });

    // the near ridge
    const r4 = land((x) => 0.478 - 0.022 * bell(x, 0.24, 0.2) + 0.012 * bell(x, 0.6, 0.12) - 0.011 * sstep(0.68, 0.95, x) - 0.003 * f1(x * 7 + 1, 15, 3));
    sheet(0.2, 0.61, [0.3, 0.56, [0, 0.04, 0.09, 0.19, 0.4, 0.78, 0.95]], [0.485, 0.6], (g) => {
      const sapling = (g, xn, H, seed, o) => young(g, xn * w, ridgeAt(r4, xn) + 0.004 * h, H * h, { ...o, seed, tone: P.tone[2], sx: sunX, sy: sunY });
      const T = P.tone[2], F = P.leaf[2], B = thin(T, dark ? 0.24 : 0.36), V = thin(F, dark ? 0.16 : 0.24);
      pine(g, r4, 0.165, 0.153, 'old', 955, B, 2, { lean: 0.015 });
      pine(g, r4, 0.878, 0.12, 'umbrella', 947, B, 2);
      pine(g, r4, 0.03, 0.1, 'relic', 936, B, 2);
      woods(g, r4, 0.1, 0.29, 0.036, 5, 81, V, 2);
      woods(g, r4, 0.36, 0.49, 0.026, 4, 82, V, 2);
      woods(g, r4, 0.79, 1.02, 0.04, 6, 83, V, 2);
      pine(g, r4, 0.33, 0.243, 'old', 947, T, 2, { lean: -0.012, strays: 1 });
      pine(g, r4, 0.452, 0.132, 'umbrella', 945, T, 2, { lean: 0.02 });
      sapling(g, 0.385, 0.066, 943, { lean: 0.02, wide: 0.29, foot: 0.07, gap: 1.02, fat: 0.0175, fine: 30 });
      pine(g, r4, 0.8, 0.15, 'barrel', 947, T, 2);
      sapling(g, 0.732, 0.034, 945, { lean: -0.1, wide: 0.33, foot: 0.05, gap: 1.35, fat: 0.026, fine: 18 });
      sapling(g, 0.505, 0.022, 946, { lean: 0.03, wide: 0.4, foot: 0.04, gap: 1.6, fat: 0.032, fine: 14 });
      const r = rng(88);
      for (const [x, H, tip] of [[0.18, 0.036, -1], [0.275, 0.028, 1], [0.475, 0.02, -0.8], [0.842, 0.034, 1.1]]) treeFern(g, r, x * w, ridgeAt(r4, x) + 0.004 * h, H * h, F, light(x * w, 0.45 * h)[0], tip, x > 0.8);
      [[0.35, 0.015, 'round'], [0.42, 0.013, 'arch'], [0.765, 0.016, 'round'], [0.12, 0.018, 'broom'], [0.95, 0.018, 'arch'], [0.02, 0.016, 'round']].forEach(([x, H, kind], i) => leafy(g, r4, x, H, kind, 400 + i, F, 2));
      g.fillStyle = css(mix(P.ridge[2], F.dark, 0.35));
      grass(g, r, r4, 0, 1, 0.007 * h, 80);
      g.fillStyle = css(mix(P.ridge[2], F.dark, 0.14));
      const r5 = rng(89);
      [[0, 0.045, 18], [0.145, 0.23, 34], [0.25, 0.3, 18], [0.335, 0.44, 42], [0.75, 0.79, 14], [0.83, 1, 80]].forEach(([a, b, n]) => grass(g, r5, r4, a, b, 0.0072 * h, n));
      ridgePath(g, r4);
      g.fillStyle = css(P.ridge[2]);
      g.fill();
    });

    // the sea of fog: broad drifts, and the crests of three lost hills that rise out of it and sink back in
    // by day the drifts under the messages carry the scene's green, not the near-white of the mist between the trees
    const m0 = hx(dark ? P.mist : P.fog), m1 = hx(P.mistLow), swing = dark ? 0.72 : 1;
    const crests = [
      { y: (u) => 0.612 - 0.034 * bell(u, 0.78, 0.36) + 0.016 * bell(u, 0.2, 0.3), from: 0.16, to: 1.2, deep: 0.075, sd: 71, a: 0.85 },
      { y: (u) => 0.728 - 0.05 * bell(u, 0.23, 0.33) + 0.02 * u, from: -0.3, to: 0.86, deep: 0.1, sd: 72, a: 1 },
      { y: (u) => 0.876 - 0.036 * bell(u, 0.58, 0.27) - 0.02 * bell(u, 1.1, 0.2), from: -0.06, to: 1.22, deep: 0.12, sd: 74, a: 0.85 },
    ];
    const step = dark ? 0.26 : 1.1;
    const fog = field(w, h, 240, (u, v, out) => {
      const y = v * 2.17, q = f2(u * 1.1 + 3, y * 1.4, 501, 3), k = f2(u * 0.9 + 0.9 * q, y * 1.7 + 0.7 * q, 503, 3);
      let t = (dark ? 0.36 : 0) + swing * 0.2 * k + (dark ? 0.4 : 0.2) * sstep(0.55, 1, v);
      for (const c of crests) {
        const e = v - c.y(u) - 0.006 * f1(u * 3.2 + c.sd, c.sd, 3), on = c.a * sstep(c.from, c.from + 0.34, u) * sstep(c.to, c.to - 0.34, u);
        // mist gathers above the crest, the slope darkens at once below it and fades into the next layer
        if (dark) t += step * on * (e < 0 ? -0.3 * Math.exp(e / 0.05) : 0) + step * on * sstep(-0.003, 0.006, e) * (0.7 * Math.exp(-Math.max(0, e) / c.deep));
        // By day the crests are deeper, so rim and shade blend across the crest: a switch at the crest would show the field's coarse cells as steps.
        else { const s = sstep(-0.012, 0.012, e); t += step * on * ((1 - s) * -0.3 * Math.exp(Math.min(0, e) / 0.05) + s * 0.7 * Math.exp(-Math.max(0, e) / c.deep)); }
      }
      t = clamp(t, 0, 1);
      for (let i = 0; i < 3; i++) out[i] = lerp(m0[i], m1[i], t);
      out[3] = 255 * sstep(0.47, 0.6, v + 0.04 * k);
    });
    blit(ctx, fog, 0, 0, w, h);
    eglow(ctx, sunX, 0.5 * h, 0.75 * w, 0.1 * h, P.warm, dark ? 0.12 : 0.3);
  }

  (window.GUA_ART = window.GUA_ART || []).push({ id: 'highland-mist', render });
})();
