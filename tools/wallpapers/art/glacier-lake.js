/* Copyright 2026 Gua

SPDX-License-Identifier: AGPL-3.0-only
Please see LICENSE files in the repository root for full details. */
(function () {
  const { rng, h2, n1, f1, f2, mix, css, sstep, lerp, clamp, vlin, lin, glow, stars, mk, hx } = window.NAT;

  // The scene is laid out in widths: u runs 0..1 across the frame, v downwards in the same unit.
  const ASP = 2796 / 1290;
  const FAR = 0.497;
  // The rock geometry below is taller than the real peaks, which are about as wide as they are high. Drawing scales
  // it towards the waterline by this factor.
  const RELIEF = 0.75;
  // Waterline as a fraction of the height. The shader repeats this function, keep both in step.
  const shore = (u) => FAR + 0.036 * Math.pow(sstep(0.5, 1.12, u), 1.3) + 0.02 * Math.pow(sstep(0.4, -0.12, u), 1.2);

  const PAL = {
    light: {
      sky: [[0, '#6FADDC'], [0.2, '#93C3E5'], [0.42, '#BEDBEC'], [0.7, '#DFECF0'], [1, '#F1F0EA']],
      rock: ['#6A80A1', '#8798B2', '#AFAEB5', '#D4C6BA', '#E9D9C8'],
      snow: ['#A9C1DD', '#C6D7E8', '#E6EEF4', '#FAFBFA', '#FFFFFF'],
      haze: '#D9E7EE',
      flank: ['#506783', '#5C728C', '#6C8097', '#8593A4', '#A5ABB0'],
      scree: ['#A8B0B6', '#C4C5C1', '#DBD5C9', '#EAE3D5', '#F4EEE1'],
      shadeScree: ['#8194A7', '#93A3B1', '#A4AFB8', '#B4B9BC', '#C3C2BF'],
      green: '#8FA583',
      tree: ['#7F9E98', '#4D7A6C', '#2F5F54', '#234F49'],
      treeLit: ['#9DB5A6', '#77A083', '#5C8E70', '#4F8168'],
      bank: '#CFC9B4',
      water: [[0, '#2BACB7'], [0.18, '#36B6BE'], [0.45, '#48BFC4'], [0.75, '#41B4BD'], [1, '#33A1AF']],
    },
    dark: {
      sky: [[0, '#070F22'], [0.18, '#0B1A33'], [0.4, '#132D4A'], [0.6, '#1E4460'], [1, '#33617A']],
      rock: ['#13233A', '#1A2E47', '#283F5A', '#3E5873', '#537089'],
      snow: ['#3B5473', '#4C6887', '#7089A6', '#9DB3C9', '#B9CBDB'],
      haze: '#24435A',
      flank: ['#0E1A2A', '#122133', '#1A2C3F', '#293D50', '#384D5F'],
      scree: ['#1B3145', '#233B50', '#2E485D', '#3B566B', '#4A667A'],
      shadeScree: ['#142639', '#192E42', '#20374B', '#284155', '#314C60'],
      green: '#1C3A3C',
      tree: ['#1A3440', '#10262F', '#0A1C24', '#07151C'],
      treeLit: ['#26444E', '#1B3942', '#163139', '#122A32'],
      bank: '#2E4454',
      water: [[0, '#14505C'], [0.18, '#124A57'], [0.45, '#0F414F'], [0.75, '#0B3342'], [1, '#082633']],
    },
  };

  const ramp = (cols) => {
    const c = cols.map(hx), n = c.length - 1;
    return (t, o) => {
      const f = clamp(t, 0, 1) * n, i = Math.min(n - 1, Math.floor(f));
      // ease inside each step so the tones read as flat planes with soft joins
      const k = sstep(0.2, 0.8, f - i), a = c[i], b = c[i + 1];
      o[0] = a[0] + (b[0] - a[0]) * k; o[1] = a[1] + (b[1] - a[1]) * k; o[2] = a[2] + (b[2] - a[2]) * k;
    };
  };
  const poly = (pts, x) => {
    if (x <= pts[0][0]) return pts[0][1];
    for (let i = 1; i < pts.length; i++) if (x <= pts[i][0]) return lerp(pts[i - 1][1], pts[i][1], (x - pts[i - 1][0]) / (pts[i][0] - pts[i - 1][0]));
    return pts[pts.length - 1][1];
  };

  // Sedimentary beds: a lookup from height to bed number and position inside the bed.
  function beds(seed, v0, v1, lo, hi) {
    const r = rng(seed), b = [v0];
    while (b[b.length - 1] < v1) b.push(b[b.length - 1] + lerp(lo, hi, Math.pow(r(), 1.5)));
    const info = b.map(() => ({ tone: r() * 2 - 1, ledge: Math.pow(r(), 1.3) }));
    const N = 4096, idx = new Int16Array(N), pos = new Float32Array(N);
    for (let k = 0, i = 0; k < N; k++) {
      const v = v0 + (v1 - v0) * k / (N - 1);
      while (i < b.length - 2 && v >= b[i + 1]) i++;
      idx[k] = i; pos[k] = (v - b[i]) / (b[i + 1] - b[i]);
    }
    return { b, info, idx, pos, at: (v) => clamp(Math.round((v - v0) / (v1 - v0) * (N - 1)), 0, N - 1) };
  }

  // One rock wall. lines alternate buttress crests ('a') and gullies ('g') from left to right; the face between two
  // neighbours is a plane turned to one side, so every buttress gets a sunlit and a shaded half.
  function wall(cols, P, S) {
    const v0 = S.top, v1 = S.bottom, cw = cols, ch = Math.round((v1 - v0) * cols), px = 1 / cols;
    const c = mk(cw, ch), g = c.getContext('2d'), id = g.createImageData(cw, ch), D = id.data;
    const bed = beds(S.seed, v0 - 0.12, v1 + 0.12, S.bed[0], S.bed[1]);
    const fine = beds(S.seed + 7, v0 - 0.12, v1 + 0.12, 0.0035, 0.010);
    const strat = (u, v, rise) => v - S.tilt * (u - 0.5) + S.bulge * rise + 0.0035 * f2(u * 7, v * 5, S.seed + 3, 2);
    const sky = new Float32Array(cw);
    for (let x = 0; x < cw; x++) {
      const u = x / cw;
      let y = poly(S.sky, u + 0.004 * f1(u * 60, S.seed + 11, 2)) + S.rough * (0.011 * f1(u * 26, S.seed + 12, 3) + 0.004 * f1(u * 120, S.seed + 13, 2));
      const k = bed.at(y - S.tilt * (u - 0.5)), i = bed.idx[k], t = bed.pos[k], th = bed.b[i + 1] - bed.b[i];
      y += th * (lerp(t, sstep(0.25, 0.75, t), S.step) - t);
      sky[x] = y;
    }
    const L = S.lines, n = L.length, E = new Float32Array(cw * ch), SD = new Float32Array(cw * ch), NR = new Float32Array(cw * ch), GD = new Float32Array(cw * ch), FT = new Float32Array(cw * ch), FK = new Uint8Array(cw * ch);
    const X = new Float32Array(n), GW = new Float32Array(n);
    for (let y = 0; y < ch; y++) {
      const v = v0 + y / cols;
      for (let k = 0; k < n; k++) { X[k] = poly(L[k].p, v); GW[k] = L[k].t === 'g' ? poly(L[k].w, v) : 0; }
      for (let x = 0; x < cw; x++) {
        if (v < sky[x] - 0.02) continue;
        const u = x / cols, q = y * cw + x;
        const wu = u + 0.016 * f2(u * 8, v * 6, S.seed + 21, 3) + 0.003 * f2(u * 45, v * 30, S.seed + 22, 2);
        let k = 0;
        while (k < n - 2 && wu >= X[k + 1]) k++;
        const wd = Math.max(0.004, X[k + 1] - X[k]), t = clamp((wu - X[k]) / wd, 0, 1), crest = L[k].t === 'a';
        const near = crest ? 1 - t : t;
        SD[q] = (crest ? 1 : -1) * L[k].f * sstep(0, 0.35, 1.02 - Math.abs(t - 0.5) * 2 * 0.6);
        NR[q] = near; FT[q] = t; FK[q] = k;
        const gi = crest ? k + 1 : k;
        GD[q] = (crest ? 1 - t : t) * wd - GW[gi];
        const ux = (wu - X[k]) + k * 1.37, vw = v + 0.02 * f2(u * 14, v * 14, S.seed + 43, 2);
        // ribs fan out with the face they belong to
        const r = t * L[k].r + 0.95 * f2(t * 2.2 + k * 7.7, v * 9, S.seed + 31, 3), fr = r - Math.floor(r);
        const tri = fr < 0.6 ? fr / 0.6 : (1 - fr) / 0.4;
        E[q] = 0.30 * (wd / L[k].r) * tri * sstep(-0.35, 0.35, f2(u * 9, v * 9, S.seed + 33, 2)) + 0.0080 * f2(ux * 30 + vw * 9, vw * 13, S.seed + 41, 4, 0.55) + 0.0016 * f2(ux * 110, v * 60, S.seed + 42, 2);
      }
    }
    const rise = L.map((_, k) => 0.25 + 1.1 * h2(k, 3, S.seed + 91));
    // Each face holds its own share of the ledges, so no band of snow runs across the whole wall.
    const held = L.map((l, k) => bed.b.map((_, b) => {
      const q = rng(S.seed + 92 + k * 1013 + b * 7919), lit = l.t === 'g', keep = q() > (lit ? S.bareLit : S.bareShade), fat = Math.pow(q(), 1.7);
      return { keep: keep ? (lit ? lerp(0.3, 1.2, fat) : lerp(0.3, 1.9, fat)) : 0, c: q(), r: lit ? lerp(0.25, 0.7, q()) : lerp(0.45, 1.8, q()), skew: lerp(-0.7, 0.7, q()) };
    }));
    const rock = ramp(P[S.pal]), snow = ramp(P.snow), haze = hx(P.haze), o = [0, 0, 0], s = [0, 0, 0];
    for (let y = 0; y < ch; y++) {
      const v = v0 + y / cols;
      for (let x = 0; x < cw; x++) {
        const cover = clamp((v - sky[x]) / px + 0.5, 0, 1);
        if (!cover) continue;
        const q = y * cw + x, u = x / cols, xa = Math.max(0, x - 1), xb = Math.min(cw - 1, x + 1), ya = Math.max(0, y - 1), yb = Math.min(ch - 1, y + 1);
        const gx = (E[y * cw + xb] - E[y * cw + xa]) / ((xb - xa) * px), gy = (E[yb * cw + x] - E[ya * cw + x]) / ((yb - ya) * px);
        const near = NR[q], fk = FK[q], sv = strat(u, v, near * rise[L[fk].t === 'a' ? fk : fk + 1]), bi = bed.at(sv), b = bed.idx[bi], bt = bed.pos[bi], inf = bed.info[b], th = bed.b[b + 1] - bed.b[b];
        const ledgeW = 0.1 + 0.22 * inf.ledge, led = sstep(1 - ledgeW - 0.06, 1 - ledgeW, bt);
        const nx = SD[q] * 0.95 - 0.95 * clamp(gx, -1.6, 1.6), up = 0.35 + 0.7 * led + 0.5 * clamp(gy, -1, 1);
        const lam = (-0.74 * nx + 0.46 * up + 0.42) / Math.sqrt(nx * nx + up * up + 1);
        const fb = fine.at(sv), ft = fine.info[fine.idx[fb]].tone * (0.4 + 0.6 * sstep(-0.3, 0.4, f2(u * 10, v * 14, S.seed + 81, 2)));
        const under = sstep(0.16, 0.0, bt) * (0.4 + 0.6 * bed.info[Math.max(0, b - 1)].ledge);
        const tone = clamp(0.1 + 0.82 * lam + 0.08 * inf.tone + 0.04 * ft - 0.1 * under, 0, 1);
        rock(tone, o);
        const high = sstep(S.snowLow, S.snowHigh, v);
        const n = f2(u * 13 + b * 3.7, b * 5.3 + v * 9, S.seed + 51, 3);
        const hold = held[fk][b], along = clamp((FT[q] - hold.c + 0.10 * n) / hold.r, -1, 1), deep = hold.keep * (1 - along * along) * (1 + hold.skew * along) * (0.05 + 0.62 * inf.ledge * inf.ledge) * high * (0.6 + 1.7 * n + 0.9 * f2(u * 5 + b * 1.9, b * 2.3, S.seed + 52, 2) + 0.45 * (1 - near));
        // saturate, or a wide ledge swells into a dome
        const lw = 0.5 * (1 - Math.exp(-Math.max(0, deep) / 0.5));
        const aa = Math.max(0.03, 1.3 * px / th);
        let sn = lw > 0 ? sstep(1 - lw - aa, 1 - lw + aa * 0.3, bt) * sstep(0.3, 1.6, lw * th / px) : 0;
        const ge = GD[q] + 0.006 * f2(u * 34, v * 22, S.seed + 61, 3);
        sn = Math.max(sn, sstep(px * 1.2, -px * 1.2, ge));
        const cap = v - sky[x] - S.cap * (0.25 + 1.2 * f1(u * 17, S.seed + 71, 3));
        if (S.cap) sn = Math.max(sn, sstep(px * 1.2, -px * 1.2, cap));
        if (sn > 0) { snow(clamp(0.3 + 0.72 * lam + 0.1 * n, 0, 1), s); for (let i = 0; i < 3; i++) o[i] += (s[i] - o[i]) * sn; }
        const hz = S.haze + S.foot * sstep(v1 - 0.34, v1, v);
        for (let i = 0; i < 3; i++) D[q * 4 + i] = o[i] + (haze[i] - o[i]) * hz;
        D[q * 4 + 3] = 255 * cover;
      }
    }
    g.putImageData(id, 0, 0);
    return c;
  }

  // Lines that share a start point split a face part way down, which gives the triangular flatirons between gullies.
  const G = (w, ...p) => ({ t: 'g', f: 1, r: 2, p, w }), A = (f, r, ...p) => ({ t: 'a', f, r, p });
  const DRY = [[0, -0.02], [2, -0.02]];
  const FARWALL = {
    seed: 4103, pal: 'rock', top: 0.43, bottom: 1.0, bed: [0.009, 0.036], tilt: 0.06, bulge: 0.024, rough: 1, step: 0.75, cap: 0.008,
    snowLow: 0.98, snowHigh: 0.60, bareLit: 0.35, bareShade: 0.33, haze: 0.24, foot: 0.3,
    sky: [[0.40, 0.68], [0.475, 0.680], [0.504, 0.640], [0.524, 0.622], [0.535, 0.594], [0.5405, 0.583], [0.5465, 0.570], [0.5525, 0.570], [0.5575, 0.588], [0.570, 0.620], [0.586, 0.640], [0.600, 0.614], [0.608, 0.597], [0.616, 0.595], [0.624, 0.606], [0.634, 0.634], [0.648, 0.648],
      [0.658, 0.632], [0.676, 0.580], [0.700, 0.562], [0.712, 0.516], [0.738, 0.500], [0.750, 0.474], [0.772, 0.470], [0.790, 0.496], [0.806, 0.504], [0.822, 0.556], [0.842, 0.572], [0.856, 0.606], [0.872, 0.600],
      [0.890, 0.556], [0.908, 0.546], [0.922, 0.520], [0.946, 0.516], [0.962, 0.540], [0.985, 0.548], [1.0, 0.575]],
    lines: [
      G([[0.6, 0.004], [1, 0.01]], [0.6, 0.44], [1, 0.42]),
      A(1, 2, [0.575, 0.547], [0.8, 0.540], [1, 0.53]),
      G([[0.62, 0.001], [0.72, 0.004], [0.86, 0.012]], [0.63, 0.587], [0.78, 0.594], [1, 0.60]),
      A(1, 2, [0.6, 0.613], [0.74, 0.618], [1, 0.61]),
      G([[0.64, 0.002], [0.74, 0.006], [0.80, 0.018], [0.9, 0.05]], [0.64, 0.649], [0.76, 0.646], [1, 0.63]),
      A(0.8, 2, [0.56, 0.692], [0.70, 0.678], [0.86, 0.656], [1, 0.645]),
      G(DRY, [0.56, 0.708], [0.66, 0.704], [0.86, 0.686], [1, 0.68]),
      A(1, 3, [0.47, 0.762], [0.58, 0.764], [0.74, 0.776], [0.86, 0.782], [1, 0.79]),
      G(DRY, [0.60, 0.784], [0.74, 0.816], [1, 0.85]),
      A(0.8, 2, [0.60, 0.784], [0.74, 0.842], [1, 0.89]),
      G([[0.58, 0.002], [0.68, 0.006], [0.76, 0.012], [0.82, 0.03], [0.9, 0.05]], [0.6, 0.858], [0.72, 0.884], [1, 0.92]),
      A(0.8, 2, [0.62, 0.880], [0.74, 0.906], [1, 0.94]),
      G(DRY, [0.62, 0.880], [0.74, 0.922], [1, 0.95]),
      A(1, 3, [0.51, 0.936], [0.66, 0.944], [1, 0.97]),
      G([[0.6, 0.004], [0.8, 0.02], [1, 0.03]], [0.6, 1.03], [0.8, 1.02], [1, 1.02]),
      A(1, 2, [0.6, 1.1], [1, 1.1]),
    ],
  };
  const NEARWALL = {
    seed: 4211, pal: 'rock', top: 0.40, bottom: 1.06, bed: [0.010, 0.036], tilt: -0.08, bulge: 0.034, rough: 1.1, step: 0.8, cap: 0.009,
    snowLow: 0.95, snowHigh: 0.55, bareLit: 0.35, bareShade: 0.3, haze: 0.05, foot: 0.22,
    sky: [[0, 0.565], [0.03, 0.552], [0.045, 0.524], [0.085, 0.512], [0.10, 0.488], [0.142, 0.478], [0.158, 0.440], [0.182, 0.428], [0.206, 0.430], [0.222, 0.456], [0.248, 0.466], [0.262, 0.506], [0.288, 0.522], [0.302, 0.566], [0.326, 0.584],
      [0.342, 0.566], [0.356, 0.524], [0.378, 0.516], [0.390, 0.476], [0.412, 0.464], [0.436, 0.470], [0.448, 0.500], [0.466, 0.510], [0.477, 0.566], [0.495, 0.588], [0.504, 0.650], [0.522, 0.678], [0.534, 0.752], [0.554, 0.790], [0.568, 0.862], [0.592, 0.94], [0.63, 1.06], [1, 1.2]],
    lines: [
      G([[0.5, 0.004], [1, 0.01]], [0.5, -0.02], [1, -0.2]),
      A(1, 3, [0.5, 0.060], [0.66, 0.020], [1, -0.10]),
      G([[0.50, 0.001], [0.60, 0.004], [0.72, 0.008], [1, 0.02]], [0.50, 0.102], [0.66, 0.088], [0.84, 0.05], [1, 0.02]),
      A(0.9, 2, [0.58, 0.128], [0.72, 0.114], [0.90, 0.09]),
      G(DRY, [0.58, 0.128], [0.72, 0.140], [0.90, 0.146]),
      A(1, 3, [0.43, 0.192], [0.56, 0.186], [0.70, 0.190], [0.86, 0.186], [1, 0.18]),
      G(DRY, [0.55, 0.222], [0.70, 0.232], [0.86, 0.242], [1, 0.25]),
      A(0.75, 2, [0.55, 0.222], [0.70, 0.254], [0.86, 0.272], [1, 0.28]),
      G([[0.57, 0.004], [0.62, 0.0075], [0.72, 0.009], [0.79, 0.013], [0.85, 0.024], [0.92, 0.04]], [0.57, 0.326], [0.66, 0.324], [0.78, 0.310], [0.86, 0.300], [1, 0.29]),
      A(0.7, 2, [0.57, 0.372], [0.72, 0.350], [0.86, 0.336], [1, 0.33]),
      G(DRY, [0.57, 0.372], [0.72, 0.368], [0.86, 0.372], [1, 0.37]),
      A(1, 3, [0.46, 0.424], [0.58, 0.426], [0.72, 0.434], [0.86, 0.436], [1, 0.44]),
      G(DRY, [0.62, 0.462], [0.74, 0.474], [0.88, 0.486], [1, 0.49]),
      A(0.8, 2, [0.62, 0.462], [0.74, 0.500], [0.88, 0.522], [1, 0.53]),
      G([[0.7, 0.001], [0.8, 0.006], [0.88, 0.012]], [0.7, 0.540], [0.84, 0.562], [1, 0.60]),
      A(1, 2, [0.6, 0.8], [1, 0.9]),
    ],
  };
  const FLANK = {
    seed: 4307, pal: 'flank', top: 0.5, bottom: 1.14, bed: [0.014, 0.05], tilt: -0.22, bulge: 0.04, rough: 1.2, step: 0.7, cap: 0,
    snowLow: 0.80, snowHigh: 0.5, bareLit: 0.2, bareShade: 0.2, haze: 0.03, foot: 0.14,
    sky: [[0, 0.632], [0.022, 0.646], [0.04, 0.692], [0.068, 0.712], [0.092, 0.770], [0.124, 0.800], [0.146, 0.856], [0.182, 0.890], [0.206, 0.944], [0.244, 0.980], [0.282, 1.032], [0.33, 1.07], [0.36, 1.12], [1, 2]],
    lines: [
      G(DRY, [0.5, -0.20], [1.1, -0.10]),
      A(0.7, 2, [0.5, -0.03], [0.8, 0.020], [1.1, 0.06]),
      G(DRY, [0.76, 0.040], [0.86, 0.076], [1.1, 0.14]),
      A(0.35, 2, [0.76, 0.040], [0.86, 0.112], [1.1, 0.20]),
      G(DRY, [0.6, 0.5], [1.1, 0.6]),
      A(1, 2, [0.6, 1.1], [1.1, 1.1]),
    ],
  };

  // Talus: cones that steepen towards an apex under a couloir and run together at the foot.
  function talus(cols, P, S) {
    const ch = Math.round((S.bottom - S.top) * cols), px = 1 / cols, c = mk(cols, ch), g = c.getContext('2d'), id = g.createImageData(cols, ch), D = id.data;
    const rock = ramp(P[S.pal]), snow = ramp(P.snow), green = hx(P.green), haze = hx(P.haze), o = [0, 0, 0], s = [0, 0, 0], K = S.cones, W = new Float32Array(K.length);
    // The wall ends in short buttresses of uneven length, with scree running up between them.
    const foot = new Float32Array(cols);
    for (let x = 0; x < cols; x++) {
      const u = x / cols, j = u + 0.004 * f1(u * 55, S.seed + 9, 2);
      let y = 0.008;
      for (const [c, hw, d] of S.toes) { const t = Math.abs(j - c) / hw; if (t < 1) y = Math.min(y, 0.008 - d * (1 - Math.pow(t, 2.2))); }
      foot[x] = (y + 0.011 * f1(u * 110, S.seed + 8, 3)) * sstep(S.toeEnd, S.toeEnd - 0.06, u);
    }
    for (let y = 0; y < ch; y++) for (let x = 0; x < S.right * cols; x++) {
      const u = x / cols, v = S.top + y / cols, wob = 0.010 * f2(u * 11, v * 8, S.seed + 5, 2) + 0.004 * f2(u * 42, v * 34, S.seed + 6, 2);
      let best = -9, at = 1, sum = 0, ang = 0, sn = 0, gr = 0, st = 0;
      for (let k = 0; k < K.length; k++) {
        const C = K[k], du = u - C.x - C.lean * (v - C.y), e = v - C.y - C.h * ((1 - C.tip) * (1 - Math.exp(-Math.abs(du) / C.w)) + C.tip * (1 - Math.exp(-Math.abs(du) / 0.03))) + wob;
        if (e > best) { best = e; at = C.tip > 0.05 ? Math.abs(du) : 1; }
        W[k] = Math.exp(clamp(e * 70, -40, 40)); sum += W[k];
      }
      const cover = clamp((best + foot[x] * sstep(0.006, 0.05, at)) / px + 0.5, 0, 1);
      if (!cover) continue;
      for (let k = 0; k < K.length; k++) {
        const C = K[k], m = W[k] / sum;
        if (m < 0.01) continue;
        const dy = Math.max(0.01, v - C.y + 0.03), a = (u - C.x - C.lean * (v - C.y)) / dy;
        const str = f2(a * 9 + k * 9, dy * 2.4, S.seed + 21, 3);
        ang += m * clamp(a * 0.8, -1, 1); st += m * (str * (0.5 + 0.5 * f2(u * 9, v * 14, S.seed + 23, 2)) + 0.3 * f2(a * 26 + k * 5, dy * 6, S.seed + 22, 2));
        gr += m * C.g * sstep(0.0, 0.5, f2(a * 3.4 + k * 3, dy * 5, S.seed + 31, 3) + 2.2 * (dy - 0.13));
        sn += m * sstep(0.0, 0.06, f2(a * C.f + k * 4, dy * 6, S.seed + 41, 3) + 0.45 * f2(a * 34, dy * 5, S.seed + 44, 2) * sstep(0.03, 0.12, dy) + 0.5 * f2(a * 16, dy * 30, S.seed + 43, 3) + C.s + 3 * Math.max(0, C.s) * Math.exp(-dy / 0.035) - dy * 3.8 - Math.abs(a - C.sa) * 0.5);
      }
      sn *= 1 - sstep(0.06, 0.09, at) * sstep(0.035, 0.015, best);
      const lam = 0.60 - 0.42 * ang + 0.22 * st;
      rock(lam, o); snow(lam + 0.2, s);
      const hz = S.haze + 0.22 * sstep(S.bottom - 0.12, S.bottom, v), q = (y * cols + x) * 4;
      for (let i = 0; i < 3; i++) { o[i] += (green[i] - o[i]) * gr * 0.5; o[i] += (s[i] - o[i]) * clamp(sn, 0, 1); D[q + i] = o[i] + (haze[i] - o[i]) * hz; }
      D[q + 3] = 255 * cover;
    }
    g.putImageData(id, 0, 0);
    return c;
  }
  const FANS = {
    seed: 4401, right: 1, toeEnd: 1.2, pal: 'scree', top: 0.72, bottom: 1.085, haze: 0.02,
    cones: [
      { x: 0.302, y: 0.822, h: 0.28, w: 0.23, lean: 0.12, g: 0.2, s: 0.46, sa: 0.12, f: 6, tip: 0.12 },
      { x: 0.585, y: 0.862, h: 0.21, w: 0.17, lean: 0.12, g: 1, s: 0.10, sa: 0.45, f: 6, tip: 0.18 },
      { x: 0.668, y: 0.885, h: 0.15, w: 0.20, lean: 0.4, g: 0.3, s: 0.42, sa: 0.1, f: 2.5, tip: 0.18 },
      { x: 0.235, y: 0.945, h: 0.14, w: 0.150, lean: 0, g: 0.6, s: -0.2, sa: 0.0, f: 6, tip: 0.10 },
      { x: 0.478, y: 0.950, h: 0.15, w: 0.20, lean: 0.04, g: 0.5, s: -0.1, sa: 0.1, f: 5, tip: 0.02 },
    ],
    // [centre, half width, depth]
    toes: [[0.216, 0.013, 0.014], [0.258, 0.014, 0.018], [0.281, 0.008, 0.008], [0.352, 0.015, 0.014], [0.383, 0.013, 0.024], [0.404, 0.009, 0.010], [0.428, 0.018, 0.018], [0.456, 0.013, 0.015], [0.504, 0.018, 0.020], [0.533, 0.011, 0.010],
      [0.628, 0.012, 0.016], [0.712, 0.016, 0.030], [0.742, 0.020, 0.018], [0.786, 0.026, 0.036]],
  };
  const LEFTFAN = {
    seed: 4457, right: 0.46, toeEnd: 0.24, pal: 'shadeScree', top: 0.78, bottom: 1.14, haze: 0.0,
    cones: [
      { x: -0.02, y: 0.875, h: 0.21, w: 0.13, lean: 0, g: 0.5, s: -0.4, sa: 0, f: 6, tip: 0.18 },
      { x: 0.105, y: 0.900, h: 0.25, w: 0.20, lean: 0.35, g: 0.35, s: -0.4, sa: 0, f: 6, tip: 0.18 },
      { x: 0.072, y: 0.932, h: 0.34, w: 0.45, lean: 0, g: 0.3, s: -0.4, sa: 0, f: 6, tip: 0.04 },
    ],
    toes: [[0.012, 0.014, 0.010], [0.038, 0.016, 0.020], [0.061, 0.008, 0.008], [0.083, 0.013, 0.016], [0.140, 0.013, 0.016], [0.166, 0.018, 0.026]],
  };

  // A subalpine spire: short drooping branches, uneven on both sides, never mirrored.
  function spruce(ctx, x, yb, H, W, r, dark, lit, litA) {
    const n = 7 + Math.floor(r() * 6), lean = (r() - 0.5) * 0.05 * H, bare = 0.03 + 0.07 * r(), L = [], R = [], full = 0.7 + 0.5 * r();
    for (let i = 0; i <= n; i++) {
      const t = i / n, yy = yb - H * (1 - bare) * (1 - t) * 0.94 - H * bare, xx = x + lean * (1 - t), e = W * (0.05 + 0.95 * Math.pow(t, full)) * (i === n ? 0.75 : 1);
      const a = e * (0.62 + 0.55 * r()), b = e * (0.62 + 0.55 * r()), d = H / n * (0.25 + 0.3 * r()) * (i === n ? 0.2 : 1);
      L.push([xx - a * 0.32, yy - d * 0.35], [xx - a, yy + d]);
      R.push([xx + b * 0.32, yy - d * 0.35], [xx + b, yy + d * (0.7 + 0.6 * r())]);
    }
    ctx.fillStyle = dark;
    ctx.beginPath(); ctx.moveTo(x + lean, yb - H);
    for (const p of L) ctx.lineTo(p[0], p[1]);
    ctx.lineTo(x - W * 0.07, yb - H * bare * 0.8); ctx.lineTo(x - W * 0.07, yb); ctx.lineTo(x + W * 0.07, yb); ctx.lineTo(x + W * 0.07, yb - H * bare * 0.8);
    for (let i = R.length - 1; i >= 0; i--) ctx.lineTo(R[i][0], R[i][1]);
    ctx.closePath(); ctx.fill();
    if (!lit) return;
    ctx.fillStyle = lit; ctx.globalAlpha = litA;
    ctx.beginPath();
    for (let i = 1; i < L.length; i += 2) {
      const p = L[i], q = L[i - 1];
      ctx.moveTo(q[0] + W * 0.12, q[1]); ctx.lineTo(p[0], p[1]); ctx.lineTo(p[0] + (x - p[0]) * 0.75, p[1] - H / n * 0.12); ctx.closePath();
    }
    ctx.fill(); ctx.globalAlpha = 1;
  }

  const floorLine = (u) => FAR * ASP - 0.030 * sstep(0.27, 0.40, u) * (1 + 0.5 * n1(u * 11, 4503));
  const slope = (u) => 1.064 - 0.268 * Math.pow(sstep(0.50, 1.22, u), 0.9) + 0.011 * f1(u * 7, 4501, 3);
  const underwood = (u) => 0.0075 * sstep(0.325, 0.40, u) * (0.75 + 0.6 * f1(u * 70, 4602, 2)) + 0.0005;
  function forest(ctx, w, P) {
    const r = rng(4511), T = P.tree.map(hx), TL = P.treeLit.map(hx), rows = 17, U0 = 0.5;
    const size = (u) => lerp(0.020, 0.060, Math.pow(sstep(0.48, 1.12, u), 0.9));
    ctx.beginPath();
    for (let i = 0; i <= 90; i++) { const u = lerp(U0 - 0.045, 1.02, i / 90); ctx.lineTo(u * w, lerp(shore(u) * ASP - 0.002, slope(u) + size(u) * (0.46 + 0.14 * n1(u * 60, 4531)), sstep(U0 - 0.045, U0 + 0.05, u)) * w); }
    for (let i = 90; i >= 0; i--) { const u = lerp(U0 - 0.045, 1.02, i / 90); ctx.lineTo(u * w, (shore(u) * ASP - 0.002) * w); }
    ctx.closePath(); ctx.fillStyle = lin(ctx, 0.86 * w, 0.93 * w, 0.95 * w, 1.13 * w, [[0, mix(T[0], T[1], 0.65)], [0.4, mix(T[1], T[2], 0.4)], [1, T[2]]]); ctx.fill();
    // the forest thins out into the valley woods, and one dark foot runs on under both
    const e = rng(4517), base = mix(T[1], T[2], 0.45), hem = (k, stops) => {
      ctx.beginPath();
      for (let i = 0; i <= 120; i++) { const u = lerp(0.43, 0.74, i / 120); ctx.lineTo(u * w, (shore(u) * ASP - k * underwood(u)) * w); }
      for (let i = 120; i >= 0; i--) { const u = lerp(0.43, 0.74, i / 120); ctx.lineTo(u * w, (shore(u) * ASP + 0.002) * w); }
      ctx.closePath(); ctx.fillStyle = lin(ctx, 0.43 * w, 0, 0.74 * w, 0, stops.map(([t, a]) => [t, base, a])); ctx.fill();
    };
    hem(1, [[0, 0], [0.12, 1], [0.5, 1], [1, 0]]);
    for (let i = 0; i < 44; i++) {
      const u = U0 + 0.014 - 0.065 * Math.pow(e(), 1.4), f = i / 43, H = size(u) * lerp(0.55, 1.2, e()), yb = lerp(slope(u) + 0.008, shore(u) * ASP - 0.002, f), ti = clamp(0.2 + 1.0 * f + 0.4 * (e() - 0.5), 0, 1.9), k = Math.floor(ti);
      spruce(ctx, u * w, yb * w, H * w, H * w * lerp(0.14, 0.22, e()), e, css(mix(T[k], T[k + 1], ti - k)), css(mix(TL[k], TL[k + 1], ti - k)), 0.5);
    }
    for (let j = 0; j < rows; j++) {
      const f = j / (rows - 1);
      let u = U0 + r() * 0.02;
      while (u < 1.03) {
        const z = size(u) * lerp(0.82, 1.15, f), H = z * lerp(0.55, 1.3, Math.pow(r(), 1.3));
        const top = slope(u) + z * 0.62, bot = shore(u) * ASP - 0.003, yb = lerp(top, bot, Math.pow(f, 0.9)) + r() * z * 0.25 * (1 - f);
        const sun = f2(u * 7, yb * 16, 4521, 2), ti = clamp(0.35 + 1.5 * f + (r() - 0.5) * 0.5 - 0.6 * sun - 0.6 * (1 - sstep(0.5, 0.72, u)), 0, 2.4), k = Math.floor(ti);
        if (yb > top - z) spruce(ctx, u * w, yb * w, H * w, H * w * lerp(0.13, 0.21, r()), r, css(mix(T[k], T[k + 1], ti - k)), css(mix(TL[k], TL[k + 1], ti - k)), clamp(0.5 + 0.5 * sun - 0.2 * f, 0.1, 0.75));
        u += z * lerp(0.14, 0.42, Math.pow(r(), 1.6)) * (j < 3 ? 0.55 : 1) + (r() < 0.04 ? z * 0.6 : 0);
      }
    }
    hem(0.45, [[0, 0], [0.18, 1], [0.45, 1], [0.9, 0]]);
  }
  // Low woods on the valley floor between the talus and the far shore.
  function woods(ctx, w, P) {
    const r = rng(4601), T = P.tree.map(hx), TL = P.treeLit.map(hx);
    ctx.beginPath();
    for (let i = 0; i <= 120; i++) { const u = lerp(0.325, 0.68, i / 120); ctx.lineTo(u * w, (FAR * ASP - underwood(u)) * w); }
    ctx.lineTo(0.68 * w, (FAR * ASP + 0.002) * w); ctx.lineTo(0.325 * w, (FAR * ASP + 0.002) * w);
    ctx.closePath(); ctx.fillStyle = css(mix(T[1], T[2], 0.45)); ctx.fill();
    for (let j = 0; j < 4; j++) {
      const f = j / 3;
      let u = lerp(0.30, 0.335, f) + 0.02 * r();
      while (u < 0.66) {
        const edge = sstep(0.29, 0.42, u), H = lerp(0.010, 0.024, edge) * lerp(0.6, 1.25, r()), yb = lerp(floorLine(u) + 0.004, FAR * ASP - 0.001, f), ti = clamp(0.3 + 0.9 * f + 0.4 * (r() - 0.5), 0, 1.9), k = Math.floor(ti);
        if (H > 0.006 && (r() < 0.35 + edge)) spruce(ctx, u * w, yb * w, H * w, H * w * lerp(0.16, 0.24, r()), r, css(mix(T[k], T[k + 1], ti - k)), css(mix(TL[k], TL[k + 1], ti - k)), 0.5);
        u += lerp(0.003, 0.009, r()) + (1 - edge) * 0.012 * r();
      }
    }
  }
  // Loose groups of trees on the lower scree: [centre, spread, count, height, distance above the water].
  function strays(ctx, w, P, groups) {
    const r = rng(4611), all = [];
    for (const [c, sp, n, H, up] of groups) for (let i = 0; i < n; i++) {
      const g = r() + r() - 1;
      all.push([c + g * sp, up * 2 * Math.pow(r(), 1.4), H * (1 - 0.45 * Math.abs(g)) * lerp(0.45, 1.1, r())]);
    }
    all.sort((a, b) => b[1] - a[1]);
    for (const [u, up, H] of all) spruce(ctx, u * w, (shore(u) * ASP - 0.004 - up) * w, H * w, H * w * lerp(0.14, 0.22, r()), r, css(mix(P.tree[1], P.tree[2], 0.3 + 0.7 * r())), css(P.treeLit[1]), 0.35);
  }
  function bank(ctx, w, P, u0, u1, seed, a) {
    ctx.beginPath();
    const N = 200, taper = (u) => sstep(u0, u0 + 0.04, u) * sstep(u1, u1 - 0.06, u);
    for (let i = 0; i <= N; i++) { const u = lerp(u0, u1, i / N); ctx.lineTo(u * w, (shore(u) * ASP - 0.0045 * taper(u) * clamp(0.55 + 1.1 * f1(u * 24, seed, 3), 0, 1.4)) * w); }
    for (let i = N; i >= 0; i--) { const u = lerp(u0, u1, i / N); ctx.lineTo(u * w, shore(u) * ASP * w); }
    ctx.closePath(); ctx.fillStyle = css(P.bank, a); ctx.fill();
  }

  function plate(ctx, w, h, { dark }) {
    const P = dark ? PAL.dark : PAL.light, cols = w >= 1000 ? Math.round(w) : Math.round(Math.min(1290, Math.max(640, w * 2)));
    const layer = () => { const c = mk(w, h * 0.56), g = c.getContext('2d'); g.imageSmoothingEnabled = true; g.imageSmoothingQuality = 'high'; return [c, g]; };
    const [back, B] = layer(), [near, N] = layer();
    const put = (g, c, S) => g.drawImage(c, 0, (S.top * RELIEF + (1 - RELIEF) * FAR * ASP) * w, w, c.height / cols * RELIEF * w);
    put(B, wall(cols, P, FARWALL), FARWALL); put(B, wall(cols, P, NEARWALL), NEARWALL); put(B, talus(cols, P, FANS), FANS);
    woods(B, w, P);
    put(N, wall(cols, P, FLANK), FLANK); put(N, talus(cols, P, LEFTFAN), LEFTFAN);
    strays(N, w, P, [[0.0, 0.050, 16, 0.078, 0.022], [0.066, 0.034, 9, 0.048, 0.013], [0.124, 0.02, 2, 0.026, 0.012], [0.180, 0.028, 8, 0.036, 0.009], [0.232, 0.022, 4, 0.022, 0.006], [0.290, 0.034, 11, 0.024, 0.003]]);
    forest(N, w, P);
    bank(N, w, P, -0.08, 0.40, 4701, 0.8); bank(N, w, P, 0.56, 1.08, 4702, 0.6);
    // cut the near bank along the waterline
    N.globalCompositeOperation = 'destination-out'; N.fillStyle = '#000000'; N.beginPath(); N.moveTo(-2, h);
    for (let i = 0; i <= 200; i++) N.lineTo(i / 200 * w, shore(i / 200) * h);
    N.lineTo(w + 2, h); N.fill();

    ctx.imageSmoothingEnabled = true; ctx.imageSmoothingQuality = 'high';
    ctx.fillStyle = vlin(ctx, FAR * h, h, P.water); ctx.fillRect(0, FAR * h - 1, w, h);
    const refl = mk(w, h * 0.52), R = refl.getContext('2d'), y0 = FAR * h, squash = 0.84;
    R.fillStyle = vlin(R, 0, squash * y0, P.sky.map(([t, c]) => [1 - t, c]).reverse()); R.fillRect(0, 0, w, squash * y0);
    R.save(); R.scale(1, -squash); R.drawImage(back, 0, 0, w, y0, 0, -y0, w, y0); R.restore();
    for (let x = 0; x < w; x++) { const s = shore((x + 0.5) / w) * h, top = s - y0; R.setTransform(1, 0, 0, -squash, 0, top - 1.5 - w / 900); R.drawImage(near, x, 0, 1, Math.floor(s), x, -Math.floor(s), 1, Math.floor(s)); }
    R.setTransform(1, 0, 0, 1, 0, 0);
    // glacial flour in the water pulls every reflected tone towards turquoise
    R.globalCompositeOperation = 'color'; R.globalAlpha = dark ? 0.5 : 0.62; R.fillStyle = dark ? '#1B6478' : '#43B6BE'; R.fillRect(0, 0, w, h); R.globalAlpha = 1;
    const rh = refl.height, soft = mk(w / 5, rh / 12), so = soft.getContext('2d');
    so.imageSmoothingEnabled = true; so.imageSmoothingQuality = 'high'; so.drawImage(refl, 0, 0, soft.width, soft.height);
    const veil = mk(w, rh), V = veil.getContext('2d');
    V.imageSmoothingEnabled = true; V.imageSmoothingQuality = 'high'; V.drawImage(soft, 0.5, 0.5, soft.width - 1, soft.height - 1, 0, 0, w, rh);
    V.globalCompositeOperation = 'destination-in'; V.fillStyle = vlin(V, 0, rh, [[0, '#000000', 0], [0.06, '#000000', 0.1], [0.25, '#000000', 0.5], [0.5, '#000000', 0.85], [1, '#000000', 1]]); V.fillRect(0, 0, w, rh);
    R.globalCompositeOperation = 'source-atop'; R.drawImage(veil, 0, 0);
    R.globalCompositeOperation = 'destination-in';
    R.fillStyle = vlin(R, 0, (1 - FAR) * h, dark ? [[0, '#000000', 0.76], [0.12, '#000000', 0.58], [0.3, '#000000', 0.34], [0.5, '#000000', 0.16], [0.75, '#000000', 0.06], [1, '#000000', 0.02]]
      : [[0, '#000000', 0.78], [0.12, '#000000', 0.62], [0.3, '#000000', 0.40], [0.5, '#000000', 0.20], [0.75, '#000000', 0.08], [1, '#000000', 0.03]]);
    R.fillRect(0, 0, w, h);
    ctx.drawImage(refl, 0, y0);
    ctx.fillStyle = vlin(ctx, 0, y0, P.sky); ctx.fillRect(0, 0, w, Math.ceil(y0));
    glow(ctx, -0.12 * w, 0.27 * h, 1.15 * w, dark ? '#5B8FA8' : '#FFF6E4', dark ? 0.16 : 0.5);
    if (dark) stars(ctx, w, h, w, 4099, 150, 0, 0.3, '#E6EEF8', 0.85);
    ctx.drawImage(back, 0, 0, w, Math.ceil(y0), 0, 0, w, Math.ceil(y0));
    ctx.drawImage(near, 0, 0);
  }

  const frag = `
float ihm(float x){return x-1019.0*floor((x+0.5)*(1.0/1019.0));}
float icube(float n){return ihm(ihm(n*n)*n);}
float ih(vec2 c,float s){return icube(ihm(icube(ihm(c.x*19.0+c.y*56.0+s*211.0+101.0))+c.x*233.0+s*331.0+13.0));}
float shoreLine(float u){
  return 1.0-(0.497+0.036*pow(smoothstep(0.5,1.12,u),1.3)+0.02*pow(1.0-smoothstep(-0.12,0.4,u),1.2));
}
void main(){
  vec2 p=gl_FragCoord.xy/u_res;
  float asp=u_res.x/u_res.y;
  // the shift fades to zero at the frame, so the edge of the plate never shows
  p+=u_tilt*0.006*vec2(4.0*p.x*(1.0-p.x),4.0*p.y*(1.0-p.y));
  float s=shoreLine(p.x);
  float d=s-p.y;
  vec3 c=plate(p);
  if(d>0.0){
    float D=d/s;
    float per=D+0.07;
    float z=1.0/per;
    float X=(p.x-0.5)*asp*z;
    float t=u_time;
    // waves narrower than a few pixels would shimmer near the far shore
    float fa=smoothstep(1.5,4.0,u_res.y/(14.0*z*z));
    float fb=smoothstep(1.5,4.0,u_res.y/(34.0*z*z));
    float a=vnoise(vec2(X*2.6+t*0.05,z*7.0-t*0.30))-0.5;
    a*=fa;
    float b=vnoise(vec2(X*5.5-t*0.07+9.0,z*17.0+t*0.42))-0.5;
    b*=fb;
    float e=sin(z*5.0+2.2*sin(X*1.7+0.6)+t*0.55);
    float wind=vnoise(vec2(X*0.55+t*0.012+3.0,z*0.9-t*0.02));
    wind=smoothstep(0.52,0.86,wind)*smoothstep(0.02,0.14,D);
    float calm=smoothstep(0.0,0.03,d);
    float amp=per*per*(1.0+0.8*wind);
    vec2 v=vec2(0.034*a+0.030*b+0.006*e,0.052*a+0.026*b+0.011*e)*amp*calm;

    vec2 o=sendAt(asp);
    vec2 q=(vec2(p.x*asp,p.y)-o)*vec2(1.0,2.5);
    float r=length(q);
    float R=ringR(asp);
    float k1=(r-R)*19.0;
    float k2=(r-R*0.62)*25.0;
    float ring=(sin(k1*2.4)*exp(-k1*k1)+0.6*sin(k2*2.4)*exp(-k2*k2))*u_pulse*smoothstep(0.0,0.08,d);
    v+=q/max(r,0.001)*ring*0.010;

    float top=s-0.0015;
    vec3 m=plate(vec2(p.x+v.x,min(p.y+v.y,top)));
    m+=plate(vec2(p.x+v.x*0.55,min(p.y+v.y*0.55-0.004*per*calm,top)));
    m+=plate(vec2(p.x+v.x*1.35,min(p.y+v.y*1.45+0.004*per*calm,top)));
    m*=1.0/3.0;

    vec3 sheen=mix(vec3(0.80,0.95,0.95),vec3(0.20,0.42,0.50),u_dark);
    float lift=0.055*a+0.035*b+0.018*e;
    m=mix(m,sheen,clamp(wind*0.16+lift*smoothstep(0.02,0.25,D)*1.1,0.0,0.5));
    m-=vec3(0.016,0.008,0.006)*clamp(-lift*14.0,0.0,1.0)*smoothstep(0.02,0.3,D)*(1.0-0.6*u_dark);

    // glints gather where the wind touches the water; a cell holds at most one and it fades in place
    float lr=log(per)*15.0;
    float row=floor(lr);
    float rs=exp((row+0.5)/15.0);
    float gx=(p.x-0.5)*asp/(rs*0.085)+0.37*row;
    float col=floor(gx);
    vec2 cell=vec2(ihm(col+500.0),row+60.0);
    float h1=ih(cell,3.0)/1019.0;
    float h2=ih(cell,5.0)/1019.0;
    float h3=ih(cell,7.0)/1019.0;
    vec2 g=vec2(fract(gx)-0.5-0.3*(h2-0.5),fract(lr)-0.5-0.4*(h3-0.5));
    float px=15.0/(u_res.y*s*rs);
    float th=max(0.045+0.03*h2,px*0.7);
    float life=max(sin(t*(0.25+0.25*h2)+h3*40.0),0.0);
    float zone=vnoise(vec2(X*1.1-t*0.015+20.0,z*1.6+t*0.02));
    zone=smoothstep(0.50,0.80,zone)*smoothstep(0.02,0.09,D)*(1.0-0.8*smoothstep(0.15,0.6,D));
    float gl=step(h1,0.5)*life*life*exp(-g.y*g.y/(th*th))*(1.0-smoothstep(0.0,0.14+0.2*h3,abs(g.x)));
    m+=(vec3(1.0)-m)*gl*zone*mix(0.55,0.26,u_dark);

    m+=(mix(vec3(1.0),vec3(0.50,0.88,0.94),u_dark)-m)*max(ring,0.0)*0.18-m*vec3(0.20,0.09,0.08)*max(-ring,0.0)*(1.0+2.0*u_dark);
    c=mix(c,m,smoothstep(0.0,0.0015,d));
  }
  gl_FragColor=vec4(dither(c),1.0);
}`;

  (window.GUA_ART = window.GUA_ART || []).push({ id: 'glacier-lake', stillTime: 24, plate, frag });
})();
