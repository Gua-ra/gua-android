/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Renders the Lab GLSL of every live artwork in headless Chromium WebGL at 180x390 and stores each case
// 2x box-downsampled in goldens/.
// Usage: node tools/wallpapers/shaders/render-goldens.mjs [--lab <Lab .html or module folder>] [--playwright <dir>] [--backend swiftshader|metal] [--out <dir>]

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { ANDROID_DIR, LIVE_ARTWORKS, loadLabShaders, defaultLabPath } from './generate.mjs';
import { CASES, GOLDEN_HEIGHT, GOLDEN_WIDTH, HEIGHT, WIDTH, goldenName, openRenderer, encodePng, downsample2x, plateName, readPlates } from './harness.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));

const args = {};
for (let i = 2; i < process.argv.length; i += 2) args[process.argv[i].replace(/^--/, '')] = process.argv[i + 1];
const labPath = args.lab || defaultLabPath();
if (!labPath) {
  console.error('usage: render-goldens.mjs --lab <Lab .html or module folder> [--playwright <dir>] [--backend swiftshader|metal] [--out <dir>]');
  process.exit(2);
}
const outDir = args.out || path.join(HERE, 'goldens');
fs.mkdirSync(outDir, { recursive: true });

const shaders = loadLabShaders(labPath);
const r = await openRenderer({ playwright: args.playwright, backend: args.backend || 'swiftshader' });
console.log(`WebGL renderer: ${r.renderer}`);
let total = 0;

// The shipped plates scaled to the goldens' render size.
async function savePlates(id) {
  for (const dark of [false, true]) {
    const file = path.resolve(HERE, '..', '..', '..', ANDROID_DIR, `${id}-plate-${dark ? 'dark' : 'light'}.webp`);
    const rgba = await r.page.evaluate(async ([b64, w, h]) => {
      const image = new Image();
      image.src = `data:image/webp;base64,${b64}`;
      await image.decode();
      const canvas = document.createElement('canvas');
      canvas.width = w;
      canvas.height = h;
      const ctx = canvas.getContext('2d', { willReadFrequently: true });
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(image, 0, 0, w, h);
      return btoa([...ctx.getImageData(0, 0, w, h).data].map((v) => String.fromCharCode(v)).join(''));
    }, [fs.readFileSync(file).toString('base64'), WIDTH, HEIGHT]);
    const png = encodePng(Buffer.from(rgba, 'base64'), WIDTH, HEIGHT);
    fs.writeFileSync(path.join(outDir, plateName(id, dark)), png);
    total += png.length;
  }
}

try {
  for (const art of LIVE_ARTWORKS) {
    const glsl = shaders.get(art.id);
    const usesPlate = /\bu_plate\b/.test(glsl);
    if (usesPlate) await savePlates(art.id);
    const images = await r.render(glsl, CASES, usesPlate ? readPlates(outDir, art.id) : null);
    images.forEach((rgba, i) => {
      const png = encodePng(downsample2x(rgba), GOLDEN_WIDTH, GOLDEN_HEIGHT);
      fs.writeFileSync(path.join(outDir, goldenName(art.id, CASES[i])), png);
      total += png.length;
    });
    console.log(`${art.id.padEnd(18)} ${images.length} goldens`);
  }
} finally {
  await r.close();
}
console.log(`total ${(total / 1024).toFixed(0)} KB in ${outDir}`);
