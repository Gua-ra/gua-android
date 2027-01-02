/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Usage: node --test tools/licensed-assets/check-tree.test.mjs

import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { after, describe, it } from "node:test";
import { fileURLToPath } from "node:url";

const HERE = path.dirname(fileURLToPath(import.meta.url));
const LOCKED = Buffer.from("licensed bytes");
const LOCKED_SHA = crypto.createHash("sha256").update(LOCKED).digest("hex");
const roots = [];
after(() => roots.forEach((root) => fs.rmSync(root, { recursive: true, force: true })));

function repo() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "gua-check-tree-"));
  roots.push(root);
  const write = (rel, data) => {
    fs.mkdirSync(path.dirname(path.join(root, rel)), { recursive: true });
    fs.writeFileSync(path.join(root, rel), data);
  };
  const git = (...args) => execFileSync("git", ["-c", "core.hooksPath=/dev/null", ...args], { cwd: root, stdio: "pipe" });
  for (const script of ["check-tree.mjs", "restricted.mjs"]) write(`tools/licensed-assets/${script}`, fs.readFileSync(path.join(HERE, script)));
  write(
    "libraries/matrixui/src/main/assets/wallpapers/manifest.json",
    JSON.stringify({
      artworks: [
        { id: "free", files: { light: "free.webp", dark: "free.webp" }, sha256: { "free.webp": "00" } },
        { id: "locked", files: { light: "locked.webp", dark: "locked.webp" }, sha256: { "locked.webp": LOCKED_SHA }, restricted: true },
      ],
    }),
  );
  write("libraries/matrixui/src/main/assets/wallpapers/free.webp", "free bytes");
  write(".gitignore", "/.licensed-store/\n/app/licensed-assets/\n");
  write("app/licensed-assets/wallpapers/locked.webp", LOCKED);
  write(".licensed-store/wallpapers/locked.webp", LOCKED);
  git("init", "-q");
  git("add", ".");
  return { root, write, git };
}

function check(root) {
  return spawnSync(process.execPath, [path.join(root, "tools/licensed-assets/check-tree.mjs")], { encoding: "utf8" });
}

describe("check-tree.mjs", () => {
  it("passes when restricted files exist only in the ignored staging folders", () => {
    const r = repo();
    const run = check(r.root);
    assert.equal(run.status, 0, run.stderr);
    assert.match(run.stdout, /checked 5 tracked files; none match the 1 restricted file/);
  });

  it("fails on a tracked file with a restricted file's name in any folder, ignoring case", () => {
    for (const rel of ["docs/locked.webp", "res/drawable/LOCKED.WEBP"]) {
      const r = repo();
      r.write(rel, "other bytes");
      r.git("add", rel);
      const run = check(r.root);
      assert.equal(run.status, 1, rel);
      assert.match(run.stderr, new RegExp(`${rel.replace(/\./g, "\\.")} has the same name as a file of the restricted artwork locked`));
    }
  });

  it("fails on a renamed tracked file with a restricted file's content", () => {
    const r = repo();
    r.write("art/renamed.png", LOCKED);
    r.git("add", "art/renamed.png");
    const run = check(r.root);
    assert.equal(run.status, 1);
    assert.match(run.stderr, /art\/renamed\.png has the same content as the restricted artwork locked \(locked\.webp\)/);
  });

  it("fails on a Git LFS pointer to a restricted file's content", () => {
    const r = repo();
    r.write("art/pointer.png", `version https://git-lfs.github.com/spec/v1\noid sha256:${LOCKED_SHA}\nsize ${LOCKED.length}\n`);
    r.git("add", "art/pointer.png");
    const run = check(r.root);
    assert.equal(run.status, 1);
    assert.match(run.stderr, /art\/pointer\.png has the same content as the restricted artwork locked/);
  });

  it("fails on any tracked file in a staging folder", () => {
    for (const rel of ["app/licensed-assets/wallpapers/other.webp", ".licensed-store/README.md"]) {
      const r = repo();
      r.write(rel, "anything");
      r.git("add", "-f", rel);
      const run = check(r.root);
      assert.equal(run.status, 1, rel);
      assert.match(run.stderr, /is tracked by git, but files in the staging folder (app\/licensed-assets|\.licensed-store) must not be committed/);
    }
  });

  it("exits with code 2 when the manifest is missing", () => {
    const r = repo();
    fs.rmSync(path.join(r.root, "libraries"), { recursive: true });
    const run = check(r.root);
    assert.equal(run.status, 2);
    assert.match(run.stderr, /could not check the tree/);
  });
});
