# F-Droid submission pack

The F-Droid build is the `fdroid` flavour (`./gradlew assembleFdroidRelease`). It has the same features as the Play build and the same app ID, but no ML Kit or Google Play services: the subject is found by a bundled open-source model ([details](../app/src/fdroid/assets/models/README.md)).

## Before submitting

- [ ] **Age of the project.** F-Droid's [Inclusion Policy](https://f-droid.org/docs/Inclusion_Policy) asks for at least 6 months of public development, unless the app has proven users or the author already maintains apps on F-Droid. This repository went public on 21 December 2026, so without proven users that is about **21 June 2027**.
- [ ] **Screenshots.** Add 3 to 6 phone screenshots as `fastlane/metadata/android/en-US/images/phoneScreenshots/1.png`, `2.png` and so on. The same ones work for Google Play.
- [ ] **Signing: decide before the first F-Droid release.** It can't be changed later without users reinstalling the app.
  - *F-Droid signs the app* (the recipe as it is now): nothing to do. The F-Droid app can't update a copy from GitHub or Play, or the other way round.
  - *Your own key, with a [reproducible build](https://f-droid.org/docs/Reproducible_Builds)* (what F-Droid recommends): attach the APK signed with your key to each GitHub release. F-Droid builds the app too, and publishes yours if the two match. Add to the recipe:
    ```yaml
    Binaries: https://github.com/ramanacr/parallax-depth-wallpaper/releases/download/v%v/app-fdroid-release.apk
    AllowedAPKSigningKeys: <SHA-256 of your signing certificate, lower case, no colons>
    ```
    With the signing secrets set (see [PLAY_STORE.md](PLAY_STORE.md)), the `app-fdroid-release` artifact of a GitHub Actions run is that signed APK.
- [ ] **Tag the release** on `main`, once the F-Droid build is merged:
  ```bash
  git tag v2.7.0
  git push origin v2.7.0
  ```

## Submitting

1. Make a free account on [GitLab](https://gitlab.com) and fork [fdroiddata](https://gitlab.com/fdroid/fdroiddata). Keep the fork public.
2. In the fork, make a branch called `com.ramanacr.parallaxdepth`.
3. Copy [`fdroid/com.ramanacr.parallaxdepth.yml`](fdroid/com.ramanacr.parallaxdepth.yml) to `metadata/com.ramanacr.parallaxdepth.yml`. Replace the zeros after `commit:` with the full commit hash of the tag (`git rev-parse v2.7.0^{commit}`).
4. Wait for the fork's pipeline to pass, then open a merge request titled **New app: Parallax Depth**. Fill in the template, with the text below for the summary.
5. Answer the reviewers' questions there. After the app is accepted, F-Droid finds new versions from the tags by itself.

### Text for the merge request

> Parallax Depth is a live wallpaper that turns a photo into layers that move as you tilt the phone, with the clock drawn between them, behind the subject. Everything runs on the phone.
>
> - The `fdroid` flavour has no Google Play services. The `play` flavour uses ML Kit and is not built here.
> - The subject model (U²-Net-P, Apache-2.0) is in the repository, with its source and conversion steps in `app/src/fdroid/assets/models/README.md`.
> - LiteRT 1.4.2 (Apache-2.0) comes prebuilt from Google Maven. It stays on 1.x because 2.x depends on Google Play's `ai-delivery`.
> - Optional network use: after asking, the app downloads a depth model (Depth Anything V2 Small, Apache-2.0, 51 MB, data and not code) from this project's GitHub repository. The app works without it.
> - Much of the code was written with AI assistance.

Reviewers may add the *NonFreeNet* label because of that download.

## Each new version

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (500 characters at most).
3. Tag the commit `v<versionName>` and push the tag.

## Checking the recipe

With [fdroidserver](https://f-droid.org/docs/Installing_the_Server_and_Repo_Tools/) installed, in a clone of your fdroiddata fork:

```bash
fdroid lint com.ramanacr.parallaxdepth
```

```bash
fdroid build -v -l com.ramanacr.parallaxdepth
```
