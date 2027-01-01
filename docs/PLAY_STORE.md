# Google Play release pack

Everything needed to publish **Parallax Depth** (`com.ramanacr.parallaxdepth`). Graphics are in [`docs/store/`](store/). The steps for the closed test are in [`CLOSED_TEST.md`](CLOSED_TEST.md).

## 1. Store listing

**App name** (30 max)
> Parallax Depth: 3D Wallpaper

**Short description** (80 max)
> Turn your photos into 3D live wallpapers with a clock behind the subject.

**Full description**
> Make any photo come alive. Parallax Depth turns your pictures into a live wallpaper that moves in 3D as you tilt your phone. The date and time sit behind the subject, like a magazine cover.
>
> ✦ 3D from any photo: near things move more than far ones. For full depth, the app downloads a depth model (51 MB) once, if you agree.
> ✦ Clock behind the subject: the subject is cut out on your phone.
> ✦ Magic lasso: draw a loose loop around something to erase it from the cut-out or bring it back. It snaps to the edges.
> ✦ Magnetic lasso: trace along an edge and the line sticks to it.
> ✦ Your own layers: give up to three things in the photo a depth of their own, behind or in front of the clock.
> ✦ Two clock styles: a digital clock, or an airport split-flap board that really flips.
> ✦ Studio: 8 time formats, more than 90 fonts, gradients, strokes, shadows and transforms. The date is styled and placed on its own.
> ✦ Live effects: snow, rain, fireflies, light dust or petals between the layers.
> ✦ Library: keep all your scenes. Each one remembers its own clock.
> ✦ Auto wallpaper: move through your favourite scenes on a timer or at every unlock.
> ✦ Lock screen: show the clock on the home screen, the lock screen or both.
> ✦ Easy on the battery: nothing is drawn while your phone is still, unless a live effect is on.
>
> Your photos are processed on your phone, and the app never uploads them. No account, no ads.

**Release notes** (500 max)
> First test version. Turn a photo into a 3D live wallpaper with the clock behind the subject. Please try: a photo of a person, 3D depth, the magic lasso in Edit cut-out, and a live effect. Tell me what doesn't work or looks odd.

**Category:** Personalization · **Tags:** live wallpaper, 3D wallpaper, depth effect

**Contact email:** _(required: add yours in Play Console)_
**Privacy policy URL:** `https://github.com/ramanacr/parallax-depth-wallpaper/blob/main/PRIVACY.md`

## 2. Graphics

| Asset | Size | File |
|---|---|---|
| App icon | 512 × 512 PNG | `docs/store/icon-512.png` |
| Feature graphic | 1024 × 500 PNG | `docs/store/feature-graphic.png` |
| Phone screenshots | 2 to 8 PNG or JPEG, longest side at most 2.3 times the shortest | Four of the built-in scene are ready in [`fastlane/.../phoneScreenshots/`](../fastlane/metadata/android/en-US/images/phoneScreenshots/). Better: replace some with your own photos (ask anyone who is in them) |

## 3. Data safety form

Draft answers. You are responsible for the final answers; check them against [ML Kit's data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

- **Does your app collect or share any of the required user data types?** Yes, through the ML Kit SDK.
- **Is all of the user data collected by your app encrypted in transit?** Yes.
- **Can users create an account?** No.
- **Do you provide a way for users to request that their data is deleted?** No. The developer holds no data. Scenes are deleted in the app, and Google handles the ML Kit diagnostics.
- **Data types** (subject segmentation is one of ML Kit's "thin" features, which run in Google Play services):

  | Type | Collected | Shared | Ephemeral | Required | Purpose |
  |---|---|---|---|---|---|
  | App info and performance: **Diagnostics** | Yes | No | No | Yes | Analytics |
  | **Device or other IDs** | Yes (a device identifier and an identifier per installation) | No | No | Yes | Analytics |
  | Photos and videos | **No**: photos are worked on only on the phone (Play's "collected" means sent off the phone) | No | | | |

## 4. Other Play Console forms

- **Content rating (IARC):** Utility/Personalization; no violence, sexuality, gambling, user interaction or location sharing → expect "Everyone / 3+".
- **Target audience:** 13 to 15, 16 to 17, and 18 and over (not designed for children).
- **Ads:** No ads.
- **Advertising ID:** not used.
- **App access:** all features are available without a login.
- **Government / financial / health features:** None.
- **Foreground service, exact alarms, sensitive permissions:** None used.

## 5. Signing, upload and testing

See [`CLOSED_TEST.md`](CLOSED_TEST.md), steps 2 to 6. To sign on your own computer instead of GitHub, create `keystore.properties` in the project root (it is git-ignored) and run `./gradlew bundlePlayRelease`:

```properties
storeFile=/path/to/upload.jks
storePassword=…
keyAlias=upload
keyPassword=…
```

Technical requirements, checked for 2.7.0: target API 36; the native libraries are aligned for 16 KB memory pages; the only permissions are internet and network state (the second comes with ML Kit).

## 6. Sponsor link

The in-app "Sponsor development" link appears only in GitHub (debug) and F-Droid builds (`BuildConfig.SHOW_SPONSOR`). Google Play's Payments policy limits in-app links to payment methods outside Play billing, so the Play build leaves it out. The GitHub repo shows a Sponsor button through `.github/FUNDING.yml`.

## 7. Pre-launch checklist

- [ ] Install the internal-testing build from Play on a real phone.
- [ ] Choose photo → subject found → clock behind subject (first run may wait for the Play services model).
- [ ] 3D depth: accept the download, check the depth effect, and check the app works offline afterwards.
- [ ] Split-flap clock flips at the minute change on the home screen.
- [ ] Edit cut-out: erase something with the magic lasso, make a layer, save, and tilt the phone.
- [ ] A live effect runs smoothly.
- [ ] Library: switch scenes, each keeps its clock settings; delete a scene.
- [ ] Lock screen: "home screen only" hides the clock when locked; unlock zoom plays.
- [ ] Battery saver on → motion still smooth at 30 fps.
- [ ] No crash in Play Console's pre-launch report.
- [ ] Data safety, content rating, privacy policy URL and contact email filled in.
