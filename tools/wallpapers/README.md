# Chat wallpapers

`bake.mjs` renders the chat wallpapers for all Gua clients. It writes them to `libraries/matrixui/src/main/assets/wallpapers/` in gua-android and `ElementX/Resources/Wallpapers/` in gua-ios. gua-web uses copies of the images and the manifest in `res/img/gua/wallpapers/`.

## Output

| File | Content |
|---|---|
| `<id>-light.webp`, `<id>-dark.webp` | Artworks of `artworks.json`, 1290x2796. Live artworks get a still frame of their shader. |
| `<id>.webp` | Photos of `photos.json`, 1290x2796. Photos with a `dark` part have a light and a dark file. |
| `<id>.msl`, `<id>.agsl` | Shaders for iOS and Android, from `shaders/generate.mjs` |
| `noise.webp` | Grain tile that the apps draw over the artworks |
| `manifest.json` | Catalogue with the sha256 of each file. It must be identical in the three repositories. |

Each platform has a size limit of 5 MB for artworks and 8 MB for photos. If a limit is exceeded, the script fails before it updates either repository.

## Bake the artworks

```sh
node tools/wallpapers/bake.mjs --android . --ios ../gua-ios \
  --playwright-core <node_modules>/playwright-core --cwebp /usr/local/bin/cwebp
```

- `--only <id,id> --png <dir>` renders the selected artworks as PNG files for review and does not update the repositories.
- `--images-only` skips shader generation and omits the shaders from the manifest. Do not commit this manifest together with shader files.

Use Node 22, playwright-core 1.54.2 with Chromium 139.0.7258.5, and cwebp 1.6.0. The script rejects other cwebp versions. Other Node or Chromium versions only trigger a warning, but can change the output.

## Bake the photos

```sh
node tools/wallpapers/bake.mjs --photos <originals> --android . --ios ../gua-ios \
  --cwebp /usr/local/bin/cwebp --licensed <licensed asset store>
```

- Store each original as the only file in `<originals>/<id>/`, or in `<originals>/<original_id>/` for a `dark` entry. Its SHA-256 checksum must match `photos.json`. Do not commit originals.
- `dwebp` and `webpmux` 1.6.0 must be in the same directory as `cwebp`.
- Photos are cropped, resized and converted to sRGB. EXIF, GPS and ICC data are removed, and an XMP packet records the author, license and source.
- `cwebp` does not support HEIC. Convert HEIC originals to PNG first.

To download the public originals:

```sh
node -e 'for (const p of require("./tools/wallpapers/photos.json").photos) if (p.original_url) console.log(p.id, p.original_url)' |
  while read -r id url; do mkdir -p "originals/$id" && curl -fL -A '<tool name and contact>' -o "originals/$id/${url##*/}" "$url"; done
```

The command skips the originals of `dark` entries. Download each one from `dark.original_url` to `originals/<original_id>/`. Photos without an `original_url` were supplied by the photographer, and their originals are not public.

## Sources

- `artworks.json` and `photos.json` list the wallpapers in gallery order.
    - `id` is stored in chats and must not change after release.
    - `fallback_preset` is shown by versions without the wallpaper and must not change after release.
    - `anchor` is the point that stays visible when the image is cropped.
    - `still_time` is the shader time of a live artwork's still.
    - `credit_text` is a credit line prescribed by the licence. The apps show it in every language.
- `lab/` contains the modules of the Gua Wallpaper Lab, with later changes. Do not overwrite them with a copy from the Lab page.

`bake.mjs` omits the grain from the rendered images, except for artworks with `lab_texture`, where the grain is part of the design. Artworks with `lab_size` are rendered at the size of the Lab preview and then upscaled, because their stars, glints and snow are sized in device pixels.

## Licenses

The photos are not covered by the AGPL. `THIRD_PARTY_NOTICES.md` lists their licenses, and `licenses/` contains the license texts.

Artworks with `"restricted": true` are licensed only for Gua's official apps. Their files are stored in the private repository `Gua-ra/gua-licensed-assets`. Their names and credits are public.

- The Play jobs in `publish-play.yml` check out the private repository and run `tools/licensed-assets/stage.mjs --require`, which copies the files to `app/licensed-assets/`. Only the gplay flavor packages them. These jobs must not upload artifacts or save the Gradle cache, because both are public.
- Builds without the restricted files omit these artworks from the gallery and render their `fallback_preset` in chats that use them.
- To include the files in a local build, set `GUA_LICENSED_ASSETS_DIR` to a checkout of the private repository and run `node tools/licensed-assets/stage.mjs`.
- CI fails if a restricted file is committed or included in a public APK.

To add a restricted artwork, mark it in `photos.json`, bake with `--licensed`, commit the file to the private store and set `isRestricted` in each app's catalogue. New licence terms also need a `licenses/LicenseRef-*.txt`.
