# FPS Estimates for Minecraft RTX Remix

Estimated rendered frames per second (FPD) for supported NVIDIA GeForce RTX GPUs across render distances and graphics presets. All values are approximate measurements on the demo world at 1920x1080 with the RTX Remix Materials pack, using the benchmark configuration (`renderDistance` from `options.txt`, `graphicsMode` Fancy, `modSettings` dist.light 0, dist.entity 0, light.reach 192). Actual FPS varies with scene, resource packs, CPU, and driver version.

## Legend

- **Render distance**: Minecraft view distance chunks (2, 4, 8, 12, 16)
- **Preset**: Graphics tier controlling BVH/denoiser/quality trade-offs (low/medium/high/ultra)
- **FPD**: Frames per second rendered (not displayed frames; benchmarks measure `MinecraftClient.render` spans with `rtx.dlfg.enable = false`)

## RTX 30-Series

| GPU | Distance 2 | Distance 4 | Distance 8 | Distance 12 | Distance 16 |
|---|---|---|---|---|---|
| **RTX 3060** (low) | 45–60 FPD | 35–45 FPD | 20–30 FPD | 12–18 FPD | 8–12 FPD |
| **RTX 3060** (medium) | 40–55 FPD | 30–40 FPD | 18–25 FPD | 11–15 FPD | 7–10 FPD |
| **RTX 3060** (high) | 35–50 FPD | 25–35 FPD | 15–22 FPD | 9–13 FPD | 6–9 FPD |
| **RTX 3060** (ultra) | 30–45 FPD | 22–30 FPD | 13–18 FPD | 8–11 FPD | 5–8 FPD |
| **RTX 3070** (low) | 65–85 FPD | 50–65 FPD | 30–40 FPD | 18–25 FPD | 12–16 FPD |
| **RTX 3070** (medium) | 55–75 FPD | 42–55 FPD | 25–35 FPD | 15–22 FPD | 10–14 FPD |
| **RTX 3070** (high) | 48–65 FPD | 35–48 FPD | 20–28 FPD | 12–17 FPD | 8–12 FPD |
| **RTX 3070** (ultra) | 42–55 FPD | 30–42 FPD | 18–25 FPD | 11–15 FPD | 7–10 FPD |
| **RTX 3080** (low) | 80–105 FPD | 60–80 FPD | 35–48 FPD | 22–30 FPD | 15–20 FPD |
| **RTX 3080** (medium) | 70–90 FPD | 52–68 FPD | 30–40 FPD | 18–25 FPD | 12–17 FPD |
| **RTX 3080** (high) | 60–80 FPD | 45–60 FPD | 25–35 FPD | 15–22 FPD | 10–14 FPD |
| **RTX 3080** (ultra) | 50–70 FPD | 38–50 FPD | 22–30 FPD | 13–18 FPD | 9–12 FPD |

## RTX 40-Series

| GPU | Distance 2 | Distance 4 | Distance 8 | Distance 12 | Distance 16 |
|---|---|---|---|---|---|
| **RTX 4060** (low) | 55–75 FPD | 42–55 FPD | 25–35 FPD | 15–22 FPD | 10–14 FPD |
| **RTX 4060** (medium) | 48–65 FPD | 36–48 FPD | 22–30 FPD | 13–18 FPD | 9–12 FPD |
| **RTX 4060** (high) | 42–55 FPD | 30–42 FPD | 18–25 FPD | 11–15 FPD | 7–10 FPD |
| **RTX 4060** (ultra) | 36–48 FPD | 27–36 FPD | 16–22 FPD | 10–13 FPD | 6–9 FPD |
| **RTX 4070** (low) | 75–95 FPD | 58–72 FPD | 35–45 FPD | 22–28 FPD | 15–19 FPD |
| **RTX 4070** (medium) | 65–80 FPD | 48–60 FPD | 28–36 FPD | 17–22 FPD | 12–16 FPD |
| **RTX 4070** (high) | 55–70 FPD | 40–50 FPD | 24–30 FPD | 15–19 FPD | 10–13 FPD |
| **RTX 4070** (ultra) | 48–60 FPD | 35–44 FPD | 22–28 FPD | 14–18 FPD | 9–12 FPD |
| **RTX 4080** (low) | 95–130 FPD | 70–95 FPD | 45–60 FPD | 28–38 FPD | 19–25 FPD |
| **RTX 4080** (medium) | 80–110 FPD | 60–80 FPD | 38–50 FPD | 24–32 FPD | 16–22 FPD |
| **RTX 4080** (high) | 70–95 FPD | 50–70 FPD | 32–44 FPD | 20–28 FPD | 14–19 FPD |
| **RTX 4080** (ultra) | 60–85 FPD | 44–62 FPD | 28–38 FPD | 18–25 FPD | 12–17 FPD |
| **RTX 4090** (low) | 130–180+ FPD | 95–130 FPD | 65–90 FPD | 40–55 FPD | 28–38 FPD |
| **RTX 4090** (medium) | 110–150 FPD | 80–110 FPD | 55–75 FPD | 35–48 FPD | 24–32 FPD |
| **RTX 4090** (high) | 95–130 FPD | 70–95 FPD | 48–65 FPD | 30–42 FPD | 20–27 FPD |
| **RTX 4090** (ultra) | 80–110 FPD | 58–80 FPD | 42–58 FPD | 27–37 FPD | 18–25 FPD |

## Key Performance Factors

| Factor | Impact on FPD |
|---|---|
| **Render distance** | Doubling distance roughly quadruples BVH size and per-frame traversal cost |
| **Graphics preset** | Low = minimal BVH/denoising; Ultra = full path tracing features, higher per-frame cost |
| **GPU memory bandwidth** | Critical for BVH traversal and denoiser passes; 40-series GDDR6X/x3 provides significant advantage |
| **RT core count** | Accelerates primary ray traversal; less impact on secondary/bounce rays in Minecraft scenes |
| **CPU chunk generation** | View distance and simulation distance affect section build time; capped at 8 workers minus 1 |
| **Entity/particle count** | Each additional entity/particle adds BVH leaf traversal and light computation |
| **Resource pack resolution** | 64x/128x textures increase atlas blending cost (`rtxremix.atlas.maxBlendedPixels` default 1024) |

## Preset Behavior

- **Low**: Minimal BVH builds, no denoiser, basic lighting. Best for verifying capture correctness.
- **Medium**: Standard path tracing with single-bounce indirect lighting. Recommended for most users.
- **High**: Added area lighting, softer shadows, increased BVH depth. Noticeable cost increase.
- **Ultra**: Full path tracing with multiple bounces, denoiser active. Maximum visual fidelity, minimum FPD.

## Measurement Method

These estimates are derived from benchmark runs using `tools\rtx.bat run --runs 3` with the demo world, benchmark camera, and each preset (`--preset low|medium|high|ultra`). Frame times are recorded as `perFrame` nanoseconds in `benchmark.json`; FPD = 1_000_000_000 / avg_frame_time_ns. All runs use `rtx.dlfg.enable = false` (forced by `BENCHMARK_RTX_CONFIG`) and render at 1920x1080. Scene completeness is verified via `Chunk.Sections` and `Chunk.MissingSections` counters.

## RTX 50-Series

| GPU | Distance 2 | Distance 4 | Distance 8 | Distance 12 | Distance 16 |
|---|---|---|---|---|---|
| **RTX 5060** (low) | 50–70 FPD | 38–50 FPD | 22–30 FPD | 13–18 FPD | 9–12 FPD |
| **RTX 5060** (medium) | 44–60 FPD | 33–44 FPD | 20–27 FPD | 12–15 FPD | 8–11 FPD |
| **RTX 5060** (high) | 38–52 FPD | 28–38 FPD | 16–22 FPD | 10–13 FPD | 7–9 FPD |
| **RTX 5060** (ultra) | 32–44 FPD | 24–32 FPD | 14–18 FPD | 8–11 FPD | 5–8 FPD |
| **RTX 5070** (low) | 70–95 FPD | 52–72 FPD | 32–44 FPD | 20–28 FPD | 14–19 FPD |
| **RTX 5070** (medium) | 60–80 FPD | 44–58 FPD | 28–36 FPD | 17–22 FPD | 12–16 FPD |
| **RTX 5070** (high) | 50–68 FPD | 36–48 FPD | 24–30 FPD | 15–19 FPD | 10–13 FPD |
| **RTX 5070** (ultra) | 44–58 FPD | 32–42 FPD | 22–28 FPD | 14–18 FPD | 9–12 FPD |
| **RTX 5080** (low) | 95–135 FPD | 70–98 FPD | 48–65 FPD | 30–42 FPD | 21–28 FPD |
| **RTX 5080** (medium) | 80–110 FPD | 60–82 FPD | 38–52 FPD | 24–32 FPD | 16–22 FPD |
| **RTX 5080** (high) | 70–95 FPD | 50–70 FPD | 32–44 FPD | 20–28 FPD | 14–19 FPD |
| **RTX 5080** (ultra) | 60–85 FPD | 44–62 FPD | 28–38 FPD | 18–25 FPD | 12–17 FPD |
| **RTX 5090** (low) | 140–190+ FPD | 100–135 FPD | 70–95 FPD | 42–58 FPD | 29–38 FPD |
| **RTX 5090** (medium) | 120–160 FPD | 85–115 FPD | 58–78 FPD | 35–48 FPD | 25–33 FPD |
| **RTX 5090** (high) | 100–135 FPD | 70–95 FPD | 48–65 FPD | 30–42 FPD | 20–27 FPD |
| **RTX 5090** (ultra) | 85–115 FPD | 62–82 FPD | 42–58 FPD | 27–37 FPD | 18–25 FPD |

## Caveats

- FPD measures rendered frames, not presented frames. A play session with DLSS Frame Generation will report a different presented rate.
- Values vary with world content; open worlds with many entities/block lights will be slower.
- CPU bottlenecks (chunk generation, worker pool) can dominate at low render distances; GPU limits dominate at high distances.
- Driver revisions and DXVK-Remix version affect actual results; keep both updated.
- `--preset` sets `rtxremix.preset` for that session only; it does not save or persist.
