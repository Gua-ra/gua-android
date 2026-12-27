#!/usr/bin/env node
/*
 * Copyright 2026 Gua
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * Please see LICENSE files in the repository root for full details.
 */

// Checks the photo credits in photos.json and the Android manifest.json, then opens every licence and source link
// signed out and checks its status, its address and that the page names the credit's licence and author. Usage: README.md.
//
//   node tools/wallpapers/check-links.mjs [--photos <file>] [--manifest <file>] [--offline]
//
// Exit codes: 0 all good, 1 a check failed, 2 only network failures (no answer, or 429/5xx after retries).

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
export const DEFAULT_PHOTOS = path.join(HERE, 'photos.json');
export const DEFAULT_MANIFEST = path.join(HERE, '..', '..', 'libraries/matrixui/src/main/assets/wallpapers/manifest.json');

const ALLOWED_HOSTS = ['creativecommons.org', 'commons.wikimedia.org', 'nationalzoo.si.edu'];
const REPOSITORY_HOSTS = ['github.com', 'githubusercontent.com', 'gitlab.com', 'bitbucket.org', 'codeberg.org'];
const REPOSITORY_PATH = /\/(blob|tree|raw)\//;
const ALL_RIGHTS_RESERVED = 'All rights reserved';
const COMPARED_FIELDS = ['author', 'licence', 'licence_url', 'licence_notice', 'source_url'];

export const USER_AGENT = 'Mozilla/5.0 (compatible; GuaWallpaperLinkCheck/1.0)';
export const PAUSE_MS = 1_500;
export const MAX_ATTEMPTS = 3;
const MAX_RETRY_AFTER_MS = 60_000;
const DEFAULT_RETRY_MS = 5_000;
const TIMEOUT_MS = 30_000;

// The text a page must show for each licence. Every creativecommons.org deed names CC BY 4.0 in its footer, so a deed
// must name its licence in the <title>. The Commons footer says "CC0 License" without "1.0", so "CC0 1.0" only matches a
// file's own licence. On nationalzoo.si.edu "usage--cc0" is the photo's usage badge; "Metadata Usage: CC0" there is
// about the record text, not the photo.
const LICENCE_MARKERS = {
  'creativecommons.org': { where: 'title', text: { 'CC0 1.0': 'CC0 1.0 Universal', 'CC BY 4.0': 'Attribution 4.0 International' } },
  'commons.wikimedia.org': { where: 'page', text: { 'CC0 1.0': 'CC0 1.0', 'CC BY 4.0': 'Attribution 4.0 International' } },
  'nationalzoo.si.edu': { where: 'page', text: { 'CC0 1.0': 'usage--cc0' } },
};

// Commons shows these Unsplash photos under the photographer's Unsplash display name.
const SOURCE_PAGE_NAMES = new Map([
  ['Ezra Jeffrey-Comeau', 'Ezra Jeffrey'],
  ['Priscilla Du Preez', "I'm Priscilla"],
]);

const photoVariants = (photo) => [
  { label: photo.id, credit: photo },
  ...(photo.dark ? [{ label: `${photo.id} (dark)`, credit: photo.dark }] : []),
];

const manifestPhotos = (manifest) => (manifest.artworks ?? []).filter((entry) => entry.section === 'photos' || entry.credit);

const entryVariants = (entry) => [
  { label: entry.id, credit: entry.credit ?? {} },
  ...(entry.credit_dark ? [{ label: `${entry.id} (dark)`, credit: entry.credit_dark }] : []),
];

function linkProblems(link) {
  let url;
  try {
    url = new URL(link);
  } catch {
    return ['is not a URL'];
  }
  const problems = [];
  if (url.protocol !== 'https:') problems.push('is not https');
  const host = url.hostname;
  const repositoryHost = REPOSITORY_HOSTS.some((h) => host === h || host.endsWith(`.${h}`));
  const repositoryPath = REPOSITORY_PATH.exec(url.pathname)?.[0];
  if (repositoryHost || repositoryPath) problems.push(`points to a code repository (${repositoryHost ? host : `path ${repositoryPath}`})`);
  if (!ALLOWED_HOSTS.includes(host)) problems.push(`is on ${host}, not on ${ALLOWED_HOSTS.join(', ')}`);
  return problems;
}

function creditProblems(where, credit) {
  const problems = [];
  for (const field of ['author', 'licence']) {
    if (typeof credit[field] !== 'string' || !credit[field].trim()) problems.push(`${where}: ${field} is missing or empty`);
  }
  for (const field of ['licence_url', 'source_url']) {
    const link = credit[field];
    if (link == null) continue;
    for (const problem of linkProblems(link)) problems.push(`${where}: ${field} ${link} ${problem}`);
  }
  if (credit.licence === ALL_RIGHTS_RESERVED) {
    if (!credit.licence_notice) problems.push(`${where}: "${ALL_RIGHTS_RESERVED}" has no licence_notice`);
    if (credit.licence_url != null) problems.push(`${where}: "${ALL_RIGHTS_RESERVED}" has a licence_url (${credit.licence_url}); it must be null`);
  }
  return problems;
}

export function staticProblems(photosJson, manifest, names = { photos: 'photos.json', manifest: 'manifest.json' }) {
  const problems = [];
  const photos = photosJson.photos ?? [];
  const entries = new Map(manifestPhotos(manifest).map((entry) => [entry.id, entry]));
  if (!photos.length) problems.push(`${names.photos}: no photos`);
  for (const photo of photos) {
    for (const { label, credit } of photoVariants(photo)) problems.push(...creditProblems(`${names.photos} ${label}`, credit));
  }
  for (const entry of entries.values()) {
    for (const { label, credit } of entryVariants(entry)) problems.push(...creditProblems(`${names.manifest} ${label}`, credit));
  }
  for (const photo of photos) {
    const entry = entries.get(photo.id);
    if (!entry) {
      problems.push(`${names.manifest}: no entry for ${photo.id}, which ${names.photos} lists`);
      continue;
    }
    if (Boolean(photo.dark) !== Boolean(entry.credit_dark)) {
      const has = (yes) => (yes ? 'has' : 'has no');
      problems.push(`${photo.id}: ${names.photos} ${has(photo.dark)} dark part, ${names.manifest} ${has(entry.credit_dark)} credit_dark`);
    }
    const pairs = [[photo.id, photo, entry.credit ?? {}]];
    if (photo.dark && entry.credit_dark) pairs.push([`${photo.id} (dark)`, photo.dark, entry.credit_dark]);
    for (const [label, ours, theirs] of pairs) {
      for (const field of COMPARED_FIELDS) {
        const a = ours[field] ?? null;
        const b = theirs[field] ?? null;
        if (a !== b) problems.push(`${label}: ${field} differs: ${names.photos} ${JSON.stringify(a)}, ${names.manifest} ${JSON.stringify(b)}`);
      }
    }
  }
  const ids = new Set(photos.map((photo) => photo.id));
  for (const id of entries.keys()) if (!ids.has(id)) problems.push(`${names.photos}: no photo ${id}, which ${names.manifest} lists`);
  return problems;
}

// Every licence_url and source_url once, with what its page must show. original_url is a download, not a credit link.
export function creditLinks(photosJson, manifest) {
  const links = new Map();
  const at = (url) => {
    if (!links.has(url)) links.set(url, { licences: new Set(), sources: new Map() });
    return links.get(url);
  };
  const add = (credit) => {
    if (typeof credit.licence_url === 'string') at(credit.licence_url).licences.add(credit.licence);
    if (typeof credit.source_url === 'string') {
      at(credit.source_url).sources.set(`${credit.author}\n${credit.licence}`, { author: credit.author, licence: credit.licence });
    }
  };
  for (const photo of photosJson.photos ?? []) photoVariants(photo).forEach(({ credit }) => add(credit));
  for (const entry of manifestPhotos(manifest)) entryVariants(entry).forEach(({ credit }) => add(credit));
  return links;
}

const codePoint = (n) => (n <= 0x10ffff ? String.fromCodePoint(n) : '');

function decodeEntities(text) {
  return text
    .replace(/&#(\d+);/g, (_, n) => codePoint(Number(n)))
    .replace(/&#x([0-9a-f]+);/gi, (_, n) => codePoint(parseInt(n, 16)))
    // The diacritic is dropped below anyway, so a named accented letter only needs its base letter.
    .replace(/&([a-z])(acute|grave|circ|tilde|uml|cedil|ring);/gi, '$1')
    .replace(/&(apos|rsquo|lsquo);/g, "'")
    .replace(/&quot;/g, '"')
    .replace(/&nbsp;/g, ' ')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&amp;/g, '&');
}

const normalizeText = (text) =>
  decodeEntities(text)
    .normalize('NFKD')
    .replace(/\p{M}/gu, '')
    .replace(/[\u2018\u2019\u02bc]/g, "'")
    .replace(/\s+/g, ' ')
    .toLowerCase();

function authorNames(author) {
  const names = [author];
  const inParentheses = /\(([^)]+)\)/.exec(author)?.[1];
  if (inParentheses) names.push(inParentheses);
  if (author.includes(',')) names.push(author.slice(0, author.indexOf(',')));
  if (SOURCE_PAGE_NAMES.has(author)) names.push(SOURCE_PAGE_NAMES.get(author));
  return names.map((name) => name.trim()).filter(Boolean);
}

const expectedLicences = ({ licences, sources }) => new Set([...licences, ...[...sources.values()].map((s) => s.licence)]);

function checkContent(host, html, expect) {
  const problems = [];
  const found = [];
  const markers = LICENCE_MARKERS[host];
  const page = normalizeText(html);
  const title = normalizeText(/<title[^>]*>([\s\S]*?)<\/title>/i.exec(html)?.[1] ?? '');
  for (const { author } of expect.sources.values()) {
    const name = authorNames(author).find((candidate) => page.includes(normalizeText(candidate)));
    if (name) found.push(`"${name}"`);
    else problems.push(`page does not name ${author}`);
  }
  for (const licence of expectedLicences(expect)) {
    const marker = markers?.text[licence];
    const inTitle = markers?.where === 'title';
    if (!marker) problems.push(`no marker for ${licence} on ${host}`);
    else if ((inTitle ? title : page).includes(normalizeText(marker))) found.push(`"${marker}"${inTitle ? ' in title' : ''}`);
    else problems.push(`${markers.where} does not show "${marker}" (${licence})`);
  }
  return { problems, found };
}

function retryDelay(header) {
  if (header == null) return DEFAULT_RETRY_MS;
  if (/^\s*\d+\s*$/.test(header)) return Number(header) * 1000;
  const at = Date.parse(header);
  return Number.isNaN(at) ? DEFAULT_RETRY_MS : Math.max(0, at - Date.now());
}

function describeError(error) {
  if (error?.name === 'TimeoutError' || error?.name === 'AbortError') return `no answer in ${TIMEOUT_MS / 1000} s`;
  return [error?.cause?.code, error?.cause?.message ?? error?.message].filter(Boolean).join(' ') || String(error);
}

function discard(response) {
  response.body?.cancel?.().catch(() => {});
}

// One request at a time: every request after the first waits at least PAUSE_MS, a retry as long as Retry-After asks.
function pacer(sleep) {
  let started = false;
  return async (ms = PAUSE_MS) => {
    if (started) await sleep(Math.max(ms, PAUSE_MS));
    started = true;
  };
}

async function fetchPolitely(url, { fetch, pace }) {
  let wait = PAUSE_MS;
  for (let attempt = 1; ; attempt++) {
    await pace(wait);
    let response;
    try {
      response = await fetch(url, {
        redirect: 'manual',
        headers: { 'user-agent': USER_AGENT, accept: 'text/html', 'accept-language': 'en' },
        signal: AbortSignal.timeout(TIMEOUT_MS),
      });
    } catch (error) {
      return { network: describeError(error) };
    }
    if ((response.status === 429 || response.status === 503) && attempt < MAX_ATTEMPTS) {
      discard(response);
      wait = retryDelay(response.headers.get('retry-after'));
      if (wait > MAX_RETRY_AFTER_MS) {
        return { network: `${response.status}, Retry-After asks for ${Math.round(wait / 1000)} s, over ${MAX_RETRY_AFTER_MS / 1000} s` };
      }
      continue;
    }
    return { response, attempts: attempt };
  }
}

async function checkLink(url, expect, deps) {
  let parsed;
  try {
    parsed = new URL(url);
  } catch {
    return { result: 'fail', detail: 'not a URL, not opened' };
  }
  if (parsed.protocol !== 'https:') return { result: 'fail', detail: 'not https, not opened' };
  const { response, attempts, network } = await fetchPolitely(parsed.href, deps);
  if (network) return { result: 'network', detail: network };
  const status = response.status;
  if (status >= 300 && status < 400) {
    discard(response);
    return { result: 'fail', detail: `${status} redirect to ${response.headers.get('location') ?? '(no Location)'}` };
  }
  if (status === 429 || status >= 500) {
    discard(response);
    return { result: 'network', detail: `${status} after ${attempts} attempts` };
  }
  if (status !== 200) {
    discard(response);
    return { result: 'fail', detail: `${status}, expected 200` };
  }
  if (response.url !== parsed.href) {
    discard(response);
    return { result: 'fail', detail: `answered from ${response.url || '(no address)'}` };
  }
  let html;
  try {
    html = await response.text();
  } catch (error) {
    return { result: 'network', detail: describeError(error) };
  }
  const { problems, found } = checkContent(parsed.hostname, html, expect);
  if (problems.length) return { result: 'fail', detail: `200, ${problems.join('; ')}` };
  return { result: 'ok', detail: `200, found ${found.join(', ')}` };
}

const LABELS = { ok: 'ok', fail: 'FAIL', network: 'NETWORK' };
const defaultSleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

export async function run({ photos, manifest, names, offline }, { fetch = globalThis.fetch, sleep = defaultSleep, log = console.log } = {}) {
  const problems = staticProblems(photos, manifest, names);
  for (const problem of problems) log(`FAIL    static: ${problem}`);
  log(problems.length ? `static checks: ${problems.length} failed` : 'static checks: ok');
  if (offline) return problems.length ? 1 : 0;

  const counts = { ok: 0, fail: 0, network: 0 };
  const deps = { fetch, pace: pacer(sleep) };
  for (const [url, expect] of creditLinks(photos, manifest)) {
    const { result, detail } = await checkLink(url, expect, deps);
    counts[result]++;
    log(`${LABELS[result].padEnd(7)} ${url}  ${detail}`);
  }
  log(`links: ${counts.ok} ok, ${counts.fail} failed, ${counts.network} unreachable`);
  if (problems.length || counts.fail) return 1;
  return counts.network ? 2 : 0;
}

function parseArgs(argv) {
  const args = { photos: DEFAULT_PHOTOS, manifest: DEFAULT_MANIFEST, offline: false };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--offline') args.offline = true;
    else if ((arg === '--photos' || arg === '--manifest') && argv[i + 1]) args[arg.slice(2)] = path.resolve(argv[++i]);
    else throw new Error(`Unknown argument ${arg}. Usage: check-links.mjs [--photos <file>] [--manifest <file>] [--offline]`);
  }
  return args;
}

export async function main(argv, deps) {
  const args = parseArgs(argv);
  const read = (file) => JSON.parse(fs.readFileSync(file, 'utf8'));
  const names = { photos: path.basename(args.photos), manifest: path.basename(args.manifest) };
  return run({ photos: read(args.photos), manifest: read(args.manifest), names, offline: args.offline }, deps);
}

if (process.argv[1] && import.meta.url === pathToFileURL(fs.realpathSync(process.argv[1])).href) {
  main(process.argv.slice(2)).then(
    (code) => {
      process.exitCode = code;
    },
    (error) => {
      console.error(error.stack || String(error));
      process.exitCode = 1;
    },
  );
}
