/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// What the guards look for: the files the public manifest marks "restricted", by name and by sha256.

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

export const MANIFEST = "libraries/matrixui/src/main/assets/wallpapers/manifest.json";
// Where official builds put the private store's files; nothing under them may be tracked.
export const STAGING_DIRS = [".licensed-store", "app/licensed-assets"];

export function sha256(data) {
  return crypto.createHash("sha256").update(data).digest("hex");
}

/** File names are lower-cased, because a case-insensitive file system treats them as the same file. */
export function restrictedFiles(root) {
  const { artworks } = JSON.parse(fs.readFileSync(path.join(root, MANIFEST), "utf8"));
  const names = new Map();
  const hashes = new Map();
  for (const artwork of artworks.filter((a) => a.restricted)) {
    for (const file of new Set(Object.values(artwork.files))) {
      names.set(file.toLowerCase(), artwork.id);
      hashes.set(artwork.sha256[file], `${artwork.id} (${file})`);
    }
  }
  return { names, hashes };
}
