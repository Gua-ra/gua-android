# Chat wallpapers

`bake.mjs` renders the wallpapers of gua-android and gua-ios. It writes them to `libraries/matrixui/src/main/assets/wallpapers/` in gua-android and to `ElementX/Resources/Wallpapers/` in gua-ios.

## Output

| File | Content |
|---|---|
| `<id>-light.webp`, `<id>-dark.webp` | Artworks of `artworks.json`, 1290x2796. Live artworks get a still frame of their shader. |
| `<id>.msl`, `<id>.agsl` | Shaders for iOS and Android, from `shaders/generate.mjs` |
| `noise.webp` | Grain tile that the apps draw over the artworks |
| `manifest.json` | Catalogue with the sha256 of each file. It must be identical in both repositories. |

The limit is 5 MB per platform. The bake stops before writing when it is exceeded.

## Bake the artworks

```sh
node tools/wallpapers/bake.mjs --android . --ios ../gua-ios \
  --playwright-core <node_modules>/playwright-core --cwebp /usr/local/bin/cwebp
```

- `--only <id,id> --png <dir>` renders the selected artworks as PNG files for review and does not update the repositories.
- `--images-only` skips shader generation and omits the shaders from the manifest. Do not commit this manifest together with shader files.

Use Node 22, playwright-core 1.54.2 with Chromium 139.0.7258.5, and cwebp 1.6.0. The script rejects other cwebp versions. Other Node or Chromium versions only trigger a warning, but can change the output.

## Sources

- `artworks.json` lists the wallpapers in gallery order.
    - `id` is stored in chats and must not change after release.
    - `fallback_preset` is shown by versions without the wallpaper and must not change after release.
    - `anchor` is the point that stays visible when the image is cropped.
    - `still_time` is the shader time of a live artwork's still.
- `lab/` contains the modules of the Gua Wallpaper Lab, with later changes. Do not overwrite them with a copy from the Lab page.

The bake removes the Lab's grain except for artworks with `lab_texture`, where it is part of the image. Artworks with `lab_size` are drawn at the size of the Lab's preview and scaled up, because their stars, glints and snow are sized in device pixels.
