# Live wallpaper shaders

The live artworks are GLSL ES 1.00 shaders in `../lab/`. These scripts convert them for Android and iOS and check the results.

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
| `u_res` | float2 | Size of the render target in pixels |
| `u_time` | float | `(still_time + seconds since the start) mod 1800`. |
| `u_dark` | float | 1 for dark, 0 for light |
| `u_pulse` | float | Strength of the send effect, 0 to 1. |
| `u_tilt` | float2 | Tilt in the interface's frame, -1 to 1. (1, 0) is a viewer to the right of the screen, (0, 1) a viewer above it. |
| `u_origin` | float2 | Origin of the send effect in render target pixels. (0, 0) selects the default. |

## iOS

- Compile with `mathMode = .safe` and `mathFloatingPointFunctions = .precise`.
- Draw a triangle with 3 vertices with `gua_wallpaper_vertex` and `gua_wallpaper_fragment`.
- Use an 8-bit format without sRGB, `.bgra8Unorm` or `.rgba8Unorm`.
- Fragment buffer 0 contains the uniforms in 40 bytes:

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
- `fragCoord` starts at the top left. `u_res` must be the size of the area covered by the brush.

## Goldens

Each golden is a reference image of one artwork in light or dark mode, for a fixed `u_time` and `u_pulse`. It is rendered at 180x390 and stored at half that size. A check fails if the mean difference exceeds 1.5 or the maximum difference exceeds 10, measured in 8-bit levels. Molten Pearl and Ipê use different thresholds, defined in `harness.mjs` and `validate-msl.swift`, because floating-point rounding shifts their thin edges.

Floating-point rounding differs between GPUs. Features that must align with the static frame, such as stars and sparks, must use the integer hashes `ih`, `ih1` or `iv`. With `hash12` and `hash22`, their positions can vary by GPU.
