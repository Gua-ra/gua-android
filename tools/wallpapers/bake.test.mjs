/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Usage: node --test tools/wallpapers/bake.test.mjs

import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { after, describe, it } from 'node:test';
import { fileURLToPath } from 'node:url';
import { photoXmp, withCredits } from './bake.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const REPO = path.join(HERE, '..', '..');
const ANDROID_MANIFEST = 'libraries/matrixui/src/main/assets/wallpapers/manifest.json';
const IOS_MANIFEST = 'ElementX/Resources/Wallpapers/manifest.json';
const CC0 = 'https://creativecommons.org/publicdomain/zero/1.0/';
const CREDIT_KEYS = ['author', 'text', 'licence', 'licence_url', 'licence_notice', 'source_url', 'modified'];
const roots = [];
after(() => roots.forEach((root) => fs.rmSync(root, { recursive: true, force: true })));

const serialize = (manifest) => JSON.stringify(manifest, null, 2) + '\n';
const withoutCredits = (manifest) => ({ ...manifest, artworks: manifest.artworks.map(({ credit, credit_dark, ...rest }) => rest) });
const realPhotos = () => JSON.parse(fs.readFileSync(path.join(HERE, 'photos.json'), 'utf8')).photos;
const realManifestText = () => fs.readFileSync(path.join(REPO, ANDROID_MANIFEST), 'utf8');

function oldCredit(author) {
  return { author, licence: 'All rights reserved', licence_url: 'https://example.org/old-terms.txt', source_url: null, modified: 'cropped and resized' };
}

function fixtureManifest() {
  return {
    generator: { script: 'gua-android tools/wallpapers/bake.mjs', version: 1 },
    noise: { file: 'noise.webp', sha256: 'aa', width: 128, height: 128 },
    aliases: { retired: 'art-one' },
    artworks: [
      {
        id: 'art-one',
        section: 'nature',
        live: false,
        files: { light: 'art-one-light.webp', dark: 'art-one-dark.webp' },
        sha256: { 'art-one-light.webp': '01', 'art-one-dark.webp': '02' },
        anchor: { x: 0.5, y: 0.5 },
        fallback_preset: 'sky',
        bubble: { light: 'blue', dark: 'teal' },
      },
      {
        id: 'photo-one',
        section: 'photos',
        live: false,
        files: { light: 'photo-one.webp', dark: 'photo-one.webp' },
        sha256: { 'photo-one.webp': '11' },
        anchor: { x: 0.38, y: 0.32 },
        fallback_preset: 'mint',
        bubble: { light: 'blue', dark: 'purple' },
        credit: { ...oldCredit('Gabriel Bonfa'), text: 'Foto: Gabriel Bonfa' },
        restricted: true,
      },
      {
        id: 'photo-two',
        section: 'photos',
        live: false,
        files: { light: 'photo-two-light.webp', dark: 'photo-two-dark.webp' },
        sha256: { 'photo-two-light.webp': '21', 'photo-two-dark.webp': '22' },
        anchor: { x: 0.5, y: 0.5 },
        fallback_preset: 'sky',
        bubble: { light: 'teal', dark: 'purple' },
        credit: oldCredit('Wilfredo Rodriguez (Wilfredor)'),
        credit_dark: oldCredit('Someone Else'),
      },
    ],
  };
}

function fixturePhotos() {
  return [
    {
      id: 'photo-one',
      author: 'Gabriel Bonfa',
      credit_text: 'Foto: Gabriel Bonfa',
      licence: 'All rights reserved',
      licence_url: null,
      licence_notice: 'LicenseRef-Gabriel-Bonfa-Photo',
      source_url: null,
      restricted: true,
    },
    {
      id: 'photo-two',
      author: 'Wilfredo Rodr\u00EDguez (Wilfredor)',
      licence: 'CC0 1.0',
      licence_url: CC0,
      source_url: 'https://commons.wikimedia.org/wiki/File:Two.jpg',
      dark: { original_id: 'photo-two-night', author: 'Someone Else', licence: 'CC0 1.0', licence_url: CC0, source_url: 'https://commons.wikimedia.org/wiki/File:Night.jpg' },
    },
  ];
}

describe('withCredits', () => {
  it('updates only the credit blocks of photo entries', () => {
    const manifest = fixtureManifest();
    const before = structuredClone(manifest);
    const out = withCredits(manifest, fixturePhotos());

    assert.deepEqual(manifest, before, 'the input is not modified');
    assert.notEqual(serialize(out), serialize(manifest), 'the credits changed');
    assert.equal(serialize(withoutCredits(out)), serialize(withoutCredits(manifest)));
    assert.deepEqual(out.artworks[0], manifest.artworks[0]);
    out.artworks.forEach((entry, i) => {
      assert.deepEqual(Object.keys(entry), Object.keys(manifest.artworks[i]), `${entry.id} keeps its key order`);
      assert.deepEqual(entry.files, manifest.artworks[i].files);
      assert.deepEqual(entry.sha256, manifest.artworks[i].sha256);
    });
    assert.equal(out.artworks[2].credit.author, 'Wilfredo Rodr\u00EDguez (Wilfredor)');
    assert.equal(out.artworks[2].credit_dark.source_url, 'https://commons.wikimedia.org/wiki/File:Night.jpg');
  });

  it('writes licence_notice after a null licence_url, preserving the credit key order', () => {
    const credit = withCredits(fixtureManifest(), fixturePhotos()).artworks[1].credit;

    assert.deepEqual(Object.keys(credit), CREDIT_KEYS);
    assert.equal(credit.licence_url, null);
    assert.equal(credit.licence_notice, 'LicenseRef-Gabriel-Bonfa-Photo');
    assert.match(serialize({ credit }), /"licence_url": null,\n\s*"licence_notice": "LicenseRef-Gabriel-Bonfa-Photo",/);
  });

  it('omits licence_notice when the photo has none', () => {
    const out = withCredits(fixtureManifest(), fixturePhotos()).artworks[2];

    assert.deepEqual(Object.keys(out.credit), CREDIT_KEYS.filter((k) => k !== 'text' && k !== 'licence_notice'));
    assert.deepEqual(Object.keys(out.credit_dark), Object.keys(out.credit));
  });

  it('throws when photos.json is inconsistent with the manifest', () => {
    const photos = fixturePhotos();
    delete photos[1].dark;
    assert.throws(() => withCredits(fixtureManifest(), photos), /photo-two: photos\.json no longer matches its baked files/);

    const unrestricted = fixturePhotos();
    delete unrestricted[0].restricted;
    assert.throws(() => withCredits(fixtureManifest(), unrestricted), /photo-one: photos\.json no longer matches/);

    assert.throws(() => withCredits(fixtureManifest(), fixturePhotos().slice(0, 1)), /photo-two is in manifest\.json but not in photos\.json/);
    assert.throws(() => withCredits(fixtureManifest(), [...fixturePhotos(), { id: 'photo-new' }]), /photo-new is not in manifest\.json/);
  });

  it('returns the committed manifest unchanged for the committed photos.json', () => {
    const text = realManifestText();
    assert.equal(serialize(withCredits(JSON.parse(text), realPhotos())), text);
  });
});

describe('photoXmp', () => {
  it('omits the WebStatement and the licence URL for a licence with a bundled notice', () => {
    const xmp = photoXmp(realPhotos().find((p) => p.id === 'photo-maned-wolf-smiling'));

    assert.doesNotMatch(xmp, /WebStatement/);
    assert.doesNotMatch(xmp, /null|undefined|https:\/\//);
    assert.match(xmp, /<rdf:li xml:lang="x-default">Foto: Gabriel Bonfa\. All rights reserved\. Cropped and resized\.<\/rdf:li>/);
  });

  it('writes the licence URL to the WebStatement and the rights text', () => {
    const xmp = photoXmp(fixturePhotos()[1]);

    assert.match(xmp, new RegExp(`<xmpRights:WebStatement>${CC0}</xmpRights:WebStatement>`));
    assert.match(xmp, new RegExp(`Photo: Wilfredo Rodr\u00EDguez \\(Wilfredor\\)\\. CC0 1\\.0, ${CC0}\\. Cropped and resized\\.`));
    assert.match(xmp, /<dc:source>https:\/\/commons\.wikimedia\.org\/wiki\/File:Two\.jpg<\/dc:source>/);
  });
});

describe('bake.mjs --credits', () => {
  function checkouts(androidText, iosText = androidText) {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'gua-credits-'));
    roots.push(root);
    const android = path.join(root, 'android'), ios = path.join(root, 'ios');
    for (const [rel, text] of [[path.join(android, ANDROID_MANIFEST), androidText], [path.join(ios, IOS_MANIFEST), iosText]]) {
      fs.mkdirSync(path.dirname(rel), { recursive: true });
      fs.writeFileSync(rel, text);
    }
    const read = () => [fs.readFileSync(path.join(android, ANDROID_MANIFEST), 'utf8'), fs.readFileSync(path.join(ios, IOS_MANIFEST), 'utf8')];
    return { android, ios, read };
  }
  const bake = (...args) => spawnSync(process.execPath, [path.join(HERE, 'bake.mjs'), ...args], { encoding: 'utf8' });

  function staleText() {
    const manifest = JSON.parse(realManifestText());
    for (const entry of manifest.artworks.filter((e) => e.credit)) {
      entry.credit.author = `${entry.credit.author} (stale)`;
      if (entry.credit.licence_notice) {
        entry.credit.licence_url = 'https://example.org/old-terms.txt';
        delete entry.credit.licence_notice;
      }
    }
    return serialize(manifest);
  }

  it('updates only the credits in both manifests from photos.json', () => {
    const { android, ios, read } = checkouts(staleText());
    const r = bake('--credits', '--android', android, '--ios', ios);

    assert.equal(r.status, 0, r.stderr);
    assert.match(r.stdout, /Rewrote the credits of photo-/);
    assert.deepEqual(read(), [realManifestText(), realManifestText()]);
  });

  it('exits without writing when the two manifests differ', () => {
    const stale = staleText();
    const { android, ios, read } = checkouts(stale, stale.replace('"live": false', '"live": true'));
    const r = bake('--credits', '--android', android, '--ios', ios);

    assert.equal(r.status, 1);
    assert.match(r.stderr, /manifest\.json differs between the platforms/);
    assert.equal(read()[0], stale);
  });

  it('exits without writing when the manifest is not in the bake output format', () => {
    const compact = JSON.stringify(JSON.parse(staleText()));
    const { android, ios, read } = checkouts(compact);
    const r = bake('--credits', '--android', android, '--ios', ios);

    assert.equal(r.status, 1);
    assert.match(r.stderr, /does not match the output format of bake\.mjs/);
    assert.deepEqual(read(), [compact, compact]);
  });

  for (const extra of [['--photos', 'originals'], ['--only', 'aurora'], ['--png', 'out'], ['--images-only']]) {
    it(`rejects the ${extra[0]} option`, () => {
      const { android, ios } = checkouts(staleText());
      const r = bake('--credits', ...extra, '--android', android, '--ios', ios);

      assert.equal(r.status, 1);
      assert.match(r.stderr, /--credits cannot be combined with --photos, --only, --png or --images-only/);
    });
  }
});
