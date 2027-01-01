# Handover: Parallax Depth (as of 2.7.0, 27 Dec 2026)

Written for the next Claude session working on this repo. Read this first, then `README.md`,
`docs/STUDIO_SPEC.md` and `docs/DEPTH_BENCHMARK.md`.

## Owner and working agreement

- Owner: GitHub user **ramanacr** (codes mainly in C# and Angular; new to this Kotlin codebase).
- They test on their own Android phone (looks like a Samsung, One UI) by sideloading the
  `app-debug` artifact from GitHub Actions. A fixed debug keystore is committed so updates
  install over each other.
- They have given broad permission to "do whatever is good for our objectives": plan, build,
  push to `main`, and report back. Still ask before anything that reaches other people
  (Play Console, publishing, messaging testers) or can't be undone.
- Reports to them: short, plain language, mobile-friendly. Say clearly what was tested only
  on a computer and what needs their phone.
- Competitor parity was taken from their screenshots only. Do not decompile or reverse
  engineer the competitor app ("Depth Live Wallpaper" / other "Studio" apps).

## What the app is

An Android live wallpaper (Kotlin, minSdk 26, target/compile 36, Jetpack Compose UI) that turns a
photo into a 3D parallax scene with a clock between the layers:

- **Cut-out:** `SubjectFinder` (ML Kit in the `play` flavour, bundled U²-Net-P in the `fdroid` flavour), then `MatteRefine` (difference matting against a
  clean plate, grows along the subject by colour, recovers glow colour, see/through areas drop
  out). User can correct with the **cut-out editor** (`CutEditorActivity`, Erase/Restore brush,
  edits stored in `edits.png`). Originals are kept per scene so cuts are redone when
  `SceneBuilder.CUT_VERSION` rises (`SceneRepair`).
- **Magic lasso and own layers (2.7):** `MagicLasso` is a graph cut (GrabCut style, own max-flow) on a
  small grid, then again along the edge on a larger one; the automatic matte is used as a hint except
  in Restore. `MagneticLasso` is for touching or look-alike things: the cheapest path along edges near
  the finger, fixed as the finger moves on. `OwnLayers` divides the cut-out between up to 3 user layers (`own{k}_mask.png`,
  `own{k}.png`, depths in `own.txt`) and the subject, and continues each a little behind the nearer ones.
- **Gap behind the subject:** `TextureFill` (PatchMatch with voting) copies matching picture into it;
  plain or out-of-focus surroundings keep the smooth `HoleFill`.
- **Depth:** Depth Anything V2 Small (Apache-2.0), TFLite fp16, 364×364, downloaded on request
  from the `models` branch (raw.githubusercontent.com). Chosen by benchmark against Apple
  Depth Pro and NYU Depth V2 (`docs/DEPTH_BENCHMARK.md`, scripts in `tools/depth-model/`).
  Runtime: LiteRT 1.4.2 (`com.google.ai.edge.litert:litert`, same `org.tensorflow.lite` API).
- **Depth planes:** `DepthLayers` splits the background into up to 3 planes with Otsu on the
  depth histogram; each plane has its own fill and depth map (`plane{k}.png`, `plane{k}_depth.png`,
  `planes.txt`). Planes stay below the clock depth (0.7).
- **Rendering:** `ParallaxRenderer` (GLES 2.0). Layers far→near, per-pixel depth shader with a
  pivot (`focus`, per scene, Studio > Basics > Pivot), clock in two strips (behind subject / front),
  **live effects** (`LiveEffect.kt`: snow, rain, fireflies, light dust, petals) drawn as GL points
  between layers. Frames only when something moves (`FrameDriver`). Texture memory budget and
  OOM fallbacks in `loadLayers`.
  All layers share one zoom (`sceneZoom`), so the subject stays on its place in the background for every pivot.
- **Clock/Studio:** `ClockSpec` (JSON, per scene), `ClockOverlay`, split-flap `FlipClockDrawer`,
  95 bundled OFL fonts (Latin subsets) + 5 system fonts with categories, favourites and recents
  (`FontCatalog`), stacked HH/MM and HH/MM/SS with line spacing.
- **Other:** auto wallpaper rotation from favourites (lock/unlock tracked by the engine itself),
  Diagnostics in Settings with "Copy report", GitHub Sponsors link in debug and F-Droid builds only
  (`BuildConfig.SHOW_SPONSOR`, Play payments policy).

## Build and CI

- `.github/workflows/build.yml`: builds and tests both flavours (`play`, `fdroid`); compile errors
  become `::error::` annotations readable from the public API. `tools/ci-wait.sh` waits for the
  run of the current commit and prints them.
- Release signing comes from secrets (`SIGNING_KEYSTORE_BASE64` etc., see `docs/PLAY_STORE.md`);
  not set up yet, so the release bundle is unsigned.
- JVM unit tests cover the pure-Kotlin parts: MatteRefine, CutEdits, HoleFill, TextureFill, DepthLayers,
  LiveEffect, ClockSpec, AutoWallpaper, FontCatalog assets. Android/GL code is not unit-tested.

## Status: nothing below 2.0 has been verified on the phone except via screenshots

Verified by the owner on the phone (screenshots): Studio, fonts, clock layering, auto-wallpaper
settings UI, the bulb scene (old cut, then 2.1 cut with ring breaks, fixed in 2.1.1, unconfirmed).

Not yet confirmed on a phone (only CI + desktop emulation):
- 2.1 cut-out editor (gestures, save, re-cut)
- 2.7 magic lasso, magnetic lasso and own layers
- 2.1.1 cut growth, 2.3 depth planes, 2.4 new depth model download + LiteRT on device
- 2.5 pivot, 2.6 memory guard, Diagnostics, live effects
- 2.0.3 auto wallpaper "every unlock" fix (owner reported it broken before; no answer since)

## Open items, in the order agreed with the owner

1. **Phone check:** ask the owner for Settings > Diagnostics > Copy report and screenshots of the
   editor, live effects and a tilted depth-plane scene; fix what shows up. Watch for
   `gl_PointSize` limits on their GPU (rain streaks/dust are large points) and battery use of
   continuous frames while an effect is on (consider capping effects at 30 fps).
2. **F-Droid:** the build and recipe are ready, see `docs/FDROID.md`. Waiting on the owner for
   the signing decision, the `v2.7.0` tag and the 6-month rule (about 21 June 2027).
3. **Play Store closed testing:** texts, form answers, invitation and steps are ready in
   `docs/CLOSED_TEST.md` and `docs/PLAY_STORE.md`. Waiting on the owner for the Play Console
   account, the upload key secrets and 12 or more testers for 14 days.
4. Next roadmap: info on the clock layer (weather, battery, next event); better fill behind
   moving layers (small inpainting model, check licence); share/import wallpaper packs;
   living photos from short video; separate home/lock wallpapers and schedules.

## Gotchas

- The workspace network allowlist needed `huggingface.co`, `cdn-lfs.huggingface.co`,
  `cas-bridge.xethub.hf.co` for model work (owner allowed them).
- `ai-edge-torch` is now `litert-torch`; fp16 export: `quant_recipes.full_fp16_recipe()`.
  The Python wrapper fails to run fp16 models; test them with `ai_edge_litert.Interpreter`.
- Depth Anything 3 Small (litert-community build) outputs depth, not inverse depth.
- Apple Depth Pro (`apple/DepthPro-hf`) is research-licensed: benchmark reference only, never ship it.
- Fonts with an OFL Reserved Font Name were skipped (subsetting counts as modification).
- Don't commit the owner's wallpapers or photos (privacy); the benchmark used them locally only.
