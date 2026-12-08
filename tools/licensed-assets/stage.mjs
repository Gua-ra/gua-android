#!/usr/bin/env node
/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Copies the files of the artworks manifest.json marks "restricted" from the private licensed-asset
// store into app/licensed-assets, which only the gplay flavour packages. Each file must match the
// manifest's sha256. Without a store it stages nothing, so the app builds without that artwork.
//
//   node tools/licensed-assets/stage.mjs [--require] [--dir <store>]
//
// --dir overrides GUA_LICENSED_ASSETS_DIR. --require fails when there is no store, as official
// builds must. Exit codes: 0 staged or skipped, 1 store missing or wrong, 2 bad arguments.

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "..");
const MANIFEST = "libraries/matrixui/src/main/assets/wallpapers/manifest.json";
const STAGING = "app/licensed-assets/wallpapers";
const ENV = "GUA_LICENSED_ASSETS_DIR";

function parseArgs(argv) {
  const args = { require: false, dir: null };
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === "--require") args.require = true;
    else if (argv[i] === "--dir" && argv[i + 1] && !argv[i + 1].startsWith("--")) args.dir = argv[++i];
    else return null;
  }
  return args;
}

function sha256(file) {
  return crypto.createHash("sha256").update(fs.readFileSync(file)).digest("hex");
}

function main() {
  const args = parseArgs(process.argv.slice(2));
  if (!args) {
    console.error("usage: node tools/licensed-assets/stage.mjs [--require] [--dir <store>]");
    return 2;
  }
  const restricted = JSON.parse(fs.readFileSync(path.join(ROOT, MANIFEST), "utf8")).artworks.filter((a) => a.restricted);
  const ids = restricted.map((a) => a.id);
  const files = new Map(restricted.flatMap((a) => Object.values(a.files).map((file) => [file, a.sha256[file]])));

  const staging = path.join(ROOT, STAGING);
  fs.rmSync(staging, { recursive: true, force: true });

  const store = args.dir || process.env[ENV] || null;
  if (!store) {
    if (args.require) {
      console.error(`no licensed asset store: set ${ENV} or pass --dir`);
      return 1;
    }
    console.log(`no licensed asset store; omitting ${ids.join(", ") || "nothing"}`);
    return 0;
  }

  const sources = [];
  for (const [file, expected] of files) {
    const source = path.join(store, "wallpapers", file);
    if (!fs.existsSync(source)) {
      console.error(`${source} is missing`);
      return 1;
    }
    const actual = sha256(source);
    if (actual !== expected) {
      console.error(`${source}: sha256 ${actual}, ${MANIFEST} pins ${expected}`);
      return 1;
    }
    sources.push([source, path.join(staging, file)]);
  }
  fs.mkdirSync(staging, { recursive: true });
  for (const [source, target] of sources) fs.copyFileSync(source, target);
  console.log(`staged ${sources.length} licensed file(s) for ${ids.join(", ") || "nothing"} into ${STAGING}`);
  return 0;
}

process.exitCode = main();
