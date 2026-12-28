# Privacy policy: Parallax Depth

_Last updated: 28 December 2026_

Parallax Depth is a live wallpaper app made by Ramana Reddy Chamakura ("I", "the developer"). This policy explains what happens to your information when you use the app.

## Your photos stay on your phone

- When you tap **Choose photo**, the app reads only the picture you pick.
- The subject cut-out, the depth map and the wallpaper layers are all made **on your phone**.
- The layers are stored in the app's private storage. You can delete them at any time from the app's **Library** (long-press a scene), or by uninstalling the app.
- Your photos and the layers made from them are **never uploaded** by the app, and the developer never receives them.
- The scenes are left out of Android's cloud backup. When you move to a new phone, Android can copy them straight to it.
- Android may back up the app's settings (such as clock style) to your Google account, if you have backup turned on.

## No accounts, ads or tracking by the developer

The app has no sign-in, no ads and no analytics of its own. The developer does not collect, store or sell any personal information.

## Services the app uses

**Google ML Kit subject segmentation (part of Google Play services).** This is in the Google Play version and the GitHub test builds only. The F-Droid version finds the subject with a model built into the app and does not use any Google service. ML Kit finds the subject in your photo on the device. Google Play services downloads the ML Kit model. As described in [Google's ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure), the ML Kit SDK collects diagnostic and usage data such as device information, app information, performance metrics, and device and per-installation identifiers. This data is encrypted in transit and is not shared with third parties. Your photo is not part of this data. Google's own [privacy policy](https://policies.google.com/privacy) applies.

**Depth model download from GitHub (optional).** If you turn on **3D depth for my photos** and agree to the download, the app fetches the Depth Anything V2 depth model (about 51 MB) once from GitHub (raw.githubusercontent.com). As with any download, GitHub receives your device's IP address and request details; [GitHub's privacy statement](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement) applies. No photo or personal data is sent.

## Permissions

- **Internet and network state**: used for the optional one-time depth model download, and in the Google Play version by ML Kit, as described above.
- **Photos**: the app uses the system photo picker. It sees only the photo you choose and does not ask for access to your whole gallery.
- **Motion sensors**: used to tilt the wallpaper. Sensor readings are used live and are never stored or sent anywhere.

## Children

The app is not directed at children and does not knowingly collect information from anyone.

## Changes

If this policy changes, the new version will be published at this address with a new date.

## Contact

Questions: open an issue at https://github.com/ramanacr/parallax-depth-wallpaper/issues
