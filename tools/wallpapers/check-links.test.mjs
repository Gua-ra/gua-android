/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Checks check-links.mjs: the static credit checks on the real photos.json and manifest.json and on broken copies,
// and the online checks against a fake fetch. Nothing here opens the network.
//
//   node --test tools/wallpapers/check-links.test.mjs

import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { after, describe, it } from 'node:test';
import {
  DEFAULT_MANIFEST,
  DEFAULT_PHOTOS,
  MAX_ATTEMPTS,
  PAUSE_MS,
  USER_AGENT,
  creditLinks,
  main,
  run,
  staticProblems,
} from './check-links.mjs';

const SMILING = 'photo-maned-wolf-smiling';
const OLD_LICENCE_URL = 'https://github.com/Gua-ra/gua-android/blob/develop/tools/wallpapers/licenses/LicenseRef-Gabriel-Bonfa-Photo.txt';
const CC0_URL = 'https://creativecommons.org/publicdomain/zero/1.0/';
const CC_BY_URL = 'https://creativecommons.org/licenses/by/4.0/';
const SOURCE_URL = 'https://commons.wikimedia.org/wiki/File:Ice_on_a_branch_in_Quebec_City.jpg';
const CC0_DEED = '<html><head><title>Deed - CC0 1.0 Universal - Creative Commons</title></head>'
  + '<body><h1>CC0 1.0 Universal</h1><footer>Creative Commons Attribution 4.0 International license</footer></body></html>';
const CC_BY_DEED = '<html><head><title>Deed - Attribution 4.0 International - Creative Commons</title></head><body></body></html>';
const SOURCE_PAGE = '<html><head><title>File:Ice</title></head><body><bdi>Wilfredo Rodr&iacute;guez (Wilfredor)</bdi>'
  + '<a href="https://creativecommons.org/publicdomain/zero/1.0/deed.en">CC0 1.0 Universal Public Domain Dedication</a></body></html>';
const roots = [];
after(() => roots.forEach((root) => fs.rmSync(root, { recursive: true, force: true })));

const readJson = (file) => JSON.parse(fs.readFileSync(file, 'utf8'));
const realData = () => ({ photos: readJson(DEFAULT_PHOTOS), manifest: readJson(DEFAULT_MANIFEST) });

// The Smiling Maned Wolf credit as it shipped before the bundled notice: a licence_url into this repository, no notice.
function withOldSmilingCredit({ photos, manifest }) {
  for (const credit of [photos.photos.find((p) => p.id === SMILING), manifest.artworks.find((a) => a.id === SMILING).credit]) {
    credit.licence_url = OLD_LICENCE_URL;
    delete credit.licence_notice;
  }
  return { photos, manifest };
}

function onePhoto(credit = {}) {
  const full = { author: 'Wilfredo Rodríguez (Wilfredor)', licence: 'CC0 1.0', licence_url: CC0_URL, source_url: SOURCE_URL, ...credit };
  return {
    photos: { photos: [{ id: 'photo-quebec-ice', ...full }] },
    manifest: { artworks: [{ id: 'photo-quebec-ice', section: 'photos', credit: { ...full, modified: 'cropped and resized' } }] },
  };
}

// Answers each URL from a list of replies, one per request, and records every call.
function fakeFetch(routes) {
  const calls = [];
  let active = 0;
  let maxActive = 0;
  const fetch = async (url, options) => {
    calls.push({ url, options });
    active++;
    maxActive = Math.max(maxActive, active);
    await new Promise((resolve) => setImmediate(resolve));
    active--;
    const route = routes[url];
    const reply = typeof route === 'function' ? route(url) : Array.isArray(route) ? route.shift() : route;
    if (!reply) throw new Error(`unexpected request to ${url}`);
    if (reply instanceof Error) throw reply;
    return {
      status: reply.status ?? 200,
      url: reply.url ?? url,
      headers: new Headers(reply.headers ?? {}),
      body: null,
      text: async () => reply.body ?? '',
    };
  };
  return { fetch, calls, maxActive: () => maxActive };
}

async function runOnline(data, routes) {
  const lines = [];
  const sleeps = [];
  const fake = fakeFetch(routes);
  const code = await run({ ...data, names: { photos: 'photos.json', manifest: 'manifest.json' }, offline: false }, {
    fetch: fake.fetch,
    sleep: async (ms) => sleeps.push(ms),
    log: (line) => lines.push(line),
  });
  return { code, lines, sleeps, calls: fake.calls, maxActive: fake.maxActive() };
}

const lineFor = (lines, url) => lines.find((line) => !line.includes(' static: ') && line.includes(` ${url} `));

describe('static checks', () => {
  it('pass on photos.json and the Android manifest', () => {
    const { photos, manifest } = realData();
    assert.deepEqual(staticProblems(photos, manifest), []);
  });

  it('fail on the old Smiling Maned Wolf credit, naming the github.com link and the missing notice', () => {
    const { photos, manifest } = withOldSmilingCredit(realData());
    const problems = staticProblems(photos, manifest);
    for (const file of ['photos.json', 'manifest.json']) {
      const own = problems.filter((p) => p.startsWith(`${file} ${SMILING}:`));
      assert.ok(own.some((p) => p.includes(OLD_LICENCE_URL) && p.includes('code repository (github.com)')), own.join('\n'));
      assert.ok(own.some((p) => p.includes(OLD_LICENCE_URL) && p.includes('is on github.com')), own.join('\n'));
      assert.ok(own.some((p) => p.includes('"All rights reserved" has no licence_notice')), own.join('\n'));
      assert.ok(own.some((p) => p.includes('"All rights reserved" has a licence_url')), own.join('\n'));
    }
  });

  it('reject an http link', () => {
    const { photos, manifest } = onePhoto({ licence_url: 'http://creativecommons.org/publicdomain/zero/1.0/' });
    const problems = staticProblems(photos, manifest);
    assert.ok(problems.some((p) => /licence_url http:\/\/creativecommons\.org\S* is not https/.test(p)), problems.join('\n'));
  });

  it('reject a host off the list and a repository host', () => {
    for (const [link, expected] of [
      ['https://example.org/photo', /is on example\.org, not on creativecommons\.org/],
      ['https://www.flickr.com/photos/x/1', /is on www\.flickr\.com/],
      ['https://gitlab.com/gua/photos/-/raw/main/licence.txt', /code repository \(gitlab\.com\)/],
      ['https://raw.githubusercontent.com/Gua-ra/x/main/l.txt', /code repository \(raw\.githubusercontent\.com\)/],
    ]) {
      const { photos, manifest } = onePhoto({ source_url: link });
      const problems = staticProblems(photos, manifest);
      assert.ok(problems.some((p) => p.includes(`source_url ${link}`) && expected.test(p)), `${link}:\n${problems.join('\n')}`);
    }
  });

  it('reject a missing or empty author or licence, also on a dark part', () => {
    const empty = onePhoto({ author: '  ' });
    assert.ok(staticProblems(empty.photos, empty.manifest).some((p) => p === 'photos.json photo-quebec-ice: author is missing or empty'));
    assert.ok(staticProblems(empty.photos, empty.manifest).some((p) => p === 'manifest.json photo-quebec-ice: author is missing or empty'));

    const { photos, manifest } = realData();
    delete photos.photos.find((p) => p.dark).dark.licence;
    delete manifest.artworks.find((a) => a.credit_dark).credit_dark.author;
    const problems = staticProblems(photos, manifest);
    assert.ok(problems.some((p) => /^photos\.json \S+ \(dark\): licence is missing or empty$/.test(p)), problems.join('\n'));
    assert.ok(problems.some((p) => /^manifest\.json \S+ \(dark\): author is missing or empty$/.test(p)), problems.join('\n'));
  });

  it('reject credits that differ between photos.json and the manifest', () => {
    const { photos, manifest } = onePhoto();
    manifest.artworks[0].credit.author = 'Wilfredo Rodriguez (Wilfredor)';
    manifest.artworks[0].credit.licence_notice = 'LicenseRef-Other';
    const problems = staticProblems(photos, manifest);
    assert.ok(problems.includes(
      'photo-quebec-ice: author differs: photos.json "Wilfredo Rodríguez (Wilfredor)", manifest.json "Wilfredo Rodriguez (Wilfredor)"',
    ));
    assert.ok(problems.includes('photo-quebec-ice: licence_notice differs: photos.json null, manifest.json "LicenseRef-Other"'));
  });

  it('reject a photo listed on one side only', () => {
    const { photos, manifest } = onePhoto();
    manifest.artworks[0].id = 'photo-other';
    const problems = staticProblems(photos, manifest);
    assert.ok(problems.includes('manifest.json: no entry for photo-quebec-ice, which photos.json lists'));
    assert.ok(problems.includes('photos.json: no photo photo-other, which manifest.json lists'));
  });

  it('reject "All rights reserved" with a licence URL even on an allowed host', () => {
    const { photos, manifest } = onePhoto({ licence: 'All rights reserved', licence_notice: 'LicenseRef-Gabriel-Bonfa-Photo' });
    const problems = staticProblems(photos, manifest);
    assert.ok(problems.some((p) => p.includes(`"All rights reserved" has a licence_url (${CC0_URL})`)), problems.join('\n'));
    assert.ok(!problems.some((p) => p.includes('no licence_notice')), problems.join('\n'));
  });

  it('collect each licence and source link once and leave original_url out', () => {
    const { photos, manifest } = realData();
    const links = creditLinks(photos, manifest);
    const expected = new Set(photos.photos.flatMap((p) => [p, p.dark]).filter(Boolean).flatMap((v) => [v.licence_url, v.source_url]).filter(Boolean));
    assert.deepEqual(new Set(links.keys()), expected);
    assert.deepEqual(links.get(CC0_URL).licences, new Set(['CC0 1.0']));
    assert.ok(![...links.keys()].some((url) => /upload\.wikimedia\.org|ids\.si\.edu/.test(url)));
  });

  it('exit 1 from the command line on broken files and 0 on good ones, with --offline', async () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'gua-check-links-'));
    roots.push(root);
    const write = (name, data) => {
      fs.writeFileSync(path.join(root, name), JSON.stringify(data));
      return path.join(root, name);
    };
    const broken = withOldSmilingCredit(realData());
    const args = (data) => ['--offline', '--photos', write('photos.json', data.photos), '--manifest', write('manifest.json', data.manifest)];
    const lines = [];
    assert.equal(await main(args(broken), { log: (line) => lines.push(line) }), 1);
    assert.ok(lines.some((line) => line.startsWith('FAIL    static: photos.json photo-maned-wolf-smiling:') && line.includes('github.com')));
    assert.equal(await main(args(realData()), { log: () => {} }), 0);
    await assert.rejects(main(['--photo', 'x'], { log: () => {} }), /Unknown argument --photo/);
  });
});

describe('online checks with a fake fetch', () => {
  it('pass when the deed and the source page show the licence and author, one request at a time with a pause', async () => {
    const result = await runOnline(onePhoto(), { [CC0_URL]: { body: CC0_DEED }, [SOURCE_URL]: { body: SOURCE_PAGE } });
    assert.equal(result.code, 0, result.lines.join('\n'));
    assert.equal(result.calls.length, 2);
    assert.equal(result.maxActive, 1);
    assert.deepEqual(result.sleeps, [PAUSE_MS]);
    for (const { options } of result.calls) {
      assert.equal(options.redirect, 'manual');
      assert.equal(options.headers['user-agent'], USER_AGENT);
      assert.deepEqual(Object.keys(options.headers).sort(), ['accept', 'accept-language', 'user-agent']);
    }
    assert.equal(lineFor(result.lines, CC0_URL), `ok      ${CC0_URL}  200, found "CC0 1.0 Universal" in title`);
    assert.equal(lineFor(result.lines, SOURCE_URL), `ok      ${SOURCE_URL}  200, found "Wilfredo Rodríguez (Wilfredor)", "CC0 1.0"`);
  });

  it('fail on a redirect, a 404 and an answer from another address', async () => {
    const deedEn = `${CC0_URL}deed.en`;
    for (const [reply, expected] of [
      [{ status: 301, headers: { location: deedEn } }, `301 redirect to ${deedEn}`],
      [{ status: 404 }, '404, expected 200'],
      [{ url: deedEn, body: CC0_DEED }, `answered from ${deedEn}`],
    ]) {
      const result = await runOnline(onePhoto(), { [CC0_URL]: reply, [SOURCE_URL]: { body: SOURCE_PAGE } });
      assert.equal(result.code, 1, result.lines.join('\n'));
      assert.equal(lineFor(result.lines, CC0_URL), `FAIL    ${CC0_URL}  ${expected}`);
    }
  });

  it('report the old github.com licence link failing', async () => {
    const data = withOldSmilingCredit(realData());
    const everyMarker = '<title>CC0 1.0 Universal Attribution 4.0 International</title>CC0 1.0 usage--cc0 '
      + data.photos.photos.flatMap((p) => [p.author, p.dark?.author]).filter(Boolean).join(' ');
    const routes = new Proxy({}, { get: (_, url) => (url === OLD_LICENCE_URL ? { status: 404 } : { body: everyMarker }) });
    const result = await runOnline(data, routes);
    assert.equal(result.code, 1);
    assert.match(lineFor(result.lines, OLD_LICENCE_URL), /^FAIL {4}\S+ {2}404, expected 200$/);
    assert.equal(result.lines.filter((line) => line.startsWith('FAIL ') && !line.includes('static:')).length, 1, result.lines.join('\n'));
    assert.ok(result.calls.every(({ url }) => !/upload\.wikimedia\.org|ids\.si\.edu/.test(url)));
    assert.ok(result.sleeps.length === result.calls.length - 1 && result.sleeps.every((ms) => ms >= PAUSE_MS));
  });

  it('retry a 429 after Retry-After and a 503 after a default wait', async () => {
    const result = await runOnline(onePhoto(), {
      [CC0_URL]: [{ status: 429, headers: { 'retry-after': '7' } }, { body: CC0_DEED }],
      [SOURCE_URL]: [{ status: 503 }, { body: SOURCE_PAGE }],
    });
    assert.equal(result.code, 0, result.lines.join('\n'));
    assert.equal(result.calls.length, 4);
    assert.deepEqual(result.sleeps, [7000, PAUSE_MS, 5000]);
  });

  it('give up after three attempts or a Retry-After over 60 s, as a network failure', async () => {
    const tooLong = await runOnline(onePhoto(), {
      [CC0_URL]: [{ status: 429, headers: { 'retry-after': '120' } }],
      [SOURCE_URL]: { body: SOURCE_PAGE },
    });
    assert.equal(tooLong.code, 2, tooLong.lines.join('\n'));
    assert.match(lineFor(tooLong.lines, CC0_URL), /^NETWORK .*Retry-After asks for 120 s, over 60 s/);
    assert.equal(tooLong.calls.filter(({ url }) => url === CC0_URL).length, 1);

    const busy = await runOnline(onePhoto(), {
      [CC0_URL]: () => ({ status: 503, headers: { 'retry-after': '1' } }),
      [SOURCE_URL]: { body: SOURCE_PAGE },
    });
    assert.equal(busy.code, 2, busy.lines.join('\n'));
    assert.equal(busy.calls.filter(({ url }) => url === CC0_URL).length, MAX_ATTEMPTS);
    assert.match(lineFor(busy.lines, CC0_URL), /^NETWORK .*503 after 3 attempts$/);
  });

  it('exit 2 when a server does not answer, and 1 when a check also fails', async () => {
    const dns = Object.assign(new TypeError('fetch failed'), { cause: Object.assign(new Error('getaddrinfo ENOTFOUND'), { code: 'ENOTFOUND' }) });
    const timeout = new DOMException('The operation was aborted due to timeout', 'TimeoutError');
    const down = await runOnline(onePhoto(), { [CC0_URL]: dns, [SOURCE_URL]: timeout });
    assert.equal(down.code, 2, down.lines.join('\n'));
    assert.match(lineFor(down.lines, CC0_URL), /^NETWORK .*ENOTFOUND/);
    assert.match(lineFor(down.lines, SOURCE_URL), /^NETWORK .*no answer in 30 s/);
    assert.equal(down.lines.at(-1), 'links: 0 ok, 0 failed, 2 unreachable');

    const mixed = await runOnline(onePhoto(), { [CC0_URL]: dns, [SOURCE_URL]: { status: 410 } });
    assert.equal(mixed.code, 1, mixed.lines.join('\n'));
  });

  it('require the author on the source page, ignoring diacritics, case and entities', async () => {
    const page = (text) => ({ body: `<p>${text}</p><p>CC0 1.0 Universal Public Domain Dedication</p>` });
    const cases = [
      ['Wilfredo Rodríguez (Wilfredor)', 'WILFREDO RODRIGUEZ (wilfredor)', 0],
      ['Wilfredo Rodríguez (Wilfredor)', 'User:Wilfredor', 0],
      ['Wilfredo Rodríguez (Wilfredor)', 'Wilfredo Rodr&#237;guez', 1],
      ['Gil Myers, Smithsonian\'s National Zoo', 'Photo: Gil Myers', 0],
      ['Priscilla Du Preez', 'I&#039;m Priscilla', 0],
      ['Ezra Jeffrey-Comeau', 'Ezra Jeffrey <a>emcomeau</a>', 0],
      ['Thyrome', 'Themium', 1],
    ];
    for (const [author, text, expected] of cases) {
      const result = await runOnline(onePhoto({ author }), { [CC0_URL]: { body: CC0_DEED }, [SOURCE_URL]: page(text) });
      assert.equal(result.code, expected, `${author} on "${text}":\n${result.lines.join('\n')}`);
      if (expected) assert.match(lineFor(result.lines, SOURCE_URL), new RegExp(`page does not name ${author.replace(/[()]/g, '\\$&')}`));
    }
  });

  it('require the licence: a deed in its title, Commons and the National Zoo in the page', async () => {
    const byOnCc0Deed = await runOnline(onePhoto({ licence: 'CC BY 4.0', licence_url: CC0_URL, source_url: null }), { [CC0_URL]: { body: CC0_DEED } });
    assert.equal(byOnCc0Deed.code, 1, 'the CC0 deed footer names Attribution 4.0 International, but its title does not');
    assert.match(lineFor(byOnCc0Deed.lines, CC0_URL), /title does not show "Attribution 4\.0 International" \(CC BY 4\.0\)/);

    const by = await runOnline(onePhoto({ licence: 'CC BY 4.0', licence_url: CC_BY_URL, source_url: null }), { [CC_BY_URL]: { body: CC_BY_DEED } });
    assert.equal(by.code, 0, by.lines.join('\n'));

    const commonsFooterOnly = '<p>Wilfredor</p><footer>Creative Commons CC0 License</footer>';
    const noLicence = await runOnline(onePhoto(), { [CC0_URL]: { body: CC0_DEED }, [SOURCE_URL]: { body: commonsFooterOnly } });
    assert.equal(noLicence.code, 1);
    assert.match(lineFor(noLicence.lines, SOURCE_URL), /page does not show "CC0 1\.0" \(CC0 1\.0\)/);

    const zooUrl = 'https://nationalzoo.si.edu/object/nzp_NZP-20160729-011GM';
    const zooPhoto = onePhoto({ author: "Gil Myers, Smithsonian's National Zoo", source_url: zooUrl });
    const zoo = (body) => runOnline(zooPhoto, { [CC0_URL]: { body: CC0_DEED }, [zooUrl]: { body } });
    const credit = '<dd>Gil Myers, Smithsonian&#039;s National Zoo</dd>';
    assert.equal((await zoo(`${credit}<dt>Metadata Usage</dt><dd>CC0</dd><span class="usage--cc0">CC0</span>`)).code, 0);
    assert.equal((await zoo(`${credit}<dt>Metadata Usage</dt><dd>CC0</dd>`)).code, 1);
  });

  it('never open a link that is not https', async () => {
    const result = await runOnline(onePhoto({ source_url: 'http://commons.wikimedia.org/wiki/File:X.jpg' }), { [CC0_URL]: { body: CC0_DEED } });
    assert.equal(result.code, 1);
    assert.match(lineFor(result.lines, 'http://commons.wikimedia.org/wiki/File:X.jpg'), /^FAIL .*not https, not opened$/);
    assert.deepEqual(result.calls.map(({ url }) => url), [CC0_URL]);
  });
});
