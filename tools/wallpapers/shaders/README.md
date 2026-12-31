# Live wallpaper shaders

The live artworks are GLSL ES 1.00 shaders in `../lab/` and `../art/`. These scripts convert them to AGSL for Android and Metal for iOS, and validate the generated shaders.

| File | Purpose |
|---|---|
| `generate.mjs` | Generates `<id>.msl` for gua-ios and `<id>.agsl` for gua-android |
| `render-goldens.mjs` | Renders the GLSL shaders in Chromium and writes the reference images to `goldens/` |
| `validate-msl.swift` | Renders the `.msl` files with Metal and compares the output with the goldens |
| `check-agsl.mjs` | Lints the `.agsl` files, renders them in Chromium and compares the output with the goldens |
| `check-agsl-device.mjs` | Compiles the `.agsl` files on a device with Android 13 or later. On Android 14 or later, it also renders them and compares the output with the goldens. |
| `harness.mjs` | Golden test cases, renderer and comparison thresholds |

## Commands

```sh
node tools/wallpapers/shaders/generate.mjs --ios ../gua-ios --android .
node tools/wallpapers/shaders/render-goldens.mjs --playwright <node_modules with playwright-core>
swift tools/wallpapers/shaders/validate-msl.swift ../gua-ios/ElementX/Resources/Wallpapers
node tools/wallpapers/shaders/check-agsl.mjs --playwright <node_modules with playwright-core>
node tools/wallpapers/shaders/check-agsl-device.mjs [--serial <adb serial>]
```

`validate-msl.swift` requires a Mac with Metal support. `check-agsl-device.mjs` requires JDK 17 or later and the Android SDK.

## Uniforms

All shader coordinates, including `u_origin`, have their origin at the bottom left, with the y axis pointing up.

| Name | Type | Value |
|---|---|---|
| `u_res` | float2 | Render target size in pixels |
| `u_time` | float | `(still_time + elapsed seconds) mod 1800`. Most shaders are discontinuous when the value wraps, and the apps hide this by crossfading to the static frame. |
| `u_dark` | float | 1 in dark mode, 0 in light mode |
| `u_pulse` | float | Intensity of the send effect, from 0 to 1. The apps always set it to 0. |
| `u_tilt` | float2 | Device tilt relative to the interface orientation, from -1 to 1 per axis. (1, 0) corresponds to a viewer to the right of the screen, (0, 1) to a viewer above it. |
| `u_origin` | float2 | Origin of the send effect in render target pixels. (0, 0) selects the default position. |
| `u_plate` | texture | Image sampled by some shaders, with the same framing as the static frame |

Load the plate at or below the render target size. Use linear filtering, clamp-to-edge addressing and no color space conversion.

## iOS

- Compile with `mathMode = .safe` and `mathFloatingPointFunctions = .precise`.
- Draw three vertices as a single triangle with `gua_wallpaper_vertex` and `gua_wallpaper_fragment`. No vertex buffer is required.
- Render to a non-sRGB 8-bit pixel format, `.bgra8Unorm` or `.rgba8Unorm`.
- Bind the plate to texture index 0, with the top row first.
- Bind the uniforms to fragment buffer index 0. The struct has a size of 40 bytes:

| Offset | Field | Type |
|---|---|---|
| 0 | `u_res` | float2 |
| 8 | `u_tilt` | float2 |
| 16 | `u_origin` | float2 |
| 24 | `u_time` | float |
| 28 | `u_dark` | float |
| 32 | `u_pulse` | float |
| 36 | padding | float |

## Android

- Load `<id>.agsl` with `RuntimeShader` on API 33 or later and set the uniforms with `setFloatUniform`.
- `fragCoord` has its origin at the top left. The generated `main()` flips the y axis with `u_res`, which must match the size of the area painted by the brush.
- Set the plate with `setInputBuffer` and a `BitmapShader` scaled to `u_res`. Do not use `setInputShader`, because it can apply color management.

## Web

Bind the plate to texture unit 0, with the bottom row first and no color space conversion. WebGL ignores `UNPACK_FLIP_Y_WEBGL` for `ImageBitmap` sources. Decode the plate with `imageOrientation: "flipY"` instead.

## Goldens

Each golden is a reference image of one artwork in light or dark mode, for a fixed `u_time` and `u_pulse`. It is rendered at 180x390 and stored at half that size. A check fails if the mean difference exceeds 1.5 or the maximum difference exceeds 10, measured in 8-bit levels. Molten Pearl and Ipê use different thresholds, defined in `harness.mjs` and `validate-msl.swift`, because floating-point rounding shifts their thin edges.

Floating-point rounding differs between GPUs. Features that must align with the static frame, such as stars and sparks, must use the integer hashes `ih`, `ih1` or `iv`. With `hash12` and `hash22`, their positions can vary by GPU.
