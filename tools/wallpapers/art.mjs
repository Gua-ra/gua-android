/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Loads the artworks drawn after the Lab, one module per artwork in art/. They use the Lab's drawing helpers
// and shader prelude, which its modules keep private, so the exports are added as the Lab source loads.

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));

const PLATE_GLSL = 'uniform sampler2D u_plate;\nvec3 plate(vec2 p){return texture2D(u_plate,p).rgb;}\n';

function insertBefore(src, marker, text) {
  const at = src.lastIndexOf(marker);
  if (at < 0) throw new Error(`Lab module has no "${marker}"`);
  return src.slice(0, at) + text + src.slice(at);
}

export function withLabExports(file, src) {
  if (file.endsWith('1-live.js')) return insertBefore(src, '  function add(o) {', '  window.GUA_LIVE_HEAD = HEAD; window.GUA_LIVE_HEX = lit;\n');
  if (file.endsWith('2-nature.js')) {
    const names = [...new Set([...src.matchAll(/^ {2}function (\w+)\(/gm)].map((m) => m[1]))];
    return insertBefore(src, '})(', `  root.NAT = { ${names.join(', ')} };\n`);
  }
  return src;
}

export function artSource(id) {
  return fs.readFileSync(path.join(HERE, 'art', `${id}.js`), 'utf8');
}

// The complete GLSL of an artwork from art/, given the Lab's prelude. Self-contained, since the bake also runs it in the page.
export function artShader(art, head, hexToVec3, plateGlsl = PLATE_GLSL) {
  const at = head.indexOf('float hash12');
  const prelude = art.plate ? head.slice(0, at) + plateGlsl + head.slice(at) : head;
  return prelude + art.frag.replace(/hex\(0x([0-9A-Fa-f]{6})\.0\)/g, hexToVec3);
}

export { PLATE_GLSL };
