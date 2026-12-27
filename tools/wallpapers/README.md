# Chat wallpapers

`bake.mjs` turns the wallpapers picked in the Gua Wallpaper Lab, and the photo wallpapers in `photos.json`, into app assets for gua-android and gua-ios.

## What it writes

Into gua-android `libraries/matrixui/src/main/assets/wallpapers/` and gua-ios `ElementX/Resources/Wallpapers/`, with the same file names:

| File | What |
|---|---|
| `<id>-light.webp`, `<id>-dark.webp` | Every artwork in `artworks.json`, 1290x2796, WebP `-q 80 -m 6`, no grain. Live artworks get a still frame of their shader. |
| `<id>.msl` (iOS), `<id>.agsl` (Android) | Live artworks only, from `shaders/generate.mjs`, when that folder is present. |
| `<id>-plate-light.webp`, `<id>-plate-dark.webp` | Live artworks from `art/` only: the picture their shader samples, framed like the still. `files.plate_light` and `files.plate_dark` in the manifest. |
| `noise.webp` | 128x128 grey grain that tiles, lossless, for the apps to draw over the art. |
| `<id>.webp` | Every photo in `photos.json`, 1290x2796, WebP `-q 82 -m 6`, one file for light and dark, or `<id>-light.webp` and `<id>-dark.webp` for a photo with a `dark` part. Restricted ones go to the licensed asset store. See [Photo wallpapers](#photo-wallpapers). |
| `manifest.json` | Byte-identical on both platforms: per artwork `id`, `section`, `live`, `files`, `sha256`, `anchor`, `fallback_preset`, `bubble` and, for live ones, `still_time`; plus the noise tile and the generator version. `aliases` maps the ids of retired artworks to the ones shown in their place. Photo entries, right after Nature, also carry a `credit` (`author`, `text` when the photo has a `credit_text`, `licence`, `licence_url`, `licence_notice` when the photo has one, `source_url`, `modified`), a `credit_dark` of the same shape when the dark file is another photo, and restricted ones end with `"restricted": true`. Live artworks list both `files.msl` and `files.agsl`, but the `.msl` file ships only on iOS and the `.agsl` only on Android, so each platform checks only its own. |

It prints a size table and fails, writing nothing, if the art of either platform goes over 5 MB.

## Running it

From the gua-android checkout, with gua-ios next to it:

```sh
node tools/wallpapers/bake.mjs --android . --ios ../gua-ios \
  --playwright-core <node_modules>/playwright-core --cwebp /usr/local/bin/cwebp
```

- `--images-only` leaves the shader ports out of the run and the manifest, and warns about any `.msl` or `.agsl` files still in the asset folders: they must not be committed with that manifest. A full run writes them and lists them with their `sha256`.
- `--only <id,id> --png <dir>` renders a few artworks as PNG for review and writes nothing else.
- `--playwright-core` (or `PLAYWRIGHT_CORE`) points at any existing install with its cached Chromium; nothing is installed.
- The art bake keeps the photo entries of the manifest it replaces.

Pinned tools, so a re-bake is byte-identical: Node 22, playwright-core 1.54.2 with Chromium 139.0.7258.5 (WebGL on SwiftShader), cwebp 1.6.0. Another cwebp stops the bake; another Chromium only warns.

## Sources

- `lab/`: the Lab page's wallpaper modules, refined since they were copied. This is the source now: copying a script from the page again would undo the refinements.
- `art/`: artworks drawn after the Lab, one module each, loaded by `art.mjs`. A still has `render(ctx, w, h, { dark })`. A live one has `plate(ctx, w, h, { dark })`, the picture, and `frag`, a shader body that samples it with `plate(p)`.
- `artworks.json`: the picked artworks in gallery order. `id` is the wire id, `lab` the Lab id or `art` the module in `art/`, `option` the picked colour option, `anchor` the point of the image that stays on screen when it is cropped, `still_time` the shader time of a live still (the live view starts its clock there, see `shaders/README.md`).
- `aliases` in `artworks.json`: retired ids. Never remove one, since chats keep the id they were given. A retired artwork with no close match gets no alias, and those chats show its `fallback_preset`.
- `fallback_preset` is pinned once shipped. A new artwork without one gets the original-ten preset whose light fill is nearest in OKLab hue to the light image's mean colour, or graphite when that colour is too grey to have a hue (chroma under 0.005). Full OKLab distance would always pick the palest preset, since the presets share one lightness and most artworks are much paler. The bake prints a note if a pinned one is no longer the nearest.

## Where the bake differs from the Lab

`bake.mjs` patches the Lab modules as they load. With its flags off, a render at the Lab's preview size (794x1720) is what the modules draw on the Lab page.

- Grain: the Lab's film grain is left out, since lossy WebP smears it and the apps draw `noise.webp` at runtime. Nature scenes keep the slight lift their grain gives dark skies. Paper keeps its tooth (`lab_texture`), which is part of the paper and survives q80.
- Stars: Nature counts stars by the canvas's pixel area, so the bake counts them as the Lab's preview does.
- Crescent moons: the Lab cuts the shadow out of the whole canvas, which leaves a hole. The bake paints the sky through the shadow instead.
- Sea Sparks and Boreal (`lab_size`): Sea Sparks' daytime glints and Boreal's stars and snowflakes are sized in device pixels, so these are drawn at the Lab's preview size and scaled up.

## Photo wallpapers

The photo wallpapers are not under the AGPL. Each keeps its own licence, CC0 1.0 or CC BY 4.0, as listed in `THIRD_PARTY_NOTICES.md`; the legal code of both is in `licenses/`. Smiling Maned Wolf is the exception: its author licensed it to Gua alone, all rights reserved, on the terms in `licenses/LicenseRef-Gabriel-Bonfa-Photo.txt`, so it is a [restricted artwork](#licensed-artwork). Its credit has no licence URL: `licence_url` is null and `licence_notice` is `LicenseRef-Gabriel-Bonfa-Photo`, the notice each app bundles and opens in place of a web page. Originals never go in a repository.

```sh
node tools/wallpapers/bake.mjs --photos <originals> --android . --ios ../gua-ios --cwebp /usr/local/bin/cwebp \
  --licensed <licensed asset store>
```

- No browser is needed. `dwebp` and `webpmux` must sit next to `cwebp`, all three at 1.6.0.
- `<originals>/<id>/` holds exactly one file, the original, and the bake stops if its sha256 differs from `photos.json`.
- Each photo is cropped upright, after applying the JPEG's EXIF orientation, and resized to 1290x2796. A photo with an ICC profile is converted to sRGB (relative colorimetric, matrix/TRC profiles only) and the file keeps nothing else from the original: no profile, no EXIF, no GPS. An XMP packet adds `dc:creator`, `dc:rights` (opening with the `credit_text`, or "Photo: author" without one), `xmpRights:WebStatement` (the licence URL; a licence with no URL gets none, and no URL in `dc:rights`) and, when there is one, `dc:source`.
- Only the photo entries and `aliases` of `manifest.json` change; every art entry stays byte for byte. The bake fails, writing nothing, over 8 MB of photos per platform, restricted ones included.
- A photo with `"restricted": true` in `photos.json` is written once to `<store>/wallpapers/`, never to the app folders. `--licensed` defaults to `GUA_LICENSED_ASSETS_DIR`. The bake fails, writing nothing, if a restricted photo has no store to go to or its file is already in an app folder.
- In dark mode the apps dim a photo as much as a user's own photo at its default.

`photos.json` lists the photos in gallery order. `names` are the gallery names in each app language. `author`, `licence`, `licence_url` and `source_url` (null for a photo with no public page) form the credit, `licence_notice` names the notice the apps bundle for a licence with no URL (its `licence_url` is null), and `licence_note` says why a licence applies when the source page does not show it. `dark` gives a photo a second original for dark mode, with its own credit and crop; `original_id` is that original's folder. `credit_text` is for a licence that words the credit exactly: the apps show it as is in every language in place of the translated "Photo: author", and translate only the licence name after it. `original` is the sha256 and upright size of the original, `crop` a rectangle in its upright pixels. `anchor`, `bubble` and `fallback_preset` work as for the art; a new photo without `fallback_preset` gets one by the same hue rule, from the mean colour of its WebP.

To fetch the originals again (Wikimedia asks scripts for a descriptive User-Agent, so pass one with `-A`):

```sh
node -e 'for (const p of require("./tools/wallpapers/photos.json").photos) if (p.original_url) console.log(p.id, p.original_url)' |
  while read -r id url; do mkdir -p "originals/$id" && curl -fL -A '<tool name and contact>' -o "originals/$id/${url##*/}" "$url"; done
```

Photos with no `original_url` come from the photographer's own files and are not published. cwebp cannot read HEIC, so a HEIC original is converted to PNG first and `original` pins that PNG.

### Credit changes

A change to a credit only (`author`, `credit_text`, `licence`, `licence_url`, `licence_notice` or `source_url` in `photos.json`) does not need the originals:

```sh
node tools/wallpapers/bake.mjs --credits --android . --ios ../gua-ios
```

- It rewrites only the `credit` and `credit_dark` of each photo entry in both manifests; every other byte, the files and their `sha256` included, stays. It reads no original, runs no cwebp and needs no licensed store. Then copy the Android `manifest.json` to gua-web `res/img/gua/wallpapers/`, byte for byte.
- Like `--photos`, it needs the two manifests byte-identical and in the bake's format. It stops if `photos.json` no longer matches the baked files (a photo or a `dark` part added or removed, `restricted` changed): bake with `--photos` then.
- The XMP inside each file keeps the credit it was baked with until the photo is baked again with `--photos`. So today the five photos by Wilfredo Rodríguez (Wilfredor) still spell the name without the accent in their XMP, and Smiling Maned Wolf still carries its old repository licence URL.
- `node --test tools/wallpapers/bake.test.mjs` checks this mode and the photo XMP.

### Credit links

`check-links.mjs` checks the photo credits in `photos.json` and the Android `manifest.json`, then opens every credit link signed out. It needs Node 22 or later and no packages.

```sh
node tools/wallpapers/check-links.mjs             # static checks, then every link
node tools/wallpapers/check-links.mjs --offline   # static checks only
```

`--photos <file>` and `--manifest <file>` check other copies.

- Static checks, on every photo and its `dark` part in both files: `author` and `licence` are not empty; the two files agree on `author`, `licence`, `licence_url`, `licence_notice` and `source_url`; every `licence_url` and `source_url` is https on creativecommons.org, commons.wikimedia.org or nationalzoo.si.edu, and not on a code repository (github.com, gitlab.com, bitbucket.org, codeberg.org, or a `/blob/`, `/tree/` or `/raw/` path); "All rights reserved" has a `licence_notice` and a null `licence_url`.
- Online, each `licence_url` and `source_url` once, one request at a time, at least 1.5 s apart, with the User-Agent `Mozilla/5.0 (compatible; GuaWallpaperLinkCheck/1.0)` and no cookies. `original_url` is left out: it is the download the bake starts from, not a link the apps show. A link passes on a 200 from its own address; a redirect fails. A 429 or 503 is retried after its Retry-After, up to 60 s, three attempts in all.
- What each page must show, compared ignoring case, diacritics and HTML entities:

| Host | Licence | Author |
|---|---|---|
| creativecommons.org | In the `<title>`: "CC0 1.0 Universal" for CC0 1.0, "Attribution 4.0 International" for CC BY 4.0. The body does not count, since every deed's footer names CC BY 4.0. | Not checked: these are the licence deeds. |
| commons.wikimedia.org | "CC0 1.0" or "Attribution 4.0 International", from the file's licence template. The Commons footer says "CC0 License" without the version, so it does not match. | The full `author`, the part in parentheses or the part before a comma. Commons shows two Unsplash photographers under their Unsplash display name, which the script maps: "Ezra Jeffrey" for Ezra Jeffrey-Comeau, "I'm Priscilla" for Priscilla Du Preez. |
| nationalzoo.si.edu | "usage--cc0", the photo's CC0 usage badge. "Metadata Usage: CC0" on the same page is about the record text, so it does not count. | As for Commons. |

- A licence with no text listed for its host fails, so a new host or licence needs an entry in `LICENCE_MARKERS` first.
- Exit codes: 0 all good; 1 a check failed (static, status, redirect or page content); 2 only network failures (no answer in 30 s, DNS, a reset connection, or 429 or 5xx after the retries). It prints one line per link.
- `.github/workflows/wallpaper-links.yml` runs it on Linux every Monday, by hand, and on pull requests and pushes to develop that change `photos.json`, the Android manifest, the script or the workflow. Exit code 2 becomes a warning, so an unreachable site does not fail the run; exit code 1 fails it.
- `node --test tools/wallpapers/check-links.test.mjs` runs the static checks on the real files and on broken copies, and the online logic against a fake fetch. Gua CI runs it with the other `tools/wallpapers` tests.

## Licensed artwork

Artwork licensed to Gua for its official apps only is restricted: its name, credit and manifest entry stay public, but its file lives in the private repository `Gua-ra/gua-licensed-assets`, laid out as `wallpapers/<file>` with the exact bytes the manifest's `sha256` pins. Official builds, the two Play jobs of `publish-play.yml`, check that repository out to `.licensed-store` with a token from a GitHub App that can only read it, and run `node tools/licensed-assets/stage.mjs --require`, which copies each restricted file into `app/licensed-assets/wallpapers/` after checking its sha256. Only the gplay flavour packages that folder, and those jobs upload no artifact and save no Gradle cache.

Ordinary CI checks that this holds. `check-tree.mjs` fails if a tracked file has the name or the bytes of a restricted file, or sits in `.licensed-store/` or `app/licensed-assets/`. `check-apk.mjs` fails if the debug APKs it builds hold a restricted file, before they are uploaded.

A build without the store, such as F-Droid, a fork or a local build, needs nothing: the stage step is skipped, the artwork is left out of the gallery and the photo credits, and a chat themed with it shows its `fallback_preset`. To build with the store locally, set `GUA_LICENSED_ASSETS_DIR` to a checkout of it and run `node tools/licensed-assets/stage.mjs` before Gradle.

A new restricted artwork needs:

1. Its `photos.json` entry with `"restricted": true`, and a `licenses/LicenseRef-*.txt` if its terms are new.
2. The bake with `--licensed`, then its file committed to the private store.
3. Its catalog entry in each app as usual, with `isRestricted = true` on Android.
