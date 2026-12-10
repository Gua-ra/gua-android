/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Runs stage.mjs from a copy inside a throwaway checkout, so the real app/licensed-assets is never touched.
//
//   node --test tools/licensed-assets/stage.test.mjs

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { after, describe, it } from "node:test";
import { fileURLToPath } from "node:url";

const SCRIPT = path.join(path.dirname(fileURLToPath(import.meta.url)), "stage.mjs");
const LOCKED = Buffer.from("licensed bytes");
const roots = [];
after(() => roots.forEach((root) => fs.rmSync(root, { recursive: true, force: true })));

function checkout() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "gua-stage-"));
  roots.push(root);
  const write = (rel, data) => {
    fs.mkdirSync(path.dirname(path.join(root, rel)), { recursive: true });
    fs.writeFileSync(path.join(root, rel), data);
  };
  fs.mkdirSync(path.join(root, "tools/licensed-assets"), { recursive: true });
  fs.copyFileSync(SCRIPT, path.join(root, "tools/licensed-assets/stage.mjs"));
  const sha = crypto.createHash("sha256").update(LOCKED).digest("hex");
  write(
    "libraries/matrixui/src/main/assets/wallpapers/manifest.json",
    JSON.stringify({
      artworks: [
        { id: "free", files: { light: "free.webp", dark: "free.webp" }, sha256: { "free.webp": "00" } },
        { id: "locked", files: { light: "locked.webp", dark: "locked.webp" }, sha256: { "locked.webp": sha }, restricted: true },
      ],
    }),
  );
  write("app/licensed-assets/wallpapers/stale.webp", "left over from an earlier build");
  write("store/wallpapers/locked.webp", LOCKED);
  return { root, store: path.join(root, "store"), staged: path.join(root, "app/licensed-assets/wallpapers"), write };
}

function stage(root, args = [], env = {}) {
  return spawnSync(process.execPath, [path.join(root, "tools/licensed-assets/stage.mjs"), ...args], {
    encoding: "utf8",
    env: { PATH: process.env.PATH, ...env },
  });
}

describe("stage.mjs", () => {
  it("copies each restricted file from the store and drops what an earlier run staged", () => {
    const c = checkout();
    const run = stage(c.root, [], { GUA_LICENSED_ASSETS_DIR: c.store });
    assert.equal(run.status, 0, run.stderr);
    assert.deepEqual(fs.readdirSync(c.staged), ["locked.webp"]);
    assert.deepEqual(fs.readFileSync(path.join(c.staged, "locked.webp")), LOCKED);
  });

  it("takes --dir over the environment", () => {
    const c = checkout();
    const run = stage(c.root, ["--require", "--dir", c.store], { GUA_LICENSED_ASSETS_DIR: path.join(c.root, "nowhere") });
    assert.equal(run.status, 0, run.stderr);
    assert.deepEqual(fs.readdirSync(c.staged), ["locked.webp"]);
  });

  it("fails and stages nothing when the store lacks a file", () => {
    const c = checkout();
    fs.rmSync(path.join(c.store, "wallpapers/locked.webp"));
    const run = stage(c.root, ["--dir", c.store]);
    assert.equal(run.status, 1);
    assert.match(run.stderr, /locked\.webp is missing/);
    assert.equal(fs.existsSync(c.staged), false);
  });

  it("fails and stages nothing when a file is not the one the manifest pins", () => {
    const c = checkout();
    c.write("store/wallpapers/locked.webp", "other bytes");
    const run = stage(c.root, ["--dir", c.store]);
    assert.equal(run.status, 1);
    assert.match(run.stderr, /sha256 [0-9a-f]{64}, .*manifest\.json pins/);
    assert.equal(fs.existsSync(c.staged), false);
  });

  it("without a store stages nothing, names what it omits and succeeds", () => {
    const c = checkout();
    const run = stage(c.root, [], { GUA_LICENSED_ASSETS_DIR: "" });
    assert.equal(run.status, 0, run.stderr);
    assert.match(run.stdout, /no licensed asset store; omitting locked/);
    assert.equal(fs.existsSync(c.staged), false);
  });

  it("with --require fails without a store", () => {
    const c = checkout();
    const run = stage(c.root, ["--require"]);
    assert.equal(run.status, 1);
    assert.match(run.stderr, /no licensed asset store/);
    assert.equal(fs.existsSync(c.staged), false);
  });

  it("rejects unknown arguments and --dir without a path", () => {
    const c = checkout();
    for (const args of [["--force"], ["--dir"], ["--dir", "--require"]]) {
      const run = stage(c.root, args, { GUA_LICENSED_ASSETS_DIR: c.store });
      assert.equal(run.status, 2, args.join(" "));
      assert.deepEqual(fs.readdirSync(c.staged), ["stale.webp"], args.join(" "));
    }
  });
});
