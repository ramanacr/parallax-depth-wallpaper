# Parallax Depth

An Android live wallpaper that gives pictures a 3D depth effect. The image is split into layers, and each layer shifts by a different amount as you tilt the phone.

## Features

- `ParallaxWallpaperService`: a live wallpaper engine drawing with OpenGL ES 2.0. Rendering and the sensor stop whenever the wallpaper is hidden.
- `ParallaxRenderer`: draws back-to-front image layers. Layers nearer than the focus plane move one way and farther layers move the other. Each layer is zoomed just enough that its edges never show.
- `TiltSensor`: uses the game rotation vector sensor. The neutral position follows the way you hold the phone, so the picture stays centred whether you are sitting, standing or lying down.
- `ClockOverlay`: date and time drawn as their own layer between the image layers, so foreground layers overlap the digits. Hours and minutes can have different colours. You can pick a built-in font or add your own TTF/OTF to `app/src/main/assets/fonts/`. The clock follows the phone's 12/24-hour setting and redraws once a minute.
- `SceneBuilder`: **Choose photo** turns any picture into layers on the phone. It runs ML Kit subject segmentation and fills the space behind the subject so nothing appears twice when the layers move. It also places the clock so the subject overlaps the digits, and picks light or dark text for Auto colours. Abstract pictures with no clear subject get the clock on top instead.
- `DepthEstimator`: **3D depth for my photos** builds a per-pixel depth map on the phone with MiDaS v2.1 small (TensorFlow Lite). A shader then shifts each pixel by its own depth, so the whole picture has 3D, not just separate flat layers. The 66 MB model is downloaded once from the [MiDaS GitHub release](https://github.com/isl-org/MiDaS/releases/tag/v2_1) (MIT licence), only after you agree.
- `FlipClockDrawer`: an airport **split-flap** clock style. On each change, the top half of the card folds down and the new bottom half falls into place, in about 300 ms per card.
- `MainActivity`: a live preview with sliders for depth intensity and motion smoothing, a switch for home-screen page panning, and **Set as wallpaper**.
- A sample three-layer scene (`app/src/main/assets/layers/sample/`).

## Build

Requirements: Android Studio (Ladybug or newer) or JDK 17 with the Android SDK, compileSdk 35.

```bash
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

Open **Parallax Depth** and tap **Set as wallpaper**.

GitHub Actions builds a debug APK on every push. You can download it from the run's artifacts.

## Using your own picture

Tap **Choose photo**. The first time, Google Play services downloads the subject model, which may take a minute. You can then adjust the result:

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
4. Gallery of scenes, per-scene settings, lock-screen tuning
5. Battery/frame-rate tuning, Play Store release

## License

MIT, see [LICENSE](LICENSE).
