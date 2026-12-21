# Parallax Depth

An Android live wallpaper that gives pictures a 3D depth effect. The image is split into layers, and each layer shifts by a different amount as you tilt the phone.

## Status: step 1 (layered parallax)

- `ParallaxWallpaperService`: a live wallpaper engine drawing with OpenGL ES 2.0. Rendering and the sensor stop whenever the wallpaper is hidden.
- `ParallaxRenderer`: draws back-to-front image layers. Layers nearer than the focus plane move one way and farther layers move the other. Each layer is zoomed just enough that its edges never show.
- `TiltSensor`: uses the game rotation vector sensor. The neutral position follows the way you hold the phone, so the picture stays centred whether you are sitting, standing or lying down.
- `ClockOverlay`: date and time drawn as their own layer between the image layers, so foreground layers overlap the digits. Hours and minutes can have different colours. You can pick a built-in font or add your own TTF/OTF to `app/src/main/assets/fonts/`. The clock follows the phone's 12/24-hour setting and redraws once a minute.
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

## Adding your own scene

Put PNGs with transparency in `app/src/main/assets/layers/<name>/`, and list them in `ParallaxRenderer.DEFAULT_LAYERS` with a depth from 0 (far) to 1 (near). The clock sits at `DEFAULT_CLOCK_DEPTH` (0.7), so any layer with a higher depth draws in front of it. A portrait image of about 1:2 works best.

## Roadmap

1. ~~Layered parallax with gyroscope~~
2. Pick any photo, estimate depth on-device (Depth Anything / MiDaS via TFLite), and render with a depth-displacement shader
3. Subject cut-out (segmentation) so a person in any photo can stand in front of the clock; clock position, size and more font controls
4. Gallery of scenes, per-scene settings, lock-screen tuning
5. Battery/frame-rate tuning, Play Store release

## License

MIT, see [LICENSE](LICENSE).
