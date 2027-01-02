#!/usr/bin/env node
/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Fails if an APK (or any zip) holds a file manifest.json marks "restricted", found by its name or
// by its bytes under any name. Builds that do not stage the private store must pass, so CI runs it
// on every APK it builds before uploading one.
//
//   node tools/licensed-assets/check-apk.mjs <apk>...
//
// Exit codes: 0 nothing found, 1 found something, 2 bad arguments or an unreadable file.

import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import zlib from "node:zlib";
import { restrictedFiles, sha256 } from "./restricted.mjs";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "..");

// Reads the central directory; ZIP64 archives are refused rather than half read.
function zipEntries(buf) {
  let eocd = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 22 - 0xffff); i--) {
    if (buf.readUInt32LE(i) === 0x06054b50) {
      eocd = i;
      break;
    }
  }
  if (eocd < 0) throw new Error("not a zip file");
  const count = buf.readUInt16LE(eocd + 10);
  let p = buf.readUInt32LE(eocd + 16);
  if (count === 0xffff || p === 0xffffffff) throw new Error("ZIP64 archives are not supported");
  const entries = [];
  for (let n = 0; n < count; n++) {
    if (buf.readUInt32LE(p) !== 0x02014b50) throw new Error("damaged central directory");
    const nameLength = buf.readUInt16LE(p + 28);
    entries.push({
      name: buf.toString("utf8", p + 46, p + 46 + nameLength),
      method: buf.readUInt16LE(p + 10),
      size: buf.readUInt32LE(p + 20),
      offset: buf.readUInt32LE(p + 42),
    });
    p += 46 + nameLength + buf.readUInt16LE(p + 30) + buf.readUInt16LE(p + 32);
  }
  return entries;
}

function entryBytes(buf, entry) {
  if (buf.readUInt32LE(entry.offset) !== 0x04034b50) throw new Error(`${entry.name}: damaged local header`);
  const start = entry.offset + 30 + buf.readUInt16LE(entry.offset + 26) + buf.readUInt16LE(entry.offset + 28);
  const data = buf.subarray(start, start + entry.size);
  if (entry.method === 0) return data;
  if (entry.method === 8) return zlib.inflateRawSync(data);
  throw new Error(`${entry.name}: compression method ${entry.method}`);
}

function main() {
  const files = process.argv.slice(2);
  if (!files.length || files.some((f) => f.startsWith("--"))) {
    console.error("usage: node tools/licensed-assets/check-apk.mjs <apk>...");
    return 2;
  }
  const found = [];
  try {
    const { names, hashes } = restrictedFiles(ROOT);
    for (const file of files) {
      const buf = fs.readFileSync(file);
      const entries = zipEntries(buf);
      for (const entry of entries) {
        if (entry.name.endsWith("/")) continue;
        const name = names.get(path.posix.basename(entry.name).toLowerCase());
        const match = name ? `a file of ${name}` : hashes.get(sha256(entryBytes(buf, entry)));
        if (match) found.push(`${file}: ${entry.name} is ${match}, which is restricted`);
      }
      console.log(`${file}: ${entries.length} entries checked`);
    }
  } catch (e) {
    console.error(`could not check: ${e.message}`);
    return 2;
  }
  if (found.length) {
    for (const line of found) console.error(line);
    console.error("Only official builds, which stage the private store, may contain licensed artwork.");
    return 1;
  }
  return 0;
}

process.exitCode = main();
