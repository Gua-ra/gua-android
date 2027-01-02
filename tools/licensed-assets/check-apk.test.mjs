/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Runs check-apk.mjs from a copy inside a throwaway checkout, on zips written here.
//
//   node --test tools/licensed-assets/check-apk.test.mjs

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { after, describe, it } from "node:test";
import { fileURLToPath } from "node:url";
import zlib from "node:zlib";

const HERE = path.dirname(fileURLToPath(import.meta.url));
const LOCKED = Buffer.from("licensed bytes ".repeat(64));
const roots = [];
after(() => roots.forEach((root) => fs.rmSync(root, { recursive: true, force: true })));

const CRC_TABLE = Array.from({ length: 256 }, (_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  return c >>> 0;
});

function crc32(data) {
  let c = ~0;
  for (const byte of data) c = CRC_TABLE[(c ^ byte) & 0xff] ^ (c >>> 8);
  return ~c >>> 0;
}

// Entries are [name, bytes, deflate]. The gap stands in for the APK signing block, which sits between the entries and the central directory.
function zip(entries, gap = Buffer.alloc(0)) {
  const parts = [];
  const central = [];
  let offset = 0;
  for (const [name, data, deflate] of entries) {
    const bytes = Buffer.from(data);
    const body = deflate ? zlib.deflateRawSync(bytes) : bytes;
    const nameBytes = Buffer.from(name);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(deflate ? 8 : 0, 8);
    local.writeUInt32LE(crc32(bytes), 14);
    local.writeUInt32LE(body.length, 18);
    local.writeUInt32LE(bytes.length, 22);
    local.writeUInt16LE(nameBytes.length, 26);
    const header = Buffer.alloc(46);
    header.writeUInt32LE(0x02014b50, 0);
    header.writeUInt16LE(20, 4);
    header.writeUInt16LE(20, 6);
    header.writeUInt16LE(deflate ? 8 : 0, 10);
    header.writeUInt32LE(crc32(bytes), 16);
    header.writeUInt32LE(body.length, 20);
    header.writeUInt32LE(bytes.length, 24);
    header.writeUInt16LE(nameBytes.length, 28);
    header.writeUInt32LE(offset, 42);
    parts.push(local, nameBytes, body);
    central.push(header, nameBytes);
    offset += local.length + nameBytes.length + body.length;
  }
  const directory = Buffer.concat(central);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(entries.length, 8);
  end.writeUInt16LE(entries.length, 10);
  end.writeUInt32LE(directory.length, 12);
  end.writeUInt32LE(offset + gap.length, 16);
  return Buffer.concat([...parts, gap, directory, end]);
}

function checkout() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "gua-check-apk-"));
  roots.push(root);
  fs.mkdirSync(path.join(root, "tools/licensed-assets"), { recursive: true });
  for (const script of ["check-apk.mjs", "restricted.mjs"]) fs.copyFileSync(path.join(HERE, script), path.join(root, "tools/licensed-assets", script));
  const manifest = path.join(root, "libraries/matrixui/src/main/assets/wallpapers/manifest.json");
  fs.mkdirSync(path.dirname(manifest), { recursive: true });
  const sha = crypto.createHash("sha256").update(LOCKED).digest("hex");
  fs.writeFileSync(
    manifest,
    JSON.stringify({
      artworks: [
        { id: "free", files: { light: "free.webp", dark: "free.webp" }, sha256: { "free.webp": "00" } },
        { id: "locked", files: { light: "locked.webp", dark: "locked.webp" }, sha256: { "locked.webp": sha }, restricted: true },
      ],
    }),
  );
  const write = (name, data) => {
    const file = path.join(root, name);
    fs.writeFileSync(file, data);
    return file;
  };
  return { root, write };
}

function check(root, files) {
  return spawnSync(process.execPath, [path.join(root, "tools/licensed-assets/check-apk.mjs"), ...files], { encoding: "utf8" });
}

const FREE = [
  ["AndroidManifest.xml", "manifest", false],
  ["assets/wallpapers/free.webp", "free bytes ".repeat(64), true],
  ["assets/wallpapers/", "", false],
];

describe("check-apk.mjs", () => {
  it("passes an APK without licensed files, stored or deflated, past a signing block", () => {
    const c = checkout();
    const run = check(c.root, [c.write("app.apk", zip(FREE, Buffer.alloc(4096, 7)))]);
    assert.equal(run.status, 0, run.stderr);
    assert.match(run.stdout, /app\.apk: 3 entries checked/);
  });

  it("fails on a restricted file by its name", () => {
    const c = checkout();
    const run = check(c.root, [c.write("app.apk", zip([...FREE, ["assets/wallpapers/locked.webp", "other bytes", false]]))]);
    assert.equal(run.status, 1);
    assert.match(run.stderr, /assets\/wallpapers\/locked\.webp is a file of locked/);
  });

  it("fails on a restricted file's bytes under another name, stored or deflated", () => {
    for (const deflate of [false, true]) {
      const c = checkout();
      const run = check(c.root, [c.write("app.apk", zip([...FREE, ["res/raw/renamed", LOCKED, deflate]]))]);
      assert.equal(run.status, 1, `deflate ${deflate}`);
      assert.match(run.stderr, /res\/raw\/renamed is locked \(locked\.webp\)/);
    }
  });

  it("checks every APK it is given and names the one that fails", () => {
    const c = checkout();
    const good = c.write("good.apk", zip(FREE));
    const bad = c.write("bad.apk", zip([["assets/wallpapers/LOCKED.webp", LOCKED, true]]));
    const run = check(c.root, [good, bad]);
    assert.equal(run.status, 1);
    assert.match(run.stdout, /good\.apk: 3 entries checked/);
    assert.match(run.stderr, /bad\.apk: assets\/wallpapers\/LOCKED\.webp is a file of locked/);
    assert.doesNotMatch(run.stderr, /good\.apk/);
  });

  it("cannot check a file that is not a zip, or nothing", () => {
    const c = checkout();
    const notZip = check(c.root, [c.write("app.apk", "not a zip")]);
    assert.equal(notZip.status, 2);
    assert.match(notZip.stderr, /not a zip file/);
    assert.equal(check(c.root, []).status, 2);
    assert.equal(check(c.root, [path.join(c.root, "missing.apk")]).status, 2);
  });
});
