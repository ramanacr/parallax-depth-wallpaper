# Parallax Depth

An Android live wallpaper that gives pictures a 3D depth effect. The image is split into layers, and each layer shifts by a different amount as you tilt the phone.

## Studio (2.0)

A full editor for the clock and date, saved per scene:

- **Basics:** time size and position, and 3D depth intensity. You can also drag the time or the date on the preview.
- **Typography:** digital or split-flap clock; 8 formats (HHMM, HH:MM, HH.MM, HH MM, HH/MM, HH:MM:SS, HH/MM/SS, stacked); **depth layering** (standard, hours forward, minutes forward, all in front); a font browser with 18 open-licensed fonts; letter spacing; font and secondary colours; gradient (angle, scale, offset).
- **Effects:** opacity; atmospheric depth (tints the time with the picture); an adaptive edge stroke (outline coloured from the picture); shadow; stroke (all, HH only or MM only; fill and stroke, or stroke only).
- **Transform:** rotation, stretch, horizontal and vertical skew, bottom and left edge skew.
- **Date:** shown or hidden, with its own size, position, rotation, format (6 styles), font, colour and caps.
- **Edit cut-out (2.1):** in the Studio, paint with **Erase** or **Restore** to fix what the subject finder got wrong (one finger paints, two fingers zoom); glow and edges are still worked out automatically. Each wallpaper keeps its original photo, so its cut is redone automatically whenever the cut gets better, with your edits kept.
- **Magic lasso (2.7):** in Edit cut-out, draw a loose loop around something and it snaps to its edges, for **Erase** and **Restore**.
- **Magnetic lasso (2.7):** for things that touch or look alike, trace along the edge yourself and the line sticks to it. An enlarged view shows what your finger covers.
- **Your own layers (2.7):** put things in up to three layers with the lasso or the brush, each with its own depth: behind the clock, behind the subject or in front of it. What a layer hides is filled in behind it. While you edit one, the subject and the other layers are dimmed and stay as they are.
- **App:** Library (scenes and favourites), New (photo to scene), Studio, Settings (clock, animation, auto wallpaper, app and permissions, support), full-screen preview, and reset.

See [docs/STUDIO_SPEC.md](docs/STUDIO_SPEC.md) for the design.

## Support the project

If you enjoy Parallax Depth, you can [sponsor its development on GitHub](https://github.com/sponsors/ramanacr).

## Features

- `ParallaxWallpaperService`: a live wallpaper engine drawing with OpenGL ES 2.0. Rendering and the sensor stop whenever the wallpaper is hidden.
- `ParallaxRenderer`: draws back-to-front image layers. Layers nearer than the focus plane move one way and farther layers move the other. Each layer is zoomed just enough that its edges never show.
- `TiltSensor`: uses the game rotation vector sensor. The neutral position follows the way you hold the phone, so the picture stays centred whether you are sitting, standing or lying down.
- `ClockOverlay`: date and time drawn as their own layer between the image layers, so foreground layers overlap the digits. Hours and minutes can have different colours. You can pick a built-in font or add your own TTF/OTF to `app/src/main/assets/fonts/`. The clock follows the phone's 12/24-hour setting and redraws once a minute.
- `SceneBuilder`: **Choose photo** turns any picture into layers on the phone. `SubjectFinder` finds the subject (ML Kit in the Play build, U²-Net-P in the F-Droid build), and the app fills the space behind the subject so nothing appears twice when the layers move. It also places the clock so the subject overlaps the digits, and picks light or dark text for Auto colours. Abstract pictures with no clear subject get the clock on top instead.
- `DepthEstimator`: **3D depth for my photos** builds a per-pixel depth map on the phone with Depth Anything V2 Small (LiteRT, float16). It was picked by benchmark against Apple's Depth Pro and measured depth (NYU Depth V2), see `docs/DEPTH_BENCHMARK.md`. The background is split into depth planes and a shader shifts each pixel by its own depth. The 51 MB model (Apache-2.0) is downloaded once from this repo's [`models` branch](https://github.com/ramanacr/parallax-depth-wallpaper/tree/models), only after you agree.
- `FlipClockDrawer`: an airport **split-flap** clock style. On each change, the top half of the card folds down and the new bottom half falls into place, in about 300 ms per card.
- `SceneStore` and `GalleryActivity`: every photo you turn into a wallpaper is saved as a scene. Each scene remembers its own clock position, size, style, colours and depth intensity.
- **Lock screen:** show the clock on the home screen, the lock screen or both (Android draws its own lock-screen clock), with a gentle zoom-in when you unlock.
- `FrameDriver`: **battery.** A frame is drawn only when something moved or changed, so a still phone draws nothing. Frame rate is capped at 60 fps, or 30 fps on battery saver, and the sensor slows down on battery saver too.
- `MainActivity`: a live preview with sliders for depth intensity and motion smoothing, a switch for home-screen page panning, and **Set as wallpaper**.
- A sample three-layer scene (`app/src/main/assets/layers/sample/`).

## Build

Requirements: Android Studio (Ladybug or newer) or JDK 17 with the Android SDK, compileSdk 35.

```bash
./gradlew assemblePlayDebug
adb install app/build/outputs/apk/play/debug/app-play-debug.apk
```

Open **Parallax Depth** and tap **Set as wallpaper**.

There are two flavours with the same features: `play` finds the subject with Google's ML Kit, and `fdroid` uses only free software (U²-Net-P, bundled). Use `Fdroid` in place of `Play` in the task names to build that one.

GitHub Actions builds a debug APK on every push. You can download it from the run's artifacts.

## Using your own picture

Tap **Choose photo**. The first time, in the Play build, Google Play services downloads the subject model, which may take a minute. You can then adjust the result:

- **Subject in front of clock**: turn this off for abstract pictures.
- **Clock position** and **Clock size**: you can also drag on the preview to move the clock.
- **Clock style**: Digital or Split-flap.
- **3D depth for my photos**: the first photo you choose with this on asks before downloading the depth model.
- **Font** and **colours**: Auto colours picks dark text on bright pictures.

You can also hand-make a layered scene. Put PNGs with transparency in `app/src/main/assets/layers/<name>/` and list them like `ParallaxRenderer.SAMPLE_LAYERS`, with a depth from 0 (far) to 1 (near). The clock sits at `CLOCK_DEPTH` (0.7), so any layer with a higher depth draws in front of it.

## Roadmap

1. ~~Layered parallax with gyroscope~~
2. ~~Pick any photo, subject cut-out in front of the clock, auto clock position and colours~~
3. ~~Full depth map (MiDaS via TFLite) with a per-pixel depth shader; clock size and drag-to-place; split-flap clock~~
4. ~~Gallery of scenes, per-scene settings, lock-screen tuning~~
5. ~~Battery/frame-rate tuning~~, Play Store release: the build and store pack are ready; publishing is done in Play Console (see below)

## Releasing

- `./gradlew bundlePlayRelease` builds `app-play-release.aab`, which is signed when `keystore.properties` or the signing secrets are set. CI uploads it as the `app-release-bundle` artifact.
- [docs/PLAY_STORE.md](docs/PLAY_STORE.md) has the store listing text, Data safety answers, content rating, signing steps and a pre-launch checklist.
- [docs/FDROID.md](docs/FDROID.md) has the F-Droid submission steps. Store text and graphics for F-Droid are in `fastlane/`.
- [PRIVACY.md](PRIVACY.md) is the privacy policy (its URL goes in Play Console). Graphics are in [docs/store/](docs/store/).
- The app targets API 36, as Google Play requires for new apps from 31 Aug 2026.

## License

MIT, see [LICENSE](LICENSE).
