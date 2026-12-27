# Google Play release pack

Everything needed to publish **Parallax Depth** (`com.ramanacr.parallaxdepth`). Graphics are in [`docs/store/`](store/).

## 1. Store listing

**App name** (30 max)
> Parallax Depth: 3D Wallpaper

**Short description** (80 max)
> Turn your photos into 3D live wallpapers with a clock behind the subject.

**Full description**
> Make any photo come alive. Parallax Depth turns your pictures into a live wallpaper that moves in 3D as you tilt your phone. The date and time sit *behind* the subject, like a magazine cover.
>
> ✦ 3D from any photo: an on-device depth map makes near things move more than far ones.
> ✦ Clock behind the subject: the subject is cut out automatically, and the clock is placed so it tucks behind it.
> ✦ Two clock styles: a clean digital clock with your choice of font and colours, or an airport split-flap board that really flips.
> ✦ Auto colours: dark text on bright pictures, light text on dark ones.
> ✦ Drag to place: move and resize the clock right on the preview.
> ✦ Gallery: keep all your scenes, and each one remembers its own clock settings.
> ✦ Lock-screen aware: show the clock on the home screen, the lock screen or both, with a gentle zoom when you unlock.
> ✦ Easy on the battery: nothing is drawn while your phone is still, and it drops to 30 fps on battery saver.
>
> ✦ Studio: 8 time formats, hours or minutes in front of the subject, 18 fonts, gradients, atmospheric depth, edge strokes that take their colour from the photo, shadows, outlines and transforms. The date can be styled and placed on its own.
> ✦ Auto wallpaper: move through your favourite scenes on a timer or every time you unlock.
>
> Private by design: your photos are processed on your phone and are never uploaded. No account, no ads.

**Category:** Personalization · **Tags:** live wallpaper, 3D wallpaper, depth effect

**Contact email:** _(required: add yours in Play Console)_
**Privacy policy URL:** `https://github.com/ramanacr/parallax-depth-wallpaper/blob/main/PRIVACY.md`

## 2. Graphics

| Asset | Size | File |
|---|---|---|
| App icon | 512 × 512 PNG | `docs/store/icon-512.png` |
| Feature graphic | 1024 × 500 PNG | `docs/store/feature-graphic.png` |
| Phone screenshots | 2–8, 1080 × 1920 or larger | **Take these on your phone**: the settings screen, the gallery, and 3–4 home screens with your best scenes (Play requires real screenshots of the app) |

## 3. Data safety form

Draft answers. You are responsible for the final answers; check them against [ML Kit's data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

- **Does your app collect or share any of the required user data types?** Yes, through the ML Kit SDK.
- **Is all of the user data collected by your app encrypted in transit?** Yes.
- **Do you provide a way for users to request that their data is deleted?** The app's own data (scenes) can be deleted in the app. ML Kit diagnostics are handled by Google.
- **Data types:**
  - *App info and performance → Diagnostics*: collected, not shared. Purpose: Analytics (ML Kit SDK diagnostics). Processed ephemerally: no. Required (the SDK sends it).
  - *Device or other IDs*: not collected.
  - *Photos and videos*: **not collected**. Photos are processed only on the device and never leave it (Play's definition of "collected" means sent off the device).
- **Shared with third parties:** none.

## 4. Other Play Console forms

- **Content rating (IARC):** Utility/Personalization; no violence, sexuality, gambling, user interaction or location sharing → expect "Everyone / 3+".
- **Target audience:** 13+ (not designed for children).
- **Ads:** No ads.
- **Government / financial / health features:** None.
- **Foreground service, exact alarms, sensitive permissions:** None used.

## 5. Signing and upload

1. Create an upload key (once), and keep it and its passwords safe:
   ```bash
   keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Either create `keystore.properties` in the project root (it's git-ignored):
   ```properties
   storeFile=/path/to/upload.jks
   storePassword=…
   keyAlias=upload
   keyPassword=…
   ```
   and run `./gradlew bundlePlayRelease`, **or** add the repository secrets `SIGNING_KEYSTORE_BASE64` (from `base64 -w0 upload.jks`), `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`, and download `app-release-bundle` from the GitHub Actions run.
3. In Play Console, create the app, enrol in **Play App Signing**, and upload `app-play-release.aab` to **Internal testing** first.
4. If your Play Console account is a **personal account created after 13 November 2023**, you must first run a **closed test with at least 12 testers opted in for 14 days in a row** before you can apply for production access. Organization accounts and older personal accounts skip this. The app can go to that closed test straight after internal testing.

## 6. Sponsor link

The in-app "Sponsor development" link appears only in GitHub (debug) and F-Droid builds (`BuildConfig.SHOW_SPONSOR`). Google Play's Payments policy limits in-app links to payment methods outside Play billing, so the Play build leaves it out. The GitHub repo shows a Sponsor button through `.github/FUNDING.yml`.

## 7. Pre-launch checklist

- [ ] Install the internal-testing build from Play on a real phone.
- [ ] Choose photo → subject found → clock behind subject (first run may wait for the Play services model).
- [ ] 3D depth: accept the download, check the depth effect, and check the app works offline afterwards.
- [ ] Split-flap clock flips at the minute change on the home screen.
- [ ] Gallery: switch scenes, each keeps its clock settings; delete a scene.
- [ ] Lock screen: "home screen only" hides the clock when locked; unlock zoom plays.
- [ ] Battery saver on → motion still smooth at 30 fps.
- [ ] No crash in Play Console's pre-launch report.
- [ ] Data safety, content rating, privacy policy URL and contact email filled in.
