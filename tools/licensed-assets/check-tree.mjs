#!/usr/bin/env node
/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Fails if git tracks a file that manifest.json marks "restricted", matched by name or by content,
// or any file in a staging folder.
//
// Usage: node tools/licensed-assets/check-tree.mjs
// Exit codes: 0 no violations, 1 violations found, 2 the check could not run.

import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { MANIFEST, STAGING_DIRS, restrictedFiles, sha256 } from "./restricted.mjs";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "..");

// The oid of a Git LFS pointer file is the SHA-256 of the actual content.
function lfsOid(bytes) {
  if (bytes.length > 1024) return null;
  const text = bytes.toString("utf8");
  return text.startsWith("version https://git-lfs.github.com/spec/") ? /^oid sha256:([0-9a-f]{64})$/m.exec(text)?.[1] ?? null : null;
}

function findings(root) {
  const { names, hashes } = restrictedFiles(root);
  const tracked = execFileSync("git", ["ls-files", "-z"], { cwd: root, maxBuffer: 1 << 28 }).toString("utf8").split("\0").filter(Boolean);
  const found = [];
  for (const file of tracked) {
    const staging = STAGING_DIRS.find((dir) => file.startsWith(`${dir}/`));
    const name = names.get(path.posix.basename(file).toLowerCase());
    if (staging) {
      found.push(`${file} is tracked by git, but files in the staging folder ${staging} must not be committed`);
      continue;
    }
    if (name) {
      found.push(`${file} has the same name as a file of the restricted artwork ${name}`);
      continue;
    }
    const full = path.join(root, file);
    const stat = fs.lstatSync(full, { throwIfNoEntry: false });
    if (!stat?.isFile()) continue;
    const bytes = fs.readFileSync(full);
    const match = hashes.get(sha256(bytes)) || hashes.get(lfsOid(bytes));
    if (match) found.push(`${file} has the same content as the restricted artwork ${match}`);
  }
  return { found, checked: tracked.length, restricted: names.size };
}

function main() {
  let result;
  try {
    result = findings(ROOT);
  } catch (e) {
    console.error(`could not check the tree: ${e.message}`);
    return 2;
  }
  if (result.found.length) {
    for (const line of result.found) console.error(line);
    console.error(`Licensed artwork belongs only in the private store; see ${MANIFEST} and tools/wallpapers/README.md.`);
    return 1;
  }
  console.log(`checked ${result.checked} tracked files; none match the ${result.restricted} restricted file(s)`);
  return 0;
}

process.exitCode = main();
